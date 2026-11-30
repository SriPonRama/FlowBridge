package com.flowbridge.companion.reply

import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.shared.protocol.CancelReplyRequest
import com.flowbridge.shared.protocol.SendReplyRequest
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.SubmitDraftReplyRequest
import com.flowbridge.shared.session.ReplySessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppReplyCoordinatorTest {

    private class RecordingRemoteInputSender(
        private val resultProvider: () -> Result<Unit> = { Result.success(Unit) },
    ) : RemoteInputSender {
        val sentCalls = mutableListOf<Pair<String, String>>()

        override fun sendReply(
            actionRecord: NotificationActionRecord,
            replyText: String,
        ): Result<Unit> {
            sentCalls += actionRecord.notificationKey to replyText
            return resultProvider()
        }
    }

    @Test
    fun `happy path enforces CREATED to AWAITING_APPROVAL to SENDING to SENT`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)
        val key = "0|com.whatsapp|101"
        upsertActiveWhatsAppNotification(repository, key = key, senderName = "Aarav")

        val created = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$key", key, 1_000L),
        ).getOrThrow()

        val ready = coordinator.submitDraftForApproval(
            SubmitDraftReplyRequest(created.replySessionId, key, "  See you at 6!  ", 1_100L),
        ).getOrThrow()
        assertEquals("See you at 6!", ready.polishedText)
        assertEquals(
            ReplySessionStatus.AWAITING_APPROVAL,
            repository.getReplySession(created.replySessionId)?.status,
        )

        val delivery = coordinator.sendApprovedReply(
            SendReplyRequest(created.replySessionId, key, "See you at 6!", 1_200L),
        )
        assertTrue(delivery.success)
        assertEquals(listOf(key to "See you at 6!"), sender.sentCalls)
        assertEquals(
            ReplySessionStatus.SENT,
            repository.getReplySession(created.replySessionId)?.status,
        )
    }

    @Test
    fun `missing notification prevents starting or sending reply`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)

        val startFailure = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:missing", "missing", 1_000L),
        )
        assertTrue(startFailure.isFailure)

        val sendResult = coordinator.sendApprovedReply(
            SendReplyRequest("unknown-session", "missing", "Hello", 1_100L),
        )
        assertFalse(sendResult.success)
        assertTrue(sender.sentCalls.isEmpty())
    }

    @Test
    fun `missing RemoteInput or non-replyable action fails safely`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)
        val key = "0|com.whatsapp|202"

        repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = "Maya",
                messagePreview = "Photo",
                receivedTimestampMillis = 1_000L,
                isReplyAvailable = false,
                originalNotificationKey = key,
            ),
            actionRecord = null,
        )

        val startResult = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$key", key, 1_100L),
        )
        assertTrue(startResult.isFailure)

        // Default verifier also rejects records missing system PendingIntent/RemoteInput handles.
        val defaultVerifierCoordinator = WhatsAppReplyCoordinator(
            repository = repository,
            remoteInputSender = sender,
        )
        upsertActiveWhatsAppNotification(repository, key = "key-null-handles", senderName = "Maya")
        val strictFailure = defaultVerifierCoordinator.startReplySession(
            StartReplyRequest("com.whatsapp:key-null-handles", "key-null-handles", 1_200L),
        )
        assertTrue(strictFailure.isFailure)
    }

    @Test
    fun `expired PendingIntent during send transitions session to FAILED`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender {
            Result.failure(IllegalStateException("Original WhatsApp notification reply action expired"))
        }
        val coordinator = createCoordinator(repository, sender)
        val key = "0|com.whatsapp|303"
        upsertActiveWhatsAppNotification(repository, key = key, senderName = "Karthik")

        val created = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$key", key, 1_000L),
        ).getOrThrow()
        coordinator.submitDraftForApproval(
            SubmitDraftReplyRequest(created.replySessionId, key, "Running late", 1_100L),
        ).getOrThrow()

        val result = coordinator.sendApprovedReply(
            SendReplyRequest(created.replySessionId, key, "Running late", 1_200L),
        )

        assertFalse(result.success)
        assertTrue(result.errorMessage!!.contains("expired", ignoreCase = true))
        assertEquals(
            ReplySessionStatus.FAILED,
            repository.getReplySession(created.replySessionId)?.status,
        )
    }

    @Test
    fun `cancelled session cannot be sent later`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)
        val key = "0|com.whatsapp|404"
        upsertActiveWhatsAppNotification(repository, key = key, senderName = "Priya")

        val created = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$key", key, 1_000L),
        ).getOrThrow()
        coordinator.submitDraftForApproval(
            SubmitDraftReplyRequest(created.replySessionId, key, "Draft", 1_100L),
        ).getOrThrow()
        coordinator.cancelReplySession(
            CancelReplyRequest(created.replySessionId, "Cancelled on watch", 1_150L),
        ).getOrThrow()

        val sendAfterCancel = coordinator.sendApprovedReply(
            SendReplyRequest(created.replySessionId, key, "Draft", 1_200L),
        )

        assertFalse(sendAfterCancel.success)
        assertTrue(sender.sentCalls.isEmpty())
        assertEquals(
            ReplySessionStatus.CANCELLED,
            repository.getReplySession(created.replySessionId)?.status,
        )
    }

    @Test
    fun `cannot send reply directly from CREATED state without explicit approval step`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)
        val key = "0|com.whatsapp|505"
        upsertActiveWhatsAppNotification(repository, key = key, senderName = "Rohan")

        val created = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$key", key, 1_000L),
        ).getOrThrow()

        val result = coordinator.sendApprovedReply(
            SendReplyRequest(created.replySessionId, key, "Unapproved", 1_100L),
        )

        assertFalse(result.success)
        assertTrue(sender.sentCalls.isEmpty())
        assertEquals(
            ReplySessionStatus.FAILED,
            repository.getReplySession(created.replySessionId)?.status,
        )
    }

    @Test
    fun `rejects reply request when session is bound to a different notification key or blank text`() {
        val repository = InMemoryNotificationRepository()
        val sender = RecordingRemoteInputSender()
        val coordinator = createCoordinator(repository, sender)
        val keyA = "0|com.whatsapp|601"
        val keyB = "0|com.whatsapp|602"
        upsertActiveWhatsAppNotification(repository, key = keyA, senderName = "Alice")
        upsertActiveWhatsAppNotification(repository, key = keyB, senderName = "Bob")

        val createdForA = coordinator.startReplySession(
            StartReplyRequest("com.whatsapp:$keyA", keyA, 1_000L),
        ).getOrThrow()

        // Blank draft must be rejected.
        val blankDraft = coordinator.submitDraftForApproval(
            SubmitDraftReplyRequest(createdForA.replySessionId, keyA, "   ", 1_050L),
        )
        assertTrue(blankDraft.isFailure)

        coordinator.submitDraftForApproval(
            SubmitDraftReplyRequest(createdForA.replySessionId, keyA, "Hi Alice", 1_100L),
        ).getOrThrow()

        // Attempting to send session A with notification key B must fail and never send.
        val crossChatAttempt = coordinator.sendApprovedReply(
            SendReplyRequest(createdForA.replySessionId, keyB, "Hi Alice", 1_200L),
        )
        assertFalse(crossChatAttempt.success)
        assertTrue(sender.sentCalls.isEmpty())
    }

    private fun createCoordinator(
        repository: InMemoryNotificationRepository,
        sender: RemoteInputSender,
    ): WhatsAppReplyCoordinator = WhatsAppReplyCoordinator(
        repository = repository,
        remoteInputSender = sender,
        actionVerifier = { it.allowFreeFormInput },
        clock = { 5_000L },
    )

    private fun upsertActiveWhatsAppNotification(
        repository: InMemoryNotificationRepository,
        key: String,
        senderName: String,
    ) {
        repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = senderName,
                messagePreview = "Hey there",
                receivedTimestampMillis = 1_000L,
                isReplyAvailable = true,
                originalNotificationKey = key,
            ),
            actionRecord = NotificationActionRecord(
                notificationKey = key,
                actionTitle = "Reply",
                pendingIntent = null,
                remoteInput = null,
                allowFreeFormInput = true,
                capturedAtMillis = 1_000L,
            ),
        )
    }
}
