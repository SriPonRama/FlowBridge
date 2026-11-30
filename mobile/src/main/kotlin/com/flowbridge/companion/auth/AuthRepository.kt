package com.flowbridge.companion.auth

import com.flowbridge.companion.network.SpeechBackendConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AuthTokenException(
    val isAuthRejected: Boolean,
    message: String,
) : IllegalStateException(message)

sealed interface AuthSessionState {
    data object Restoring : AuthSessionState

    data class Unauthenticated(
        val noticeMessage: String? = null,
        val canRetryRestore: Boolean = false,
    ) : AuthSessionState

    data class Authenticated(
        val user: AuthUser,
        val accessExpiresAtEpochSec: Long,
        val refreshExpiresAtEpochSec: Long,
        val isVerifiedOfflineWarning: String? = null,
    ) : AuthSessionState
}

/**
 * Coordinates real backend authentication, single-flight refresh rotation, Keystore persistence,
 * and clean logout without wiping active phone reply sessions or drafts.
 */
class AuthRepository(
    private val sessionStore: AuthSessionStore,
    private val authGateway: AuthGateway,
    private val configStore: SpeechBackendConfigStore,
    private val epochSecondsClock: () -> Long = { System.currentTimeMillis() / 1000L },
    private val onAccountSwitched: ((previousUserId: String, newUserId: String) -> Unit)? = null,
) {

    private val mutex = Mutex()

    @Volatile
    private var lastAuthenticatedUserId: String? = null

    private val _authState = MutableStateFlow<AuthSessionState>(AuthSessionState.Restoring)
    val authState: StateFlow<AuthSessionState> = _authState.asStateFlow()

    suspend fun restoreSession(): AuthSessionState = mutex.withLock {
        val stored = sessionStore.readSession()
        if (stored == null) {
            val unauth = AuthSessionState.Unauthenticated()
            _authState.value = unauth
            return unauth
        }
        if (lastAuthenticatedUserId == null) {
            lastAuthenticatedUserId = stored.user.id
        }

        val nowSec = epochSecondsClock()
        if (stored.refreshExpiresAtEpochSec <= nowSec) {
            sessionStore.clearSession()
            val expired = AuthSessionState.Unauthenticated(
                noticeMessage = "Your previous session expired. Please log in again.",
            )
            _authState.value = expired
            return expired
        }

        val config = configStore.config.value
        if (stored.accessExpiresAtEpochSec > nowSec + ACCESS_REFRESH_LEEWAY_SEC) {
            when (val meResult = authGateway.getMe(config, stored.accessToken)) {
                is AuthCallResult.Success -> {
                    val updatedSession = stored.copy(user = meResult.value)
                    persistAuthenticatedSessionLocked(updatedSession)
                    return updatedSession.toAuthenticatedState()
                }

                is AuthCallResult.Failure -> {
                    if (meResult.httpStatus != 401) {
                        // Do not erase valid credentials or forge success when server cannot verify.
                        val fallback = AuthSessionState.Unauthenticated(
                            noticeMessage = meResult.message,
                            canRetryRestore = true,
                        )
                        _authState.value = fallback
                        return fallback
                    }
                }
            }
        }

        return performRefreshLocked(stored)
    }

    suspend fun register(
        displayName: String,
        email: String,
        password: String,
        confirmPassword: String,
    ): AuthCallResult<PersistedAuthSession> = mutex.withLock {
        val result = authGateway.register(
            config = configStore.config.value,
            request = RegisterRequestDto(
                displayName = displayName.trim(),
                email = email.trim(),
                password = password,
                confirmPassword = confirmPassword,
            ),
        )
        if (result is AuthCallResult.Success) {
            persistAuthenticatedSessionLocked(result.value)
        }
        result
    }

    suspend fun login(
        email: String,
        password: String,
    ): AuthCallResult<PersistedAuthSession> = mutex.withLock {
        val result = authGateway.login(
            config = configStore.config.value,
            request = LoginRequestDto(
                email = email.trim(),
                password = password,
            ),
        )
        if (result is AuthCallResult.Success) {
            persistAuthenticatedSessionLocked(result.value)
        }
        result
    }

    suspend fun forgotPassword(email: String): AuthCallResult<ForgotPasswordResponseDto> =
        authGateway.forgotPassword(
            config = configStore.config.value,
            email = email.trim(),
        )

    suspend fun verifyCurrentUserProfile(): AuthCallResult<AuthUser> =
        executeAuthenticatedCall(
            call = { token -> authGateway.getMe(configStore.config.value, token) },
            onSuccess = { user ->
                mutex.withLock {
                    sessionStore.readSession()?.let { current ->
                        persistAuthenticatedSessionLocked(current.copy(user = user))
                    }
                }
            },
        )

    suspend fun fetchUserReplySessions(): AuthCallResult<List<UserReplySessionSummaryDto>> =
        executeAuthenticatedCall(
            call = { token -> authGateway.getSessions(configStore.config.value, token) },
        )

    private suspend fun <T> executeAuthenticatedCall(
        call: suspend (accessToken: String) -> AuthCallResult<T>,
        onSuccess: (suspend (T) -> Unit)? = null,
    ): AuthCallResult<T> {
        val initialToken = getValidAccessTokenOrRefresh(forceRefresh = false)
            .getOrElse { error ->
                val isRejected = (error as? AuthTokenException)?.isAuthRejected ?: true
                return AuthCallResult.Failure(
                    httpStatus = if (isRejected) 401 else null,
                    errorCode = if (isRejected) "AUTHENTICATION_REQUIRED" else "BACKEND_UNAVAILABLE",
                    message = error.message ?: "Authentication required.",
                )
            }

        return when (val firstAttempt = call(initialToken)) {
            is AuthCallResult.Success -> {
                onSuccess?.invoke(firstAttempt.value)
                firstAttempt
            }

            is AuthCallResult.Failure -> {
                if (firstAttempt.httpStatus != 401) {
                    return firstAttempt
                }

                val retryToken = getValidAccessTokenOrRefresh(
                    forceRefresh = true,
                    failedAccessToken = initialToken,
                ).getOrElse { refreshError ->
                    val isRejected = (refreshError as? AuthTokenException)?.isAuthRejected ?: true
                    return AuthCallResult.Failure(
                        httpStatus = if (isRejected) 401 else null,
                        errorCode = if (isRejected) "AUTHENTICATION_REQUIRED" else "BACKEND_UNAVAILABLE",
                        message = refreshError.message ?: firstAttempt.message,
                    )
                }

                when (val retryAttempt = call(retryToken)) {
                    is AuthCallResult.Success -> {
                        onSuccess?.invoke(retryAttempt.value)
                        retryAttempt
                    }

                    is AuthCallResult.Failure -> {
                        if (retryAttempt.httpStatus == 401 || retryAttempt.httpStatus == 403) {
                            onUnauthorizedSessionInvalidated("Your session expired. Please log in again.")
                        }
                        retryAttempt
                    }
                }
            }
        }
    }

    suspend fun getValidAccessTokenOrRefresh(
        forceRefresh: Boolean = false,
        failedAccessToken: String? = null,
    ): Result<String> = mutex.withLock {
        val stored = sessionStore.readSession()
            ?: run {
                _authState.value = AuthSessionState.Unauthenticated(
                    noticeMessage = "Please log in to use the speech backend.",
                )
                return Result.failure(AuthTokenException(isAuthRejected = true, message = "Not authenticated."))
            }

        val nowSec = epochSecondsClock()
        val hasFreshAccess = stored.accessExpiresAtEpochSec > nowSec + ACCESS_REFRESH_LEEWAY_SEC
        val wasAlreadyRotatedSinceFailure = failedAccessToken != null && stored.accessToken != failedAccessToken
        if ((!forceRefresh || wasAlreadyRotatedSinceFailure) && hasFreshAccess) {
            return Result.success(stored.accessToken)
        }

        return when (val refreshed = performRefreshLocked(stored)) {
            is AuthSessionState.Authenticated -> {
                val latest = sessionStore.readSession()
                if (latest != null) {
                    Result.success(latest.accessToken)
                } else {
                    Result.failure(
                        AuthTokenException(isAuthRejected = true, message = "Session unavailable after refresh."),
                    )
                }
            }

            is AuthSessionState.Unauthenticated -> {
                val isAuthRejected = !refreshed.canRetryRestore
                Result.failure(
                    AuthTokenException(
                        isAuthRejected = isAuthRejected,
                        message = refreshed.noticeMessage ?: "Session expired. Please log in again.",
                    ),
                )
            }

            AuthSessionState.Restoring -> Result.failure(
                AuthTokenException(isAuthRejected = false, message = "Restoring session."),
            )
        }
    }

    suspend fun onUnauthorizedSessionInvalidated(
        message: String = "Your session expired or was revoked. Please log in again.",
    ) {
        mutex.withLock {
            sessionStore.clearSession()
            _authState.value = AuthSessionState.Unauthenticated(noticeMessage = message)
        }
    }

    suspend fun logout(): Boolean = mutex.withLock {
        val stored = sessionStore.readSession()
        if (stored != null && lastAuthenticatedUserId == null) {
            lastAuthenticatedUserId = stored.user.id
        }
        val serverRevoked = if (stored != null) {
            authGateway.logout(
                config = configStore.config.value,
                accessToken = stored.accessToken,
                refreshToken = stored.refreshToken,
            ) is AuthCallResult.Success
        } else {
            true
        }
        sessionStore.clearSession()
        _authState.value = AuthSessionState.Unauthenticated(
            noticeMessage = if (serverRevoked) {
                "Signed out securely."
            } else {
                "Signed out on this device."
            },
        )
        serverRevoked
    }

    private suspend fun performRefreshLocked(stored: PersistedAuthSession): AuthSessionState {
        val nowSec = epochSecondsClock()
        if (stored.refreshExpiresAtEpochSec <= nowSec) {
            sessionStore.clearSession()
            val expired = AuthSessionState.Unauthenticated(
                noticeMessage = "Refresh token expired. Please log in again.",
                canRetryRestore = false,
            )
            _authState.value = expired
            return expired
        }

        return when (val res = authGateway.refresh(configStore.config.value, stored.refreshToken)) {
            is AuthCallResult.Success -> {
                persistAuthenticatedSessionLocked(res.value)
                res.value.toAuthenticatedState()
            }

            is AuthCallResult.Failure -> {
                val isAuthRejection = res.httpStatus == 401 || res.httpStatus == 403
                if (isAuthRejection) {
                    sessionStore.clearSession()
                    val unauth = AuthSessionState.Unauthenticated(
                        noticeMessage = res.message,
                        canRetryRestore = false,
                    )
                    _authState.value = unauth
                    unauth
                } else {
                    val unauth = AuthSessionState.Unauthenticated(
                        noticeMessage = res.message,
                        canRetryRestore = true,
                    )
                    _authState.value = unauth
                    unauth
                }
            }
        }
    }

    private fun persistAuthenticatedSessionLocked(session: PersistedAuthSession) {
        val previousUserId = lastAuthenticatedUserId
        if (previousUserId != null && previousUserId != session.user.id) {
            onAccountSwitched?.invoke(previousUserId, session.user.id)
        }
        lastAuthenticatedUserId = session.user.id
        sessionStore.saveSession(session)
        _authState.value = session.toAuthenticatedState()
    }

    private fun PersistedAuthSession.toAuthenticatedState(): AuthSessionState.Authenticated =
        AuthSessionState.Authenticated(
            user = user,
            accessExpiresAtEpochSec = accessExpiresAtEpochSec,
            refreshExpiresAtEpochSec = refreshExpiresAtEpochSec,
        )

    private companion object {
        const val ACCESS_REFRESH_LEEWAY_SEC = 30L
    }
}
