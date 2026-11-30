package com.flowbridge.shared.session

import kotlinx.serialization.Serializable

/**
 * Lifecycle states for a single smartwatch-initiated WhatsApp reply.
 */
@Serializable
enum class ReplySessionStatus {
    CREATED,
    RECORDING,
    TRANSFERRING,
    AI_BRIDGING,
    WISPR_PROCESSING,
    AWAITING_APPROVAL,
    SENDING,
    SENT,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == SENT || this == FAILED || this == CANCELLED
}

/**
 * Immutable snapshot of a reply session bound strictly to one notification key and sender.
 */
@Serializable
data class ReplySession(
    val replySessionId: String,
    val notificationId: String,
    val notificationKey: String,
    val senderDisplayName: String,
    val status: ReplySessionStatus = ReplySessionStatus.CREATED,
    val intermediateTranscript: String? = null,
    val polishedText: String? = null,
    val failureReason: String? = null,
    val audioByteSize: Long? = null,
    val audioDurationMillis: Long? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/**
 * Domain events driving valid transitions in [ReplySessionStateMachine].
 */
sealed interface ReplySessionEvent {
    data class BeginRecording(val timestampMillis: Long) : ReplySessionEvent
    data class BeginTransfer(
        val timestampMillis: Long,
        val audioByteSize: Long? = null,
        val audioDurationMillis: Long? = null,
    ) : ReplySessionEvent
    data class BeginAiBridging(val timestampMillis: Long) : ReplySessionEvent
    data class BeginWisprProcessing(
        val intermediateTranscript: String?,
        val timestampMillis: Long,
    ) : ReplySessionEvent

    data class ReadyForApproval(
        val polishedText: String,
        val timestampMillis: Long,
    ) : ReplySessionEvent

    data class BeginSending(val approvedText: String, val timestampMillis: Long) : ReplySessionEvent
    data class MarkSent(val timestampMillis: Long) : ReplySessionEvent
    data class MarkFailed(val reason: String, val timestampMillis: Long) : ReplySessionEvent
    data class Cancel(val reason: String? = null, val timestampMillis: Long) : ReplySessionEvent
}

class InvalidSessionTransitionException(
    current: ReplySessionStatus,
    event: ReplySessionEvent,
) : IllegalStateException("Cannot apply $event when session is in status $current")

/**
 * Enforces valid reply session state transitions so replies cannot bypass user approval
 * or mutate terminal sessions.
 */
object ReplySessionStateMachine {

    fun create(
        replySessionId: String,
        notificationId: String,
        notificationKey: String,
        senderDisplayName: String,
        nowMillis: Long,
    ): ReplySession {
        require(replySessionId.isNotBlank()) { "replySessionId must not be blank" }
        require(notificationKey.isNotBlank()) { "notificationKey must not be blank" }
        return ReplySession(
            replySessionId = replySessionId,
            notificationId = notificationId,
            notificationKey = notificationKey,
            senderDisplayName = senderDisplayName,
            status = ReplySessionStatus.CREATED,
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis,
        )
    }

    fun transition(session: ReplySession, event: ReplySessionEvent): ReplySession {
        if (session.status.isTerminal) {
            throw InvalidSessionTransitionException(session.status, event)
        }

        return when (event) {
            is ReplySessionEvent.BeginRecording -> {
                requireStatus(session, event, ReplySessionStatus.CREATED)
                session.copy(
                    status = ReplySessionStatus.RECORDING,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.BeginTransfer -> {
                requireStatus(session, event, ReplySessionStatus.RECORDING)
                session.copy(
                    status = ReplySessionStatus.TRANSFERRING,
                    audioByteSize = event.audioByteSize ?: session.audioByteSize,
                    audioDurationMillis = event.audioDurationMillis ?: session.audioDurationMillis,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.BeginAiBridging -> {
                requireStatus(session, event, ReplySessionStatus.TRANSFERRING)
                session.copy(
                    status = ReplySessionStatus.AI_BRIDGING,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.BeginWisprProcessing -> {
                requireStatus(session, event, ReplySessionStatus.AI_BRIDGING)
                session.copy(
                    status = ReplySessionStatus.WISPR_PROCESSING,
                    intermediateTranscript = event.intermediateTranscript,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.ReadyForApproval -> {
                // Allow approval from CREATED (Phase B), TRANSFERRING (Phase C/E2),
                // AI_BRIDGING (Phase D/E3-E4 backend completed without fake WISPR_PROCESSING),
                // or WISPR_PROCESSING.
                requireStatus(
                    session,
                    event,
                    ReplySessionStatus.CREATED,
                    ReplySessionStatus.TRANSFERRING,
                    ReplySessionStatus.AI_BRIDGING,
                    ReplySessionStatus.WISPR_PROCESSING,
                )
                require(event.polishedText.isNotBlank()) { "Polished text must not be blank" }
                session.copy(
                    status = ReplySessionStatus.AWAITING_APPROVAL,
                    polishedText = event.polishedText,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.BeginSending -> {
                requireStatus(session, event, ReplySessionStatus.AWAITING_APPROVAL)
                require(event.approvedText.isNotBlank()) { "Approved text must not be blank" }
                session.copy(
                    status = ReplySessionStatus.SENDING,
                    polishedText = event.approvedText,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.MarkSent -> {
                requireStatus(session, event, ReplySessionStatus.SENDING)
                session.copy(
                    status = ReplySessionStatus.SENT,
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.MarkFailed -> {
                session.copy(
                    status = ReplySessionStatus.FAILED,
                    failureReason = event.reason.ifBlank { "Unknown failure" },
                    updatedAtMillis = event.timestampMillis,
                )
            }

            is ReplySessionEvent.Cancel -> {
                session.copy(
                    status = ReplySessionStatus.CANCELLED,
                    failureReason = event.reason,
                    updatedAtMillis = event.timestampMillis,
                )
            }
        }
    }

    private fun requireStatus(
        session: ReplySession,
        event: ReplySessionEvent,
        vararg allowed: ReplySessionStatus,
    ) {
        if (session.status !in allowed) {
            throw InvalidSessionTransitionException(session.status, event)
        }
    }
}
