package com.flowbridge.shared.session

import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.protocol.WearCommand
import com.flowbridge.shared.protocol.WearMessageEnvelope
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplySessionStateMachineTest {

    @Test
    fun `full voice workflow transitions reach SENT after approval`() {
        var session = ReplySessionStateMachine.create(
            replySessionId = "sess-1",
            notificationId = "com.whatsapp:key-1",
            notificationKey = "key-1",
            senderDisplayName = "Aarav",
            nowMillis = 1_000L,
        )
        assertEquals(ReplySessionStatus.CREATED, session.status)

        session = ReplySessionStateMachine.transition(session, ReplySessionEvent.BeginRecording(1_100L))
        session = ReplySessionStateMachine.transition(session, ReplySessionEvent.BeginTransfer(1_200L))
        session = ReplySessionStateMachine.transition(session, ReplySessionEvent.BeginAiBridging(1_300L))
        session = ReplySessionStateMachine.transition(
            session,
            ReplySessionEvent.BeginWisprProcessing("hey i am on my way", 1_400L),
        )
        session = ReplySessionStateMachine.transition(
            session,
            ReplySessionEvent.ReadyForApproval("Hey, I'm on my way!", 1_500L),
        )
        session = ReplySessionStateMachine.transition(
            session,
            ReplySessionEvent.BeginSending("Hey, I'm on my way!", 1_600L),
        )
        session = ReplySessionStateMachine.transition(session, ReplySessionEvent.MarkSent(1_700L))

        assertEquals(ReplySessionStatus.SENT, session.status)
        assertTrue(session.status.isTerminal)
        assertEquals("Hey, I'm on my way!", session.polishedText)
    }

    @Test
    fun `cannot send without awaiting user approval`() {
        val session = ReplySessionStateMachine.create(
            replySessionId = "sess-2",
            notificationId = "com.whatsapp:key-2",
            notificationKey = "key-2",
            senderDisplayName = "Maya",
            nowMillis = 2_000L,
        )

        assertThrows(InvalidSessionTransitionException::class.java) {
            ReplySessionStateMachine.transition(
                session,
                ReplySessionEvent.BeginSending("Bypassed", 2_100L),
            )
        }
    }

    @Test
    fun `rejects skipping recording or approval stages in voice pipeline`() {
        val created = ReplySessionStateMachine.create(
            replySessionId = "sess-skip",
            notificationId = "com.whatsapp:key-skip",
            notificationKey = "key-skip",
            senderDisplayName = "Divya",
            nowMillis = 1_000L,
        )

        // Cannot jump directly from CREATED to TRANSFERRING.
        assertThrows(InvalidSessionTransitionException::class.java) {
            ReplySessionStateMachine.transition(created, ReplySessionEvent.BeginTransfer(1_100L))
        }

        val recording = ReplySessionStateMachine.transition(
            created,
            ReplySessionEvent.BeginRecording(1_100L),
        )
        val transferring = ReplySessionStateMachine.transition(
            recording,
            ReplySessionEvent.BeginTransfer(1_200L, audioByteSize = 32_044L, audioDurationMillis = 1_000L),
        )

        // Duplicate BeginTransfer from TRANSFERRING must fail.
        assertThrows(InvalidSessionTransitionException::class.java) {
            ReplySessionStateMachine.transition(transferring, ReplySessionEvent.BeginTransfer(1_250L))
        }

        // Cannot send directly from TRANSFERRING without AWAITING_APPROVAL.
        assertThrows(InvalidSessionTransitionException::class.java) {
            ReplySessionStateMachine.transition(
                transferring,
                ReplySessionEvent.BeginSending("Bypassed", 1_300L),
            )
        }

        // Phase E2: Explicit user approval from TRANSFERRING reaches AWAITING_APPROVAL -> SENDING -> SENT.
        val awaiting = ReplySessionStateMachine.transition(
            transferring,
            ReplySessionEvent.ReadyForApproval("Dictated via Wispr Bubble", 1_350L),
        )
        val sending = ReplySessionStateMachine.transition(
            awaiting,
            ReplySessionEvent.BeginSending("Dictated via Wispr Bubble", 1_400L),
        )
        val sent = ReplySessionStateMachine.transition(sending, ReplySessionEvent.MarkSent(1_450L))
        assertEquals(ReplySessionStatus.SENT, sent.status)

        // Phase F: Approval is also valid directly from AI_BRIDGING without forcing WISPR_PROCESSING.
        val r2 = ReplySessionStateMachine.create("s-f", "id-f", "k-f", "Priya", 2_000L)
        val rec2 = ReplySessionStateMachine.transition(r2, ReplySessionEvent.BeginRecording(2_100L))
        val tx2 = ReplySessionStateMachine.transition(rec2, ReplySessionEvent.BeginTransfer(2_200L))
        val ai2 = ReplySessionStateMachine.transition(tx2, ReplySessionEvent.BeginAiBridging(2_300L))
        val wait2 = ReplySessionStateMachine.transition(ai2, ReplySessionEvent.ReadyForApproval("Final Wispr text", 2_400L))
        val send2 = ReplySessionStateMachine.transition(wait2, ReplySessionEvent.BeginSending("Final Wispr text", 2_500L))
        val done2 = ReplySessionStateMachine.transition(send2, ReplySessionEvent.MarkSent(2_600L))
        assertEquals(ReplySessionStatus.SENT, done2.status)
    }

    @Test
    fun `terminal session rejects further transitions`() {
        val session = ReplySessionStateMachine.create(
            replySessionId = "sess-3",
            notificationId = "com.whatsapp:key-3",
            notificationKey = "key-3",
            senderDisplayName = "Rohan",
            nowMillis = 3_000L,
        )
        val cancelled = ReplySessionStateMachine.transition(
            session,
            ReplySessionEvent.Cancel("User cancelled", 3_100L),
        )

        assertEquals(ReplySessionStatus.CANCELLED, cancelled.status)
        assertThrows(InvalidSessionTransitionException::class.java) {
            ReplySessionStateMachine.transition(
                cancelled,
                ReplySessionEvent.BeginRecording(3_200L),
            )
        }
    }

    @Test
    fun `shared notification DTO and envelope serialize cleanly without PendingIntent`() {
        val summary = SharedNotificationSummary(
            notificationId = "com.whatsapp:k1",
            notificationKey = "k1",
            packageName = "com.whatsapp",
            senderName = "Priya",
            messagePreview = "Are we still meeting at 6?",
            receivedTimestampMillis = 123456L,
            isReplyAvailable = true,
        )
        val json = Json.encodeToString(SharedNotificationSummary.serializer(), summary)
        val decoded = Json.decodeFromString(SharedNotificationSummary.serializer(), json)
        assertEquals(summary, decoded)

        val envelope = WearMessageEnvelope(
            command = WearCommand.MESSAGE_LIST,
            payloadJson = json,
            sentAtMillis = 123457L,
        )
        val envJson = Json.encodeToString(WearMessageEnvelope.serializer(), envelope)
        val decodedEnv = Json.decodeFromString(WearMessageEnvelope.serializer(), envJson)
        assertEquals(WearCommand.MESSAGE_LIST, decodedEnv.command)
    }
}
