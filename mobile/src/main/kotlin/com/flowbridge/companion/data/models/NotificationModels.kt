package com.flowbridge.companion.data.models

import android.app.PendingIntent
import android.app.RemoteInput

/**
 * UI-safe, non-sensitive representation of a detected WhatsApp notification.
 * Can be mapped to [com.flowbridge.shared.protocol.SharedNotificationSummary] without exposing
 * Android OS handles.
 */
data class WhatsAppNotificationRecord(
    val id: String,
    val packageName: String,
    val senderName: String,
    val messagePreview: String,
    val receivedTimestampMillis: Long,
    val isReplyAvailable: Boolean,
    val originalNotificationKey: String,
    val conversationTitle: String? = null,
    val hasPrivateRedactedContent: Boolean = false,
    val replyActionCount: Int = 0,
)

/**
 * Holds live Android notification reply handles strictly in memory.
 *
 * SECURITY / ARCHITECTURE RULE: Never serialize [pendingIntent] or [remoteInput].
 */
data class NotificationActionRecord(
    val notificationKey: String,
    val actionTitle: String,
    val pendingIntent: PendingIntent?,
    val remoteInput: RemoteInput?,
    val allowFreeFormInput: Boolean,
    val capturedAtMillis: Long,
) {
    val hasValidSystemHandles: Boolean
        get() = pendingIntent != null && remoteInput != null && allowFreeFormInput
}
