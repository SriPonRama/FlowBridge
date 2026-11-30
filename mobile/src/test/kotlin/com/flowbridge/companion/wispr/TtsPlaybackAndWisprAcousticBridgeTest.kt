package com.flowbridge.companion.wispr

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
import com.flowbridge.companion.network.BackendTtsAudioMetadata
import com.flowbridge.companion.reply.PhoneAudioTransferCoordinator
import com.flowbridge.companion.reply.RemoteInputSender
import com.flowbridge.companion.reply.ReplyEditorCoordinator
import com.flowbridge.companion.reply.WhatsAppReplyCoordinator
import com.flowbridge.companion.ui.screens.ReplyEditorSessionStore
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.session.ReplySessionEvent
import com.flowbridge.shared.session.ReplySessionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

class TtsPlaybackAndWisprAcousticBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeTtsMediaEngine : TtsMediaEngine {
        var nextStartResult: Result<Long>? = null
        var nextPauseResult: Result<Unit> = Result.success(Unit)
        var nextResumeResult: Result<Unit> = Result.success(Unit)
        var simulatedPositionMs: Long = 250L

        var startCalls = 0
        var pauseCalls = 0
        var resumeCalls = 0
        var stopAndReleaseCalls = 0
        var lastStartedPath: String? = null
        var activeCallbacks: TtsMediaEngine.Callbacks? = null
        var isPlayingNow = false

        override fun startFile(filePath: String, callbacks: TtsMediaEngine.Callbacks): Result<Long> {
            startCalls++
            lastStartedPath = filePath
            val forced = nextStartResult
            if (forced != null) {
                nextStartResult = null
                if (forced.isFailure) return forced
            }
            activeCallbacks = callbacks
            isPlayingNow = true
            return forced ?: Result.success(1_000L)
        }

        override fun pause(): Result<Unit> {
            pauseCalls++
            if (nextPauseResult.isFailure) return nextPauseResult
            isPlayingNow = false
            return Result.success(Unit)
        }

        override fun resume(): Result<Unit> {
            resumeCalls++
            if (nextResumeResult.isFailure) return nextResumeResult
            isPlayingNow = true
            return Result.success(Unit)
        }

        override fun stopAndRelease() {
            stopAndReleaseCalls++
            isPlayingNow = false
            activeCallbacks = null
        }

        override fun currentPositionMillis(): Long = simulatedPositionMs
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
            val record = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = file.absolutePath,
                byteSize = file.length(),
                durationMillis = 500L,
                storedAtMillis = nowMillis,
            )
            map[payload.replySessionId] = record
            return Result.success(record)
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

    private fun seedSessionWithTts(
        repository: InMemoryNotificationRepository,
        watchStorage: AudioStorageManager,
        ttsStorage: PrivateCacheTtsBridgeStorage,
        key: String,
        senderName: String,
        ttsDurationBytes: Int = 16_000,
    ): String {
        repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = senderName,
                messagePreview = "Ping from $senderName",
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
        val audioCoordinator = PhoneAudioTransferCoordinator(repository, watchStorage, clock = { 2_000L })
        val session = repository.createReplySession(key, 1_500L).getOrThrow()
        audioCoordinator.onRecordingStarted(RecordingStartedPayload(session.replySessionId, key, 1_600L)).getOrThrow()
        val watchWav = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        val transferResult = audioCoordinator.receiveAudioForSession(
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
        assertTrue(transferResult.success)

        val ttsWav = WavHeaderCodec.buildHeader(ttsDurationBytes.toLong()) + ByteArray(ttsDurationBytes)
        ttsStorage.decodeBase64AndStore(
            replySessionId = session.replySessionId,
            ttsAudio = BackendTtsAudioMetadata(
                audioBase64 = Base64.getEncoder().encodeToString(ttsWav),
                audioFormat = "LINEAR16_WAV",
                mimeType = "audio/wav",
                sampleRateHz = 16_000,
                byteSize = ttsWav.size,
                languageCode = "en-US",
                voiceName = "en-US-Standard-C",
                speakingRate = 1.0,
                provider = "google_cloud_text_to_speech",
            ),
            nowMillis = 3_000L,
        ).getOrThrow()

        return session.replySessionId
    }

    @Test
    fun `validates WAV before playback and enforces READY PLAYING PAUSED COMPLETED lifecycle without mutating ReplySession`() =
        runTest {
            val repository = InMemoryNotificationRepository()
            val watchStorage = FakeWatchAudioStorage(tempFolder.newFolder("watch1"))
            val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts1"))
            val engine = FakeTtsMediaEngine()
            val playbackBridge = AndroidTtsPlaybackBridge(
                ttsBridgeStorage = ttsStorage,
                sessionProvider = { repository.getReplySession(it) },
                mediaEngine = engine,
                clock = { 10_000L },
            )
            val wisprBridge = WisprAcousticBridge(
                ttsBridgeStorage = ttsStorage,
                playbackBridge = playbackBridge,
                sessionProvider = { repository.getReplySession(it) },
                scope = backgroundScope,
            )

            val sessionId = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|1", "Aarav")

            // Preparing audio must stay READY and NEVER auto-play.
            val prepared = playbackBridge.prepareSession(sessionId).getOrThrow()
            assertEquals(TtsPlaybackState.READY, prepared.state)
            assertEquals(0, engine.startCalls)
            val initialBridgeState = wisprBridge.refreshSessionAvailability(sessionId)
            assertTrue(initialBridgeState.isTtsAudioAvailable)
            assertEquals(TtsPlaybackState.READY, initialBridgeState.playbackState)
            assertTrue(initialBridgeState.canPlay)
            assertFalse(initialBridgeState.canPause)

            // Play requires explicit user action; session status must NOT enter WISPR_PROCESSING.
            val started = wisprBridge.startManualPlayback(sessionId).getOrThrow()
            assertEquals(TtsPlaybackState.PLAYING, started.state)
            assertEquals(1, engine.startCalls)
            assertTrue(playbackBridge.isSessionPlaying(sessionId))
            assertEquals(ReplySessionStatus.TRANSFERRING, repository.getReplySession(sessionId)?.status)

            // Duplicate play while PLAYING is blocked.
            assertTrue(wisprBridge.startManualPlayback(sessionId).isFailure)
            assertEquals(1, engine.startCalls)

            // Cannot delete cached WAV while actively playing.
            assertFalse(ttsStorage.deleteTtsAudioForSession(sessionId))
            assertNotNull(ttsStorage.getTtsAudio(sessionId))

            // Pause and resume.
            val paused = wisprBridge.pauseManualPlayback(sessionId).getOrThrow()
            assertEquals(TtsPlaybackState.PAUSED, paused.state)
            assertEquals(1, engine.pauseCalls)
            assertTrue(wisprBridge.getStateForSession(sessionId).canResume)

            val resumed = wisprBridge.resumeManualPlayback(sessionId).getOrThrow()
            assertEquals(TtsPlaybackState.PLAYING, resumed.state)
            assertEquals(1, engine.resumeCalls)

            // Completion reports "TTS playback completed" — NEVER "Wispr processing completed",
            // and never auto-moves ReplySession to AWAITING_APPROVAL.
            engine.activeCallbacks!!.onCompleted()
            val completedSnapshot = playbackBridge.getSnapshot(sessionId)!!
            assertEquals(TtsPlaybackState.COMPLETED, completedSnapshot.state)
            val completedBridgeState = wisprBridge.refreshSessionAvailability(sessionId)
            assertEquals("TTS playback completed", completedBridgeState.experimentStatusLabel)
            assertFalse(completedBridgeState.experimentStatusLabel.contains("Wispr processing completed"))
            assertEquals(ReplySessionStatus.TRANSFERRING, repository.getReplySession(sessionId)?.status)

            // Stop and replay after completion works, then explicit stop resets back to READY.
            assertTrue(wisprBridge.startManualPlayback(sessionId).isSuccess)
            val stopped = wisprBridge.stopManualPlayback(sessionId).getOrThrow()
            assertEquals(TtsPlaybackState.READY, stopped.state)
            assertEquals(2, engine.stopAndReleaseCalls)
        }

    @Test
    fun `rejects missing corrupted or mismatched session audio and handles playback failure and background pause`() =
        runTest {
            val repository = InMemoryNotificationRepository()
            val watchStorage = FakeWatchAudioStorage(tempFolder.newFolder("watch2"))
            val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts2"))
            val engine = FakeTtsMediaEngine()
            val playbackBridge = AndroidTtsPlaybackBridge(
                ttsBridgeStorage = ttsStorage,
                sessionProvider = { repository.getReplySession(it) },
                mediaEngine = engine,
                clock = { 12_000L },
            )
            val wisprBridge = WisprAcousticBridge(
                ttsBridgeStorage = ttsStorage,
                playbackBridge = playbackBridge,
                sessionProvider = { repository.getReplySession(it) },
                scope = backgroundScope,
            )

            // Missing TTS session fails cleanly.
            assertTrue(playbackBridge.prepareSession("unknown-session").isFailure)
            assertTrue(wisprBridge.startManualPlayback("unknown-session").isFailure)

            // Corrupted WAV file on disk is rejected before MediaPlayer starts.
            val sCorrupt = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|2", "Maya")
            val corruptPath = ttsStorage.getTtsAudio(sCorrupt)!!.filePath
            FileOutputStream(File(corruptPath)).use { it.write(ByteArray(16_044)) } // keeps byteSize, corrupts RIFF header
            val corruptPlay = wisprBridge.startManualPlayback(sCorrupt)
            assertTrue(corruptPlay.isFailure)
            assertEquals(TtsPlaybackState.FAILED, playbackBridge.getSnapshot(sCorrupt)?.state)
            assertEquals(0, engine.startCalls)

            // Engine failure at start and async MediaPlayer error report FAILED cleanly.
            val sValid = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|3", "Priya")
            engine.nextStartResult = Result.failure(IllegalStateException("Audio focus denied"))
            assertTrue(wisprBridge.startManualPlayback(sValid).isFailure)
            assertEquals(TtsPlaybackState.FAILED, playbackBridge.getSnapshot(sValid)?.state)

            assertTrue(wisprBridge.startManualPlayback(sValid).isSuccess)
            // App backgrounding pauses active playback cleanly.
            wisprBridge.onAppBackgrounded()
            assertEquals(TtsPlaybackState.PAUSED, playbackBridge.getSnapshot(sValid)?.state)

            // Transient audio focus loss pauses active playback; async MediaPlayer error marks FAILED.
            assertTrue(wisprBridge.resumeManualPlayback(sValid).isSuccess)
            engine.activeCallbacks!!.onAudioFocusLost(transientPause = true)
            assertEquals(TtsPlaybackState.PAUSED, playbackBridge.getSnapshot(sValid)?.state)

            assertTrue(wisprBridge.resumeManualPlayback(sValid).isSuccess)
            engine.activeCallbacks!!.onError("MediaPlayer died")
            assertEquals(TtsPlaybackState.FAILED, playbackBridge.getSnapshot(sValid)?.state)
            assertEquals(WisprAcousticBridgeState.STATUS_PLAYBACK_FAILED, wisprBridge.refreshSessionAvailability(sValid).experimentStatusLabel)
        }

    @Test
    fun `prevents previous session audio bleed, enforces cancellation cleanup, and preserves editor draft and manual approval`() =
        runTest {
            val repository = InMemoryNotificationRepository()
            val watchStorage = FakeWatchAudioStorage(tempFolder.newFolder("watch3"))
            val ttsStorage = PrivateCacheTtsBridgeStorage(tempFolder.newFolder("tts3"))
            val engine = FakeTtsMediaEngine()
            val playbackBridge = AndroidTtsPlaybackBridge(
                ttsBridgeStorage = ttsStorage,
                sessionProvider = { repository.getReplySession(it) },
                mediaEngine = engine,
            )
            val wisprBridge = WisprAcousticBridge(
                ttsBridgeStorage = ttsStorage,
                playbackBridge = playbackBridge,
                sessionProvider = { repository.getReplySession(it) },
                scope = backgroundScope,
            )
            val replyCoordinator = WhatsAppReplyCoordinator(
                repository = repository,
                remoteInputSender = object : RemoteInputSender {
                    override fun sendReply(actionRecord: NotificationActionRecord, replyText: String) =
                        Result.success(Unit)
                },
                actionVerifier = { it.allowFreeFormInput },
            )
            val editorCoordinator = ReplyEditorCoordinator(
                repository = repository,
                whatsAppReplyCoordinator = replyCoordinator,
                audioStorageManager = watchStorage,
                actionVerifier = { it.allowFreeFormInput },
                ttsBridgeStorage = ttsStorage,
                ttsPlaybackBridge = playbackBridge,
            )
            val editorStore = ReplyEditorSessionStore(
                repository = repository,
                editorCoordinator = editorCoordinator,
                wisprAcousticBridge = wisprBridge,
            )

            val sessionA = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|10", "Aarav")
            val sessionB = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|11", "Karthik")

            editorStore.selectSession(sessionA)
            editorStore.onTextFieldValueChange(TextFieldValue("Draft from Wispr for A", TextRange(22)))

            // Start playback for session A, then verify session B controls cannot control A.
            assertTrue(wisprBridge.startManualPlayback(sessionA).isSuccess)
            assertTrue(playbackBridge.pauseSession(sessionB).isFailure)
            assertTrue(playbackBridge.resumeSession(sessionB).isFailure)

            // Switching Reply Editor to session B stops session A playback immediately!
            editorStore.selectSession(sessionB)
            assertFalse(playbackBridge.isSessionPlaying(sessionA))
            assertEquals(TtsPlaybackState.READY, playbackBridge.getSnapshot(sessionA)?.state)

            // Play session B, then cancel session B: stops playback FIRST and deletes session B audio while keeping session A audio intact.
            assertTrue(wisprBridge.startManualPlayback(sessionB).isSuccess)
            assertTrue(playbackBridge.isSessionPlaying(sessionB))
            editorStore.cancelActiveSession().getOrThrow()
            assertFalse(playbackBridge.isSessionPlaying(sessionB))
            assertNull(playbackBridge.getSnapshot(sessionB))
            assertNull(ttsStorage.getTtsAudio(sessionB))
            assertNotNull(ttsStorage.getTtsAudio(sessionA))

            // Terminal session A cannot be played after approval/send, and cleanup removes audio cleanly.
            editorStore.selectSession(sessionA)
            assertEquals("Draft from Wispr for A", editorStore.uiState.fieldValue.text)
            val sendResult = editorCoordinator.approveAndSendFromEditor(
                replySessionId = sessionA,
                notificationKey = "0|com.whatsapp|10",
                replyText = editorStore.uiState.fieldValue.text,
            )
            assertTrue(sendResult.success)
            assertEquals(ReplySessionStatus.SENT, repository.getReplySession(sessionA)?.status)
            assertNull(ttsStorage.getTtsAudio(sessionA))
            assertTrue(wisprBridge.startManualPlayback(sessionA).isFailure)

            // Release all clears any lingering state cleanly.
            playbackBridge.releaseAll()
            assertTrue(playbackBridge.playbackStates.value.isEmpty())

            // Directly check terminal transition guard when session marked failed manually.
            val sFailed = seedSessionWithTts(repository, watchStorage, ttsStorage, "0|com.whatsapp|12", "Divya")
            repository.transitionReplySession(
                sFailed,
                ReplySessionEvent.MarkFailed("Expired", 20_000L),
            ).getOrThrow()
            assertTrue(playbackBridge.prepareSession(sFailed).isFailure)
        }
}
