package com.flowbridge.companion.service

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppNotificationParserTest {

    private val parser = WhatsAppNotificationParser()

    @Test
    fun `ignores unrelated package notifications`() {
        val input = baseInput(
            packageName = "com.google.android.gm",
            extraTitle = "Inbox",
            extraText = "Meeting notes",
        )

        val parsed = parser.parse(input)

        assertNull(parsed)
    }

    @Test
    fun `parses WhatsApp MessagingStyle notification with reply action`() {
        val input = baseInput(
            messagingConversationTitle = "Weekend Hike",
            latestMessageSender = "Karthik",
            latestMessageText = "Leaving in 10 mins",
            actions = listOf(
                RawNotificationAction(
                    title = "Reply",
                    hasRemoteInput = true,
                    allowFreeFormInput = true,
                ),
            ),
        )

        val parsed = parser.parse(input)

        assertNotNull(parsed)
        val record = parsed!!.record
        assertEquals("com.whatsapp", record.packageName)
        assertEquals("Karthik", record.senderName)
        assertEquals("Leaving in 10 mins", record.messagePreview)
        assertEquals("Weekend Hike", record.conversationTitle)
        assertTrue(record.isReplyAvailable)
        assertFalse(record.hasPrivateRedactedContent)
        assertEquals(1, record.replyActionCount)
    }

    @Test
    fun `ignores group summary notification when no direct reply action exists`() {
        val input = baseInput(
            isGroupSummary = true,
            extraTitle = "WhatsApp",
            extraText = "5 new messages",
            actions = emptyList(),
        )

        val parsed = parser.parse(input)

        assertNull(parsed)
    }

    @Test
    fun `handles missing title and text gracefully without crashing`() {
        val input = baseInput(
            extraTitle = null,
            extraText = "   ",
            extraBigText = null,
            latestMessageSender = null,
            latestMessageText = null,
            messagingConversationTitle = null,
        )

        val parsed = parser.parse(input)

        assertNotNull(parsed)
        val record = parsed!!.record
        assertEquals(WhatsAppNotificationParser.FALLBACK_SENDER_NAME, record.senderName)
        assertEquals(WhatsAppNotificationParser.MISSING_CONTENT_PLACEHOLDER, record.messagePreview)
        assertTrue(record.hasPrivateRedactedContent)
    }

    @Test
    fun `handles private visibility notification without preview content gracefully`() {
        val input = baseInput(
            visibility = Notification.VISIBILITY_PRIVATE,
            extraTitle = "Ananya",
            extraText = null,
            latestMessageSender = null,
            latestMessageText = null,
        )

        val parsed = parser.parse(input)

        assertNotNull(parsed)
        val record = parsed!!.record
        assertEquals("Ananya", record.senderName)
        assertEquals(WhatsAppNotificationParser.PRIVATE_CONTENT_PLACEHOLDER, record.messagePreview)
        assertTrue(record.hasPrivateRedactedContent)
    }

    @Test
    fun `detects missing RemoteInput when only non-reply actions exist`() {
        val input = baseInput(
            extraTitle = "Divya",
            extraText = "Call me later",
            actions = listOf(
                RawNotificationAction(
                    title = "Mark as read",
                    hasRemoteInput = false,
                    allowFreeFormInput = false,
                ),
            ),
        )

        val parsed = parser.parse(input)

        assertNotNull(parsed)
        assertFalse(parsed!!.record.isReplyAvailable)
        assertEquals(0, parsed.record.replyActionCount)
        assertNull(parsed.actionRecord)
    }

    private fun baseInput(
        notificationKey: String = "0|com.whatsapp|100|null|101",
        packageName: String = WhatsAppNotificationParser.WHATSAPP_PACKAGE_NAME,
        postTimeMillis: Long = 1_700_000_000_000L,
        isGroupSummary: Boolean = false,
        visibility: Int = Notification.VISIBILITY_PUBLIC,
        extraTitle: String? = "Default Sender",
        extraText: String? = "Default message",
        extraBigText: String? = null,
        messagingConversationTitle: String? = null,
        latestMessageSender: String? = null,
        latestMessageText: String? = null,
        actions: List<RawNotificationAction> = emptyList(),
    ): RawNotificationInput = RawNotificationInput(
        notificationKey = notificationKey,
        packageName = packageName,
        postTimeMillis = postTimeMillis,
        isGroupSummary = isGroupSummary,
        visibility = visibility,
        extraTitle = extraTitle,
        extraText = extraText,
        extraBigText = extraBigText,
        messagingConversationTitle = messagingConversationTitle,
        latestMessageSender = latestMessageSender,
        latestMessageText = latestMessageText,
        actions = actions,
    )
}
