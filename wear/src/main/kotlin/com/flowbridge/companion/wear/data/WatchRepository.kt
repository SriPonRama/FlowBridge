package com.flowbridge.companion.wear.data

import android.content.Context
import com.flowbridge.companion.wear.communication.WatchWearDataLayerClient
import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.PolishedTextPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.ReplySessionCreatedPayload
import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class PhoneConnectionState(
    val isConnected: Boolean = false,
    val connectedNodeName: String? = null,
    val localApplicationId: String = "",
    val lastSyncedAtMillis: Long? = null,
    val errorMessage: String? = null,
)

/**
 * State machine representing the watch-side UI flow for one active reply session
 * (supporting both Phase B plain-text reply and Phase C voice recording + transfer).
 */
sealed interface WatchReplyFlowState {
    data object Idle : WatchReplyFlowState

    data class StartingSession(
        val notificationKey: String,
        val senderName: String,
        val isVoiceMode: Boolean = false,
    ) : WatchReplyFlowState

    data class RecordingVoice(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val durationMillis: Long = 0L,
        val isStopping: Boolean = false,
    ) : WatchReplyFlowState

    data class TransferringAudio(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val byteSize: Long,
        val durationMillis: Long,
    ) : WatchReplyFlowState

    data class AudioReceivedOnPhone(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val message: String,
    ) : WatchReplyFlowState

    data class PhoneWorkflowProgress(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val status: ReplySessionStatus,
        val detail: String,
    ) : WatchReplyFlowState

    data class Composing(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val draftText: String = "",
        val errorMessage: String? = null,
    ) : WatchReplyFlowState

    data class PreparingApproval(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val draftText: String,
    ) : WatchReplyFlowState

    data class AwaitingApproval(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val approvedCandidateText: String,
    ) : WatchReplyFlowState

    data class Sending(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val approvedText: String,
    ) : WatchReplyFlowState

    data class Completed(
        val replySessionId: String,
        val notificationKey: String,
        val senderName: String,
        val success: Boolean,
        val message: String,
    ) : WatchReplyFlowState
}

/**
 * In-memory watch-side repository holding synced notification summaries (never PendingIntents)
 * and the currently active reply session flow.
 */
class WatchRepository {
    private val _notifications = MutableStateFlow<List<SharedNotificationSummary>>(emptyList())
    val notifications: StateFlow<List<SharedNotificationSummary>> = _notifications.asStateFlow()

    private val _phoneConnection = MutableStateFlow(PhoneConnectionState())
    val phoneConnection: StateFlow<PhoneConnectionState> = _phoneConnection.asStateFlow()

    private val _replyFlowState = MutableStateFlow<WatchReplyFlowState>(WatchReplyFlowState.Idle)
    val replyFlowState: StateFlow<WatchReplyFlowState> = _replyFlowState.asStateFlow()

    fun updatePhoneConnection(state: PhoneConnectionState) {
        _phoneConnection.value = state
    }

    fun updateNotifications(
        messages: List<SharedNotificationSummary>,
        syncedAtMillis: Long,
    ) {
        _notifications.value = messages.sortedByDescending { it.receivedTimestampMillis }
        _phoneConnection.value = _phoneConnection.value.copy(
            lastSyncedAtMillis = syncedAtMillis,
            errorMessage = null,
        )
    }

    fun findNotification(notificationKey: String): SharedNotificationSummary? =
        _notifications.value.firstOrNull { it.notificationKey == notificationKey }

    fun setStartingSession(
        notificationKey: String,
        senderName: String,
        isVoiceMode: Boolean = false,
    ) {
        _replyFlowState.value = WatchReplyFlowState.StartingSession(
            notificationKey = notificationKey,
            senderName = senderName,
            isVoiceMode = isVoiceMode,
        )
    }

    fun onSessionCreated(payload: ReplySessionCreatedPayload) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.StartingSession &&
            current.notificationKey == payload.notificationKey
        ) {
            _replyFlowState.value = if (current.isVoiceMode) {
                WatchReplyFlowState.RecordingVoice(
                    replySessionId = payload.replySessionId,
                    notificationKey = payload.notificationKey,
                    senderName = payload.senderName,
                )
            } else {
                WatchReplyFlowState.Composing(
                    replySessionId = payload.replySessionId,
                    notificationKey = payload.notificationKey,
                    senderName = payload.senderName,
                )
            }
        }
    }

    fun updateRecordingDuration(durationMillis: Long) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.RecordingVoice && !current.isStopping) {
            _replyFlowState.value = current.copy(durationMillis = durationMillis)
        }
    }

    fun setStoppingRecording() {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.RecordingVoice) {
            _replyFlowState.value = current.copy(isStopping = true)
        }
    }

    fun setTransferringAudio(byteSize: Long, durationMillis: Long) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.RecordingVoice) {
            _replyFlowState.value = WatchReplyFlowState.TransferringAudio(
                replySessionId = current.replySessionId,
                notificationKey = current.notificationKey,
                senderName = current.senderName,
                byteSize = byteSize,
                durationMillis = durationMillis,
            )
        }
    }

    fun onAudioTransferResult(payload: AudioTransferResultPayload) {
        val current = _replyFlowState.value
        val activeSessionId = currentSessionId(current)
        val activeKey = currentNotificationKey(current)

        val matches = (activeSessionId.isNullOrBlank() || activeSessionId == payload.replySessionId || payload.replySessionId.isBlank()) &&
            (activeKey == null || activeKey == payload.notificationKey || payload.notificationKey.isBlank())

        if (!matches && current is WatchReplyFlowState.Idle) {
            return
        }

        val sender = payload.senderName.ifBlank { currentSenderName(current) }
        if (payload.success) {
            val durationSecs = payload.durationMillis / 1000.0
            val kb = payload.storedByteSize / 1024.0
            val detail = String.format(
                Locale.getDefault(),
                "Voice audio received by phone (%.1fs, %.1f KB) for %s. Continue in FlowBridge on phone (not sent to WhatsApp yet).",
                durationSecs,
                kb,
                sender,
            )
            _replyFlowState.value = WatchReplyFlowState.AudioReceivedOnPhone(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                senderName = sender,
                message = detail,
            )
        } else {
            _replyFlowState.value = WatchReplyFlowState.Completed(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                senderName = sender,
                success = false,
                message = payload.errorMessage ?: "Phone rejected the audio transfer.",
            )
        }
    }

    fun onProcessingStatusUpdate(payload: ProcessingStatusPayload) {
        val current = _replyFlowState.value
        val activeSessionId = currentSessionId(current)
        if (!activeSessionId.isNullOrBlank() && activeSessionId != payload.replySessionId) {
            return
        }

        val sender = currentSenderName(current)
        val notificationKey = currentNotificationKey(current).orEmpty()
        when (payload.status) {
            ReplySessionStatus.FAILED,
            ReplySessionStatus.CANCELLED -> {
                _replyFlowState.value = WatchReplyFlowState.Completed(
                    replySessionId = payload.replySessionId,
                    notificationKey = notificationKey,
                    senderName = sender,
                    success = false,
                    message = payload.detail ?: "Reply session ${payload.status.name.lowercase()}.",
                )
            }

            ReplySessionStatus.SENT -> {
                // Wait for explicit REPLY_SENT payload before showing final delivery confirmation.
                _replyFlowState.value = WatchReplyFlowState.PhoneWorkflowProgress(
                    replySessionId = payload.replySessionId,
                    notificationKey = notificationKey,
                    senderName = sender,
                    status = ReplySessionStatus.SENDING,
                    detail = payload.detail ?: "Confirming WhatsApp delivery...",
                )
            }

            else -> {
                _replyFlowState.value = WatchReplyFlowState.PhoneWorkflowProgress(
                    replySessionId = payload.replySessionId,
                    notificationKey = notificationKey,
                    senderName = sender,
                    status = payload.status,
                    detail = payload.detail ?: "Phone status: ${payload.status.name}",
                )
            }
        }
    }

    fun updateDraftText(draftText: String) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.Composing) {
            _replyFlowState.value = current.copy(draftText = draftText, errorMessage = null)
        }
    }

    fun setPreparingApproval(draftText: String) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.Composing) {
            _replyFlowState.value = WatchReplyFlowState.PreparingApproval(
                replySessionId = current.replySessionId,
                notificationKey = current.notificationKey,
                senderName = current.senderName,
                draftText = draftText,
            )
        }
    }

    fun onPolishedTextReady(payload: PolishedTextPayload) {
        val current = _replyFlowState.value
        val matchesActive = when (current) {
            is WatchReplyFlowState.PreparingApproval -> current.replySessionId == payload.replySessionId
            is WatchReplyFlowState.Composing -> current.replySessionId == payload.replySessionId
            else -> false
        }
        if (matchesActive) {
            _replyFlowState.value = WatchReplyFlowState.AwaitingApproval(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                senderName = payload.senderName,
                approvedCandidateText = payload.polishedText,
            )
        }
    }

    fun setSending(replySessionId: String, notificationKey: String, senderName: String, text: String) {
        _replyFlowState.value = WatchReplyFlowState.Sending(
            replySessionId = replySessionId,
            notificationKey = notificationKey,
            senderName = senderName,
            approvedText = text,
        )
    }

    fun onDeliveryResult(payload: ReplyDeliveryResultPayload) {
        val current = _replyFlowState.value
        val activeSessionId = currentSessionId(current)
        val activeKey = currentNotificationKey(current)

        val matches = (activeSessionId.isNullOrBlank() || activeSessionId == payload.replySessionId || payload.replySessionId.isBlank()) &&
            (activeKey == null || activeKey == payload.notificationKey || payload.notificationKey.isBlank())

        if (!matches && current is WatchReplyFlowState.Idle) {
            return
        }

        val sender = currentSenderName(current)
        _replyFlowState.value = WatchReplyFlowState.Completed(
            replySessionId = payload.replySessionId,
            notificationKey = payload.notificationKey,
            senderName = sender,
            success = payload.success,
            message = if (payload.success) {
                "Reply sent to $sender"
            } else {
                payload.errorMessage ?: "Failed to deliver WhatsApp reply."
            },
        )
    }

    fun failActiveFlow(message: String) {
        val current = _replyFlowState.value
        if (current is WatchReplyFlowState.Idle) return

        _replyFlowState.value = WatchReplyFlowState.Completed(
            replySessionId = currentSessionId(current).orEmpty(),
            notificationKey = currentNotificationKey(current).orEmpty(),
            senderName = currentSenderName(current),
            success = false,
            message = message,
        )
    }

    fun clearReplyFlow() {
        _replyFlowState.value = WatchReplyFlowState.Idle
    }

    fun currentSessionId(state: WatchReplyFlowState = _replyFlowState.value): String? = when (state) {
        is WatchReplyFlowState.RecordingVoice -> state.replySessionId
        is WatchReplyFlowState.TransferringAudio -> state.replySessionId
        is WatchReplyFlowState.AudioReceivedOnPhone -> state.replySessionId
        is WatchReplyFlowState.PhoneWorkflowProgress -> state.replySessionId
        is WatchReplyFlowState.Composing -> state.replySessionId
        is WatchReplyFlowState.PreparingApproval -> state.replySessionId
        is WatchReplyFlowState.AwaitingApproval -> state.replySessionId
        is WatchReplyFlowState.Sending -> state.replySessionId
        is WatchReplyFlowState.Completed -> state.replySessionId
        WatchReplyFlowState.Idle, is WatchReplyFlowState.StartingSession -> null
    }

    private fun currentNotificationKey(state: WatchReplyFlowState): String? = when (state) {
        is WatchReplyFlowState.StartingSession -> state.notificationKey
        is WatchReplyFlowState.RecordingVoice -> state.notificationKey
        is WatchReplyFlowState.TransferringAudio -> state.notificationKey
        is WatchReplyFlowState.AudioReceivedOnPhone -> state.notificationKey
        is WatchReplyFlowState.PhoneWorkflowProgress -> state.notificationKey
        is WatchReplyFlowState.Composing -> state.notificationKey
        is WatchReplyFlowState.PreparingApproval -> state.notificationKey
        is WatchReplyFlowState.AwaitingApproval -> state.notificationKey
        is WatchReplyFlowState.Sending -> state.notificationKey
        is WatchReplyFlowState.Completed -> state.notificationKey
        WatchReplyFlowState.Idle -> null
    }

    private fun currentSenderName(state: WatchReplyFlowState): String = when (state) {
        is WatchReplyFlowState.StartingSession -> state.senderName
        is WatchReplyFlowState.RecordingVoice -> state.senderName
        is WatchReplyFlowState.TransferringAudio -> state.senderName
        is WatchReplyFlowState.AudioReceivedOnPhone -> state.senderName
        is WatchReplyFlowState.PhoneWorkflowProgress -> state.senderName
        is WatchReplyFlowState.Composing -> state.senderName
        is WatchReplyFlowState.PreparingApproval -> state.senderName
        is WatchReplyFlowState.AwaitingApproval -> state.senderName
        is WatchReplyFlowState.Sending -> state.senderName
        is WatchReplyFlowState.Completed -> state.senderName
        WatchReplyFlowState.Idle -> "WhatsApp Contact"
    }
}

object WatchServiceLocator {
    val repository: WatchRepository by lazy { WatchRepository() }

    @Volatile
    private var dataLayerClient: WatchWearDataLayerClient? = null

    fun getDataLayerClient(context: Context): WatchWearDataLayerClient =
        dataLayerClient ?: synchronized(this) {
            dataLayerClient ?: WatchWearDataLayerClient(
                context = context.applicationContext,
                repository = repository,
            ).also { dataLayerClient = it }
        }
}
