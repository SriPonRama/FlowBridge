package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.flowbridge.companion.data.models.CompanionUiState
import com.flowbridge.companion.permissions.NotificationPermissionHelper
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.FlowBridgePrimaryButton
import com.flowbridge.companion.ui.components.FlowBridgeSecondaryButton
import com.flowbridge.companion.ui.components.IntegrationPlaceholderCard
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.components.WatchConnectionCard
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing

@Composable
fun SettingsScreen(
    uiState: CompanionUiState,
    onOpenNotificationSettings: () -> Unit,
    onRefreshWatchStatus: () -> Unit,
    onSaveBackendBaseUrl: (String) -> Unit,
    onTestBackendHealth: () -> Unit,
    onOpenWisprCompatTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draftBackendUrl by remember(uiState.backendConfig.baseUrl) {
        mutableStateOf(uiState.backendConfig.baseUrl)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        item {
            FlowBridgeHeader(
                title = "Settings",
                subtitle = "Permissions, connectivity & speech backend",
                connectionLabel = if (uiState.hasNotificationAccess) "Enabled" else "Required",
                connectionColor = if (uiState.hasNotificationAccess) {
                    FlowBridgeColors.Success
                } else {
                    FlowBridgeColors.Error
                },
            )
        }

        // Notification Access Card
        item {
            FlowBridgeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Notification Access",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    StatusPill(
                        label = if (uiState.hasNotificationAccess) "Granted" else "Disabled",
                        accentColor = if (uiState.hasNotificationAccess) {
                            FlowBridgeColors.Success
                        } else {
                            FlowBridgeColors.Error
                        },
                    )
                }

                Text(
                    text = if (uiState.isListenerConnected) {
                        "Bound to Android NotificationManager"
                    } else {
                        "Enable Notification Access in Android Settings"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )

                Column(verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.xs)) {
                    NotificationPermissionHelper.setupSteps.forEachIndexed { index, step ->
                        Text(
                            text = "${index + 1}. $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = FlowBridgeColors.Charcoal,
                        )
                    }
                }

                FlowBridgePrimaryButton(
                    text = "Open Notification Settings",
                    onClick = onOpenNotificationSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Watch Connection Card
        item {
            WatchConnectionCard(
                watchConnection = uiState.watchConnection,
                onActionClick = onRefreshWatchStatus,
                actionLabel = "Refresh Watch Connection",
            )
        }

        // Speech Backend URL & Health
        item {
            val healthColor = when (uiState.backendHealthOk) {
                true -> FlowBridgeColors.Success
                false -> FlowBridgeColors.Error
                null -> FlowBridgeColors.GoldText
            }
            val healthLabel = when (uiState.backendHealthOk) {
                true -> "Ready"
                false -> "Unavailable"
                null -> "Unchecked"
            }

            FlowBridgeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "FastAPI Speech Backend",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    StatusPill(label = healthLabel, accentColor = healthColor)
                }

                OutlinedTextField(
                    value = draftBackendUrl,
                    onValueChange = { draftBackendUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Backend Base URL") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = FlowBridgeColors.White,
                        unfocusedContainerColor = FlowBridgeColors.White,
                        focusedTextColor = FlowBridgeColors.Charcoal,
                        unfocusedTextColor = FlowBridgeColors.Charcoal,
                        focusedBorderColor = FlowBridgeColors.Violet,
                        unfocusedBorderColor = FlowBridgeColors.WarmBorder,
                        focusedLabelColor = FlowBridgeColors.Violet,
                    ),
                )

                if (uiState.backendUrlError != null) {
                    Text(
                        text = uiState.backendUrlError,
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.Error,
                    )
                } else if (uiState.backendHealthStatus != null) {
                    Text(
                        text = uiState.backendHealthStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = healthColor,
                    )
                } else {
                    Text(
                        text = "Credentials stay on the backend only",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.MutedCharcoal,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                ) {
                    FlowBridgeSecondaryButton(
                        text = "Save URL",
                        onClick = { onSaveBackendBaseUrl(draftBackendUrl) },
                        modifier = Modifier.weight(1f),
                    )
                    FlowBridgePrimaryButton(
                        text = "Test /health",
                        onClick = onTestBackendHealth,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Permissions & Setup Summary
        item {
            FlowBridgeCard {
                Text(
                    text = "Setup Checklist",
                    style = MaterialTheme.typography.titleMedium,
                )
                val items = listOf(
                    "Phone Notification Access enabled in Android Settings",
                    "Official Wispr Flow installed with Accessibility Bubble active",
                    "Wear OS Microphone permission granted when starting Voice Reply",
                    "Paired watch and phone share applicationId com.flowbridge.companion",
                )
                items.forEachIndexed { i, text ->
                    Text(
                        text = "${i + 1}. $text",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.MutedCharcoal,
                    )
                }
            }
        }

        // Wispr Compatibility Test Card
        item {
            FlowBridgeCard(onClick = onOpenWisprCompatTest) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Wispr Compatibility Test",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelLarge,
                        color = FlowBridgeColors.Violet,
                    )
                }
                Text(
                    text = "Verify manual Wispr Flow Bubble text insertion",
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
            }
        }

        // Integration Status
        items(
            items = uiState.integrationPlaceholders,
            key = { it.name },
        ) { integration ->
            IntegrationPlaceholderCard(info = integration)
        }
    }
}
