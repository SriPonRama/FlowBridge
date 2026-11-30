from abc import ABC, abstractmethod
from pathlib import Path

from app.config import Settings
from app.models.schemas import IntegrationReadiness, TranscriptionResultSchema
from app.utils.audio import EXPECTED_CHANNEL_COUNT, EXPECTED_SAMPLE_RATE_HZ


class IntegrationNotConfiguredError(Exception):
    """Raised when required Google Cloud credentials are missing or invalid."""

    def __init__(self, message: str):
        super().__init__(message)
        self.message = message


class ProviderTimeoutError(Exception):
    """Raised when an upstream AI provider times out."""

    def __init__(self, message: str):
        super().__init__(message)
        self.message = message


class ProviderUnavailableError(Exception):
    """Raised when an upstream AI provider fails or is unreachable."""

    def __init__(self, message: str):
        super().__init__(message)
        self.message = message


class EmptyTranscriptError(Exception):
    """Raised when Speech-to-Text returns no recognizable speech."""

    def __init__(self, message: str = "No speech could be transcribed from the uploaded audio."):
        super().__init__(message)
        self.message = message


class SpeechToTextProvider(ABC):
    """Provider abstraction for intermediate verbatim speech recognition."""

    @abstractmethod
    def readiness(self) -> IntegrationReadiness:
        """Report non-secret configuration readiness."""

    @abstractmethod
    def transcribe(
        self,
        wav_path: Path,
        language_code: str,
        timeout_seconds: float,
    ) -> TranscriptionResultSchema:
        """Transcribe a validated 16kHz mono 16-bit PCM WAV file into intermediate text."""


class GoogleCloudSpeechToTextProvider(SpeechToTextProvider):
    """
    Google Cloud Speech-to-Text integration.
    Produces an intermediate verbatim transcript for downstream Google TTS -> Wispr Flow.
    """

    def __init__(self, settings: Settings):
        self._settings = settings

    def readiness(self) -> IntegrationReadiness:
        creds_ready = self._settings.has_valid_google_credentials_file()
        if not creds_ready:
            return IntegrationReadiness(
                provider="google_cloud_speech_to_text",
                configured=False,
                credentials_present=False,
                detail="NOT CONFIGURED — Supply GOOGLE_APPLICATION_CREDENTIALS to enable Google STT.",
            )
        return IntegrationReadiness(
            provider="google_cloud_speech_to_text",
            configured=True,
            credentials_present=True,
            detail="Configured for intermediate 16kHz LINEAR16 transcription.",
        )

    def transcribe(
        self,
        wav_path: Path,
        language_code: str,
        timeout_seconds: float,
    ) -> TranscriptionResultSchema:
        if not self._settings.has_valid_google_credentials_file():
            raise IntegrationNotConfiguredError(
                "Google Cloud Speech-to-Text credentials are not configured.",
            )

        try:
            from google.api_core.exceptions import DeadlineExceeded, GoogleAPIError
            from google.cloud import speech
        except ImportError as exc:
            raise ProviderUnavailableError(
                "google-cloud-speech package is not installed in the backend environment.",
            ) from exc

        try:
            client = speech.SpeechClient.from_service_account_file(
                self._settings.google_application_credentials,
            )
            audio = speech.RecognitionAudio(content=wav_path.read_bytes())
            config = speech.RecognitionConfig(
                encoding=speech.RecognitionConfig.AudioEncoding.LINEAR16,
                sample_rate_hertz=EXPECTED_SAMPLE_RATE_HZ,
                audio_channel_count=EXPECTED_CHANNEL_COUNT,
                language_code=language_code,
            )
            response = client.recognize(
                config=config,
                audio=audio,
                timeout=timeout_seconds,
            )
        except DeadlineExceeded as exc:
            raise ProviderTimeoutError("Google Speech-to-Text request timed out.") from exc
        except GoogleAPIError as exc:
            raise ProviderUnavailableError(
                f"Google Speech-to-Text provider error: {exc.message or 'API failure'}",
            ) from exc
        except TimeoutError as exc:
            raise ProviderTimeoutError("Google Speech-to-Text request timed out.") from exc
        except Exception as exc:
            raise ProviderUnavailableError(
                "Unexpected error calling Google Speech-to-Text.",
            ) from exc

        transcript_parts: list[str] = []
        confidences: list[float] = []
        for result in response.results:
            if result.alternatives:
                alt = result.alternatives[0]
                if alt.transcript and alt.transcript.strip():
                    transcript_parts.append(alt.transcript.strip())
                    if alt.confidence:
                        confidences.append(float(alt.confidence))

        transcript = " ".join(transcript_parts).strip()
        if not transcript:
            raise EmptyTranscriptError()

        avg_confidence = sum(confidences) / len(confidences) if confidences else None
        return TranscriptionResultSchema(
            transcript=transcript,
            language_code=language_code,
            confidence=avg_confidence,
            provider="google_cloud_speech_to_text",
            is_intermediate_verbatim=True,
        )
