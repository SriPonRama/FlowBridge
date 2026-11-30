package com.flowbridge.companion.wear.data

import com.flowbridge.shared.protocol.AudioTransferResultPayload
import com.flowbridge.shared.protocol.PolishedTextPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.ReplyDeliveryResultPayload
import com.flowbridge.shared.protocol.ReplySessionCreatedPayload
import com.flowbridge.shared.protocol.SharedNotificationSummary
import com.flowbridge.shared.session.ReplySessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRepositoryTest {

    @Test
    fun `updates notifications sorted newest first`() {
        val repo = WatchRepository()
        val older = SharedNotificationSummary(
            notificationId = "id-1",
            notificationKey = "k-1",
            packageName = "com.whatsapp",
            senderName = "Older",
            messagePreview = "Hi",
            receivedTimestampMillis = 100L,
            isReplyAvailable = true,
        )
        val newer = older.copy(
            notificationId = "id-2",
            notificationKey = "k-2",
            senderName = "Newer",
            receivedTimestampMillis = 200L,
        )

        repo.updateNotifications(listOf(older, newer), syncedAtMillis = 300L)

        assertEquals(listOf("k-2", "k-1"), repo.notifications.value.map { it.notificationKey })
        assertEquals(300L, repo.phoneConnection.value.lastSyncedAtMillis)
    }

    @Test
    fun `tracks full watch reply flow from start to completion and cleanup`() {
        val repo = WatchRepository()
        repo.setStartingSession("k-1", "Aarav")
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.StartingSession)

        repo.onSessionCreated(
            ReplySessionCreatedPayload(
                replySessionId = "s-1",
                notificationId = "id-1",
                notificationKey = "k-1",
                senderName = "Aarav",
                createdAtMillis = 1_000L,
            ),
        )
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.Composing)

        repo.updateDraftText("On my way")
        repo.setPreparingApproval("On my way")
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.PreparingApproval)

        repo.onPolishedTextReady(
            PolishedTextPayload(
                replySessionId = "s-1",
                notificationKey = "k-1",
                senderName = "Aarav",
                polishedText = "On my way",
                readyAtMillis = 1_100L,
            ),
        )
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.AwaitingApproval)

        repo.setSending("s-1", "k-1", "Aarav", "On my way")
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.Sending)

        repo.onDeliveryResult(
            ReplyDeliveryResultPayload(
                replySessionId = "s-1",
                notificationKey = "k-1",
                success = true,
                completedAtMillis = 1_200L,
            ),
        )
        val completed = repo.replyFlowState.value as WatchReplyFlowState.Completed
        assertTrue(completed.success)
        assertEquals("Reply sent to Aarav", completed.message)

        repo.clearReplyFlow()
        assertEquals(WatchReplyFlowState.Idle, repo.replyFlowState.value)
    }

    @Test
    fun `reports failure message cleanly when phone rejects delivery`() {
        val repo = WatchRepository()
        repo.setStartingSession("k-9", "Priya")
        repo.failActiveFlow("Original notification expired")

        val completed = repo.replyFlowState.value as WatchReplyFlowState.Completed
        assertFalse(completed.success)
        assertEquals("Original notification expired", completed.message)
    }

    @Test
    fun `tracks voice recording and audio transfer flow to completion and failure`() {
        val repo = WatchRepository()
        repo.setStartingSession("k-voice", "Aarav", isVoiceMode = true)
        repo.onSessionCreated(
            ReplySessionCreatedPayload(
                replySessionId = "s-voice",
                notificationId = "id-voice",
                notificationKey = "k-voice",
                senderName = "Aarav",
                createdAtMillis = 1_000L,
            ),
        )
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.RecordingVoice)

        repo.updateRecordingDuration(2_400L)
        assertEquals(2_400L, (repo.replyFlowState.value as WatchReplyFlowState.RecordingVoice).durationMillis)

        repo.setTransferringAudio(byteSize = 76_844L, durationMillis = 2_400L)
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.TransferringAudio)

        repo.onAudioTransferResult(
            AudioTransferResultPayload(
                replySessionId = "s-voice",
                notificationKey = "k-voice",
                senderName = "Aarav",
                success = true,
                storedByteSize = 76_844L,
                durationMillis = 2_400L,
                completedAtMillis = 2_000L,
            ),
        )
        val audioReceived = repo.replyFlowState.value as WatchReplyFlowState.AudioReceivedOnPhone
        assertTrue(audioReceived.message.contains("received by phone", ignoreCase = true))
        assertTrue(audioReceived.message.contains("not sent to whatsapp yet", ignoreCase = true))

        // Phone updates processing status -> stays distinct from final WhatsApp delivery.
        repo.onProcessingStatusUpdate(
            ProcessingStatusPayload(
                replySessionId = "s-voice",
                status = ReplySessionStatus.AI_BRIDGING,
                detail = "TTS audio ready on phone",
                updatedAtMillis = 2_500L,
            ),
        )
        val progress = repo.replyFlowState.value as WatchReplyFlowState.PhoneWorkflowProgress
        assertEquals(ReplySessionStatus.AI_BRIDGING, progress.status)

        // Only explicit REPLY_SENT payload completes the WhatsApp send on watch.
        repo.onDeliveryResult(
            ReplyDeliveryResultPayload(
                replySessionId = "s-voice",
                notificationKey = "k-voice",
                success = true,
                completedAtMillis = 3_000L,
            ),
        )
        val delivered = repo.replyFlowState.value as WatchReplyFlowState.Completed
        assertTrue(delivered.success)
        assertEquals("Reply sent to Aarav", delivered.message)

        // Stale updates for another session cannot hijack an active flow.
        repo.setStartingSession("k-new", "Priya", isVoiceMode = true)
        repo.onSessionCreated(
            ReplySessionCreatedPayload(
                replySessionId = "s-new",
                notificationId = "id-new",
                notificationKey = "k-new",
                senderName = "Priya",
                createdAtMillis = 4_000L,
            ),
        )
        repo.onProcessingStatusUpdate(
            ProcessingStatusPayload(
                replySessionId = "s-voice",
                status = ReplySessionStatus.CANCELLED,
                detail = "Stale cancel",
                updatedAtMillis = 4_100L,
            ),
        )
        assertTrue(repo.replyFlowState.value is WatchReplyFlowState.RecordingVoice)

        repo.clearReplyFlow()
        assertEquals(WatchReplyFlowState.Idle, repo.replyFlowState.value)
    }
}
