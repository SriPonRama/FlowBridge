"""
Standalone synthetic-audio smoke test for Google AI Studio / Gemini STT & TTS providers.

Usage (from ai-backend/):
  $env:GEMINI_API_KEY = "<your-local-key>"
  .\.venv\Scripts\python.exe scripts\smoke_gemini_speech.py

Security & Privacy:
- Reads GEMINI_API_KEY strictly from the local environment; never prints the key or base64 audio.
- Uses only non-personal synthetic speech text ("FlowBridge synthetic speech verification check.").
- Never runs automatically as part of pytest unit tests.
"""

from __future__ import annotations

import base64
import os
from pathlib import Path
import sys
import tempfile
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.config import Settings
from app.services.audio_validation import validate_wav_bytes
from app.services.speech_to_text import GeminiSpeechToTextProvider
from app.services.text_to_speech import GeminiTextToSpeechProvider

SYNTHETIC_PHRASE = "FlowBridge synthetic speech verification check."


def main() -> int:
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        print("SKIPPED: GEMINI_API_KEY is not set in the local environment. Live API verification did not run.")
        return 2

    settings = Settings(
        _env_file=None,
        stt_provider="gemini",
        tts_provider="gemini",
        gemini_api_key=api_key,
    )

    tts_provider = GeminiTextToSpeechProvider(settings)
    stt_provider = GeminiSpeechToTextProvider(settings)

    print(f"Running Gemini TTS smoke check (model={settings.gemini_tts_model}, voice={settings.gemini_tts_voice_name})...")
    tts_start = time.perf_counter()
    tts_result = tts_provider.synthesize(
        text=SYNTHETIC_PHRASE,
        language_code="en-US",
        voice_name=settings.gemini_tts_voice_name,
        speaking_rate=1.0,
        timeout_seconds=settings.provider_timeout_seconds,
    )
    tts_ms = (time.perf_counter() - tts_start) * 1000.0
    tts_wav_bytes = base64.b64decode(tts_result.audio_base64)
    parsed_tts = validate_wav_bytes(tts_wav_bytes, settings)
    print(
        f"TTS OK: provider={tts_result.provider}, format={tts_result.audio_format}, "
        f"mime={tts_result.mime_type}, sample_rate_hz={parsed_tts.sample_rate_hz}, "
        f"duration_ms={parsed_tts.duration_millis}, bytes={tts_result.byte_size}, "
        f"latency_ms={tts_ms:.1f}",
    )

    with tempfile.TemporaryDirectory(prefix="flowbridge_smoke_") as tmp_dir:
        wav_path = Path(tmp_dir) / "synthetic_speech.wav"
        wav_path.write_bytes(tts_wav_bytes)

        print(f"Running Gemini STT smoke check (model={settings.gemini_stt_model}, mode={settings.gemini_stt_transcription_mode})...")
        stt_start = time.perf_counter()
        stt_result = stt_provider.transcribe(
            wav_path=wav_path,
            language_code="en-US",
            timeout_seconds=settings.provider_timeout_seconds,
        )
        stt_ms = (time.perf_counter() - stt_start) * 1000.0

    print(
        f"STT OK: provider={stt_result.provider}, verbatim={stt_result.is_intermediate_verbatim}, "
        f"confidence={stt_result.confidence}, latency_ms={stt_ms:.1f}, "
        f"transcript_chars={len(stt_result.transcript)}",
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
