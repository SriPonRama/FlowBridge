package com.flowbridge.companion.data.repository

import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryNotificationRepositoryTest {

    @Test
    fun `upserting same notification key updates existing record instead of duplicating`() {
        val repository = InMemoryNotificationRepository()
        val key = "0|com.whatsapp|42|null|100"

        repository.upsertNotification(
            record = sampleRecord(
                notificationKey = key,
                messagePreview = "First message",
                timestamp = 1_000L,
                isReplyAvailable = true,
            ),
        )
        repository.upsertNotification(
            record = sampleRecord(
                notificationKey = key,
                messagePreview = "Updated message",
                timestamp = 2_000L,
                isReplyAvailable = false,
            ),
        )

        val current = repository.notifications.value
        assertEquals(1, current.size)
        assertEquals("Updated message", current.first().messagePreview)
        assertEquals(2_000L, current.first().receivedTimestampMillis)
    }

    @Test
    fun `removing notification clears record and fails session creation`() {
        val repository = InMemoryNotificationRepository()
        val key = "0|com.whatsapp|99|null|100"

        repository.upsertNotification(
            record = sampleRecord(
                notificationKey = key,
                messagePreview = "Ping",
                timestamp = 5_000L,
                isReplyAvailable = true,
            ),
        )
        assertEquals(1, repository.notifications.value.size)

        repository.removeNotification(key, nowMillis = 6_000L)

        assertTrue(repository.notifications.value.isEmpty())
        val sessionAttempt = repository.createReplySession(key, nowMillis = 6_100L)
        assertTrue(sessionAttempt.isFailure)
    }

    @Test
    fun `shared summaries exclude OS handles and reflect latest active notifications`() {
        val repository = InMemoryNotificationRepository()
        repository.upsertNotification(
            record = sampleRecord(
                notificationKey = "key-a",
                messagePreview = "Older",
                timestamp = 1_000L,
                isReplyAvailable = false,
            ),
        )
        repository.upsertNotification(
            record = sampleRecord(
                notificationKey = "key-b",
                messagePreview = "Newer",
                timestamp = 3_000L,
                isReplyAvailable = true,
            ),
        )

        val summaries = repository.getSharedNotificationSummaries()
        assertEquals(2, summaries.size)
        assertEquals("key-b", summaries.first().notificationKey)
        assertTrue(summaries.first().isReplyAvailable)
    }

    private fun sampleRecord(
        notificationKey: String,
        messagePreview: String,
        timestamp: Long,
        isReplyAvailable: Boolean,
    ): WhatsAppNotificationRecord = WhatsAppNotificationRecord(
        id = "com.whatsapp:$notificationKey",
        packageName = "com.whatsapp",
        senderName = "Test Sender",
        messagePreview = messagePreview,
        receivedTimestampMillis = timestamp,
        isReplyAvailable = isReplyAvailable,
        originalNotificationKey = notificationKey,
    )
}
