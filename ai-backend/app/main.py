import logging

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.api.routes import auth, health, speech
from app.config import Settings, get_settings
from app.db.session import build_session_factory
from app.models.schemas import ErrorResponse

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)


def create_app(settings: Settings | None = None) -> FastAPI:
    resolved_settings = settings or get_settings()

    application = FastAPI(
        title=resolved_settings.api_title,
        version=resolved_settings.app_version,
        description=(
            "Authenticated intermediate Speech-to-Text and Text-to-Speech bridge for FlowBridge "
            "(Google Cloud or Google AI Studio Gemini). Official Wispr Flow performs final cleanup on "
            "the Android companion."
        ),
    )

    # Override get_settings so injected test Settings apply consistently across routes.
    application.dependency_overrides[get_settings] = lambda: resolved_settings

    if resolved_settings.database_url:
        engine, session_factory = build_session_factory(resolved_settings.database_url)
        application.state.db_engine = engine
        application.state.db_session_factory = session_factory
    else:
        application.state.db_engine = None
        application.state.db_session_factory = None

    application.add_middleware(
        CORSMiddleware,
        allow_origins=resolved_settings.trusted_origins,
        allow_credentials=False,
        allow_methods=["GET", "POST"],
        allow_headers=["Content-Type", "Accept", "Authorization"],
    )

    @application.exception_handler(HTTPException)
    async def http_exception_handler(_request: Request, exc: HTTPException) -> JSONResponse:
        if isinstance(exc.detail, dict) and "error_code" in exc.detail:
            return JSONResponse(status_code=exc.status_code, content=exc.detail)
        return JSONResponse(
            status_code=exc.status_code,
            content=ErrorResponse(
                error_code="HTTP_ERROR",
                message=str(exc.detail),
            ).model_dump(),
        )

    @application.exception_handler(RequestValidationError)
    async def validation_exception_handler(
        _request: Request,
        exc: RequestValidationError,
    ) -> JSONResponse:
        return JSONResponse(
            status_code=422,
            content=ErrorResponse(
                error_code="REQUEST_VALIDATION_ERROR",
                message="Invalid request parameters.",
                detail="; ".join(err.get("msg", "validation error") for err in exc.errors()),
            ).model_dump(),
        )

    application.include_router(health.router)
    application.include_router(auth.router)
    application.include_router(speech.router)
    return application


app = create_app()
