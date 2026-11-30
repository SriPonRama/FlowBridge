package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.data.models.CompanionUiState
import com.flowbridge.companion.permissions.NotificationPermissionHelper
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.IntegrationPlaceholderCard
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.components.WatchConnectionCard
import com.flowbridge.companion.ui.theme.AccentAmber
import com.flowbridge.companion.ui.theme.AccentCyan
import com.flowbridge.companion.ui.theme.AccentEmerald
import com.flowbridge.companion.ui.theme.AccentRose
import com.flowbridge.companion.ui.theme.BorderSubtleDark
import com.flowbridge.companion.ui.theme.SurfaceDark
import com.flowbridge.companion.ui.theme.SurfaceElevatedDark
import com.flowbridge.companion.ui.theme.TextPrimaryDark
import com.flowbridge.companion.ui.theme.TextSecondaryDark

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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            FlowBridgeHeader(
                title = "Settings",
                subtitle = "Permissions, Watch Link & Upcoming Phases",
                connectionLabel = if (uiState.hasNotificationAccess) "Access Granted" else "Access Required",
                connectionColor = if (uiState.hasNotificationAccess) AccentEmerald else AccentRose,
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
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
                        Text(
                            text = "Notification Access",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        StatusPill(
                            label = if (uiState.hasNotificationAccess) "Enabled" else "Disabled",
                            accentColor = if (uiState.hasNotificationAccess) AccentEmerald else AccentRose,
                        )
                    }

                    Text(
                        text = if (uiState.isListenerConnected) {
                            "Listener service is bound to Android NotificationManager."
                        } else {
                            "Listener service is not currently bound. Enable Notification Access in Android Settings."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NotificationPermissionHelper.setupSteps.forEachIndexed { index, step ->
                            Text(
                                text = "${index + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimaryDark,
                            )
                        }
                    }

                    Button(
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCyan,
                            contentColor = Color(0xFF04131D),
                        ),
                    ) {
                        Text(
                            text = "Open Notification Access Settings",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        item {
            WatchConnectionCard(
                watchConnection = uiState.watchConnection,
                onActionClick = onRefreshWatchStatus,
                actionLabel = "Refresh Watch Connection",
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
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
                        Text(
                            text = "FastAPI Speech Backend",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val healthPillColor = when (uiState.backendHealthOk) {
                            true -> AccentEmerald
                            false -> AccentRose
                            null -> AccentAmber
                        }
                        val healthPillLabel = when (uiState.backendHealthOk) {
                            true -> "Ready"
                            false -> "Unavailable"
                            null -> "Unchecked"
                        }
                        StatusPill(label = healthPillLabel, accentColor = healthPillColor)
                    }

                    Text(
                        text = "Timeouts: ${uiState.backendConfig.connectTimeoutSeconds}s connect / ${uiState.backendConfig.readTimeoutSeconds}s read • Max upload: ${uiState.backendConfig.maxUploadBytes / 1024} KB • Credentials stay on backend.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark,
                    )

                    OutlinedTextField(
                        value = draftBackendUrl,
                        onValueChange = { draftBackendUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Backend Base URL") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = SurfaceElevatedDark,
                            unfocusedContainerColor = SurfaceElevatedDark,
                            focusedTextColor = TextPrimaryDark,
                            unfocusedTextColor = TextPrimaryDark,
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = BorderSubtleDark,
                        ),
                    )

                    if (uiState.backendUrlError != null) {
                        Text(
                            text = uiState.backendUrlError,
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentRose,
                        )
                    }

                    if (uiState.backendHealthStatus != null) {
                        Text(
                            text = uiState.backendHealthStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (uiState.backendHealthOk) {
                                true -> AccentEmerald
                                false -> AccentRose
                                null -> TextSecondaryDark
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onSaveBackendBaseUrl(draftBackendUrl) },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, BorderSubtleDark),
                        ) {
                            Text("Save URL", color = TextPrimaryDark)
                        }
                        Button(
                            onClick = onTestBackendHealth,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentCyan,
                                contentColor = Color(0xFF04131D),
                            ),
                        ) {
                            Text("Test /health", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = onOpenWisprCompatTest,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SurfaceDark,
                    contentColor = AccentCyan,
                ),
                border = BorderStroke(1.dp, BorderSubtleDark),
            ) {
                Text(
                    text = "Open Standalone Wispr Compatibility Test (E1)",
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Upcoming Integrations",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusPill(
                    label = "NOT IMPLEMENTED",
                    accentColor = AccentAmber,
                )
            }
        }

        items(
            items = uiState.integrationPlaceholders,
            key = { it.name },
        ) { integration ->
            IntegrationPlaceholderCard(info = integration)
        }
    }
}
