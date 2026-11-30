package com.flowbridge.companion.audio

import android.content.Context
import com.flowbridge.companion.network.BackendTtsAudioMetadata
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

data class TtsBridgeAudioRecord(
    val replySessionId: String,
    val filePath: String,
    val byteSize: Long,
    val durationMillis: Long,
    val sampleRateHz: Int,
    val voiceName: String,
    val createdAtMillis: Long,
)

/**
 * Stores decoded TTS bridge WAV files strictly in app-private cache storage for Phase E4.
 */
interface TtsBridgeStorage {
    fun decodeBase64AndStore(
        replySessionId: String,
        ttsAudio: BackendTtsAudioMetadata,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<TtsBridgeAudioRecord>

    fun getTtsAudio(replySessionId: String): TtsBridgeAudioRecord?
    fun deleteTtsAudioForSession(replySessionId: String): Boolean
    fun clearAll()
}

class PrivateCacheTtsBridgeStorage(
    private val rootDir: File,
) : TtsBridgeStorage {

    constructor(context: Context) : this(
        File(context.applicationContext.cacheDir, TTS_CACHE_DIR),
    )

    private val records = mutableMapOf<String, TtsBridgeAudioRecord>()

    @Synchronized
    override fun decodeBase64AndStore(
        replySessionId: String,
        ttsAudio: BackendTtsAudioMetadata,
        nowMillis: Long,
    ): Result<TtsBridgeAudioRecord> {
        if (replySessionId.isBlank()) {
            return Result.failure(IllegalArgumentException("replySessionId cannot be blank."))
        }
        if (ttsAudio.audioBase64.isBlank()) {
            return Result.failure(IllegalArgumentException("Returned TTS audio_base64 payload is empty."))
        }
        if (ttsAudio.mimeType != WavAudioSpec.MIME_TYPE) {
            return Result.failure(
                IllegalArgumentException("Unsupported TTS MIME type: ${ttsAudio.mimeType}"),
            )
        }
        if (ttsAudio.sampleRateHz != WavAudioSpec.SAMPLE_RATE_HZ) {
            return Result.failure(
                IllegalArgumentException("Unsupported TTS sample rate: ${ttsAudio.sampleRateHz} Hz"),
            )
        }

        val decodedBytes = try {
            Base64.getDecoder().decode(ttsAudio.audioBase64.trim())
        } catch (ex: IllegalArgumentException) {
            return Result.failure(
                IllegalArgumentException("Invalid base64 TTS audio payload.", ex),
            )
        }

        if (ttsAudio.byteSize > 0 && ttsAudio.byteSize != decodedBytes.size) {
            return Result.failure(
                IllegalArgumentException(
                    "TTS byte_size mismatch: declared ${ttsAudio.byteSize}, decoded ${decodedBytes.size}.",
                ),
            )
        }

        // Allow short TTS phrases (>= 50ms) while still strictly validating RIFF/WAVE 16kHz 16-bit mono PCM.
        val wavInfo = WavHeaderCodec.validateWavBytes(decodedBytes, minDurationMs = MIN_TTS_DURATION_MS)
            .getOrElse { return Result.failure(it) }

        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return Result.failure(IllegalStateException("Unable to create private TTS cache directory."))
        }

        val targetFile = sessionFile(replySessionId)
        val tempFile = File(rootDir, "${safeName(replySessionId)}.tmp")
        return try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(decodedBytes)
                fos.fd.sync()
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            if (!targetFile.exists() || targetFile.length() != decodedBytes.size.toLong()) {
                runCatching { targetFile.delete() }
                return Result.failure(IllegalStateException("TTS cache verification failed."))
            }

            val record = TtsBridgeAudioRecord(
                replySessionId = replySessionId,
                filePath = targetFile.absolutePath,
                byteSize = targetFile.length(),
                durationMillis = wavInfo.durationMillis,
                sampleRateHz = wavInfo.sampleRateHz,
                voiceName = ttsAudio.voiceName,
                createdAtMillis = nowMillis,
            )
            records[replySessionId] = record
            Result.success(record)
        } catch (ex: Exception) {
            runCatching { tempFile.delete() }
            runCatching { targetFile.delete() }
            Result.failure(IllegalStateException("Failed storing TTS audio: ${ex.message}", ex))
        }
    }

    @Synchronized
    override fun getTtsAudio(replySessionId: String): TtsBridgeAudioRecord? {
        val record = records[replySessionId] ?: return null
        val file = File(record.filePath)
        if (!file.exists() || file.length() != record.byteSize) {
            records.remove(replySessionId)
            return null
        }
        return record
    }

    @Synchronized
    override fun deleteTtsAudioForSession(replySessionId: String): Boolean {
        records.remove(replySessionId)
        val file = sessionFile(replySessionId)
        return if (file.exists()) file.delete() else false
    }

    @Synchronized
    override fun clearAll() {
        records.clear()
        if (rootDir.exists()) {
            rootDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun sessionFile(replySessionId: String): File =
        File(rootDir, "${safeName(replySessionId)}.wav")

    private fun safeName(replySessionId: String): String =
        replySessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    private companion object {
        const val TTS_CACHE_DIR = "flowbridge_tts"
        const val MIN_TTS_DURATION_MS = 50L
    }
}

/**
 * Isolated Phase E4 playback/routing interface.
 * NOT IMPLEMENTED in Phase E3; never auto-plays or claims delivery to Wispr Flow.
 */
interface TtsPlaybackBridge {
    val isImplemented: Boolean
        get() = false

    suspend fun preparePlayback(record: TtsBridgeAudioRecord): Result<Unit> =
        Result.failure(NotImplementedError("TtsPlaybackBridge is NOT IMPLEMENTED until Phase E4."))
}

object UnimplementedTtsPlaybackBridge : TtsPlaybackBridge
