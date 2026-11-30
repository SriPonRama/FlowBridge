package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.reply.SessionSpeechProcessingState
import com.flowbridge.companion.reply.SpeechBridgeStage
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.StatusPill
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
import com.flowbridge.shared.session.ReplySession
import com.flowbridge.shared.session.ReplySessionStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ReplyEditorScreen(
    uiState: ReplyEditorUiState,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onPreviewClick: () -> Unit,
    onEditFromPreviewClick: () -> Unit,
    onApproveAndSendClick: () -> Unit,
    onRetrySpeechBridgeClick: () -> Unit,
    onCancelClick: () -> Unit,
    onSelectOtherSession: (String) -> Unit,
    onBackToDashboard: () -> Unit,
    onDoneAfterSent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = when (uiState.status) {
        ReplyEditorStatus.SENT -> AccentEmerald
        ReplyEditorStatus.PREVIEW_READY -> AccentEmerald
        ReplyEditorStatus.REPLY_TEXT_AVAILABLE -> AccentCyan
        ReplyEditorStatus.SENDING -> AccentCyan
        ReplyEditorStatus.DELIVERY_FAILED,
        ReplyEditorStatus.NOTIFICATION_UNAVAILABLE -> AccentRose
        ReplyEditorStatus.WAITING_FOR_REPLY_TEXT,
        ReplyEditorStatus.CANCELLED,
        ReplyEditorStatus.NO_SESSION -> AccentAmber
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FlowBridgeHeader(
            title = "Reply Editor",
            subtitle = "Phase E2 • Dictate with Wispr Flow & Approve Reply",
            connectionLabel = uiState.status.label,
            connectionColor = statusColor,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBackToDashboard) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = AccentCyan,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Back to Dashboard", color = AccentCyan)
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
            messagePreview = uiState.notification?.messagePreview,
            receivedTimestampMillis = uiState.notification?.receivedTimestampMillis,
        )

        val speechState = uiState.speechProcessingState
        if (speechState != null) {
            SpeechBridgeStatusCard(
                speechState = speechState,
                onRetryClick = onRetrySpeechBridgeClick,
            )
        }

        if (uiState.errorMessage != null) {
            ErrorBannerCard(message = uiState.errorMessage)
        }

        if (uiState.successMessage != null && session.status == ReplySessionStatus.SENT) {
            SuccessBannerCard(
                message = uiState.successMessage,
                onDoneClick = onDoneAfterSent,
            )
            return
        }

        // Wispr Flow Bubble instruction card (no private API calls or AccessibilityService automation).
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, BorderSubtleDark),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Dictate with Official Wispr Flow",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Tap the reply field below, then tap the official Wispr Flow Bubble to dictate your reply (or edit manually). Watch audio is not sent to Wispr automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }
        }

        // Controlled TextField reused from verified Phase E1 WisprReplyTestScreen.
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
                        text = "Your Reply",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    StatusPill(
                        label = uiState.status.label,
                        accentColor = statusColor,
                    )
                }

                TextField(
                    value = uiState.fieldValue,
                    onValueChange = onValueChange,
                    enabled = !uiState.isSending && !session.status.isTerminal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp),
                    placeholder = {
                        Text(
                            text = "Tap here and dictate using Wispr Flow...",
                            color = TextSecondaryDark,
                        )
                    },
                    singleLine = false,
                    minLines = 6,
                    maxLines = 12,
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceElevatedDark,
                        unfocusedContainerColor = SurfaceElevatedDark,
                        disabledContainerColor = SurfaceElevatedDark,
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark,
                        disabledTextColor = TextSecondaryDark,
                        cursorColor = AccentCyan,
                        focusedIndicatorColor = AccentCyan,
                        unfocusedIndicatorColor = BorderSubtleDark,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${uiState.characterCount} characters",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark,
                    )
                    if (uiState.emptyPreviewNotice) {
                        Text(
                            text = "Enter or dictate text before previewing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentAmber,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onClearClick,
                        enabled = !uiState.isSending && !session.status.isTerminal,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtleDark),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = null,
                            tint = TextSecondaryDark,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Clear", color = TextPrimaryDark)
                    }

                    OutlinedButton(
                        onClick = onPreviewClick,
                        enabled = !uiState.isSending && !session.status.isTerminal,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = AccentCyan,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Preview", color = AccentCyan)
                    }
                }
            }
        }

        if (uiState.isPreviewVisible && uiState.previewText != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.45f)),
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
                            text = "Approval Preview",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = onEditFromPreviewClick) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = AccentCyan,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit", color = AccentCyan)
                        }
                    }
                    Text(
                        text = uiState.previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimaryDark,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onCancelClick,
                enabled = !uiState.isSending,
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, AccentRose.copy(alpha = 0.45f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = AccentRose,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Cancel", color = AccentRose)
            }

            Button(
                onClick = onApproveAndSendClick,
                enabled = uiState.canApproveAndSend && !uiState.isSending,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color(0xFF032116),
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (uiState.isSending) "Sending..." else "Approve & Send",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun PendingSessionSwitcher(
    sessions: List<ReplySession>,
    onSelectSession: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Other Pending Sessions (${sessions.size})",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondaryDark,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sessions.forEach { pending ->
                FilterChip(
                    selected = false,
                    onClick = { onSelectSession(pending.replySessionId) },
                    label = {
                        Text(
                            text = "${pending.senderDisplayName} (${pending.status.name})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SurfaceDark,
                        labelColor = AccentCyan,
                    ),
                )
            }
        }
    }
}

@Composable
private fun OriginalMessageContextCard(
    session: ReplySession,
    messagePreview: String?,
    receivedTimestampMillis: Long?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        text = session.senderDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (receivedTimestampMillis != null && receivedTimestampMillis > 0L) {
                    Text(
                        text = formatEditorTime(receivedTimestampMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark,
                    )
                }
            }

            Text(
                text = messagePreview ?: "Original notification preview is no longer available.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (messagePreview != null) TextPrimaryDark else TextSecondaryDark,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val audioNote = if (session.audioByteSize != null && session.audioDurationMillis != null) {
                    val secs = session.audioDurationMillis!! / 1000.0
                    String.format(Locale.getDefault(), "Watch audio cached (%.1fs)", secs)
                } else {
                    "Session ${session.replySessionId.take(8)}"
                }
                Text(
                    text = audioNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentCyan,
                )
                StatusPill(
                    label = session.status.name,
                    accentColor = AccentCyan,
                )
            }
        }
    }
}

@Composable
private fun NoActiveSessionCard(onBackToDashboard: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MarkChatUnread,
                contentDescription = null,
                tint = AccentCyan,
            )
            Text(
                text = "No active watch reply session",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Start a Voice Reply from your Wear OS watch or select a pending session from the Dashboard to open the Reply Editor.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
            )
            Button(
                onClick = onBackToDashboard,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentCyan,
                    contentColor = Color(0xFF04131D),
                ),
            ) {
                Text("Go to Dashboard", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, AccentRose.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = AccentRose,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = AccentRose,
            )
        }
    }
}

@Composable
private fun SuccessBannerCard(
    message: String,
    onDoneClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = AccentEmerald,
            )
            Text(
                text = "Reply Sent",
                style = MaterialTheme.typography.titleMedium,
                color = AccentEmerald,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimaryDark,
            )
            Button(
                onClick = onDoneClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color(0xFF032116),
                ),
            ) {
                Text("Return to Dashboard", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SpeechBridgeStatusCard(
    speechState: SessionSpeechProcessingState,
    onRetryClick: () -> Unit,
) {
    val stageColor = when (speechState.stage) {
        SpeechBridgeStage.PREPARING_AUDIO_BRIDGE,
        SpeechBridgeStage.INTERMEDIATE_TRANSCRIPT_RECEIVED -> AccentEmerald
        SpeechBridgeStage.AUDIO_RECEIVED,
        SpeechBridgeStage.CONNECTING,
        SpeechBridgeStage.PROCESSING_SPEECH -> AccentCyan
        SpeechBridgeStage.SERVICE_UNAVAILABLE,
        SpeechBridgeStage.CANCELLED -> AccentAmber
        SpeechBridgeStage.FAILED -> AccentRose
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtleDark),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Speech Bridge (Phase E3)",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusPill(
                    label = speechState.stage.label,
                    accentColor = stageColor,
                )
            }

            if (speechState.statusDetail != null) {
                Text(
                    text = speechState.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }

            if (!speechState.intermediateTranscript.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceElevatedDark,
                    border = BorderStroke(1.dp, BorderSubtleDark),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Optional Bridge Info — Intermediate Google STT (not Wispr-final):",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentCyan,
                        )
                        Text(
                            text = speechState.intermediateTranscript,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimaryDark,
                        )
                    }
                }
            }

            val ttsRecord = speechState.ttsAudioRecord
            if (ttsRecord != null) {
                Text(
                    text = String.format(
                        Locale.getDefault(),
                        "TTS bridge audio cached in private storage (%.1fs, %d Hz) • Playback bridge NOT IMPLEMENTED (Phase E4)",
                        ttsRecord.durationMillis / 1000.0,
                        ttsRecord.sampleRateHz,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }

            if (speechState.errorMessage != null) {
                Text(
                    text = speechState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = stageColor,
                )
            }

            if (speechState.stage == SpeechBridgeStage.SERVICE_UNAVAILABLE ||
                speechState.stage == SpeechBridgeStage.FAILED
            ) {
                OutlinedButton(
                    onClick = onRetryClick,
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
                ) {
                    Text("Retry Speech Bridge", color = AccentCyan)
                }
            }
        }
    }
}

private fun formatEditorTime(timestampMillis: Long): String {
    val formatter = SimpleDateFormat("hh:mm a", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}
