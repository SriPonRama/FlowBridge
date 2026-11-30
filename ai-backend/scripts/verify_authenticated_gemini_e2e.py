"""
Standalone authenticated Gemini backend integration test for FlowBridge.

Exercises the real FastAPI application end-to-end with Gemini STT/TTS and an isolated
ephemeral SQLite auth database:
  1. GET /health readiness check (Gemini STT + Gemini TTS + Argon2id/JWT auth)
  2. Temporary user registration + login (POST /api/v1/auth/register, /login, /me)
  3. Unauthenticated speech request rejection (401 AUTHENTICATION_REQUIRED)
  4. Authenticated synthetic 16kHz mono PCM WAV upload (POST /api/v1/speech/process)
  5. Canonical WAV + Gemini STT/TTS metadata verification
  6. Session ownership & cross-user isolation (GET /api/v1/auth/sessions, 403 SESSION_OWNERSHIP_DENIED)
  7. Logout & refresh-token revocation verification (POST /api/v1/auth/logout, /refresh -> 401)

Usage (from ai-backend/):
  $env:GEMINI_API_KEY = "<your-local-key>"
  .\.venv\Scripts\python.exe scripts\verify_authenticated_gemini_e2e.py

Optional flags:
  --wav-path <path-to-synthetic-16khz-mono-wav>   Use a local synthetic WAV instead of seeding via Gemini TTS.

Security & Privacy:
- Never modifies .env or writes credentials to disk.
- Keeps tokens, passwords, and ephemeral emails in memory only; never prints secrets, JWTs,
  API keys, base64 audio, or transcript text.
- Never sends real WhatsApp messages, notifications, or personal recordings.
- Automatically cleans up the temporary SQLite database directory on exit.
"""

from __future__ import annotations

import argparse
import base64
import gc
import os
from pathlib import Path
import secrets
import shutil
import sys
import tempfile
import time
import uuid

from fastapi.testclient import TestClient
from sqlalchemy.orm import close_all_sessions

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.config import Settings
from app.main import create_app
from app.models.schemas import (
    AuthSessionResponse,
    ErrorResponse,
    HealthResponse,
    ProcessSpeechResponse,
    UserProfileSchema,
)
from app.services.audio_validation import validate_wav_bytes
from app.services.text_to_speech import GeminiTextToSpeechProvider

SYNTHETIC_SEED_PHRASE = "FlowBridge authenticated integration verification check."


def _format_safe_http_error(resp) -> str:
    """Return a sanitized status + validation summary without secrets, transcripts, or audio."""
    try:
        payload = resp.json()
    except Exception:
        return f"HTTP {resp.status_code} (non-JSON response body omitted)"

    if isinstance(payload, dict):
        code = payload.get("error_code")
        msg = payload.get("message")
        detail = payload.get("detail")
        parts = [f"HTTP {resp.status_code}"]
        if code:
            parts.append(f"error_code={code}")
        if msg:
            parts.append(f"message={msg}")
        if detail and not isinstance(detail, (dict, list)):
            parts.append(f"detail={str(detail)[:160]}")
        return ", ".join(parts)
    return f"HTTP {resp.status_code}"


def _assert_status(resp, expected_status: int, step_label: str) -> None:
    if resp.status_code != expected_status:
        raise AssertionError(f"{step_label} failed ({_format_safe_http_error(resp)}; expected HTTP {expected_status})")


def _build_synthetic_wav(settings: Settings, wav_path_arg: str | None) -> tuple[bytes, float | None]:
    if wav_path_arg:
        candidate = Path(wav_path_arg)
        if not candidate.is_file():
            raise FileNotFoundError(f"Synthetic WAV file not found: {candidate}")
        wav_bytes = candidate.read_bytes()
        validate_wav_bytes(wav_bytes, settings)
        return wav_bytes, None

    seed_start = time.perf_counter()
    tts_seed = GeminiTextToSpeechProvider(settings).synthesize(
        text=SYNTHETIC_SEED_PHRASE,
        language_code=settings.google_tts_language_code,
        voice_name=settings.gemini_tts_voice_name,
        speaking_rate=1.0,
        timeout_seconds=settings.provider_timeout_seconds,
    )
    seed_latency_ms = (time.perf_counter() - seed_start) * 1000.0
    wav_bytes = base64.b64decode(tts_seed.audio_base64)
    validate_wav_bytes(wav_bytes, settings)
    return wav_bytes, seed_latency_ms


def _register_and_login_temp_user(client: TestClient, label: str) -> AuthSessionResponse:
    ephemeral_suffix = uuid.uuid4().hex[:12]
    # RFC 2606 @example.com passes email-validator syntax checks (unlike reserved .invalid TLDs).
    email = f"flowbridge-e2e-{label}-{ephemeral_suffix}@example.com"
    password = f"Synth!{secrets.token_urlsafe(18)}"

    reg_resp = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": f"E2E {label.title()}",
            "email": email,
            "password": password,
            "confirm_password": password,
        },
    )
    _assert_status(reg_resp, 201, f"Register ({label})")
    AuthSessionResponse.model_validate(reg_resp.json())

    login_resp = client.post(
        "/api/v1/auth/login",
        json={"email": email, "password": password},
    )
    _assert_status(login_resp, 200, f"Login ({label})")
    session = AuthSessionResponse.model_validate(login_resp.json())
    assert session.token_type == "Bearer"
    assert len(session.access_token) > 20
    assert len(session.refresh_token) > 20
    return session


def _cleanup_resources(app: object | None, tmp_dir: str) -> None:
    """Close ORM sessions, dispose SQLite engine, and delete temporary DB directory cleanly."""
    try:
        close_all_sessions()
    except Exception:
        pass
    if app is not None:
        app_engine = getattr(app.state, "db_engine", None)
        if app_engine is not None:
            app_engine.dispose()
    gc.collect()
    shutil.rmtree(tmp_dir, ignore_errors=False)


def main() -> int:
    parser = argparse.ArgumentParser(description="Authenticated FlowBridge Gemini E2E verification.")
    parser.add_argument(
        "--wav-path",
        default=None,
        help="Optional path to a local non-personal synthetic 16kHz mono 16-bit PCM WAV file.",
    )
    args = parser.parse_args()

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        print("SKIPPED: GEMINI_API_KEY is not set in the process environment. Live verification did not run.")
        return 2

    tmp_dir = tempfile.mkdtemp(prefix="flowbridge_auth_gemini_e2e_")
    app = None
    try:
        db_path = Path(tmp_dir) / "e2e_auth.db"
        ephemeral_jwt_secret = secrets.token_urlsafe(48)

        settings = Settings(
            _env_file=None,
            stt_provider="gemini",
            tts_provider="gemini",
            gemini_api_key=api_key,
            gemini_api_version=os.environ.get("GEMINI_API_VERSION", "v1beta"),
            gemini_stt_model=os.environ.get("GEMINI_STT_MODEL", "gemini-3.5-transcribe"),
            gemini_stt_transcription_mode=os.environ.get("GEMINI_STT_TRANSCRIPTION_MODE", "verbatim"),
            gemini_tts_model=os.environ.get("GEMINI_TTS_MODEL", "gemini-3.8-flash-tts"),
            gemini_tts_voice_name=os.environ.get("GEMINI_TTS_VOICE_NAME", "Kore"),
            gemini_tts_style=os.environ.get(
                "GEMINI_TTS_STYLE",
                "clear, natural, conversational neutral pace",
            ),
            gemini_stateless_store=os.environ.get("GEMINI_STATELESS_STORE", "true").lower() != "false",
            provider_timeout_seconds=float(os.environ.get("PROVIDER_TIMEOUT_SECONDS", "30.0")),
            database_url=f"sqlite:///{db_path.as_posix()}",
            auth_token_secret=ephemeral_jwt_secret,
        )

        synthetic_wav, seed_ms = _build_synthetic_wav(settings, args.wav_path)
        if seed_ms is not None:
            print(
                f"[1/7] Synthetic input WAV prepared via Gemini TTS "
                f"(bytes={len(synthetic_wav)}, sample_rate_hz=16000, latency_ms={seed_ms:.1f})",
            )
        else:
            print(
                f"[1/7] Synthetic input WAV loaded and validated "
                f"(bytes={len(synthetic_wav)}, sample_rate_hz=16000)",
            )

        app = create_app(settings)
        with TestClient(app) as client:
            # 2. Health check
            health_resp = client.get("/health")
            _assert_status(health_resp, 200, "Health check")
            health = HealthResponse.model_validate(health_resp.json())
            assert health.speech_to_text.provider == "gemini_speech_to_text"
            assert health.speech_to_text.configured is True
            assert health.text_to_speech.provider == "gemini_text_to_speech"
            assert health.text_to_speech.configured is True
            assert health.auth.provider == "flowbridge_jwt_argon2id"
            assert health.auth.configured is True
            print(
                f"[2/7] Health OK: stt={health.speech_to_text.provider}, "
                f"tts={health.text_to_speech.provider}, auth={health.auth.provider}",
            )

            # 3. Register + Login primary ephemeral user, verify /auth/me & unauthenticated guard
            primary = _register_and_login_temp_user(client, "primary")
            primary_headers = {"Authorization": f"Bearer {primary.access_token}"}
            me_resp = client.get("/api/v1/auth/me", headers=primary_headers)
            _assert_status(me_resp, 200, "Get /api/v1/auth/me")
            profile = UserProfileSchema.model_validate(me_resp.json())
            assert profile.id == primary.user.id

            unauth_resp = client.post(
                "/api/v1/speech/process",
                data={"reply_session_id": "e2e-unauth-check"},
                files={"audio_file": ("synthetic.wav", synthetic_wav, "audio/wav")},
            )
            _assert_status(unauth_resp, 401, "Unauthenticated speech guard")
            assert ErrorResponse.model_validate(unauth_resp.json()).error_code == "AUTHENTICATION_REQUIRED"
            print("[3/7] Auth flow OK: register (201), login (200), /me (200), unauthenticated guard (401)")

            # 4. Authenticated POST /api/v1/speech/process using live Gemini STT + TTS
            reply_session_id = f"e2e-synth-{uuid.uuid4().hex[:12]}"
            speech_start = time.perf_counter()
            speech_resp = client.post(
                "/api/v1/speech/process",
                headers=primary_headers,
                data={"reply_session_id": reply_session_id},
                files={"audio_file": ("synthetic.wav", synthetic_wav, "audio/wav")},
            )
            speech_ms = (time.perf_counter() - speech_start) * 1000.0
            _assert_status(speech_resp, 200, "Authenticated speech process")
            parsed = ProcessSpeechResponse.model_validate(speech_resp.json())
            assert parsed.reply_session_id == reply_session_id
            assert parsed.status.value == "AI_BRIDGED_READY_FOR_WISPR"
            assert parsed.next_stage == "WISPR_FLOW_PHASE_E"
            assert parsed.audio_metadata.sample_rate_hz == 16_000
            assert parsed.audio_metadata.channel_count == 1
            assert parsed.audio_metadata.bits_per_sample == 16
            assert parsed.transcription.provider == "gemini_speech_to_text"
            assert parsed.transcription.is_intermediate_verbatim is (
                settings.gemini_stt_transcription_mode == "verbatim"
            )
            assert len(parsed.transcription.transcript.strip()) > 0
            print(
                f"[4/7] Authenticated Speech OK: stt_provider={parsed.transcription.provider}, "
                f"verbatim={parsed.transcription.is_intermediate_verbatim}, "
                f"transcript_chars={len(parsed.transcription.transcript)}, "
                f"latency_ms={speech_ms:.1f}",
            )

            # 5. Validate returned TTS WAV contract compatibility with Android PrivateCacheTtsBridgeStorage
            assert parsed.tts_audio.provider == "gemini_text_to_speech"
            assert parsed.tts_audio.audio_format == "LINEAR16_WAV"
            assert parsed.tts_audio.mime_type == "audio/wav"
            assert parsed.tts_audio.sample_rate_hz == 16_000
            tts_wav_bytes = base64.b64decode(parsed.tts_audio.audio_base64)
            assert len(tts_wav_bytes) == parsed.tts_audio.byte_size
            tts_validation_settings = settings.model_copy(update={"min_audio_duration_ms": 50})
            validated_tts = validate_wav_bytes(tts_wav_bytes, tts_validation_settings)
            print(
                f"[5/7] TTS Output OK: tts_provider={parsed.tts_audio.provider}, "
                f"format={parsed.tts_audio.audio_format}, sample_rate_hz={validated_tts.sample_rate_hz}, "
                f"duration_ms={validated_tts.duration_millis}, bytes={validated_tts.total_byte_size}",
            )

            # 6. Verify session ownership & cross-user isolation
            sessions_resp = client.get("/api/v1/auth/sessions", headers=primary_headers)
            _assert_status(sessions_resp, 200, "List owner sessions")
            sessions_list = sessions_resp.json()
            assert len(sessions_list) == 1
            assert sessions_list[0]["reply_session_id"] == reply_session_id
            assert sessions_list[0]["status"] == "AI_BRIDGED_READY_FOR_WISPR"

            secondary = _register_and_login_temp_user(client, "secondary")
            secondary_headers = {"Authorization": f"Bearer {secondary.access_token}"}
            sec_sessions = client.get("/api/v1/auth/sessions", headers=secondary_headers)
            _assert_status(sec_sessions, 200, "List secondary sessions")
            assert sec_sessions.json() == []

            forbid_resp = client.post(
                "/api/v1/speech/process",
                headers=secondary_headers,
                data={"reply_session_id": reply_session_id},
                files={"audio_file": ("synthetic.wav", synthetic_wav, "audio/wav")},
            )
            _assert_status(forbid_resp, 403, "Cross-user session ownership guard")
            assert ErrorResponse.model_validate(forbid_resp.json()).error_code == "SESSION_OWNERSHIP_DENIED"
            print("[6/7] Ownership OK: owner /sessions (200), non-owner /sessions ([]), cross-user write denied (403)")

            # 7. Logout & confirm refresh token revocation
            for label, auth_headers, refresh_tok in [
                ("primary", primary_headers, primary.refresh_token),
                ("secondary", secondary_headers, secondary.refresh_token),
            ]:
                out_resp = client.post(
                    "/api/v1/auth/logout",
                    headers=auth_headers,
                    json={"refresh_token": refresh_tok},
                )
                _assert_status(out_resp, 200, f"Logout ({label})")
                assert out_resp.json()["logged_out"] is True
                replay_resp = client.post("/api/v1/auth/refresh", json={"refresh_token": refresh_tok})
                _assert_status(replay_resp, 401, f"Post-logout refresh replay ({label})")
                assert ErrorResponse.model_validate(replay_resp.json()).error_code == "REFRESH_TOKEN_REVOKED", (
                    f"Unexpected refresh replay code for {label}"
                )

        print("[7/7] Logout & cleanup OK: refresh tokens revoked (401), temporary DB disposed.")
        print("SUCCESS: Authenticated Gemini STT + TTS end-to-end verification completed cleanly.")
        return 0
    finally:
        _cleanup_resources(app, tmp_dir)


if __name__ == "__main__":
    raise SystemExit(main())
