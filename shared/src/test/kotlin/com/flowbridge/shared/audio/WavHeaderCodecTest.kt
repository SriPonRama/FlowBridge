package com.flowbridge.shared.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WavHeaderCodecTest {

    @Test
    fun `builds valid 44-byte WAV header for 16kHz mono 16-bit PCM and validates round trip`() {
        val pcmBytes = ByteArray(WavAudioSpec.BYTE_RATE) // exactly 1 second = 32,000 bytes
        val header = WavHeaderCodec.buildHeader(pcmBytes.size.toLong())
        assertEquals(WavAudioSpec.HEADER_SIZE_BYTES, header.size)

        val wav = header + pcmBytes
        val validated = WavHeaderCodec.validateWavBytes(wav).getOrThrow()

        assertEquals(WavAudioSpec.SAMPLE_RATE_HZ, validated.sampleRateHz)
        assertEquals(WavAudioSpec.CHANNEL_COUNT, validated.channelCount)
        assertEquals(WavAudioSpec.BITS_PER_SAMPLE, validated.bitsPerSample)
        assertEquals(32_000L, validated.pcmByteSize)
        assertEquals(1_000L, validated.durationMillis)
    }

    @Test
    fun `rejects truncated, too-short, corrupted, and mismatched WAV payloads`() {
        // Too small for header
        assertTrue(WavHeaderCodec.validateWavBytes(ByteArray(20)).isFailure)

        // Valid header for 32,000 bytes but incomplete payload (only 16,000 bytes attached)
        val truncated = WavHeaderCodec.buildHeader(32_000L) + ByteArray(16_000)
        assertTrue(WavHeaderCodec.validateWavBytes(truncated).isFailure)

        // Too short (< 300ms)
        val tooShort = WavHeaderCodec.buildHeader(4_000L) + ByteArray(4_000)
        assertTrue(WavHeaderCodec.validateWavBytes(tooShort).isFailure)

        // Corrupted RIFF header
        val valid = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        valid[0] = 'X'.code.toByte()
        assertTrue(WavHeaderCodec.validateWavBytes(valid).isFailure)

        // Wrong sample rate (modify byte 24..27 to 44100 Hz)
        val wrongRate = WavHeaderCodec.buildHeader(16_000L) + ByteArray(16_000)
        wrongRate[24] = (44_100 and 0xFF).toByte()
        wrongRate[25] = ((44_100 ushr 8) and 0xFF).toByte()
        wrongRate[26] = 0
        wrongRate[27] = 0
        assertTrue(WavHeaderCodec.validateWavBytes(wrongRate).isFailure)
    }
}
