package com.flowbridge.companion.permissions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.flowbridge.companion.service.FlowBridgeNotificationListenerService

/**
 * Checks notification-listener access status and builds safe Android Settings intents.
 * Never attempts to silently grant permissions.
 */
object NotificationPermissionHelper {

    fun isNotificationAccessEnabled(context: Context): Boolean {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (enabledPackages.contains(context.packageName)) {
            return true
        }

        val flatListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false

        val expectedComponent = ComponentName(
            context,
            FlowBridgeNotificationListenerService::class.java,
        ).flattenToString()

        return flatListeners.split(':').any { it.equals(expectedComponent, ignoreCase = true) }
    }

    fun openNotificationAccessSettings(context: Context) {
        val listenerIntent = createNotificationAccessIntent(context).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(listenerIntent) }.isSuccess
        if (!started) {
            val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallbackIntent)
        }
    }

    fun createNotificationAccessIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val componentName = ComponentName(
                context,
                FlowBridgeNotificationListenerService::class.java,
            )
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    componentName.flattenToString(),
                )
            }
        }
        return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    val setupSteps: List<String> = listOf(
        "Tap \"Open Notification Access Settings\" below.",
        "Locate \"FlowBridge\" in the Notification access list.",
        "Toggle access ON and confirm the Android system prompt.",
        "Return to FlowBridge — monitoring activates automatically when WhatsApp notifications arrive.",
    )
}
