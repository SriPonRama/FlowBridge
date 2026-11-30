package com.flowbridge.companion.ui.auth

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowbridge.companion.auth.AuthCallResult
import com.flowbridge.companion.auth.AuthRepository
import com.flowbridge.companion.auth.AuthSessionState
import com.flowbridge.companion.data.repository.FlowBridgeServiceLocator
import com.flowbridge.companion.network.HealthCheckResult
import com.flowbridge.companion.network.SpeechBackendConfig
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.network.SpeechBackendGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AuthUiState(
    val sessionState: AuthSessionState = AuthSessionState.Restoring,
    val isSubmitting: Boolean = false,
    val isCheckingProfile: Boolean = false,
    val authError: String? = null,
    val infoMessage: String? = null,
    val backendConfig: SpeechBackendConfig = SpeechBackendConfig(),
    val backendUrlError: String? = null,
    val backendHealthNote: String? = null,
)

class AuthViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val authRepository: AuthRepository = FlowBridgeServiceLocator.getAuthRepository(application)
    private val configStore: SpeechBackendConfigStore = FlowBridgeServiceLocator.getSpeechBackendConfigStore(application)
    private val backendGateway: SpeechBackendGateway = FlowBridgeServiceLocator.getSpeechBackendGateway(application)

    private val isSubmitting = MutableStateFlow(false)
    private val isCheckingProfile = MutableStateFlow(false)
    private val authError = MutableStateFlow<String?>(null)
    private val infoMessage = MutableStateFlow<String?>(null)
    private val backendUrlError = MutableStateFlow<String?>(null)
    private val backendHealthNote = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AuthUiState> = combine(
        listOf(
            authRepository.authState,
            isSubmitting,
            isCheckingProfile,
            authError,
            infoMessage,
            configStore.config,
            backendUrlError,
            backendHealthNote,
        ),
    ) { values ->
        AuthUiState(
            sessionState = values[0] as AuthSessionState,
            isSubmitting = values[1] as Boolean,
            isCheckingProfile = values[2] as Boolean,
            authError = values[3] as String?,
            infoMessage = values[4] as String?,
            backendConfig = values[5] as SpeechBackendConfig,
            backendUrlError = values[6] as String?,
            backendHealthNote = values[7] as String?,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AuthUiState(backendConfig = configStore.config.value),
    )

    init {
        retryRestoreSession()
    }

    fun retryRestoreSession() {
        viewModelScope.launch {
            isSubmitting.value = true
            authError.value = null
            withContext(Dispatchers.IO) {
                authRepository.restoreSession()
            }
            isSubmitting.value = false
        }
    }

    fun clearFeedback() {
        authError.value = null
        infoMessage.value = null
    }

    fun submitSignUp(
        displayName: String,
        email: String,
        password: String,
        confirmPassword: String,
    ) {
        val cleanName = displayName.trim()
        val cleanEmail = email.trim()
        when {
            cleanName.length < 2 || cleanName.length > 60 -> {
                authError.value = "Display name must be between 2 and 60 characters."
                return
            }
            !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> {
                authError.value = "Enter a valid email address."
                return
            }
            password.isBlank() || password.length !in 8..128 -> {
                authError.value = "Password must be between 8 and 128 characters."
                return
            }
            password != confirmPassword -> {
                authError.value = "Passwords do not match."
                return
            }
        }

        viewModelScope.launch {
            isSubmitting.value = true
            authError.value = null
            infoMessage.value = null
            val result = withContext(Dispatchers.IO) {
                authRepository.register(cleanName, cleanEmail, password, confirmPassword)
            }
            isSubmitting.value = false
            if (result is AuthCallResult.Failure) {
                authError.value = result.message
            }
        }
    }

    fun submitLogin(email: String, password: String) {
        val cleanEmail = email.trim()
        when {
            !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> {
                authError.value = "Enter a valid email address."
                return
            }
            password.isEmpty() -> {
                authError.value = "Enter your password."
                return
            }
        }

        viewModelScope.launch {
            isSubmitting.value = true
            authError.value = null
            infoMessage.value = null
            val result = withContext(Dispatchers.IO) {
                authRepository.login(cleanEmail, password)
            }
            isSubmitting.value = false
            if (result is AuthCallResult.Failure) {
                authError.value = result.message
            }
        }
    }

    fun submitForgotPassword(email: String) {
        val cleanEmail = email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            authError.value = "Enter a valid email address."
            return
        }

        viewModelScope.launch {
            isSubmitting.value = true
            authError.value = null
            infoMessage.value = null
            val result = withContext(Dispatchers.IO) {
                authRepository.forgotPassword(cleanEmail)
            }
            isSubmitting.value = false
            when (result) {
                is AuthCallResult.Success -> infoMessage.value = result.value.message
                is AuthCallResult.Failure -> authError.value = result.message
            }
        }
    }

    fun verifyProfileOnServer() {
        viewModelScope.launch {
            isCheckingProfile.value = true
            authError.value = null
            infoMessage.value = null
            val result = withContext(Dispatchers.IO) {
                authRepository.verifyCurrentUserProfile()
            }
            isCheckingProfile.value = false
            when (result) {
                is AuthCallResult.Success -> {
                    infoMessage.value = "Session verified with server (${result.value.email})."
                }
                is AuthCallResult.Failure -> {
                    authError.value = result.message
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            isSubmitting.value = true
            authError.value = null
            infoMessage.value = null
            withContext(Dispatchers.IO) {
                authRepository.logout()
            }
            isSubmitting.value = false
        }
    }

    fun saveBackendUrl(rawUrl: String) {
        configStore.updateBaseUrl(rawUrl)
            .onSuccess {
                backendUrlError.value = null
                backendHealthNote.value = "Saved URL: ${it.baseUrl}"
            }
            .onFailure { err ->
                backendUrlError.value = err.message ?: "Invalid backend URL."
            }
    }

    fun testBackendConnection() {
        val cfg = configStore.config.value
        backendHealthNote.value = "Checking ${cfg.baseUrl}health ..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                backendGateway.checkHealth(cfg)
            }
            backendHealthNote.value = when (res) {
                is HealthCheckResult.Reachable -> {
                    val authOk = res.health.auth?.configured == true
                    if (authOk) {
                        "Backend reachable • Auth database & signing secret ready"
                    } else {
                        "Backend reachable • Server AUTH_TOKEN_SECRET / DATABASE_URL not configured"
                    }
                }
                is HealthCheckResult.Unavailable -> res.message
            }
        }
    }
}
