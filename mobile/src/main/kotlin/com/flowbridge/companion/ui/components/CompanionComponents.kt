package com.flowbridge.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.communication.WatchConnectionState
import com.flowbridge.companion.data.models.IntegrationPlaceholderInfo
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.orchestration.OrchestratedSessionSnapshot
import com.flowbridge.companion.orchestration.WorkflowSessionStage
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeElevation
import com.flowbridge.companion.ui.theme.FlowBridgeRadii
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FlowBridgeHeader(
    title: String,
    subtitle: String,
    connectionLabel: String,
    connectionColor: Color,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = FlowBridgeColors.Charcoal,
                )
                StatusPill(
                    label = connectionLabel,
                    accentColor = connectionColor,
                )
            }
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = FlowBridgeColors.Charcoal,
                )
            }
        }
    }
}

@Composable
fun FlowBridgeCard(
    modifier: Modifier = Modifier,
    borderColor: Color = FlowBridgeColors.WarmBorder,
    containerColor: Color = FlowBridgeColors.White,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(FlowBridgeRadii.lg),
            colors = CardDefaults.cardColors(containerColor = containerColor),
            elevation = CardDefaults.cardElevation(defaultElevation = FlowBridgeElevation.subtle),
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(
                modifier = Modifier.padding(FlowBridgeSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                content = content,
            )
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(FlowBridgeRadii.lg),
            colors = CardDefaults.cardColors(containerColor = containerColor),
            elevation = CardDefaults.cardElevation(defaultElevation = FlowBridgeElevation.subtle),
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(
                modifier = Modifier.padding(FlowBridgeSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                content = content,
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(FlowBridgeRadii.pill),
        color = accentColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun FlowBridgePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(FlowBridgeRadii.md),
        colors = ButtonDefaults.buttonColors(
            containerColor = FlowBridgeColors.Violet,
            contentColor = FlowBridgeColors.White,
            disabledContainerColor = FlowBridgeColors.SoftBeige,
            disabledContentColor = FlowBridgeColors.MutedCharcoal,
        ),
    ) {
        Text(text = text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun FlowBridgeSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(FlowBridgeRadii.md),
        border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = FlowBridgeColors.Charcoal,
        ),
    ) {
        Text(text = text, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun WatchConnectionCard(
    watchConnection: WatchConnectionState,
    onActionClick: () -> Unit,
    actionLabel: String,
    modifier: Modifier = Modifier,
) {
    val statusColor = when {
        watchConnection.isConnected -> FlowBridgeColors.Success
        watchConnection.lastError != null -> FlowBridgeColors.Error
        else -> FlowBridgeColors.GoldText
    }
    val statusLabel = when {
        watchConnection.isConnected -> "Connected (${watchConnection.connectedNodeCount})"
        watchConnection.lastError != null -> "Error"
        else -> "Disconnected"
    }
    val supportingLine = when {
        watchConnection.lastError != null -> watchConnection.lastError
        watchConnection.connectedNodeNames.isNotEmpty() ->
            watchConnection.connectedNodeNames.joinToString(", ")
        watchConnection.lastSyncAtMillis != null ->
            "Synced ${formatTimestamp(watchConnection.lastSyncAtMillis)}"
        else -> "Pair Wear OS app (${watchConnection.localApplicationId.ifBlank { "com.flowbridge.companion" }})"
    }

    FlowBridgeCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Watch,
                    contentDescription = null,
                    tint = statusColor,
                )
                Text(
                    text = "Phone–Watch Link",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            StatusPill(label = statusLabel, accentColor = statusColor)
        }

        Text(
            text = supportingLine,
            style = MaterialTheme.typography.bodySmall,
            color = if (watchConnection.lastError != null) FlowBridgeColors.Error else FlowBridgeColors.MutedCharcoal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        OutlinedButton(
            onClick = onActionClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(FlowBridgeRadii.md),
            border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
        ) {
            Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = FlowBridgeColors.Violet,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            Text(text = actionLabel, color = FlowBridgeColors.Violet, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun MonitoringStatusCard(
    hasNotificationAccess: Boolean,
    isListenerConnected: Boolean,
    onEnableAccessClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = hasNotificationAccess && isListenerConnected
    val statusColor = when {
        active -> FlowBridgeColors.Success
        hasNotificationAccess -> FlowBridgeColors.GoldText
        else -> FlowBridgeColors.Error
    }
    val statusLabel = when {
        active -> "Active"
        hasNotificationAccess -> "Waiting"
        else -> "Access Needed"
    }
    val supportingLine = when {
        active -> "Listening for WhatsApp replies in memory"
        hasNotificationAccess -> "Waiting for Android notification service bind"
        else -> "Grant Notification Access to detect incoming messages"
    }

    FlowBridgeCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (hasNotificationAccess) {
                        Icons.Rounded.NotificationsActive
                    } else {
                        Icons.Rounded.NotificationsOff
                    },
                    contentDescription = null,
                    tint = statusColor,
                )
                Text(
                    text = "Notification Access",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            StatusPill(label = statusLabel, accentColor = statusColor)
        }

        Text(
            text = supportingLine,
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
        )

        if (!hasNotificationAccess) {
            FlowBridgePrimaryButton(
                text = "Enable Notification Access",
                onClick = onEnableAccessClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun NotificationMessageCard(
    notification: WhatsAppNotificationRecord,
    modifier: Modifier = Modifier,
) {
    val replyColor = if (notification.isReplyAvailable) FlowBridgeColors.Success else FlowBridgeColors.GoldText
    FlowBridgeCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = notification.senderName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            Text(
                text = formatTimestamp(notification.receivedTimestampMillis),
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
        }

        Text(
            text = notification.messagePreview,
            style = MaterialTheme.typography.bodyMedium,
            color = if (notification.hasPrivateRedactedContent) {
                FlowBridgeColors.MutedCharcoal
            } else {
                FlowBridgeColors.Charcoal
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (notification.isReplyAvailable) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                contentDescription = null,
                tint = replyColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = if (notification.isReplyAvailable) {
                    "Ready for Wear OS voice reply"
                } else {
                    "Read-only notification"
                },
                style = MaterialTheme.typography.labelMedium,
                color = replyColor,
            )
        }
    }
}

@Composable
fun EmptyMessagesCard(
    hasNotificationAccess: Boolean,
    modifier: Modifier = Modifier,
) {
    FlowBridgeCard(
        modifier = modifier,
        containerColor = FlowBridgeColors.SoftBeige.copy(alpha = 0.45f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = FlowBridgeSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.xs),
        ) {
            Icon(
                imageVector = Icons.Rounded.MarkChatUnread,
                contentDescription = null,
                tint = FlowBridgeColors.Violet,
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = "No active WhatsApp notifications",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = if (hasNotificationAccess) {
                    "Incoming notifications appear here automatically"
                } else {
                    "Enable Notification Access above to start listening"
                },
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
        }
    }
}

@Composable
fun OrchestratedSessionRow(
    snapshot: OrchestratedSessionSnapshot,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val badgeColor = when (snapshot.workflowStage) {
        WorkflowSessionStage.SENT -> FlowBridgeColors.Success
        WorkflowSessionStage.TTS_AUDIO_READY,
        WorkflowSessionStage.AWAITING_USER_APPROVAL -> FlowBridgeColors.Violet
        WorkflowSessionStage.FAILED,
        WorkflowSessionStage.NOTIFICATION_UNAVAILABLE -> FlowBridgeColors.Error
        WorkflowSessionStage.CANCELLED,
        WorkflowSessionStage.EXPERIMENTAL_PLAYBACK -> FlowBridgeColors.GoldText
        else -> FlowBridgeColors.Violet
    }

    val supportingLine: String = when {
        snapshot.failureOrCancelReason != null -> snapshot.failureOrCancelReason
        !snapshot.isNotificationAvailable -> "Original notification no longer active"
        snapshot.draftText.isNotBlank() -> "Draft: ${snapshot.draftText.trim()}"
        snapshot.ttsAudioRecord != null -> String.format(
            Locale.getDefault(),
            "TTS audio cached (%.1fs) • Tap to open editor",
            snapshot.ttsAudioRecord.durationMillis / 1000.0,
        )
        snapshot.watchAudioDurationMillis != null -> String.format(
            Locale.getDefault(),
            "Watch recording (%.1fs) • Tap to open editor",
            snapshot.watchAudioDurationMillis / 1000.0,
        )
        else -> "Tap to open Reply Editor"
    }

    FlowBridgeCard(
        modifier = modifier,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = snapshot.senderDisplayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            StatusPill(
                label = snapshot.workflowStage.label,
                accentColor = badgeColor,
            )
        }
        Text(
            text = supportingLine,
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ReplySessionRow(
    session: ReplySession,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val badgeColor = when (session.status) {
        ReplySessionStatus.SENT -> FlowBridgeColors.Success
        ReplySessionStatus.FAILED -> FlowBridgeColors.Error
        ReplySessionStatus.CANCELLED -> FlowBridgeColors.GoldText
        else -> FlowBridgeColors.Violet
    }
    FlowBridgeCard(
        modifier = modifier,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = session.senderDisplayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            StatusPill(
                label = session.status.name,
                accentColor = badgeColor,
            )
        }
        Text(
            text = session.failureReason ?: "Tap to open Reply Editor",
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun IntegrationPlaceholderCard(
    info: IntegrationPlaceholderInfo,
    modifier: Modifier = Modifier,
) {
    val pillColor = if (info.statusLabel == "EXPERIMENTAL") {
        FlowBridgeColors.GoldText
    } else {
        FlowBridgeColors.MutedCharcoal
    }
    FlowBridgeCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = info.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            StatusPill(
                label = info.statusLabel,
                accentColor = pillColor,
            )
        }
        Text(
            text = info.summary,
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}
