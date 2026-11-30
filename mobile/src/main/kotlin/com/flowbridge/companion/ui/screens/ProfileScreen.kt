package com.flowbridge.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.auth.AuthSessionState
import com.flowbridge.companion.ui.auth.AuthUiState
import com.flowbridge.companion.ui.auth.FeedbackNoticeCard
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgeHeader
import com.flowbridge.companion.ui.components.FlowBridgeSecondaryButton
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeRadii
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing

@Composable
fun ProfileScreen(
    authUiState: AuthUiState,
    onVerifySessionClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onLogoutClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val authed = authUiState.sessionState as? AuthSessionState.Authenticated

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        FlowBridgeHeader(
            title = "Profile",
            subtitle = "Account & session security",
            connectionLabel = if (authed != null) "Signed In" else "Signed Out",
            connectionColor = if (authed != null) FlowBridgeColors.Success else FlowBridgeColors.Error,
        )

        if (authUiState.authError != null) {
            FeedbackNoticeCard(message = authUiState.authError, isError = true)
        }
        if (authUiState.infoMessage != null) {
            FeedbackNoticeCard(message = authUiState.infoMessage, isError = false)
        }

        if (authed != null) {
            FlowBridgeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = authed.user.displayName,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = authed.user.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = FlowBridgeColors.MutedCharcoal,
                        )
                    }
                    StatusPill(
                        label = "Active",
                        accentColor = FlowBridgeColors.Success,
                    )
                }
            }

            FlowBridgeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = FlowBridgeColors.Violet,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Token Storage",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Text(
                    text = "Encrypted with Android Keystore AES-256-GCM",
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
                FlowBridgeSecondaryButton(
                    text = if (authUiState.isCheckingProfile) "Verifying..." else "Verify Session (/auth/me)",
                    onClick = onVerifySessionClick,
                    enabled = !authUiState.isCheckingProfile,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        FlowBridgeCard(onClick = onOpenSettingsClick) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Backend & Permissions",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Open Settings",
                    style = MaterialTheme.typography.labelLarge,
                    color = FlowBridgeColors.Violet,
                )
            }
            Text(
                text = authUiState.backendConfig.baseUrl,
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
        }

        Spacer(modifier = Modifier.height(FlowBridgeSpacing.xs))

        OutlinedButton(
            onClick = onLogoutClick,
            enabled = !authUiState.isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(FlowBridgeRadii.md),
            border = BorderStroke(1.dp, FlowBridgeColors.Error.copy(alpha = 0.45f)),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = FlowBridgeColors.Error,
            ),
        ) {
            if (authUiState.isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = FlowBridgeColors.Error,
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(FlowBridgeSpacing.sm))
            Text(
                text = "Log Out",
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
