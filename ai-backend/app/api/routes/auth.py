import logging

from fastapi import APIRouter, Depends, HTTPException
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.api.dependencies import get_auth_service, get_current_user, get_db_session
from app.db.models import UserAccount
from app.models.schemas import (
    AuthSessionResponse,
    ErrorResponse,
    ForgotPasswordRequest,
    ForgotPasswordResponse,
    LoginRequest,
    LogoutRequest,
    LogoutResponse,
    RefreshTokenRequest,
    RegisterRequest,
    UserProfileSchema,
    UserReplySessionSummarySchema,
)
from app.services.auth import AuthService, AuthServiceError, _ensure_utc

logger = logging.getLogger("flowbridge.auth")

router = APIRouter(prefix="/api/v1/auth", tags=["auth"])
_optional_bearer = HTTPBearer(auto_error=False)


def _raise_auth_http(exc: AuthServiceError) -> HTTPException:
    return HTTPException(
        status_code=exc.status_code,
        detail=ErrorResponse(
            error_code=exc.error_code,
            message=exc.message,
            detail=exc.detail,
        ).model_dump(),
    )


@router.post(
    "/register",
    response_model=AuthSessionResponse,
    status_code=201,
    responses={
        409: {"model": ErrorResponse},
        422: {"model": ErrorResponse},
        503: {"model": ErrorResponse},
    },
)
def register(
    payload: RegisterRequest,
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> AuthSessionResponse:
    try:
        session = auth_service.register_user(
            db=db,
            display_name=payload.display_name,
            email=payload.email,
            password=payload.password,
            confirm_password=payload.confirm_password,
        )
        logger.info("Registered new account user_id=%s", session.user.id[:8])
        return session
    except AuthServiceError as exc:
        raise _raise_auth_http(exc) from exc


@router.post(
    "/login",
    response_model=AuthSessionResponse,
    responses={
        401: {"model": ErrorResponse},
        422: {"model": ErrorResponse},
        503: {"model": ErrorResponse},
    },
)
def login(
    payload: LoginRequest,
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> AuthSessionResponse:
    try:
        session = auth_service.login_user(
            db=db,
            email=payload.email,
            password=payload.password,
        )
        logger.info("Authenticated login user_id=%s", session.user.id[:8])
        return session
    except AuthServiceError as exc:
        raise _raise_auth_http(exc) from exc


@router.post(
    "/refresh",
    response_model=AuthSessionResponse,
    responses={
        401: {"model": ErrorResponse},
        503: {"model": ErrorResponse},
    },
)
def refresh_tokens(
    payload: RefreshTokenRequest,
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> AuthSessionResponse:
    try:
        return auth_service.refresh_session(db=db, raw_refresh_token=payload.refresh_token)
    except AuthServiceError as exc:
        raise _raise_auth_http(exc) from exc


@router.post(
    "/logout",
    response_model=LogoutResponse,
    responses={503: {"model": ErrorResponse}},
)
def logout(
    payload: LogoutRequest = LogoutRequest(),
    credentials: HTTPAuthorizationCredentials | None = Depends(_optional_bearer),
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> LogoutResponse:
    user_id: str | None = None
    if credentials is not None and credentials.scheme.lower() == "bearer":
        try:
            user_id = auth_service.decode_access_token(credentials.credentials)
        except AuthServiceError:
            user_id = None

    try:
        auth_service.logout(db=db, user_id=user_id, raw_refresh_token=payload.refresh_token)
        return LogoutResponse(logged_out=True)
    except AuthServiceError as exc:
        raise _raise_auth_http(exc) from exc


@router.get(
    "/me",
    response_model=UserProfileSchema,
    responses={401: {"model": ErrorResponse}, 503: {"model": ErrorResponse}},
)
def get_me(current_user: UserAccount = Depends(get_current_user)) -> UserProfileSchema:
    return UserProfileSchema(
        id=current_user.id,
        display_name=current_user.display_name,
        email=current_user.email,
        created_at=_ensure_utc(current_user.created_at),
    )


@router.get(
    "/sessions",
    response_model=list[UserReplySessionSummarySchema],
    responses={401: {"model": ErrorResponse}, 503: {"model": ErrorResponse}},
)
def list_my_sessions(
    current_user: UserAccount = Depends(get_current_user),
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> list[UserReplySessionSummarySchema]:
    records = auth_service.list_user_reply_sessions(db=db, user_id=current_user.id)
    return [
        UserReplySessionSummarySchema(
            reply_session_id=rec.reply_session_id,
            status=rec.status,
            created_at=_ensure_utc(rec.created_at),
            updated_at=_ensure_utc(rec.updated_at),
        )
        for rec in records
    ]


@router.post(
    "/forgot-password",
    response_model=ForgotPasswordResponse,
    responses={422: {"model": ErrorResponse}, 503: {"model": ErrorResponse}},
)
def forgot_password(
    payload: ForgotPasswordRequest,
    auth_service: AuthService = Depends(get_auth_service),
) -> ForgotPasswordResponse:
    try:
        result = auth_service.request_password_reset(payload.email)
    except AuthServiceError as exc:
        raise _raise_auth_http(exc) from exc

    # Honest architectural boundary: reset email delivery is not configured yet.
    raise HTTPException(
        status_code=503,
        detail=ErrorResponse(
            error_code="PASSWORD_RESET_UNAVAILABLE",
            message=result.message,
        ).model_dump(),
    )
