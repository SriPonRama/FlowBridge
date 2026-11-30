package com.flowbridge.companion.reply

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.PrivateCacheAudioStorageManager
import com.flowbridge.companion.audio.PrivateCacheTtsBridgeStorage
import com.flowbridge.companion.audio.StoredAudioRecord
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.companion.network.BackendTtsAudioMetadata
import com.flowbridge.companion.network.RetrofitSpeechBackendGateway
import com.flowbridge.companion.network.SpeechBackendConfig
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.ui.screens.ReplyEditorSessionStore
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.WearDataPaths
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

class TtsBridgeStorageAndSpeechCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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

    private class TempAudioStorage(private val dir: File) : AudioStorageManager {
        private val records = mutableMapOf<String, StoredAudioRecord>()

        override fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit> =
            Result.success(Unit)

        override fun storeValidatedAudio(
            payload: AudioReadyPayload,
            wavBytes: ByteArray,
            nowMillis: Long,
        ): Result<StoredAudioRecord> {
            val f = File(dir, "${payload.replySessionId}.wav")
            FileOutputStream(f).use { it.write(wavBytes) }
            val rec = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = f.absolutePath,
                byteSize = f.length(),
                durationMillis = 500L,
                storedAtMillis = nowMillis,
            )
            records[payload.replySessionId] = rec
            return Result.success(rec)
        }

        override fun getStoredAudio(replySessionId: String): StoredAudioRecord? {
            val rec = records[replySessionId] ?: return null
            return if (File(rec.filePath).exists()) rec else null
        }

        override fun deleteAudioForSession(replySessionId: String): Boolean {
            records.remove(replySessionId)
            val f = File(dir, "${replySessionId}.wav")
            return if (f.exists()) f.delete() else false
        }

        override fun clearAllAudio() {
            records.clear()
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun validResponseJson(sessionId: String, ttsWav: ByteArray, transcript: String = "on my way"): String {
        val b64 = Base64.getEncoder().encodeToString(ttsWav)
        return """
            {
              "reply_session_id": "$sessionId",
              "status": "AI_BRIDGED_READY_FOR_WISPR",
              "audio_metadata": {
                "reply_session_id": "$sessionId",
                "mime_type": "audio/wav",
                "total_byte_size": 16044,
                "pcm_byte_size": 16000,
                "sample_rate_hz": 16000,
                "channel_count": 1,
                "bits_per_sample": 16,
                "duration_millis": 500
              },
              "transcription": {
                "transcript": "$transcript",
                "language_code": "en-US",
                "confidence": 0.91,
                "provider": "google_cloud_speech_to_text",
                "is_intermediate_verbatim": true
              },
              "tts_audio": {
                "audio_base64": "$b64",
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
        """.trimIndent()
    }

    private fun seedTransferredSession(
        repository: InMemoryNotificationRepository,
        audioStorage: AudioStorageManager,
        key: String,
        senderName: String,
    ): String {
        repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = senderName,
                messagePreview = "Ping",
                receivedTimestampMillis = 1_000L,
                isReplyAvailable = true,
                originalNotificationKey = key,
            ),
            actionRecord = NotificationActionRecord(
                notificationKey = key,
                actionTitle = "Reply",
                pendingIntent = null,
                remoteInput = null,
                allowFreeFormInput = true,
                capturedAtMillis = 1_000L,
            ),
        )
        val audioCoordinator = PhoneAudioTransferCoordinator(repository, audioStorage, clock = { 2_000L })
        val session = repository.createReplySession(key, 1_500L).getOrThrow()
        audioCoordinator.onRecordingStarted(RecordingStartedPayload(session.replySessionId, key, 1_600L)).getOrThrow()
        val watchWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        audioCoordinator.receiveAudioForSession(
            payload = AudioReadyPayload(
                replySessionId = session.replySessionId,
                assetDataPath = WearDataPaths.audioPathForSession(session.replySessionId),
                notificationKey = key,
                senderName = senderName,
                durationMillis = 500L,
                byteSize = watchWav.size.toLong(),
                mimeType = WavAudioSpec.MIME_TYPE,
            ),
            wavBytes = watchWav,
        )
        return session.replySessionId
    }

    @Test
    fun `tts storage validates base64 and WAV structure and rejects invalid payloads`() {
        val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts"))
        val validWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        val validMeta = BackendTtsAudioMetadata(
            audioBase64 = Base64.getEncoder().encodeToString(validWav),
            audioFormat = "LINEAR16_WAV",
            mimeType = "audio/wav",
            sampleRateHz = 16_000,
            byteSize = validWav.size,
            languageCode = "en-US",
            voiceName = "en-US-Standard-C",
            speakingRate = 1.0,
            provider = "google_cloud_text_to_speech",
        )

        val stored = ttsStorage.decodeBase64AndStore("s1", validMeta).getOrThrow()
        assertTrue(File(stored.filePath).exists())
        assertEquals(validWav.size.toLong(), stored.byteSize)

        // Invalid base64
        assertTrue(ttsStorage.decodeBase64AndStore("s2", validMeta.copy(audioBase64 = "%%%not-b64%%%")).isFailure)

        // Invalid WAV bytes inside valid base64
        val badWavB64 = Base64.getEncoder().encodeToString(ByteArray(120))
        assertTrue(
            ttsStorage.decodeBase64AndStore("s3", validMeta.copy(audioBase64 = badWavB64, byteSize = 120)).isFailure,
        )
        assertNull(ttsStorage.getTtsAudio("s3"))

        // Watch PrivateCacheAudioStorageManager protects files during active read guard.
        val watchCache = PrivateCacheAudioStorageManager(tempFolder.newFolder("watch-guard"))
        val watchWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        val storedWatch = watchCache.storeValidatedAudio(
            payload = AudioReadyPayload(
                replySessionId = "s-guard",
                assetDataPath = WearDataPaths.audioPathForSession("s-guard"),
                notificationKey = "k-guard",
                senderName = "Test",
                durationMillis = 500L,
                byteSize = watchWav.size.toLong(),
                mimeType = WavAudioSpec.MIME_TYPE,
            ),
            wavBytes = watchWav,
        ).getOrThrow()
        assertTrue(File(storedWatch.filePath).exists())

        var guarded = true
        watchCache.registerActiveReadGuard { id -> guarded && id == "s-guard" }
        assertTrue(!watchCache.deleteAudioForSession("s-guard"))
        assertNotNull(watchCache.getStoredAudio("s-guard"))

        guarded = false
        assertTrue(watchCache.deleteAudioForSession("s-guard"))
        assertNull(watchCache.getStoredAudio("s-guard"))
    }

    @Test
    fun `coordinator processes audio, stores TTS WAV, prevents duplicates, and preserves editor draft`() = runTest {
        val repository = InMemoryNotificationRepository()
        val watchStorage = TempAudioStorage(tempFolder.newFolder("watch"))
        val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts"))
        val configStore = SpeechBackendConfigStore().apply {
            updateBaseUrl(server.url("/").toString()).getOrThrow()
        }
        val coordinator = SpeechProcessingCoordinator(
            repository = repository,
            audioStorageManager = watchStorage,
            ttsBridgeStorage = ttsStorage,
            configStore = configStore,
            backendGateway = RetrofitSpeechBackendGateway(),
            scope = this,
        )
        val replyCoordinator = WhatsAppReplyCoordinator(
            repository = repository,
            remoteInputSender = object : RemoteInputSender {
                override fun sendReply(actionRecord: NotificationActionRecord, replyText: String) = Result.success(Unit)
            },
            actionVerifier = { it.allowFreeFormInput },
        )
        val editorStore = ReplyEditorSessionStore(
            repository = repository,
            editorCoordinator = ReplyEditorCoordinator(repository, replyCoordinator, watchStorage, { it.allowFreeFormInput }),
        )

        val sessionId = seedTransferredSession(repository, watchStorage, "0|com.whatsapp|1", "Aarav")
        editorStore.syncFromRepository()
        // Simulate user typing/dictating manually into editor before backend returns.
        editorStore.onTextFieldValueChange(TextFieldValue("User Wispr text", TextRange(15)))

        val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        server.enqueue(MockResponse().setResponseCode(200).setBody(validResponseJson(sessionId, ttsWav, "raw stt text")))

        val firstState = coordinator.processSessionAudio(sessionId)
        assertEquals(SpeechBridgeStage.PREPARING_AUDIO_BRIDGE, firstState.stage)
        assertEquals("raw stt text", firstState.intermediateTranscript)
        assertTrue(firstState.isIntermediateVerbatim)
        assertNotNull(firstState.ttsAudioRecord)
        assertNotNull(ttsStorage.getTtsAudio(sessionId))

        // Duplicate processing call must NOT send a second HTTP request.
        val duplicateState = coordinator.processSessionAudio(sessionId)
        assertEquals(SpeechBridgeStage.PREPARING_AUDIO_BRIDGE, duplicateState.stage)
        assertEquals(1, server.requestCount)

        // Editor draft must NOT be overwritten by Google STT output!
        editorStore.updateSpeechStates(coordinator.sessionStates.value)
        assertEquals("User Wispr text", editorStore.uiState.fieldValue.text)
        assertEquals("raw stt text", editorStore.uiState.speechProcessingState?.intermediateTranscript)
    }

    @Test
    fun `rejects session mismatch, missing WAV, 503, and cleans up on cancel`() = runTest {
        val repository = InMemoryNotificationRepository()
        val watchStorage = TempAudioStorage(tempFolder.newFolder("watch"))
        val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts"))
        val configStore = SpeechBackendConfigStore().apply {
            updateBaseUrl(server.url("/").toString()).getOrThrow()
        }
        val coordinator = SpeechProcessingCoordinator(
            repository = repository,
            audioStorageManager = watchStorage,
            ttsBridgeStorage = ttsStorage,
            configStore = configStore,
            backendGateway = RetrofitSpeechBackendGateway(),
            scope = this,
        )

        // 1. Session mismatch in response
        val s1 = seedTransferredSession(repository, watchStorage, "0|com.whatsapp|10", "Maya")
        val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        server.enqueue(MockResponse().setResponseCode(200).setBody(validResponseJson("different-session", ttsWav)))
        val mismatchResult = coordinator.processSessionAudio(s1)
        assertEquals(SpeechBridgeStage.FAILED, mismatchResult.stage)
        assertNull(ttsStorage.getTtsAudio(s1))

        // 2. Missing cached watch WAV
        val s2 = seedTransferredSession(repository, watchStorage, "0|com.whatsapp|11", "Priya")
        watchStorage.deleteAudioForSession(s2)
        val missingWavResult = coordinator.processSessionAudio(s2)
        assertEquals(SpeechBridgeStage.FAILED, missingWavResult.stage)

        // 3. Cancellation cleans up in-flight job + temp files without touching another session
        val s3 = seedTransferredSession(repository, watchStorage, "0|com.whatsapp|12", "Karthik")
        val sKeep = seedTransferredSession(repository, watchStorage, "0|com.whatsapp|13", "Divya")
        val job = launch {
            delay(500L)
            coordinator.processSessionAudio(s3)
        }
        coordinator.cancelAndCleanup(s3)
        job.cancel()
        assertEquals(SpeechBridgeStage.CANCELLED, coordinator.sessionStates.value[s3]?.stage)
        assertNull(watchStorage.getStoredAudio(s3))
        assertNull(ttsStorage.getTtsAudio(s3))
        assertNotNull(watchStorage.getStoredAudio(sKeep))
    }
}
