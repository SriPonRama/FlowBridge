from app.config import Settings


def test_default_settings_match_android_wav_contract():
    settings = Settings(_env_file=None)
    assert settings.max_audio_file_size == 1_920_044
    assert settings.max_audio_duration_seconds == 60
    assert settings.min_audio_duration_ms == 300
    assert settings.google_stt_language_code == "en-US"
    assert settings.google_tts_language_code == "en-US"
    assert settings.api_port == 8000


def test_blank_credentials_normalize_to_none_and_missing_file_is_rejected(tmp_path):
    settings_blank = Settings(_env_file=None, google_application_credentials="   ", google_cloud_project="")
    assert settings_blank.google_application_credentials is None
    assert settings_blank.google_cloud_project is None
    assert settings_blank.has_valid_google_credentials_file() is False

    missing_file = tmp_path / "missing.json"
    settings_missing = Settings(_env_file=None, google_application_credentials=str(missing_file))
    assert settings_missing.has_valid_google_credentials_file() is False

    real_file = tmp_path / "sa.json"
    real_file.write_text("{}", encoding="utf-8")
    settings_present = Settings(_env_file=None, google_application_credentials=str(real_file))
    assert settings_present.has_valid_google_credentials_file() is True


def test_trusted_origins_splits_csv():
    settings = Settings(
        _env_file=None,
        allowed_origins="http://localhost:3000, http://127.0.0.1:8000 , ",
    )
    assert settings.trusted_origins == ["http://localhost:3000", "http://127.0.0.1:8000"]
