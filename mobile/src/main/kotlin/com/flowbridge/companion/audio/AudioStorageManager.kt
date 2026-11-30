package com.flowbridge.companion.audio

import android.content.Context
import com.flowbridge.shared.audio.ValidatedWavInfo
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.protocol.AudioReadyPayload
import java.io.File
import java.io.FileOutputStream

data class StoredAudioRecord(
    val replySessionId: String,
    val notificationKey: String,
    val filePath: String,
    val byteSize: Long,
    val durationMillis: Long,
    val storedAtMillis: Long,
)

/**
 * Validates and stores incoming watch voice audio strictly inside app-private storage.
 */
interface AudioStorageManager {
    fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit>

    fun storeValidatedAudio(
        payload: AudioReadyPayload,
        wavBytes: ByteArray,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<StoredAudioRecord>

    fun getStoredAudio(replySessionId: String): StoredAudioRecord?
    fun deleteAudioForSession(replySessionId: String): Boolean
    fun clearAllAudio()
}

class PrivateCacheAudioStorageManager(
    context: Context,
    private val rootDir: File = File(context.applicationContext.cacheDir, AUDIO_CACHE_DIR),
) : AudioStorageManager {

    private val records = mutableMapOf<String, StoredAudioRecord>()

    override fun validateMetadata(payload: AudioReadyPayload, actualByteSize: Int): Result<Unit> {
        if (payload.replySessionId.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing replySessionId in audio metadata."))
        }
        if (payload.notificationKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing notificationKey in audio metadata."))
        }
        if (payload.sampleRateHz != WavAudioSpec.SAMPLE_RATE_HZ) {
            return Result.failure(
                IllegalArgumentException("Unsupported sample rate ${payload.sampleRateHz} Hz (expected 16000 Hz)."),
            )
        }
        if (payload.channelCount != WavAudioSpec.CHANNEL_COUNT) {
            return Result.failure(
                IllegalArgumentException("Unsupported channel count ${payload.channelCount} (expected mono)."),
            )
        }
        if (payload.encodingBitDepth != WavAudioSpec.BITS_PER_SAMPLE) {
            return Result.failure(
                IllegalArgumentException("Unsupported bit depth ${payload.encodingBitDepth} (expected 16-bit PCM)."),
            )
        }
        if (payload.mimeType != WavAudioSpec.MIME_TYPE) {
            return Result.failure(
                IllegalArgumentException("Unsupported audio MIME type ${payload.mimeType} (expected audio/wav)."),
            )
        }
        if (payload.byteSize > 0L && payload.byteSize != actualByteSize.toLong()) {
            return Result.failure(
                IllegalArgumentException("Audio size mismatch: declared ${payload.byteSize} bytes, received $actualByteSize bytes."),
            )
        }
        return Result.success(Unit)
    }

    @Synchronized
    override fun storeValidatedAudio(
        payload: AudioReadyPayload,
        wavBytes: ByteArray,
        nowMillis: Long,
    ): Result<StoredAudioRecord> {
        validateMetadata(payload, wavBytes.size).onFailure { return Result.failure(it) }

        val wavInfo: ValidatedWavInfo = WavHeaderCodec.validateWavBytes(wavBytes)
            .getOrElse { return Result.failure(it) }

        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return Result.failure(IllegalStateException("Unable to create private audio cache directory."))
        }

        val targetFile = sessionFile(payload.replySessionId)
        val tempFile = File(rootDir, "${safeSessionFileName(payload.replySessionId)}.tmp")

        return try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(wavBytes)
                fos.fd.sync()
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            if (!targetFile.exists() || targetFile.length() != wavBytes.size.toLong()) {
                targetFile.delete()
                return Result.failure(IllegalStateException("Stored audio file verification failed."))
            }

            val stored = StoredAudioRecord(
                replySessionId = payload.replySessionId,
                notificationKey = payload.notificationKey,
                filePath = targetFile.absolutePath,
                byteSize = targetFile.length(),
                durationMillis = wavInfo.durationMillis,
                storedAtMillis = nowMillis,
            )
            records[payload.replySessionId] = stored
            Result.success(stored)
        } catch (ex: Exception) {
            runCatching { tempFile.delete() }
            runCatching { targetFile.delete() }
            Result.failure(IllegalStateException("Failed storing audio in private cache: ${ex.message}", ex))
        }
    }

    @Synchronized
    override fun getStoredAudio(replySessionId: String): StoredAudioRecord? {
        val record = records[replySessionId] ?: return null
        val file = File(record.filePath)
        if (!file.exists() || file.length() != record.byteSize) {
            records.remove(replySessionId)
            return null
        }
        return record
    }

    @Synchronized
    override fun deleteAudioForSession(replySessionId: String): Boolean {
        records.remove(replySessionId)
        val file = sessionFile(replySessionId)
        return if (file.exists()) file.delete() else false
    }

    @Synchronized
    override fun clearAllAudio() {
        records.clear()
        if (rootDir.exists()) {
            rootDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun sessionFile(replySessionId: String): File =
        File(rootDir, "${safeSessionFileName(replySessionId)}.wav")

    private fun safeSessionFileName(replySessionId: String): String =
        replySessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    private companion object {
        const val AUDIO_CACHE_DIR = "flowbridge_audio"
    }
}
