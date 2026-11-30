package com.flowbridge.companion.network

import android.content.Context
import android.content.SharedPreferences
import com.flowbridge.shared.audio.WavAudioSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

/**
 * Runtime network configuration for communicating with the Phase D FastAPI backend.
 * Contains NO Google Cloud credentials (credentials remain strictly on the Python backend).
 */
data class SpeechBackendConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val connectTimeoutSeconds: Long = DEFAULT_CONNECT_TIMEOUT_SECONDS,
    val readTimeoutSeconds: Long = DEFAULT_READ_TIMEOUT_SECONDS,
    val writeTimeoutSeconds: Long = DEFAULT_WRITE_TIMEOUT_SECONDS,
    val maxUploadBytes: Long = WavAudioSpec.MAX_WAV_BYTES,
) {
    companion object {
        // Default production FastAPI backend URL (overridable at runtime in Welcome/Auth or Settings).
        const val DEFAULT_BASE_URL = "https://flowbridge-api.onrender.com/"
        const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 10L
        const val DEFAULT_READ_TIMEOUT_SECONDS = 30L
        const val DEFAULT_WRITE_TIMEOUT_SECONDS = 20L

        fun validateAndNormalizeBaseUrl(rawUrl: String): Result<String> {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Backend URL cannot be blank."))
            }
            val parsed = runCatching { URI(trimmed) }.getOrElse {
                return Result.failure(IllegalArgumentException("Invalid backend URL format."))
            }
            val scheme = parsed.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("Backend URL must use http:// or https://."))
            }
            if (parsed.host.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("Backend URL must include a valid host."))
            }
            if (!parsed.userInfo.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("Do not embed credentials in the backend URL."))
            }
            val normalized = if (trimmed.endsWith("/")) trimmed else "$trimmed/"
            return Result.success(normalized)
        }
    }
}

class SpeechBackendConfigStore(
    private val prefs: SharedPreferences? = null,
) {
    private val _config = MutableStateFlow(loadInitialConfig())
    val config: StateFlow<SpeechBackendConfig> = _config.asStateFlow()

    fun updateBaseUrl(rawUrl: String): Result<SpeechBackendConfig> {
        val normalized = SpeechBackendConfig.validateAndNormalizeBaseUrl(rawUrl)
            .getOrElse { return Result.failure(it) }
        val updated = _config.value.copy(baseUrl = normalized)
        _config.value = updated
        prefs?.edit()?.putString(KEY_BASE_URL, normalized)?.apply()
        return Result.success(updated)
    }

    fun resetToDefault() {
        val defaultConfig = SpeechBackendConfig()
        _config.value = defaultConfig
        prefs?.edit()?.remove(KEY_BASE_URL)?.apply()
    }

    private fun loadInitialConfig(): SpeechBackendConfig {
        val savedUrl = prefs?.getString(KEY_BASE_URL, null)
        val validUrl = savedUrl?.let {
            SpeechBackendConfig.validateAndNormalizeBaseUrl(it).getOrNull()
        } ?: SpeechBackendConfig.DEFAULT_BASE_URL
        return SpeechBackendConfig(baseUrl = validUrl)
    }

    companion object {
        private const val PREFS_NAME = "flowbridge_backend_config"
        private const val KEY_BASE_URL = "backend_base_url"

        fun create(context: Context): SpeechBackendConfigStore =
            SpeechBackendConfigStore(
                prefs = context.applicationContext.getSharedPreferences(
                    PREFS_NAME,
                    Context.MODE_PRIVATE,
                ),
            )
    }
}
