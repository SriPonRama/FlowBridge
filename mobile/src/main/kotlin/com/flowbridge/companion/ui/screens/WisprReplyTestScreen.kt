package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.theme.AccentAmber
import com.flowbridge.companion.ui.theme.AccentCyan
import com.flowbridge.companion.ui.theme.AccentEmerald
import com.flowbridge.companion.ui.theme.BorderSubtleDark
import com.flowbridge.companion.ui.theme.SurfaceDark
import com.flowbridge.companion.ui.theme.SurfaceElevatedDark
import com.flowbridge.companion.ui.theme.TextPrimaryDark
import com.flowbridge.companion.ui.theme.TextSecondaryDark

@Composable
fun WisprReplyTestScreen(
    uiState: WisprReplyTestUiState,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onPreviewClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = when (uiState.status) {
        WisprTestStatus.WAITING_FOR_DICTATION -> AccentAmber
        WisprTestStatus.TEXT_RECEIVED -> AccentCyan
        WisprTestStatus.PREVIEW_READY -> AccentEmerald
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FlowBridgeHeader(
            title = "Wispr Flow Integration Test",
            subtitle = "Phase E1 • Accessibility Text Insertion Experiment",
            connectionLabel = uiState.status.label,
            connectionColor = statusColor,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, BorderSubtleDark),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "How to test",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Activate the official Wispr Flow Bubble on your phone, tap the text field below to focus it, and dictate a sentence to verify whether Wispr Flow inserts text via Android Accessibility.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                )
            }
        }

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
                        text = "Dictation Editor",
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
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark,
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

                    Button(
                        onClick = onPreviewClick,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCyan,
                            contentColor = Color(0xFF04131D),
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Preview", fontWeight = FontWeight.SemiBold)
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
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Captured Preview",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        StatusPill(
                            label = "Preview ready",
                            accentColor = AccentEmerald,
                        )
                    }
                    Text(
                        text = uiState.previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimaryDark,
                    )
                }
            }
        }
    }
}
