package com.flowbridge.companion.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.flowbridge.companion.auth.AuthSessionState
import com.flowbridge.companion.ui.components.FlowBridgeCard
import com.flowbridge.companion.ui.components.FlowBridgePrimaryButton
import com.flowbridge.companion.ui.components.FlowBridgeSecondaryButton
import com.flowbridge.companion.ui.components.StatusPill
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeRadii
import com.flowbridge.companion.ui.theme.FlowBridgeSpacing

@Composable
fun RestoringSessionScreen(
    isSubmitting: Boolean,
    onRetryRestore: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBridgeColors.WarmGrey)
            .padding(FlowBridgeSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
        ) {
            Text(
                text = "FlowBridge",
                style = MaterialTheme.typography.headlineMedium,
                color = FlowBridgeColors.Violet,
            )
            if (isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = FlowBridgeColors.Violet,
                )
            } else {
                FlowBridgeSecondaryButton(text = "Retry Restore", onClick = onRetryRestore)
            }
            Text(
                text = "Verifying saved session",
                style = MaterialTheme.typography.bodySmall,
                color = FlowBridgeColors.MutedCharcoal,
            )
        }
    }
}

@Composable
fun WelcomeScreen(
    authUiState: AuthUiState,
    onSignUpClick: () -> Unit,
    onLoginClick: () -> Unit,
    onRetryRestoreClick: () -> Unit,
    onSaveBackendUrl: (String) -> Unit,
    onTestBackendConnection: () -> Unit,
) {
    val sessionNotice = (authUiState.sessionState as? AuthSessionState.Unauthenticated)?.noticeMessage
    val canRetryRestore = (authUiState.sessionState as? AuthSessionState.Unauthenticated)?.canRetryRestore == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBridgeColors.WarmGrey)
            .verticalScroll(rememberScrollState())
            .padding(FlowBridgeSpacing.xl),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.lg)) {
            Spacer(modifier = Modifier.height(24.dp))

            StatusPill(
                label = "Wear OS • WhatsApp • Wispr Flow",
                accentColor = FlowBridgeColors.GoldText,
            )

            Text(
                text = "FlowBridge",
                style = MaterialTheme.typography.headlineMedium,
                color = FlowBridgeColors.Charcoal,
            )
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(3.dp)
                    .background(FlowBridgeColors.MutedGold, RoundedCornerShape(FlowBridgeRadii.pill)),
            )
            Text(
                text = "Voice-first messaging companion with explicit approval before sending.",
                style = MaterialTheme.typography.bodyMedium,
                color = FlowBridgeColors.MutedCharcoal,
            )

            if (sessionNotice != null) {
                FeedbackNoticeCard(
                    message = sessionNotice,
                    isError = false,
                )
                if (canRetryRestore) {
                    FlowBridgeSecondaryButton(
                        text = "Retry Saved Session",
                        onClick = onRetryRestoreClick,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            BackendServerConfigSection(
                currentUrl = authUiState.backendConfig.baseUrl,
                urlError = authUiState.backendUrlError,
                healthNote = authUiState.backendHealthNote,
                onSaveUrl = onSaveBackendUrl,
                onTestConnection = onTestBackendConnection,
            )
        }

        Column(
            modifier = Modifier.padding(top = FlowBridgeSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
        ) {
            FlowBridgePrimaryButton(
                text = "Create Account",
                onClick = onSignUpClick,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowBridgeSecondaryButton(
                text = "Log In",
                onClick = onLoginClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun SignUpScreen(
    authUiState: AuthUiState,
    onSubmitSignUp: (String, String, String, String) -> Unit,
    onNavigateToLogin: () -> Unit,
    onBack: () -> Unit,
) {
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBridgeColors.WarmGrey)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = FlowBridgeColors.Violet)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Back", color = FlowBridgeColors.Violet)
        }

        Text(
            text = "Create Account",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Register your FlowBridge backend account.",
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
        )

        if (authUiState.authError != null) {
            FeedbackNoticeCard(message = authUiState.authError, isError = true)
        }

        FlowBridgeCard {
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Display Name") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (8+ characters)") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle password visibility",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                label = { Text("Confirm Password") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                visualTransformation = if (confirmVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { confirmVisible = !confirmVisible }) {
                        Icon(
                            imageVector = if (confirmVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle confirm password visibility",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )

            Spacer(modifier = Modifier.height(FlowBridgeSpacing.xs))

            Button(
                onClick = { onSubmitSignUp(displayName, email, password, confirmPassword) },
                enabled = !authUiState.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlowBridgeColors.Violet,
                    contentColor = FlowBridgeColors.White,
                ),
            ) {
                if (authUiState.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = FlowBridgeColors.White,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Create Account", fontWeight = FontWeight.SemiBold)
            }
        }

        TextButton(
            onClick = onNavigateToLogin,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("Already have an account? Log In", color = FlowBridgeColors.Violet)
        }
    }
}

@Composable
fun LoginScreen(
    authUiState: AuthUiState,
    onSubmitLogin: (String, String) -> Unit,
    onForgotPasswordClick: () -> Unit,
    onNavigateToSignUp: () -> Unit,
    onBack: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBridgeColors.WarmGrey)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = FlowBridgeColors.Violet)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Back", color = FlowBridgeColors.Violet)
        }

        Text(
            text = "Log In",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Sign in to access your companion workspace.",
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
        )

        if (authUiState.authError != null) {
            FeedbackNoticeCard(message = authUiState.authError, isError = true)
        }

        FlowBridgeCard {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle password visibility",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onForgotPasswordClick) {
                    Text("Forgot password?", color = FlowBridgeColors.Violet)
                }
            }

            Button(
                onClick = { onSubmitLogin(email, password) },
                enabled = !authUiState.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(FlowBridgeRadii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlowBridgeColors.Violet,
                    contentColor = FlowBridgeColors.White,
                ),
            ) {
                if (authUiState.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = FlowBridgeColors.White,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Log In", fontWeight = FontWeight.SemiBold)
            }
        }

        TextButton(
            onClick = onNavigateToSignUp,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("Need an account? Sign Up", color = FlowBridgeColors.Violet)
        }
    }
}

@Composable
fun ForgotPasswordScreen(
    authUiState: AuthUiState,
    onSubmitForgotPassword: (String) -> Unit,
    onBack: () -> Unit,
) {
    var email by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBridgeColors.WarmGrey)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(FlowBridgeSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.md),
    ) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = FlowBridgeColors.Violet)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Back", color = FlowBridgeColors.Violet)
        }

        Text(
            text = "Reset Password",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Password reset requires an out-of-band email/OTP delivery integration.",
            style = MaterialTheme.typography.bodySmall,
            color = FlowBridgeColors.MutedCharcoal,
        )

        if (authUiState.authError != null) {
            FeedbackNoticeCard(message = authUiState.authError, isError = true)
        }
        if (authUiState.infoMessage != null) {
            FeedbackNoticeCard(message = authUiState.infoMessage, isError = false)
        }

        FlowBridgeCard {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Account Email") },
                singleLine = true,
                enabled = !authUiState.isSubmitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            FlowBridgePrimaryButton(
                text = "Request Password Reset",
                onClick = { onSubmitForgotPassword(email) },
                enabled = !authUiState.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BackendServerConfigSection(
    currentUrl: String,
    urlError: String?,
    healthNote: String?,
    onSaveUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var draftUrl by remember(currentUrl) { mutableStateOf(currentUrl) }

    FlowBridgeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Backend Server",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = currentUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = FlowBridgeColors.MutedCharcoal,
                )
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide" else "Configure", color = FlowBridgeColors.Violet)
            }
        }

        if (expanded) {
            HorizontalDivider(color = FlowBridgeColors.SoftBeige)
            OutlinedTextField(
                value = draftUrl,
                onValueChange = { draftUrl = it },
                label = { Text("FastAPI Base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = authTextFieldColors(),
            )
            if (urlError != null) {
                Text(text = urlError, style = MaterialTheme.typography.bodySmall, color = FlowBridgeColors.Error)
            }
            if (healthNote != null) {
                Text(text = healthNote, style = MaterialTheme.typography.bodySmall, color = FlowBridgeColors.MutedCharcoal)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FlowBridgeSpacing.sm),
            ) {
                FlowBridgeSecondaryButton(
                    text = "Save",
                    onClick = { onSaveUrl(draftUrl) },
                    modifier = Modifier.weight(1f),
                )
                FlowBridgePrimaryButton(
                    text = "Check /health",
                    onClick = onTestConnection,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun FeedbackNoticeCard(
    message: String,
    isError: Boolean,
) {
    val tint = if (isError) FlowBridgeColors.Error else FlowBridgeColors.GoldText
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FlowBridgeRadii.md),
        color = tint.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.28f)),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tint,
            modifier = Modifier.padding(FlowBridgeSpacing.md),
        )
    }
}

@Composable
private fun authTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = FlowBridgeColors.White,
    unfocusedContainerColor = FlowBridgeColors.White,
    focusedTextColor = FlowBridgeColors.Charcoal,
    unfocusedTextColor = FlowBridgeColors.Charcoal,
    focusedBorderColor = FlowBridgeColors.Violet,
    unfocusedBorderColor = FlowBridgeColors.WarmBorder,
    focusedLabelColor = FlowBridgeColors.Violet,
    unfocusedLabelColor = FlowBridgeColors.MutedCharcoal,
    cursorColor = FlowBridgeColors.Violet,
)
