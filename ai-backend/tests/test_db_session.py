"""Unit tests for database URL normalization in app.db.session."""

import pytest

from app.db.session import _normalize_database_url


class TestNormalizeDatabaseUrl:
    """Test _normalize_database_url covers all Render injection patterns."""

    def test_postgres_scheme_is_normalized(self):
        url = "postgres://user:pass@host:5432/db"
        assert _normalize_database_url(url) == "postgresql+psycopg://user:pass@host:5432/db"

    def test_postgresql_scheme_is_normalized(self):
        url = "postgresql://user:pass@host:5432/db"
        assert _normalize_database_url(url) == "postgresql+psycopg://user:pass@host:5432/db"

    def test_already_correct_url_is_unchanged(self):
        url = "postgresql+psycopg://user:pass@host:5432/db"
        assert _normalize_database_url(url) == url

    def test_sqlite_file_url_is_unchanged(self):
        url = "sqlite:///./local.db"
        assert _normalize_database_url(url) == url

    def test_sqlite_memory_url_is_unchanged(self):
        url = "sqlite:///:memory:"
        assert _normalize_database_url(url) == url

    def test_render_url_with_sslmode_query_string(self):
        url = "postgres://user:pass@host:5432/db?sslmode=require"
        result = _normalize_database_url(url)
        assert result == "postgresql+psycopg://user:pass@host:5432/db?sslmode=require"
        assert "?sslmode=require" in result

    def test_empty_string_is_unchanged(self):
        assert _normalize_database_url("") == ""

    def test_postgresql_with_sslmode_normalized(self):
        url = "postgresql://user:pass@host:5432/db?sslmode=require"
        result = _normalize_database_url(url)
        assert result == "postgresql+psycopg://user:pass@host:5432/db?sslmode=require"
