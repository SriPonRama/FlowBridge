package com.flowbridge.companion.wear.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.flowbridge.shared.audio.WavAudioSpec
import com.flowbridge.shared.audio.WavHeaderCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean

data class RecordedAudioArtifact(
    val replySessionId: String,
    val file: File,
    val byteSize: Long,
    val pcmByteSize: Long,
    val durationMillis: Long,
)

/**
 * Captures 16-bit 16kHz mono PCM audio from the Wear OS microphone via [AudioRecord]
 * and writes a valid RIFF/WAVE file into app-private temporary cache storage.
 */
class WearVoiceRecorder(
    private val context: Context,
) {
    private val appContext = context.applicationContext
    private val recordingActive = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var recordingJob: Job? = null

    @Volatile
    private var currentFile: File? = null

    fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isRecording(): Boolean = recordingActive.get()

    @SuppressLint("MissingPermission")
    fun startRecording(
        scope: CoroutineScope,
        replySessionId: String,
        onDurationTick: (Long) -> Unit,
        onMaxDurationReached: (RecordedAudioArtifact) -> Unit,
        onFailure: (String) -> Unit,
    ): Result<Unit> {
        if (!hasMicrophonePermission()) {
            return Result.failure(SecurityException("Microphone permission is required to record voice replies."))
        }
        if (!recordingActive.compareAndSet(false, true)) {
            return Result.failure(IllegalStateException("A voice recording session is already active."))
        }

        cancelRequested.set(false)
        val minBufferSize = AudioRecord.getMinBufferSize(
            WavAudioSpec.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferSize <= 0) {
            recordingActive.set(false)
            return Result.failure(IllegalStateException("Device microphone buffer size is unavailable."))
        }

        val bufferSizeBytes = maxOf(minBufferSize * 2, READ_CHUNK_BYTES)
        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                WavAudioSpec.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes,
            )
        } catch (ex: SecurityException) {
            recordingActive.set(false)
            return Result.failure(ex)
        } catch (ex: IllegalArgumentException) {
            recordingActive.set(false)
            return Result.failure(ex)
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            recordingActive.set(false)
            return Result.failure(IllegalStateException("Unable to initialize watch microphone."))
        }

        val outputFile = prepareSessionTempFile(replySessionId)
        currentFile = outputFile

        recordingJob = scope.launch(Dispatchers.IO) {
            var totalPcmBytes = 0L
            var hitMaxLimit = false
            val startTimeMs = System.currentTimeMillis()
            var lastTickMs = 0L

            try {
                FileOutputStream(outputFile).use { fos ->
                    // Reserve 44 bytes for the WAV header; finalized once recording stops.
                    fos.write(WavHeaderCodec.buildHeader(0L))

                    audioRecord.startRecording()
                    if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        throw IllegalStateException("Watch microphone failed to start recording.")
                    }

                    val buffer = ByteArray(READ_CHUNK_BYTES)
                    while (isActive && recordingActive.get() && !cancelRequested.get()) {
                        val readCount = audioRecord.read(buffer, 0, buffer.size)
                        when {
                            readCount > 0 -> {
                                val remainingAllowed = WavAudioSpec.MAX_PCM_BYTES - totalPcmBytes
                                if (remainingAllowed <= 0L) {
                                    hitMaxLimit = true
                                    break
                                }
                                val bytesToWrite = minOf(readCount.toLong(), remainingAllowed).toInt()
                                fos.write(buffer, 0, bytesToWrite)
                                totalPcmBytes += bytesToWrite

                                val elapsedMs = System.currentTimeMillis() - startTimeMs
                                if (elapsedMs - lastTickMs >= 200L) {
                                    lastTickMs = elapsedMs
                                    withContext(Dispatchers.Main) {
                                        onDurationTick(elapsedMs)
                                    }
                                }
                                if (totalPcmBytes >= WavAudioSpec.MAX_PCM_BYTES ||
                                    elapsedMs >= WavAudioSpec.MAX_DURATION_MS
                                ) {
                                    hitMaxLimit = true
                                    break
                                }
                            }

                            readCount == 0 -> Unit
                            else -> {
                                throw IllegalStateException("Microphone read interrupted (code=$readCount).")
                            }
                        }
                    }
                    fos.flush()
                }

                if (cancelRequested.get()) {
                    deleteTempFileQuietly(outputFile)
                    return@launch
                }

                finalizeWavHeader(outputFile, totalPcmBytes)
                val durationMs = (totalPcmBytes * 1000L) / WavAudioSpec.BYTE_RATE

                if (hitMaxLimit) {
                    if (totalPcmBytes < WavAudioSpec.MIN_PCM_BYTES) {
                        deleteTempFileQuietly(outputFile)
                        withContext(Dispatchers.Main) {
                            onFailure("Recording was too short to send.")
                        }
                    } else {
                        val artifact = RecordedAudioArtifact(
                            replySessionId = replySessionId,
                            file = outputFile,
                            byteSize = outputFile.length(),
                            pcmByteSize = totalPcmBytes,
                            durationMillis = durationMs,
                        )
                        withContext(Dispatchers.Main) {
                            onMaxDurationReached(artifact)
                        }
                    }
                }
            } catch (ex: Exception) {
                deleteTempFileQuietly(outputFile)
                if (!cancelRequested.get()) {
                    withContext(Dispatchers.Main) {
                        onFailure(ex.message ?: "Voice recording failed.")
                    }
                }
            } finally {
                runCatching {
                    if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop()
                    }
                }
                runCatching { audioRecord.release() }
                recordingActive.set(false)
            }
        }

        return Result.success(Unit)
    }

    suspend fun stopAndFinalize(replySessionId: String): Result<RecordedAudioArtifact> {
        val job = recordingJob
        val file = currentFile
        if (job == null || file == null) {
            return Result.failure(IllegalStateException("No active voice recording to stop."))
        }

        recordingActive.set(false)
        job.join()
        recordingJob = null

        if (cancelRequested.get() || !file.exists()) {
            deleteTempFileQuietly(file)
            return Result.failure(IllegalStateException("Recording was cancelled or interrupted."))
        }

        val wavBytes = runCatching { file.readBytes() }.getOrElse { ex ->
            deleteTempFileQuietly(file)
            return Result.failure(IllegalStateException("Unable to read recorded WAV file: ${ex.message}"))
        }

        val validation = WavHeaderCodec.validateWavBytes(wavBytes)
        if (validation.isFailure) {
            deleteTempFileQuietly(file)
            return Result.failure(
                validation.exceptionOrNull() ?: IllegalStateException("Recorded audio is invalid."),
            )
        }

        val info = validation.getOrThrow()
        return Result.success(
            RecordedAudioArtifact(
                replySessionId = replySessionId,
                file = file,
                byteSize = info.totalByteSize,
                pcmByteSize = info.pcmByteSize,
                durationMillis = info.durationMillis,
            ),
        )
    }

    fun cancelRecording() {
        cancelRequested.set(true)
        recordingActive.set(false)
        recordingJob?.cancel()
        recordingJob = null
        deleteTempFileQuietly(currentFile)
        currentFile = null
    }

    fun deleteTempFile(file: File?) {
        deleteTempFileQuietly(file)
        if (currentFile == file) {
            currentFile = null
        }
    }

    private fun prepareSessionTempFile(replySessionId: String): File {
        val dir = File(appContext.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        val safeName = replySessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(dir, "$safeName.wav").apply {
            if (exists()) delete()
        }
    }

    private fun finalizeWavHeader(file: File, pcmByteCount: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            raf.write(WavHeaderCodec.buildHeader(pcmByteCount))
        }
    }

    private fun deleteTempFileQuietly(file: File?) {
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    private companion object {
        const val CACHE_SUBDIR = "voice_replies"
        const val READ_CHUNK_BYTES = 2048
    }
}
