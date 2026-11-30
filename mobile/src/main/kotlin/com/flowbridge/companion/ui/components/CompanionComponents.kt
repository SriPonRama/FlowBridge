package com.flowbridge.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WarningAmber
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
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import com.flowbridge.companion.ui.theme.AccentAmber
import com.flowbridge.companion.ui.theme.AccentCyan
import com.flowbridge.companion.ui.theme.AccentEmerald
import com.flowbridge.companion.ui.theme.AccentRose
import com.flowbridge.companion.ui.theme.BorderSubtleDark
import com.flowbridge.companion.ui.theme.SurfaceDark
import com.flowbridge.companion.ui.theme.SurfaceElevatedDark
import com.flowbridge.companion.ui.theme.TextPrimaryDark
import com.flowbridge.companion.ui.theme.TextSecondaryDark
import com.flowbridge.companion.ui.theme.WhatsAppGreen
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimaryDark,
                )
                StatusPill(
                    label = connectionLabel,
                    accentColor = connectionColor,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
            )
        }

        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Open Settings",
                    tint = TextSecondaryDark,
                )
            }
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
        shape = RoundedCornerShape(999.dp),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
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
fun MonitoringStatusCard(
    hasNotificationAccess: Boolean,
    isListenerConnected: Boolean,
    onEnableAccessClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val monitoringActive = hasNotificationAccess && isListenerConnected
    val statusColor = when {
        monitoringActive -> AccentEmerald
        hasNotificationAccess -> AccentAmber
        else -> AccentRose
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                    Column {
                        Text(
                            text = "WhatsApp Monitoring",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Package filter: com.whatsapp",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                StatusPill(
                    label = when {
                        monitoringActive -> "Listening"
                        hasNotificationAccess -> "Binding"
                        else -> "Paused"
                    },
                    accentColor = statusColor,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceElevatedDark)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (hasNotificationAccess) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.WarningAmber
                        },
                        contentDescription = null,
                        tint = if (hasNotificationAccess) AccentEmerald else AccentAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (hasNotificationAccess) {
                            "Notification Access granted"
                        } else {
                            "Notification Access required to detect WhatsApp messages"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimaryDark,
                    )
                }

                if (!hasNotificationAccess) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onEnableAccessClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCyan,
                            contentColor = Color(0xFF04131D),
                        ),
                    ) {
                        Text("Enable", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationMessageCard(
    notification: WhatsAppNotificationRecord,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = WhatsAppGreen.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, WhatsAppGreen.copy(alpha = 0.4f)),
                    ) {
                        Text(
                            text = "WhatsApp",
                            style = MaterialTheme.typography.labelMedium,
                            color = WhatsAppGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = notification.senderName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = formatTimestamp(notification.receivedTimestampMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }

            if (!notification.conversationTitle.isNullOrBlank() &&
                notification.conversationTitle != notification.senderName
            ) {
                Text(
                    text = "Chat: ${notification.conversationTitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentCyan,
                )
            }

            Text(
                text = notification.messagePreview,
                style = MaterialTheme.typography.bodyMedium,
                color = if (notification.hasPrivateRedactedContent) {
                    TextSecondaryDark
                } else {
                    TextPrimaryDark
                },
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val replyColor = if (notification.isReplyAvailable) AccentEmerald else AccentAmber
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (notification.isReplyAvailable) {
                            Icons.AutoMirrored.Rounded.Reply
                        } else {
                            Icons.Rounded.Block
                        },
                        contentDescription = null,
                        tint = replyColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (notification.isReplyAvailable) {
                            "Direct reply available"
                        } else {
                            "No RemoteInput reply action"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = replyColor,
                    )
                }

                Text(
                    text = "In-memory key ready",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }
        }
    }
}

@Composable
fun EmptyMessagesCard(
    hasNotificationAccess: Boolean,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MarkChatUnread,
                contentDescription = null,
                tint = AccentCyan,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = "No WhatsApp messages detected yet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (hasNotificationAccess) {
                    "New incoming WhatsApp notifications on this device will appear here automatically."
                } else {
                    "Grant Notification Access in Settings so FlowBridge can listen for real WhatsApp notifications."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun IntegrationPlaceholderCard(
    info: IntegrationPlaceholderInfo,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = info.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    label = info.statusLabel,
                    accentColor = AccentAmber,
                )
            }
            Text(
                text = "${info.targetPhase} • ${info.summary}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
            )
        }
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
        watchConnection.isConnected -> AccentEmerald
        watchConnection.lastError != null -> AccentRose
        else -> AccentAmber
    }
    val statusLabel = when {
        watchConnection.isConnected -> "Connected (${watchConnection.connectedNodeCount})"
        watchConnection.lastError != null -> "Error"
        else -> "No Watch Connected"
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Watch,
                        contentDescription = null,
                        tint = statusColor,
                    )
                    Column {
                        Text(
                            text = "Wear OS Watch Link",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (watchConnection.connectedNodeNames.isNotEmpty()) {
                                "Nodes: ${watchConnection.connectedNodeNames.joinToString(", ")}"
                            } else {
                                "Identity: ${watchConnection.localApplicationId.ifBlank { "com.flowbridge.companion" }}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                StatusPill(label = statusLabel, accentColor = statusColor)
            }

            if (watchConnection.lastError != null) {
                Text(
                    text = watchConnection.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentRose,
                )
            } else if (watchConnection.lastSyncAtMillis != null) {
                Text(
                    text = "Last watch sync: ${formatTimestamp(watchConnection.lastSyncAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }

            OutlinedButton(
                onClick = onActionClick,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, BorderSubtleDark),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = actionLabel, color = AccentCyan)
            }
        }
    }
}

@Composable
fun ReplySessionRow(
    session: ReplySession,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val badgeColor = when (session.status) {
        ReplySessionStatus.SENT -> AccentEmerald
        ReplySessionStatus.FAILED -> AccentRose
        ReplySessionStatus.CANCELLED -> AccentAmber
        else -> AccentCyan
    }
    Card(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Reply to ${session.senderDisplayName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                val failure = session.failureReason
                val audioBytes = session.audioByteSize
                val audioDuration = session.audioDurationMillis
                val detailText: String = when {
                    failure != null -> failure
                    audioBytes != null && audioDuration != null -> {
                        val kb = audioBytes / 1024.0
                        val secs = audioDuration / 1000.0
                        String.format(
                            Locale.getDefault(),
                            "Watch audio cached (%.1fs, %.1f KB) • Tap to open Reply Editor",
                            secs,
                            kb,
                        )
                    }
                    else -> "Session ${session.replySessionId.take(8)}"
                }
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = session.status.name,
                accentColor = badgeColor,
            )
        }
    }
}

private fun formatTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return "Unknown time"
    val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}
