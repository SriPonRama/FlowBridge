# FlowBridge

Voice-first WhatsApp companion system uniting **Wear OS**, an **Android phone companion**, an intermediate **Python FastAPI Speech Backend** (Google Cloud Speech-to-Text + Text-to-Speech), and **Official Wispr Flow** for user-operated dictation cleanup before explicit WhatsApp delivery.

> **Project Status (Phases A–G Implemented):** All code modules, Android/Wear OS builds, FastAPI endpoints, Retrofit integration, experimental TTS playback bridge, end-to-end session orchestration, and JVM unit tests are complete. Live Google Cloud API calls, physical phone-watch Bluetooth Data Layer transfer, Wispr Flow Bubble acoustic capture, and live WhatsApp `RemoteInput` delivery await credential configuration and physical device testing.

---

## 1. Architecture & Module Responsibilities

```text
[Wear OS :wear] --(Data Layer Asset WAV + MessageClient)--> [Phone Companion :mobile]
                                                               |      ^
                                       POST /api/v1/speech     |      | Intermediate STT + TTS WAV (base64)
                                                               v      |
                                                      [FastAPI : ai-backend/]
                                                    (Google Cloud STT -> Google TTS)

[Phone Reply Editor :mobile]
  1. Optional experimental speaker playback (Android MediaPlayer)
  2. User focuses TextField & manually activates Official Wispr Flow Bubble
  3. User reviews / edits text -> Preview -> Approve & Send
  4. Original in-memory WhatsApp PendingIntent + RemoteInput sends message
```

| Module | Package / Location | Responsibility |
| :--- | :--- | :--- |
| **`:shared`** | `com.flowbridge.shared` | `ReplySessionStateMachine`, `WearCommand`, `WearDataPaths`, `WearProtocolCodec`, and 16 kHz mono 16-bit PCM `WavHeaderCodec` / `WavAudioSpec`. Never references Android `PendingIntent` or `RemoteInput`. |
| **`:mobile`** | `com.flowbridge.companion` | `FlowBridgeNotificationListenerService` (`com.whatsapp` filter + in-memory reply handles), `PhoneWearDataLayerManager`, `PhoneWearListenerService`, `PhoneAudioTransferCoordinator`, `PrivateCacheAudioStorageManager`, `RetrofitSpeechBackendGateway`, `SpeechProcessingCoordinator`, `PrivateCacheTtsBridgeStorage`, `AndroidTtsPlaybackBridge`, isolated `WisprAcousticBridge`, `DraftRecoveryStore`, `FlowBridgeSessionOrchestrator`, `WhatsAppReplyCoordinator`, and Jetpack Compose UI (`DashboardScreen`, `ReplyEditorScreen`, `SettingsScreen`, `WisprReplyTestScreen`). |
| **`:wear`** | `com.flowbridge.companion.wear` (`applicationId = "com.flowbridge.companion"`) | Wear OS Compose app (`WatchHomeScreen`, `WatchDetailScreen`, `WatchReplyFlowScreen`), `WearVoiceRecorder` (`AudioRecord`), `WatchWearDataLayerClient`, `WatchWearListenerService`, and `WatchRepository` distinguishing phone audio receipt, processing status updates, and final WhatsApp send confirmation. |
| **`ai-backend/`** | FastAPI Python service | `GET /health` readiness endpoint and `POST /api/v1/speech/process` multipart WAV endpoint running WAV validation -> Google Cloud STT (intermediate verbatim transcript) -> Google Cloud TTS (WAV bridge audio). Returns `503 INTEGRATION_NOT_CONFIGURED` cleanly when credentials are unset. |

---

## 2. Prerequisites

- **Android SDK:** Compile SDK `36`, Min SDK `26`, Target SDK `36`, Build Tools `36.0.0`, Platform Tools (`adb`), configured in untracked `local.properties` (`sdk.dir=...`).
- **JDK:** JDK `17+` (project targets JVM 17 bytecode).
- **Python (for `ai-backend/`):** Python `3.11+`.
- **Target Apps on Phone (for live testing):** Official **WhatsApp** (`com.whatsapp`) and **Official Wispr Flow**.

---

## 3. Android Build & Test Instructions

> **Windows PowerShell note:** If your Windows `PATH` environment variable contains an unmatched double-quote (`"`), strip quotes in the current PowerShell session before running Gradle unit tests:
> ```powershell
> $env:PATH = $env:PATH -replace '"', ''
> ```

### Run All Unit Tests & Build Debug APKs
```powershell
.\gradlew.bat :shared:test :mobile:testDebugUnitTest :wear:testDebugUnitTest :mobile:assembleDebug :wear:assembleDebug --no-configuration-cache --console=plain
```

### Build Output Paths
- **Phone APK:** `mobile\build\outputs\apk\debug\mobile-debug.apk`
- **Watch APK:** `wear\build\outputs\apk\debug\wear-debug.apk`

---

## 4. FastAPI Backend Setup & Credential Configuration

Detailed endpoint documentation is in [`ai-backend/README.md`](ai-backend/README.md).

### Local Python Setup
```powershell
cd ai-backend
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
```

### Google Cloud STT & TTS Credentials (Backend Only)
Keep Google Cloud service account credentials strictly on the backend (`ai-backend/.env` and a private local JSON file excluded by `.gitignore`). **Never** embed Google credentials in the Android apps or commit `.env` / JSON key files.

1. In Google Cloud Console, enable **Cloud Speech-to-Text API** and **Cloud Text-to-Speech API**.
2. Create a Service Account key JSON file and save it outside the repository.
3. Edit your local `ai-backend/.env` using placeholders:
   ```dotenv
   # Authentication & Database (required for /api/v1/auth/* and /api/v1/speech/process)
   DATABASE_URL=postgresql+psycopg://<USER>:<PASSWORD>@<HOST>:5432/flowbridge
   AUTH_TOKEN_SECRET=<RANDOM_SECRET_AT_LEAST_32_CHARS>
   AUTH_ACCESS_TOKEN_MINUTES=15
   AUTH_REFRESH_TOKEN_DAYS=14

   # Google Cloud Speech-to-Text & Text-to-Speech
   GOOGLE_APPLICATION_CREDENTIALS=<ABSOLUTE_PATH_TO_SERVICE_ACCOUNT_JSON>
   GOOGLE_CLOUD_PROJECT=<YOUR_GOOGLE_CLOUD_PROJECT_ID>
   GOOGLE_STT_LANGUAGE_CODE=en-US
   GOOGLE_TTS_LANGUAGE_CODE=en-US
   GOOGLE_TTS_VOICE_NAME=en-US-Standard-C
   ```
4. Start the backend server:
   ```powershell
   uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
   ```
5. Run backend unit tests (works without credentials):
   ```powershell
   pytest
   ```

---

## 5. Phone, Watch, Backend URL & Wispr Setup

### Backend URL & `adb reverse` Configuration
1. Open FlowBridge on the phone and go to **Settings -> FastAPI Speech Backend**.
2. Choose the URL matching your transport:
   - **Physical Phone via USB (`adb reverse` recommended):** Run on your host PC:
     ```powershell
     adb -s <PHONE_SERIAL> reverse tcp:8000 tcp:8000
     ```
     Use **`http://127.0.0.1:8000/`** in FlowBridge Settings.
   - **Android Emulator:** Use **`http://10.0.2.2:8000/`**.
   - **Local Wi-Fi LAN (Debug builds only):** Start `uvicorn --host 0.0.0.0 --port 8000` and enter `http://<PC_LAN_IP>:8000/` (release builds require HTTPS or loopback per `network_security_config.xml`).
3. Tap **Save URL** -> **Test `/health`** and confirm `Reachable` (and `Google STT & TTS configured` once `.env` credentials are added).

### Phone & Wear OS Installation and Pairing
> **Wear OS Data Layer Identity Requirement:** Both `:mobile` and `:wear` use `applicationId = "com.flowbridge.companion"` and must be signed with the same debug/release key so Google Play Services Wearable `DataClient` / `MessageClient` communication succeeds.

1. Pair your Wear OS watch with your Android phone via the Wear OS companion app (or pair Wear OS emulator + phone emulator).
2. Install both APKs:
   ```powershell
   adb -s <PHONE_SERIAL> install -r mobile\build\outputs\apk\debug\mobile-debug.apk
   adb -s <WATCH_SERIAL> install -r wear\build\outputs\apk\debug\wear-debug.apk
   ```
3. **Notification Access (Phone):** In **Settings -> Notification Access**, tap **Open Notification Access Settings**, enable **FlowBridge**, and return to FlowBridge (`Monitoring` status pill turns green / listening).
4. **Watch Connectivity Check:** Verify **Wear OS Watch Link** shows **Connected**, then tap **Sync Notifications to Watch** if needed.
5. **Wear OS Microphone Permission:** Grant `RECORD_AUDIO` on the watch when prompted after tapping **Voice Reply** (never requested at launch; plain-text **Text Reply** works even if mic permission is denied).

### Official Wispr Flow Setup & Manual Activation Limitation
1. Install the **Official Wispr Flow** Android application on the phone and enable its **Accessibility Service** / Floating Bubble in Android Settings.
2. In FlowBridge **Settings -> Open Standalone Wispr Compatibility Test (E1)**, verify that focusing the Compose `TextField` and tapping the **Wispr Flow Bubble** inserts dictated text cleanly.
3. **Important Limitation:** Official Wispr Flow does **not** expose a public Android SDK, programmatic Bubble trigger, or transcription callback API. FlowBridge intentionally does **not** create an `AccessibilityService`, simulate gestures, or inspect Wispr private storage. The user must focus the Reply Editor text box and tap the Wispr Flow Bubble manually.

---

## 6. Complete Expected Workflow

1. Incoming `com.whatsapp` notification arrives on the phone (group-summary notifications without reply actions are ignored).
2. Phone stores sanitized summary + keeps original `RemoteInput` & `PendingIntent` strictly in memory, syncing the summary list to `:wear`.
3. Watch user opens the message card and taps **Voice Reply** -> watch creates `replySessionId`, records 16 kHz 16-bit mono WAV (`300 ms`–`60 s`), and transfers it via Wear Data Layer `Asset`.
4. Phone validates and caches watch WAV privately (`cacheDir/flowbridge_audio/`), replies `AUDIO_RECEIVED` (watch displays **Audio Received (Phone)** — clearly distinct from **Reply Sent**), and opens **Reply Editor**.
5. `SpeechProcessingCoordinator` uploads WAV once to `POST /api/v1/speech/process`, caches validated TTS WAV (`cacheDir/flowbridge_tts/`), transitions session to `AI_BRIDGING`, and displays optional intermediate Google STT text (labeled **not Wispr-final**).
6. User focuses the Reply Editor `TextField` (using **Focus Reply Text Field** if needed), manually taps the **Official Wispr Flow Bubble**, and optionally uses **Experimental Wispr Bridge** (**Play / Pause / Resume / Stop**) to test acoustic playback near the microphone. Playback completion reports **`TTS playback completed`** (never `Wispr processing completed`).
7. User edits/reviews text, taps **Preview**, then explicitly taps **Approve & Send**.
8. `FlowBridgeSessionOrchestrator` + `WhatsAppReplyCoordinator` revalidate the notification handle immediately before sending via Android `RemoteInput` / `PendingIntent`, report `REPLY_SENT` / `REPLY_FAILED` to the watch, and clean temporary session files and drafts safely.

---

## 7. Security, Privacy & Known Limitations

### Verified Controls (Static Code & Unit Tests)
- **In-memory OS handles only:** `PendingIntent` and `RemoteInput` never cross into `:shared`, `:wear`, `SharedPreferences`, or HTTP requests.
- **Private cache storage:** Watch and TTS WAV files stay in app-private `cacheDir` with active-read and active-playback guards blocking deletion mid-stream.
- **Draft recovery only:** `SharedPreferencesDraftRecoveryStore` stores only plain-text typed/dictated drafts per `replySessionId`; lost notification handles after process death cannot be reconstructed (`Notification unavailable`).
- **No sensitive logging:** Neither WhatsApp message bodies, sender text, WAV bytes, intermediate transcripts, nor credentials are logged.

### Known Limitations & Pending Live Verification
- **Experimental Acoustic Bridge:** Android `MediaPlayer` + `AudioFocusRequest` speaker playback does not guarantee Wispr Flow microphone capture; acoustic echo cancellation, speaker-mic coupling, and ambient noise vary by device.
- **No automated Wispr recognition or WhatsApp auto-send:** All sends require explicit user preview/approval in `ReplyEditorScreen` (or watch plain-text approval).
- **Awaiting live API & hardware run:** All 57 JVM unit tests and debug APKs pass using `MockWebServer` and mocked audio/WhatsApp abstractions; live Google Cloud credentials and physical Wear OS + phone verification must still be executed on hardware.

---

## 8. Troubleshooting & End-to-End Hardware Checklist

### Troubleshooting
- **Watch stays Disconnected:** Confirm both APKs are built from the same project signing key (`applicationId = "com.flowbridge.companion"`), Wear OS companion app is connected, and Google Play Services is available on both devices.
- **`503 INTEGRATION_NOT_CONFIGURED` from backend:** `ai-backend/.env` is missing valid `GOOGLE_APPLICATION_CREDENTIALS`; manual Wispr dictation and WhatsApp sending in Reply Editor still work without backend speech bridging.
- **`BACKEND_TIMEOUT` / `BACKEND_UNAVAILABLE`:** Verify `uvicorn` is running, confirm `adb reverse tcp:8000 tcp:8000` (for `127.0.0.1:8000`), check firewall/LAN URL, and retry via **Retry Speech Bridge**.
- **`Notification unavailable` in Reply Editor:** The original WhatsApp notification was dismissed, replaced without a reply action, or invalidated by process restart. Wait for a new WhatsApp notification to reply.

### Final End-to-End Hardware & Live API Checklist
- [ ] `ai-backend/.env` configured with valid `GOOGLE_APPLICATION_CREDENTIALS` & `Test /health` shows STT + TTS ready.
- [ ] Both `mobile-debug.apk` and `wear-debug.apk` installed on paired phone + Wear OS watch.
- [ ] Phone **Notification Access** enabled for FlowBridge; **Official Wispr Flow** Accessibility + Bubble enabled.
- [ ] Incoming real WhatsApp notification appears on phone Dashboard and watch `WatchHomeScreen`.
- [ ] Watch **Voice Reply** grants mic permission, records WAV, transfers to phone, and shows **Audio Received (Phone)**.
- [ ] Phone `ReplyEditorScreen` opens, shows backend intermediate transcript & `TTS audio ready`, and **Experimental Wispr Bridge** plays/pauses/resumes/stops cleanly.
- [ ] Manual Wispr Flow Bubble inserts cleaned text into the Reply Editor `TextField`.
- [ ] **Preview -> Approve & Send** delivers message to the exact WhatsApp chat and watch updates to **Reply Sent**.
- [ ] Notification dismissal, mid-transfer cancellation, and watch disconnect/reconnect recovery behave cleanly without leftover cache files.
