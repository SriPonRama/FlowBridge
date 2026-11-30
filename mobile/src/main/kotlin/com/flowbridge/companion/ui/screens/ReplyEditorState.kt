package com.flowbridge.companion.ui.screens

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.FlowBridgeServiceLocator
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.companion.orchestration.DraftRecoveryStore
import com.flowbridge.companion.orchestration.InMemoryDraftRecoveryStore
import com.flowbridge.companion.orchestration.OrchestratedSessionSnapshot
import com.flowbridge.companion.orchestration.WorkflowSessionStage
import com.flowbridge.companion.reply.EditorSessionValidation
import com.flowbridge.companion.reply.ReplyEditorCoordinator
import com.flowbridge.companion.reply.SessionSpeechProcessingState
import com.flowbridge.companion.reply.SpeechBridgeStage
import com.flowbridge.companion.wispr.WisprAcousticBridge
import com.flowbridge.companion.wispr.WisprAcousticBridgeState
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

enum class ReplyEditorStatus(val label: String) {
    NO_SESSION("No active session"),
    WAITING_FOR_REPLY_TEXT("Waiting for reply text"),
    REPLY_TEXT_AVAILABLE("Reply text available"),
    PREVIEW_READY("Preview ready"),
    SENDING("Sending via WhatsApp..."),
    SENT("Reply sent"),
    DELIVERY_FAILED("Delivery failed"),
    NOTIFICATION_UNAVAILABLE("Notification unavailable"),
    CANCELLED("Cancelled"),
}

data class ReplyEditorUiState(
    val activeSession: ReplySession? = null,
    val notification: WhatsAppNotificationRecord? = null,
    val otherPendingSessions: List<ReplySession> = emptyList(),
    val speechProcessingState: SessionSpeechProcessingState? = null,
    val wisprBridgeState: WisprAcousticBridgeState? = null,
    val workflowStage: WorkflowSessionStage? = null,
    val canRetrySpeechBackend: Boolean = false,
    val fieldValue: TextFieldValue = TextFieldValue(""),
    val previewText: String? = null,
    val isPreviewVisible: Boolean = false,
    val emptyPreviewNotice: Boolean = false,
    val isSending: Boolean = false,
    val canApproveAndSend: Boolean = false,
    val status: ReplyEditorStatus = ReplyEditorStatus.NO_SESSION,
    val errorMessage: String? = null,
    val successMessage: String? = null,
) {
    val characterCount: Int
        get() = fieldValue.text.length
}

/**
 * Pure, per-session editor state manager isolating simultaneous sessions so incoming
 * sessions never overwrite an active editor draft.
 */
class ReplyEditorSessionStore(
    private val repository: NotificationRepository,
    private val editorCoordinator: ReplyEditorCoordinator,
    private val wisprAcousticBridge: WisprAcousticBridge? = null,
    private val draftRecoveryStore: DraftRecoveryStore = InMemoryDraftRecoveryStore(),
) {
    private val draftsBySessionId = ConcurrentHashMap<String, TextFieldValue>()
    private val knownTransferredSessionIds = ConcurrentHashMap.newKeySet<String>()
    private var speechStatesBySession: Map<String, SessionSpeechProcessingState> = emptyMap()
    private var wisprStatesBySession: Map<String, WisprAcousticBridgeState> = emptyMap()
    private var orchestratedSnapshotsBySession: Map<String, OrchestratedSessionSnapshot> = emptyMap()

    var uiState by mutableStateOf(ReplyEditorUiState())
        private set

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    fun updateSpeechStates(states: Map<String, SessionSpeechProcessingState>) {
        speechStatesBySession = states
        recomputeUiState()
    }

    fun updateWisprBridgeStates(states: Map<String, WisprAcousticBridgeState>) {
        wisprStatesBySession = states
        recomputeUiState()
    }

    fun updateOrchestratedSnapshots(snapshots: Map<String, OrchestratedSessionSnapshot>) {
        orchestratedSnapshotsBySession = snapshots
        recomputeUiState()
    }

    fun syncFromRepository(): String? {
        val sessions = repository.replySessions.value
        val pendingSessions = sessions.filter {
            it.status == ReplySessionStatus.TRANSFERRING ||
                it.status == ReplySessionStatus.CREATED ||
                it.status == ReplySessionStatus.AWAITING_APPROVAL
        }

        // Detect newly transferred (or backend-bridged) voice sessions from Phase C / D.
        val newlyTransferred = sessions.firstOrNull {
            (it.status == ReplySessionStatus.TRANSFERRING ||
                it.status == ReplySessionStatus.AI_BRIDGING) &&
                knownTransferredSessionIds.add(it.replySessionId)
        }

        var autoOpenSessionId: String? = null
        if (newlyTransferred != null) {
            val currentSelected = _selectedSessionId.value?.let { repository.getReplySession(it) }
            val hasActiveNonTerminalSelection =
                currentSelected != null && !currentSelected.status.isTerminal
            if (!hasActiveNonTerminalSelection) {
                _selectedSessionId.value = newlyTransferred.replySessionId
                autoOpenSessionId = newlyTransferred.replySessionId
                wisprAcousticBridge?.onSelectedSessionChanged(newlyTransferred.replySessionId)
            }
        }

        recomputeUiState()
        return autoOpenSessionId
    }

    fun selectSession(replySessionId: String) {
        if (repository.getReplySession(replySessionId) == null) return
        _selectedSessionId.value = replySessionId
        wisprAcousticBridge?.onSelectedSessionChanged(replySessionId)
        uiState = uiState.copy(
            isPreviewVisible = false,
            previewText = null,
            emptyPreviewNotice = false,
            errorMessage = null,
            successMessage = null,
        )
        recomputeUiState()
    }

    fun onTextFieldValueChange(newValue: TextFieldValue) {
        val sessionId = _selectedSessionId.value ?: return
        val previous = draftsBySessionId[sessionId] ?: TextFieldValue("")
        draftsBySessionId[sessionId] = newValue
        draftRecoveryStore.saveDraft(sessionId, newValue.text)

        val textChanged = newValue.text != previous.text
        uiState = uiState.copy(
            fieldValue = newValue,
            isPreviewVisible = if (textChanged) false else uiState.isPreviewVisible,
            previewText = if (textChanged) null else uiState.previewText,
            emptyPreviewNotice = false,
        )
        recomputeUiState()
    }

    fun clearDraft() {
        val sessionId = _selectedSessionId.value ?: return
        val empty = TextFieldValue("")
        draftsBySessionId[sessionId] = empty
        draftRecoveryStore.removeDraft(sessionId)
        uiState = uiState.copy(
            fieldValue = empty,
            isPreviewVisible = false,
            previewText = null,
            emptyPreviewNotice = false,
        )
        recomputeUiState()
    }

    fun previewDraft() {
        val session = uiState.activeSession ?: return
        if (session.status.isTerminal) return

        val text = uiState.fieldValue.text
        if (text.isBlank()) {
            uiState = uiState.copy(
                isPreviewVisible = false,
                previewText = null,
                emptyPreviewNotice = true,
            )
            recomputeUiState()
            return
        }

        uiState = uiState.copy(
            isPreviewVisible = true,
            previewText = text,
            emptyPreviewNotice = false,
        )
        recomputeUiState()
    }

    fun returnToEditFromPreview() {
        uiState = uiState.copy(
            isPreviewVisible = false,
            emptyPreviewNotice = false,
        )
        recomputeUiState()
    }

    fun markSendingStarted() {
        uiState = uiState.copy(
            isSending = true,
            errorMessage = null,
            successMessage = null,
        )
        recomputeUiState()
    }

    fun applyDeliveryResult(result: ReplyDeliveryResultPayload) {
        if (result.replySessionId != _selectedSessionId.value) return
        if (result.success) {
            draftsBySessionId.remove(result.replySessionId)
            draftRecoveryStore.removeDraft(result.replySessionId)
            uiState = uiState.copy(
                isSending = false,
                isPreviewVisible = false,
                previewText = null,
                errorMessage = null,
                successMessage = "Reply delivered to ${uiState.activeSession?.senderDisplayName ?: "WhatsApp"}.",
            )
        } else {
            // Keep fieldValue text intact for user recovery!
            uiState = uiState.copy(
                isSending = false,
                isPreviewVisible = false,
                errorMessage = result.errorMessage ?: "Failed to deliver WhatsApp reply.",
                successMessage = null,
            )
        }
        recomputeUiState()
    }

    fun cancelActiveSession(): Result<ReplySession> {
        val session = uiState.activeSession
            ?: return Result.failure(IllegalStateException("No active reply session to cancel."))
        wisprAcousticBridge?.cancelSessionBridge(session.replySessionId)
        val result = editorCoordinator.cancelFromEditor(session.replySessionId)
        draftsBySessionId.remove(session.replySessionId)
        draftRecoveryStore.removeDraft(session.replySessionId)
        _selectedSessionId.value = null
        uiState = ReplyEditorUiState()
        recomputeUiState()
        return result
    }

    fun clearSelection() {
        _selectedSessionId.value = null
        wisprAcousticBridge?.onSelectedSessionChanged(null)
        uiState = ReplyEditorUiState()
        recomputeUiState()
    }

    private fun recomputeUiState() {
        val sessionId = _selectedSessionId.value
        val allSessions = repository.replySessions.value
        val session = sessionId?.let { repository.getReplySession(it) }

        if (session == null) {
            uiState = ReplyEditorUiState(
                otherPendingSessions = allSessions.filter { !it.status.isTerminal },
                status = ReplyEditorStatus.NO_SESSION,
            )
            return
        }

        val otherPending = allSessions.filter {
            it.replySessionId != session.replySessionId && !it.status.isTerminal
        }
        val storedDraft = draftsBySessionId[session.replySessionId]
            ?: draftRecoveryStore.getDraft(session.replySessionId)?.let { recovered ->
                TextFieldValue(recovered, TextRange(recovered.length)).also {
                    draftsBySessionId[session.replySessionId] = it
                }
            }
            ?: TextFieldValue("")
        val linkedNotification = repository.getNotification(session.notificationKey)
        val validation = editorCoordinator.validateSessionForEditing(session.replySessionId)

        val derivedStatus: ReplyEditorStatus
        val derivedError: String?
        val canSend: Boolean

        when {
            uiState.isSending || session.status == ReplySessionStatus.SENDING -> {
                derivedStatus = ReplyEditorStatus.SENDING
                derivedError = null
                canSend = false
            }

            session.status == ReplySessionStatus.SENT -> {
                derivedStatus = ReplyEditorStatus.SENT
                derivedError = null
                canSend = false
            }

            session.status == ReplySessionStatus.CANCELLED -> {
                derivedStatus = ReplyEditorStatus.CANCELLED
                derivedError = session.failureReason ?: "Reply session was cancelled."
                canSend = false
            }

            session.status == ReplySessionStatus.FAILED -> {
                derivedStatus = ReplyEditorStatus.DELIVERY_FAILED
                derivedError = uiState.errorMessage ?: session.failureReason ?: "Reply session failed."
                canSend = false
            }

            validation is EditorSessionValidation.Invalid -> {
                derivedStatus = ReplyEditorStatus.NOTIFICATION_UNAVAILABLE
                derivedError = validation.reason
                canSend = false
            }

            uiState.isPreviewVisible && storedDraft.text.isNotBlank() -> {
                derivedStatus = ReplyEditorStatus.PREVIEW_READY
                derivedError = uiState.errorMessage
                canSend = true
            }

            storedDraft.text.isNotBlank() -> {
                derivedStatus = ReplyEditorStatus.REPLY_TEXT_AVAILABLE
                derivedError = uiState.errorMessage
                canSend = true
            }

            else -> {
                derivedStatus = ReplyEditorStatus.WAITING_FOR_REPLY_TEXT
                derivedError = uiState.errorMessage
                canSend = false
            }
        }

        val speechState = speechStatesBySession[session.replySessionId]
            ?: if (session.audioByteSize != null && session.status == ReplySessionStatus.TRANSFERRING) {
                SessionSpeechProcessingState(
                    replySessionId = session.replySessionId,
                    stage = SpeechBridgeStage.AUDIO_RECEIVED,
                    statusDetail = "Watch audio cached on phone.",
                    updatedAtMillis = session.updatedAtMillis,
                )
            } else {
                null
            }

        val wisprBridgeState = wisprStatesBySession[session.replySessionId]
            ?: wisprAcousticBridge?.getStateForSession(session.replySessionId)
        val orchestratedSnapshot = orchestratedSnapshotsBySession[session.replySessionId]
        val orchestratedStage = orchestratedSnapshot?.workflowStage
        val canRetryBackend = orchestratedSnapshot?.canRetrySpeechBackend ?: (
            !session.status.isTerminal &&
                validation is EditorSessionValidation.Valid &&
                (speechState?.stage == SpeechBridgeStage.SERVICE_UNAVAILABLE ||
                    speechState?.stage == SpeechBridgeStage.FAILED)
            )

        uiState = uiState.copy(
            activeSession = session,
            notification = linkedNotification,
            otherPendingSessions = otherPending,
            speechProcessingState = speechState,
            wisprBridgeState = wisprBridgeState,
            workflowStage = orchestratedStage,
            canRetrySpeechBackend = canRetryBackend,
            fieldValue = storedDraft,
            canApproveAndSend = canSend,
            status = derivedStatus,
            errorMessage = derivedError,
        )
    }
}

class ReplyEditorViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val repository = FlowBridgeServiceLocator.notificationRepository
    private val speechCoordinator = FlowBridgeServiceLocator.getSpeechProcessingCoordinator(application)
    private val wisprAcousticBridge = FlowBridgeServiceLocator.getWisprAcousticBridge(application)
    private val sessionOrchestrator = FlowBridgeServiceLocator.getSessionOrchestrator(application)
    private val wearDataLayerManager = FlowBridgeServiceLocator.getWearDataLayerManager(application)
    val store: ReplyEditorSessionStore = FlowBridgeServiceLocator.getReplyEditorStore(application)

    private val _autoOpenSessionEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val autoOpenSessionEvents: SharedFlow<String> = _autoOpenSessionEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.replySessions.collectLatest {
                val autoOpenId = store.syncFromRepository()
                if (autoOpenId != null) {
                    _autoOpenSessionEvents.tryEmit(autoOpenId)
                }
            }
        }
        viewModelScope.launch {
            repository.notifications.collectLatest {
                store.syncFromRepository()
            }
        }
        viewModelScope.launch {
            speechCoordinator.sessionStates.collectLatest { states ->
                store.updateSpeechStates(states)
                store.uiState.activeSession?.replySessionId?.let { activeId ->
                    if (states[activeId]?.ttsAudioRecord != null) {
                        wisprAcousticBridge.refreshSessionAvailability(activeId)
                    }
                }
            }
        }
        viewModelScope.launch {
            wisprAcousticBridge.bridgeStates.collectLatest { states ->
                store.updateWisprBridgeStates(states)
            }
        }
        viewModelScope.launch {
            sessionOrchestrator.sessionSnapshots.collectLatest { snapshots ->
                store.updateOrchestratedSnapshots(snapshots)
            }
        }
    }

    fun selectSession(replySessionId: String) {
        store.selectSession(replySessionId)
    }

    fun onValueChange(newValue: TextFieldValue) {
        store.onTextFieldValueChange(newValue)
    }

    fun clear() {
        store.clearDraft()
    }

    fun preview() {
        store.previewDraft()
    }

    fun returnToEdit() {
        store.returnToEditFromPreview()
    }

    fun approveAndSend() {
        val snapshot = store.uiState
        val session = snapshot.activeSession ?: return
        if (!snapshot.canApproveAndSend || snapshot.isSending) return

        val text = snapshot.fieldValue.text
        store.markSendingStarted()

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                sessionOrchestrator.approveAndSendReply(
                    replySessionId = session.replySessionId,
                    notificationKey = session.notificationKey,
                    replyText = text,
                )
            }
            store.applyDeliveryResult(result)
            notifyConnectedWatchNodes(result)
        }
    }

    fun retrySpeechBridge() {
        val sessionId = store.uiState.activeSession?.replySessionId ?: return
        sessionOrchestrator.retryRecoverableSpeechAsync(sessionId)
    }

    fun playWisprBridgeAudio() {
        val sessionId = store.uiState.activeSession?.replySessionId ?: return
        wisprAcousticBridge.startManualPlayback(sessionId)
    }

    fun pauseWisprBridgeAudio() {
        val sessionId = store.uiState.activeSession?.replySessionId ?: return
        wisprAcousticBridge.pauseManualPlayback(sessionId)
    }

    fun resumeWisprBridgeAudio() {
        val sessionId = store.uiState.activeSession?.replySessionId ?: return
        wisprAcousticBridge.resumeManualPlayback(sessionId)
    }

    fun stopWisprBridgeAudio() {
        val sessionId = store.uiState.activeSession?.replySessionId ?: return
        wisprAcousticBridge.stopManualPlayback(sessionId)
    }

    fun onAppBackgrounded() {
        wisprAcousticBridge.onAppBackgrounded()
    }

    fun cancelSession() {
        val sessionId = store.uiState.activeSession?.replySessionId
        store.cancelActiveSession()
        if (sessionId != null) {
            viewModelScope.launch {
                sessionOrchestrator.cancelReplySession(sessionId, "Cancelled in FlowBridge Reply Editor")
            }
        }
    }

    fun doneAfterCompletion() {
        val sessionId = store.uiState.activeSession?.replySessionId
        store.clearSelection()
        if (sessionId != null) {
            wisprAcousticBridge.cancelSessionBridge(sessionId)
            speechCoordinator.cleanupCompletedSession(sessionId)
        }
    }

    override fun onCleared() {
        wisprAcousticBridge.onAppBackgrounded()
        super.onCleared()
    }

    private suspend fun notifyConnectedWatchNodes(result: ReplyDeliveryResultPayload) {
        val nodes = wearDataLayerManager.refreshConnectionState()
        val command = if (result.success) WearCommand.REPLY_SENT else WearCommand.REPLY_FAILED
        nodes.forEach { node ->
            wearDataLayerManager.sendCommand(
                nodeId = node.id,
                command = command,
                serializer = ReplyDeliveryResultPayload.serializer(),
                payload = result,
            )
        }
    }
}
