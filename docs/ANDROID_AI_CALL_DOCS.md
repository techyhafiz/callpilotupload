# Phonexa — Official Android, Shizuku & AI Call Implementation Guide

This document compiles all official Android framework documentation, Shizuku `UserService` requirements, hardware-verified SIM audio interception details (Realme P1 / Android 16), Gemini Live API WebSocket specs, Groq Whisper rescue specs, and optional `sherpa-onnx` (`IndicConformer-HI`) integration rules needed to complete Phonexa (`com.callpilot.phone`, `compileSdk`/`targetSdk` 36, `minSdk` 26).

---

## 1. System Architecture Overview (On-Device Full-Duplex AI Call Loop)

Phonexa runs everything directly on the Android device (no PC bridge required) by combining standard Android Telecom roles (`ROLE_DIALER` + `ROLE_CALL_SCREENING`) with a privileged Shizuku `UserService` (`uid=2000`, `shell` context):

```text
┌────────────────────────────────────────────────────────────────────────────┐
│  Android OS Telecom & Audio Framework (API 26–36)                          │
│  • RoleManager: ROLE_DIALER (InCallService UI) + ROLE_CALL_SCREENING       │
│  • CallService : InCallService -> Call lifecycle, answer/hold/hangup,      │
│    CallEndpoint (Android 14–16), CallAudioState (API < 34)                 │
└───────────────┬──────────────────────────────────────────▲─────────────────┘
                │ Binder IPC (Call state)                  │
                ▼                                          │ Binder / CallEndpoint
┌──────────────────────────────────────────────────────────┴─────────────────┐
│  Phonexa App Process (com.callpilot.phone)                                   │
│                                                                            │
│  ┌─ 1. Audio Acquisition (Toggleable Source) ────────────────────────────┐ │
│  │  • Active Call: Shizuku ShellService RX (16 kHz mono PCM-16)          │ │
│  │  • Test Bench: In-App Mic / WAV Test Harness (16 kHz mono PCM-16)     │ │
│  └──────────────────────────┬────────────────────────────────────────────┘ │
│                             ▼                                              │
│  ┌─ 2. Phase 1 STT Pipeline (Per Speech Turn) ───────────────────────────┐ │
│  │  [DSP ~2 ms] 100 Hz 4th-order HPF + SNR-gated Wiener + p85 AGC +      │ │
│  │              tanh limiter + restore_presence() (1.9 kHz +9 dB shelf)  │ │
│  │      │                                                                │ │
│  │      ▼                                                                │ │
│  │  [VAD Slicer] 384 ms pre-speech ring, 700 ms hangover, 200 ms EOS     │ │
│  │      │                                                                │ │
│  │      ├─► [Primary Ear] models/gemini-3.5-transcribe-live (WebSocket)  │ │
│  │      │     + customVocabulary = ContactsCache names                   │ │
│  │      ├─► [Toggle: useGroqRescue ON/OFF] Groq whisper-large-v3         │ │
│  │      │     (temperature=0, en/hi hint, turbo 429 failover, slot guard)│ │
│  │      └─► [Toggle: useIndicHindi ON/OFF] IndicConformer-HI (188 MB)    │ │
│  │            (sherpa-onnx NeMo CTC downloaded on-demand in-app)         │ │
│  └──────────────────────────┬────────────────────────────────────────────┘ │
│                             ▼                                              │
│  ┌─ 3. AI Brain & Two-Way Voice Agent ───────────────────────────────────┐ │
│  │  • models/gemini-3.8-live (BidiGenerateContent, AUDIO out 24 kHz PCM) │ │
│  │  • System prompt (Profile + Mode: Busy/Driving/Sleeping/Exam/Lecture) │ │
│  │  • Live tools: get_current_time_ist, save_caller_message,             │ │
│  │    create_reminder, handoff_to_user, end_call                         │ │
│  │  • Receives Phase 1 STT verified transcript + slot_flags as context   │ │
│  │  • Barge-in: serverContent.interrupted -> instant TX flush (~3 ms)    │ │
│  └──────────────────────────┬────────────────────────────────────────────┘ │
│                             │ 24 kHz mono PCM-16 + Control Messages        │
└─────────────────────────────┼──────────────────────────────────────────────┘
                              │ LocalSocket / Binder Pipe (AIDL)
                              ▼
┌────────────────────────────────────────────────────────────────────────────┐
│  Shizuku UserService Process (ShellService, uid=2000 shell)                │
│  • RX Downlink: AudioManager.getCallDownlinkExtractionAudioRecord() 16 kHz │
│  • TX Uplink: AudioTrack(USAGE_CALL_ASSISTANT=17) + TYPE_TELEPHONY(18)     │
│               at 24 kHz mono MODE_STREAM (zero self-echo with RX)          │
│  • Mic Mute: IAudioService.setMicrophoneMute(mute, "com.android.shell"...) │
│  • Barge-In: tx.pause() -> tx.flush() -> tx.play() (~3 ms)                 │
└────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Android Telecom & Roles (`InCallService`, `CallScreeningService`, `CallEndpoint`, `RoleManager`)

Sources: Android Knowledge Base (`kb://android/develop/connectivity/telecom/dialer-app/index`, `kb://android/develop/connectivity/telecom/dialer-app/screen-calls`) & Android 14–16 Telecom APIs (`developer.android.com`).

### 2.1 Roles via `RoleManager`
| Role | Constant | Purpose in Phonexa | Associated Service |
|---|---|---|---|
| **Default Dialer** | `RoleManager.ROLE_DIALER` | Replaces the system phone UI, unlocks `InCallService`, lets Phonexa answer/reject/hold/swap/merge calls and call `TelecomManager.placeCall()`. | `CallService : InCallService` |
| **Call Screener** | `RoleManager.ROLE_CALL_SCREENING` | Screens incoming/outgoing calls before ringing (`5s` deadline), inspects STIR/SHAKEN verification status without `READ_CALL_LOG`, grants `SYSTEM_ALERT_WINDOW` eligibility. | `SimpleCallScreeningService : CallScreeningService` |

Requesting a role at runtime (user must consent in system dialog):
```kotlin
val roleManager = context.getSystemService(RoleManager::class.java)
if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
    !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
) {
    roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
}
```

### 2.2 Important `InCallService` vs `CallScreeningService` Boundary
- `CallScreeningService.onScreenCall(callDetails)` is **strictly for filtering** (`respondToCall(callDetails, response)` within **5 seconds**). It cannot replace or suppress the incoming call UI when a call is allowed.
- `InCallService` (`CallService.kt`) handles all active/ringing/holding calls and owns the UI (`CallActivity`) plus audio routing.

### 2.3 Audio Routing: `CallEndpoint` (Android 14–16) vs `CallAudioState` (Deprecated)
Google deprecated `getCallAudioState()`, `setAudioRoute()`, and `onCallAudioStateChanged()` in Android 14 (API 34) in favor of `CallEndpoint`:
- `onCallEndpointChanged(callEndpoint: CallEndpoint)`
- `onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>)`
- `onMuteStateChanged(isMuted: Boolean)`
- `requestCallEndpointChange(endpoint, executor, OutcomeReceiver)`

> **Status in Phonexa:** [CallService.kt](file:///a:/MYAPPS/AI-DIALER/app/src/main/kotlin/com/callpilot/phone/services/CallService.kt) and [CallManager.kt](file:///a:/MYAPPS/AI-DIALER/app/src/main/kotlin/com/callpilot/phone/helpers/CallManager.kt) already implement both the modern Android 14–16 `CallEndpoint` APIs and the legacy `CallAudioState` fallback.

### 2.4 Core Call Control Patterns (Answer for AI, Outbound AI Call, Handback to User)
1. **Accept / Auto-Answer for AI (`STATE_RINGING` -> `STATE_ACTIVE`)**:
   ```kotlin
   call.answer(VideoProfile.STATE_AUDIO_ONLY)
   ```
   Wait for `Call.Callback.onStateChanged(call, Call.STATE_ACTIVE)` (and `AudioManager.getMode() == AudioManager.MODE_IN_CALL`) before starting TX uplink writes.
2. **Place Outbound AI Call ("Ask AI to call")**:
   ```kotlin
   val telecomManager = context.getSystemService(TelecomManager::class.java)
   val uri = Uri.fromParts("tel", phoneNumber, null)
   val extras = Bundle().apply {
       // Optional: PhoneAccountHandle for dual-SIM selection via EXTRA_PHONE_ACCOUNT_HANDLE
   }
   telecomManager.placeCall(uri, extras)
   ```
   Track the newly added outgoing `Call` in `CallService.onCallAdded(call)` -> wait for `Call.STATE_ACTIVE` -> begin AI greeting on TX uplink.
3. **Seamless Handback to User ("Take over call")**:
   1. Stop forwarding AI TX frames and send `MSG_BARGE_IN_FLUSH` (`tx.pause()` + `tx.flush()` + `tx.play()`) to clear any queued AI speech.
   2. Unmute the physical device microphone via `IAudioService.setMicrophoneMute(false, ...)` (`MSG_SET_MIC_MUTE = 0`) so the user's voice reaches the caller immediately.
   3. Ensure `CallEndpoint` is switched to the user's preferred route (`TYPE_EARPIECE`, `TYPE_SPEAKER`, `TYPE_BLUETOOTH`, or `TYPE_WIRED_HEADSET`) via `CallManager` / `requestCallEndpointChange()`.
   4. Keep RX live captions running silently (optional live assist mode) or stop the AI bridge cleanly when the call ends.

---

## 3. Call Audio Interception, Uplink Injection & Mic Mute

Sources: Android Knowledge Base (`kb://android/media/platform/sharing-audio-input`), Android Framework `@SystemApi` (`android.media.AudioManager`), and hardware-verified Realme P1 (`RMX3870`, Android 16 / MediaTek `mt6877`) testing ([REALME_P1_SIM_AUDIO_GEMINI_LIVE_GUIDE.md](file:///C:/Users/mujaw/Downloads/Realme-SIM-Audio-Test%20(2)/Realme-SIM-Audio-Test-v3/REALME_P1_SIM_AUDIO_GEMINI_LIVE_GUIDE.md), [PhoneAudioBridge.java](file:///C:/Users/mujaw/Downloads/Realme-SIM-Audio-Test%20(2)/Realme-SIM-Audio-Test-v3/gemini-live-call/PhoneAudioBridge.java)).

### 3.1 Why Standard Apps Get Silence (`Sharing audio input`)
Per the official Android 10–16 **Voice call + ordinary app** policy:
- When `AudioManager.getMode()` is `MODE_IN_CALL` (`2`) or `MODE_IN_COMMUNICATION` (`3`), **only** the active call, a visible `AccessibilityService`, or a privileged component holding `CAPTURE_AUDIO_OUTPUT` / `CALL_AUDIO_INTERCEPTION` can capture downlink (`VOICE_DOWNLINK` / `TYPE_TELEPHONY`) or inject uplink audio.
- Ordinary third-party apps attempting `AudioRecord` during a cellular call receive **all-zero silence** (`isClientSilenced() == true` in `AudioRecordingConfiguration`).
- Running Phonexa's audio bridge inside Shizuku's `UserService` (`uid=2000`, `shell`) grants `CALL_AUDIO_INTERCEPTION` & `CAPTURE_AUDIO_OUTPUT` without root.

### 3.2 RX Downlink Capture (`16000 Hz` Mono PCM-16)
Inside `ShellService` (`uid=2000`), only while `AudioManager.getMode() == AudioManager.MODE_IN_CALL`:
```java
// 1. Optional preflight check:
boolean ok = (Boolean) audioManager.getClass()
    .getMethod("isPstnCallAudioInterceptable")
    .invoke(audioManager);

// 2. Build 16 kHz mono PCM-16 AudioFormat (matches Gemini Live native RX directly):
AudioFormat rxFormat = new AudioFormat.Builder()
    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
    .setSampleRate(16000)
    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
    .build();

// 3. Acquire extraction AudioRecord (@SystemApi, requires CALL_AUDIO_INTERCEPTION):
AudioRecord rx = (AudioRecord) audioManager.getClass()
    .getMethod("getCallDownlinkExtractionAudioRecord", AudioFormat.class)
    .invoke(audioManager, rxFormat);

rx.startRecording();
// Initial warmup ~80 ms on first read(), then READ_BLOCKING yields 20 ms chunks (320 shorts)
short[] buf = new short[320];
int read = rx.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
```
Optional silence monitoring in Android 11+: `rx.registerAudioRecordingCallback(executor, callback)` checks `config.isClientSilenced()`.

### 3.3 TX Uplink Injection (`24000 Hz` Mono PCM-16) — Critical Android 16 Bug & Fix
- **DO NOT USE `AudioManager.getCallUplinkInjectionAudioTrack(AudioFormat)`** on Realme/Oplus Android 16:
  Android internally attaches `FLAG_CALL_REDIRECTION` (`0x10000`), causing `APM_AudioPolicyManager` to fail device sync (`Invalidate 14 stream type`) and fail with `TX_WRITE_ERROR=-6` (`ERROR_DEAD_OBJECT`).
- **VERIFIED WORKING FIX:** Build `AudioTrack` directly with `USAGE_CALL_ASSISTANT` (`17`) (without `FLAG_CALL_REDIRECTION`) and call `setPreferredDevice(TYPE_TELEPHONY = 18)`:

```java
// 1. Find AudioDeviceInfo with type == 18 (AudioDeviceInfo.TYPE_TELEPHONY)
AudioDeviceInfo telephonyTx = null;
for (AudioDeviceInfo dev : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
    if (dev.getType() == 18) { // AudioDeviceInfo.TYPE_TELEPHONY
        telephonyTx = dev;
        break;
    }
}

// 2. Build AudioAttributes with hidden @SystemApi usage USAGE_CALL_ASSISTANT = 17
AudioAttributes.Builder aab = new AudioAttributes.Builder()
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH); // 1
aab.getClass().getMethod("setSystemUsage", int.class).invoke(aab, 17);
AudioAttributes attrs = aab.build();

// 3. 24000 Hz mono PCM-16 (matches Gemini Live native TX output with 0 resampling)
AudioFormat txFormat = new AudioFormat.Builder()
    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
    .setSampleRate(24000)
    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
    .build();

// 4. 200 ms buffer (9600 bytes), MODE_STREAM, PERFORMANCE_MODE_NONE (AudioOut_2D has no FastMixer)
AudioTrack tx = new AudioTrack.Builder()
    .setAudioAttributes(attrs)
    .setAudioFormat(txFormat)
    .setBufferSizeInBytes(Math.max(24000 * 2 / 5, 4096))
    .setTransferMode(AudioTrack.MODE_STREAM)
    .build();

if (telephonyTx != null) {
    tx.setPreferredDevice(telephonyTx);
}
tx.play();
```
- **Hardware behaviors verified on Realme P1 (`RMX3870`):**
  - **Zero self-echo:** Loud TX uplink injection (`880 Hz`, amp `18000`) produces zero bleed into RX downlink (`RMS 5.7`, `peak 15`).
  - **Instant Barge-In (`~3 ms`):** Calling `tx.pause()`, `tx.flush()`, `tx.play()` clears queued AI speech in `~2.99 ms` whenever the human caller interrupts.
  - **HAL Standby Recovery:** After `>1000 ms` of silence, MediaTek closes `pcmMixerOff()`, and the next `tx.write()` automatically re-opens `pcmMixerOn()` without recreating `tx`.
  - **Never call `AudioManager.getStreamVolume(14)`** (`IllegalArgumentException`); use `tx.setVolume(0.0f..1.0f)` instead.
  - **Only open RX/TX during `MODE_IN_CALL` (`2`)** and release both immediately when mode leaves `2`.

### 3.4 Muting the Physical Phone Microphone (`uid=2000`)
When AI handles the call (before user handback), mute the physical handset mic so room noise is not transmitted to the caller:
- **DO NOT** call `audioManager.setMicrophoneMute(true)` on an `AudioManager` instantiated inside a context-less Shizuku process (throws `NullPointerException` on `Context.getOpPackageName()`).
- **Working `IAudioService` call under `uid=2000`:**
  ```java
  Class<?> sm = Class.forName("android.os.ServiceManager");
  IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "audio");
  Object audioSvc = Class.forName("android.media.IAudioService$Stub")
      .getMethod("asInterface", IBinder.class).invoke(null, binder);
  // Android 16 signature: (boolean on, String callingPackage, int userId, String attributionTag)
  // Fallback for 3-arg signature also supported (see PhoneAudioBridge.java lines 404-414).
  ```
- **Mandatory safety:** Always capture the original mute state before AI muting, register a JVM/service shutdown hook + call-end cleanup, and restore `setMicrophoneMute(originalMute)` on **call end**, **barge-in handback**, or **disconnect**.

---

## 4. Shizuku `UserService` (`uid=2000`) & Android 14–16 Hidden API Rules

Sources: Official RikkaApps Shizuku documentation & Android 14–16 non-SDK interface restrictions (`developer.android.com`).

### 4.1 Hidden API Bypass via `UserService`
- Android blocks non-SDK (`@hide` / `@SystemApi`) reflection inside normal app processes based on `targetSdkVersion` (`hiddenapi-flags.csv`).
- A **Shizuku `UserService`** executes inside an external process spawned by Shizuku (`uid=2000` ADB shell or `uid=0` root), which is **exempt from app non-SDK restrictions** and holds `shell` permissions (`CALL_AUDIO_INTERCEPTION`, `CAPTURE_AUDIO_OUTPUT`).

### 4.2 Official Shizuku `UserService` Rules & Caveats
1. **Manifest & R8 (`@Keep`):** Annotate the service class and both its no-arg and `(Context?)` constructors with `@Keep` (already done in [ShellService.kt](file:///a:/MYAPPS/AI-DIALER/app/src/main/kotlin/com/callpilot/phone/recorder/ShellService.kt)).
2. **Lifecycle Cleanup:** `destroy()` must stop active audio streams, unmute the physical mic if muted by us, close sockets/pipes, and call `exitProcess(0)`.
3. **Context Limitations:** Official Shizuku docs warn that `UserService` does **not** run in a real application process — avoid `Context.registerReceiver()` or `Context.getContentResolver()` inside `ShellService`. Perform all Contacts lookups (`ContactsCache`), networking (OkHttp/WebSockets), SQLite/SharedPreferences, and UI updates in the **app process**, using AIDL + `LocalServerSocket`/`ParcelFileDescriptor` purely for PCM streaming and control commands.
4. **Extending `IShellService.aidl` (preserving existing call recording):**
   Add dedicated full-duplex AI call audio methods alongside `startRecording` (`= 1`) and `stopRecording` (`= 2`) in [IShellService.aidl](file:///a:/MYAPPS/AI-DIALER/app/src/main/aidl/com/callpilot/phone/recorder/IShellService.aidl):
   - `boolean isCallAudioInterceptable() = 3;`
   - `boolean startAiCallBridge(String socketName) = 4;` (creates abstract `LocalServerSocket` carrying the 5-frame protocol from `PhoneAudioBridge.java`: `MSG_RX_PCM=0x01`, `MSG_TX_PCM=0x02`, `MSG_BARGE_IN_FLUSH=0x03`, `MSG_CALL_STATE=0x04`, `MSG_SET_MIC_MUTE=0x05`)
   - `void stopAiCallBridge() = 5;`
   - `void flushAiTxAudio() = 6;`
   - `void setPhysicalMicMuted(boolean muted) = 7;`

### 4.3 Shizuku Preflight & User Guidance
Check `Shizuku.pingBinder()` -> `Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED` -> `Shizuku.requestPermission(...)` before binding `ShellService` via `Shizuku.bindUserService(args, connection)`. Surface clear status in AI Settings / Assistant tab (Stopped / Permission Needed / Ready / Active).

---

## 5. Android 14–16 Permissions & Foreground Service (`FGS`) Requirements

Sources: Android Knowledge Base (`kb://android/develop/background-work/services/fgs/service-types`, `kb://android/about/versions/14/changes/fgs-types-required`, `kb://android/about/versions/15/changes/foreground-service-types`).

### 5.1 Manifest Audit for Phonexa ([AndroidManifest.xml](file:///a:/MYAPPS/AI-DIALER/app/src/main/AndroidManifest.xml))
| Permission / Component | Status in Phonexa | Action Needed |
|---|---|---|
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_PHONE_CALL` | Already declared | Keep (`CallService` uses `phoneCall`) |
| `MANAGE_OWN_CALLS`, `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_PHONE_STATE`, `MODIFY_AUDIO_SETTINGS`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `SYSTEM_ALERT_WINDOW` | Already declared | Keep |
| `ShizukuProvider` & `<queries> moe.shizuku.privileged.api` | Already declared | Keep |
| **`android.permission.INTERNET`** | **MISSING** | **MUST ADD** — Required for Gemini Live WebSocket, Groq Whisper REST, & `IndicConformer-HI` model download |
| **`android.permission.ACCESS_NETWORK_STATE`** | **MISSING** | **MUST ADD** — Check Wi-Fi vs metered cellular before `188 MB` download |
| **`android.permission.RECORD_AUDIO`** | **MISSING** | **MUST ADD** — Required for in-app Mic STT Test Mode & `microphone` FGS type (runtime-requested) |
| **`android.permission.FOREGROUND_SERVICE_MICROPHONE`** | **MISSING** | **MUST ADD** — Required if Mic Test / background recording runs via an FGS |

### 5.2 Android 14–16 Foreground Service Runtime Rules
1. **`phoneCall` FGS (`ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL`)**:
   - Prerequisite: App holds `ROLE_DIALER` or `MANAGE_OWN_CALLS` (Phonexa has both).
   - Valid for an ongoing AI call handling service while a `Call` is active/ringing.
   - **Android 15 restriction:** Never start a `phoneCall` FGS from `BOOT_COMPLETED` (throws `ForegroundServiceStartNotAllowedException`). Start only when `CallService.onCallAdded()` or an active call interaction triggers it.
2. **`microphone` FGS (`ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE`)**:
   - Prerequisite: Runtime `RECORD_AUDIO` permission granted **before** calling `startForeground(..., FOREGROUND_SERVICE_TYPE_MICROPHONE)`.
   - **While-in-use (WIU) restriction:** Cannot start a `microphone` FGS from the background; only start when the user actively taps "Test Mic" in the foreground UI (or include `"phoneCall|microphone"` only when `RECORD_AUDIO` is already granted).

---

## 6. Phase 1 STT Engine Architecture & Live Toggles

Mapped directly from [android_phase1_stt_spec.md](file:///c:/Users/mujaw/.gemini/antigravity/brain/493530cd-ba38-45d6-898d-efca27e09458/android_phase1_stt_spec.md) and its reference implementations:

### 6.1 Stage 1: On-Device DSP (Pure Kotlin, ~2 ms, 0 MB)
1. **`ultra_dsp()`** (`ultra_stt_v3.py`):
   - **100 Hz 4th-order Butterworth High-Pass Filter** (`sosfilt` biquad cascade on `FloatArray` / `DoubleArray`).
   - **SNR-gated STFT Wiener Denoiser**: Compute 20 ms block RMS (`320` samples @ 16 kHz); `snrDb = 20 * log10(p85 / p15)`. If `snrDb < 11.5`: 512-sample FFT with 384-sample overlap (`75%`), noise floor = `20th percentile` magnitude per bin, Wiener gain clamped to `[0.18, 1.0]` smoothed with `3x3` box filter, inverse STFT overlap-add.
   - **Safe `p85` AGC + `tanh` Limiter**: Scale if `p85 > 30` toward `5000.0` (clamped `[0.3x, 4.0x]`), then `30000.0 * tanh(x / 30000.0)`.
2. **`restore_presence()`** (`ultra_stt_v6.py`):
   - Welch PSD spectral tilt check (`3000–6000 Hz` vs `400–1800 Hz`): if muffled telephony speech, blend a bounded `1.9 kHz`, `+9 dB`, `Q = 0.707` biquad high-shelf lift and peak-normalize `<= 31500`.

### 6.2 Stage 2: Turn Segmentation (VAD)
- Modeled on `audio_pipeline.py`: `32 ms` frames (`512` samples @ 16 kHz), `384 ms` pre-speech ring buffer, `700 ms` hangover, `200 ms` end-of-speech trigger.
- Feeds finished speech turns (`16 kHz` mono PCM-16) to the STT orchestrator and sends `realtimeInput.audioStreamEnd = true` for **Hybrid VAD** fast finalization.

### 6.3 Stage 3: Primary Ear (`models/gemini-3.5-transcribe-live`)
- Endpoint: `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$GEMINI_API_KEY`
- Official WebSocket Setup message:
  ```json
  {
    "setup": {
      "model": "models/gemini-3.5-transcribe-live",
      "generationConfig": { "responseModalities": ["TEXT"] },
      "inputAudioTranscription": {
        "languageCodes": [],
        "customVocabulary": ["...contacts from ContactsCache..."]
      }
    }
  }
  ```
- Stream DSP-cleaned PCM with adaptive leading/trailing silence padding in `6400`-byte (`200 ms`) Base64 chunks (`"mimeType": "audio/pcm;rate=16000"`), then `"audioStreamEnd": true`, collecting `serverContent.inputTranscription.text`. Prewarm the next socket connection while decoding so consecutive turns have near-zero handshake latency.

### 6.4 Stage 4: Rescue & Verification Ear (`Groq whisper-large-v3` — Runtime Toggleable)
- **Live Toggle (`useGroqRescue`: ON/OFF)** exposed both in AI Settings **and** live during calls / Mic-WAV Test Bench so the user can test Gemini-only vs Gemini+Groq side-by-side at any time.
- **4 Trigger Rules** (`~20–25%` of turns when ON):
  1. Empty result, 3× character/word repetition, or Urdu/Arabic/foreign script (`\u0600-\u06ff` or Latin-extended accents).
  2. Lone contact-name echo (matches caller/contact name only) or short fragment.
  3. Mixed Hinglish (`3%–85%` Devanagari ratio) or truncated (`< 0.9` words/sec on `>= 4s` audio).
  4. Sensitive bank/numeric slot token (`PIN`, `IFSC`, `OTP`, `CVV`, `account`, or `>= 3` consecutive digits / `>= 3` uppercase letters).
- **Endpoint:** `POST https://api.groq.com/openai/v1/audio/transcriptions` (multipart WAV, `model = whisper-large-v3`, `temperature = 0`, `language = en` or `hi` via `language_hint()`). Fails over to `whisper-large-v3-turbo` on `429` cooldown, filters Whisper silence hallucinations (`is_bad_whisper_v5`), and never overwrites clean pure-Hindi Gemini Live output unless broken/empty/Urdu/echo.
- **Slot Guard (`slot_flags`):** If sensitive tokens/digits from the primary hypothesis are not independently confirmed by Groq (when Groq is ON) or have uncertain mismatch, flag them visually in the transcript UI (`[Verify: 4821]`) so neither the user nor AI trusts an unverified OTP/PIN/IFSC.

### 6.5 Stage 5: Optional Hindi Boost (`IndicConformer-HI`, 188 MB — In-App Optional Download + Live Toggle)
Sources: `sherpa-onnx` official Android AAR docs + [ultra_stt_v3.py](file:///C:/Users/mujaw/.gemini/antigravity/brain/493530cd-ba38-45d6-898d-efca27e09458/scratch/bench_5k/ultra_stt_v3.py#L114-L147).
- **Bundle & Runtime Toggle (`useIndicHindi`: ON/OFF):**
  - Core APK stays small (`sherpa-onnx` AAR only; `188 MB` ONNX model weights are **not** bundled in the APK).
  - **In-App Optional Manager:** User can download/pause/delete `hi/model.int8.onnx` (`~188 MB`) + `tokens.txt` from `https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx` into `context.filesDir/models/indicconformer-hi/` with live progress bar (Wi-Fi recommended check).
  - User can toggle `IndicConformer-HI` **ON/OFF** live during a call or inside the Test Bench (automatically enabled/disabled only if downloaded; prompts one-tap download if tapped while not downloaded).
- **Kotlin Usage Pattern (`OfflineRecognizer`):**
  ```kotlin
  val recognizer = OfflineRecognizer(
      context = context,
      config = OfflineRecognizerConfig(
          modelConfig = OfflineModelConfig(
              nemo = OfflineNemoEncDecCtcModelConfig(model = "$dir/model.int8.onnx"),
              tokens = "$dir/tokens.txt",
              numThreads = 4,
              provider = "cpu",
          ),
          decodingMethod = "greedy_search",
      )
  )
  val stream = recognizer.createStream()
  stream.acceptWaveform(floatSamplesNormalized, 16000)
  recognizer.decode(stream)
  val hiText = stream.result.text.trim()
  stream.release()
  ```

---

## 7. Gemini Live Voice Agent (`models/gemini-3.8-live`) & Full Two-Way Call Protocol

Sources: Official Gemini Live API WebSocket docs (`gemini-api-guides/live-api/get-started-websocket.md`, `session-management.md`, `live-transcribe.md`).

### 7.1 Two-Way Voice Session Configuration
- **Endpoint:** `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$GEMINI_API_KEY`
- **Model:** `models/gemini-3.8-live`
- **Setup Frame (`BidiGenerateContentSetup`):**
  - `generationConfig.responseModalities`: `["AUDIO"]` (outputs native **`24 kHz` mono 16-bit LE PCM** -> feeds directly into `ShellService` TX uplink `AudioTrack`!)
  - `speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName`: user-selectable voice (e.g., `Charon`, `Puck`, `Kore`, `Aoede`)
  - `systemInstruction`: Dynamic prompt built from Phonexa's active **Assistant Mode** (`Busy`, `Driving`, `Sleeping`, `Exam`, `Lecture`, custom "Ask AI to call" objective, caller name/relationship/category from `ContactsCache`, and IST clock)
  - `inputAudioTranscription` & `outputAudioTranscription`: `{}` (records both caller & AI turns into call transcript)
  - `contextWindowCompression`: `{ "slidingWindow": {} }` (prevents token-limit disconnect on long calls)
  - `sessionResumption`: `{ "handle": lastResumptionHandle }` (resumes seamlessly across periodic WebSocket resets; tokens valid 2 hours)
  - `tools`: `functionDeclarations` for:
    - `get_current_time_ist`
    - `save_caller_message(caller_name, summary, urgency, callback_requested)`
    - `create_reminder(title, when_text)`
    - `handoff_to_user(reason)` — alerts user + triggers immediate AI mute/unmute handback
    - `end_call(reason)` — cleanly terminates `Call` via `CallManager` after polite sign-off

### 7.2 Real-Time Loop Handling
| Server Message Field | Action in Phonexa |
|---|---|
| `serverContent.modelTurn.parts[].inlineData` (`audio/pcm`) | Decode Base64 `24 kHz` PCM -> push to `ShellService` TX uplink queue (or local speaker in Test Mode) |
| `serverContent.interrupted == true` | **Caller barged in!** Immediately flush local TX queue and invoke `MSG_BARGE_IN_FLUSH` (`tx.pause() + tx.flush() + tx.play()`) in `~3 ms` |
| `serverContent.outputTranscription.text` | Append AI subtitle chunk to live in-call transcript UI |
| `toolCall.functionCalls[]` | Execute tool locally (save caller note, handoff to user, hang up) and send `toolResponse.functionResponses[]` back immediately |
| `sessionResumptionUpdate.newHandle` | Cache latest resumption handle if `resumable == true` |
| `goAway` | Pre-open a replacement WebSocket using `sessionResumption.handle` before `timeLeft` expires |

### 7.3 Coordinating Phase 1 Accurate STT with Live AI Voice
- Audio frames from `ShellService` RX (`16 kHz`) are cleaned by on-device DSP and fed to both the Phase 1 STT pipeline (`gemini-3.5-transcribe-live` + optional Groq/IndicConformer + `slot_flags`) and the Voice session.
- Whenever Phase 1 STT finalizes a rescued Hindi/Hinglish/sensitive-slot turn (or flags an uncertain `PIN`/`OTP`/`IFSC`), Phonexa injects an authoritative clarification/note into the Voice session and UI so critical numbers or Hindi details are never hallucinated.

---

## 8. API Keys, Privacy & Debug Auto-Load Strategy
- **Never commit secrets to git.**
- Read optional `GEMINI_API_KEY` and `GROQ_API_KEY` in `app/build.gradle.kts` from root `local.properties` (already `.gitignore`d) or environment variables into `BuildConfig.DEBUG_GEMINI_API_KEY` / `BuildConfig.DEBUG_GROQ_API_KEY` for `debug` builds **only** (`""` for `release`).
- Persist runtime user edits (API keys, voice choice, toggles for Groq rescue & IndicConformer-HI, HF/custom overrides) in private app `SharedPreferences` (pre-seeding from `BuildConfig` in debug if blank), editable anytime inside **Assistant Settings / AI Setup**.

---

## 9. Planned Gradle Dependencies & Verification Plan
- **Networking / WebSockets / Downloads:** `com.squareup.okhttp3:okhttp:4.12.0` (single clean client for Gemini `BidiGenerateContent` WebSockets, Groq multipart WAV upload, and streaming resumable `188 MB` `IndicConformer-HI` model download).
- **On-Device Optional Hindi ASR (`IndicConformer-HI`):** Official `sherpa-onnx` Android AAR (`com.k2fsa.sherpa.onnx.OfflineRecognizer` with `OfflineNemoEncDecCtcModelConfig`, `armeabi-v7a` / `arm64-v8a` native libs; optional `abiFilters` or ABI splits if desired later).
- **DSP:** Pure Kotlin `FloatArray`/`DoubleArray` radix-2 FFT + Butterworth SOS biquads (0 native size overhead, deterministic JVM unit tests against reference vectors from `v6_real_14.jsonl`).
- **Verification Strategy:**
  1. JVM unit tests for DSP (`ultra_dsp`, `restore_presence`), VAD slicer, trigger rules, `slot_flags`, `language_hint`, `is_bad_whisper_v5`, Gemini WS JSON codecs, and AI Call state machine (auto-answer, barge-in flush, handback restore).
  2. Live device verification on `RMX3870` via ADB: Mic/WAV Test Bench with live **Groq ON/OFF** and **IndicConformer-HI ON/OFF** switches, followed by live SIM call interception + AI speaking + Handback-to-user verification via Shizuku.
