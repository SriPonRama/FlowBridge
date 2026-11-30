package com.flowbridge.companion.orchestration

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.flowbridge.companion.audio.AndroidTtsPlaybackBridge
import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.PrivateCacheTtsBridgeStorage
import com.flowbridge.companion.audio.StoredAudioRecord
import com.flowbridge.companion.audio.TtsMediaEngine
import com.flowbridge.companion.audio.TtsPlaybackState
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.companion.network.RetrofitSpeechBackendGateway
import com.flowbridge.companion.network.SpeechBackendConfigStore
import com.flowbridge.companion.reply.PhoneAudioTransferCoordinator
import com.flowbridge.companion.reply.RemoteInputSender
import com.flowbridge.companion.reply.ReplyEditorCoordinator
import com.flowbridge.companion.reply.SpeechBridgeStage
import com.flowbridge.companion.reply.SpeechProcessingCoordinator
import com.flowbridge.companion.reply.WhatsAppReplyCoordinator
import com.flowbridge.companion.ui.screens.ReplyEditorSessionStore
import com.flowbridge.companion.wispr.WisprAcousticBridge
import com.flowbridge.companion.wispr.WisprAcousticBridgeState
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.ProcessingStatusPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.StartReplyRequest
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

class FlowBridgeSessionOrchestratorTest {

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

    private class FakeEngine : TtsMediaEngine {
        var callbacks: TtsMediaEngine.Callbacks? = null
        var startCount = 0
        var stopCount = 0

        override fun startFile(filePath: String, callbacks: TtsMediaEngine.Callbacks): Result<Long> {
            startCount++
            this.callbacks = callbacks
            return Result.success(1_200L)
        }

        override fun pause(): Result<Unit> = Result.success(Unit)
        override fun resume(): Result<Unit> = Result.success(Unit)
        override fun stopAndRelease() {
            stopCount++
            callbacks = null
        }

        override fun currentPositionMillis(): Long = 300L
    }

    private class FakeWatchAudioStorage(private val dir: File) : AudioStorageManager {
        private val map = mutableMapOf<String, StoredAudioRecord>()

        override fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit> =
            Result.success(Unit)

        override fun storeValidatedAudio(
            payload: AudioReadyPayload,
            wavBytes: ByteArray,
            nowMillis: Long,
        ): Result<StoredAudioRecord> {
            val file = File(dir, "${payload.replySessionId}.wav")
            FileOutputStream(file).use { it.write(wavBytes) }
            val rec = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = file.absolutePath,
                byteSize = file.length(),
                durationMillis = 500L,
                storedAtMillis = nowMillis,
            )
            map[payload.replySessionId] = rec
            return Result.success(rec)
        }

        override fun getStoredAudio(replySessionId: String): StoredAudioRecord? {
            val rec = map[replySessionId] ?: return null
            return if (File(rec.filePath).exists()) rec else null
        }

        override fun deleteAudioForSession(replySessionId: String): Boolean {
            map.remove(replySessionId)
            val file = File(dir, "${replySessionId}.wav")
            return if (file.exists()) file.delete() else false
        }

        override fun clearAllAudio() {
            map.clear()
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun validResponseJson(sessionId: String, ttsWav: ByteArray, transcript: String): String {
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
                "confidence": 0.93,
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

    private fun addWhatsAppNotification(
        repo: InMemoryNotificationRepository,
        key: String,
        sender: String,
        preview: String,
    ) {
        repo.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = sender,
                messagePreview = preview,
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
    }

    @Test
    fun `full end-to-end voice session preserves Wispr draft across recreation, sends once, and cleans up`() =
        runTest {
            val repo = InMemoryNotificationRepository()
            val watchStorage = FakeWatchAudioStorage(tempFolder.newFolder("w1"))
            val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("t1"))
            val engine = FakeEngine()
            val draftStore = InMemoryDraftRecoveryStore()
            val configStore = SpeechBackendConfigStore().apply {
                updateBaseUrl(server.url("/").toString()).getOrThrow()
            }
            val watchStatuses = mutableListOf<ProcessingStatusPayload>()
            val sentReplies = mutableListOf<Pair<String, String>>()

            val transferCoordinator = PhoneAudioTransferCoordinator(repo, watchStorage)
            val replyCoordinator = WhatsAppReplyCoordinator(
                repository = repo,
                remoteInputSender = object : RemoteInputSender {
                    override fun sendReply(actionRecord: NotificationActionRecord, replyText: String): Result<Unit> {
                        sentReplies += actionRecord.notificationKey to replyText
                        return Result.success(Unit)
                    }
                },
                actionVerifier = { it.allowFreeFormInput },
            )
            val playbackBridge = AndroidTtsPlaybackBridge(
                ttsBridgeStorage = ttsStorage,
                sessionProvider = { repo.getReplySession(it) },
                mediaEngine = engine,
            )
            val speechCoordinator = SpeechProcessingCoordinator(
                repository = repo,
                audioStorageManager = watchStorage,
                ttsBridgeStorage = ttsStorage,
                configStore = configStore,
                backendGateway = RetrofitSpeechBackendGateway(),
                ttsPlaybackBridge = playbackBridge,
                scope = backgroundScope,
            )
            val wisprBridge = WisprAcousticBridge(
                ttsBridgeStorage = ttsStorage,
                playbackBridge = playbackBridge,
                sessionProvider = { repo.getReplySession(it) },
                scope = backgroundScope,
            )
            val editorCoordinator = ReplyEditorCoordinator(
                repository = repo,
                whatsAppReplyCoordinator = replyCoordinator,
                audioStorageManager = watchStorage,
                actionVerifier = { it.allowFreeFormInput },
                ttsBridgeStorage = ttsStorage,
                ttsPlaybackBridge = playbackBridge,
            )
            val orchestrator = FlowBridgeSessionOrchestrator(
                repository = repo,
                audioStorageManager = watchStorage,
                ttsBridgeStorage = ttsStorage,
                audioTransferCoordinator = transferCoordinator,
                speechProcessingCoordinator = speechCoordinator,
                ttsPlaybackBridge = playbackBridge,
                wisprAcousticBridge = wisprBridge,
                replyEditorCoordinator = editorCoordinator,
                draftRecoveryStore = draftStore,
                actionVerifier = { it.allowFreeFormInput },
                watchStatusNotifier = { watchStatuses += it },
                scope = backgroundScope,
            )

            // 1. WhatsApp notification captured on phone.
            addWhatsAppNotification(repo, "k-1", "Aarav", "Dinner at 8?")
            val created = replyCoordinator.startReplySession(
                StartReplyRequest("com.whatsapp:k-1", "k-1", 1_100L),
            ).getOrThrow()
            val sessionId = created.replySessionId

            assertEquals(
                WorkflowSessionStage.NOTIFICATION_RECEIVED,
                orchestrator.snapshotFor(sessionId)?.workflowStage,
            )

            // 2. Watch begins recording.
            orchestrator.onWatchRecordingStarted(
                RecordingStartedPayload(sessionId, "k-1", 1_200L),
            ).getOrThrow()
            assertEquals(WorkflowSessionStage.RECORDING, orchestrator.snapshotFor(sessionId)?.workflowStage)

            // 3. Watch sends WAV audio -> orchestrator stores it & calls FastAPI speech backend.
            val watchWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
            val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
            server.enqueue(MockResponse().setResponseCode(200).setBody(validResponseJson(sessionId, ttsWav, "sure eight sounds good")))

            val audioPayload = AudioReadyPayload(
                replySessionId = sessionId,
                assetDataPath = WearDataPaths.audioPathForSession(sessionId),
                notificationKey = "k-1",
                senderName = "Aarav",
                durationMillis = 500L,
                byteSize = watchWav.size.toLong(),
            )
            val transferResult = orchestrator.handleWatchAudioReady(
                payload = audioPayload,
                fetchAssetBytes = { Result.success(watchWav) },
                autoStartSpeechBackend = false,
            )
            assertTrue(transferResult.success)
            assertEquals(WorkflowSessionStage.AUDIO_RECEIVED, orchestrator.snapshotFor(sessionId)?.workflowStage)

            orchestrator.runSpeechProcessingAndNotifyWatch(sessionId)
            val afterBackend = orchestrator.snapshotFor(sessionId)!!
            assertEquals(WorkflowSessionStage.TTS_AUDIO_READY, afterBackend.workflowStage)
            assertEquals(ReplySessionStatus.AI_BRIDGING, afterBackend.sessionStatus)
            assertEquals("sure eight sounds good", afterBackend.intermediateTranscript)
            assertNotNull(afterBackend.ttsAudioRecord)
            assertEquals(2, watchStatuses.size)

            // 4. Experimental playback & focus interruption do not alter ReplySessionStatus or editor text.
            assertTrue(wisprBridge.startManualPlayback(sessionId).isSuccess)
            assertEquals(WorkflowSessionStage.EXPERIMENTAL_PLAYBACK, orchestrator.snapshotFor(sessionId)?.workflowStage)
            engine.callbacks!!.onAudioFocusLost(transientPause = true)
            assertEquals(TtsPlaybackState.PAUSED, playbackBridge.getSnapshot(sessionId)?.state)
            assertEquals(ReplySessionStatus.AI_BRIDGING, repo.getReplySession(sessionId)?.status)

            // 5. User dictates via Wispr Flow Bubble in Reply Editor; simulate Activity recreation.
            val editorStore1 = ReplyEditorSessionStore(repo, editorCoordinator, wisprBridge, draftStore)
            editorStore1.syncFromRepository()
            editorStore1.onTextFieldValueChange(TextFieldValue("Sure, 8 PM works great!", TextRange(24)))

            // Recreate store instance (simulates recreated UI/Activity host).
            val editorStore2 = ReplyEditorSessionStore(repo, editorCoordinator, wisprBridge, draftStore)
            editorStore2.selectSession(sessionId)
            assertEquals("Sure, 8 PM works great!", editorStore2.uiState.fieldValue.text)

            // 6. Explicit approval & send delivers via WhatsApp handle ONCE, stops playback, and cleans up.
            val sendResult = orchestrator.approveAndSendReply(
                replySessionId = sessionId,
                notificationKey = "k-1",
                replyText = editorStore2.uiState.fieldValue.text,
            )
            assertTrue(sendResult.success)
            assertEquals(listOf("k-1" to "Sure, 8 PM works great!"), sentReplies)
            assertEquals(ReplySessionStatus.SENT, repo.getReplySession(sessionId)?.status)
            assertEquals(WorkflowSessionStage.SENT, orchestrator.snapshotFor(sessionId)?.workflowStage)
            assertNull(watchStorage.getStoredAudio(sessionId))
            assertNull(ttsStorage.getTtsAudio(sessionId))
            assertNull(draftStore.getDraft(sessionId))

            // Duplicate send attempt must fail safely without calling RemoteInputSender again.
            val duplicateSend = orchestrator.approveAndSendReply(sessionId, "k-1", "Duplicate")
            assertFalse(duplicateSend.success)
            assertEquals(1, sentReplies.size)
        }

    @Test
    fun `prevents duplicate parallel audio transfer, enforces recoverable retry only, and handles notification invalidation and cancel`() =
        runTest {
            val repo = InMemoryNotificationRepository()
            val watchStorage = FakeWatchAudioStorage(tempFolder.newFolder("w2"))
            val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("t2"))
            val engine = FakeEngine()
            val draftStore = InMemoryDraftRecoveryStore()
            val configStore = SpeechBackendConfigStore().apply {
                updateBaseUrl(server.url("/").toString()).getOrThrow()
            }
            val watchStatuses = mutableListOf<ProcessingStatusPayload>()

            val transferCoordinator = PhoneAudioTransferCoordinator(repo, watchStorage)
            val replyCoordinator = WhatsAppReplyCoordinator(
                repository = repo,
                remoteInputSender = object : RemoteInputSender {
                    override fun sendReply(actionRecord: NotificationActionRecord, replyText: String) = Result.success(Unit)
                },
                actionVerifier = { it.allowFreeFormInput },
            )
            val playbackBridge = AndroidTtsPlaybackBridge(ttsStorage, { repo.getReplySession(it) }, engine)
            val speechCoordinator = SpeechProcessingCoordinator(
                repository = repo,
                audioStorageManager = watchStorage,
                ttsBridgeStorage = ttsStorage,
                configStore = configStore,
                backendGateway = RetrofitSpeechBackendGateway(),
                ttsPlaybackBridge = playbackBridge,
                scope = backgroundScope,
            )
            val wisprBridge = WisprAcousticBridge(ttsStorage, playbackBridge, { repo.getReplySession(it) }, scope = backgroundScope)
            val editorCoordinator = ReplyEditorCoordinator(
                repository = repo,
                whatsAppReplyCoordinator = replyCoordinator,
                audioStorageManager = watchStorage,
                actionVerifier = { it.allowFreeFormInput },
                ttsBridgeStorage = ttsStorage,
                ttsPlaybackBridge = playbackBridge,
            )
            val orchestrator = FlowBridgeSessionOrchestrator(
                repository = repo,
                audioStorageManager = watchStorage,
                ttsBridgeStorage = ttsStorage,
                audioTransferCoordinator = transferCoordinator,
                speechProcessingCoordinator = speechCoordinator,
                ttsPlaybackBridge = playbackBridge,
                wisprAcousticBridge = wisprBridge,
                replyEditorCoordinator = editorCoordinator,
                draftRecoveryStore = draftStore,
                actionVerifier = { it.allowFreeFormInput },
                watchStatusNotifier = { watchStatuses += it },
                scope = backgroundScope,
            )

            // Simultaneous notifications stay isolated.
            addWhatsAppNotification(repo, "k-a", "Maya", "Meeting moved")
            addWhatsAppNotification(repo, "k-b", "Karthik", "Lunch?")
            val sA = replyCoordinator.startReplySession(StartReplyRequest("com.whatsapp:k-a", "k-a", 1_000L)).getOrThrow().replySessionId
            val sB = replyCoordinator.startReplySession(StartReplyRequest("com.whatsapp:k-b", "k-b", 1_000L)).getOrThrow().replySessionId

            orchestrator.onWatchRecordingStarted(RecordingStartedPayload(sA, "k-a", 1_100L)).getOrThrow()
            orchestrator.onWatchRecordingStarted(RecordingStartedPayload(sB, "k-b", 1_100L)).getOrThrow()

            // Duplicate concurrent AUDIO_READY for sA must allow only 1 in-flight asset read.
            val gate = CompletableDeferred<Unit>()
            val watchWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
            val payloadA = AudioReadyPayload(sA, WearDataPaths.audioPathForSession(sA), notificationKey = "k-a", senderName = "Maya", durationMillis = 500L, byteSize = watchWav.size.toLong())

            val firstCall = async {
                orchestrator.handleWatchAudioReady(
                    payload = payloadA,
                    fetchAssetBytes = {
                        gate.await()
                        Result.success(watchWav)
                    },
                    autoStartSpeechBackend = false,
                )
            }
            val secondCall = async {
                orchestrator.handleWatchAudioReady(
                    payload = payloadA,
                    fetchAssetBytes = { Result.success(watchWav) },
                    autoStartSpeechBackend = false,
                )
            }
            // Release gate so first call proceeds once both started.
            kotlinx.coroutines.yield()
            gate.complete(Unit)
            assertTrue(firstCall.await().success)
            assertFalse(secondCall.await().success)

            // Recoverable 503 allows retry; after 200 succeeds, retry is disallowed!
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error_code":"INTEGRATION_NOT_CONFIGURED","message":"Missing creds"}"""))
            val failedState = orchestrator.runSpeechProcessingAndNotifyWatch(sA)
            assertEquals(SpeechBridgeStage.SERVICE_UNAVAILABLE, failedState.stage)
            assertTrue(orchestrator.snapshotFor(sA)!!.canRetrySpeechBackend)

            val ttsWav = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
            server.enqueue(MockResponse().setResponseCode(200).setBody(validResponseJson(sA, ttsWav, "joining soon")))
            val retried = orchestrator.retryRecoverableSpeech(sA)
            assertEquals(SpeechBridgeStage.PREPARING_AUDIO_BRIDGE, retried.stage)
            assertFalse(orchestrator.snapshotFor(sA)!!.canRetrySpeechBackend)

            // Notification dismissal invalidates sA, stops active playback, notifies watch, and preserves sB untouched!
            orchestrator.onDraftChanged(sA, "Partial Wispr text")
            assertTrue(wisprBridge.startManualPlayback(sA).isSuccess)
            orchestrator.onWhatsAppNotificationRemoved("k-a")
            assertEquals(WorkflowSessionStage.NOTIFICATION_UNAVAILABLE, orchestrator.snapshotFor(sA)?.workflowStage)
            assertFalse(playbackBridge.isSessionPlaying(sA))
            assertNull(ttsStorage.getTtsAudio(sA))
            assertFalse(orchestrator.approveAndSendReply(sA, "k-a", "Partial Wispr text").success)
            assertEquals(WorkflowSessionStage.RECORDING, orchestrator.snapshotFor(sB)?.workflowStage)

            // Cancelling sB cleans draft, marks CANCELLED, and notifies watch.
            orchestrator.onDraftChanged(sB, "Temp sB")
            orchestrator.cancelReplySession(sB, "Cancelled by watch test")
            assertEquals(WorkflowSessionStage.CANCELLED, orchestrator.snapshotFor(sB)?.workflowStage)
            assertNull(draftStore.getDraft(sB))
            assertTrue(watchStatuses.any { it.replySessionId == sB && it.status == ReplySessionStatus.CANCELLED })
            assertEquals(WisprAcousticBridgeState.STATUS_UNAVAILABLE, wisprBridge.refreshSessionAvailability(sB).experimentStatusLabel)
        }
}
