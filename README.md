# FlowBridge

Voice-first messaging companion powered by **Official Wispr Flow**, Wear OS, and WhatsApp notification replies.

## Current Status: Phase C — Watch Voice Recording & Audio Transfer

### Modules
- `:shared` (`com.flowbridge.shared`) — Shared Wear OS Data Layer protocol (`WearDataPaths`, `WearCommand`, `WearProtocolCodec`, DTOs), `ReplySessionStateMachine`, and `WavHeaderCodec` / `WavAudioSpec`.
- `:mobile` (`com.flowbridge.companion`) — Android phone companion app (`NotificationListenerService` for `com.whatsapp`, in-memory `NotificationRepository`, `PhoneWearDataLayerManager`, `PhoneWearListenerService`, `WhatsAppReplyCoordinator`, `PrivateCacheAudioStorageManager`, `PhoneAudioTransferCoordinator`, and dark Jetpack Compose UI).
- `:wear` (`com.flowbridge.companion.wear`, `applicationId = com.flowbridge.companion`) — Wear OS smartwatch app built with Jetpack Compose for Wear OS (`WatchHomeScreen`, `WatchDetailScreen`, `WatchReplyFlowScreen`, `WearVoiceRecorder`, `WatchWearDataLayerClient`, `WatchWearListenerService`).
- `ai-backend/` — Reserved for the Phase D Python FastAPI Google STT -> Google TTS bridge.

### Not Implemented Yet (Scheduled for Phases D–F)
- Python FastAPI AI backend with Google Cloud STT / TTS / Translation (Phase D)
- Official Wispr Flow experimental capture host & dictation bridge (Phase E)
- End-to-end voice-to-Wispr-to-WhatsApp workflow wiring (Phase F)

---

## Building & Testing

### Prerequisites
- Android SDK Platform 36, Build Tools 36.0.0, and Platform Tools (`local.properties` pointing to your Android SDK)
- JDK 17+ (tested with JDK 25 targeting JVM 17 bytecode)

> **Windows PowerShell note:** If your Windows `PATH` contains an unmatched double-quote (`"`), sanitize `PATH` in the current shell before running Android unit tests (`$env:PATH = $env:PATH -replace '"', ''`).

### Build Phone App (`:mobile`)
```powershell
.\gradlew.bat :mobile:assembleDebug
```
Output APK: `mobile\build\outputs\apk\debug\mobile-debug.apk`

### Build Wear OS App (`:wear`)
```powershell
.\gradlew.bat :wear:assembleDebug
```
Output APK: `wear\build\outputs\apk\debug\wear-debug.apk`

### Run All Unit Tests
```powershell
.\gradlew.bat :shared:test :mobile:testDebugUnitTest :wear:testDebugUnitTest
```

---

## Permissions & Audio Specifications

### Required Permissions
- **Phone (`:mobile`) — Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`)**: Required to detect `com.whatsapp` notifications and retain in-memory `RemoteInput` / `PendingIntent` reply handles.
- **Watch (`:wear`) — Microphone (`android.permission.RECORD_AUDIO`)**: Requested **only when the user taps Voice Reply**. Denied permissions are handled gracefully without crashing, and plain-text **Text Reply** remains available.

### Audio Format (`WavAudioSpec`)
- **Encoding:** Uncompressed PCM 16-bit (`ENCODING_PCM_16BIT`)
- **Sample Rate:** `16,000 Hz`
- **Channels:** Mono (`CHANNEL_IN_MONO`, 1 channel)
- **Container:** Standard 44-byte RIFF/WAVE header (`audio/wav`)
- **Limits:** Minimum `300 ms` (`9,600` PCM bytes), maximum `60,000 ms` (`1,920,000` PCM bytes / `1,920,044` total WAV bytes).

---

## Recording & Audio Transfer Workflows

### Watch Recording Workflow
1. Open a replyable WhatsApp notification on the watch (`WatchDetailScreen`).
2. Tap **Voice Reply** (or **Text Reply** for Phase B plain-text reply).
3. Grant microphone permission if prompted.
4. Watch requests a `replySessionId` (`START_REPLY` -> `REPLY_SESSION_CREATED`) and starts `AudioRecord` (`RECORDING_STARTED`), displaying a live recording indicator and `MM:SS` timer.
5. Tap **Stop & Transfer** (or **Cancel** to abort and discard the temp recording).

### Watch-to-Phone Audio Transfer Workflow
1. After stopping, `WearVoiceRecorder` finalizes the 44-byte WAV header and validates the recording.
2. `WatchWearDataLayerClient` uploads the WAV file as a Wear OS `DataClient` `Asset` at `/flowbridge/audio/<replySessionId>` (never inside a small `MessageClient` payload) and sends `AUDIO_READY` metadata (`replySessionId`, `notificationKey`, `senderName`, sample rate, channels, bit depth, duration, byte size) via `MessageClient`.
3. Duplicate transfer requests for the same `replySessionId` are blocked.
4. `PhoneWearListenerService` reads the `Asset` stream (capped to `MAX_WAV_BYTES`), removes the Data Layer `DataItem`, validates WAV container + metadata via `PhoneAudioTransferCoordinator` & `PrivateCacheAudioStorageManager`, and replies with `AUDIO_RECEIVED` or `AUDIO_FAILED`.

### Temporary Storage Behavior
- **Watch (`:wear`):** Recordings are written to app-private `cacheDir/voice_replies/<replySessionId>.wav` and deleted immediately upon cancellation, failure, or transfer completion.
- **Phone (`:mobile`):** Validated recordings are stored strictly in app-private `cacheDir/flowbridge_audio/<replySessionId>.wav` (never external/public storage) and deleted when the session is cancelled, failed, or its original notification is dismissed.

---

## Installing & Testing on Emulator or Physical Watch

> **Package Identity:** Both `:mobile` and `:wear` use `applicationId = "com.flowbridge.companion"` and share the debug signing key so Wear OS Data Layer communication works properly.

1. Pair your Android phone (or emulator) with your Wear OS watch (or Wear OS emulator).
2. Install both APKs:
   ```powershell
   adb -s <PHONE_SERIAL> install -r mobile\build\outputs\apk\debug\mobile-debug.apk
   adb -s <WATCH_SERIAL> install -r wear\build\outputs\apk\debug\wear-debug.apk
   ```
3. On the phone, grant **Notification Access** to **FlowBridge** and confirm **Wear OS Watch Link** shows **Connected**.
4. Send a WhatsApp message to the phone, open it on the watch, tap **Voice Reply**, grant microphone access, speak, and tap **Stop & Transfer**.
5. Confirm the watch displays **Voice audio received by phone** and the phone Dashboard lists the active session in `TRANSFERRING` state with cached audio duration/size.

---

## Known Physical-Device Requirements & Limitations
- **Hardware Microphone & Live Data Layer:** `AudioRecord` capture, Wear OS mic permission prompts, `Asset` transfer over Bluetooth/Wi-Fi, and live WhatsApp `RemoteInput` delivery require a real paired Wear OS watch (or Wear OS emulator with audio input + Google Play Services) and an Android phone with WhatsApp installed.
- **Phase D–F Pending:** In Phase C, valid watch audio stops cleanly at `TRANSFERRING` in private phone storage; Google STT, Google TTS, and Official Wispr Flow processing are **NOT IMPLEMENTED** yet.
