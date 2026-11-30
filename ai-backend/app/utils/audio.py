import struct
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
import tempfile
from typing import Iterator

WAV_HEADER_SIZE_BYTES = 44
EXPECTED_SAMPLE_RATE_HZ = 16_000
EXPECTED_CHANNEL_COUNT = 1
EXPECTED_BITS_PER_SAMPLE = 16
EXPECTED_BYTE_RATE = EXPECTED_SAMPLE_RATE_HZ * EXPECTED_CHANNEL_COUNT * (EXPECTED_BITS_PER_SAMPLE // 8)
EXPECTED_BLOCK_ALIGN = EXPECTED_CHANNEL_COUNT * (EXPECTED_BITS_PER_SAMPLE // 8)


@dataclass(frozen=True)
class ParsedWavHeader:
    total_byte_size: int
    pcm_byte_size: int
    sample_rate_hz: int
    channel_count: int
    bits_per_sample: int
    duration_millis: int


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
