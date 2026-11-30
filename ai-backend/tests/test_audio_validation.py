import struct
import pytest

from app.config import Settings
from app.services.audio_validation import AudioValidationError, validate_wav_bytes
from app.utils.audio import (
    AudioNormalizationError,
    build_wav_header,
    normalize_tts_audio_to_canonical_wav,
    private_temp_wav_file,
)


def make_valid_wav(pcm_byte_count: int = 32_000, **header_kwargs) -> bytes:
    return build_wav_header(pcm_byte_count, **header_kwargs) + (b"\x01\x00" * (pcm_byte_count // 2))


def test_valid_16khz_mono_16bit_wav_passes():
    settings = Settings(_env_file=None)
    wav = make_valid_wav(32_000)

    parsed = validate_wav_bytes(wav, settings)
    assert parsed.total_byte_size == 32_044
    assert parsed.pcm_byte_size == 32_000
    assert parsed.sample_rate_hz == 16_000
    assert parsed.channel_count == 1
    assert parsed.bits_per_sample == 16
    assert parsed.duration_millis == 1_000


def test_rejects_invalid_header_and_incomplete_payload():
    settings = Settings(_env_file=None)

    with pytest.raises(AudioValidationError):
        validate_wav_bytes(b"not-a-wav-at-all", settings)

    # Declares 32,000 PCM bytes in header but only attaches 16,000
    incomplete = build_wav_header(32_000) + (b"\x00" * 16_000)
    with pytest.raises(AudioValidationError):
        validate_wav_bytes(incomplete, settings)


def test_rejects_oversized_audio():
    settings = Settings(_env_file=None, max_audio_file_size=10_000)
    oversized = make_valid_wav(16_000)

    with pytest.raises(AudioValidationError) as exc_info:
        validate_wav_bytes(oversized, settings)
    assert exc_info.value.status_code == 413
    assert exc_info.value.error_code == "AUDIO_TOO_LARGE"


def test_rejects_unsupported_sample_rate_channels_and_bit_depth():
    settings = Settings(_env_file=None)

    wrong_rate = make_valid_wav(32_000, sample_rate_hz=44_100)
    with pytest.raises(AudioValidationError):
        validate_wav_bytes(wrong_rate, settings)

    stereo = make_valid_wav(32_000, channel_count=2)
    with pytest.raises(AudioValidationError):
        validate_wav_bytes(stereo, settings)

    eight_bit = build_wav_header(16_000, bits_per_sample=8) + (b"\x00" * 16_000)
    with pytest.raises(AudioValidationError):
        validate_wav_bytes(eight_bit, settings)


def test_private_temp_wav_file_cleans_up_even_on_exception():
    captured_path = None
    wav = make_valid_wav(16_000)

    with pytest.raises(RuntimeError):
        with private_temp_wav_file(wav) as temp_path:
            captured_path = temp_path
            assert temp_path.exists()
            assert temp_path.read_bytes() == wav
            raise RuntimeError("Simulated processing failure")

    assert captured_path is not None
    assert not captured_path.exists()
    assert not captured_path.parent.exists()


def test_normalize_16khz_wav_passthrough_and_canonical_header():
    settings = Settings(_env_file=None)
    wav_16k = make_valid_wav(32_000)

    normalized = normalize_tts_audio_to_canonical_wav(wav_16k, mime_type="audio/wav")
    assert normalized.was_resampled is False
    assert normalized.source_sample_rate_hz == 16_000
    assert normalized.target_sample_rate_hz == 16_000
    assert normalized.duration_millis == 1_000

    parsed = validate_wav_bytes(normalized.wav_bytes, settings)
    assert parsed.sample_rate_hz == 16_000
    assert parsed.channel_count == 1


def test_normalize_24khz_wav_resamples_to_16khz_canonical_wav():
    settings = Settings(_env_file=None)
    # 1.0 second of 24kHz mono 16-bit PCM = 48,000 bytes
    pcm_24k = b"\x10\x00" * 24_000
    wav_24k = build_wav_header(len(pcm_24k), sample_rate_hz=24_000) + pcm_24k

    normalized = normalize_tts_audio_to_canonical_wav(wav_24k, mime_type="audio/wav")
    assert normalized.was_resampled is True
    assert normalized.source_sample_rate_hz == 24_000
    assert normalized.target_sample_rate_hz == 16_000
    assert normalized.duration_millis == 1_000

    parsed = validate_wav_bytes(normalized.wav_bytes, settings)
    assert parsed.sample_rate_hz == 16_000
    assert parsed.pcm_byte_size == 32_000


def test_normalize_headerless_pcm_wraps_and_resamples():
    settings = Settings(_env_file=None)
    # 0.5 second of 24kHz mono 16-bit raw PCM = 24,000 bytes
    raw_pcm_24k = b"\x02\x00" * 12_000

    normalized = normalize_tts_audio_to_canonical_wav(
        raw_pcm_24k,
        mime_type="audio/l16;codec=pcm;rate=24000",
    )
    assert normalized.was_pcm_wrapped is True
    assert normalized.was_resampled is True
    assert normalized.duration_millis == 500

    parsed = validate_wav_bytes(normalized.wav_bytes, settings)
    assert parsed.sample_rate_hz == 16_000
    assert parsed.pcm_byte_size == 16_000


def test_normalize_rejects_invalid_unsupported_empty_and_oversized_audio():
    # Empty output
    with pytest.raises(AudioNormalizationError):
        normalize_tts_audio_to_canonical_wav(b"")

    # Invalid / truncated WAV
    truncated_wav = build_wav_header(32_000) + (b"\x00" * 100)
    with pytest.raises(AudioNormalizationError):
        normalize_tts_audio_to_canonical_wav(truncated_wav, mime_type="audio/wav")

    # Unsupported sample format (IEEE float format=3)
    float_fmt = struct.pack("<HHIIHH", 3, 1, 16_000, 64_000, 4, 32)
    float_wav = b"RIFF" + struct.pack("<I", 40) + b"WAVEfmt " + struct.pack("<I", 16) + float_fmt + b"data" + struct.pack("<I", 4) + b"\x00\x00\x00\x00"
    with pytest.raises(AudioNormalizationError):
        normalize_tts_audio_to_canonical_wav(float_wav, mime_type="audio/wav")

    # Non-PCM container signature (OGG)
    with pytest.raises(AudioNormalizationError):
        normalize_tts_audio_to_canonical_wav(b"OggS\x00\x02" + b"\x00" * 100, mime_type="audio/ogg")

    # Oversized output
    oversized_wav = make_valid_wav(32_000)
    with pytest.raises(AudioNormalizationError):
        normalize_tts_audio_to_canonical_wav(
            oversized_wav,
            mime_type="audio/wav",
            max_audio_file_size=10_000,
        )
