from abc import ABC, abstractmethod
import base64

from app.config import Settings
from app.models.schemas import IntegrationReadiness, TtsAudioMetadataSchema
from app.services.speech_to_text import (
    IntegrationNotConfiguredError,
    ProviderTimeoutError,
    ProviderUnavailableError,
)
from app.utils.audio import EXPECTED_SAMPLE_RATE_HZ


class TextToSpeechProvider(ABC):
    """Provider abstraction for synthesizing intermediate TTS audio for Wispr Flow."""

    @abstractmethod
    def readiness(self) -> IntegrationReadiness:
        """Report non-secret configuration readiness."""

    @abstractmethod
    def synthesize(
        self,
        text: str,
        language_code: str,
        voice_name: str,
        speaking_rate: float,
        timeout_seconds: float,
    ) -> TtsAudioMetadataSchema:
        """Synthesize WAV audio bytes from intermediate transcript text."""


class GoogleCloudTextToSpeechProvider(TextToSpeechProvider):
    """Google Cloud Text-to-Speech integration."""

    def __init__(self, settings: Settings):
        self._settings = settings

    def readiness(self) -> IntegrationReadiness:
        creds_ready = self._settings.has_valid_google_credentials_file()
        if not creds_ready:
            return IntegrationReadiness(
                provider="google_cloud_text_to_speech",
                configured=False,
                credentials_present=False,
                detail="NOT CONFIGURED — Supply GOOGLE_APPLICATION_CREDENTIALS to enable Google TTS.",
            )
        return IntegrationReadiness(
            provider="google_cloud_text_to_speech",
            configured=True,
            credentials_present=True,
            detail="Configured for LINEAR16 WAV synthesis.",
        )

    def synthesize(
        self,
        text: str,
        language_code: str,
        voice_name: str,
        speaking_rate: float,
        timeout_seconds: float,
    ) -> TtsAudioMetadataSchema:
        if not self._settings.has_valid_google_credentials_file():
            raise IntegrationNotConfiguredError(
                "Google Cloud Text-to-Speech credentials are not configured.",
            )
        if not text or not text.strip():
            raise ValueError("Cannot synthesize empty transcription text.")

        try:
            from google.api_core.exceptions import DeadlineExceeded, GoogleAPIError
            from google.cloud import texttospeech
        except ImportError as exc:
            raise ProviderUnavailableError(
                "google-cloud-texttospeech package is not installed in the backend environment.",
            ) from exc

        try:
            client = texttospeech.TextToSpeechClient.from_service_account_file(
                self._settings.google_application_credentials,
            )
            synthesis_input = texttospeech.SynthesisInput(text=text.strip())
            voice = texttospeech.VoiceSelectionParams(
                language_code=language_code,
                name=voice_name,
            )
            audio_config = texttospeech.AudioConfig(
                audio_encoding=texttospeech.AudioEncoding.LINEAR16,
                sample_rate_hertz=EXPECTED_SAMPLE_RATE_HZ,
                speaking_rate=speaking_rate,
            )
            response = client.synthesize_speech(
                input=synthesis_input,
                voice=voice,
                audio_config=audio_config,
                timeout=timeout_seconds,
            )
        except DeadlineExceeded as exc:
            raise ProviderTimeoutError("Google Text-to-Speech request timed out.") from exc
        except GoogleAPIError as exc:
            raise ProviderUnavailableError(
                f"Google Text-to-Speech provider error: {exc.message or 'API failure'}",
            ) from exc
        except TimeoutError as exc:
            raise ProviderTimeoutError("Google Text-to-Speech request timed out.") from exc
        except Exception as exc:
            raise ProviderUnavailableError(
                "Unexpected error calling Google Text-to-Speech.",
            ) from exc

        audio_bytes = response.audio_content
        if not audio_bytes:
            raise ProviderUnavailableError("Google Text-to-Speech returned empty audio content.")

        encoded = base64.b64encode(audio_bytes).decode("ascii")
        return TtsAudioMetadataSchema(
            audio_base64=encoded,
            audio_format="LINEAR16_WAV",
            mime_type="audio/wav",
            sample_rate_hz=EXPECTED_SAMPLE_RATE_HZ,
            byte_size=len(audio_bytes),
            language_code=language_code,
            voice_name=voice_name,
            speaking_rate=speaking_rate,
            provider="google_cloud_text_to_speech",
        )
