package com.flowbridge.companion.reply

import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.PolishedTextPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.ReplySessionCreatedPayload
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.SubmitDraftReplyRequest
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStatus

/**
 * Validates and executes watch-driven WhatsApp replies strictly against the original
 * in-memory notification key, sender identity, RemoteInput, and PendingIntent.
 */
class WhatsAppReplyCoordinator(
    private val repository: NotificationRepository,
    private val remoteInputSender: RemoteInputSender,
    private val actionVerifier: (NotificationActionRecord) -> Boolean = { it.hasValidSystemHandles },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun startReplySession(request: StartReplyRequest): Result<ReplySessionCreatedPayload> {
        val notification = repository.getNotification(request.notificationKey)
            ?: return Result.failure(
                IllegalStateException("WhatsApp notification is no longer active."),
            )

        if (notification.id != request.notificationId) {
            return Result.failure(
                IllegalStateException("Notification identifier mismatch for reply session."),
            )
        }

        val actionRecord = repository.getActionRecord(request.notificationKey)
        if (!notification.isReplyAvailable || actionRecord == null || !actionVerifier(actionRecord)) {
            return Result.failure(
                IllegalStateException("This WhatsApp notification does not support direct replies."),
            )
        }

        val now = clock()
        return repository.createReplySession(request.notificationKey, now).map { session ->
            ReplySessionCreatedPayload(
                replySessionId = session.replySessionId,
                notificationId = session.notificationId,
                notificationKey = session.notificationKey,
                senderName = session.senderDisplayName,
                createdAtMillis = session.createdAtMillis,
            )
        }
    }

    fun submitDraftForApproval(request: SubmitDraftReplyRequest): Result<PolishedTextPayload> {
        val now = clock()
        val trimmedDraft = request.draftText.trim()
        if (trimmedDraft.isEmpty()) {
            return Result.failure(IllegalArgumentException("Reply message cannot be empty."))
        }

        val session = repository.getReplySession(request.replySessionId)
            ?: return Result.failure(
                NoSuchElementException("Reply session not found or expired."),
            )

        if (session.notificationKey != request.notificationKey) {
            return Result.failure(
                IllegalStateException("Reply session does not match the requested conversation."),
            )
        }

        if (session.status != ReplySessionStatus.CREATED) {
            return Result.failure(
                IllegalStateException("Reply session cannot accept draft in state ${session.status}."),
            )
        }

        val activeNotification = repository.getNotification(session.notificationKey)
        val activeAction = repository.getActionRecord(session.notificationKey)
        if (activeNotification == null || activeAction == null || !activeAction.let(actionVerifier)) {
            repository.transitionReplySession(
                session.replySessionId,
                ReplySessionEvent.MarkFailed(
                    reason = "Original WhatsApp notification action is no longer available.",
                    timestampMillis = now,
                ),
            )
            return Result.failure(
                IllegalStateException("Original WhatsApp notification action is no longer available."),
            )
        }

        return repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.ReadyForApproval(
                polishedText = trimmedDraft,
                timestampMillis = now,
            ),
        ).map { updated ->
            PolishedTextPayload(
                replySessionId = updated.replySessionId,
                notificationKey = updated.notificationKey,
                senderName = updated.senderDisplayName,
                polishedText = trimmedDraft,
                readyAtMillis = now,
            )
        }
    }

    fun sendApprovedReply(request: SendReplyRequest): ReplyDeliveryResultPayload {
        val now = clock()
        val session = repository.getReplySession(request.replySessionId)
            ?: return failureResult(
                replySessionId = request.replySessionId,
                notificationKey = request.notificationKey,
                errorMessage = "Reply session not found or already cleaned up.",
                timestampMillis = now,
            )

        if (session.notificationKey != request.notificationKey) {
            return failSession(
                session = session,
                reason = "Conversation mismatch: reply session is bound to a different notification.",
                timestampMillis = now,
            )
        }

        if (session.status != ReplySessionStatus.AWAITING_APPROVAL) {
            return if (session.status.isTerminal) {
                failureResult(
                    replySessionId = session.replySessionId,
                    notificationKey = session.notificationKey,
                    errorMessage = "Reply session is already ${session.status.name.lowercase()} and cannot be sent.",
                    timestampMillis = now,
                )
            } else {
                failSession(
                    session = session,
                    reason = "Reply cannot be sent without user approval (current state: ${session.status}).",
                    timestampMillis = now,
                )
            }
        }

        val approvedText = request.approvedText.trim()
        if (approvedText.isEmpty()) {
            return failSession(
                session = session,
                reason = "Approved reply text cannot be empty.",
                timestampMillis = now,
            )
        }

        val notification = repository.getNotification(session.notificationKey)
            ?: return failSession(
                session = session,
                reason = "Original WhatsApp notification is no longer active.",
                timestampMillis = now,
            )

        if (notification.senderName != session.senderDisplayName) {
            return failSession(
                session = session,
                reason = "Notification sender changed; aborting reply to prevent misdelivery.",
                timestampMillis = now,
            )
        }

        val actionRecord = repository.getActionRecord(session.notificationKey)
        if (!notification.isReplyAvailable || actionRecord == null || !actionVerifier(actionRecord)) {
            return failSession(
                session = session,
                reason = "WhatsApp RemoteInput reply action is missing or no longer valid.",
                timestampMillis = now,
            )
        }

        val sendingResult = repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.BeginSending(
                approvedText = approvedText,
                timestampMillis = now,
            ),
        )
        if (sendingResult.isFailure) {
            return failureResult(
                replySessionId = session.replySessionId,
                notificationKey = session.notificationKey,
                errorMessage = sendingResult.exceptionOrNull()?.message
                    ?: "Failed to enter SENDING state.",
                timestampMillis = now,
            )
        }

        val sendResult = remoteInputSender.sendReply(actionRecord, approvedText)
        val completedAt = clock()
        return if (sendResult.isSuccess) {
            repository.transitionReplySession(
                replySessionId = session.replySessionId,
                event = ReplySessionEvent.MarkSent(timestampMillis = completedAt),
            )
            repository.cleanupTerminalSessions()
            ReplyDeliveryResultPayload(
                replySessionId = session.replySessionId,
                notificationKey = session.notificationKey,
                success = true,
                errorMessage = null,
                completedAtMillis = completedAt,
            )
        } else {
            val error = sendResult.exceptionOrNull()?.message
                ?: "Failed to send reply via WhatsApp notification action."
            repository.transitionReplySession(
                replySessionId = session.replySessionId,
                event = ReplySessionEvent.MarkFailed(
                    reason = error,
                    timestampMillis = completedAt,
                ),
            )
            repository.cleanupTerminalSessions()
            failureResult(
                replySessionId = session.replySessionId,
                notificationKey = session.notificationKey,
                errorMessage = error,
                timestampMillis = completedAt,
            )
        }
    }

    fun cancelReplySession(request: CancelReplyRequest): Result<ReplySession> {
        val now = clock()
        val session = repository.getReplySession(request.replySessionId)
            ?: return Result.failure(NoSuchElementException("Reply session not found."))

        if (session.status.isTerminal) {
            return Result.success(session)
        }

        return repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.Cancel(
                reason = request.reason ?: "Cancelled by user on watch",
                timestampMillis = now,
            ),
        ).also {
            repository.cleanupTerminalSessions()
        }
    }

    private fun failSession(
        session: ReplySession,
        reason: String,
        timestampMillis: Long,
    ): ReplyDeliveryResultPayload {
        if (!session.status.isTerminal) {
            repository.transitionReplySession(
                replySessionId = session.replySessionId,
                event = ReplySessionEvent.MarkFailed(
                    reason = reason,
                    timestampMillis = timestampMillis,
                ),
            )
            repository.cleanupTerminalSessions()
        }
        return failureResult(
            replySessionId = session.replySessionId,
            notificationKey = session.notificationKey,
            errorMessage = reason,
            timestampMillis = timestampMillis,
        )
    }

    private fun failureResult(
        replySessionId: String,
        notificationKey: String,
        errorMessage: String,
        timestampMillis: Long,
    ): ReplyDeliveryResultPayload = ReplyDeliveryResultPayload(
        replySessionId = replySessionId,
        notificationKey = notificationKey,
        success = false,
        errorMessage = errorMessage,
        completedAtMillis = timestampMillis,
    )
}
