import base64
from pathlib import Path

from fastapi.testclient import TestClient

from app.api.routes.health import get_stt_provider, get_tts_provider
from app.config import Settings
from app.main import create_app
from app.models.schemas import (
    ErrorResponse,
    IntegrationReadiness,
    ProcessSpeechResponse,
    SpeechProcessingStatus,
    TranscriptionResultSchema,
    TtsAudioMetadataSchema,
)
from app.services.speech_to_text import (
    EmptyTranscriptError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    SpeechToTextProvider,
)
from app.services.text_to_speech import TextToSpeechProvider
from app.utils.audio import build_wav_header

TEST_AUTH_SECRET = "unit-test-only-signing-secret-minimum-32-chars-ok"


def make_valid_wav(pcm_byte_count: int = 16_000) -> bytes:
    return build_wav_header(pcm_byte_count) + (b"\x01\x00" * (pcm_byte_count // 2))


def create_authenticated_client(
    tmp_path: Path,
    **setting_overrides,
) -> tuple[TestClient, dict[str, str], object]:
    db_path = tmp_path / "speech_test.db"
    settings = Settings(
        _env_file=None,
        database_url=f"sqlite:///{db_path.as_posix()}",
        auth_token_secret=TEST_AUTH_SECRET,
        **setting_overrides,
    )
    app = create_app(settings)
    client = TestClient(app)
    reg = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Speech Tester",
            "email": "tester@example.com",
            "password": "StrongPassword123!",
            "confirm_password": "StrongPassword123!",
        },
    )
    assert reg.status_code == 201
    access_token = reg.json()["access_token"]
    headers = {"Authorization": f"Bearer {access_token}"}
    return client, headers, app


class StubSpeechToTextProvider(SpeechToTextProvider):
    def __init__(self, transcript: str = "hey i am running five minutes late", error: Exception | None = None):
        self._transcript = transcript
        self._error = error
        self.observed_temp_paths: list[Path] = []

    def readiness(self) -> IntegrationReadiness:
        return IntegrationReadiness(
            provider="stub_stt",
            configured=True,
            credentials_present=True,
            detail="Stub STT",
        )

    def transcribe(self, wav_path: Path, language_code: str, timeout_seconds: float) -> TranscriptionResultSchema:
        assert wav_path.exists()
        self.observed_temp_paths.append(wav_path)
        if self._error is not None:
            raise self._error
        return TranscriptionResultSchema(
            transcript=self._transcript,
            language_code=language_code,
            confidence=0.94,
            provider="google_cloud_speech_to_text",
            is_intermediate_verbatim=True,
        )


class StubTextToSpeechProvider(TextToSpeechProvider):
    def __init__(self, error: Exception | None = None):
        self._error = error

    def readiness(self) -> IntegrationReadiness:
        return IntegrationReadiness(
            provider="stub_tts",
            configured=True,
            credentials_present=True,
            detail="Stub TTS",
        )

    def synthesize(
        self,
        text: str,
        language_code: str,
        voice_name: str,
        speaking_rate: float,
        timeout_seconds: float,
    ) -> TtsAudioMetadataSchema:
        if self._error is not None:
            raise self._error
        synthetic_wav = make_valid_wav(9_600)
        return TtsAudioMetadataSchema(
            audio_base64=base64.b64encode(synthetic_wav).decode("ascii"),
            audio_format="LINEAR16_WAV",
            mime_type="audio/wav",
            sample_rate_hz=16_000,
            byte_size=len(synthetic_wav),
            language_code=language_code,
            voice_name=voice_name,
            speaking_rate=speaking_rate,
            provider="google_cloud_text_to_speech",
        )


def test_process_valid_wav_returns_schema_and_cleans_temp_file(tmp_path):
    stt = StubSpeechToTextProvider()
    tts = StubTextToSpeechProvider()
    client, headers, app = create_authenticated_client(tmp_path)
    app.dependency_overrides[get_stt_provider] = lambda: stt
    app.dependency_overrides[get_tts_provider] = lambda: tts

    wav = make_valid_wav(16_000)
    response = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-abc-123"},
        files={"audio_file": ("reply.wav", wav, "audio/wav")},
    )

    assert response.status_code == 200
    parsed = ProcessSpeechResponse.model_validate(response.json())
    assert parsed.reply_session_id == "sess-abc-123"
    assert parsed.status == SpeechProcessingStatus.AI_BRIDGED_READY_FOR_WISPR
    assert parsed.audio_metadata.duration_millis == 500
    assert parsed.transcription.transcript == "hey i am running five minutes late"
    assert parsed.transcription.is_intermediate_verbatim is True
    assert parsed.tts_audio.byte_size > 44
    assert parsed.next_stage == "WISPR_FLOW_PHASE_E"

    assert len(stt.observed_temp_paths) == 1
    assert not stt.observed_temp_paths[0].exists()


def test_rejects_missing_or_blank_session_id(tmp_path):
    client, headers, _ = create_authenticated_client(tmp_path)

    response = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "   "},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )

    assert response.status_code == 422
    err = ErrorResponse.model_validate(response.json())
    assert err.error_code == "MISSING_SESSION_ID"


def test_rejects_invalid_and_oversized_wav_uploads(tmp_path):
    client, headers, _ = create_authenticated_client(tmp_path, max_audio_file_size=20_000)

    bad_resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-bad"},
        files={"audio_file": ("reply.wav", b"not-wav", "audio/wav")},
    )
    assert bad_resp.status_code == 400
    assert ErrorResponse.model_validate(bad_resp.json()).error_code == "INVALID_AUDIO"

    big_resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-big"},
        files={"audio_file": ("reply.wav", make_valid_wav(32_000), "audio/wav")},
    )
    assert big_resp.status_code == 413
    assert ErrorResponse.model_validate(big_resp.json()).error_code == "AUDIO_TOO_LARGE"


def test_missing_google_credentials_returns_503_without_fake_output(tmp_path):
    client, headers, _ = create_authenticated_client(tmp_path, google_application_credentials=None)

    response = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-nocreds"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )

    assert response.status_code == 503
    err = ErrorResponse.model_validate(response.json())
    assert err.error_code == "INTEGRATION_NOT_CONFIGURED"
    assert err.reply_session_id == "sess-nocreds"


def test_provider_errors_timeouts_empty_transcript_and_temp_cleanup(tmp_path):
    stt_timeout = StubSpeechToTextProvider(error=ProviderTimeoutError("Timed out"))
    client, headers, app = create_authenticated_client(tmp_path)
    app.dependency_overrides[get_stt_provider] = lambda: stt_timeout
    app.dependency_overrides[get_tts_provider] = lambda: StubTextToSpeechProvider()

    timeout_resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-timeout"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert timeout_resp.status_code == 504
    assert ErrorResponse.model_validate(timeout_resp.json()).error_code == "PROVIDER_TIMEOUT"
    assert not stt_timeout.observed_temp_paths[0].exists()

    stt_empty = StubSpeechToTextProvider(error=EmptyTranscriptError())
    app.dependency_overrides[get_stt_provider] = lambda: stt_empty
    empty_resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-empty"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert empty_resp.status_code == 422
    assert ErrorResponse.model_validate(empty_resp.json()).error_code == "EMPTY_TRANSCRIPT"
    assert not stt_empty.observed_temp_paths[0].exists()

    app.dependency_overrides[get_stt_provider] = lambda: StubSpeechToTextProvider()
    app.dependency_overrides[get_tts_provider] = lambda: StubTextToSpeechProvider(
        error=ProviderUnavailableError("TTS outage"),
    )
    tts_err_resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-tts-down"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert tts_err_resp.status_code == 502
    assert ErrorResponse.model_validate(tts_err_resp.json()).error_code == "PROVIDER_UNAVAILABLE"
