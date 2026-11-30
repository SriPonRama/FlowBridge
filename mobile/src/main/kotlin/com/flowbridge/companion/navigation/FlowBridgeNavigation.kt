package com.flowbridge.companion.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Person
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
import com.flowbridge.companion.auth.AuthSessionState
import com.flowbridge.companion.ui.CompanionViewModel
import com.flowbridge.companion.ui.auth.AuthViewModel
import com.flowbridge.companion.ui.auth.ForgotPasswordScreen
import com.flowbridge.companion.ui.auth.LoginScreen
import com.flowbridge.companion.ui.auth.RestoringSessionScreen
import com.flowbridge.companion.ui.auth.SignUpScreen
import com.flowbridge.companion.ui.auth.WelcomeScreen
import com.flowbridge.companion.ui.screens.DashboardScreen
import com.flowbridge.companion.ui.screens.ProfileScreen
import com.flowbridge.companion.ui.screens.ReplyEditorScreen
import com.flowbridge.companion.ui.screens.ReplyEditorViewModel
import com.flowbridge.companion.ui.screens.SettingsScreen
import com.flowbridge.companion.ui.screens.WisprReplyTestScreen
import com.flowbridge.companion.ui.screens.WisprReplyTestViewModel
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import kotlinx.serialization.Serializable

@Serializable
sealed interface AuthDestination : NavKey {
    @Serializable
    data object Welcome : AuthDestination

    @Serializable
    data object SignUp : AuthDestination

    @Serializable
    data object Login : AuthDestination

    @Serializable
    data object ForgotPassword : AuthDestination
}

@Serializable
sealed interface FlowBridgeDestination : NavKey {
    @Serializable
    data object Dashboard : FlowBridgeDestination

    @Serializable
    data object ReplyEditor : FlowBridgeDestination

    @Serializable
    data object Settings : FlowBridgeDestination

    @Serializable
    data object Profile : FlowBridgeDestination

    @Serializable
    data object WisprTest : FlowBridgeDestination
}

@Composable
fun FlowBridgeApp(
    authViewModel: AuthViewModel = viewModel(),
    viewModel: CompanionViewModel = viewModel(),
    replyEditorViewModel: ReplyEditorViewModel = viewModel(),
    wisprTestViewModel: WisprReplyTestViewModel = viewModel(),
) {
    val authUiState by authViewModel.uiState.collectAsStateWithLifecycle()

    when (authUiState.sessionState) {
        AuthSessionState.Restoring -> {
            RestoringSessionScreen(
                isSubmitting = authUiState.isSubmitting,
                onRetryRestore = { authViewModel.retryRestoreSession() },
            )
        }

        is AuthSessionState.Unauthenticated -> {
            val authBackStack = rememberNavBackStack(AuthDestination.Welcome)
            NavDisplay(
                backStack = authBackStack,
                onBack = {
                    if (authBackStack.size > 1) {
                        authBackStack.removeLastOrNull()
                        authViewModel.clearFeedback()
                    }
                },
                entryProvider = entryProvider {
                    entry<AuthDestination.Welcome> {
                        WelcomeScreen(
                            authUiState = authUiState,
                            onSignUpClick = {
                                authViewModel.clearFeedback()
                                authBackStack.add(AuthDestination.SignUp)
                            },
                            onLoginClick = {
                                authViewModel.clearFeedback()
                                authBackStack.add(AuthDestination.Login)
                            },
                            onRetryRestoreClick = { authViewModel.retryRestoreSession() },
                            onSaveBackendUrl = { authViewModel.saveBackendUrl(it) },
                            onTestBackendConnection = { authViewModel.testBackendConnection() },
                        )
                    }
                    entry<AuthDestination.SignUp> {
                        SignUpScreen(
                            authUiState = authUiState,
                            onSubmitSignUp = { name, email, pw, confirm ->
                                authViewModel.submitSignUp(name, email, pw, confirm)
                            },
                            onNavigateToLogin = {
                                authViewModel.clearFeedback()
                                authBackStack.removeLastOrNull()
                                authBackStack.add(AuthDestination.Login)
                            },
                            onBack = {
                                authViewModel.clearFeedback()
                                authBackStack.removeLastOrNull()
                            },
                        )
                    }
                    entry<AuthDestination.Login> {
                        LoginScreen(
                            authUiState = authUiState,
                            onSubmitLogin = { email, pw -> authViewModel.submitLogin(email, pw) },
                            onForgotPasswordClick = {
                                authViewModel.clearFeedback()
                                authBackStack.add(AuthDestination.ForgotPassword)
                            },
                            onNavigateToSignUp = {
                                authViewModel.clearFeedback()
                                authBackStack.removeLastOrNull()
                                authBackStack.add(AuthDestination.SignUp)
                            },
                            onBack = {
                                authViewModel.clearFeedback()
                                authBackStack.removeLastOrNull()
                            },
                        )
                    }
                    entry<AuthDestination.ForgotPassword> {
                        ForgotPasswordScreen(
                            authUiState = authUiState,
                            onSubmitForgotPassword = { email -> authViewModel.submitForgotPassword(email) },
                            onBack = {
                                authViewModel.clearFeedback()
                                authBackStack.removeLastOrNull()
                            },
                        )
                    }
                },
            )
        }

        is AuthSessionState.Authenticated -> {
            AuthenticatedFlowBridgeShell(
                authViewModel = authViewModel,
                viewModel = viewModel,
                replyEditorViewModel = replyEditorViewModel,
                wisprTestViewModel = wisprTestViewModel,
            )
        }
    }
}

@Composable
private fun AuthenticatedFlowBridgeShell(
    authViewModel: AuthViewModel,
    viewModel: CompanionViewModel,
    replyEditorViewModel: ReplyEditorViewModel,
    wisprTestViewModel: WisprReplyTestViewModel,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authUiState by authViewModel.uiState.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(FlowBridgeDestination.Dashboard)
    val currentDestination = backStack.lastOrNull() ?: FlowBridgeDestination.Dashboard

    fun navigateToDashboard() {
        if (currentDestination != FlowBridgeDestination.Dashboard) {
            backStack.clear()
            backStack.add(FlowBridgeDestination.Dashboard)
        }
    }

    fun navigateToSingleTop(destination: FlowBridgeDestination) {
        if (currentDestination != destination) {
            backStack.add(destination)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshStatus(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        replyEditorViewModel.onAppBackgrounded()
    }

    LaunchedEffect(replyEditorViewModel) {
        replyEditorViewModel.autoOpenSessionEvents.collect {
            navigateToSingleTop(FlowBridgeDestination.ReplyEditor)
        }
    }

    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = FlowBridgeColors.Violet,
        selectedTextColor = FlowBridgeColors.Violet,
        indicatorColor = FlowBridgeColors.VioletTint,
        unselectedIconColor = FlowBridgeColors.MutedCharcoal,
        unselectedTextColor = FlowBridgeColors.MutedCharcoal,
    )

    Scaffold(
        containerColor = FlowBridgeColors.WarmGrey,
        bottomBar = {
            NavigationBar(containerColor = FlowBridgeColors.White) {
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.Dashboard,
                    onClick = { navigateToDashboard() },
                    icon = { Icon(Icons.Rounded.Dashboard, contentDescription = "Dashboard") },
                    label = { Text("Dashboard") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.ReplyEditor,
                    onClick = { navigateToSingleTop(FlowBridgeDestination.ReplyEditor) },
                    icon = { Icon(Icons.Rounded.EditNote, contentDescription = "Reply") },
                    label = { Text("Reply") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.Settings ||
                        currentDestination == FlowBridgeDestination.WisprTest,
                    onClick = { navigateToSingleTop(FlowBridgeDestination.Settings) },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = currentDestination == FlowBridgeDestination.Profile,
                    onClick = { navigateToSingleTop(FlowBridgeDestination.Profile) },
                    icon = { Icon(Icons.Rounded.Person, contentDescription = "Profile") },
                    label = { Text("Profile") },
                    colors = navItemColors,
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
                        onEnableAccessClick = { viewModel.openNotificationAccessSettings(context) },
                        onSyncWatchClick = { viewModel.syncWatchNow() },
                        onReplySessionClick = { sessionId ->
                            replyEditorViewModel.selectSession(sessionId)
                            navigateToSingleTop(FlowBridgeDestination.ReplyEditor)
                        },
                        onOpenReplyEditorClick = {
                            navigateToSingleTop(FlowBridgeDestination.ReplyEditor)
                        },
                        onOpenSettingsClick = {
                            navigateToSingleTop(FlowBridgeDestination.Settings)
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
                        onPlayTtsBridgeClick = { replyEditorViewModel.playWisprBridgeAudio() },
                        onPauseTtsBridgeClick = { replyEditorViewModel.pauseWisprBridgeAudio() },
                        onResumeTtsBridgeClick = { replyEditorViewModel.resumeWisprBridgeAudio() },
                        onStopTtsBridgeClick = { replyEditorViewModel.stopWisprBridgeAudio() },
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
                        onOpenNotificationSettings = { viewModel.openNotificationAccessSettings(context) },
                        onRefreshWatchStatus = { viewModel.refreshStatus(context) },
                        onSaveBackendBaseUrl = { rawUrl -> viewModel.updateBackendBaseUrl(rawUrl) },
                        onTestBackendHealth = { viewModel.testBackendHealth() },
                        onOpenWisprCompatTest = {
                            navigateToSingleTop(FlowBridgeDestination.WisprTest)
                        },
                    )
                }
                entry<FlowBridgeDestination.Profile> {
                    ProfileScreen(
                        authUiState = authUiState,
                        onVerifySessionClick = { authViewModel.verifyProfileOnServer() },
                        onOpenSettingsClick = { navigateToSingleTop(FlowBridgeDestination.Settings) },
                        onLogoutClick = {
                            replyEditorViewModel.onAppBackgrounded()
                            authViewModel.logout()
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
