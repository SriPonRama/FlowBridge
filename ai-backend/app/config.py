from functools import lru_cache
from pathlib import Path
from typing import List

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Runtime configuration loaded from environment variables or optional .env file."""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    api_title: str = "FlowBridge AI Speech Backend"
    api_version: str = "v1"
    app_version: str = "0.4.0-phase-d"

    google_application_credentials: str | None = Field(default=None)
    google_cloud_project: str | None = Field(default=None)

    google_stt_language_code: str = Field(default="en-US")
    google_tts_language_code: str = Field(default="en-US")
    google_tts_voice_name: str = Field(default="en-US-Standard-C")
    google_tts_speaking_rate: float = Field(default=1.0, ge=0.25, le=4.0)

    # Matches :shared WavAudioSpec (44-byte header + 60s * 32,000 B/s = 1,920,044 B)
    max_audio_file_size: int = Field(default=1_920_044, gt=44)
    max_audio_duration_seconds: int = Field(default=60, gt=0, le=300)
    min_audio_duration_ms: int = Field(default=300, ge=50)

    api_host: str = Field(default="127.0.0.1")
    api_port: int = Field(default=8000, ge=1, le=65535)
    allowed_origins: str = Field(default="http://localhost:3000,http://127.0.0.1:8000")

    provider_timeout_seconds: float = Field(default=15.0, gt=0.5, le=120.0)

    @field_validator("google_application_credentials", "google_cloud_project", mode="before")
    @classmethod
    def _empty_string_to_none(cls, value: str | None) -> str | None:
        if isinstance(value, str) and not value.strip():
            return None
        return value

    @property
    def trusted_origins(self) -> List[str]:
        return [origin.strip() for origin in self.allowed_origins.split(",") if origin.strip()]

    def has_valid_google_credentials_file(self) -> bool:
        if not self.google_application_credentials:
            return False
        cred_path = Path(self.google_application_credentials)
        return cred_path.is_file()


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()
