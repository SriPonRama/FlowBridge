import struct

from app.config import Settings
from app.utils.audio import (
    EXPECTED_BITS_PER_SAMPLE,
    EXPECTED_BLOCK_ALIGN,
    EXPECTED_BYTE_RATE,
    EXPECTED_CHANNEL_COUNT,
    EXPECTED_SAMPLE_RATE_HZ,
    ParsedWavHeader,
    WAV_HEADER_SIZE_BYTES,
)


class AudioValidationError(Exception):
    """Raised when uploaded audio fails size, WAV structure, format, or duration checks."""

    def __init__(self, message: str, status_code: int = 400, error_code: str = "INVALID_AUDIO"):
        super().__init__(message)
        self.message = message
        self.status_code = status_code
        self.error_code = error_code


def validate_wav_bytes(wav_bytes: bytes, settings: Settings) -> ParsedWavHeader:
    """
    Validate uploaded bytes against FlowBridge's canonical 16kHz 16-bit mono PCM WAV format
    matching :shared WavHeaderCodec.
    """
    if not wav_bytes:
        raise AudioValidationError("Uploaded audio file is empty.")

    if len(wav_bytes) > settings.max_audio_file_size:
        raise AudioValidationError(
            f"Audio file size ({len(wav_bytes)} bytes) exceeds maximum allowed "
            f"{settings.max_audio_file_size} bytes.",
            status_code=413,
            error_code="AUDIO_TOO_LARGE",
        )

    if len(wav_bytes) < WAV_HEADER_SIZE_BYTES:
        raise AudioValidationError("Audio payload is too small to contain a valid 44-byte WAV header.")

    riff, riff_size, wave, fmt, subchunk1_size, audio_format, channels, sample_rate, byte_rate, block_align, bits_per_sample, data_tag, data_size = struct.unpack(
        "<4sI4s4sIHHIIHH4sI",
        wav_bytes[:WAV_HEADER_SIZE_BYTES],
    )

    if riff != b"RIFF" or wave != b"WAVE" or fmt != b"fmt " or data_tag != b"data":
        raise AudioValidationError("Invalid WAV container markers; expected RIFF/WAVE/fmt /data.")

    if subchunk1_size != 16 or audio_format != 1:
        raise AudioValidationError("Unsupported WAV encoding; expected uncompressed PCM (format=1).")

    if channels != EXPECTED_CHANNEL_COUNT:
        raise AudioValidationError(
            f"Invalid channel count: {channels} (expected {EXPECTED_CHANNEL_COUNT} mono channel).",
        )

    if sample_rate != EXPECTED_SAMPLE_RATE_HZ:
        raise AudioValidationError(
            f"Unsupported sample rate: {sample_rate} Hz (expected {EXPECTED_SAMPLE_RATE_HZ} Hz).",
        )

    if bits_per_sample != EXPECTED_BITS_PER_SAMPLE:
        raise AudioValidationError(
            f"Invalid bit depth: {bits_per_sample}-bit (expected {EXPECTED_BITS_PER_SAMPLE}-bit PCM).",
        )

    if byte_rate != EXPECTED_BYTE_RATE or block_align != EXPECTED_BLOCK_ALIGN:
        raise AudioValidationError("Invalid PCM byte rate or block alignment in WAV header.")

    actual_pcm_bytes = len(wav_bytes) - WAV_HEADER_SIZE_BYTES
    if data_size <= 0 or data_size != actual_pcm_bytes:
        raise AudioValidationError(
            f"Incomplete WAV payload: header declares {data_size} PCM bytes, received {actual_pcm_bytes}.",
        )

    if riff_size != actual_pcm_bytes + 36:
        raise AudioValidationError("Corrupted RIFF chunk size in WAV header.")

    if actual_pcm_bytes % EXPECTED_BLOCK_ALIGN != 0:
        raise AudioValidationError("Truncated PCM sample frame in WAV payload.")

    duration_millis = (actual_pcm_bytes * 1000) // EXPECTED_BYTE_RATE
    if duration_millis < settings.min_audio_duration_ms:
        raise AudioValidationError(
            f"Recording duration ({duration_millis} ms) is below minimum {settings.min_audio_duration_ms} ms.",
        )

    max_duration_ms = settings.max_audio_duration_seconds * 1000
    if duration_millis > max_duration_ms:
        raise AudioValidationError(
            f"Recording duration ({duration_millis} ms) exceeds maximum {max_duration_ms} ms.",
            status_code=413,
            error_code="AUDIO_DURATION_EXCEEDED",
        )

    return ParsedWavHeader(
        total_byte_size=len(wav_bytes),
        pcm_byte_size=actual_pcm_bytes,
        sample_rate_hz=sample_rate,
        channel_count=channels,
        bits_per_sample=bits_per_sample,
        duration_millis=duration_millis,
    )
