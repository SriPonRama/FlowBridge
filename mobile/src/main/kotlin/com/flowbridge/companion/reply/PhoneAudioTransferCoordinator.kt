package com.flowbridge.companion.reply

import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.data.repository.NotificationRepository
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStatus

/**
 * Validates and coordinates session-bound watch voice recording notifications
 * and private audio storage on the phone companion.
 */
class PhoneAudioTransferCoordinator(
    private val repository: NotificationRepository,
    private val audioStorageManager: AudioStorageManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun onRecordingStarted(payload: RecordingStartedPayload): Result<ReplySession> {
        val session = repository.getReplySession(payload.replySessionId)
            ?: return Result.failure(NoSuchElementException("Reply session not found: ${payload.replySessionId}"))

        if (session.notificationKey != payload.notificationKey) {
            return Result.failure(
                IllegalStateException("Conversation mismatch for recording session."),
            )
        }

        if (session.status != ReplySessionStatus.CREATED) {
            return Result.failure(
                IllegalStateException("Cannot start recording when session is in state ${session.status}."),
            )
        }

        return repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.BeginRecording(timestampMillis = clock()),
        )
    }

    fun receiveAudioForSession(
        payload: AudioReadyPayload,
        wavBytes: ByteArray?,
    ): AudioTransferResultPayload {
        val now = clock()
        if (payload.replySessionId.isBlank()) {
            return failureResult(
                payload = payload,
                senderName = "",
                errorMessage = "Missing replySessionId for audio transfer.",
                now = now,
            )
        }

        val session = repository.getReplySession(payload.replySessionId)
            ?: return failureResult(
                payload = payload,
                senderName = payload.senderName,
                errorMessage = "Reply session not found or already expired.",
                now = now,
            )

        if (session.notificationKey != payload.notificationKey) {
            return failureResult(
                payload = payload,
                senderName = session.senderDisplayName,
                errorMessage = "Audio transfer does not match the active reply conversation.",
                now = now,
            )
        }

        // Duplicate transfer / invalid state protection.
        if (session.status != ReplySessionStatus.RECORDING) {
            val reason = when (session.status) {
                ReplySessionStatus.TRANSFERRING,
                ReplySessionStatus.AI_BRIDGING,
                ReplySessionStatus.WISPR_PROCESSING,
                ReplySessionStatus.AWAITING_APPROVAL,
                ReplySessionStatus.SENDING,
                ReplySessionStatus.SENT -> "Duplicate audio transfer ignored (session already in ${session.status})."
                ReplySessionStatus.CANCELLED -> "Reply session was already cancelled."
                ReplySessionStatus.FAILED -> session.failureReason ?: "Reply session already failed."
                ReplySessionStatus.CREATED -> "Recording must start before transferring audio."
                ReplySessionStatus.RECORDING -> "Recording is currently active."
            }
            return failureResult(
                payload = payload,
                senderName = session.senderDisplayName,
                errorMessage = reason,
                now = now,
            )
        }

        if (wavBytes == null || wavBytes.isEmpty()) {
            return failRecordingSession(
                session = session,
                payload = payload,
                reason = "Audio asset data is missing or empty.",
                now = now,
            )
        }

        val stored = audioStorageManager.storeValidatedAudio(
            payload = payload,
            wavBytes = wavBytes,
            nowMillis = now,
        ).getOrElse { error ->
            return failRecordingSession(
                session = session,
                payload = payload,
                reason = error.message ?: "Invalid or incomplete WAV audio transfer.",
                now = now,
            )
        }

        val transitionResult = repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.BeginTransfer(
                timestampMillis = now,
                audioByteSize = stored.byteSize,
                audioDurationMillis = stored.durationMillis,
            ),
        )

        if (transitionResult.isFailure) {
            audioStorageManager.deleteAudioForSession(session.replySessionId)
            return failureResult(
                payload = payload,
                senderName = session.senderDisplayName,
                errorMessage = transitionResult.exceptionOrNull()?.message
                    ?: "Failed advancing reply session to TRANSFERRING.",
                now = now,
            )
        }

        return AudioTransferResultPayload(
            replySessionId = session.replySessionId,
            notificationKey = session.notificationKey,
            senderName = session.senderDisplayName,
            success = true,
            storedByteSize = stored.byteSize,
            durationMillis = stored.durationMillis,
            errorMessage = null,
            completedAtMillis = now,
        )
    }

    fun cleanupAudioForSession(replySessionId: String) {
        audioStorageManager.deleteAudioForSession(replySessionId)
    }

    private fun failRecordingSession(
        session: ReplySession,
        payload: AudioReadyPayload,
        reason: String,
        now: Long,
    ): AudioTransferResultPayload {
        audioStorageManager.deleteAudioForSession(session.replySessionId)
        repository.transitionReplySession(
            replySessionId = session.replySessionId,
            event = ReplySessionEvent.MarkFailed(reason = reason, timestampMillis = now),
        )
        return failureResult(
            payload = payload,
            senderName = session.senderDisplayName,
            errorMessage = reason,
            now = now,
        )
    }

    private fun failureResult(
        payload: AudioReadyPayload,
        senderName: String,
        errorMessage: String,
        now: Long,
    ): AudioTransferResultPayload = AudioTransferResultPayload(
        replySessionId = payload.replySessionId,
        notificationKey = payload.notificationKey,
        senderName = senderName,
        success = false,
        storedByteSize = 0L,
        durationMillis = 0L,
        errorMessage = errorMessage,
        completedAtMillis = now,
    )
}
