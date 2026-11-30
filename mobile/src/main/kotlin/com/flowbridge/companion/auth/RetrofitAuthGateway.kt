package com.flowbridge.companion.auth

import com.flowbridge.companion.network.BackendErrorResponse
import com.flowbridge.companion.network.SpeechBackendConfig
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

sealed interface AuthCallResult<out T> {
    data class Success<T>(val value: T) : AuthCallResult<T>
    data class Failure(
        val httpStatus: Int? = null,
        val errorCode: String,
        val message: String,
    ) : AuthCallResult<Nothing>
}

interface AuthGateway {
    suspend fun register(config: SpeechBackendConfig, request: RegisterRequestDto): AuthCallResult<PersistedAuthSession>
    suspend fun login(config: SpeechBackendConfig, request: LoginRequestDto): AuthCallResult<PersistedAuthSession>
    suspend fun refresh(config: SpeechBackendConfig, refreshToken: String): AuthCallResult<PersistedAuthSession>
    suspend fun logout(config: SpeechBackendConfig, accessToken: String?, refreshToken: String?): AuthCallResult<LogoutResponseDto>
    suspend fun getMe(config: SpeechBackendConfig, accessToken: String): AuthCallResult<AuthUser>
    suspend fun getSessions(config: SpeechBackendConfig, accessToken: String): AuthCallResult<List<UserReplySessionSummaryDto>>
    suspend fun forgotPassword(config: SpeechBackendConfig, email: String): AuthCallResult<ForgotPasswordResponseDto>
}

/**
 * Retrofit client talking to /api/v1/auth/... on the configured FastAPI backend.
 * Never logs passwords, tokens, or Authorization headers.
 */
class RetrofitAuthGateway : AuthGateway {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = false
    }

    override suspend fun register(
        config: SpeechBackendConfig,
        request: RegisterRequestDto,
    ): AuthCallResult<PersistedAuthSession> = executeCall(config) { api ->
        api.register(request)
    }

    override suspend fun login(
        config: SpeechBackendConfig,
        request: LoginRequestDto,
    ): AuthCallResult<PersistedAuthSession> = executeCall(config) { api ->
        api.login(request)
    }

    override suspend fun refresh(
        config: SpeechBackendConfig,
        refreshToken: String,
    ): AuthCallResult<PersistedAuthSession> = executeCall(config) { api ->
        api.refresh(RefreshTokenRequestDto(refreshToken))
    }

    override suspend fun logout(
        config: SpeechBackendConfig,
        accessToken: String?,
        refreshToken: String?,
    ): AuthCallResult<LogoutResponseDto> = executeCall(config) { api ->
        api.logout(
            authorization = accessToken?.let { "Bearer $it" },
            request = LogoutRequestDto(refreshToken = refreshToken),
        )
    }

    override suspend fun getMe(
        config: SpeechBackendConfig,
        accessToken: String,
    ): AuthCallResult<AuthUser> = executeCall(config) { api ->
        api.getMe(authorization = "Bearer $accessToken")
    }

    override suspend fun getSessions(
        config: SpeechBackendConfig,
        accessToken: String,
    ): AuthCallResult<List<UserReplySessionSummaryDto>> = executeCall(config) { api ->
        api.listSessions(authorization = "Bearer $accessToken")
    }

    override suspend fun forgotPassword(
        config: SpeechBackendConfig,
        email: String,
    ): AuthCallResult<ForgotPasswordResponseDto> = executeCall(config) { api ->
        api.forgotPassword(ForgotPasswordRequestDto(email = email))
    }

    private suspend fun <T> executeCall(
        config: SpeechBackendConfig,
        call: suspend (AuthApi) -> Response<T>,
    ): AuthCallResult<T> {
        val api = createApi(config).getOrElse { error ->
            return AuthCallResult.Failure(
                errorCode = "INVALID_BACKEND_URL",
                message = error.message ?: "Invalid backend URL.",
            )
        }

        return try {
            val response = call(api)
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) {
                    AuthCallResult.Success(body)
                } else {
                    AuthCallResult.Failure(
                        httpStatus = response.code(),
                        errorCode = "EMPTY_RESPONSE",
                        message = "Authentication server returned an empty response.",
                    )
                }
            } else {
                parseErrorResponse(
                    httpStatus = response.code(),
                    rawBody = response.errorBody()?.string(),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SocketTimeoutException) {
            AuthCallResult.Failure(
                errorCode = "BACKEND_TIMEOUT",
                message = "Authentication request timed out. Check backend connection.",
            )
        } catch (ex: IOException) {
            AuthCallResult.Failure(
                errorCode = "BACKEND_UNAVAILABLE",
                message = "Cannot reach authentication backend (${ex.message ?: "network error"}).",
            )
        } catch (_: SerializationException) {
            AuthCallResult.Failure(
                errorCode = "MALFORMED_RESPONSE",
                message = "Received malformed response from authentication backend.",
            )
        } catch (ex: Exception) {
            AuthCallResult.Failure(
                errorCode = "AUTH_ERROR",
                message = "Authentication failed: ${ex.message ?: "unknown error"}",
            )
        }
    }

    private fun parseErrorResponse(
        httpStatus: Int,
        rawBody: String?,
    ): AuthCallResult.Failure {
        val parsed = rawBody?.let {
            runCatching { json.decodeFromString(BackendErrorResponse.serializer(), it) }.getOrNull()
        }
        return AuthCallResult.Failure(
            httpStatus = httpStatus,
            errorCode = parsed?.errorCode ?: "HTTP_$httpStatus",
            message = parsed?.message ?: "Authentication request failed (HTTP $httpStatus).",
        )
    }

    private fun createApi(config: SpeechBackendConfig): Result<AuthApi> {
        val normalizedUrl = SpeechBackendConfig.validateAndNormalizeBaseUrl(config.baseUrl)
            .getOrElse { return Result.failure(it) }

        return runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(config.connectTimeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(config.readTimeoutSeconds, TimeUnit.SECONDS)
                .writeTimeout(config.writeTimeoutSeconds, TimeUnit.SECONDS)
                .build()

            Retrofit.Builder()
                .baseUrl(normalizedUrl)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json; charset=utf-8".toMediaType()))
                .build()
                .create(AuthApi::class.java)
        }
    }
}
