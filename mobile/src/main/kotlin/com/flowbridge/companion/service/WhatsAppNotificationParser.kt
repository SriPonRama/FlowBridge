package com.flowbridge.companion.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord

/**
 * Pure, JVM-testable representation of an incoming Android notification prior to filtering and parsing.
 */
data class RawNotificationInput(
    val notificationKey: String,
    val packageName: String,
    val postTimeMillis: Long,
    val isGroupSummary: Boolean,
    val visibility: Int,
    val extraTitle: String?,
    val extraText: String?,
    val extraBigText: String?,
    val messagingConversationTitle: String?,
    val latestMessageSender: String?,
    val latestMessageText: String?,
    val actions: List<RawNotificationAction>,
)

data class RawNotificationAction(
    val title: String,
    val hasRemoteInput: Boolean,
    val allowFreeFormInput: Boolean,
    val pendingIntent: PendingIntent? = null,
    val remoteInput: RemoteInput? = null,
)

data class ParsedWhatsAppNotification(
    val record: WhatsAppNotificationRecord,
    val actionRecord: NotificationActionRecord?,
)

/**
 * Parses and validates Android notifications strictly for WhatsApp ([WHATSAPP_PACKAGE_NAME]).
 */
class WhatsAppNotificationParser {

    fun parse(input: RawNotificationInput): ParsedWhatsAppNotification? {
        if (input.packageName != WHATSAPP_PACKAGE_NAME) {
            return null
        }

        val replyCapableActions = input.actions.filter {
            it.hasRemoteInput && it.allowFreeFormInput
        }

        // Ignore WhatsApp group-summary notifications that cannot be replied to.
        if (input.isGroupSummary && replyCapableActions.isEmpty()) {
            return null
        }

        val resolvedSender = firstNonBlank(
            input.latestMessageSender,
            input.extraTitle,
            input.messagingConversationTitle,
        )
        val resolvedMessage = firstNonBlank(
            input.latestMessageText,
            input.extraBigText,
            input.extraText,
        )

        val isPrivateWithoutPreview =
            input.visibility == Notification.VISIBILITY_PRIVATE && resolvedMessage == null
        val isMissingContent = resolvedSender == null || resolvedMessage == null

        val senderDisplay = resolvedSender ?: FALLBACK_SENDER_NAME
        val previewDisplay = when {
            resolvedMessage != null -> resolvedMessage
            isPrivateWithoutPreview -> PRIVATE_CONTENT_PLACEHOLDER
            else -> MISSING_CONTENT_PLACEHOLDER
        }

        val primaryReplyAction = replyCapableActions.firstOrNull()
        val isReplyAvailable = primaryReplyAction != null

        val actionRecord = if (
            primaryReplyAction != null &&
            primaryReplyAction.pendingIntent != null &&
            primaryReplyAction.remoteInput != null
        ) {
            NotificationActionRecord(
                notificationKey = input.notificationKey,
                actionTitle = primaryReplyAction.title.ifBlank { DEFAULT_REPLY_ACTION_TITLE },
                pendingIntent = primaryReplyAction.pendingIntent,
                remoteInput = primaryReplyAction.remoteInput,
                allowFreeFormInput = primaryReplyAction.allowFreeFormInput,
                capturedAtMillis = input.postTimeMillis,
            )
        } else {
            null
        }

        val stableId = "${input.packageName}:${input.notificationKey}"
        val record = WhatsAppNotificationRecord(
            id = stableId,
            packageName = input.packageName,
            senderName = senderDisplay,
            messagePreview = previewDisplay,
            receivedTimestampMillis = input.postTimeMillis,
            isReplyAvailable = isReplyAvailable,
            originalNotificationKey = input.notificationKey,
            conversationTitle = input.messagingConversationTitle?.takeIf { it.isNotBlank() },
            hasPrivateRedactedContent = isPrivateWithoutPreview || isMissingContent,
            replyActionCount = replyCapableActions.size,
        )

        return ParsedWhatsAppNotification(
            record = record,
            actionRecord = actionRecord,
        )
    }

    fun parseStatusBarNotification(sbn: StatusBarNotification): ParsedWhatsAppNotification? {
        if (sbn.packageName != WHATSAPP_PACKAGE_NAME) {
            return null
        }
        return parse(extractRawInput(sbn))
    }

    fun extractRawInput(sbn: StatusBarNotification): RawNotificationInput {
        val notification = sbn.notification
        val extras = notification.extras

        val messagingStyle = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)
        val latestMessage = messagingStyle?.messages?.lastOrNull()

        val rawActions = notification.actions.orEmpty().mapNotNull { action ->
            val remoteInputs = action.remoteInputs
            val freeFormInput = remoteInputs?.firstOrNull { it.allowFreeFormInput }
                ?: remoteInputs?.firstOrNull()
            RawNotificationAction(
                title = action.title?.toString().orEmpty(),
                hasRemoteInput = freeFormInput != null,
                allowFreeFormInput = freeFormInput?.allowFreeFormInput == true,
                pendingIntent = action.actionIntent,
                remoteInput = freeFormInput,
            )
        }

        return RawNotificationInput(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            postTimeMillis = sbn.postTime,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            visibility = notification.visibility,
            extraTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extraText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extraBigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            messagingConversationTitle = messagingStyle?.conversationTitle?.toString(),
            latestMessageSender = latestMessage?.person?.name?.toString(),
            latestMessageText = latestMessage?.text?.toString(),
            actions = rawActions,
        )
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()

    companion object {
        const val WHATSAPP_PACKAGE_NAME = "com.whatsapp"
        const val FALLBACK_SENDER_NAME = "WhatsApp Contact"
        const val PRIVATE_CONTENT_PLACEHOLDER = "Private message content hidden by system settings"
        const val MISSING_CONTENT_PLACEHOLDER = "Message content unavailable"
        const val DEFAULT_REPLY_ACTION_TITLE = "Reply"
    }
}
