package com.flowbridge.companion.orchestration

import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.TtsBridgeAudioRecord
import com.flowbridge.companion.audio.TtsBridgeStorage
import com.flowbridge.companion.audio.TtsPlaybackBridge
import com.flowbridge.companion.audio.TtsPlaybackSnapshot
import com.flowbridge.companion.audio.TtsPlaybackState
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.companion.reply.PhoneAudioTransferCoordinator
import com.flowbridge.companion.reply.ReplyEditorCoordinator
import com.flowbridge.companion.reply.SessionSpeechProcessingState
import com.flowbridge.companion.reply.SpeechBridgeStage
import com.flowbridge.companion.reply.SpeechProcessingCoordinator
import com.flowbridge.companion.wispr.WisprAcousticBridge
import com.flowbridge.companion.wispr.WisprAcousticBridgeState
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified, honest workflow stages displayed across Dashboard and Reply Editor.
 */
enum class WorkflowSessionStage(val label: String) {
    NOTIFICATION_RECEIVED("Notification received"),
    RECORDING("Recording"),
    TRANSFERRING_AUDIO("Transferring audio"),
    AUDIO_RECEIVED("Audio received"),
    SPEECH_BACKEND_PROCESSING("Speech backend processing"),
    INTERMEDIATE_TRANSCRIPT_READY("Intermediate transcript ready"),
    TTS_AUDIO_READY("TTS audio ready"),
    EXPERIMENTAL_PLAYBACK("Experimental playback"),
    WAITING_FOR_REPLY_TEXT("Waiting for reply text"),
    AWAITING_USER_APPROVAL("Awaiting user approval"),
    SENDING("Sending"),
    SENT("Sent"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    NOTIFICATION_UNAVAILABLE("Notification unavailable"),
}

/**
 * Single coherent, session-bound view unifying notification context, watch audio,
 * speech backend status, TTS storage/playback, Wispr acoustic bridge, draft text,
 * and final WhatsApp approval/delivery status.
 */
data class OrchestratedSessionSnapshot(
    val replySessionId: String,
    val notificationKey: String,
    val senderDisplayName: String,
    val notificationPreview: String?,
    val isNotificationAvailable: Boolean,
    val watchAudioByteSize: Long?,
    val watchAudioDurationMillis: Long?,
    val cachedWatchAudioPath: String?,
    val speechStage: SpeechBridgeStage?,
    val intermediateTranscript: String?,
    val ttsAudioRecord: TtsBridgeAudioRecord?,
    val playbackSnapshot: TtsPlaybackSnapshot?,
    val wisprBridgeState: WisprAcousticBridgeState?,
    val draftText: String,
    val sessionStatus: ReplySessionStatus,
    val workflowStage: WorkflowSessionStage,
    val failureOrCancelReason: String?,
    val backendErrorMessage: String?,
    val canRetrySpeechBackend: Boolean,
    val updatedAtMillis: Long,
)

/**
 * Central Phase F coordinator connecting Phases A–E4 for each replySessionId without
 * merging drafts, audio, transcripts, or notification handles across sessions.
 */
class FlowBridgeSessionOrchestrator(
    private val repository: NotificationRepository,
    private val audioStorageManager: AudioStorageManager,
    private val ttsBridgeStorage: TtsBridgeStorage,
    private val audioTransferCoordinator: PhoneAudioTransferCoordinator,
    private val speechProcessingCoordinator: SpeechProcessingCoordinator,
    private val ttsPlaybackBridge: TtsPlaybackBridge,
    private val wisprAcousticBridge: WisprAcousticBridge,
    private val replyEditorCoordinator: ReplyEditorCoordinator,
    private val draftRecoveryStore: DraftRecoveryStore,
    private val actionVerifier: (NotificationActionRecord) -> Boolean = { it.hasValidSystemHandles },
    private val watchStatusNotifier: suspend (ProcessingStatusPayload) -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private val _sessionSnapshots = MutableStateFlow<Map<String, OrchestratedSessionSnapshot>>(emptyMap())
    val sessionSnapshots: StateFlow<Map<String, OrchestratedSessionSnapshot>> = _sessionSnapshots.asStateFlow()

    private val inFlightAudioTransfers = ConcurrentHashMap.newKeySet<String>()

    init {
        refreshSnapshots()
        scope.launch {
            combine(
                listOf(
                    repository.notifications,
                    repository.replySessions,
                    speechProcessingCoordinator.sessionStates,
                    ttsPlaybackBridge.playbackStates,
                    wisprAcousticBridge.bridgeStates,
                    draftRecoveryStore.drafts,
                ),
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                val notifications = values[0] as List<WhatsAppNotificationRecord>
                @Suppress("UNCHECKED_CAST")
                val sessions = values[1] as List<ReplySession>
                @Suppress("UNCHECKED_CAST")
                val speechStates = values[2] as Map<String, SessionSpeechProcessingState>
                @Suppress("UNCHECKED_CAST")
                val playbackStates = values[3] as Map<String, TtsPlaybackSnapshot>
                @Suppress("UNCHECKED_CAST")
                val wisprStates = values[4] as Map<String, WisprAcousticBridgeState>
                @Suppress("UNCHECKED_CAST")
                val drafts = values[5] as Map<String, String>
                computeSnapshotMap(
                    notifications = notifications,
                    sessions = sessions,
                    speechStates = speechStates,
                    playbackStates = playbackStates,
                    wisprStates = wisprStates,
                    drafts = drafts,
                )
            }.collect { map ->
                _sessionSnapshots.value = map
            }
        }
    }

    fun refreshSnapshots(): Map<String, OrchestratedSessionSnapshot> {
        val map = computeSnapshotMap(
            notifications = repository.notifications.value,
            sessions = repository.replySessions.value,
            speechStates = speechProcessingCoordinator.sessionStates.value,
            playbackStates = ttsPlaybackBridge.playbackStates.value,
            wisprStates = wisprAcousticBridge.bridgeStates.value,
            drafts = draftRecoveryStore.drafts.value,
        )
        _sessionSnapshots.value = map
        return map
    }

    fun snapshotFor(replySessionId: String): OrchestratedSessionSnapshot? =
        refreshSnapshots()[replySessionId]

    fun onWatchRecordingStarted(payload: RecordingStartedPayload): Result<ReplySession> {
        val res = audioTransferCoordinator.onRecordingStarted(payload)
        refreshSnapshots()
        return res
    }

    suspend fun handleWatchAudioReady(
        payload: AudioReadyPayload,
        fetchAssetBytes: suspend (String) -> Result<ByteArray>,
        autoStartSpeechBackend: Boolean = true,
    ): AudioTransferResultPayload {
        val now = clock()
        if (payload.replySessionId.isBlank()) {
            return AudioTransferResultPayload(
                replySessionId = "",
                notificationKey = payload.notificationKey,
                senderName = payload.senderName,
                success = false,
                errorMessage = "Missing replySessionId in AUDIO_READY payload.",
                completedAtMillis = now,
            )
        }

        // Prevent duplicate simultaneous Asset reads / DataItem polling for the same session.
        if (!inFlightAudioTransfers.add(payload.replySessionId)) {
            return AudioTransferResultPayload(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                senderName = payload.senderName,
                success = false,
                errorMessage = "Duplicate audio transfer already in progress for this session.",
                completedAtMillis = now,
            )
        }

        return try {
            val preCheckSession = repository.getReplySession(payload.replySessionId)
            if (preCheckSession == null || preCheckSession.status != ReplySessionStatus.RECORDING) {
                return audioTransferCoordinator.receiveAudioForSession(payload, null)
            }

            val assetBytes = fetchAssetBytes(payload.assetDataPath).getOrElse { error ->
                val result = audioTransferCoordinator.receiveAudioForSession(payload, null)
                refreshSnapshots()
                return result.copy(errorMessage = error.message ?: result.errorMessage)
            }

            val transferResult = audioTransferCoordinator.receiveAudioForSession(payload, assetBytes)
            if (transferResult.success) {
                speechProcessingCoordinator.onWatchAudioStored(payload.replySessionId)
                refreshSnapshots()
                if (autoStartSpeechBackend) {
                    launchBackendSpeechAndNotifyWatch(payload.replySessionId)
                }
            } else {
                refreshSnapshots()
            }
            transferResult
        } finally {
            inFlightAudioTransfers.remove(payload.replySessionId)
        }
    }

    fun launchBackendSpeechAndNotifyWatch(replySessionId: String): Job? {
        return scope.launch {
            runSpeechProcessingAndNotifyWatch(replySessionId)
        }
    }

    suspend fun runSpeechProcessingAndNotifyWatch(replySessionId: String): SessionSpeechProcessingState {
        watchStatusNotifier(
            ProcessingStatusPayload(
                replySessionId = replySessionId,
                status = ReplySessionStatus.AI_BRIDGING,
                detail = "Uploading watch audio to speech backend...",
                updatedAtMillis = clock(),
            ),
        )
        val resultState = speechProcessingCoordinator.processSessionAudio(replySessionId)
        emitSpeechResultToWatch(replySessionId, resultState)
        refreshSnapshots()
        return resultState
    }

    suspend fun retryRecoverableSpeech(replySessionId: String): SessionSpeechProcessingState {
        val result = speechProcessingCoordinator.retrySessionAudio(replySessionId)
        emitSpeechResultToWatch(replySessionId, result)
        refreshSnapshots()
        return result
    }

    fun retryRecoverableSpeechAsync(replySessionId: String): Job? {
        if (!speechProcessingCoordinator.canRetrySession(replySessionId)) {
            return null
        }
        return scope.launch {
            retryRecoverableSpeech(replySessionId)
        }
    }

    fun onDraftChanged(replySessionId: String, draftText: String) {
        draftRecoveryStore.saveDraft(replySessionId, draftText)
        refreshSnapshots()
    }

    fun approveAndSendReply(
        replySessionId: String,
        notificationKey: String,
        replyText: String,
    ): ReplyDeliveryResultPayload {
        wisprAcousticBridge.stopManualPlayback(replySessionId)
        val result = replyEditorCoordinator.approveAndSendFromEditor(
            replySessionId = replySessionId,
            notificationKey = notificationKey,
            replyText = replyText,
        )
        if (result.success) {
            wisprAcousticBridge.cancelSessionBridge(replySessionId)
            speechProcessingCoordinator.cleanupCompletedSession(replySessionId)
            draftRecoveryStore.removeDraft(replySessionId)
        }
        refreshSnapshots()
        return result
    }

    suspend fun cancelReplySession(
        replySessionId: String,
        reason: String = "Cancelled",
    ) {
        wisprAcousticBridge.cancelSessionBridge(replySessionId)
        speechProcessingCoordinator.cancelAndCleanup(replySessionId)
        replyEditorCoordinator.cancelFromEditor(replySessionId, reason)
        draftRecoveryStore.removeDraft(replySessionId)
        refreshSnapshots()
        watchStatusNotifier(
            ProcessingStatusPayload(
                replySessionId = replySessionId,
                status = ReplySessionStatus.CANCELLED,
                detail = reason,
                updatedAtMillis = clock(),
            ),
        )
    }

    suspend fun onWhatsAppNotificationRemoved(notificationKey: String) {
        val invalidated = invalidateNotificationSync(notificationKey)
        invalidated.forEach { payload ->
            watchStatusNotifier(payload)
        }
    }

    fun handleNotificationRemovedAsync(notificationKey: String): Job {
        val invalidated = invalidateNotificationSync(notificationKey)
        return scope.launch {
            invalidated.forEach { payload ->
                watchStatusNotifier(payload)
            }
        }
    }

    private fun invalidateNotificationSync(notificationKey: String): List<ProcessingStatusPayload> {
        val affectedSessionIds = repository.replySessions.value
            .filter { it.notificationKey == notificationKey }
            .map { it.replySessionId }

        repository.removeNotification(notificationKey, clock())

        val payloads = mutableListOf<ProcessingStatusPayload>()
        affectedSessionIds.forEach { sessionId ->
            val session = repository.getReplySession(sessionId)
            if (session == null || session.status.isTerminal) {
                wisprAcousticBridge.cancelSessionBridge(sessionId)
                speechProcessingCoordinator.cleanupCompletedSession(sessionId)
                payloads += ProcessingStatusPayload(
                    replySessionId = sessionId,
                    status = session?.status ?: ReplySessionStatus.FAILED,
                    detail = "Original WhatsApp notification was dismissed or expired.",
                    updatedAtMillis = clock(),
                )
            }
        }
        refreshSnapshots()
        return payloads
    }

    private suspend fun emitSpeechResultToWatch(
        replySessionId: String,
        resultState: SessionSpeechProcessingState,
    ) {
        val session = repository.getReplySession(replySessionId) ?: return
        val detail = when (resultState.stage) {
            SpeechBridgeStage.PREPARING_AUDIO_BRIDGE ->
                "TTS audio ready on phone. Open Reply Editor to dictate via Wispr & send."
            SpeechBridgeStage.SERVICE_UNAVAILABLE,
            SpeechBridgeStage.FAILED ->
                resultState.errorMessage ?: "Speech backend unavailable; manual dictation still available on phone."
            SpeechBridgeStage.CANCELLED ->
                resultState.statusDetail ?: "Speech processing cancelled."
            else -> resultState.statusDetail ?: resultState.stage.label
        }
        watchStatusNotifier(
            ProcessingStatusPayload(
                replySessionId = replySessionId,
                status = session.status,
                detail = detail,
                updatedAtMillis = clock(),
            ),
        )
    }

    private fun computeSnapshotMap(
        notifications: List<WhatsAppNotificationRecord>,
        sessions: List<ReplySession>,
        speechStates: Map<String, SessionSpeechProcessingState>,
        playbackStates: Map<String, TtsPlaybackSnapshot>,
        wisprStates: Map<String, WisprAcousticBridgeState>,
        drafts: Map<String, String>,
    ): Map<String, OrchestratedSessionSnapshot> {
        val notificationsByKey = notifications.associateBy { it.originalNotificationKey }
        return sessions.associate { session ->
            val notif = notificationsByKey[session.notificationKey]
            val actionRecord = repository.getActionRecord(session.notificationKey)
            val isNotifValid = notif != null &&
                notif.isReplyAvailable &&
                notif.senderName == session.senderDisplayName &&
                actionRecord != null &&
                actionVerifier(actionRecord)

            val speechState = speechStates[session.replySessionId]
            val storedAudio = audioStorageManager.getStoredAudio(session.replySessionId)
            val ttsRecord = speechState?.ttsAudioRecord ?: ttsBridgeStorage.getTtsAudio(session.replySessionId)
            val playback = playbackStates[session.replySessionId]
            val wisprState = wisprStates[session.replySessionId]
            val draftText = drafts[session.replySessionId].orEmpty()

            val stage = deriveWorkflowStage(
                session = session,
                isNotificationAvailable = isNotifValid,
                cachedWatchAudioPath = storedAudio?.filePath,
                speechState = speechState,
                ttsRecord = ttsRecord,
                playback = playback,
                draftText = draftText,
            )

            val canRetry = !session.status.isTerminal &&
                isNotifValid &&
                storedAudio != null &&
                (speechState?.stage == SpeechBridgeStage.SERVICE_UNAVAILABLE ||
                    speechState?.stage == SpeechBridgeStage.FAILED)

            val latestUpdated = maxOf(
                session.updatedAtMillis,
                speechState?.updatedAtMillis ?: 0L,
                playback?.updatedAtMillis ?: 0L,
            )

            session.replySessionId to OrchestratedSessionSnapshot(
                replySessionId = session.replySessionId,
                notificationKey = session.notificationKey,
                senderDisplayName = session.senderDisplayName,
                notificationPreview = notif?.messagePreview,
                isNotificationAvailable = isNotifValid,
                watchAudioByteSize = session.audioByteSize ?: storedAudio?.byteSize,
                watchAudioDurationMillis = session.audioDurationMillis ?: storedAudio?.durationMillis,
                cachedWatchAudioPath = storedAudio?.filePath,
                speechStage = speechState?.stage,
                intermediateTranscript = speechState?.intermediateTranscript ?: session.intermediateTranscript,
                ttsAudioRecord = ttsRecord,
                playbackSnapshot = playback,
                wisprBridgeState = wisprState,
                draftText = draftText,
                sessionStatus = session.status,
                workflowStage = stage,
                failureOrCancelReason = session.failureReason,
                backendErrorMessage = speechState?.errorMessage,
                canRetrySpeechBackend = canRetry,
                updatedAtMillis = latestUpdated,
            )
        }
    }

    private fun deriveWorkflowStage(
        session: ReplySession,
        isNotificationAvailable: Boolean,
        cachedWatchAudioPath: String?,
        speechState: SessionSpeechProcessingState?,
        ttsRecord: TtsBridgeAudioRecord?,
        playback: TtsPlaybackSnapshot?,
        draftText: String,
    ): WorkflowSessionStage {
        return when (session.status) {
            ReplySessionStatus.SENT -> WorkflowSessionStage.SENT
            ReplySessionStatus.CANCELLED -> WorkflowSessionStage.CANCELLED
            ReplySessionStatus.SENDING -> WorkflowSessionStage.SENDING
            ReplySessionStatus.FAILED -> {
                val reason = session.failureReason.orEmpty()
                if (!isNotificationAvailable ||
                    reason.contains("notification", ignoreCase = true) ||
                    reason.contains("dismissed", ignoreCase = true) ||
                    reason.contains("action", ignoreCase = true)
                ) {
                    WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
                } else {
                    WorkflowSessionStage.FAILED
                }
            }

            ReplySessionStatus.AWAITING_APPROVAL -> {
                if (!isNotificationAvailable) WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
                else WorkflowSessionStage.AWAITING_USER_APPROVAL
            }

            ReplySessionStatus.RECORDING -> {
                if (!isNotificationAvailable) WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
                else WorkflowSessionStage.RECORDING
            }

            ReplySessionStatus.CREATED -> {
                if (!isNotificationAvailable) WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
                else if (draftText.isNotBlank()) WorkflowSessionStage.WAITING_FOR_REPLY_TEXT
                else WorkflowSessionStage.NOTIFICATION_RECEIVED
            }

            ReplySessionStatus.TRANSFERRING,
            ReplySessionStatus.AI_BRIDGING,
            ReplySessionStatus.WISPR_PROCESSING -> {
                when {
                    !isNotificationAvailable -> WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
                    playback?.state == TtsPlaybackState.PLAYING ||
                        playback?.state == TtsPlaybackState.PAUSED -> WorkflowSessionStage.EXPERIMENTAL_PLAYBACK
                    draftText.isNotBlank() -> WorkflowSessionStage.WAITING_FOR_REPLY_TEXT
                    ttsRecord != null || speechState?.stage == SpeechBridgeStage.PREPARING_AUDIO_BRIDGE ->
                        WorkflowSessionStage.TTS_AUDIO_READY
                    speechState?.stage == SpeechBridgeStage.INTERMEDIATE_TRANSCRIPT_RECEIVED ->
                        WorkflowSessionStage.INTERMEDIATE_TRANSCRIPT_READY
                    speechState?.stage == SpeechBridgeStage.CONNECTING ||
                        speechState?.stage == SpeechBridgeStage.PROCESSING_SPEECH ->
                        WorkflowSessionStage.SPEECH_BACKEND_PROCESSING
                    cachedWatchAudioPath != null || speechState?.stage == SpeechBridgeStage.AUDIO_RECEIVED ->
                        WorkflowSessionStage.AUDIO_RECEIVED
                    session.audioByteSize != null -> WorkflowSessionStage.TRANSFERRING_AUDIO
                    else -> WorkflowSessionStage.WAITING_FOR_REPLY_TEXT
                }
            }
        }
    }
}
