package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.data.models.CompanionUiState
import com.flowbridge.companion.ui.components.EmptyMessagesCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.MonitoringStatusCard
import com.flowbridge.companion.ui.components.NotificationMessageCard
import com.flowbridge.companion.ui.components.ReplySessionRow
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.components.WatchConnectionCard
import com.flowbridge.companion.ui.theme.AccentAmber
import com.flowbridge.companion.ui.theme.AccentCyan
import com.flowbridge.companion.ui.theme.AccentEmerald
import com.flowbridge.companion.ui.theme.AccentRose
import com.flowbridge.companion.ui.theme.TextSecondaryDark

@Composable
fun DashboardScreen(
    uiState: CompanionUiState,
    onEnableAccessClick: () -> Unit,
    onSyncWatchClick: () -> Unit,
    onReplySessionClick: (String) -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connectionColor = when {
        uiState.hasNotificationAccess && uiState.isListenerConnected -> AccentEmerald
        uiState.hasNotificationAccess -> AccentAmber
        else -> AccentRose
    }
    val connectionLabel = when {
        uiState.hasNotificationAccess && uiState.isListenerConnected -> "Active"
        uiState.hasNotificationAccess -> "Waiting"
        else -> "Permission Needed"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            FlowBridgeHeader(
                title = "FlowBridge",
                subtitle = "Phase E2 • Companion, Wear OS & Wispr Reply Editor",
                connectionLabel = connectionLabel,
                connectionColor = connectionColor,
                onOpenSettings = onOpenSettingsClick,
            )
        }

        item {
            MonitoringStatusCard(
                hasNotificationAccess = uiState.hasNotificationAccess,
                isListenerConnected = uiState.isListenerConnected,
                onEnableAccessClick = onEnableAccessClick,
            )
        }

        item {
            WatchConnectionCard(
                watchConnection = uiState.watchConnection,
                onActionClick = onSyncWatchClick,
                actionLabel = "Sync Notifications to Watch",
            )
        }

        if (uiState.activeReplySessions.isNotEmpty()) {
            item {
                Text(
                    text = "Watch Reply Sessions (tap to open)",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(
                items = uiState.activeReplySessions.take(5),
                key = { it.replySessionId },
            ) { session ->
                ReplySessionRow(
                    session = session,
                    onClick = { onReplySessionClick(session.replySessionId) },
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recent WhatsApp Messages",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Automated TTS-to-Wispr bridging is NOT IMPLEMENTED; dictate manually via Wispr Bubble in Reply Editor",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark,
                    )
                }
                StatusPill(
                    label = "${uiState.recentNotifications.size} active",
                    accentColor = AccentCyan,
                )
            }
        }

        if (uiState.recentNotifications.isEmpty()) {
            item {
                EmptyMessagesCard(hasNotificationAccess = uiState.hasNotificationAccess)
            }
        } else {
            items(
                items = uiState.recentNotifications,
                key = { it.originalNotificationKey },
            ) { record ->
                NotificationMessageCard(notification = record)
            }
        }
    }
}
