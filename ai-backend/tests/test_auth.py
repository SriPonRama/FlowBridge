from datetime import datetime, timedelta, timezone
from pathlib import Path

from fastapi.testclient import TestClient
import jwt
from sqlalchemy import select

from app.api.routes.health import get_stt_provider, get_tts_provider
from app.config import Settings
from app.db.models import UserAccount
from app.main import create_app
from app.models.schemas import AuthSessionResponse, ErrorResponse, UserProfileSchema
from tests.test_speech_endpoints import StubSpeechToTextProvider, StubTextToSpeechProvider, make_valid_wav

TEST_SECRET = "test-only-flowbridge-auth-secret-over-32-bytes"


def make_auth_app(tmp_path: Path):
    db_file = tmp_path / "auth_test.db"
    settings = Settings(
        _env_file=None,
        database_url=f"sqlite:///{db_file.as_posix()}",
        auth_token_secret=TEST_SECRET,
        auth_access_token_minutes=10,
        auth_refresh_token_days=7,
    )
    return create_app(settings), settings


def register_user(
    client: TestClient,
    display_name: str = "Aarav Sharma",
    email: str = "aarav@example.com",
    password: str = "VioletGold2026!",
) -> AuthSessionResponse:
    res = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": display_name,
            "email": email,
            "password": password,
            "confirm_password": password,
        },
    )
    assert res.status_code == 201
    return AuthSessionResponse.model_validate(res.json())


def test_unconfigured_auth_returns_503_honestly():
    app = create_app(Settings(_env_file=None, database_url=None, auth_token_secret=None))
    client = TestClient(app)

    res = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Test User",
            "email": "test@example.com",
            "password": "Password123!",
            "confirm_password": "Password123!",
        },
    )
    assert res.status_code == 503
    assert ErrorResponse.model_validate(res.json()).error_code == "AUTH_NOT_CONFIGURED"

    speech_res = client.post(
        "/api/v1/speech/process",
        data={"reply_session_id": "s1"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert speech_res.status_code == 503


def test_register_hashes_with_argon2id_rejects_duplicates_and_validates_inputs(tmp_path):
    app, _ = make_auth_app(tmp_path)
    client = TestClient(app)

    # Validation checks
    mismatch = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Aarav",
            "email": "aarav@example.com",
            "password": "StrongPassword1!",
            "confirm_password": "DifferentPassword2!",
        },
    )
    assert mismatch.status_code == 422
    assert ErrorResponse.model_validate(mismatch.json()).error_code == "PASSWORD_MISMATCH"

    bad_email = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Aarav",
            "email": "not-an-email",
            "password": "StrongPassword1!",
            "confirm_password": "StrongPassword1!",
        },
    )
    assert bad_email.status_code == 422
    assert ErrorResponse.model_validate(bad_email.json()).error_code == "INVALID_EMAIL"

    session = register_user(client, email="Aarav@Example.com", password="MySecretPassword!1")
    assert session.user.email == "aarav@example.com"
    assert session.user.display_name == "Aarav Sharma"

    # Confirm password stored in DB as Argon2id digest, never plaintext
    with app.state.db_session_factory() as db:
        stored_user = db.scalar(select(UserAccount).where(UserAccount.email == "aarav@example.com"))
        assert stored_user is not None
        assert stored_user.password_hash.startswith("$argon2id$")
        assert "MySecretPassword!1" not in stored_user.password_hash

    # Duplicate email (case-insensitive)
    dup = client.post(
        "/api/v1/auth/register",
        json={
            "display_name": "Another",
            "email": "aarav@example.com",
            "password": "OtherPassword1!",
            "confirm_password": "OtherPassword1!",
        },
    )
    assert dup.status_code == 409
    assert ErrorResponse.model_validate(dup.json()).error_code == "EMAIL_ALREADY_REGISTERED"


def test_login_invalid_credentials_refresh_rotation_reuse_revocation_and_logout(tmp_path):
    app, _ = make_auth_app(tmp_path)
    client = TestClient(app)

    reg = register_user(client, email="priya@example.com", password="PriyaPassword!99")

    # Wrong password -> uniform 401
    bad_pw = client.post("/api/v1/auth/login", json={"email": "priya@example.com", "password": "wrong"})
    assert bad_pw.status_code == 401
    assert ErrorResponse.model_validate(bad_pw.json()).error_code == "INVALID_CREDENTIALS"

    # Unknown user -> uniform 401
    bad_user = client.post("/api/v1/auth/login", json={"email": "nobody@example.com", "password": "wrong"})
    assert bad_user.status_code == 401
    assert ErrorResponse.model_validate(bad_user.json()).error_code == "INVALID_CREDENTIALS"

    # Valid login
    logged_in = client.post("/api/v1/auth/login", json={"email": "priya@example.com", "password": "PriyaPassword!99"})
    assert logged_in.status_code == 200
    s1 = AuthSessionResponse.model_validate(logged_in.json())

    # Protected /me works
    me = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {s1.access_token}"})
    assert me.status_code == 200
    assert UserProfileSchema.model_validate(me.json()).email == "priya@example.com"

    # Refresh rotates tokens
    refreshed = client.post("/api/v1/auth/refresh", json={"refresh_token": s1.refresh_token})
    assert refreshed.status_code == 200
    s2 = AuthSessionResponse.model_validate(refreshed.json())
    assert s2.refresh_token != s1.refresh_token

    # Replay of OLD rotated refresh token triggers family revocation!
    reused = client.post("/api/v1/auth/refresh", json={"refresh_token": s1.refresh_token})
    assert reused.status_code == 401
    assert ErrorResponse.model_validate(reused.json()).error_code == "REFRESH_TOKEN_REVOKED"

    # Because reuse revoked the whole family, s2's refresh token is now revoked too!
    after_reuse = client.post("/api/v1/auth/refresh", json={"refresh_token": s2.refresh_token})
    assert after_reuse.status_code == 401

    # Fresh login + logout invalidates refresh token cleanly
    s3 = AuthSessionResponse.model_validate(
        client.post("/api/v1/auth/login", json={"email": "priya@example.com", "password": "PriyaPassword!99"}).json(),
    )
    out = client.post(
        "/api/v1/auth/logout",
        headers={"Authorization": f"Bearer {s3.access_token}"},
        json={"refresh_token": s3.refresh_token},
    )
    assert out.status_code == 200
    assert out.json()["logged_out"] is True

    after_logout = client.post("/api/v1/auth/refresh", json={"refresh_token": s3.refresh_token})
    assert after_logout.status_code == 401

    # Keep reg referenced cleanly
    assert reg.user.email == "priya@example.com"


def test_expired_access_token_protected_speech_and_account_isolation(tmp_path):
    app, settings = make_auth_app(tmp_path)
    app.dependency_overrides[get_stt_provider] = lambda: StubSpeechToTextProvider()
    app.dependency_overrides[get_tts_provider] = lambda: StubTextToSpeechProvider()
    client = TestClient(app)

    user_a = register_user(client, display_name="User A", email="usera@example.com", password="PasswordA123!")
    user_b = register_user(client, display_name="User B", email="userb@example.com", password="PasswordB123!")

    # Unauthenticated /me and /speech/process denied
    assert client.get("/api/v1/auth/me").status_code == 401
    unauth_speech = client.post(
        "/api/v1/speech/process",
        data={"reply_session_id": "sess-unauth"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert unauth_speech.status_code == 401
    assert ErrorResponse.model_validate(unauth_speech.json()).error_code == "AUTHENTICATION_REQUIRED"

    # Expired JWT returns TOKEN_EXPIRED
    past = datetime.now(timezone.utc) - timedelta(minutes=5)
    expired_jwt = jwt.encode(
        {
            "sub": user_a.user.id,
            "iat": int((past - timedelta(minutes=10)).timestamp()),
            "exp": int(past.timestamp()),
            "jti": "expired-test-jti",
            "iss": "flowbridge-ai-backend",
            "typ": "access",
        },
        settings.auth_token_secret,
        algorithm="HS256",
    )
    expired_res = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {expired_jwt}"})
    assert expired_res.status_code == 401
    assert ErrorResponse.model_validate(expired_res.json()).error_code == "TOKEN_EXPIRED"

    # User A processes session "sess-owned-by-a"
    ok_a = client.post(
        "/api/v1/speech/process",
        headers={"Authorization": f"Bearer {user_a.access_token}"},
        data={"reply_session_id": "sess-owned-by-a"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert ok_a.status_code == 200

    # User B cannot access or overwrite User A's reply_session_id (server-side ownership check)
    forbid_b = client.post(
        "/api/v1/speech/process",
        headers={"Authorization": f"Bearer {user_b.access_token}"},
        data={"reply_session_id": "sess-owned-by-a"},
        files={"audio_file": ("reply.wav", make_valid_wav(), "audio/wav")},
    )
    assert forbid_b.status_code == 403
    assert ErrorResponse.model_validate(forbid_b.json()).error_code == "SESSION_OWNERSHIP_DENIED"

    # Sessions endpoint isolates User A and User B lists
    a_sessions = client.get("/api/v1/auth/sessions", headers={"Authorization": f"Bearer {user_a.access_token}"})
    b_sessions = client.get("/api/v1/auth/sessions", headers={"Authorization": f"Bearer {user_b.access_token}"})
    assert a_sessions.status_code == 200 and len(a_sessions.json()) == 1
    assert b_sessions.status_code == 200 and len(b_sessions.json()) == 0

    # Forgot password returns honest 503 unavailable without revealing whether email exists
    forgot = client.post("/api/v1/auth/forgot-password", json={"email": "usera@example.com"})
    assert forgot.status_code == 503
    assert ErrorResponse.model_validate(forgot.json()).error_code == "PASSWORD_RESET_UNAVAILABLE"
