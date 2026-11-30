package com.flowbridge.companion.wear.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowbridge.companion.wear.audio.RecordedAudioArtifact
import com.flowbridge.companion.wear.audio.WearVoiceRecorder
import com.flowbridge.companion.wear.data.PhoneConnectionState
import com.flowbridge.companion.wear.data.WatchReplyFlowState
import com.flowbridge.companion.wear.data.WatchServiceLocator
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.SubmitDraftReplyRequest
import com.flowbridge.shared.protocol.WearDataPaths
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class WatchUiState(
    val phoneConnection: PhoneConnectionState = PhoneConnectionState(),
    val notifications: List<SharedNotificationSummary> = emptyList(),
    val selectedNotification: SharedNotificationSummary? = null,
    val replyFlowState: WatchReplyFlowState = WatchReplyFlowState.Idle,
)

/**
 * Coordinates Wear OS UI state, AudioRecord voice capture, Data Layer requests, and timeouts.
 */
class WatchViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val repository = WatchServiceLocator.repository
    private val dataLayerClient = WatchServiceLocator.getDataLayerClient(application)
    private val voiceRecorder = WearVoiceRecorder(application)
    private val selectedNotificationKey = MutableStateFlow<String?>(null)
    private var timeoutJob: Job? = null
    private var activeRecordingSessionId: String? = null
    private var activeAudioFile: File? = null

    val uiState: StateFlow<WatchUiState> = combine(
        repository.phoneConnection,
        repository.notifications,
        selectedNotificationKey,
        repository.replyFlowState,
    ) { connection, notifications, selectedKey, replyState ->
        WatchUiState(
            phoneConnection = connection,
            notifications = notifications,
            selectedNotification = selectedKey?.let { key ->
                notifications.firstOrNull { it.notificationKey == key }
            },
            replyFlowState = replyState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WatchUiState(
            phoneConnection = PhoneConnectionState(localApplicationId = application.packageName),
        ),
    )

    fun refreshFromPhone() {
        viewModelScope.launch {
            dataLayerClient.hydrateFromDataLayerAndRequestRefresh()
        }
    }

    fun selectNotification(notificationKey: String) {
        selectedNotificationKey.value = notificationKey
    }

    fun hasMicrophonePermission(): Boolean = voiceRecorder.hasMicrophonePermission()

    fun onMicrophonePermissionDenied(notification: SharedNotificationSummary) {
        repository.setStartingSession(notification.notificationKey, notification.senderName, isVoiceMode = true)
        repository.failActiveFlow("Microphone permission is required for Voice Reply. Enable it in Wear Settings or use Text Reply.")
    }

    fun startVoiceReply(notification: SharedNotificationSummary) {
        if (!notification.isReplyAvailable) {
            repository.setStartingSession(notification.notificationKey, notification.senderName, isVoiceMode = true)
            repository.failActiveFlow("This WhatsApp notification does not support direct replies.")
            return
        }
        if (!voiceRecorder.hasMicrophonePermission()) {
            onMicrophonePermissionDenied(notification)
            return
        }
        if (voiceRecorder.isRecording()) {
            repository.setStartingSession(notification.notificationKey, notification.senderName, isVoiceMode = true)
            repository.failActiveFlow("A voice recording is already in progress.")
            return
        }

        repository.setStartingSession(
            notificationKey = notification.notificationKey,
            senderName = notification.senderName,
            isVoiceMode = true,
        )
        armCommandTimeout("Phone did not respond to voice reply session request.")

        viewModelScope.launch {
            val result = dataLayerClient.sendStartReply(
                StartReplyRequest(
                    notificationId = notification.notificationId,
                    notificationKey = notification.notificationKey,
                    requestedAtMillis = System.currentTimeMillis(),
                ),
            )
            if (result.isFailure) {
                cancelTimeout()
                repository.failActiveFlow(
                    result.exceptionOrNull()?.message ?: "Unable to contact phone companion.",
                )
            }
        }
    }

    fun startReply(notification: SharedNotificationSummary) {
        if (!notification.isReplyAvailable) {
            repository.setStartingSession(notification.notificationKey, notification.senderName, isVoiceMode = false)
            repository.failActiveFlow("This WhatsApp notification does not support direct replies.")
            return
        }

        repository.setStartingSession(
            notificationKey = notification.notificationKey,
            senderName = notification.senderName,
            isVoiceMode = false,
        )
        armCommandTimeout("Phone did not respond to reply session request.")

        viewModelScope.launch {
            val result = dataLayerClient.sendStartReply(
                StartReplyRequest(
                    notificationId = notification.notificationId,
                    notificationKey = notification.notificationKey,
                    requestedAtMillis = System.currentTimeMillis(),
                ),
            )
            if (result.isFailure) {
                cancelTimeout()
                repository.failActiveFlow(
                    result.exceptionOrNull()?.message ?: "Unable to contact phone companion.",
                )
            }
        }
    }

    fun stopAndTransferRecording() {
        val current = repository.replyFlowState.value as? WatchReplyFlowState.RecordingVoice ?: return
        if (current.isStopping) return

        repository.setStoppingRecording()
        viewModelScope.launch {
            val artifactResult = voiceRecorder.stopAndFinalize(current.replySessionId)
            artifactResult
                .onSuccess { artifact ->
                    transferRecordedArtifact(current, artifact)
                }
                .onFailure { error ->
                    activeRecordingSessionId = null
                    activeAudioFile = null
                    repository.failActiveFlow(error.message ?: "Voice recording failed.")
                    sendCancelNotice(current.replySessionId, error.message ?: "Recording failed on watch")
                }
        }
    }

    private fun transferRecordedArtifact(
        recordingState: WatchReplyFlowState.RecordingVoice,
        artifact: RecordedAudioArtifact,
    ) {
        activeAudioFile = artifact.file
        repository.setTransferringAudio(
            byteSize = artifact.byteSize,
            durationMillis = artifact.durationMillis,
        )
        armCommandTimeout(
            "Timed out waiting for phone confirmation of voice transfer.",
            timeoutMs = AUDIO_TRANSFER_TIMEOUT_MS,
        )

        viewModelScope.launch {
            val payload = AudioReadyPayload(
                replySessionId = recordingState.replySessionId,
                assetDataPath = WearDataPaths.audioPathForSession(recordingState.replySessionId),
                sampleRateHz = WavAudioSpec.SAMPLE_RATE_HZ,
                channelCount = WavAudioSpec.CHANNEL_COUNT,
                encodingBitDepth = WavAudioSpec.BITS_PER_SAMPLE,
                notificationKey = recordingState.notificationKey,
                senderName = recordingState.senderName,
                durationMillis = artifact.durationMillis,
                byteSize = artifact.byteSize,
                mimeType = WavAudioSpec.MIME_TYPE,
            )
            val transferResult = dataLayerClient.transferAudioForSession(artifact.file, payload)
            if (transferResult.isFailure) {
                cancelTimeout()
                dataLayerClient.cleanupSessionAudio(recordingState.replySessionId, artifact.file)
                activeAudioFile = null
                activeRecordingSessionId = null
                repository.failActiveFlow(
                    transferResult.exceptionOrNull()?.message ?: "Audio transfer to phone failed.",
                )
            }
        }
    }

    fun updateDraftText(text: String) {
        repository.updateDraftText(text)
    }

    fun submitDraftForApproval() {
        val current = repository.replyFlowState.value as? WatchReplyFlowState.Composing ?: return
        val trimmed = current.draftText.trim()
        if (trimmed.isEmpty()) return

        repository.setPreparingApproval(trimmed)
        armCommandTimeout("Timed out preparing reply review on phone.")

        viewModelScope.launch {
            val result = dataLayerClient.sendSubmitDraft(
                SubmitDraftReplyRequest(
                    replySessionId = current.replySessionId,
                    notificationKey = current.notificationKey,
                    draftText = trimmed,
                    submittedAtMillis = System.currentTimeMillis(),
                ),
            )
            if (result.isFailure) {
                cancelTimeout()
                repository.failActiveFlow(
                    result.exceptionOrNull()?.message ?: "Failed to prepare reply on phone.",
                )
            }
        }
    }

    fun approveAndSendReply() {
        val current = repository.replyFlowState.value as? WatchReplyFlowState.AwaitingApproval ?: return
        val text = current.approvedCandidateText.trim()
        if (text.isEmpty()) return

        repository.setSending(
            replySessionId = current.replySessionId,
            notificationKey = current.notificationKey,
            senderName = current.senderName,
            text = text,
        )
        armCommandTimeout("Timed out waiting for WhatsApp delivery confirmation.")

        viewModelScope.launch {
            val result = dataLayerClient.sendApprovedReply(
                SendReplyRequest(
                    replySessionId = current.replySessionId,
                    notificationKey = current.notificationKey,
                    approvedText = text,
                    approvedAtMillis = System.currentTimeMillis(),
                ),
            )
            if (result.isFailure) {
                cancelTimeout()
                repository.failActiveFlow(
                    result.exceptionOrNull()?.message ?: "Failed sending reply request to phone.",
                )
            }
        }
    }

    fun cancelActiveReply(reason: String = "Cancelled on watch") {
        cancelTimeout()
        val sessionId = repository.currentSessionId()
        voiceRecorder.cancelRecording()
        val fileToDelete = activeAudioFile
        activeAudioFile = null
        activeRecordingSessionId = null
        repository.clearReplyFlow()

        if (!sessionId.isNullOrBlank()) {
            viewModelScope.launch {
                dataLayerClient.cleanupSessionAudio(sessionId, fileToDelete)
                sendCancelNotice(sessionId, reason)
            }
        } else {
            voiceRecorder.deleteTempFile(fileToDelete)
        }
    }

    fun dismissReplyFlow() {
        cancelTimeout()
        val sessionId = repository.currentSessionId()
        val fileToDelete = activeAudioFile
        activeAudioFile = null
        activeRecordingSessionId = null
        repository.clearReplyFlow()

        if (!sessionId.isNullOrBlank()) {
            viewModelScope.launch {
                dataLayerClient.cleanupSessionAudio(sessionId, fileToDelete)
            }
        } else {
            voiceRecorder.deleteTempFile(fileToDelete)
        }
    }

    fun onReplyStateChanged(state: WatchReplyFlowState) {
        when (state) {
            is WatchReplyFlowState.RecordingVoice -> {
                cancelTimeout()
                if (!state.isStopping && activeRecordingSessionId != state.replySessionId) {
                    activeRecordingSessionId = state.replySessionId
                    beginAudioCapture(state)
                }
            }

            is WatchReplyFlowState.Composing,
            is WatchReplyFlowState.AwaitingApproval -> cancelTimeout()

            is WatchReplyFlowState.PhoneWorkflowProgress -> cancelTimeout()

            is WatchReplyFlowState.AudioReceivedOnPhone,
            is WatchReplyFlowState.Completed -> {
                cancelTimeout()
                activeRecordingSessionId = null
                val fileToDelete = activeAudioFile
                activeAudioFile = null
                val sessionId = repository.currentSessionId(state)
                if (!sessionId.isNullOrBlank()) {
                    viewModelScope.launch {
                        dataLayerClient.cleanupSessionAudio(sessionId, fileToDelete)
                    }
                } else {
                    voiceRecorder.deleteTempFile(fileToDelete)
                }
            }

            WatchReplyFlowState.Idle -> {
                cancelTimeout()
                activeRecordingSessionId = null
            }

            else -> Unit
        }
    }

    private fun beginAudioCapture(state: WatchReplyFlowState.RecordingVoice) {
        val startResult = voiceRecorder.startRecording(
            scope = viewModelScope,
            replySessionId = state.replySessionId,
            onDurationTick = { durationMs ->
                repository.updateRecordingDuration(durationMs)
            },
            onMaxDurationReached = { artifact ->
                val latest = repository.replyFlowState.value as? WatchReplyFlowState.RecordingVoice
                if (latest != null && latest.replySessionId == state.replySessionId) {
                    transferRecordedArtifact(latest, artifact)
                } else {
                    voiceRecorder.deleteTempFile(artifact.file)
                }
            },
            onFailure = { errorMessage ->
                activeRecordingSessionId = null
                activeAudioFile = null
                repository.failActiveFlow(errorMessage)
                sendCancelNotice(state.replySessionId, errorMessage)
            },
        )

        if (startResult.isFailure) {
            activeRecordingSessionId = null
            val message = startResult.exceptionOrNull()?.message ?: "Unable to start microphone."
            repository.failActiveFlow(message)
            sendCancelNotice(state.replySessionId, message)
            return
        }

        viewModelScope.launch {
            dataLayerClient.sendRecordingStarted(
                RecordingStartedPayload(
                    replySessionId = state.replySessionId,
                    notificationKey = state.notificationKey,
                    startedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun sendCancelNotice(sessionId: String, reason: String) {
        viewModelScope.launch {
            dataLayerClient.sendCancelReply(
                CancelReplyRequest(
                    replySessionId = sessionId,
                    reason = reason,
                    cancelledAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun armCommandTimeout(
        timeoutMessage: String,
        timeoutMs: Long = COMMAND_RESPONSE_TIMEOUT_MS,
    ) {
        timeoutJob?.cancel()
        timeoutJob = viewModelScope.launch {
            delay(timeoutMs)
            val current = repository.replyFlowState.value
            if (current is WatchReplyFlowState.StartingSession ||
                current is WatchReplyFlowState.TransferringAudio ||
                current is WatchReplyFlowState.PreparingApproval ||
                current is WatchReplyFlowState.Sending
            ) {
                repository.failActiveFlow(timeoutMessage)
            }
        }
    }

    private fun cancelTimeout() {
        timeoutJob?.cancel()
        timeoutJob = null
    }

    override fun onCleared() {
        voiceRecorder.cancelRecording()
        voiceRecorder.deleteTempFile(activeAudioFile)
        super.onCleared()
    }

    private companion object {
        const val COMMAND_RESPONSE_TIMEOUT_MS = 12_000L
        const val AUDIO_TRANSFER_TIMEOUT_MS = 20_000L
    }
}
