# FlowBridge AI Backend (`ai-backend/`)

Phase D Python FastAPI speech-bridging backend for **FlowBridge**.

> **Role in FlowBridge:** This backend provides the intermediate **Google Cloud Speech-to-Text -> Google Cloud Text-to-Speech** bridge. Google STT produces a raw intermediate verbatim transcript (it does **not** perform final grammar cleanup), and Google TTS converts that transcript into clean WAV speech audio for **Official Wispr Flow** (Phase E) on the Android companion.

---

## 1. Requirements
- **Python:** `3.11+`
- **Google Cloud Credentials:** Optional for local development and unit tests; **required** at runtime to execute real STT/TTS calls (returns `503 INTEGRATION_NOT_CONFIGURED` if absent—never fabricates transcripts or audio).

---

## 2. Local Setup & Running the Server

```powershell
cd ai-backend
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
```

Run unit tests (no Google Cloud credentials required):
```powershell
pytest
```

---

## 3. Environment Variables (`.env.example`)

| Variable | Default | Description |
| :--- | :--- | :--- |
| `STT_PROVIDER` | `google_cloud` | Speech-to-Text provider (`google_cloud` or `gemini`) |
| `TTS_PROVIDER` | `google_cloud` | Text-to-Speech provider (`google_cloud` or `gemini`) |
| `GOOGLE_APPLICATION_CREDENTIALS` | *(empty)* | Path to Google Cloud Service Account JSON (keep outside Git) |
| `GOOGLE_CLOUD_PROJECT` | *(empty)* | Google Cloud project ID |
| `GOOGLE_STT_LANGUAGE_CODE` | `en-US` | Recognition language for intermediate transcription |
| `GOOGLE_TTS_LANGUAGE_CODE` | `en-US` | Synthesis language |
| `GOOGLE_TTS_VOICE_NAME` | `en-US-Standard-C` | Google Cloud TTS voice |
| `GOOGLE_TTS_SPEAKING_RATE` | `1.0` | Speaking rate (`0.25`–`4.0`) |
| `GEMINI_API_KEY` | *(empty)* | Google AI Studio / Gemini API key (server-side only) |
| `GEMINI_API_VERSION` | `v1beta` | Gemini API version |
| `GEMINI_STT_MODEL` | `gemini-3.5-transcribe` | Gemini STT model ID |
| `GEMINI_STT_TRANSCRIPTION_MODE` | `verbatim` | Transcription mode (`verbatim` or `smart`) |
| `GEMINI_TTS_MODEL` | `gemini-3.8-flash-tts` | Gemini TTS model ID |
| `GEMINI_TTS_VOICE_NAME` | `Kore` | Gemini prebuilt TTS voice |
| `GEMINI_TTS_STYLE` | `clear, natural, conversational neutral pace` | Natural-language `speech_metadata` style hint |
| `GEMINI_STATELESS_STORE` | `true` | Sends `store=False` on Gemini Interactions requests |
| `MAX_AUDIO_FILE_SIZE` | `1920044` | Max WAV bytes (`44` + `60s * 32,000 B/s`) matching `:shared` `WavAudioSpec` |
| `MAX_AUDIO_DURATION_SECONDS` | `60` | Max recording duration in seconds |
| `API_HOST` | `127.0.0.1` | Uvicorn bind host |
| `API_PORT` | `8000` | Uvicorn bind port |
| `ALLOWED_ORIGINS` | `http://localhost:3000,http://127.0.0.1:8000` | Comma-separated CORS trusted origins |

### Setting Up Google Cloud Credentials Later
1. Enable **Cloud Speech-to-Text API** and **Cloud Text-to-Speech API** in your Google Cloud project.
2. Create a Service Account with minimal roles (`Cloud Speech Client` / TTS usage) and download its JSON key to a private local folder outside this repository (or keep it untracked—`*.json` and `.env` are git-ignored).
3. Set `GOOGLE_APPLICATION_CREDENTIALS=<path-to-key.json>` and `GOOGLE_CLOUD_PROJECT=<project-id>` in `ai-backend/.env`.

---

## 4. API Endpoints

### `GET /health`
Returns server status, API version, and non-secret readiness for Google STT and Google TTS.

**Example Response (`200 OK` without credentials):**
```json
{
  "status": "ok",
  "service": "flowbridge-ai-backend",
  "api_version": "v1",
  "app_version": "0.4.0-phase-d",
  "speech_to_text": {
    "provider": "google_cloud_speech_to_text",
    "configured": false,
    "credentials_present": false,
    "detail": "NOT CONFIGURED — Supply GOOGLE_APPLICATION_CREDENTIALS to enable Google STT."
  },
  "text_to_speech": {
    "provider": "google_cloud_text_to_speech",
    "configured": false,
    "credentials_present": false,
    "detail": "NOT CONFIGURED — Supply GOOGLE_APPLICATION_CREDENTIALS to enable Google TTS."
  }
}
```

### `POST /api/v1/speech/process`
Accepts multipart form data:
- `reply_session_id` (form field, non-blank)
- `audio_file` (WAV file: **16,000 Hz**, **16-bit PCM**, **mono**, `300 ms`–`60 s`, max `1,920,044` bytes)

**Example Request (`curl`):**
```bash
curl -X POST http://127.0.0.1:8000/api/v1/speech/process \
  -F "reply_session_id=sess-1234" \
  -F "audio_file=@sample_16k_mono.wav;type=audio/wav"
```

**Example Success Response (`200 OK`):**
```json
{
  "reply_session_id": "sess-1234",
  "status": "AI_BRIDGED_READY_FOR_WISPR",
  "audio_metadata": {
    "reply_session_id": "sess-1234",
    "mime_type": "audio/wav",
    "total_byte_size": 32044,
    "pcm_byte_size": 32000,
    "sample_rate_hz": 16000,
    "channel_count": 1,
    "bits_per_sample": 16,
    "duration_millis": 1000
  },
  "transcription": {
    "transcript": "hey i am running five minutes late",
    "language_code": "en-US",
    "confidence": 0.94,
    "provider": "google_cloud_speech_to_text",
    "is_intermediate_verbatim": true
  },
  "tts_audio": {
    "audio_base64": "<base64-encoded-linear16-wav>",
    "audio_format": "LINEAR16_WAV",
    "mime_type": "audio/wav",
    "sample_rate_hz": 16000,
    "byte_size": 18444,
    "language_code": "en-US",
    "voice_name": "en-US-Standard-C",
    "speaking_rate": 1.0,
    "provider": "google_cloud_text_to_speech"
  },
  "next_stage": "WISPR_FLOW_PHASE_E"
}
```

**Error Responses:**
- `400 INVALID_AUDIO` — corrupt WAV header, wrong sample rate/channels/bit depth, incomplete PCM payload, or `< 300 ms`.
- `413 AUDIO_TOO_LARGE` / `AUDIO_DURATION_EXCEEDED` — exceeds `MAX_AUDIO_FILE_SIZE` or `MAX_AUDIO_DURATION_SECONDS`.
- `422 MISSING_SESSION_ID` / `EMPTY_TRANSCRIPT` — blank session ID or empty recognition output.
- `502 PROVIDER_UNAVAILABLE` — Google Cloud API error.
- `503 INTEGRATION_NOT_CONFIGURED` — Google Cloud credentials missing or invalid.
- `504 PROVIDER_TIMEOUT` — upstream provider exceeded `provider_timeout_seconds`.

---

## 5. Intended `:mobile` Android Retrofit Integration (Preparation)

In `:mobile`, `SpeechBridgeClient` (`IntegrationPlaceholders.kt`) and `PrivateCacheAudioStorageManager` (`cacheDir/flowbridge_audio/<replySessionId>.wav`) are prepared for Retrofit wiring in the next integration step:

1. **Configurable Base URL:** Store backend URL in Companion Settings (e.g., `http://10.0.2.2:8000/` for Android emulator, `http://127.0.0.1:8000/` with `adb reverse tcp:8000 tcp:8000` over USB, or HTTPS LAN URL) with a debug-only `network_security_config.xml` if testing local HTTP.
2. **Retrofit Multipart Endpoint:**
   ```kotlin
   interface FlowBridgeSpeechApi {
       @Multipart
       @POST("api/v1/speech/process")
       suspend fun processSpeech(
           @Part("reply_session_id") replySessionId: RequestBody,
           @Part audioFile: MultipartBody.Part,
       ): Response<ProcessSpeechResponseDto>
   }
   ```
3. **Session & Approval Safety:** `:mobile` uploads the cached WAV file for `replySessionId` while in `TRANSFERRING` -> `AI_BRIDGING`, hands the returned TTS WAV audio to `WisprIntegrationManager` (Phase E), and **never** advances directly to `SENDING` without explicit user approval on the watch (`AWAITING_APPROVAL` -> `SEND_REPLY`).
4. **OkHttp Timeouts:** Configure `connectTimeout = 10s`, `writeTimeout = 20s`, `readTimeout = 30s` and parse `ErrorResponse` JSON cleanly to transition the session to `FAILED` on network or `503` configuration errors.

---

## 6. Current Limitations
- Live Google Cloud STT/TTS calls are not executed until `GOOGLE_APPLICATION_CREDENTIALS` is supplied.
- Translation is intentionally not implemented in Phase D.
- Official Wispr Flow audio ingestion and text retrieval belong to Phase E.
