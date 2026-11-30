from collections.abc import Generator

from fastapi import Depends, HTTPException, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.config import Settings, get_settings
from app.db.models import UserAccount
from app.models.schemas import ErrorResponse
from app.services.auth import AuthService, AuthServiceError

_bearer_scheme = HTTPBearer(auto_error=False)


def get_auth_service(settings: Settings = Depends(get_settings)) -> AuthService:
    return AuthService(settings)


def get_db_session(
    request: Request,
    settings: Settings = Depends(get_settings),
) -> Generator[Session, None, None]:
    session_factory = getattr(request.app.state, "db_session_factory", None)
    if session_factory is None or not settings.has_valid_auth_config():
        raise HTTPException(
            status_code=503,
            detail=ErrorResponse(
                error_code="AUTH_NOT_CONFIGURED",
                message="Authentication database or signing secret is not configured.",
                detail="Configure DATABASE_URL and AUTH_TOKEN_SECRET (>= 32 characters).",
            ).model_dump(),
        )
    db = session_factory()
    try:
        yield db
    finally:
        db.close()


def get_optional_db_session(request: Request) -> Session | None:
    session_factory = getattr(request.app.state, "db_session_factory", None)
    if session_factory is None:
        return None
    return session_factory()


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(_bearer_scheme),
    auth_service: AuthService = Depends(get_auth_service),
    db: Session = Depends(get_db_session),
) -> UserAccount:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise HTTPException(
            status_code=401,
            detail=ErrorResponse(
                error_code="AUTHENTICATION_REQUIRED",
                message="Authentication required. Please log in.",
            ).model_dump(),
        )

    try:
        user_id = auth_service.decode_access_token(credentials.credentials)
    except AuthServiceError as exc:
        raise HTTPException(
            status_code=exc.status_code,
            detail=ErrorResponse(
                error_code=exc.error_code,
                message=exc.message,
                detail=exc.detail,
            ).model_dump(),
        ) from exc

    user = db.get(UserAccount, user_id)
    if user is None or not user.is_active:
        raise HTTPException(
            status_code=401,
            detail=ErrorResponse(
                error_code="INVALID_ACCESS_TOKEN",
                message="Account session is no longer valid.",
            ).model_dump(),
        )
    return user
