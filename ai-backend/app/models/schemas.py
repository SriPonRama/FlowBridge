from datetime import datetime
from enum import Enum
from typing import Optional

from pydantic import BaseModel, Field


class IntegrationReadiness(BaseModel):
    provider: str
    configured: bool
    credentials_present: bool
    detail: str


class HealthResponse(BaseModel):
    status: str = "ok"
    service: str = "flowbridge-ai-backend"
    api_version: str
    app_version: str
    speech_to_text: IntegrationReadiness
    text_to_speech: IntegrationReadiness
    auth: IntegrationReadiness


class SpeechProcessingStatus(str, Enum):
    AI_BRIDGED_READY_FOR_WISPR = "AI_BRIDGED_READY_FOR_WISPR"
    REJECTED = "REJECTED"
    INTEGRATION_NOT_CONFIGURED = "INTEGRATION_NOT_CONFIGURED"
    FAILED = "FAILED"


class AudioMetadataSchema(BaseModel):
    reply_session_id: str = Field(..., min_length=1)
    mime_type: str = "audio/wav"
    total_byte_size: int = Field(..., gt=44)
    pcm_byte_size: int = Field(..., gt=0)
    sample_rate_hz: int = 16_000
    channel_count: int = 1
    bits_per_sample: int = 16
    duration_millis: int = Field(..., ge=0)


class TranscriptionResultSchema(BaseModel):
    transcript: str
    language_code: str
    confidence: Optional[float] = None
    provider: str = "google_cloud_speech_to_text"
    is_intermediate_verbatim: bool = True


class TtsAudioMetadataSchema(BaseModel):
    audio_base64: str
    audio_format: str = "LINEAR16_WAV"
    mime_type: str = "audio/wav"
    sample_rate_hz: int = 16_000
    byte_size: int = Field(..., gt=0)
    language_code: str
    voice_name: str
    speaking_rate: float
    provider: str = "google_cloud_text_to_speech"


class ProcessSpeechResponse(BaseModel):
    reply_session_id: str
    status: SpeechProcessingStatus
    audio_metadata: AudioMetadataSchema
    transcription: TranscriptionResultSchema
    tts_audio: TtsAudioMetadataSchema
    next_stage: str = "WISPR_FLOW_PHASE_E"


class RegisterRequest(BaseModel):
    display_name: str = Field(..., min_length=2, max_length=60)
    email: str = Field(..., min_length=3, max_length=254)
    password: str = Field(..., min_length=8, max_length=128)
    confirm_password: str = Field(..., min_length=8, max_length=128)


class LoginRequest(BaseModel):
    email: str = Field(..., min_length=3, max_length=254)
    password: str = Field(..., min_length=1, max_length=128)


class RefreshTokenRequest(BaseModel):
    refresh_token: str = Field(..., min_length=16, max_length=512)


class LogoutRequest(BaseModel):
    refresh_token: Optional[str] = Field(default=None, max_length=512)


class ForgotPasswordRequest(BaseModel):
    email: str = Field(..., min_length=3, max_length=254)


class ForgotPasswordResponse(BaseModel):
    supported: bool = False
    message: str


class UserProfileSchema(BaseModel):
    id: str
    display_name: str
    email: str
    created_at: datetime


class AuthSessionResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "Bearer"
    access_expires_at_epoch_sec: int
    refresh_expires_at_epoch_sec: int
    user: UserProfileSchema


class LogoutResponse(BaseModel):
    logged_out: bool = True


class UserReplySessionSummarySchema(BaseModel):
    reply_session_id: str
    status: str
    created_at: datetime
    updated_at: datetime


class ErrorResponse(BaseModel):
    error_code: str
    message: str
    reply_session_id: Optional[str] = None
    detail: Optional[str] = None
