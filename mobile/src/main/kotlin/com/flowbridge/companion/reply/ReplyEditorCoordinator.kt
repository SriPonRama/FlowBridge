package com.flowbridge.companion.reply

import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.TtsBridgeStorage
import com.flowbridge.companion.audio.TtsPlaybackBridge
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStatus

sealed interface EditorSessionValidation {
    data class Valid(
        val session: ReplySession,
        val notification: WhatsAppNotificationRecord,
        val actionRecord: NotificationActionRecord,
    ) : EditorSessionValidation

    data class Invalid(
        val session: ReplySession?,
        val reason: String,
    ) : EditorSessionValidation
}

/**
 * Coordinates phone-side Reply Editor validation, explicit approval -> WhatsApp delivery,
 * cancellation, and per-session temporary audio cleanup without modifying Phase A–D logic.
 */
class ReplyEditorCoordinator(
    private val repository: NotificationRepository,
    private val whatsAppReplyCoordinator: WhatsAppReplyCoordinator,
    private val audioStorageManager: AudioStorageManager,
    private val actionVerifier: (NotificationActionRecord) -> Boolean = { it.hasValidSystemHandles },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ttsBridgeStorage: TtsBridgeStorage? = null,
    private val ttsPlaybackBridge: TtsPlaybackBridge? = null,
) {

    fun validateSessionForEditing(replySessionId: String): EditorSessionValidation {
        val session = repository.getReplySession(replySessionId)
            ?: return EditorSessionValidation.Invalid(
                session = null,
                reason = "Reply session not found or already expired.",
            )

        if (session.status.isTerminal) {
            return EditorSessionValidation.Invalid(
                session = session,
                reason = session.failureReason
                    ?: "Reply session is already ${session.status.name.lowercase()}.",
            )
        }

        val notification = repository.getNotification(session.notificationKey)
            ?: return EditorSessionValidation.Invalid(
                session = session,
                reason = "Original WhatsApp notification was dismissed or replaced.",
            )

        if (notification.senderName != session.senderDisplayName) {
            return EditorSessionValidation.Invalid(
                session = session,
                reason = "Original notification sender no longer matches this reply session.",
            )
        }

        val actionRecord = repository.getActionRecord(session.notificationKey)
        if (!notification.isReplyAvailable || actionRecord == null || !actionVerifier(actionRecord)) {
            return EditorSessionValidation.Invalid(
                session = session,
                reason = "Original WhatsApp notification no longer has an active reply action.",
            )
        }

        return EditorSessionValidation.Valid(
            session = session,
            notification = notification,
            actionRecord = actionRecord,
        )
    }

    fun approveAndSendFromEditor(
        replySessionId: String,
        notificationKey: String,
        replyText: String,
    ): ReplyDeliveryResultPayload {
        val now = clock()
        val trimmedText = replyText.trim()
        if (trimmedText.isEmpty()) {
            return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = "Reply text cannot be empty.",
                completedAtMillis = now,
            )
        }

        val currentSession = repository.getReplySession(replySessionId)
            ?: return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = "Reply session not found or expired.",
                completedAtMillis = now,
            )

        if (currentSession.notificationKey != notificationKey) {
            return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = "Conversation mismatch: cannot send to a different notification.",
                completedAtMillis = now,
            )
        }

        if (currentSession.status == ReplySessionStatus.SENDING || currentSession.status.isTerminal) {
            return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = "Duplicate send prevented (session state: ${currentSession.status.name}).",
                completedAtMillis = now,
            )
        }

        // Revalidate active notification & reply handles before advancing to AWAITING_APPROVAL.
        val validation = validateSessionForEditing(replySessionId)
        if (validation is EditorSessionValidation.Invalid) {
            repository.transitionReplySession(
                replySessionId = replySessionId,
                event = ReplySessionEvent.MarkFailed(
                    reason = validation.reason,
                    timestampMillis = now,
                ),
            )
            ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
            audioStorageManager.deleteAudioForSession(replySessionId)
            ttsBridgeStorage?.deleteTtsAudioForSession(replySessionId)
            return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = validation.reason,
                completedAtMillis = now,
            )
        }

        if (currentSession.status == ReplySessionStatus.CREATED ||
            currentSession.status == ReplySessionStatus.TRANSFERRING ||
            currentSession.status == ReplySessionStatus.AI_BRIDGING ||
            currentSession.status == ReplySessionStatus.WISPR_PROCESSING
        ) {
            val approvalTransition = repository.transitionReplySession(
                replySessionId = replySessionId,
                event = ReplySessionEvent.ReadyForApproval(
                    polishedText = trimmedText,
                    timestampMillis = now,
                ),
            )
            if (approvalTransition.isFailure) {
                return ReplyDeliveryResultPayload(
                    replySessionId = replySessionId,
                    notificationKey = notificationKey,
                    success = false,
                    errorMessage = approvalTransition.exceptionOrNull()?.message
                        ?: "Session cannot enter approval state from ${currentSession.status}.",
                    completedAtMillis = now,
                )
            }
        } else if (currentSession.status != ReplySessionStatus.AWAITING_APPROVAL) {
            return ReplyDeliveryResultPayload(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                success = false,
                errorMessage = "Session is in state ${currentSession.status} and cannot be sent.",
                completedAtMillis = now,
            )
        }

        val deliveryResult = whatsAppReplyCoordinator.sendApprovedReply(
            SendReplyRequest(
                replySessionId = replySessionId,
                notificationKey = notificationKey,
                approvedText = trimmedText,
                approvedAtMillis = now,
            ),
        )

        // Stop playback first, then clean up only this session's temporary audio after terminal send attempt.
        if (deliveryResult.success) {
            ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
            ttsBridgeStorage?.deleteTtsAudioForSession(replySessionId)
        }
        audioStorageManager.deleteAudioForSession(replySessionId)
        return deliveryResult
    }

    fun cancelFromEditor(
        replySessionId: String,
        reason: String = "Cancelled in FlowBridge Reply Editor",
    ): Result<ReplySession> {
        val result = whatsAppReplyCoordinator.cancelReplySession(
            CancelReplyRequest(
                replySessionId = replySessionId,
                reason = reason,
                cancelledAtMillis = clock(),
            ),
        )
        ttsPlaybackBridge?.cancelAndReleaseSession(replySessionId)
        audioStorageManager.deleteAudioForSession(replySessionId)
        ttsBridgeStorage?.deleteTtsAudioForSession(replySessionId)
        return result
    }
}
