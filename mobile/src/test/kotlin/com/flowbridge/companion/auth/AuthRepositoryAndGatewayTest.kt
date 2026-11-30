package com.flowbridge.companion.auth

import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.companion.network.RetrofitSpeechBackendGateway
import com.flowbridge.companion.network.SpeechBackendCallResult
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.orchestration.InMemoryDraftRecoveryStore
import com.flowbridge.shared.audio.WavHeaderCodec
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class AuthRepositoryAndGatewayTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun authJson(
        accessToken: String,
        refreshToken: String,
        accessExp: Long,
        refreshExp: Long,
        email: String = "aarav@example.com",
    ): String = """
        {
          "access_token": "$accessToken",
          "refresh_token": "$refreshToken",
          "token_type": "Bearer",
          "access_expires_at_epoch_sec": $accessExp,
          "refresh_expires_at_epoch_sec": $refreshExp,
          "user": {
            "id": "user-1",
            "display_name": "Aarav",
            "email": "$email",
            "created_at": "2026-11-30T06:00:00Z"
          }
        }
    """.trimIndent()

    @Test
    fun `handles registration, duplicate errors, invalid login, and honest forgot password`() = runTest {
        val store = InMemoryAuthSessionStore()
        val configStore = SpeechBackendConfigStore().apply {
            updateBaseUrl(server.url("/").toString()).getOrThrow()
        }
        val repo = AuthRepository(
            sessionStore = store,
            authGateway = RetrofitAuthGateway(),
            configStore = configStore,
            epochSecondsClock = { 1_000L },
        )

        // Unauthenticated initially on empty store
        assertTrue(repo.restoreSession() is AuthSessionState.Unauthenticated)

        // Duplicate email registration error must NOT mark authenticated
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .setBody("""{"error_code":"EMAIL_ALREADY_REGISTERED","message":"An account with this email already exists."}"""),
        )
        val dupResult = repo.register("Aarav", "aarav@example.com", "Password123!", "Password123!")
        assertTrue(dupResult is AuthCallResult.Failure)
        assertEquals("EMAIL_ALREADY_REGISTERED", (dupResult as AuthCallResult.Failure).errorCode)
        assertNull(store.readSession())
        assertTrue(repo.authState.value is AuthSessionState.Unauthenticated)

        // Invalid login error must keep state unauthenticated
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error_code":"INVALID_CREDENTIALS","message":"Invalid email or password."}"""),
        )
        val badLogin = repo.login("aarav@example.com", "wrong-pass")
        assertTrue(badLogin is AuthCallResult.Failure)
        assertTrue(repo.authState.value is AuthSessionState.Unauthenticated)

        // Successful registration stores session & authenticates
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(authJson("acc-1", "ref-1", 1_900L, 50_000L)),
        )
        val okReg = repo.register("Aarav", "aarav@example.com", "Password123!", "Password123!")
        assertTrue(okReg is AuthCallResult.Success)
        assertEquals("acc-1", store.readSession()?.accessToken)
        assertTrue(repo.authState.value is AuthSessionState.Authenticated)

        // Forgot password surfaces honest unavailable message without modifying session or faking success
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody("""{"error_code":"PASSWORD_RESET_UNAVAILABLE","message":"Out-of-band reset email not configured."}"""),
        )
        val forgot = repo.forgotPassword("aarav@example.com")
        assertTrue(forgot is AuthCallResult.Failure)
        assertEquals("PASSWORD_RESET_UNAVAILABLE", (forgot as AuthCallResult.Failure).errorCode)
    }

    @Test
    fun `auto-refreshes expired access token for speech upload and preserves reply sessions and drafts across logout`() =
        runTest {
            val nowSec = 1_000L
            val store = InMemoryAuthSessionStore().apply {
                saveSession(
                    PersistedAuthSession(
                        accessToken = "expired-access",
                        refreshToken = "valid-refresh-1",
                        accessExpiresAtEpochSec = nowSec + 5L, // within 30s leeway -> triggers proactive refresh OR forced 401 refresh
                        refreshExpiresAtEpochSec = nowSec + 10_000L,
                        user = AuthUser("user-1", "Aarav", "aarav@example.com", "2026-11-30T06:00:00Z"),
                    ),
                )
            }
            val configStore = SpeechBackendConfigStore().apply {
                updateBaseUrl(server.url("/").toString()).getOrThrow()
            }
            val authRepo = AuthRepository(
                sessionStore = store,
                authGateway = RetrofitAuthGateway(),
                configStore = configStore,
                epochSecondsClock = { nowSec },
            )
            val speechGateway = RetrofitSpeechBackendGateway(
                accessTokenProvider = { forceRefresh ->
                    authRepo.getValidAccessTokenOrRefresh(forceRefresh = forceRefresh)
                },
                onUnauthorizedSession = {
                    authRepo.onUnauthorizedSessionInvalidated()
                },
            )

            // 1. Speech call gets valid token via refresh rotation
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(authJson("fresh-access-2", "fresh-refresh-2", nowSec + 900L, nowSec + 20_000L)),
            )
            val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
            val ttsB64 = Base64.getEncoder().encodeToString(ttsWav)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "reply_session_id": "s-auth",
                          "status": "AI_BRIDGED_READY_FOR_WISPR",
                          "audio_metadata": {
                            "reply_session_id": "s-auth",
                            "mime_type": "audio/wav",
                            "total_byte_size": 16044,
                            "pcm_byte_size": 16000,
                            "sample_rate_hz": 16000,
                            "channel_count": 1,
                            "bits_per_sample": 16,
                            "duration_millis": 500
                          },
                          "transcription": {
                            "transcript": "hello world",
                            "language_code": "en-US",
                            "confidence": 0.9,
                            "provider": "google_cloud_speech_to_text",
                            "is_intermediate_verbatim": true
                          },
                          "tts_audio": {
                            "audio_base64": "$ttsB64",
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

            val uploadWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
            val speechResult = speechGateway.processSpeech(configStore.config.value, "s-auth", uploadWav)
            assertTrue(speechResult is SpeechBackendCallResult.Success)
            assertEquals("fresh-access-2", store.readSession()?.accessToken)
            assertEquals("fresh-refresh-2", store.readSession()?.refreshToken)

            val req1 = server.takeRequest()
            assertEquals("/api/v1/auth/refresh", req1.path)
            val req2 = server.takeRequest()
            assertEquals("/api/v1/speech/process", req2.path)
            assertEquals("Bearer fresh-access-2", req2.getHeader("Authorization"))

            // 2. Verify active reply sessions and drafts survive logout / token expiration!
            val notificationRepo = InMemoryNotificationRepository()
            val draftStore = InMemoryDraftRecoveryStore()
            notificationRepo.upsertNotification(
                WhatsAppNotificationRecord("id-1", "com.whatsapp", "Maya", "Hi", 1_000L, true, "k-1"),
                NotificationActionRecord("k-1", "Reply", null, null, true, 1_000L),
            )
            val replySession = notificationRepo.createReplySession("k-1", 1_100L).getOrThrow()
            draftStore.saveDraft(replySession.replySessionId, "Wispr draft preserved across logout")

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"logged_out":true}"""))
            authRepo.logout()

            assertNull(store.readSession())
            assertTrue(authRepo.authState.value is AuthSessionState.Unauthenticated)
            assertNotNull(notificationRepo.getReplySession(replySession.replySessionId))
            assertEquals("Wispr draft preserved across logout", draftStore.getDraft(replySession.replySessionId))
        }

    @Test
    fun `401 on protected speech request triggers single refresh retry and logs out safely if refresh is revoked`() =
        runTest {
            val nowSec = 1_000L
            val store = InMemoryAuthSessionStore().apply {
                saveSession(
                    PersistedAuthSession(
                        accessToken = "stale-on-server",
                        refreshToken = "refresh-v1",
                        accessExpiresAtEpochSec = nowSec + 500L, // client thinks valid -> sends directly -> server returns 401
                        refreshExpiresAtEpochSec = nowSec + 10_000L,
                        user = AuthUser("user-1", "Aarav", "aarav@example.com", "2026-11-30T06:00:00Z"),
                    ),
                )
            }
            val configStore = SpeechBackendConfigStore().apply {
                updateBaseUrl(server.url("/").toString()).getOrThrow()
            }
            val authRepo = AuthRepository(
                sessionStore = store,
                authGateway = RetrofitAuthGateway(),
                configStore = configStore,
                epochSecondsClock = { nowSec },
            )
            val speechGateway = RetrofitSpeechBackendGateway(
                accessTokenProvider = { forceRefresh ->
                    authRepo.getValidAccessTokenOrRefresh(forceRefresh = forceRefresh)
                },
                onUnauthorizedSession = {
                    authRepo.onUnauthorizedSessionInvalidated()
                },
            )

            val uploadWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)

            // 1. Speech returns 401 -> gateway triggers refresh -> refresh returns 401 revoked -> session cleared!
            server.enqueue(
                MockResponse().setResponseCode(401).setBody("""{"error_code":"TOKEN_EXPIRED","message":"Expired"}"""),
            )
            server.enqueue(
                MockResponse().setResponseCode(401).setBody("""{"error_code":"REFRESH_TOKEN_REVOKED","message":"Revoked"}"""),
            )

            val denied = speechGateway.processSpeech(configStore.config.value, "s-revoked", uploadWav)
            assertTrue(denied is SpeechBackendCallResult.Failure)
            assertEquals(401, (denied as SpeechBackendCallResult.Failure).httpStatus)
            assertNull(store.readSession())
            assertTrue(authRepo.authState.value is AuthSessionState.Unauthenticated)
        }

    @Test
    fun `concurrent requests trigger single-flight refresh and 401 retry happens at most once`() = runTest {
        val nowSec = 1_000L
        val refreshCalls = AtomicInteger(0)
        val speechCalls = AtomicInteger(0)
        val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        val ttsB64 = Base64.getEncoder().encodeToString(ttsWav)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/auth/refresh" -> {
                        val n = refreshCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody(
                            authJson("acc-rot-$n", "ref-rot-$n", nowSec + 900L, nowSec + 20_000L),
                        )
                    }
                    "/api/v1/speech/process" -> {
                        val count = speechCalls.incrementAndGet()
                        val auth = request.getHeader("Authorization")
                        if (auth == "Bearer acc-rot-1") {
                            MockResponse().setResponseCode(200).setBody(
                                """
                                {
                                  "reply_session_id": "s-$count",
                                  "status": "AI_BRIDGED_READY_FOR_WISPR",
                                  "audio_metadata": {
                                    "reply_session_id": "s-$count",
                                    "mime_type": "audio/wav",
                                    "total_byte_size": 16044,
                                    "pcm_byte_size": 16000,
                                    "sample_rate_hz": 16000,
                                    "channel_count": 1,
                                    "bits_per_sample": 16,
                                    "duration_millis": 500
                                  },
                                  "transcription": {
                                    "transcript": "ok",
                                    "language_code": "en-US",
                                    "confidence": null,
                                    "provider": "gemini_speech_to_text",
                                    "is_intermediate_verbatim": true
                                  },
                                  "tts_audio": {
                                    "audio_base64": "$ttsB64",
                                    "audio_format": "LINEAR16_WAV",
                                    "mime_type": "audio/wav",
                                    "sample_rate_hz": 16000,
                                    "byte_size": ${ttsWav.size},
                                    "language_code": "en-US",
                                    "voice_name": "Kore",
                                    "speaking_rate": 1.0,
                                    "provider": "gemini_text_to_speech"
                                  },
                                  "next_stage": "WISPR_FLOW_PHASE_E"
                                }
                                """.trimIndent(),
                            )
                        } else {
                            MockResponse().setResponseCode(401)
                                .setBody("""{"error_code":"TOKEN_EXPIRED","message":"Expired"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val store = InMemoryAuthSessionStore().apply {
            saveSession(
                PersistedAuthSession(
                    accessToken = "acc-initial-stale",
                    refreshToken = "ref-0",
                    accessExpiresAtEpochSec = nowSec + 500L,
                    refreshExpiresAtEpochSec = nowSec + 10_000L,
                    user = AuthUser("user-1", "Aarav", "aarav@example.com", "2026-11-30T06:00:00Z"),
                ),
            )
        }
        val configStore = SpeechBackendConfigStore().apply {
            updateBaseUrl(server.url("/").toString()).getOrThrow()
        }
        val authRepo = AuthRepository(
            sessionStore = store,
            authGateway = RetrofitAuthGateway(),
            configStore = configStore,
            epochSecondsClock = { nowSec },
        )
        val gateway = RetrofitSpeechBackendGateway(
            accessTokenProvider = { forceRefresh -> authRepo.getValidAccessTokenOrRefresh(forceRefresh) },
            onUnauthorizedSession = { authRepo.onUnauthorizedSessionInvalidated() },
            failedTokenAwareProvider = { forceRefresh, failedToken ->
                authRepo.getValidAccessTokenOrRefresh(forceRefresh, failedToken)
            },
        )
        val uploadWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)

        // Two concurrent calls both initially send acc-initial-stale -> both get 401 -> only ONE refresh runs!
        val results = listOf(
            async { gateway.processSpeech(configStore.config.value, "s-a", uploadWav) },
            async { gateway.processSpeech(configStore.config.value, "s-b", uploadWav) },
        ).awaitAll()

        assertTrue(results.all { it is SpeechBackendCallResult.Success })
        assertEquals(1, refreshCalls.get())
        assertEquals("acc-rot-1", store.readSession()?.accessToken)
        assertEquals("ref-rot-1", store.readSession()?.refreshToken)

        // Verify double-401 stops after at most 1 retry and clears session
        refreshCalls.set(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.path) {
                    "/api/v1/auth/refresh" -> {
                        refreshCalls.incrementAndGet()
                        MockResponse().setResponseCode(200)
                            .setBody(authJson("still-rejected", "ref-rot-2", nowSec + 900L, nowSec + 20_000L))
                    }
                    "/api/v1/speech/process" -> MockResponse().setResponseCode(401)
                        .setBody("""{"error_code":"INVALID_ACCESS_TOKEN","message":"Invalid"}""")
                    else -> MockResponse().setResponseCode(404)
                }
        }
        val doubleDenied = gateway.processSpeech(configStore.config.value, "s-loop", uploadWav)
        assertTrue(doubleDenied is SpeechBackendCallResult.Failure)
        assertEquals(401, (doubleDenied as SpeechBackendCallResult.Failure).httpStatus)
        assertEquals(1, refreshCalls.get())
        assertNull(store.readSession())
    }

    @Test
    fun `network outage during restore or 401 refresh preserves valid credentials and keeps auth resilient`() =
        runTest {
            val nowSec = 1_000L
            val initialSession = PersistedAuthSession(
                accessToken = "acc-valid",
                refreshToken = "ref-valid",
                accessExpiresAtEpochSec = nowSec + 500L,
                refreshExpiresAtEpochSec = nowSec + 10_000L,
                user = AuthUser("user-1", "Aarav", "aarav@example.com", "2026-11-30T06:00:00Z"),
            )
            val store = InMemoryAuthSessionStore().apply { saveSession(initialSession) }
            val configStore = SpeechBackendConfigStore().apply {
                updateBaseUrl(server.url("/").toString()).getOrThrow()
            }
            val authRepo = AuthRepository(
                sessionStore = store,
                authGateway = RetrofitAuthGateway(),
                configStore = configStore,
                epochSecondsClock = { nowSec },
            )

            // 1. Network disconnect during /auth/me on restore keeps stored credentials intact
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            val restored = authRepo.restoreSession()
            assertTrue(restored is AuthSessionState.Unauthenticated)
            assertTrue((restored as AuthSessionState.Unauthenticated).canRetryRestore)
            assertNotNull(store.readSession())
            assertEquals("ref-valid", store.readSession()?.refreshToken)

            // 2. Speech call receives 401, refresh hits network failure -> MUST NOT erase valid credentials!
            val gateway = RetrofitSpeechBackendGateway(
                failedTokenAwareProvider = { force, failed ->
                    authRepo.getValidAccessTokenOrRefresh(force, failed)
                },
                onUnauthorizedSession = { authRepo.onUnauthorizedSessionInvalidated() },
            )
            server.enqueue(
                MockResponse().setResponseCode(401).setBody("""{"error_code":"TOKEN_EXPIRED","message":"Expired"}"""),
            )
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            val wav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
            val speechOnOutage = gateway.processSpeech(configStore.config.value, "s-net", wav)
            assertTrue(speechOnOutage is SpeechBackendCallResult.ServiceUnavailable)
            assertNotNull(store.readSession())
            assertEquals("ref-valid", store.readSession()?.refreshToken)

            // 3. verifyCurrentUserProfile 401 -> refresh network failure -> MUST NOT erase credentials
            server.enqueue(
                MockResponse().setResponseCode(401).setBody("""{"error_code":"TOKEN_EXPIRED","message":"Expired"}"""),
            )
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            val meOnOutage = authRepo.verifyCurrentUserProfile()
            assertTrue(meOnOutage is AuthCallResult.Failure)
            assertEquals("BACKEND_UNAVAILABLE", (meOnOutage as AuthCallResult.Failure).errorCode)
            assertNotNull(store.readSession())
        }

    @Test
    fun `fetchUserReplySessions parses backend list and account switch isolates local user state`() = runTest {
        val nowSec = 1_000L
        val store = InMemoryAuthSessionStore()
        val configStore = SpeechBackendConfigStore().apply {
            updateBaseUrl(server.url("/").toString()).getOrThrow()
        }
        val switchEvents = mutableListOf<Pair<String, String>>()
        val authRepo = AuthRepository(
            sessionStore = store,
            authGateway = RetrofitAuthGateway(),
            configStore = configStore,
            epochSecondsClock = { nowSec },
            onAccountSwitched = { prev, next -> switchEvents.add(prev to next) },
        )

        // Login User 1 and fetch /api/v1/auth/sessions
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(authJson("acc-u1", "ref-u1", nowSec + 900L, nowSec + 20_000L, email = "u1@example.com")),
        )
        assertTrue(authRepo.login("u1@example.com", "Password123!") is AuthCallResult.Success)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {
                    "reply_session_id": "sess-1",
                    "status": "AI_BRIDGED_READY_FOR_WISPR",
                    "created_at": "2026-11-30T06:00:00Z",
                    "updated_at": "2026-11-30T06:00:02Z"
                  }
                ]
                """.trimIndent(),
            ),
        )
        val sessionsRes = authRepo.fetchUserReplySessions()
        assertTrue(sessionsRes is AuthCallResult.Success)
        val list = (sessionsRes as AuthCallResult.Success).value
        assertEquals(1, list.size)
        assertEquals("sess-1", list[0].replySessionId)

        // Same-user logout -> login does NOT trigger account switch callback
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"logged_out":true}"""))
        authRepo.logout()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(authJson("acc-u1-b", "ref-u1-b", nowSec + 900L, nowSec + 20_000L, email = "u1@example.com")),
        )
        authRepo.login("u1@example.com", "Password123!")
        assertTrue(switchEvents.isEmpty())

        // Different-user login DOES trigger account switch callback for local state isolation
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"logged_out":true}"""))
        authRepo.logout()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "access_token": "acc-u2",
                  "refresh_token": "ref-u2",
                  "token_type": "Bearer",
                  "access_expires_at_epoch_sec": ${nowSec + 900L},
                  "refresh_expires_at_epoch_sec": ${nowSec + 20_000L},
                  "user": {
                    "id": "user-2",
                    "display_name": "Meera",
                    "email": "u2@example.com",
                    "created_at": "2026-11-30T06:10:00Z"
                  }
                }
                """.trimIndent(),
            ),
        )
        assertTrue(authRepo.login("u2@example.com", "Password123!") is AuthCallResult.Success)
        assertEquals(listOf("user-1" to "user-2"), switchEvents)
    }
}
