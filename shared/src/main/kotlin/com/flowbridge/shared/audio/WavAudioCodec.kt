package com.flowbridge.shared.audio

/**
 * Canonical audio format and validation rules shared between :wear (recording) and :mobile (reception).
 */
object WavAudioSpec {
    const val SAMPLE_RATE_HZ = 16_000
    const val CHANNEL_COUNT = 1
    const val BITS_PER_SAMPLE = 16
    const val BYTES_PER_SAMPLE = BITS_PER_SAMPLE / 8
    const val BYTE_RATE = SAMPLE_RATE_HZ * CHANNEL_COUNT * BYTES_PER_SAMPLE // 32,000 B/s
    const val BLOCK_ALIGN = CHANNEL_COUNT * BYTES_PER_SAMPLE // 2 bytes
    const val HEADER_SIZE_BYTES = 44
    const val MIME_TYPE = "audio/wav"

    const val MIN_DURATION_MS = 300L
    const val MAX_DURATION_MS = 60_000L
    const val MIN_PCM_BYTES = (SAMPLE_RATE_HZ * CHANNEL_COUNT * BYTES_PER_SAMPLE * MIN_DURATION_MS) / 1000L // 9,600 B
    const val MAX_PCM_BYTES = (SAMPLE_RATE_HZ * CHANNEL_COUNT * BYTES_PER_SAMPLE * MAX_DURATION_MS) / 1000L // 1,920,000 B
    const val MAX_WAV_BYTES = HEADER_SIZE_BYTES + MAX_PCM_BYTES
}

data class ValidatedWavInfo(
    val totalByteSize: Long,
    val pcmByteSize: Long,
    val sampleRateHz: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
    val durationMillis: Long,
)

/**
 * Pure Kotlin RIFF/WAVE header generator and validator for 16-bit 16kHz mono PCM audio.
 */
object WavHeaderCodec {

    fun buildHeader(pcmDataSize: Long): ByteArray {
        require(pcmDataSize >= 0 && pcmDataSize <= Int.MAX_VALUE - WavAudioSpec.HEADER_SIZE_BYTES) {
            "Invalid PCM data size: $pcmDataSize"
        }
        val totalDataLen = pcmDataSize + 36L
        val header = ByteArray(WavAudioSpec.HEADER_SIZE_BYTES)

        // RIFF chunk descriptor
        writeAscii(header, 0, "RIFF")
        writeIntLE(header, 4, totalDataLen.toInt())
        writeAscii(header, 8, "WAVE")

        // fmt sub-chunk
        writeAscii(header, 12, "fmt ")
        writeIntLE(header, 16, 16) // PCM subchunk size
        writeShortLE(header, 20, 1) // AudioFormat = 1 (PCM)
        writeShortLE(header, 22, WavAudioSpec.CHANNEL_COUNT)
        writeIntLE(header, 24, WavAudioSpec.SAMPLE_RATE_HZ)
        writeIntLE(header, 28, WavAudioSpec.BYTE_RATE)
        writeShortLE(header, 32, WavAudioSpec.BLOCK_ALIGN)
        writeShortLE(header, 34, WavAudioSpec.BITS_PER_SAMPLE)

        // data sub-chunk
        writeAscii(header, 36, "data")
        writeIntLE(header, 40, pcmDataSize.toInt())
        return header
    }

    fun validateWavBytes(
        wavBytes: ByteArray,
        minDurationMs: Long = WavAudioSpec.MIN_DURATION_MS,
    ): Result<ValidatedWavInfo> {
        if (wavBytes.size < WavAudioSpec.HEADER_SIZE_BYTES) {
            return Result.failure(
                IllegalArgumentException("Audio transfer is too small to contain a valid WAV header."),
            )
        }
        if (wavBytes.size.toLong() > WavAudioSpec.MAX_WAV_BYTES) {
            return Result.failure(
                IllegalArgumentException("Audio file exceeds maximum allowed size (${WavAudioSpec.MAX_WAV_BYTES} bytes)."),
            )
        }

        val riff = readAscii(wavBytes, 0, 4)
        val wave = readAscii(wavBytes, 8, 4)
        val fmt = readAscii(wavBytes, 12, 4)
        val dataTag = readAscii(wavBytes, 36, 4)
        if (riff != "RIFF" || wave != "WAVE" || fmt != "fmt " || dataTag != "data") {
            return Result.failure(IllegalArgumentException("Invalid WAV container markers."))
        }

        val subchunk1Size = readIntLE(wavBytes, 16)
        val audioFormat = readShortLE(wavBytes, 20)
        val channels = readShortLE(wavBytes, 22)
        val sampleRate = readIntLE(wavBytes, 24)
        val byteRate = readIntLE(wavBytes, 28)
        val blockAlign = readShortLE(wavBytes, 32)
        val bitsPerSample = readShortLE(wavBytes, 34)
        val dataSize = readIntLE(wavBytes, 40).toLong() and 0xFFFF_FFFFL

        if (subchunk1Size != 16 || audioFormat != 1) {
            return Result.failure(IllegalArgumentException("Unsupported WAV encoding; expected uncompressed PCM."))
        }
        if (channels != WavAudioSpec.CHANNEL_COUNT) {
            return Result.failure(IllegalArgumentException("Invalid channel count: $channels (expected mono)."))
        }
        if (sampleRate != WavAudioSpec.SAMPLE_RATE_HZ) {
            return Result.failure(IllegalArgumentException("Invalid sample rate: $sampleRate Hz (expected 16000 Hz)."))
        }
        if (bitsPerSample != WavAudioSpec.BITS_PER_SAMPLE ||
            byteRate != WavAudioSpec.BYTE_RATE ||
            blockAlign != WavAudioSpec.BLOCK_ALIGN
        ) {
            return Result.failure(IllegalArgumentException("Invalid PCM bit depth or byte rate in WAV header."))
        }

        val minPcmBytes =
            (WavAudioSpec.SAMPLE_RATE_HZ * WavAudioSpec.CHANNEL_COUNT * WavAudioSpec.BYTES_PER_SAMPLE * minDurationMs) / 1000L
        val actualPcmBytes = (wavBytes.size - WavAudioSpec.HEADER_SIZE_BYTES).toLong()
        if (dataSize <= 0L || dataSize != actualPcmBytes) {
            return Result.failure(
                IllegalArgumentException("Incomplete WAV transfer: header declares $dataSize PCM bytes, received $actualPcmBytes."),
            )
        }
        if (actualPcmBytes < minPcmBytes) {
            return Result.failure(
                IllegalArgumentException("Recording is too short (minimum $minDurationMs ms)."),
            )
        }
        if (actualPcmBytes % WavAudioSpec.BLOCK_ALIGN != 0L) {
            return Result.failure(
                IllegalArgumentException("Truncated PCM frame in WAV payload."),
            )
        }

        val durationMillis = (actualPcmBytes * 1000L) / WavAudioSpec.BYTE_RATE
        return Result.success(
            ValidatedWavInfo(
                totalByteSize = wavBytes.size.toLong(),
                pcmByteSize = actualPcmBytes,
                sampleRateHz = sampleRate,
                channelCount = channels,
                bitsPerSample = bitsPerSample,
                durationMillis = durationMillis,
            ),
        )
    }

    private fun writeAscii(target: ByteArray, offset: Int, text: String) {
        for (i in text.indices) {
            target[offset + i] = text[i].code.toByte()
        }
    }

    private fun readAscii(source: ByteArray, offset: Int, length: Int): String =
        String(source, offset, length, Charsets.US_ASCII)

    private fun writeIntLE(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun readIntLE(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or
            ((source[offset + 1].toInt() and 0xFF) shl 8) or
            ((source[offset + 2].toInt() and 0xFF) shl 16) or
            ((source[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLE(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or
            ((source[offset + 1].toInt() and 0xFF) shl 8)
}
