from fastapi.testclient import TestClient

from app.api.routes.health import get_stt_provider, get_tts_provider
from app.config import Settings
from app.main import create_app
from app.models.schemas import HealthResponse, IntegrationReadiness, TranscriptionResultSchema, TtsAudioMetadataSchema
from app.services.speech_to_text import SpeechToTextProvider
from app.services.text_to_speech import TextToSpeechProvider


class ReadySttProvider(SpeechToTextProvider):
    def readiness(self) -> IntegrationReadiness:
        return IntegrationReadiness(
            provider="google_cloud_speech_to_text",
            configured=True,
            credentials_present=True,
            detail="Configured for test.",
        )

    def transcribe(self, wav_path, language_code: str, timeout_seconds: float) -> TranscriptionResultSchema:
        raise NotImplementedError


class ReadyTtsProvider(TextToSpeechProvider):
    def readiness(self) -> IntegrationReadiness:
        return IntegrationReadiness(
            provider="google_cloud_text_to_speech",
            configured=True,
            credentials_present=True,
            detail="Configured for test.",
        )

    def synthesize(self, text: str, language_code: str, voice_name: str, speaking_rate: float, timeout_seconds: float) -> TtsAudioMetadataSchema:
        raise NotImplementedError


def test_health_reports_unconfigured_providers_without_leaking_secrets():
    settings = Settings(google_application_credentials=None, google_cloud_project=None)
    app = create_app(settings)
    client = TestClient(app)

    response = client.get("/health")
    assert response.status_code == 200
    parsed = HealthResponse.model_validate(response.json())
    assert parsed.status == "ok"
    assert parsed.api_version == "v1"
    assert parsed.speech_to_text.configured is False
    assert parsed.speech_to_text.credentials_present is False
    assert parsed.text_to_speech.configured is False
    assert parsed.text_to_speech.credentials_present is False
    assert parsed.auth.configured is False
    assert parsed.auth.credentials_present is False


def test_health_reports_ready_when_providers_configured():
    app = create_app(Settings())
    app.dependency_overrides[get_stt_provider] = lambda: ReadySttProvider()
    app.dependency_overrides[get_tts_provider] = lambda: ReadyTtsProvider()
    client = TestClient(app)

    response = client.get("/health")
    assert response.status_code == 200
    parsed = HealthResponse.model_validate(response.json())
    assert parsed.speech_to_text.configured is True
    assert parsed.text_to_speech.configured is True
