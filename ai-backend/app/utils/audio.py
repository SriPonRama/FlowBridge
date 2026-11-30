from array import array
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
import re
import struct
import sys
import tempfile
from typing import Iterator

WAV_HEADER_SIZE_BYTES = 44
EXPECTED_SAMPLE_RATE_HZ = 16_000
EXPECTED_CHANNEL_COUNT = 1
EXPECTED_BITS_PER_SAMPLE = 16
EXPECTED_BYTE_RATE = EXPECTED_SAMPLE_RATE_HZ * EXPECTED_CHANNEL_COUNT * (EXPECTED_BITS_PER_SAMPLE // 8)
EXPECTED_BLOCK_ALIGN = EXPECTED_CHANNEL_COUNT * (EXPECTED_BITS_PER_SAMPLE // 8)
DEFAULT_MAX_AUDIO_FILE_SIZE = 1_920_044
DEFAULT_MAX_AUDIO_DURATION_SECONDS = 60
DEFAULT_MIN_TTS_DURATION_MS = 50


class AudioNormalizationError(ValueError):
    """Raised when generated TTS audio is empty, corrupt, oversized, or an unsupported format."""


@dataclass(frozen=True)
class ParsedWavHeader:
    total_byte_size: int
    pcm_byte_size: int
    sample_rate_hz: int
    channel_count: int
    bits_per_sample: int
    duration_millis: int


@dataclass(frozen=True)
class NormalizedWavResult:
    wav_bytes: bytes
    source_sample_rate_hz: int
    target_sample_rate_hz: int
    duration_millis: int
    was_resampled: bool
    was_pcm_wrapped: bool


def build_wav_header(
    pcm_data_size: int,
    sample_rate_hz: int = EXPECTED_SAMPLE_RATE_HZ,
    channel_count: int = EXPECTED_CHANNEL_COUNT,
    bits_per_sample: int = EXPECTED_BITS_PER_SAMPLE,
) -> bytes:
    """Build a standard 44-byte RIFF/WAVE PCM header (useful for tests & WAV output)."""
    if pcm_data_size < 0:
        raise ValueError("pcm_data_size must be non-negative")
    block_align = channel_count * (bits_per_sample // 8)
    byte_rate = sample_rate_hz * block_align
    total_data_len = pcm_data_size + 36
    return struct.pack(
        "<4sI4s4sIHHIIHH4sI",
        b"RIFF",
        total_data_len,
        b"WAVE",
        b"fmt ",
        16,
        1,  # PCM
        channel_count,
        sample_rate_hz,
        byte_rate,
        block_align,
        bits_per_sample,
        b"data",
        pcm_data_size,
    )


@contextmanager
def private_temp_wav_file(wav_bytes: bytes) -> Iterator[Path]:
    """
    Write validated WAV bytes to a private temporary directory and delete it unconditionally
    on exit so user audio never persists or sits in a public directory.
    """
    with tempfile.TemporaryDirectory(prefix="flowbridge_audio_") as temp_dir:
        temp_path = Path(temp_dir) / "input.wav"
        temp_path.write_bytes(wav_bytes)
        yield temp_path


_MIME_RATE_PATTERN = re.compile(r"(?:^|[;\s])rate=(\d+)", re.IGNORECASE)
_NON_PCM_SIGNATURES = (
    b"OggS",
    b"fLaC",
    b"ID3",
    b"\xff\xfb",
    b"\xff\xf3",
    b"\xff\xf2",
    b"{",
    b"<",
)


def parse_pcm_rate_from_mime(mime_type: str | None) -> int | None:
    """Extract an integer sample rate from MIME parameters such as 'audio/l16;codec=pcm;rate=24000'."""
    if not mime_type:
        return None
    match = _MIME_RATE_PATTERN.search(mime_type)
    if not match:
        return None
    rate = int(match.group(1))
    return rate if rate > 0 else None


def _is_raw_pcm_mime(mime_type: str | None) -> bool:
    if not mime_type:
        return True
    base = mime_type.split(";", 1)[0].strip().lower()
    return base in {"audio/l16", "audio/pcm", "audio/raw", "audio/x-raw"}


def _extract_wav_pcm(wav_bytes: bytes) -> tuple[bytes, int, int]:
    """Parse RIFF/WAVE chunks and return (pcm_bytes, sample_rate_hz, channel_count)."""
    if len(wav_bytes) < WAV_HEADER_SIZE_BYTES or wav_bytes[:4] != b"RIFF" or wav_bytes[8:12] != b"WAVE":
        raise AudioNormalizationError("Invalid WAV container; expected RIFF/WAVE header.")

    offset = 12
    fmt_info: tuple[int, int, int, int, int, int] | None = None
    data_chunks: list[bytes] = []

    while offset + 8 <= len(wav_bytes):
        chunk_id = wav_bytes[offset : offset + 4]
        chunk_size = struct.unpack_from("<I", wav_bytes, offset + 4)[0]
        payload_start = offset + 8
        payload_end = payload_start + chunk_size

        if payload_end > len(wav_bytes):
            raise AudioNormalizationError("Corrupt or truncated WAV chunk.")

        if chunk_id == b"fmt ":
            if chunk_size < 16:
                raise AudioNormalizationError("Invalid WAV fmt chunk size.")
            fmt_info = struct.unpack_from("<HHIIHH", wav_bytes, payload_start)
        elif chunk_id == b"data":
            data_chunks.append(wav_bytes[payload_start:payload_end])

        # RIFF chunks are word-aligned (even byte boundary).
        offset = payload_end + (chunk_size % 2)

    if fmt_info is None:
        raise AudioNormalizationError("WAV container is missing required fmt chunk.")
    if not data_chunks:
        raise AudioNormalizationError("WAV container is missing required data chunk.")

    audio_format, channels, sample_rate, _byte_rate, block_align, bits_per_sample = fmt_info
    if audio_format != 1:
        raise AudioNormalizationError(f"Unsupported WAV encoding (format={audio_format}); expected PCM (1).")
    if bits_per_sample != EXPECTED_BITS_PER_SAMPLE:
        raise AudioNormalizationError(f"Unsupported WAV bit depth ({bits_per_sample}-bit); expected 16-bit.")
    if channels not in (1, 2):
        raise AudioNormalizationError(f"Unsupported WAV channel count ({channels}); expected mono or stereo.")
    if sample_rate <= 0:
        raise AudioNormalizationError("WAV sample rate must be positive.")

    pcm_bytes = b"".join(data_chunks)
    if not pcm_bytes:
        raise AudioNormalizationError("WAV data chunk is empty.")
    expected_align = channels * (bits_per_sample // 8)
    if block_align not in (0, expected_align) or len(pcm_bytes) % expected_align != 0:
        raise AudioNormalizationError("Invalid PCM frame alignment in WAV payload.")

    return pcm_bytes, sample_rate, channels


def _pcm16_to_array(pcm_bytes: bytes) -> array:
    samples = array("h")
    samples.frombytes(pcm_bytes)
    if sys.byteorder == "big":
        samples.byteswap()
    return samples


def _array_to_pcm16_bytes(samples: array) -> bytes:
    out = array("h", samples)
    if sys.byteorder == "big":
        out.byteswap()
    return out.tobytes()


def _downmix_stereo_pcm16(pcm_bytes: bytes) -> bytes:
    samples = _pcm16_to_array(pcm_bytes)
    mono = array("h", ((samples[i] + samples[i + 1]) // 2 for i in range(0, len(samples), 2)))
    return _array_to_pcm16_bytes(mono)


def _resample_pcm16_mono(pcm_bytes: bytes, source_rate_hz: int, target_rate_hz: int) -> bytes:
    """
    Resample 16-bit mono signed little-endian PCM without deprecated stdlib audioop.
    Applies a lightweight 3-tap lowpass pre-filter when downsampling before linear interpolation.
    """
    if source_rate_hz == target_rate_hz:
        return pcm_bytes

    src = _pcm16_to_array(pcm_bytes)
    src_len = len(src)
    if src_len == 0:
        raise AudioNormalizationError("Cannot resample empty PCM payload.")

    if target_rate_hz < source_rate_hz and src_len >= 3:
        filtered = array("h", src)
        for i in range(1, src_len - 1):
            filtered[i] = (src[i - 1] + (src[i] << 1) + src[i + 1]) >> 2
        src = filtered

    target_len = max(1, int(round(src_len * target_rate_hz / source_rate_hz)))
    ratio = source_rate_hz / target_rate_hz
    dst = array("h")

    for i in range(target_len):
        pos = i * ratio
        idx = int(pos)
        if idx >= src_len - 1:
            sample = src[src_len - 1]
        else:
            frac = pos - idx
            interpolated = src[idx] * (1.0 - frac) + src[idx + 1] * frac
            sample = int(round(interpolated))
            if sample > 32767:
                sample = 32767
            elif sample < -32768:
                sample = -32768
        dst.append(sample)

    return _array_to_pcm16_bytes(dst)


def normalize_tts_audio_to_canonical_wav(
    raw_bytes: bytes,
    mime_type: str | None = None,
    default_pcm_sample_rate_hz: int = 24_000,
    max_audio_file_size: int = DEFAULT_MAX_AUDIO_FILE_SIZE,
    max_audio_duration_seconds: int = DEFAULT_MAX_AUDIO_DURATION_SECONDS,
    min_duration_ms: int = DEFAULT_MIN_TTS_DURATION_MS,
) -> NormalizedWavResult:
    """
    Normalize TTS output (WAV or raw 16-bit little-endian PCM) into FlowBridge's canonical
    16,000 Hz, 16-bit mono RIFF/WAVE format compatible with :shared WavHeaderCodec.
    """
    if not raw_bytes:
        raise AudioNormalizationError("Generated TTS audio payload is empty.")

    if raw_bytes[:4] == b"RIFF":
        pcm_bytes, source_rate_hz, channels = _extract_wav_pcm(raw_bytes)
        if channels == 2:
            pcm_bytes = _downmix_stereo_pcm16(pcm_bytes)
        was_pcm_wrapped = len(raw_bytes) != WAV_HEADER_SIZE_BYTES + len(pcm_bytes) or channels != 1
    else:
        for sig in _NON_PCM_SIGNATURES:
            if raw_bytes.startswith(sig):
                raise AudioNormalizationError("Unsupported TTS audio container; expected WAV or 16-bit PCM.")
        if not _is_raw_pcm_mime(mime_type):
            raise AudioNormalizationError(f"Unsupported TTS MIME type '{mime_type}'; expected audio/wav or raw PCM.")
        if len(raw_bytes) % EXPECTED_BLOCK_ALIGN != 0:
            raise AudioNormalizationError("Headerless PCM payload has invalid 16-bit frame alignment.")
        source_rate_hz = parse_pcm_rate_from_mime(mime_type) or default_pcm_sample_rate_hz
        if source_rate_hz <= 0:
            raise AudioNormalizationError("PCM sample rate must be positive.")
        pcm_bytes = raw_bytes
        was_pcm_wrapped = True

    was_resampled = source_rate_hz != EXPECTED_SAMPLE_RATE_HZ
    if was_resampled:
        pcm_bytes = _resample_pcm16_mono(pcm_bytes, source_rate_hz, EXPECTED_SAMPLE_RATE_HZ)

    duration_millis = (len(pcm_bytes) * 1000) // EXPECTED_BYTE_RATE
    if duration_millis < min_duration_ms:
        raise AudioNormalizationError(
            f"Normalized TTS audio duration ({duration_millis} ms) is below minimum {min_duration_ms} ms.",
        )

    max_duration_ms = max_audio_duration_seconds * 1000
    if duration_millis > max_duration_ms:
        raise AudioNormalizationError(
            f"Normalized TTS audio duration ({duration_millis} ms) exceeds maximum {max_duration_ms} ms.",
        )

    canonical_wav = build_wav_header(len(pcm_bytes)) + pcm_bytes
    if len(canonical_wav) > max_audio_file_size:
        raise AudioNormalizationError(
            f"Normalized TTS WAV size ({len(canonical_wav)} bytes) exceeds maximum {max_audio_file_size} bytes.",
        )

    return NormalizedWavResult(
        wav_bytes=canonical_wav,
        source_sample_rate_hz=source_rate_hz,
        target_sample_rate_hz=EXPECTED_SAMPLE_RATE_HZ,
        duration_millis=duration_millis,
        was_resampled=was_resampled,
        was_pcm_wrapped=was_pcm_wrapped,
    )
