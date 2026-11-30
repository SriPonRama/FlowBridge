import logging

from fastapi import APIRouter, Depends, File, Form, HTTPException, UploadFile
from sqlalchemy.orm import Session

from app.api.dependencies import get_auth_service, get_current_user, get_db_session
from app.api.routes.health import get_stt_provider, get_tts_provider
from app.config import Settings, get_settings
from app.db.models import UserAccount
from app.models.schemas import (
    AudioMetadataSchema,
    ErrorResponse,
    ProcessSpeechResponse,
    SpeechProcessingStatus,
)
from app.services.audio_validation import AudioValidationError, validate_wav_bytes
from app.services.auth import AuthService, AuthServiceError
from app.services.speech_to_text import (
    EmptyTranscriptError,
    IntegrationNotConfiguredError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    SpeechToTextProvider,
)
from app.services.text_to_speech import TextToSpeechProvider
from app.utils.audio import private_temp_wav_file

logger = logging.getLogger("flowbridge.speech")

router = APIRouter(prefix="/api/v1/speech", tags=["speech"])


@router.post(
    "/process",
    response_model=ProcessSpeechResponse,
    responses={
        400: {"model": ErrorResponse},
        401: {"model": ErrorResponse},
        403: {"model": ErrorResponse},
        413: {"model": ErrorResponse},
        422: {"model": ErrorResponse},
        502: {"model": ErrorResponse},
        503: {"model": ErrorResponse},
        504: {"model": ErrorResponse},
    },
)
async def process_speech(
    reply_session_id: str = Form(...),
    audio_file: UploadFile = File(...),
    current_user: UserAccount = Depends(get_current_user),
    db: Session = Depends(get_db_session),
    auth_service: AuthService = Depends(get_auth_service),
    settings: Settings = Depends(get_settings),
    stt_provider: SpeechToTextProvider = Depends(get_stt_provider),
    tts_provider: TextToSpeechProvider = Depends(get_tts_provider),
) -> ProcessSpeechResponse:
    session_id = reply_session_id.strip()
    if not session_id:
        raise HTTPException(
            status_code=422,
            detail=ErrorResponse(
                error_code="MISSING_SESSION_ID",
                message="reply_session_id must not be blank.",
            ).model_dump(),
        )

    # Enforce server-side account ownership before processing any session audio.
    try:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="PROCESSING",
        )
    except AuthServiceError as exc:
        raise HTTPException(
            status_code=exc.status_code,
            detail=ErrorResponse(
                error_code=exc.error_code,
                message=exc.message,
                reply_session_id=session_id,
            ).model_dump(),
        ) from exc

    # Read at most max_audio_file_size + 1 bytes so oversized uploads cannot exhaust memory.
    raw_bytes = await audio_file.read(settings.max_audio_file_size + 1)
    await audio_file.close()

    try:
        parsed_header = validate_wav_bytes(raw_bytes, settings)
    except AudioValidationError as exc:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="REJECTED",
        )
        logger.warning(
            "Rejected audio upload session=%s code=%s size=%d",
            session_id,
            exc.error_code,
            len(raw_bytes),
        )
        raise HTTPException(
            status_code=exc.status_code,
            detail=ErrorResponse(
                error_code=exc.error_code,
                message=exc.message,
                reply_session_id=session_id,
            ).model_dump(),
        ) from exc

    logger.info(
        "Validated WAV upload session=%s bytes=%d duration_ms=%d",
        session_id,
        parsed_header.total_byte_size,
        parsed_header.duration_millis,
    )

    try:
        with private_temp_wav_file(raw_bytes) as temp_wav_path:
            transcription = stt_provider.transcribe(
                wav_path=temp_wav_path,
                language_code=settings.google_stt_language_code,
                timeout_seconds=settings.provider_timeout_seconds,
            )
            tts_audio = tts_provider.synthesize(
                text=transcription.transcript,
                language_code=settings.google_tts_language_code,
                voice_name=settings.google_tts_voice_name,
                speaking_rate=settings.google_tts_speaking_rate,
                timeout_seconds=settings.provider_timeout_seconds,
            )
    except IntegrationNotConfiguredError as exc:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="INTEGRATION_NOT_CONFIGURED",
        )
        logger.warning("Speech provider not configured session=%s", session_id)
        raise HTTPException(
            status_code=503,
            detail=ErrorResponse(
                error_code="INTEGRATION_NOT_CONFIGURED",
                message=exc.message,
                reply_session_id=session_id,
                detail="Supply valid credentials for the configured STT/TTS providers to enable speech bridging.",
            ).model_dump(),
        ) from exc
    except EmptyTranscriptError as exc:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="EMPTY_TRANSCRIPT",
        )
        raise HTTPException(
            status_code=422,
            detail=ErrorResponse(
                error_code="EMPTY_TRANSCRIPT",
                message=exc.message,
                reply_session_id=session_id,
            ).model_dump(),
        ) from exc
    except ProviderTimeoutError as exc:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="PROVIDER_TIMEOUT",
        )
        raise HTTPException(
            status_code=504,
            detail=ErrorResponse(
                error_code="PROVIDER_TIMEOUT",
                message=exc.message,
                reply_session_id=session_id,
            ).model_dump(),
        ) from exc
    except ProviderUnavailableError as exc:
        auth_service.verify_or_claim_reply_session(
            db=db,
            user_id=current_user.id,
            reply_session_id=session_id,
            status="PROVIDER_UNAVAILABLE",
        )
        raise HTTPException(
            status_code=502,
            detail=ErrorResponse(
                error_code="PROVIDER_UNAVAILABLE",
                message=exc.message,
                reply_session_id=session_id,
            ).model_dump(),
        ) from exc

    auth_service.verify_or_claim_reply_session(
        db=db,
        user_id=current_user.id,
        reply_session_id=session_id,
        status=SpeechProcessingStatus.AI_BRIDGED_READY_FOR_WISPR.value,
    )

    return ProcessSpeechResponse(
        reply_session_id=session_id,
        status=SpeechProcessingStatus.AI_BRIDGED_READY_FOR_WISPR,
        audio_metadata=AudioMetadataSchema(
            reply_session_id=session_id,
            total_byte_size=parsed_header.total_byte_size,
            pcm_byte_size=parsed_header.pcm_byte_size,
            sample_rate_hz=parsed_header.sample_rate_hz,
            channel_count=parsed_header.channel_count,
            bits_per_sample=parsed_header.bits_per_sample,
            duration_millis=parsed_header.duration_millis,
        ),
        transcription=transcription,
        tts_audio=tts_audio,
    )
