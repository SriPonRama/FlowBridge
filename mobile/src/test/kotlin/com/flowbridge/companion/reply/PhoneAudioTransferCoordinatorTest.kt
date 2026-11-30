package com.flowbridge.companion.reply

import com.flowbridge.companion.audio.AudioStorageManager
import com.flowbridge.companion.audio.StoredAudioRecord
import com.flowbridge.companion.data.models.NotificationActionRecord
import com.flowbridge.companion.data.models.WhatsAppNotificationRecord
import com.flowbridge.companion.data.repository.InMemoryNotificationRepository
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import com.flowbridge.shared.protocol.RecordingStartedPayload
import com.flowbridge.shared.protocol.WearDataPaths
import com.flowbridge.shared.session.ReplySessionStatus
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

class PhoneAudioTransferCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * JVM-friendly AudioStorageManager backed by JUnit TemporaryFolder so real file write/delete
     * and WAV/metadata validation run without Android Context mocks.
     */
    private class TempDirAudioStorageManager(
        private val rootDir: File,
    ) : AudioStorageManager {
        private val records = mutableMapOf<String, StoredAudioRecord>()

        override fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit> {
            if (payload.replySessionId.isBlank() || payload.notificationKey.isBlank()) {
                return Result.failure(IllegalArgumentException("Missing session or notification key."))
            }
            if (payload.sampleRateHz != WavAudioSpec.SAMPLE_RATE_HZ ||
                payload.channelCount != WavAudioSpec.CHANNEL_COUNT ||
                payload.encodingBitDepth != WavAudioSpec.BITS_PER_SAMPLE ||
                payload.mimeType != WavAudioSpec.MIME_TYPE
            ) {
                return Result.failure(IllegalArgumentException("Invalid audio format metadata."))
            }
            if (payload.byteSize > 0L && payload.byteSize != actualByteSize.toLong()) {
                return Result.failure(IllegalArgumentException("Declared byteSize does not match payload."))
            }
            return Result.success(Unit)
        }

        override fun storeValidatedAudio(
            payload: AudioReadyPayload,
            wavBytes: ByteArray,
            nowMillis: Long,
        ): Result<StoredAudioRecord> {
            validateMetadata(payload, wavBytes.size).onFailure { return Result.failure(it) }
            val wavInfo = WavHeaderCodec.validateWavBytes(wavBytes).getOrElse { return Result.failure(it) }
            val file = File(rootDir, "${payload.replySessionId}.wav")
            FileOutputStream(file).use { it.write(wavBytes) }
            val record = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = file.absolutePath,
                byteSize = file.length(),
                durationMillis = wavInfo.durationMillis,
                storedAtMillis = nowMillis,
            )
            records[payload.replySessionId] = record
            return Result.success(record)
        }

        override fun getStoredAudio(replySessionId: String): StoredAudioRecord? {
            val rec = records[replySessionId] ?: return null
            val file = File(rec.filePath)
            return if (file.exists() && file.length() == rec.byteSize) rec else null
        }

        override fun deleteAudioForSession(replySessionId: String): Boolean {
            records.remove(replySessionId)
            val file = File(rootDir, "${replySessionId}.wav")
            return if (file.exists()) file.delete() else false
        }

        override fun clearAllAudio() {
            records.clear()
            rootDir.listFiles()?.forEach { it.delete() }
        }
    }

    @Test
    fun `stores validated WAV audio in private dir and confirms receipt`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val key = "0|com.whatsapp|111"
        val sessionId = createRecordingSession(repository, coordinator, key, "Aarav")
        val wav = validWavBytes(16_000)

        val result = coordinator.receiveAudioForSession(
            payload = validPayload(sessionId, key, "Aarav", wav.size.toLong()),
            wavBytes = wav,
        )

        assertTrue(result.success)
        assertEquals(wav.size.toLong(), result.storedByteSize)
        assertEquals(500L, result.durationMillis)
        assertNotNull(storage.getStoredAudio(sessionId))
        assertEquals(ReplySessionStatus.TRANSFERRING, repository.getReplySession(sessionId)?.status)
    }

    @Test
    fun `rejects invalid WAV bytes and marks session FAILED without retaining temp file`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val key = "0|com.whatsapp|222"
        val sessionId = createRecordingSession(repository, coordinator, key, "Maya")
        val corruptedWav = ByteArray(100) // invalid header and too small

        val result = coordinator.receiveAudioForSession(
            payload = validPayload(sessionId, key, "Maya", corruptedWav.size.toLong()),
            wavBytes = corruptedWav,
        )

        assertFalse(result.success)
        assertNull(storage.getStoredAudio(sessionId))
        assertEquals(ReplySessionStatus.FAILED, repository.getReplySession(sessionId)?.status)
    }

    @Test
    fun `rejects mismatched audio metadata such as wrong sample rate or byte size`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val key = "0|com.whatsapp|333"
        val sessionId = createRecordingSession(repository, coordinator, key, "Priya")
        val wav = validWavBytes(16_000)

        val wrongRatePayload = validPayload(sessionId, key, "Priya", wav.size.toLong())
            .copy(sampleRateHz = 44_100)
        val result = coordinator.receiveAudioForSession(wrongRatePayload, wav)

        assertFalse(result.success)
        assertTrue(result.errorMessage!!.contains("format", ignoreCase = true))
        assertEquals(ReplySessionStatus.FAILED, repository.getReplySession(sessionId)?.status)
    }

    @Test
    fun `rejects duplicate transfer for same session without overwriting`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val key = "0|com.whatsapp|444"
        val sessionId = createRecordingSession(repository, coordinator, key, "Karthik")
        val wav = validWavBytes(16_000)
        val payload = validPayload(sessionId, key, "Karthik", wav.size.toLong())

        val first = coordinator.receiveAudioForSession(payload, wav)
        assertTrue(first.success)

        val second = coordinator.receiveAudioForSession(payload, wav)
        assertFalse(second.success)
        assertTrue(second.errorMessage!!.contains("Duplicate", ignoreCase = true))
    }

    @Test
    fun `rejects audio bound to wrong notification key`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val keyA = "0|com.whatsapp|501"
        val keyB = "0|com.whatsapp|502"
        val sessionA = createRecordingSession(repository, coordinator, keyA, "Alice")
        val wav = validWavBytes(16_000)

        val result = coordinator.receiveAudioForSession(
            payload = validPayload(sessionA, keyB, "Alice", wav.size.toLong()),
            wavBytes = wav,
        )

        assertFalse(result.success)
        assertNull(storage.getStoredAudio(sessionA))
    }

    @Test
    fun `cleanup removes temporary stored audio file`() {
        val repository = InMemoryNotificationRepository()
        val storage = TempDirAudioStorageManager(tempFolder.newFolder("audio"))
        val coordinator = PhoneAudioTransferCoordinator(repository, storage, clock = { 10_000L })
        val key = "0|com.whatsapp|601"
        val sessionId = createRecordingSession(repository, coordinator, key, "Rohan")
        val wav = validWavBytes(16_000)

        val result = coordinator.receiveAudioForSession(
            payload = validPayload(sessionId, key, "Rohan", wav.size.toLong()),
            wavBytes = wav,
        )
        assertTrue(result.success)
        assertNotNull(storage.getStoredAudio(sessionId))

        coordinator.cleanupAudioForSession(sessionId)
        assertNull(storage.getStoredAudio(sessionId))
    }

    private fun createRecordingSession(
        repository: InMemoryNotificationRepository,
        coordinator: PhoneAudioTransferCoordinator,
        key: String,
        senderName: String,
    ): String {
        repository.upsertNotification(
            record = WhatsAppNotificationRecord(
                id = "com.whatsapp:$key",
                packageName = "com.whatsapp",
                senderName = senderName,
                messagePreview = "Voice check",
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
        val session = repository.createReplySession(key, 2_000L).getOrThrow()
        coordinator.onRecordingStarted(
            RecordingStartedPayload(session.replySessionId, key, 2_100L),
        ).getOrThrow()
        return session.replySessionId
    }

    private fun validPayload(
        sessionId: String,
        key: String,
        senderName: String,
        byteSize: Long,
    ): AudioReadyPayload = AudioReadyPayload(
        replySessionId = sessionId,
        assetDataPath = WearDataPaths.audioPathForSession(sessionId),
        sampleRateHz = WavAudioSpec.SAMPLE_RATE_HZ,
        channelCount = WavAudioSpec.CHANNEL_COUNT,
        encodingBitDepth = WavAudioSpec.BITS_PER_SAMPLE,
        notificationKey = key,
        senderName = senderName,
        durationMillis = 500L,
        byteSize = byteSize,
        mimeType = WavAudioSpec.MIME_TYPE,
    )

    private fun validWavBytes(pcmBytes: Int): ByteArray =
        WavHeaderCodec.buildHeader(pcmBytes.toLong()) + ByteArray(pcmBytes)
}
