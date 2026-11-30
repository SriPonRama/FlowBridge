package com.flowbridge.companion.network

import com.flowbridge.shared.audio.WavHeaderCodec
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class RetrofitSpeechBackendGatewayTest {

    private lateinit var server: MockWebServer
    private lateinit var gateway: RetrofitSpeechBackendGateway

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        gateway = RetrofitSpeechBackendGateway()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `processSpeech builds exact FastAPI multipart request and parses response`() = runTest {
        val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        val ttsBase64 = Base64.getEncoder().encodeToString(ttsWav)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "reply_session_id": "sess-123",
                      "status": "AI_BRIDGED_READY_FOR_WISPR",
                      "audio_metadata": {
                        "reply_session_id": "sess-123",
                        "mime_type": "audio/wav",
                        "total_byte_size": 16044,
                        "pcm_byte_size": 16000,
                        "sample_rate_hz": 16000,
                        "channel_count": 1,
                        "bits_per_sample": 16,
                        "duration_millis": 500
                      },
                      "transcription": {
                        "transcript": "hey i am on my way",
                        "language_code": "en-US",
                        "confidence": 0.93,
                        "provider": "google_cloud_speech_to_text",
                        "is_intermediate_verbatim": true
                      },
                      "tts_audio": {
                        "audio_base64": "$ttsBase64",
                        "audio_format": "LINEAR16_WAV",
                        "mime_type": "audio/wav",
                        "sample_rate_hz": 16000,
                        "byte_size": ${ttsWav.size},
                        "language_code": "en-US",
                        "voice_name": "en-US-Standard-C",
                        "speaking_rate": 1.0,
                        "provider": "google_cloud_text_to_speech"
                      },
                      "next_stage": "WISPR_FLOW_PHASE_E"
                    }
                    """.trimIndent(),
                ),
        )

        val config = SpeechBackendConfig(baseUrl = server.url("/").toString())
        val uploadWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        val result = gateway.processSpeech(config, "sess-123", uploadWav)

        assertTrue(result is SpeechBackendCallResult.Success)
        val success = result as SpeechBackendCallResult.Success
        assertEquals("sess-123", success.response.replySessionId)
        assertEquals("hey i am on my way", success.response.transcription.transcript)
        assertTrue(success.response.transcription.isIntermediateVerbatim)
        assertEquals("WISPR_FLOW_PHASE_E", success.response.nextStage)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/v1/speech/process", recorded.path)
        val requestBodyString = recorded.body.readUtf8()
        assertTrue(requestBodyString.contains("name=\"reply_session_id\""))
        assertTrue(requestBodyString.contains("sess-123"))
        assertTrue(requestBodyString.contains("name=\"audio_file\""))
        assertTrue(requestBodyString.contains("Content-Type: audio/wav"))
    }

    @Test
    fun `maps 503 unconfigured, 4xx, 504, malformed JSON, invalid URL, and upload limits`() = runTest {
        val config = SpeechBackendConfig(baseUrl = server.url("/").toString())
        val wav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)

        // 503 INTEGRATION_NOT_CONFIGURED -> ServiceUnavailable
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody("""{"error_code":"INTEGRATION_NOT_CONFIGURED","message":"Missing credentials","reply_session_id":"s1"}"""),
        )
        val unconfigured = gateway.processSpeech(config, "s1", wav)
        assertTrue(unconfigured is SpeechBackendCallResult.ServiceUnavailable)

        // 400 INVALID_AUDIO -> Failure
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error_code":"INVALID_AUDIO","message":"Bad WAV header","reply_session_id":"s2"}"""),
        )
        val badAudio = gateway.processSpeech(config, "s2", wav)
        assertTrue(badAudio is SpeechBackendCallResult.Failure)
        assertEquals("INVALID_AUDIO", (badAudio as SpeechBackendCallResult.Failure).errorCode)

        // 504 PROVIDER_TIMEOUT -> Failure
        server.enqueue(
            MockResponse()
                .setResponseCode(504)
                .setBody("""{"error_code":"PROVIDER_TIMEOUT","message":"Timed out","reply_session_id":"s3"}"""),
        )
        val timeout = gateway.processSpeech(config, "s3", wav)
        assertTrue(timeout is SpeechBackendCallResult.Failure)
        assertEquals(504, (timeout as SpeechBackendCallResult.Failure).httpStatus)

        // Malformed JSON -> Failure(MALFORMED_RESPONSE)
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not-valid-json"))
        val malformed = gateway.processSpeech(config, "s4", wav)
        assertTrue(malformed is SpeechBackendCallResult.Failure)
        assertEquals("MALFORMED_RESPONSE", (malformed as SpeechBackendCallResult.Failure).errorCode)

        // Invalid base URL -> Failure(INVALID_BACKEND_URL)
        val badUrl = gateway.processSpeech(SpeechBackendConfig(baseUrl = "ftp://bad"), "s5", wav)
        assertTrue(badUrl is SpeechBackendCallResult.Failure)
        assertEquals("INVALID_BACKEND_URL", (badUrl as SpeechBackendCallResult.Failure).errorCode)

        // Upload limit exceeded -> Failure(UPLOAD_LIMIT_EXCEEDED)
        val tooBig = gateway.processSpeech(config.copy(maxUploadBytes = 100L), "s6", wav)
        assertTrue(tooBig is SpeechBackendCallResult.Failure)
        assertEquals("UPLOAD_LIMIT_EXCEEDED", (tooBig as SpeechBackendCallResult.Failure).errorCode)

        // Network read timeout -> ServiceUnavailable(BACKEND_TIMEOUT)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val netTimeout = gateway.processSpeech(
            config.copy(connectTimeoutSeconds = 1L, readTimeoutSeconds = 1L, writeTimeoutSeconds = 1L),
            "s7",
            wav,
        )
        assertTrue(netTimeout is SpeechBackendCallResult.ServiceUnavailable)
        assertEquals("BACKEND_TIMEOUT", (netTimeout as SpeechBackendCallResult.ServiceUnavailable).errorCode)
    }

    @Test
    fun `checkHealth parses readiness without requiring credentials`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": "ok",
                      "service": "flowbridge-ai-backend",
                      "api_version": "v1",
                      "app_version": "0.4.0-phase-d",
                      "speech_to_text": {
                        "provider": "google_cloud_speech_to_text",
                        "configured": false,
                        "credentials_present": false,
                        "detail": "Not configured"
                      },
                      "text_to_speech": {
                        "provider": "google_cloud_text_to_speech",
                        "configured": false,
                        "credentials_present": false,
                        "detail": "Not configured"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = gateway.checkHealth(SpeechBackendConfig(baseUrl = server.url("/").toString()))
        assertTrue(result is HealthCheckResult.Reachable)
        val health = (result as HealthCheckResult.Reachable).health
        assertFalse(health.speechToText.configured)
        assertFalse(health.textToSpeech.configured)
    }
}
