package com.flowbridge.companion.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.flowbridge.companion.ui.CompanionViewModel
import com.flowbridge.companion.ui.screens.DashboardScreen
import com.flowbridge.companion.ui.screens.ReplyEditorScreen
import com.flowbridge.companion.ui.screens.ReplyEditorViewModel
import com.flowbridge.companion.ui.screens.SettingsScreen
import com.flowbridge.companion.ui.screens.WisprReplyTestScreen
import com.flowbridge.companion.ui.screens.WisprReplyTestViewModel
import com.flowbridge.companion.ui.theme.AccentCyan
import com.flowbridge.companion.ui.theme.BackgroundDark
import com.flowbridge.companion.ui.theme.SurfaceDark
import com.flowbridge.companion.ui.theme.SurfaceElevatedDark
import com.flowbridge.companion.ui.theme.TextSecondaryDark
import kotlinx.serialization.Serializable

@Serializable
sealed interface FlowBridgeDestination : NavKey {
    @Serializable
    data object Dashboard : FlowBridgeDestination

    @Serializable
    data object ReplyEditor : FlowBridgeDestination

    @Serializable
    data object Settings : FlowBridgeDestination

    @Serializable
    data object WisprTest : FlowBridgeDestination
}

@Composable
fun FlowBridgeApp(
    viewModel: CompanionViewModel = viewModel(),
    replyEditorViewModel: ReplyEditorViewModel = viewModel(),
    wisprTestViewModel: WisprReplyTestViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(FlowBridgeDestination.Dashboard)
    val currentDestination = backStack.lastOrNull() ?: FlowBridgeDestination.Dashboard

    fun navigateToDashboard() {
        if (currentDestination != FlowBridgeDestination.Dashboard) {
            backStack.clear()
            backStack.add(FlowBridgeDestination.Dashboard)
        }
    }

    fun navigateToReplyEditor() {
        if (currentDestination != FlowBridgeDestination.ReplyEditor) {
            backStack.add(FlowBridgeDestination.ReplyEditor)
        }
    }

    // Re-check Notification Access and Wear OS connection immediately when returning to the app.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshStatus(context)
    }

    // Automatically open Reply Editor when a newly transferred Phase C watch audio session arrives
    // and no active session is currently open in the editor.
    LaunchedEffect(replyEditorViewModel) {
        replyEditorViewModel.autoOpenSessionEvents.collect {
            navigateToReplyEditor()
        }
    }

    Scaffold(
        containerColor = BackgroundDark,
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.Dashboard,
                    onClick = { navigateToDashboard() },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Dashboard,
                            contentDescription = "Dashboard",
                        )
                    },
                    label = { Text("Dashboard") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentCyan,
                        selectedTextColor = AccentCyan,
                        indicatorColor = SurfaceElevatedDark,
                        unselectedIconColor = TextSecondaryDark,
                        unselectedTextColor = TextSecondaryDark,
                    ),
                )
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.ReplyEditor,
                    onClick = { navigateToReplyEditor() },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = "Reply Editor",
                        )
                    },
                    label = { Text("Reply Editor") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentCyan,
                        selectedTextColor = AccentCyan,
                        indicatorColor = SurfaceElevatedDark,
                        unselectedIconColor = TextSecondaryDark,
                        unselectedTextColor = TextSecondaryDark,
                    ),
                )
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.Settings,
                    onClick = {
                        if (currentDestination != FlowBridgeDestination.Settings) {
                            backStack.add(FlowBridgeDestination.Settings)
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                        )
                    },
                    label = { Text("Settings") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AccentCyan,
                        selectedTextColor = AccentCyan,
                        indicatorColor = SurfaceElevatedDark,
                        unselectedIconColor = TextSecondaryDark,
                        unselectedTextColor = TextSecondaryDark,
                    ),
                )
            }
        },
    ) { innerPadding ->
        NavDisplay(
            modifier = Modifier.padding(innerPadding),
            backStack = backStack,
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            },
            entryProvider = entryProvider {
                entry<FlowBridgeDestination.Dashboard> {
                    DashboardScreen(
                        uiState = uiState,
                        onEnableAccessClick = {
                            viewModel.openNotificationAccessSettings(context)
                        },
                        onSyncWatchClick = {
                            viewModel.syncWatchNow()
                        },
                        onReplySessionClick = { sessionId ->
                            replyEditorViewModel.selectSession(sessionId)
                            navigateToReplyEditor()
                        },
                        onOpenSettingsClick = {
                            if (currentDestination != FlowBridgeDestination.Settings) {
                                backStack.add(FlowBridgeDestination.Settings)
                            }
                        },
                    )
                }
                entry<FlowBridgeDestination.ReplyEditor> {
                    ReplyEditorScreen(
                        uiState = replyEditorViewModel.store.uiState,
                        onValueChange = { replyEditorViewModel.onValueChange(it) },
                        onClearClick = { replyEditorViewModel.clear() },
                        onPreviewClick = { replyEditorViewModel.preview() },
                        onEditFromPreviewClick = { replyEditorViewModel.returnToEdit() },
                        onApproveAndSendClick = { replyEditorViewModel.approveAndSend() },
                        onRetrySpeechBridgeClick = { replyEditorViewModel.retrySpeechBridge() },
                        onCancelClick = {
                            replyEditorViewModel.cancelSession()
                            navigateToDashboard()
                        },
                        onSelectOtherSession = { sessionId ->
                            replyEditorViewModel.selectSession(sessionId)
                        },
                        onBackToDashboard = { navigateToDashboard() },
                        onDoneAfterSent = {
                            replyEditorViewModel.doneAfterCompletion()
                            navigateToDashboard()
                        },
                    )
                }
                entry<FlowBridgeDestination.Settings> {
                    SettingsScreen(
                        uiState = uiState,
                        onOpenNotificationSettings = {
                            viewModel.openNotificationAccessSettings(context)
                        },
                        onRefreshWatchStatus = {
                            viewModel.refreshStatus(context)
                        },
                        onSaveBackendBaseUrl = { rawUrl ->
                            viewModel.updateBackendBaseUrl(rawUrl)
                        },
                        onTestBackendHealth = {
                            viewModel.testBackendHealth()
                        },
                        onOpenWisprCompatTest = {
                            if (currentDestination != FlowBridgeDestination.WisprTest) {
                                backStack.add(FlowBridgeDestination.WisprTest)
                            }
                        },
                    )
                }
                entry<FlowBridgeDestination.WisprTest> {
                    val wisprStateHolder = wisprTestViewModel.stateHolder
                    WisprReplyTestScreen(
                        uiState = wisprStateHolder.uiState,
                        onValueChange = { wisprStateHolder.onValueChange(it) },
                        onClearClick = { wisprStateHolder.clear() },
                        onPreviewClick = { wisprStateHolder.preview() },
                    )
                }
            },
        )
    }
}
