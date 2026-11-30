package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.audio.TtsPlaybackState
import com.flowbridge.companion.orchestration.WorkflowSessionStage
import com.flowbridge.companion.reply.SessionSpeechProcessingState
import com.flowbridge.companion.reply.SpeechBridgeStage
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.FlowBridgePrimaryButton
import com.flowbridge.companion.ui.components.FlowBridgeSecondaryButton
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeRadii
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing
import com.flowbridge.companion.wispr.WisprAcousticBridgeState
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReplyEditorScreen(
    uiState: ReplyEditorUiState,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onPreviewClick: () -> Unit,
    onEditFromPreviewClick: () -> Unit,
    onApproveAndSendClick: () -> Unit,
    onRetrySpeechBridgeClick: () -> Unit,
    onPlayTtsBridgeClick: () -> Unit = {},
    onPauseTtsBridgeClick: () -> Unit = {},
    onResumeTtsBridgeClick: () -> Unit = {},
    onStopTtsBridgeClick: () -> Unit = {},
    onCancelClick: () -> Unit,
    onSelectOtherSession: (String) -> Unit,
    onBackToDashboard: () -> Unit,
    onDoneAfterSent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val replyFieldFocusRequester = remember { FocusRequester() }
    val replyFieldBringIntoView = remember { BringIntoViewRequester() }
    val uiScope = rememberCoroutineScope()

    val statusColor = when (uiState.status) {
        ReplyEditorStatus.SENT -> FlowBridgeColors.Success
        ReplyEditorStatus.PREVIEW_READY -> FlowBridgeColors.Success
        ReplyEditorStatus.REPLY_TEXT_AVAILABLE,
        ReplyEditorStatus.SENDING -> FlowBridgeColors.Violet
        ReplyEditorStatus.DELIVERY_FAILED,
        ReplyEditorStatus.NOTIFICATION_UNAVAILABLE -> FlowBridgeColors.Error
        ReplyEditorStatus.WAITING_FOR_REPLY_TEXT,
        ReplyEditorStatus.CANCELLED,
        ReplyEditorStatus.NO_SESSION -> FlowBridgeColors.GoldText
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        FlowBridgeHeader(
            title = "Reply Editor",
            subtitle = "Dictate with Wispr Flow & approve before sending",
            connectionLabel = uiState.workflowStage?.label ?: uiState.status.label,
            connectionColor = statusColor,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBackToDashboard) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = FlowBridgeColors.Violet,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Dashboard", color = FlowBridgeColors.Violet)
            }
        }

        if (uiState.otherPendingSessions.isNotEmpty()) {
            PendingSessionSwitcher(
                sessions = uiState.otherPendingSessions,
                onSelectSession = onSelectOtherSession,
            )
        }

        val session = uiState.activeSession
        if (session == null) {
            NoActiveSessionCard(onBackToDashboard = onBackToDashboard)
            return
        }

        OriginalMessageContextCard(
            session = session,
            workflowStage = uiState.workflowStage,
            messagePreview = uiState.notification?.messagePreview,
            receivedTimestampMillis = uiState.notification?.receivedTimestampMillis,
        )

        if (uiState.errorMessage != null) {
            val bannerText = if (uiState.status == ReplyEditorStatus.NOTIFICATION_UNAVAILABLE ||
                uiState.workflowStage == WorkflowSessionStage.NOTIFICATION_UNAVAILABLE
            ) {
                "${uiState.errorMessage} Wait for a fresh WhatsApp notification before sending — lost actions cannot be reconstructed."
            } else {
                uiState.errorMessage
            }
            ErrorBannerCard(message = bannerText)
        }

        if (uiState.successMessage != null && session.status == ReplySessionStatus.SENT) {
            SuccessBannerCard(
                message = uiState.successMessage,
                onDoneClick = onDoneAfterSent,
            )
            return
        }

        // Priority 1 in Reply Editor: Text field & explicit Preview / Approve & Send
        FlowBridgeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Your Reply",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusPill(label = uiState.status.label, accentColor = statusColor)
            }

            Text(
                text = "Focus below and tap the official Wispr Flow Bubble to dictate or edit manually",
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )

            TextField(
                value = uiState.fieldValue,
                onValueChange = onValueChange,
                enabled = !uiState.isSending && !session.status.isTerminal,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 164.dp)
                    .bringIntoViewRequester(replyFieldBringIntoView)
                    .focusRequester(replyFieldFocusRequester),
                placeholder = {
                    Text(
                        text = "Tap here and dictate with Wispr Flow...",
                        color = FlowBridgeColors.MutedCharcoal,
                    )
                },
                singleLine = false,
                minLines = 5,
                maxLines = 12,
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = FlowBridgeColors.WarmGrey,
                    unfocusedContainerColor = FlowBridgeColors.WarmGrey,
                    disabledContainerColor = FlowBridgeColors.SoftBeige.copy(alpha = 0.4f),
                    focusedTextColor = FlowBridgeColors.Charcoal,
                    unfocusedTextColor = FlowBridgeColors.Charcoal,
                    disabledTextColor = FlowBridgeColors.MutedCharcoal,
                    cursorColor = FlowBridgeColors.Violet,
                    focusedIndicatorColor = FlowBridgeColors.Violet,
                    unfocusedIndicatorColor = FlowBridgeColors.WarmBorder,
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${uiState.characterCount} chars",
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
                if (uiState.emptyPreviewNotice) {
                    Text(
                        text = "Enter reply text before previewing",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.GoldText,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
            ) {
                OutlinedButton(
                    onClick = onClearClick,
                    enabled = !uiState.isSending && !session.status.isTerminal,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(FlowBridgeRadii.md),
                    border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = null, tint = FlowBridgeColors.Charcoal)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear", color = FlowBridgeColors.Charcoal)
                }

                FlowBridgeSecondaryButton(
                    text = "Preview",
                    onClick = onPreviewClick,
                    enabled = !uiState.isSending && !session.status.isTerminal,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (uiState.isPreviewVisible && uiState.previewText != null) {
            FlowBridgeCard(borderColor = FlowBridgeColors.Success.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, tint = FlowBridgeColors.Success)
                        Text("Approval Preview", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = onEditFromPreviewClick) {
                        Text("Edit", color = FlowBridgeColors.Violet)
                    }
                }
                Text(
                    text = uiState.previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = FlowBridgeColors.Charcoal,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
        ) {
            OutlinedButton(
                onClick = onCancelClick,
                enabled = !uiState.isSending,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                border = BorderStroke(1.dp, FlowBridgeColors.Error.copy(alpha = 0.45f)),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = FlowBridgeColors.Error)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Cancel", color = FlowBridgeColors.Error)
            }

            Button(
                onClick = onApproveAndSendClick,
                enabled = uiState.canApproveAndSend && !uiState.isSending,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlowBridgeColors.Violet,
                    contentColor = FlowBridgeColors.White,
                    disabledContainerColor = FlowBridgeColors.SoftBeige,
                    disabledContentColor = FlowBridgeColors.MutedCharcoal,
                ),
            ) {
                if (uiState.isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = FlowBridgeColors.White,
                    )
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (uiState.isSending) "Sending..." else "Approve & Send",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val speechState = uiState.speechProcessingState
        if (speechState != null) {
            SpeechBridgeStatusCard(
                speechState = speechState,
                canRetry = uiState.canRetrySpeechBackend,
                onRetryClick = onRetrySpeechBridgeClick,
            )
        }

        val wisprBridgeState = uiState.wisprBridgeState
        if (wisprBridgeState != null && !session.status.isTerminal) {
            ExperimentalWisprBridgeCard(
                bridgeState = wisprBridgeState,
                onPlayClick = onPlayTtsBridgeClick,
                onPauseClick = onPauseTtsBridgeClick,
                onResumeClick = onResumeTtsBridgeClick,
                onStopClick = onStopTtsBridgeClick,
                onFocusReplyFieldClick = {
                    uiScope.launch {
                        replyFieldBringIntoView.bringIntoView()
                        replyFieldFocusRequester.requestFocus()
                    }
                },
            )
        }
    }
}

@Composable
private fun PendingSessionSwitcher(
    sessions: List<ReplySession>,
    onSelectSession: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
    ) {
        sessions.forEach { pending ->
            FilterChip(
                selected = false,
                onClick = { onSelectSession(pending.replySessionId) },
                label = {
                    Text(
                        text = pending.senderDisplayName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = FlowBridgeColors.White,
                    labelColor = FlowBridgeColors.Violet,
                ),
            )
        }
    }
}

@Composable
private fun OriginalMessageContextCard(
    session: ReplySession,
    workflowStage: WorkflowSessionStage?,
    messagePreview: String?,
    receivedTimestampMillis: Long?,
) {
    FlowBridgeCard(containerColor = FlowBridgeColors.SoftBeige.copy(alpha = 0.45f)) {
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
            if (receivedTimestampMillis != null && receivedTimestampMillis > 0L) {
                Text(
                    text = formatEditorTime(receivedTimestampMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
            }
        }

        Text(
            text = messagePreview ?: "Notification preview unavailable",
            style = MaterialTheme.typography.bodyMedium,
            color = if (messagePreview != null) FlowBridgeColors.Charcoal else FlowBridgeColors.MutedCharcoal,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val audioNote = if (session.audioDurationMillis != null) {
                String.format(Locale.getDefault(), "Watch clip %.1fs", session.audioDurationMillis!! / 1000.0)
            } else {
                "WhatsApp reply session"
            }
            Text(
                text = audioNote,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
            StatusPill(
                label = workflowStage?.label ?: session.status.name,
                accentColor = FlowBridgeColors.Violet,
            )
        }
    }
}

@Composable
private fun NoActiveSessionCard(onBackToDashboard: () -> Unit) {
    FlowBridgeCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(FlowBridgeSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.MarkChatUnread,
                contentDescription = null,
                tint = FlowBridgeColors.Violet,
            )
            Text(
                text = "No active reply session",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Select a session from Dashboard or start Voice Reply on your watch.",
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
            FlowBridgePrimaryButton(
                text = "Go to Dashboard",
                onClick = onBackToDashboard,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ErrorBannerCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FlowBridgeRadii.md),
        color = FlowBridgeColors.Error.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, FlowBridgeColors.Error.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(FlowBridgeSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = FlowBridgeColors.Error)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.Error,
            )
        }
    }
}

@Composable
private fun SuccessBannerCard(
    message: String,
    onDoneClick: () -> Unit,
) {
    FlowBridgeCard(borderColor = FlowBridgeColors.Success.copy(alpha = 0.5f)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = FlowBridgeColors.Success)
            Text(
                text = "Reply Sent",
                style = MaterialTheme.typography.titleMedium,
                color = FlowBridgeColors.Success,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
            FlowBridgePrimaryButton(
                text = "Return to Dashboard",
                onClick = onDoneClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SpeechBridgeStatusCard(
    speechState: SessionSpeechProcessingState,
    canRetry: Boolean,
    onRetryClick: () -> Unit,
) {
    val stageColor = when (speechState.stage) {
        SpeechBridgeStage.PREPARING_AUDIO_BRIDGE,
        SpeechBridgeStage.INTERMEDIATE_TRANSCRIPT_RECEIVED -> FlowBridgeColors.Success
        SpeechBridgeStage.AUDIO_RECEIVED,
        SpeechBridgeStage.CONNECTING,
        SpeechBridgeStage.PROCESSING_SPEECH -> FlowBridgeColors.Violet
        SpeechBridgeStage.SERVICE_UNAVAILABLE,
        SpeechBridgeStage.CANCELLED -> FlowBridgeColors.GoldText
        SpeechBridgeStage.FAILED -> FlowBridgeColors.Error
    }

    FlowBridgeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
            ) {
                Text("Speech Backend", style = MaterialTheme.typography.titleSmall)
                if (speechState.stage == SpeechBridgeStage.CONNECTING ||
                    speechState.stage == SpeechBridgeStage.PROCESSING_SPEECH
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = FlowBridgeColors.Violet,
                    )
                }
            }
            StatusPill(label = speechState.stage.label, accentColor = stageColor)
        }

        if (!speechState.intermediateTranscript.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(FlowBridgeRadii.sm),
                color = FlowBridgeColors.WarmGrey,
                border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(FlowBridgeSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Intermediate Google STT (not Wispr-final)",
                        style = MaterialTheme.typography.labelMedium,
                        color = FlowBridgeColors.Violet,
                    )
                    Text(
                        text = speechState.intermediateTranscript,
                        style = MaterialTheme.typography.bodySmall,
                        color = FlowBridgeColors.Charcoal,
                    )
                }
            }
        } else if (speechState.errorMessage != null) {
            Text(
                text = speechState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = stageColor,
            )
        } else if (speechState.statusDetail != null) {
            Text(
                text = speechState.statusDetail,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
        }

        if (canRetry) {
            FlowBridgeSecondaryButton(
                text = "Retry Speech Bridge",
                onClick = onRetryClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ExperimentalWisprBridgeCard(
    bridgeState: WisprAcousticBridgeState,
    onPlayClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onFocusReplyFieldClick: () -> Unit,
) {
    val playbackPillColor = when (bridgeState.playbackState) {
        TtsPlaybackState.PLAYING -> FlowBridgeColors.Violet
        TtsPlaybackState.PAUSED -> FlowBridgeColors.GoldText
        TtsPlaybackState.COMPLETED -> FlowBridgeColors.Success
        TtsPlaybackState.FAILED -> FlowBridgeColors.Error
        TtsPlaybackState.READY -> FlowBridgeColors.Success
        null -> FlowBridgeColors.MutedCharcoal
    }
    val playbackPillLabel = bridgeState.playbackState?.label ?: "Unavailable"

    FlowBridgeCard(borderColor = FlowBridgeColors.MutedGold.copy(alpha = 0.55f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Experimental Wispr Bridge",
                style = MaterialTheme.typography.titleSmall,
            )
            StatusPill(label = playbackPillLabel, accentColor = playbackPillColor)
        }

        val durationLine = if (bridgeState.isTtsAudioAvailable && bridgeState.audioDurationMillis != null) {
            String.format(
                Locale.getDefault(),
                "TTS WAV %.1fs • %s",
                bridgeState.audioDurationMillis / 1000.0,
                bridgeState.experimentStatusLabel,
            )
        } else {
            bridgeState.experimentStatusLabel
        }
        Text(
            text = durationLine,
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.Charcoal,
        )

        if (bridgeState.errorMessage != null) {
            Text(
                text = bridgeState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.Error,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
        ) {
            Button(
                onClick = onPlayClick,
                enabled = bridgeState.canPlay,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlowBridgeColors.Violet,
                    contentColor = FlowBridgeColors.White,
                    disabledContainerColor = FlowBridgeColors.SoftBeige,
                    disabledContentColor = FlowBridgeColors.MutedCharcoal,
                ),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Play")
            }

            if (bridgeState.canResume) {
                OutlinedButton(
                    onClick = onResumeClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(FlowBridgeRadii.md),
                    border = BorderStroke(1.dp, FlowBridgeColors.Violet),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = FlowBridgeColors.Violet, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Resume", color = FlowBridgeColors.Violet)
                }
            } else {
                OutlinedButton(
                    onClick = onPauseClick,
                    enabled = bridgeState.canPause,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(FlowBridgeRadii.md),
                    border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pause")
                }
            }

            OutlinedButton(
                onClick = onStopClick,
                enabled = bridgeState.canStop,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop")
            }
        }

        Surface(
            shape = RoundedCornerShape(FlowBridgeRadii.sm),
            color = FlowBridgeColors.GoldTint,
            border = BorderStroke(1.dp, FlowBridgeColors.MutedGold.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(FlowBridgeSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = FlowBridgeColors.GoldText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = bridgeState.experimentalWarning,
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.GoldText,
                )
            }
        }

        TextButton(onClick = onFocusReplyFieldClick) {
            Icon(Icons.Rounded.Edit, contentDescription = null, tint = FlowBridgeColors.Violet, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Focus Reply Text Field & Activate Wispr Bubble", color = FlowBridgeColors.Violet)
        }
    }
}

private fun formatEditorTime(timestampMillis: Long): String {
    val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}
