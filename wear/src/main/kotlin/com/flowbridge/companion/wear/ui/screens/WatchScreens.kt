package com.flowbridge.companion.wear.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.flowbridge.companion.wear.ui.theme.FlowBridgeWearPalette
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.TitleCard
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.flowbridge.companion.wear.data.PhoneConnectionState
import com.flowbridge.companion.wear.data.WatchReplyFlowState
import com.flowbridge.companion.wear.ui.theme.WearAccentAmber
import com.flowbridge.companion.wear.ui.theme.WearAccentCyan
import com.flowbridge.companion.wear.ui.theme.WearAccentEmerald
import com.flowbridge.companion.wear.ui.theme.WearAccentRose
import com.flowbridge.companion.wear.ui.theme.WearBackground
import com.flowbridge.companion.wear.ui.theme.WearSurface
import com.flowbridge.companion.wear.ui.theme.WearSurfaceBorder
import com.flowbridge.companion.wear.ui.theme.WearTextPrimary
import com.flowbridge.companion.wear.ui.theme.WearTextSecondary
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.protocol.SharedNotificationSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WatchHomeScreen(
    phoneConnection: PhoneConnectionState,
    notifications: List<SharedNotificationSummary>,
    onRefreshClick: () -> Unit,
    onNotificationClick: (SharedNotificationSummary) -> Unit,
) {
    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(WearBackground),
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "FlowBridge",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = FlowBridgeWearPalette.VioletSoft,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (phoneConnection.isConnected) {
                            "Phone: ${phoneConnection.connectedNodeName ?: "Connected"}"
                        } else {
                            phoneConnection.errorMessage ?: "Phone Disconnected"
                        },
                        fontSize = 11.sp,
                        color = if (phoneConnection.isConnected) WearAccentEmerald else WearAccentAmber,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item {
                CompactChip(
                    onClick = onRefreshClick,
                    label = { Text("Refresh", fontSize = 12.sp) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh",
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearSurface,
                        contentColor = WearAccentCyan,
                    ),
                )
            }

            if (notifications.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(WearSurface)
                            .border(BorderStroke(1.dp, WearSurfaceBorder), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (phoneConnection.isConnected) {
                                Icons.Rounded.MarkChatUnread
                            } else {
                                Icons.Rounded.PhoneAndroid
                            },
                            contentDescription = null,
                            tint = WearTextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = if (phoneConnection.isConnected) {
                                "No WhatsApp messages"
                            } else {
                                "Connect paired phone"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = WearTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = if (phoneConnection.isConnected) {
                                "New WhatsApp messages on your phone will appear here."
                            } else {
                                "Open FlowBridge on phone and keep Bluetooth/ADB connected."
                            },
                            fontSize = 11.sp,
                            color = WearTextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                items(
                    items = notifications,
                    key = { it.notificationKey },
                ) { item ->
                    TitleCard(
                        onClick = { onNotificationClick(item) },
                        title = {
                            Text(
                                text = item.senderName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        time = {
                            Text(
                                text = formatWatchTime(item.receivedTimestampMillis),
                                fontSize = 10.sp,
                                color = WearTextSecondary,
                            )
                        },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = item.messagePreview,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp,
                                color = WearTextPrimary,
                            )
                            Text(
                                text = if (item.isReplyAvailable) "Tap to reply" else "Read only",
                                fontSize = 10.sp,
                                color = if (item.isReplyAvailable) WearAccentEmerald else WearAccentAmber,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WatchDetailScreen(
    notification: SharedNotificationSummary?,
    onVoiceReplyClick: (SharedNotificationSummary) -> Unit,
    onTextReplyClick: (SharedNotificationSummary) -> Unit,
    onBackClick: () -> Unit,
) {
    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(WearBackground),
            state = listState,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (notification == null) {
                item {
                    Text(
                        text = "Notification dismissed or expired.",
                        color = WearAccentAmber,
                        textAlign = TextAlign.Center,
                        fontSize = 13.sp,
                    )
                }
                item {
                    CompactChip(
                        onClick = onBackClick,
                        label = { Text("Back") },
                    )
                }
            } else {
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "WhatsApp • ${formatWatchTime(notification.receivedTimestampMillis)}",
                            fontSize = 11.sp,
                            color = WearAccentEmerald,
                        )
                        Text(
                            text = notification.senderName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = WearTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WearSurface)
                            .border(BorderStroke(1.dp, WearSurfaceBorder), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = notification.messagePreview,
                            fontSize = 13.sp,
                            color = WearTextPrimary,
                        )
                    }
                }

                if (notification.isReplyAvailable) {
                    item {
                        Chip(
                            onClick = { onVoiceReplyClick(notification) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Voice Reply", fontWeight = FontWeight.SemiBold) },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = "Voice Reply",
                                )
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = FlowBridgeWearPalette.Violet,
                                contentColor = Color.White,
                            ),
                        )
                    }
                    item {
                        Chip(
                            onClick = { onTextReplyClick(notification) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Text Reply") },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                                    contentDescription = "Text Reply",
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors(
                                backgroundColor = WearSurface,
                                contentColor = WearTextPrimary,
                            ),
                        )
                    }
                } else {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Block,
                                contentDescription = null,
                                tint = WearAccentAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Direct reply unavailable",
                                fontSize = 12.sp,
                                color = WearAccentAmber,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WatchReplyFlowScreen(
    flowState: WatchReplyFlowState,
    onStopRecording: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSubmitDraft: () -> Unit,
    onApproveAndSend: () -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(WearBackground),
            state = listState,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (flowState) {
                is WatchReplyFlowState.StartingSession,
                is WatchReplyFlowState.PreparingApproval,
                is WatchReplyFlowState.Sending -> {
                    val label = when (flowState) {
                        is WatchReplyFlowState.StartingSession -> if (flowState.isVoiceMode) {
                            "Preparing voice session..."
                        } else {
                            "Starting reply session..."
                        }
                        is WatchReplyFlowState.PreparingApproval -> "Preparing review..."
                        is WatchReplyFlowState.Sending -> "Sending to WhatsApp..."
                    }
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(indicatorColor = WearAccentCyan)
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                color = WearTextPrimary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (flowState !is WatchReplyFlowState.Sending) {
                        item {
                            CompactChip(
                                onClick = onCancel,
                                label = { Text("Cancel") },
                            )
                        }
                    }
                }

                is WatchReplyFlowState.RecordingVoice -> {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(WearAccentRose),
                            )
                            Text(
                                text = if (flowState.isStopping) "Finalizing WAV..." else "Recording",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = WearAccentRose,
                            )
                        }
                    }

                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = formatDuration(flowState.durationMillis),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = WearTextPrimary,
                            )
                            Text(
                                text = "Max ${formatDuration(WavAudioSpec.MAX_DURATION_MS)} • ${flowState.senderName}",
                                fontSize = 11.sp,
                                color = WearTextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    item {
                        Chip(
                            onClick = onStopRecording,
                            enabled = !flowState.isStopping,
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = if (flowState.isStopping) "Stopping..." else "Stop & Transfer",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = "Stop Recording",
                                )
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = FlowBridgeWearPalette.Violet,
                                contentColor = Color.White,
                            ),
                        )
                    }

                    item {
                        CompactChip(
                            onClick = onCancel,
                            label = { Text("Cancel") },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }

                is WatchReplyFlowState.TransferringAudio -> {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(indicatorColor = WearAccentEmerald)
                            Text(
                                text = "Transferring audio...",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = WearTextPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = String.format(
                                    Locale.getDefault(),
                                    "%.1fs • %.1f KB WAV -> Phone",
                                    flowState.durationMillis / 1000.0,
                                    flowState.byteSize / 1024.0,
                                ),
                                fontSize = 11.sp,
                                color = WearTextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    item {
                        CompactChip(
                            onClick = onCancel,
                            label = { Text("Cancel") },
                        )
                    }
                }

                is WatchReplyFlowState.Composing -> {
                    item {
                        Text(
                            text = "Reply to ${flowState.senderName}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WearAccentCyan,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(WearSurface)
                                .border(
                                    BorderStroke(1.dp, WearAccentCyan.copy(alpha = 0.5f)),
                                    RoundedCornerShape(12.dp),
                                )
                                .padding(10.dp),
                        ) {
                            if (flowState.draftText.isEmpty()) {
                                Text(
                                    text = "Tap to type reply...",
                                    fontSize = 13.sp,
                                    color = WearTextSecondary,
                                )
                            }
                            BasicTextField(
                                value = flowState.draftText,
                                onValueChange = onDraftChange,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = TextStyle(
                                    color = WearTextPrimary,
                                    fontSize = 13.sp,
                                ),
                                cursorBrush = SolidColor(WearAccentCyan),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (flowState.draftText.isNotBlank()) {
                                            onSubmitDraft()
                                        }
                                    },
                                ),
                            )
                        }
                    }
                    item {
                        Chip(
                            onClick = onSubmitDraft,
                            enabled = flowState.draftText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Review Reply", fontWeight = FontWeight.SemiBold) },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = FlowBridgeWearPalette.Violet,
                                contentColor = Color.White,
                            ),
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onCancel,
                            label = { Text("Cancel") },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }

                is WatchReplyFlowState.AwaitingApproval -> {
                    item {
                        Text(
                            text = "Confirm Reply to ${flowState.senderName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WearAccentCyan,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(WearSurface)
                                .border(BorderStroke(1.dp, WearSurfaceBorder), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                text = flowState.approvedCandidateText,
                                fontSize = 13.sp,
                                color = WearTextPrimary,
                            )
                        }
                    }
                    item {
                        Chip(
                            onClick = onApproveAndSend,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Send", fontWeight = FontWeight.Bold) },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send",
                                )
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = WearAccentEmerald,
                                contentColor = WearBackground,
                            ),
                        )
                    }
                    item {
                        Chip(
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Cancel") },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel",
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors(
                                backgroundColor = WearSurface,
                                contentColor = WearAccentRose,
                            ),
                        )
                    }
                }

                is WatchReplyFlowState.AudioReceivedOnPhone -> {
                    item {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = WearAccentCyan,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    item {
                        Text(
                            text = "Audio Received (Phone)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = WearAccentCyan,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Text(
                            text = flowState.message,
                            fontSize = 12.sp,
                            color = WearTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onDone,
                            label = { Text("Done") },
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onCancel,
                            label = { Text("Cancel Session") },
                        )
                    }
                }

                is WatchReplyFlowState.PhoneWorkflowProgress -> {
                    item {
                        CircularProgressIndicator(indicatorColor = WearAccentCyan)
                    }
                    item {
                        Text(
                            text = "Phone: ${flowState.status.name.replace('_', ' ')}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = WearAccentCyan,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Text(
                            text = flowState.detail,
                            fontSize = 12.sp,
                            color = WearTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onDone,
                            label = { Text("Done") },
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onCancel,
                            label = { Text("Cancel Session") },
                        )
                    }
                }

                is WatchReplyFlowState.Completed -> {
                    item {
                        Icon(
                            imageVector = if (flowState.success) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.ErrorOutline
                            },
                            contentDescription = null,
                            tint = if (flowState.success) WearAccentEmerald else WearAccentRose,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    item {
                        Text(
                            text = if (flowState.success) "Reply Sent" else "Failed",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (flowState.success) WearAccentEmerald else WearAccentRose,
                        )
                    }
                    item {
                        Text(
                            text = flowState.message,
                            fontSize = 12.sp,
                            color = WearTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        CompactChip(
                            onClick = onDone,
                            label = { Text("Done") },
                        )
                    }
                }

                WatchReplyFlowState.Idle -> {
                    item {
                        CompactChip(
                            onClick = onDone,
                            label = { Text("Back") },
                        )
                    }
                }
            }
        }
    }
}

private fun formatWatchTime(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}

private fun formatDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}
