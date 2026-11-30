import base64
from pathlib import Path
from types import SimpleNamespace

from fastapi.testclient import TestClient
from google.genai import errors as genai_errors
import pytest

from app.api.routes.health import get_stt_provider, get_tts_provider
from app.config import Settings
from app.main import create_app
from app.models.schemas import ErrorResponse, HealthResponse, ProcessSpeechResponse
from app.services.speech_to_text import (
    EmptyTranscriptError,
    GeminiSpeechToTextProvider,
    GoogleCloudSpeechToTextProvider,
    IntegrationNotConfiguredError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    build_stt_provider,
)
from app.services.text_to_speech import (
    GeminiTextToSpeechProvider,
    GoogleCloudTextToSpeechProvider,
    build_tts_provider,
)
from app.utils.audio import build_wav_header

TEST_SECRET_KEY = "unit-test-only-gemini-key-never-real"
TEST_AUTH_SECRET = "unit-test-only-signing-secret-minimum-32-chars-ok"


def make_valid_wav(pcm_byte_count: int = 16_000, sample_rate_hz: int = 16_000) -> bytes:
    return build_wav_header(pcm_byte_count, sample_rate_hz=sample_rate_hz) + (b"\x01\x00" * (pcm_byte_count // 2))


class FakeInteractionsResource:
    def __init__(self, handler):
        self._handler = handler
        self.calls: list[dict] = []

    def create(self, **kwargs):
        self.calls.append(kwargs)
        return self._handler(**kwargs)


class FakeGenAIClient:
    def __init__(self, handler):
        self.interactions = FakeInteractionsResource(handler)


@pytest.mark.parametrize(
    "stt_choice,tts_choice,expected_stt_cls,expected_tts_cls,expected_stt_name,expected_tts_name",
    [
        ("google_cloud", "google_cloud", GoogleCloudSpeechToTextProvider, GoogleCloudTextToSpeechProvider, "google_cloud_speech_to_text", "google_cloud_text_to_speech"),
        ("gemini", "gemini", GeminiSpeechToTextProvider, GeminiTextToSpeechProvider, "gemini_speech_to_text", "gemini_text_to_speech"),
        ("gemini", "google_cloud", GeminiSpeechToTextProvider, GoogleCloudTextToSpeechProvider, "gemini_speech_to_text", "google_cloud_text_to_speech"),
        ("google_cloud", "gemini", GoogleCloudSpeechToTextProvider, GeminiTextToSpeechProvider, "google_cloud_speech_to_text", "gemini_text_to_speech"),
    ],
)
def test_provider_factories_and_health_support_all_four_combinations(
    stt_choice,
    tts_choice,
    expected_stt_cls,
    expected_tts_cls,
    expected_stt_name,
    expected_tts_name,
):
    settings = Settings(
        _env_file=None,
        stt_provider=stt_choice,
        tts_provider=tts_choice,
        gemini_api_key=TEST_SECRET_KEY if "gemini" in (stt_choice, tts_choice) else None,
        google_application_credentials=None,
    )
    stt = build_stt_provider(settings)
    tts = build_tts_provider(settings)
    assert isinstance(stt, expected_stt_cls)
    assert isinstance(tts, expected_tts_cls)

    app = create_app(settings)
    client = TestClient(app)
    resp = client.get("/health")
    assert resp.status_code == 200
    parsed = HealthResponse.model_validate(resp.json())
    assert parsed.speech_to_text.provider == expected_stt_name
    assert parsed.text_to_speech.provider == expected_tts_name
    assert parsed.speech_to_text.configured is (stt_choice == "gemini")
    assert parsed.text_to_speech.configured is (tts_choice == "gemini")


def test_missing_gemini_key_returns_503_without_fake_success(tmp_path):
    db_path = tmp_path / "gemini_nocreds.db"
    settings = Settings(
        _env_file=None,
        stt_provider="gemini",
        tts_provider="gemini",
        gemini_api_key="   ",
        database_url=f"sqlite:///{db_path.as_posix()}",
        auth_token_secret=TEST_AUTH_SECRET,
    )
    app = create_app(settings)
    client = TestClient(app)

    reg = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Tester",
            "email": "gemini-nocreds@example.com",
            "password": "StrongPassword123!",
            "confirm_password": "StrongPassword123!",
        },
    )
    assert reg.status_code == 201
    headers = {"Authorization": f"Bearer {reg.json()['access_token']}"}

    resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-gemini-missing-key"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert resp.status_code == 503
    err = ErrorResponse.model_validate(resp.json())
    assert err.error_code == "INTEGRATION_NOT_CONFIGURED"


def test_gemini_stt_transcribes_inline_stateless_and_returns_verbatim_schema(tmp_path):
    wav_path = tmp_path / "input.wav"
    wav_bytes = make_valid_wav(16_000)
    wav_path.write_bytes(wav_bytes)

    fake_client = FakeGenAIClient(lambda **_kwargs: SimpleNamespace(output_text="  hello from watch  "))
    settings = Settings(_env_file=None, stt_provider="gemini", gemini_api_key=TEST_SECRET_KEY)
    provider = GeminiSpeechToTextProvider(settings, client_factory=lambda _s, _t: fake_client)

    result = provider.transcribe(wav_path=wav_path, language_code="en-US", timeout_seconds=12.0)
    assert result.transcript == "hello from watch"
    assert result.confidence is None
    assert result.provider == "gemini_speech_to_text"
    assert result.is_intermediate_verbatim is True

    call = fake_client.interactions.calls[0]
    assert call["model"] == "gemini-3.5-transcribe"
    assert call["store"] is False
    assert call["input"][0]["type"] == "audio"
    assert call["input"][0]["mime_type"] == "audio/wav"
    assert base64.b64decode(call["input"][0]["data"]) == wav_bytes
    assert call["generation_config"]["transcription_config"]["mode"]["type"] == "verbatim"


def test_gemini_stt_error_mapping_never_leaks_api_key(tmp_path):
    wav_path = tmp_path / "input.wav"
    wav_path.write_bytes(make_valid_wav(16_000))
    settings = Settings(_env_file=None, stt_provider="gemini", gemini_api_key=TEST_SECRET_KEY)

    # Empty transcript
    empty_client = FakeGenAIClient(lambda **_kwargs: SimpleNamespace(output_text="   "))
    with pytest.raises(EmptyTranscriptError):
        GeminiSpeechToTextProvider(settings, client_factory=lambda _s, _t: empty_client).transcribe(wav_path, "en-US", 10.0)

    # Timeout
    def raise_timeout(**_kwargs):
        raise TimeoutError("request timed out")

    with pytest.raises(ProviderTimeoutError):
        GeminiSpeechToTextProvider(settings, client_factory=lambda _s, _t: FakeGenAIClient(raise_timeout)).transcribe(
            wav_path, "en-US", 10.0
        )

    # APIError mapping (400 / 403 / 429 / 503) without exposing secret key
    for code, status in [(400, "INVALID_ARGUMENT"), (403, "PERMISSION_DENIED"), (429, "RESOURCE_EXHAUSTED"), (503, "UNAVAILABLE")]:
        def raise_api_err(_code=code, _status=status, **_kwargs):
            raise genai_errors.APIError(_code, {"error": {"message": f"failed with key {TEST_SECRET_KEY}", "status": _status}})

        with pytest.raises(ProviderUnavailableError) as exc_info:
            GeminiSpeechToTextProvider(settings, client_factory=lambda _s, _t: FakeGenAIClient(raise_api_err)).transcribe(
                wav_path, "en-US", 10.0
            )
        assert TEST_SECRET_KEY not in exc_info.value.message

    # Unconfigured
    unconfigured = Settings(_env_file=None, stt_provider="gemini", gemini_api_key=None)
    with pytest.raises(IntegrationNotConfiguredError):
        GeminiSpeechToTextProvider(unconfigured).transcribe(wav_path, "en-US", 10.0)


def test_gemini_tts_normalizes_24khz_output_and_ignores_cloud_speaking_rate():
    # Simulate Gemini TTS returning default 24kHz WAV for response_format={"type": "audio"}
    wav_24k = make_valid_wav(pcm_byte_count=24_000, sample_rate_hz=24_000)
    fake_client = FakeGenAIClient(
        lambda **_kwargs: SimpleNamespace(
            output_audio=SimpleNamespace(
                data=base64.b64encode(wav_24k).decode("ascii"),
                mime_type="audio/wav",
            )
        )
    )
    settings = Settings(
        _env_file=None,
        tts_provider="gemini",
        gemini_api_key=TEST_SECRET_KEY,
        gemini_tts_voice_name="Kore",
        gemini_tts_style="calm and clear",
    )
    provider = GeminiTextToSpeechProvider(settings, client_factory=lambda _s, _t: fake_client)

    result = provider.synthesize(
        text="On my way",
        language_code="en-US",
        voice_name="en-US-Standard-C",
        speaking_rate=2.25,
        timeout_seconds=12.0,
    )
    assert result.provider == "gemini_text_to_speech"
    assert result.audio_format == "LINEAR16_WAV"
    assert result.mime_type == "audio/wav"
    assert result.sample_rate_hz == 16_000
    assert result.voice_name == "Kore"
    assert result.speaking_rate == 1.0

    call = fake_client.interactions.calls[0]
    assert call["model"] == "gemini-3.8-flash-tts"
    assert call["store"] is False
    assert call["input"] == [
        {
            "type": "user_input",
            "content": [
                {
                    "type": "text",
                    "text": "On my way",
                    "annotations": [
                        {
                            "type": "speech_metadata",
                            "style": "calm and clear",
                        }
                    ],
                }
            ],
        }
    ]
    assert call["response_format"] == {"type": "audio"}
    assert call["generation_config"] == {"speech_config": [{"voice": "Kore"}]}
    assert "speaking_rate" not in str(call)


def test_gemini_tts_real_sdk_serialization_and_interactions_error_mapping():
    import json
    import httpx
    from google import genai

    captured: dict = {}
    wav_24k = make_valid_wav(pcm_byte_count=24_000, sample_rate_hz=24_000)

    def handle_success(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(
            200,
            json={
                "id": "int_123",
                "model": "gemini-3.8-flash-tts",
                "status": "completed",
                "steps": [
                    {
                        "type": "model_output",
                        "content": [
                            {
                                "type": "audio",
                                "data": base64.b64encode(wav_24k).decode("ascii"),
                                "mime_type": "audio/wav",
                            }
                        ],
                    }
                ],
            },
        )

    settings = Settings(
        _env_file=None,
        tts_provider="gemini",
        gemini_api_key=TEST_SECRET_KEY,
        gemini_tts_voice_name="Kore",
        gemini_tts_style="warm and natural",
    )

    def ok_factory(cfg: Settings, _t: float):
        return genai.Client(
            api_key=cfg.gemini_api_key,
            http_options={
                "api_version": cfg.gemini_api_version,
                "httpx_client": httpx.Client(transport=httpx.MockTransport(handle_success)),
            },
        )

    result = GeminiTextToSpeechProvider(settings, client_factory=ok_factory).synthesize(
        text="Testing wire payload",
        language_code="en-US",
        voice_name="Kore",
        speaking_rate=1.0,
        timeout_seconds=10.0,
    )
    assert result.sample_rate_hz == 16_000
    assert captured["url"] == "https://generativelanguage.googleapis.com/v1beta/interactions"
    assert captured["body"]["response_format"] == {"type": "audio"}
    assert captured["body"]["generation_config"] == {"speech_config": [{"voice": "Kore"}]}
    assert captured["body"]["store"] is False

    # Verify Interactions BadRequestError (400) / PermissionDeniedError (403) / RateLimitError (429)
    # map cleanly and retain safe diagnostic text while redacting credentials.
    for status_code, status_name, expected_fragment in [
        (400, "INVALID_ARGUMENT", "(HTTP 400): Request contains an invalid argument."),
        (403, "PERMISSION_DENIED", "(HTTP 403): Caller does not have permission"),
        (429, "RESOURCE_EXHAUSTED", "(HTTP 429): Quota exceeded"),
    ]:
        def err_factory(cfg: Settings, _t: float, _sc=status_code, _sn=status_name, _msg=expected_fragment.split(": ", 1)[1]):
            def handler(_request: httpx.Request) -> httpx.Response:
                return httpx.Response(
                    _sc,
                    json={
                        "error": {
                            "code": _sc,
                            "status": _sn,
                            "message": f"{_msg} for key {TEST_SECRET_KEY}",
                        }
                    },
                )

            return genai.Client(
                api_key=cfg.gemini_api_key,
                http_options={
                    "api_version": cfg.gemini_api_version,
                    "httpx_client": httpx.Client(transport=httpx.MockTransport(handler)),
                },
            )

        with pytest.raises(ProviderUnavailableError) as exc_info:
            GeminiTextToSpeechProvider(settings, client_factory=err_factory).synthesize(
                "Hello", "en-US", "Kore", 1.0, 10.0
            )
        assert expected_fragment in exc_info.value.message
        assert TEST_SECRET_KEY not in exc_info.value.message


def test_gemini_tts_rejects_empty_or_invalid_generated_audio():
    settings = Settings(_env_file=None, tts_provider="gemini", gemini_api_key=TEST_SECRET_KEY)

    empty_client = FakeGenAIClient(lambda **_kwargs: SimpleNamespace(output_audio=None, outputs=[]))
    with pytest.raises(ProviderUnavailableError):
        GeminiTextToSpeechProvider(settings, client_factory=lambda _s, _t: empty_client).synthesize(
            "Hello", "en-US", "Kore", 1.0, 10.0
        )

    bad_audio_client = FakeGenAIClient(
        lambda **_kwargs: SimpleNamespace(
            output_audio=SimpleNamespace(data=base64.b64encode(b"OggSnotwav").decode("ascii"), mime_type="audio/ogg")
        )
    )
    with pytest.raises(ProviderUnavailableError):
        GeminiTextToSpeechProvider(settings, client_factory=lambda _s, _t: bad_audio_client).synthesize(
            "Hello", "en-US", "Kore", 1.0, 10.0
        )


def test_speech_endpoint_end_to_end_with_mocked_gemini_providers(tmp_path):
    db_path = tmp_path / "gemini_e2e.db"
    settings = Settings(
        _env_file=None,
        stt_provider="gemini",
        tts_provider="gemini",
        gemini_api_key=TEST_SECRET_KEY,
        database_url=f"sqlite:///{db_path.as_posix()}",
        auth_token_secret=TEST_AUTH_SECRET,
    )
    app = create_app(settings)

    stt_client = FakeGenAIClient(lambda **_kwargs: SimpleNamespace(output_text="see you at five"))
    raw_pcm_24k = b"\x04\x00" * 12_000
    tts_client = FakeGenAIClient(
        lambda **_kwargs: SimpleNamespace(
            output_audio=SimpleNamespace(
                data=base64.b64encode(raw_pcm_24k).decode("ascii"),
                mime_type="audio/l16;codec=pcm;rate=24000",
            )
        )
    )

    app.dependency_overrides[get_stt_provider] = lambda: GeminiSpeechToTextProvider(settings, lambda _s, _t: stt_client)
    app.dependency_overrides[get_tts_provider] = lambda: GeminiTextToSpeechProvider(settings, lambda _s, _t: tts_client)

    client = TestClient(app)
    reg = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "E2E Tester",
            "email": "e2e-gemini@example.com",
            "password": "StrongPassword123!",
            "confirm_password": "StrongPassword123!",
        },
    )
    assert reg.status_code == 201
    headers = {"Authorization": f"Bearer {reg.json()['access_token']}"}

    resp = client.post(
        "/api/v1/speech/process",
        headers=headers,
        data={"reply_session_id": "sess-gemini-e2e"},
        files={"audio_file": ("reply.wav", make_valid_wav(16_000), "audio/wav")},
    )
    assert resp.status_code == 200
    parsed = ProcessSpeechResponse.model_validate(resp.json())
    assert parsed.transcription.transcript == "see you at five"
    assert parsed.transcription.provider == "gemini_speech_to_text"
    assert parsed.tts_audio.provider == "gemini_text_to_speech"
    assert parsed.tts_audio.sample_rate_hz == 16_000
    assert parsed.tts_audio.audio_format == "LINEAR16_WAV"
    assert parsed.tts_audio.mime_type == "audio/wav"
