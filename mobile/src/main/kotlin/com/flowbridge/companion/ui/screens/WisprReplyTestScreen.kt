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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.FlowBridgePrimaryButton
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeRadii
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing

@Composable
fun WisprReplyTestScreen(
    uiState: WisprReplyTestUiState,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onPreviewClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = when (uiState.status) {
        WisprTestStatus.WAITING_FOR_DICTATION -> FlowBridgeColors.GoldText
        WisprTestStatus.TEXT_RECEIVED -> FlowBridgeColors.Violet
        WisprTestStatus.PREVIEW_READY -> FlowBridgeColors.Success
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
            title = "Wispr Integration Test",
            subtitle = "Verify manual Wispr Flow Bubble insertion",
            connectionLabel = uiState.status.label,
            connectionColor = statusColor,
        )

        FlowBridgeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Dictation Field",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusPill(label = uiState.status.label, accentColor = statusColor)
            }
            Text(
                text = "Focus below and tap the official Wispr Flow Bubble",
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )

            TextField(
                value = uiState.fieldValue,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp),
                placeholder = {
                    Text(
                        text = "Tap here and dictate using Wispr Flow...",
                        color = FlowBridgeColors.MutedCharcoal,
                    )
                },
                singleLine = false,
                minLines = 6,
                maxLines = 12,
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = FlowBridgeColors.WarmGrey,
                    unfocusedContainerColor = FlowBridgeColors.WarmGrey,
                    focusedTextColor = FlowBridgeColors.Charcoal,
                    unfocusedTextColor = FlowBridgeColors.Charcoal,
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
                    text = "${uiState.characterCount} characters",
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
                if (uiState.emptyPreviewNotice) {
                    Text(
                        text = "Enter text before previewing",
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
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(FlowBridgeRadii.md),
                    border = BorderStroke(1.dp, FlowBridgeColors.WarmBorder),
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = null, tint = FlowBridgeColors.Charcoal)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear", color = FlowBridgeColors.Charcoal)
                }

                FlowBridgePrimaryButton(
                    text = "Preview",
                    onClick = onPreviewClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (uiState.isPreviewVisible && uiState.previewText != null) {
            FlowBridgeCard(borderColor = FlowBridgeColors.Success.copy(alpha = 0.4f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = FlowBridgeColors.Success)
                    Text(
                        text = "Preview",
                        style = MaterialTheme.typography.titleMedium,
                        color = FlowBridgeColors.Success,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(FlowBridgeRadii.sm),
                    color = FlowBridgeColors.WarmGrey,
                ) {
                    Text(
                        text = uiState.previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(FlowBridgeSpacing.md),
                    )
                }
            }
        }

        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(FlowBridgeRadii.md),
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = FlowBridgeColors.SoftBeige,
                disabledContentColor = FlowBridgeColors.MutedCharcoal,
            ),
        ) {
            Text(
                text = "Test Only — No WhatsApp Message Sent",
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
