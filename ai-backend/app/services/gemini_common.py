import re
from typing import Any, Callable

from app.config import Settings

GeminiClientFactory = Callable[[Settings, float], Any]

_API_KEY_PATTERN = re.compile(r"AIza[0-9A-Za-z\-_]{16,}")
_BEARER_PATTERN = re.compile(r"Bearer\s+[A-Za-z0-9\-._~+/]+=*", re.IGNORECASE)


def create_gemini_client(settings: Settings, timeout_seconds: float) -> Any:
    """Create a configured google-genai Client using the server-side Gemini API key."""
    from google import genai

    return genai.Client(
        api_key=settings.gemini_api_key,
        http_options={
            "api_version": settings.gemini_api_version,
            "timeout": max(1000, int(timeout_seconds * 1000)),
        },
    )


def _sanitize_error_detail(raw: object, secret_values: tuple[str, ...] = ()) -> str:
    """Scrub potential key/token substrings and limit length for safe error reporting."""
    if not isinstance(raw, str):
        return ""
    cleaned = _API_KEY_PATTERN.sub("[REDACTED_KEY]", raw)
    cleaned = _BEARER_PATTERN.sub("Bearer [REDACTED]", cleaned)
    for secret in secret_values:
        if secret:
            cleaned = cleaned.replace(secret, "[REDACTED]")
    cleaned = " ".join(cleaned.split()).strip()
    if len(cleaned) > 200:
        cleaned = cleaned[:197] + "..."
    return cleaned


def _extract_error_code_status_detail(
    exc: Exception,
    secret_values: tuple[str, ...] = (),
) -> tuple[int | None, str, str]:
    """
    Extract (http_code, status_name, sanitized_detail) across both google.genai.errors.APIError
    and google.genai._interactions_errors.APIError hierarchies.
    """
    code = getattr(exc, "code", None)
    if code is None:
        code = getattr(exc, "status_code", None)
    status = str(getattr(exc, "status", "") or "").upper()
    detail = ""

    body = getattr(exc, "body", None)
    if isinstance(body, dict):
        err_obj = body.get("error") if isinstance(body.get("error"), dict) else body
        if code is None and isinstance(err_obj.get("code"), int):
            code = err_obj.get("code")
        if not status and err_obj.get("status"):
            status = str(err_obj.get("status")).upper()
        detail = _sanitize_error_detail(err_obj.get("message"), secret_values=secret_values)

    if not detail and not isinstance(body, dict):
        detail = _sanitize_error_detail(getattr(exc, "message", None), secret_values=secret_values)

    return (code if isinstance(code, int) else None), status, detail


def _map_status_to_provider_error(
    service_label: str,
    code: int | None,
    status: str,
    detail: str,
) -> Exception:
    from app.services.speech_to_text import ProviderTimeoutError, ProviderUnavailableError

    suffix = f": {detail}" if detail else ""
    if code == 504 or status == "DEADLINE_EXCEEDED":
        return ProviderTimeoutError(f"{service_label} request timed out upstream (HTTP 504).")
    if code in (401, 403) or status in {"UNAUTHENTICATED", "PERMISSION_DENIED"}:
        return ProviderUnavailableError(
            f"{service_label} authentication, billing, or permission failed (HTTP {code or 403}){suffix}",
        )
    if code == 404 or status == "NOT_FOUND":
        return ProviderUnavailableError(
            f"{service_label} model or endpoint was not found (HTTP 404){suffix}",
        )
    if code == 429 or status == "RESOURCE_EXHAUSTED":
        return ProviderUnavailableError(
            f"{service_label} rate limit or quota exceeded (HTTP 429){suffix}",
        )
    if code == 400 or status == "INVALID_ARGUMENT":
        return ProviderUnavailableError(
            f"{service_label} rejected the request payload (HTTP 400){suffix}",
        )
    if code == 503 or status == "UNAVAILABLE":
        return ProviderUnavailableError(
            f"{service_label} is temporarily unavailable (HTTP 503){suffix}",
        )
    return ProviderUnavailableError(
        f"{service_label} upstream API error (HTTP {code or 'unknown'}){suffix}",
    )


def map_gemini_exception(
    exc: Exception,
    service_label: str,
    secret_values: tuple[str, ...] = (),
) -> Exception:
    """
    Map google-genai SDK (standard + Interactions API) and transport exceptions into sanitized
    FlowBridge provider errors without exposing API keys, headers, or user audio.
    """
    from app.services.speech_to_text import ProviderTimeoutError, ProviderUnavailableError

    if isinstance(exc, TimeoutError):
        return ProviderTimeoutError(f"{service_label} request timed out.")

    try:
        import httpx

        if isinstance(exc, httpx.TimeoutException):
            return ProviderTimeoutError(f"{service_label} request timed out.")
    except ImportError:
        pass

    try:
        from google.genai import _interactions_errors as interactions_errors

        if isinstance(exc, interactions_errors.APITimeoutError):
            return ProviderTimeoutError(f"{service_label} request timed out.")
        if isinstance(exc, interactions_errors.APIConnectionError):
            return ProviderUnavailableError(f"{service_label} connection failed upstream.")
        if isinstance(exc, interactions_errors.APIResponseValidationError):
            return ProviderUnavailableError(f"{service_label} returned an invalid response schema.")
        if isinstance(exc, interactions_errors.APIError):
            code, status, detail = _extract_error_code_status_detail(exc, secret_values=secret_values)
            return _map_status_to_provider_error(service_label, code, status, detail)
    except ImportError:
        pass

    try:
        from google.genai import errors as genai_errors

        if isinstance(exc, genai_errors.APIError):
            code, status, detail = _extract_error_code_status_detail(exc, secret_values=secret_values)
            return _map_status_to_provider_error(service_label, code, status, detail)
    except ImportError:
        pass

    return ProviderUnavailableError(f"Unexpected error calling {service_label}.")
