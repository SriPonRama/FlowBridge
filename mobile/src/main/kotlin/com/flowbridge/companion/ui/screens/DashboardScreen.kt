package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.flowbridge.companion.data.models.CompanionUiState
import com.flowbridge.companion.ui.components.EmptyMessagesCard
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.FlowBridgePrimaryButton
import com.flowbridge.companion.ui.components.MonitoringStatusCard
import com.flowbridge.companion.ui.components.NotificationMessageCard
import com.flowbridge.companion.ui.components.OrchestratedSessionRow
import com.flowbridge.companion.ui.components.ReplySessionRow
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.components.WatchConnectionCard
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing

@Composable
fun DashboardScreen(
    uiState: CompanionUiState,
    onEnableAccessClick: () -> Unit,
    onSyncWatchClick: () -> Unit,
    onReplySessionClick: (String) -> Unit,
    onOpenReplyEditorClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connectionColor = when {
        uiState.hasNotificationAccess && uiState.isListenerConnected -> FlowBridgeColors.Success
        uiState.hasNotificationAccess -> FlowBridgeColors.GoldText
        else -> FlowBridgeColors.Error
    }
    val connectionLabel = when {
        uiState.hasNotificationAccess && uiState.isListenerConnected -> "Ready"
        uiState.hasNotificationAccess -> "Waiting"
        else -> "Setup Needed"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        item {
            FlowBridgeHeader(
                title = "FlowBridge",
                subtitle = "Wear OS • WhatsApp • Wispr Flow",
                connectionLabel = connectionLabel,
                connectionColor = connectionColor,
                onOpenSettings = onOpenSettingsClick,
            )
        }

        // Priority 1: Phone–Watch Connection
        item {
            WatchConnectionCard(
                watchConnection = uiState.watchConnection,
                onActionClick = onSyncWatchClick,
                actionLabel = "Sync Notifications to Watch",
            )
        }

        // Priority 2: Notification Access
        item {
            MonitoringStatusCard(
                hasNotificationAccess = uiState.hasNotificationAccess,
                isListenerConnected = uiState.isListenerConnected,
                onEnableAccessClick = onEnableAccessClick,
            )
        }

        // Priority 3: Recent Reply Sessions
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = FlowBridgeSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Reply Sessions",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onOpenReplyEditorClick) {
                    Text("Open Editor", color = FlowBridgeColors.Violet)
                }
            }
        }

        if (uiState.orchestratedSessions.isNotEmpty()) {
            items(
                items = uiState.orchestratedSessions.take(6),
                key = { it.replySessionId },
            ) { snapshot ->
                OrchestratedSessionRow(
                    snapshot = snapshot,
                    onClick = { onReplySessionClick(snapshot.replySessionId) },
                )
            }
        } else if (uiState.activeReplySessions.isNotEmpty()) {
            items(
                items = uiState.activeReplySessions.take(6),
                key = { it.replySessionId },
            ) { session ->
                ReplySessionRow(
                    session = session,
                    onClick = { onReplySessionClick(session.replySessionId) },
                )
            }
        } else {
            // Priority 4: Primary Voice-Reply guidance action when no active sessions exist
            item {
                FlowBridgeCard(containerColor = FlowBridgeColors.SoftBeige.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Voice Reply",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        StatusPill(
                            label = "Wear OS",
                            accentColor = FlowBridgeColors.Violet,
                        )
                    }
                    Text(
                        text = "Tap Voice Reply on a watch notification or open Reply Editor directly",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.MutedCharcoal,
                    )
                    FlowBridgePrimaryButton(
                        text = "Open Reply Editor",
                        onClick = onOpenReplyEditorClick,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Recent Notifications
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = FlowBridgeSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Notifications",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusPill(
                    label = "${uiState.recentNotifications.size} active",
                    accentColor = FlowBridgeColors.Violet,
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
