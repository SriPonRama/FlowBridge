from datetime import datetime, timedelta, timezone
import hashlib
import secrets
import uuid

from argon2 import PasswordHasher, Type as Argon2Type
from argon2.exceptions import InvalidHashError, VerifyMismatchError
from email_validator import EmailNotValidError, validate_email
import jwt
from jwt import ExpiredSignatureError, InvalidTokenError
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.db.models import RefreshTokenRecord, UserAccount, UserReplySessionRecord
from app.models.schemas import (
    AuthSessionResponse,
    ForgotPasswordResponse,
    IntegrationReadiness,
    UserProfileSchema,
)


class AuthServiceError(Exception):
    def __init__(self, status_code: int, error_code: str, message: str, detail: str | None = None):
        self.status_code = status_code
        self.error_code = error_code
        self.message = message
        self.detail = detail
        super().__init__(message)


def _utc_now() -> datetime:
    return datetime.now(timezone.utc)


def _ensure_utc(dt: datetime) -> datetime:
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


class AuthService:
    """
    Production authentication service backed by Argon2id password hashing,
    short-lived HS256 JWT access tokens, and SHA-256 hashed rotating refresh tokens.
    Never logs passwords or raw tokens.
    """

    def __init__(self, settings: Settings):
        self._settings = settings
        self._password_hasher = PasswordHasher(type=Argon2Type.ID)

    def readiness(self) -> IntegrationReadiness:
        if self._settings.has_valid_auth_config():
            return IntegrationReadiness(
                provider="flowbridge_jwt_argon2id",
                configured=True,
                credentials_present=True,
                detail="Authentication configured with DATABASE_URL and signing secret.",
            )
        return IntegrationReadiness(
            provider="flowbridge_jwt_argon2id",
            configured=False,
            credentials_present=False,
            detail="NOT CONFIGURED — Supply DATABASE_URL and AUTH_TOKEN_SECRET (>= 32 chars).",
        )

    def normalize_and_validate_email(self, raw_email: str) -> str:
        candidate = raw_email.strip()
        try:
            validated = validate_email(candidate, check_deliverability=False)
            return validated.normalized.lower()
        except EmailNotValidError as exc:
            raise AuthServiceError(
                status_code=422,
                error_code="INVALID_EMAIL",
                message="Please enter a valid email address.",
            ) from exc

    def hash_password(self, password: str) -> str:
        return self._password_hasher.hash(password)

    def verify_password(self, plain_password: str, stored_hash: str) -> tuple[bool, bool]:
        try:
            self._password_hasher.verify(stored_hash, plain_password)
            needs_rehash = self._password_hasher.check_needs_rehash(stored_hash)
            return True, needs_rehash
        except (VerifyMismatchError, InvalidHashError):
            return False, False

    def register_user(
        self,
        db: Session,
        display_name: str,
        email: str,
        password: str,
        confirm_password: str,
    ) -> AuthSessionResponse:
        self._require_configured()

        clean_name = display_name.strip()
        if len(clean_name) < 2 or len(clean_name) > 60:
            raise AuthServiceError(
                status_code=422,
                error_code="INVALID_DISPLAY_NAME",
                message="Display name must be between 2 and 60 characters.",
            )

        normalized_email = self.normalize_and_validate_email(email)
        self._validate_password_policy(password)
        if password != confirm_password:
            raise AuthServiceError(
                status_code=422,
                error_code="PASSWORD_MISMATCH",
                message="Passwords do not match.",
            )

        existing = db.scalar(select(UserAccount).where(UserAccount.email == normalized_email))
        if existing is not None:
            raise AuthServiceError(
                status_code=409,
                error_code="EMAIL_ALREADY_REGISTERED",
                message="An account with this email already exists.",
            )

        user = UserAccount(
            display_name=clean_name,
            email=normalized_email,
            password_hash=self.hash_password(password),
            is_active=True,
        )
        db.add(user)
        db.flush()

        session_response = self._issue_new_token_family(db=db, user=user)
        db.commit()
        return session_response

    def login_user(self, db: Session, email: str, password: str) -> AuthSessionResponse:
        self._require_configured()

        normalized_email = self.normalize_and_validate_email(email)
        user = db.scalar(select(UserAccount).where(UserAccount.email == normalized_email))
        if user is None or not user.is_active:
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_CREDENTIALS",
                message="Invalid email or password.",
            )

        valid, needs_rehash = self.verify_password(password, user.password_hash)
        if not valid:
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_CREDENTIALS",
                message="Invalid email or password.",
            )

        if needs_rehash:
            user.password_hash = self.hash_password(password)

        session_response = self._issue_new_token_family(db=db, user=user)
        db.commit()
        return session_response

    def refresh_session(self, db: Session, raw_refresh_token: str) -> AuthSessionResponse:
        self._require_configured()
        now = _utc_now()
        token_digest = self._hash_token(raw_refresh_token)
        record = db.scalar(select(RefreshTokenRecord).where(RefreshTokenRecord.token_hash == token_digest))
        if record is None:
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_REFRESH_TOKEN",
                message="Session expired or invalid. Please log in again.",
            )

        if record.revoked_at is not None:
            # Refresh token reuse detected -> revoke entire token family immediately.
            family_tokens = db.scalars(
                select(RefreshTokenRecord).where(RefreshTokenRecord.family_id == record.family_id),
            ).all()
            for item in family_tokens:
                if item.revoked_at is None:
                    item.revoked_at = now
            db.commit()
            raise AuthServiceError(
                status_code=401,
                error_code="REFRESH_TOKEN_REVOKED",
                message="Session token was already used or logged out. Please log in again.",
            )

        if _ensure_utc(record.expires_at) <= now:
            record.revoked_at = now
            db.commit()
            raise AuthServiceError(
                status_code=401,
                error_code="REFRESH_TOKEN_EXPIRED",
                message="Refresh token expired. Please log in again.",
            )

        user = db.get(UserAccount, record.user_id)
        if user is None or not user.is_active:
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_REFRESH_TOKEN",
                message="User account is unavailable.",
            )

        new_raw_refresh = self._generate_raw_refresh_token()
        new_id = str(uuid.uuid4())
        refresh_expires = now + timedelta(days=self._settings.auth_refresh_token_days)

        record.revoked_at = now
        record.replaced_by_id = new_id

        replacement = RefreshTokenRecord(
            id=new_id,
            user_id=user.id,
            family_id=record.family_id,
            token_hash=self._hash_token(new_raw_refresh),
            expires_at=refresh_expires,
        )
        db.add(replacement)

        access_token, access_expires = self._create_access_token(user_id=user.id, now=now)
        db.commit()
        return self._build_auth_response(
            user=user,
            access_token=access_token,
            refresh_token=new_raw_refresh,
            access_expires=access_expires,
            refresh_expires=refresh_expires,
        )

    def logout(
        self,
        db: Session,
        user_id: str | None,
        raw_refresh_token: str | None,
    ) -> None:
        self._require_configured()
        now = _utc_now()
        if raw_refresh_token:
            token_digest = self._hash_token(raw_refresh_token)
            record = db.scalar(select(RefreshTokenRecord).where(RefreshTokenRecord.token_hash == token_digest))
            if record is not None and (user_id is None or record.user_id == user_id):
                family_tokens = db.scalars(
                    select(RefreshTokenRecord).where(RefreshTokenRecord.family_id == record.family_id),
                ).all()
                for item in family_tokens:
                    if item.revoked_at is None:
                        item.revoked_at = now
                db.commit()
                return

        if user_id is not None:
            active_tokens = db.scalars(
                select(RefreshTokenRecord).where(
                    RefreshTokenRecord.user_id == user_id,
                    RefreshTokenRecord.revoked_at.is_(None),
                ),
            ).all()
            for item in active_tokens:
                item.revoked_at = now
            db.commit()

    def request_password_reset(self, email: str) -> ForgotPasswordResponse:
        # Validate syntax cleanly without confirming whether the email is registered.
        self.normalize_and_validate_email(email)
        return ForgotPasswordResponse(
            supported=False,
            message=(
                "Out-of-band password reset email/OTP delivery is not configured on this server. "
                "Contact your administrator or await email provider integration."
            ),
        )

    def decode_access_token(self, token: str) -> str:
        self._require_configured()
        secret = self._settings.auth_token_secret
        assert secret is not None
        try:
            payload = jwt.decode(
                token,
                secret,
                algorithms=["HS256"],
                issuer="flowbridge-ai-backend",
                options={"require": ["sub", "exp", "iat", "iss", "typ"]},
            )
        except ExpiredSignatureError as exc:
            raise AuthServiceError(
                status_code=401,
                error_code="TOKEN_EXPIRED",
                message="Access token expired.",
            ) from exc
        except InvalidTokenError as exc:
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_ACCESS_TOKEN",
                message="Invalid authentication token.",
            ) from exc

        if payload.get("typ") != "access" or not isinstance(payload.get("sub"), str):
            raise AuthServiceError(
                status_code=401,
                error_code="INVALID_ACCESS_TOKEN",
                message="Invalid access token claims.",
            )
        return payload["sub"]

    def verify_or_claim_reply_session(
        self,
        db: Session,
        user_id: str,
        reply_session_id: str,
        status: str = "AI_BRIDGED",
    ) -> UserReplySessionRecord:
        existing = db.scalar(
            select(UserReplySessionRecord).where(UserReplySessionRecord.reply_session_id == reply_session_id),
        )
        if existing is not None:
            if existing.user_id != user_id:
                raise AuthServiceError(
                    status_code=403,
                    error_code="SESSION_OWNERSHIP_DENIED",
                    message="You do not have permission to access or modify another user's reply session.",
                )
            existing.status = status
            existing.updated_at = _utc_now()
            db.commit()
            return existing

        created = UserReplySessionRecord(
            reply_session_id=reply_session_id,
            user_id=user_id,
            status=status,
        )
        db.add(created)
        db.commit()
        db.refresh(created)
        return created

    def list_user_reply_sessions(self, db: Session, user_id: str) -> list[UserReplySessionRecord]:
        return list(
            db.scalars(
                select(UserReplySessionRecord)
                .where(UserReplySessionRecord.user_id == user_id)
                .order_by(UserReplySessionRecord.updated_at.desc()),
            ).all(),
        )

    def _issue_new_token_family(self, db: Session, user: UserAccount) -> AuthSessionResponse:
        now = _utc_now()
        family_id = str(uuid.uuid4())
        raw_refresh = self._generate_raw_refresh_token()
        refresh_expires = now + timedelta(days=self._settings.auth_refresh_token_days)

        token_row = RefreshTokenRecord(
            user_id=user.id,
            family_id=family_id,
            token_hash=self._hash_token(raw_refresh),
            expires_at=refresh_expires,
        )
        db.add(token_row)

        access_token, access_expires = self._create_access_token(user_id=user.id, now=now)
        return self._build_auth_response(
            user=user,
            access_token=access_token,
            refresh_token=raw_refresh,
            access_expires=access_expires,
            refresh_expires=refresh_expires,
        )

    def _create_access_token(self, user_id: str, now: datetime) -> tuple[str, datetime]:
        secret = self._settings.auth_token_secret
        assert secret is not None
        expires_at = now + timedelta(minutes=self._settings.auth_access_token_minutes)
        payload = {
            "sub": user_id,
            "iat": int(now.timestamp()),
            "exp": int(expires_at.timestamp()),
            "jti": str(uuid.uuid4()),
            "iss": "flowbridge-ai-backend",
            "typ": "access",
        }
        encoded = jwt.encode(payload, secret, algorithm="HS256")
        return encoded, expires_at

    def _build_auth_response(
        self,
        user: UserAccount,
        access_token: str,
        refresh_token: str,
        access_expires: datetime,
        refresh_expires: datetime,
    ) -> AuthSessionResponse:
        return AuthSessionResponse(
            access_token=access_token,
            refresh_token=refresh_token,
            token_type="Bearer",
            access_expires_at_epoch_sec=int(_ensure_utc(access_expires).timestamp()),
            refresh_expires_at_epoch_sec=int(_ensure_utc(refresh_expires).timestamp()),
            user=UserProfileSchema(
                id=user.id,
                display_name=user.display_name,
                email=user.email,
                created_at=_ensure_utc(user.created_at),
            ),
        )

    def _validate_password_policy(self, password: str) -> None:
        if len(password) < 8 or len(password) > 128 or not password.strip():
            raise AuthServiceError(
                status_code=422,
                error_code="WEAK_PASSWORD",
                message="Password must be between 8 and 128 characters.",
            )

    def _require_configured(self) -> None:
        if not self._settings.has_valid_auth_config():
            raise AuthServiceError(
                status_code=503,
                error_code="AUTH_NOT_CONFIGURED",
                message="Authentication backend is not configured.",
                detail="Supply DATABASE_URL and AUTH_TOKEN_SECRET (>= 32 characters) in backend environment.",
            )

    @staticmethod
    def _generate_raw_refresh_token() -> str:
        return secrets.token_urlsafe(48)

    @staticmethod
    def _hash_token(raw_token: str) -> str:
        return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()
