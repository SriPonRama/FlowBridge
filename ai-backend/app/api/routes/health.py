from fastapi import APIRouter, Depends

from app.config import Settings, get_settings
from app.models.schemas import HealthResponse
from app.services.speech_to_text import GoogleCloudSpeechToTextProvider, SpeechToTextProvider
from app.services.text_to_speech import GoogleCloudTextToSpeechProvider, TextToSpeechProvider

router = APIRouter(tags=["health"])


def get_stt_provider(settings: Settings = Depends(get_settings)) -> SpeechToTextProvider:
    return GoogleCloudSpeechToTextProvider(settings)


def get_tts_provider(settings: Settings = Depends(get_settings)) -> TextToSpeechProvider:
    return GoogleCloudTextToSpeechProvider(settings)


@router.get("/health", response_model=HealthResponse)
def health_check(
    settings: Settings = Depends(get_settings),
    stt_provider: SpeechToTextProvider = Depends(get_stt_provider),
    tts_provider: TextToSpeechProvider = Depends(get_tts_provider),
) -> HealthResponse:
    return HealthResponse(
        status="ok",
        api_version=settings.api_version,
        app_version=settings.app_version,
        speech_to_text=stt_provider.readiness(),
        text_to_speech=tts_provider.readiness(),
    )
