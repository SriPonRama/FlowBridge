package com.flowbridge.companion.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.flowbridge.companion.data.repository.FlowBridgeServiceLocator

/**
 * Listens for active Android notifications and captures WhatsApp ([com.whatsapp]) notifications
 * plus their in-memory reply handles without logging message content or serializing PendingIntents.
 */
class FlowBridgeNotificationListenerService : NotificationListenerService() {

    private val parser = WhatsAppNotificationParser()
    private val repository by lazy { FlowBridgeServiceLocator.notificationRepository }

    override fun onListenerConnected() {
        super.onListenerConnected()
        repository.setListenerConnected(true)
        Log.i(TAG, "NotificationListenerService connected")

        // Hydrate currently active WhatsApp notifications safely on connect.
        runCatching { activeNotifications }
            .getOrNull()
            ?.forEach { sbn -> processPostedNotification(sbn, syncWatch = false) }

        FlowBridgeServiceLocator.getWearDataLayerManager(applicationContext).syncNotificationsAsync()
    }

    override fun onListenerDisconnected() {
        repository.setListenerConnected(false)
        Log.i(TAG, "NotificationListenerService disconnected")
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        processPostedNotification(sbn, syncWatch = true)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName != WhatsAppNotificationParser.WHATSAPP_PACKAGE_NAME) return

        repository.removeNotification(sbn.key)
        val audioStorage = FlowBridgeServiceLocator.getAudioStorageManager(applicationContext)
        val speechCoordinator = FlowBridgeServiceLocator.getSpeechProcessingCoordinator(applicationContext)
        repository.replySessions.value
            .filter { it.notificationKey == sbn.key && it.status.isTerminal }
            .forEach {
                audioStorage.deleteAudioForSession(it.replySessionId)
                speechCoordinator.cleanupCompletedSession(it.replySessionId)
            }
        FlowBridgeServiceLocator.getWearDataLayerManager(applicationContext).syncNotificationsAsync()
        Log.d(TAG, "Removed WhatsApp notification key=${sbn.key.hashCode()}")
    }

    private fun processPostedNotification(sbn: StatusBarNotification, syncWatch: Boolean) {
        if (sbn.packageName != WhatsAppNotificationParser.WHATSAPP_PACKAGE_NAME) {
            return
        }

        val parsed = parser.parseStatusBarNotification(sbn)
        if (parsed == null) {
            // For example, a group-summary notification without a direct reply action.
            return
        }

        repository.upsertNotification(
            record = parsed.record,
            actionRecord = parsed.actionRecord,
        )
        if (syncWatch) {
            FlowBridgeServiceLocator.getWearDataLayerManager(applicationContext).syncNotificationsAsync()
        }
        // Log only non-sensitive metadata (no sender text or message body).
        Log.d(
            TAG,
            "Captured WhatsApp notification key=${sbn.key.hashCode()} replyAvailable=${parsed.record.isReplyAvailable}",
        )
    }

    private companion object {
        const val TAG = "FlowBridgeNLS"
    }
}
