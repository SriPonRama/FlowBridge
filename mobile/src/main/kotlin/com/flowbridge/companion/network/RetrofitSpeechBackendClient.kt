package com.flowbridge.companion.network

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

sealed interface HealthCheckResult {
    data class Reachable(val health: BackendHealthResponse) : HealthCheckResult
    data class Unavailable(val message: String) : HealthCheckResult
}

sealed interface SpeechBackendCallResult {
    data class Success(val response: BackendProcessSpeechResponse) : SpeechBackendCallResult
    data class ServiceUnavailable(
        val errorCode: String,
        val message: String,
    ) : SpeechBackendCallResult

    data class Failure(
        val errorCode: String,
        val message: String,
        val httpStatus: Int? = null,
    ) : SpeechBackendCallResult
}

/**
 * Network gateway abstracting Retrofit/OkHttp speech backend calls for unit testability.
 */
interface SpeechBackendGateway {
    suspend fun checkHealth(config: SpeechBackendConfig): HealthCheckResult

    suspend fun processSpeech(
        config: SpeechBackendConfig,
        replySessionId: String,
        wavBytes: ByteArray,
    ): SpeechBackendCallResult
}

class RetrofitSpeechBackendGateway : SpeechBackendGateway {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    override suspend fun checkHealth(config: SpeechBackendConfig): HealthCheckResult {
        val api = createApi(config).getOrElse { error ->
            return HealthCheckResult.Unavailable(error.message ?: "Invalid backend URL.")
        }

        return try {
            val response = api.checkHealth()
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) {
                    HealthCheckResult.Reachable(body)
                } else {
                    HealthCheckResult.Unavailable("Backend health response was empty.")
                }
            } else {
                HealthCheckResult.Unavailable("Backend health returned HTTP ${response.code()}.")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: IOException) {
            HealthCheckResult.Unavailable("Speech backend unreachable: ${ex.message ?: "connection failed"}")
        } catch (ex: SerializationException) {
            HealthCheckResult.Unavailable("Malformed health response from speech backend.")
        } catch (ex: Exception) {
            HealthCheckResult.Unavailable("Failed checking speech backend: ${ex.message ?: "unknown error"}")
        }
    }

    override suspend fun processSpeech(
        config: SpeechBackendConfig,
        replySessionId: String,
        wavBytes: ByteArray,
    ): SpeechBackendCallResult {
        if (replySessionId.isBlank()) {
            return SpeechBackendCallResult.Failure(
                errorCode = "MISSING_SESSION_ID",
                message = "reply_session_id cannot be blank.",
            )
        }
        if (wavBytes.isEmpty()) {
            return SpeechBackendCallResult.Failure(
                errorCode = "EMPTY_AUDIO",
                message = "Cached WAV audio is empty.",
            )
        }
        if (wavBytes.size.toLong() > config.maxUploadBytes) {
            return SpeechBackendCallResult.Failure(
                errorCode = "UPLOAD_LIMIT_EXCEEDED",
                message = "Audio size (${wavBytes.size} bytes) exceeds upload limit (${config.maxUploadBytes} bytes).",
            )
        }

        val api = createApi(config).getOrElse { error ->
            return SpeechBackendCallResult.Failure(
                errorCode = "INVALID_BACKEND_URL",
                message = error.message ?: "Invalid backend URL.",
            )
        }

        val sessionBody = replySessionId.toRequestBody(TEXT_PLAIN_MEDIA_TYPE)
        val audioBody = wavBytes.toRequestBody(WAV_MEDIA_TYPE)
        val safeFileName = "reply_${replySessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)}.wav"
        val audioPart = MultipartBody.Part.createFormData(
            name = PART_AUDIO_FILE,
            filename = safeFileName,
            body = audioBody,
        )

        return try {
            // Log only non-sensitive metadata (no audio contents, transcripts, or credentials).
            logger.fine("Uploading WAV audio session=${replySessionId.take(8)} bytes=${wavBytes.size}")
            val response = api.processSpeech(
                replySessionId = sessionBody,
                audioFile = audioPart,
            )
            if (response.isSuccessful) {
                val body = response.body()
                if (body == null) {
                    SpeechBackendCallResult.Failure(
                        errorCode = "EMPTY_RESPONSE",
                        message = "Speech backend returned an empty response body.",
                        httpStatus = response.code(),
                    )
                } else {
                    SpeechBackendCallResult.Success(body)
                }
            } else {
                mapHttpError(
                    httpCode = response.code(),
                    rawErrorBody = response.errorBody()?.string(),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: IOException) {
            SpeechBackendCallResult.ServiceUnavailable(
                errorCode = "BACKEND_UNAVAILABLE",
                message = "Could not reach speech backend (${ex.message ?: "network error"}).",
            )
        } catch (ex: SerializationException) {
            SpeechBackendCallResult.Failure(
                errorCode = "MALFORMED_RESPONSE",
                message = "Received malformed JSON from speech backend.",
            )
        } catch (ex: Exception) {
            SpeechBackendCallResult.Failure(
                errorCode = "NETWORK_ERROR",
                message = "Speech request failed: ${ex.message ?: "unknown error"}",
            )
        }
    }

    private fun mapHttpError(
        httpCode: Int,
        rawErrorBody: String?,
    ): SpeechBackendCallResult {
        val parsedError = rawErrorBody?.let {
            runCatching { json.decodeFromString(BackendErrorResponse.serializer(), it) }.getOrNull()
        }
        val code = parsedError?.errorCode ?: "HTTP_$httpCode"
        val message = parsedError?.message ?: "Speech backend returned HTTP $httpCode."

        return if (httpCode == 503 || code == "INTEGRATION_NOT_CONFIGURED") {
            SpeechBackendCallResult.ServiceUnavailable(
                errorCode = code,
                message = message,
            )
        } else {
            SpeechBackendCallResult.Failure(
                errorCode = code,
                message = message,
                httpStatus = httpCode,
            )
        }
    }

    private fun createApi(config: SpeechBackendConfig): Result<SpeechBackendApi> {
        val normalizedUrl = SpeechBackendConfig.validateAndNormalizeBaseUrl(config.baseUrl)
            .getOrElse { return Result.failure(it) }

        return runCatching {
            val okHttpClient = OkHttpClient.Builder()
                .connectTimeout(config.connectTimeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(config.readTimeoutSeconds, TimeUnit.SECONDS)
                .writeTimeout(config.writeTimeoutSeconds, TimeUnit.SECONDS)
                .build()

            Retrofit.Builder()
                .baseUrl(normalizedUrl)
                .client(okHttpClient)
                .addConverterFactory(json.asConverterFactory(JSON_MEDIA_TYPE))
                .build()
                .create(SpeechBackendApi::class.java)
        }
    }

    private companion object {
        val logger: Logger = Logger.getLogger("SpeechBackendClient")
        const val PART_AUDIO_FILE = "audio_file"
        val TEXT_PLAIN_MEDIA_TYPE = "text/plain; charset=utf-8".toMediaType()
        val WAV_MEDIA_TYPE = "audio/wav".toMediaType()
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
