package com.flowbridge.companion.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Kotlinx.serialization DTOs matching Phase D FastAPI Pydantic schemas (ai-backend/app/models/schemas.py)
 * using exact snake_case field names.
 */

@Serializable
data class BackendIntegrationReadiness(
    val provider: String,
    val configured: Boolean,
    @SerialName("credentials_present")
    val credentialsPresent: Boolean,
    val detail: String,
)

@Serializable
data class BackendHealthResponse(
    val status: String,
    val service: String,
    @SerialName("api_version")
    val apiVersion: String,
    @SerialName("app_version")
    val appVersion: String,
    @SerialName("speech_to_text")
    val speechToText: BackendIntegrationReadiness,
    @SerialName("text_to_speech")
    val textToSpeech: BackendIntegrationReadiness,
    val auth: BackendIntegrationReadiness? = null,
)

@Serializable
data class BackendAudioMetadata(
    @SerialName("reply_session_id")
    val replySessionId: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("total_byte_size")
    val totalByteSize: Int,
    @SerialName("pcm_byte_size")
    val pcmByteSize: Int,
    @SerialName("sample_rate_hz")
    val sampleRateHz: Int,
    @SerialName("channel_count")
    val channelCount: Int,
    @SerialName("bits_per_sample")
    val bitsPerSample: Int,
    @SerialName("duration_millis")
    val durationMillis: Long,
)

@Serializable
data class BackendTranscriptionResult(
    val transcript: String,
    @SerialName("language_code")
    val languageCode: String,
    val confidence: Double? = null,
    val provider: String,
    @SerialName("is_intermediate_verbatim")
    val isIntermediateVerbatim: Boolean,
)

@Serializable
data class BackendTtsAudioMetadata(
    @SerialName("audio_base64")
    val audioBase64: String,
    @SerialName("audio_format")
    val audioFormat: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("sample_rate_hz")
    val sampleRateHz: Int,
    @SerialName("byte_size")
    val byteSize: Int,
    @SerialName("language_code")
    val languageCode: String,
    @SerialName("voice_name")
    val voiceName: String,
    @SerialName("speaking_rate")
    val speakingRate: Double,
    val provider: String,
)

@Serializable
data class BackendProcessSpeechResponse(
    @SerialName("reply_session_id")
    val replySessionId: String,
    val status: String,
    @SerialName("audio_metadata")
    val audioMetadata: BackendAudioMetadata,
    val transcription: BackendTranscriptionResult,
    @SerialName("tts_audio")
    val ttsAudio: BackendTtsAudioMetadata,
    @SerialName("next_stage")
    val nextStage: String,
)

@Serializable
data class BackendErrorResponse(
    @SerialName("error_code")
    val errorCode: String,
    val message: String,
    @SerialName("reply_session_id")
    val replySessionId: String? = null,
    val detail: String? = null,
)
