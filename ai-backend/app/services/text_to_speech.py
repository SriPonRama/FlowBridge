from abc import ABC, abstractmethod
import base64

from app.config import Settings
from app.models.schemas import IntegrationReadiness, TtsAudioMetadataSchema
from app.services.gemini_common import GeminiClientFactory, create_gemini_client, map_gemini_exception
from app.services.speech_to_text import (
    IntegrationNotConfiguredError,
    ProviderTimeoutError,
    ProviderUnavailableError,
)
from app.utils.audio import (
    AudioNormalizationError,
    EXPECTED_SAMPLE_RATE_HZ,
    normalize_tts_audio_to_canonical_wav,
)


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


def _extract_gemini_audio_payload(interaction: object) -> tuple[bytes, str | None]:
    output_audio = getattr(interaction, "output_audio", None)
    if output_audio is not None:
        raw = output_audio.get("data") if isinstance(output_audio, dict) else getattr(output_audio, "data", None)
        mime = (
            output_audio.get("mime_type")
            if isinstance(output_audio, dict)
            else getattr(output_audio, "mime_type", None)
        )
        decoded = _decode_audio_field(raw)
        if decoded:
            return decoded, mime

    outputs = getattr(interaction, "outputs", None)
    if isinstance(outputs, (list, tuple)):
        for item in outputs:
            item_type = item.get("type") if isinstance(item, dict) else getattr(item, "type", None)
            raw = item.get("data") if isinstance(item, dict) else getattr(item, "data", None)
            mime = item.get("mime_type") if isinstance(item, dict) else getattr(item, "mime_type", None)
            if item_type == "audio" or raw is not None:
                decoded = _decode_audio_field(raw)
                if decoded:
                    return decoded, mime

    raise ProviderUnavailableError("Gemini Text-to-Speech returned empty audio content.")


def _decode_audio_field(raw: object) -> bytes:
    if isinstance(raw, (bytes, bytearray)):
        return bytes(raw)
    if isinstance(raw, str) and raw.strip():
        try:
            return base64.b64decode(raw.strip(), validate=True)
        except Exception as exc:
            raise ProviderUnavailableError("Gemini Text-to-Speech returned invalid base64 audio.") from exc
    return b""


class GeminiTextToSpeechProvider(TextToSpeechProvider):
    """
    Google AI Studio / Gemini Developer API Text-to-Speech integration.
    Normalizes returned WAV/PCM audio into canonical 16kHz mono 16-bit PCM RIFF/WAV.
    """

    def __init__(
        self,
        settings: Settings,
        client_factory: GeminiClientFactory | None = None,
    ):
        self._settings = settings
        self._client_factory = client_factory or create_gemini_client

    def readiness(self) -> IntegrationReadiness:
        if not self._settings.has_valid_gemini_api_key():
            return IntegrationReadiness(
                provider="gemini_text_to_speech",
                configured=False,
                credentials_present=False,
                detail="NOT CONFIGURED — Supply GEMINI_API_KEY to enable Gemini TTS.",
            )
        return IntegrationReadiness(
            provider="gemini_text_to_speech",
            configured=True,
            credentials_present=True,
            detail=(
                f"Configured for Gemini ({self._settings.gemini_tts_model}, "
                f"voice={self._settings.gemini_tts_voice_name})."
            ),
        )

    def synthesize(
        self,
        text: str,
        language_code: str,
        voice_name: str,
        speaking_rate: float,
        timeout_seconds: float,
    ) -> TtsAudioMetadataSchema:
        if not self._settings.has_valid_gemini_api_key():
            raise IntegrationNotConfiguredError("Gemini Text-to-Speech API key is not configured.")
        if not text or not text.strip():
            raise ValueError("Cannot synthesize empty transcription text.")

        try:
            client = self._client_factory(self._settings, timeout_seconds)
        except ImportError as exc:
            raise ProviderUnavailableError(
                "google-genai package is not installed in the backend environment.",
            ) from exc

        # Gemini TTS does not use Cloud TTS speaking_rate; style & voice are configured via settings.
        selected_voice = self._settings.gemini_tts_voice_name
        try:
            interaction = client.interactions.create(
                model=self._settings.gemini_tts_model,
                input=[
                    {
                        "type": "user_input",
                        "content": [
                            {
                                "type": "text",
                                "text": text.strip(),
                                "annotations": [
                                    {
                                        "type": "speech_metadata",
                                        "style": self._settings.gemini_tts_style,
                                    }
                                ],
                            }
                        ],
                    }
                ],
                response_format={"type": "audio"},
                generation_config={
                    "speech_config": [{"voice": selected_voice}],
                },
                store=not self._settings.gemini_stateless_store,
                timeout=timeout_seconds,
            )
        except Exception as exc:
            secret = (self._settings.gemini_api_key,) if self._settings.gemini_api_key else ()
            raise map_gemini_exception(exc, "Gemini Text-to-Speech", secret_values=secret) from exc

        raw_audio, raw_mime = _extract_gemini_audio_payload(interaction)
        try:
            normalized = normalize_tts_audio_to_canonical_wav(
                raw_bytes=raw_audio,
                mime_type=raw_mime,
                max_audio_file_size=self._settings.max_audio_file_size,
                max_audio_duration_seconds=self._settings.max_audio_duration_seconds,
            )
        except AudioNormalizationError as exc:
            raise ProviderUnavailableError(f"Gemini Text-to-Speech returned invalid audio: {exc}") from exc

        encoded = base64.b64encode(normalized.wav_bytes).decode("ascii")
        return TtsAudioMetadataSchema(
            audio_base64=encoded,
            audio_format="LINEAR16_WAV",
            mime_type="audio/wav",
            sample_rate_hz=EXPECTED_SAMPLE_RATE_HZ,
            byte_size=len(normalized.wav_bytes),
            language_code=language_code,
            voice_name=selected_voice,
            speaking_rate=1.0,
            provider="gemini_text_to_speech",
        )


def build_tts_provider(settings: Settings) -> TextToSpeechProvider:
    """Instantiate the configured Text-to-Speech provider independently of STT."""
    if settings.tts_provider == "gemini":
        return GeminiTextToSpeechProvider(settings)
    if settings.tts_provider == "google_cloud":
        return GoogleCloudTextToSpeechProvider(settings)
    raise ValueError(f"Unsupported TTS_PROVIDER: {settings.tts_provider}")
