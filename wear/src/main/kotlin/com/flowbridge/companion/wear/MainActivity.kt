package com.flowbridge.companion.wear

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.flowbridge.companion.wear.data.WatchReplyFlowState
import com.flowbridge.companion.wear.ui.WatchViewModel
import com.flowbridge.companion.wear.ui.screens.WatchDetailScreen
import com.flowbridge.companion.wear.ui.screens.WatchHomeScreen
import com.flowbridge.companion.wear.ui.screens.WatchReplyFlowScreen
import com.flowbridge.companion.wear.ui.theme.FlowBridgeWearTheme
import com.flowbridge.shared.protocol.SharedNotificationSummary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FlowBridgeWearTheme {
                FlowBridgeWearApp()
            }
        }
    }
}

private object WatchRoutes {
    const val HOME = "home"
    const val DETAIL = "detail"
    const val REPLY_FLOW = "reply_flow"
}

@Composable
fun FlowBridgeWearApp(
    viewModel: WatchViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberSwipeDismissableNavController()
    var pendingVoiceNotification by remember { mutableStateOf<SharedNotificationSummary?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingVoiceNotification
        pendingVoiceNotification = null
        if (target != null) {
            if (granted) {
                viewModel.startVoiceReply(target)
            } else {
                viewModel.onMicrophonePermissionDenied(target)
            }
            navController.navigate(WatchRoutes.REPLY_FLOW)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshFromPhone()
    }

    LaunchedEffect(uiState.replyFlowState) {
        viewModel.onReplyStateChanged(uiState.replyFlowState)
        if (uiState.replyFlowState == WatchReplyFlowState.Idle &&
            navController.currentDestination?.route == WatchRoutes.REPLY_FLOW
        ) {
            navController.popBackStack(WatchRoutes.HOME, inclusive = false)
        }
    }

    SwipeDismissableNavHost(
        navController = navController,
        startDestination = WatchRoutes.HOME,
    ) {
        composable(WatchRoutes.HOME) {
            WatchHomeScreen(
                phoneConnection = uiState.phoneConnection,
                notifications = uiState.notifications,
                onRefreshClick = { viewModel.refreshFromPhone() },
                onNotificationClick = { notification ->
                    viewModel.selectNotification(notification.notificationKey)
                    navController.navigate(WatchRoutes.DETAIL)
                },
            )
        }

        composable(WatchRoutes.DETAIL) {
            WatchDetailScreen(
                notification = uiState.selectedNotification,
                onVoiceReplyClick = { notification ->
                    if (viewModel.hasMicrophonePermission()) {
                        viewModel.startVoiceReply(notification)
                        navController.navigate(WatchRoutes.REPLY_FLOW)
                    } else {
                        pendingVoiceNotification = notification
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onTextReplyClick = { notification ->
                    viewModel.startReply(notification)
                    navController.navigate(WatchRoutes.REPLY_FLOW)
                },
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(WatchRoutes.REPLY_FLOW) {
            WatchReplyFlowScreen(
                flowState = uiState.replyFlowState,
                onStopRecording = { viewModel.stopAndTransferRecording() },
                onDraftChange = { viewModel.updateDraftText(it) },
                onSubmitDraft = { viewModel.submitDraftForApproval() },
                onApproveAndSend = { viewModel.approveAndSendReply() },
                onCancel = {
                    viewModel.cancelActiveReply()
                    navController.popBackStack(WatchRoutes.HOME, inclusive = false)
                },
                onDone = {
                    viewModel.dismissReplyFlow()
                    navController.popBackStack(WatchRoutes.HOME, inclusive = false)
                },
            )
        }
    }
}
