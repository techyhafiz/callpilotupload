# Android Platform & Security Compliance Report (`targetSdk = 36`)

Verifies Phonexa's telephony, permissions, background execution, privacy, and security patterns against official Android developer documentation (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`).

---

## 1. Telecom Framework, `InCallService` & Default Dialer Role

- **Default Dialer (`RoleManager.ROLE_DIALER`)**: Checked and requested via `RoleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)` on Android Q+ (`SimpleActivity.kt`), with intent filters for `ACTION_DIAL`, `ACTION_VIEW` (`tel:`), `ACTION_CALL_BUTTON`, and Contacts intents in `AndroidManifest.xml`.
  - Official reference: https://developer.android.com/reference/android/app/role/RoleManager#ROLE_DIALER
  - Build a calling app guide: https://developer.android.com/develop/connectivity/telecom/dialer-app
- **`InCallService` & `CallService`**: Bound exclusively by Telecom (`BIND_INCALL_SERVICE` permission, `METADATA_IN_CALL_SERVICE_UI = true`, `METADATA_IN_CALL_SERVICE_RINGING = true`). Manages full call lifecycle, call waiting, conference children (`isChildCall`), hold/unhold, DTMF (`playDtmfTone`/`stopDtmfTone`), and safe cleanup in `onDestroy()`.
  - Official reference: https://developer.android.com/reference/android/telecom/InCallService
- **API 34+ Audio Routing (`CallEndpoint`) & Compatibility (`CallAudioState`)**: `CallService` overrides `onCallEndpointChanged`, `onAvailableCallEndpointsChanged`, and `onMuteStateChanged` on Android 14+ (API 34+) and falls back to `onCallAudioStateChanged` / `setAudioRoute` on API 26–33, avoiding deprecated audio-state leaks.
  - Official reference: https://developer.android.com/reference/android/telecom/CallEndpoint
- **Call Screening (`CallScreeningService` / `RoleManager.ROLE_CALL_SCREENING`)**: `SimpleCallScreeningService` holds `BIND_SCREENING_SERVICE`, exempts emergency numbers & `PROPERTY_EMERGENCY_CALLBACK_MODE`, and evaluates blocklists off the main thread before calling `respondToCall(...)`.
  - Official reference: https://developer.android.com/reference/android/telecom/CallScreeningService

---

## 2. Emergency Calling & Telecom Intent Safety

- Emergency numbers (`isEmergencyPhoneNumber` via `TelephonyManager.isEmergencyNumber` on API 29+ / `PhoneNumberUtils.isEmergencyNumber` pre-29) bypass default-dialer prompts, user call confirmation dialogs, blocklist checks, and manual SIM-picker delays, passing directly to `TelecomManager.placeCall` with `VideoProfile.STATE_AUDIO_ONLY` (falling back to `ACTION_DIAL` if `CALL_PHONE` permission is absent).
  - Official reference: https://developer.android.com/reference/android/telephony/TelephonyManager#isEmergencyNumber(java.lang.String)

---

## 3. Notifications, Foreground Services & Activity Trampolines

- **Ongoing & Incoming Call Foreground Service**: `CallNotificationManager` publishes `NotificationCompat.CallStyle` (`forIncomingCall` / `forOngoingCall`) on SDK 31+ (`RemoteViews` fallback on older SDKs) and invokes `ServiceCompat.startForeground` with `ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL` declared in `AndroidManifest.xml`.
  - Official reference: https://developer.android.com/develop/background-work/services/fgs/service-types#phone-call
- **Android 12+ Notification Trampoline Compliance**: Answering a call from the notification uses a direct `PendingIntent.getActivity(...)` targeting `CallActivity` rather than routing through a `BroadcastReceiver` trampoline; `OPEN_APP_CODE` (100) and `ACCEPT_CALL_CODE` (1) use distinct request codes so tapping the notification body opens the UI without accepting the call.
  - Official reference: https://developer.android.com/about/versions/12/behavior-changes-12#notification-trampolines
- **Full-Screen Intent (`USE_FULL_SCREEN_INTENT` on Android 14+)**: Checked via `NotificationManager.canUseFullScreenIntent()`, attached only on initial high-priority ringing posts when `CallActivity` is not in the foreground, and deduplicated by `callKey`.
  - Official reference: https://developer.android.com/reference/android/app/NotificationManager#canUseFullScreenIntent()
- **BroadcastReceiver Registration**: Dynamic receivers (e.g., `ACTION_AUDIO_BECOMING_NOISY` in `RecordingsActivity`) register with `ContextCompat.RECEIVER_NOT_EXPORTED` for Android 14 runtime receiver enforcement.
  - Official reference: https://developer.android.com/develop/background-work/background-tasks/broadcasts#context-registered-receivers

---

## 4. Contacts Provider, Android 16 Cloud Default & Media Playback

- **Android 16 (`targetSdk = 36`) Default Account Constraint**: `AccountUtils.getSystemCloudDefaultAccount` queries `ContactsContract.RawContacts.DefaultAccount.getDefaultAccountForNewContacts` on Android 16 (`Build.VERSION_CODES.BAKLAVA`), respecting cloud-default rules and alerting users when device/SIM saves are policy-blocked, while expanding OEM local account detection and migrating non-managed `ContactsContract.Data` rows when moving contacts to Google.
  - Official reference: https://developer.android.com/reference/android/provider/ContactsContract.RawContacts.DefaultAccount
- **Photo Size & Cursor Resource Hygiene**: Photos inserted into `ContactsContract.Data` are downscaled to <= 720px and <= 200KB (`TransactionTooLargeException` protection), and cursors/streams are scoped with `.use {}`.
- **Recording Playback Audio Focus**: `RecordingsActivity` uses `MediaPlayer.prepareAsync()`, `AudioFocusRequest` (API 26+), and `ACTION_AUDIO_BECOMING_NOISY` handling.
  - Official reference: https://developer.android.com/media/optimize/audio-focus

---

## 5. Security, Storage & Privilege Boundaries

- **Backup & Data Extraction Exclusions**: `backup_rules.xml` (`android:fullBackupContent`) and `data_extraction_rules.xml` (`android:dataExtractionRules`) explicitly exclude `shizuku_recorder_prefs.xml` (containing encrypted Shizuku keys), app-private recordings, and sensitive shared preferences from cloud/device transfers.
  - Official reference: https://developer.android.com/identity/data/autobackup#IncludingFiles
- **Keystore Encryption**: `ShizukuAuthKeyStore` encrypts Shizuku intent keys via `AndroidKeyStore` (`AES/GCM/NoPadding`, 256-bit key, random 96-bit IV).
  - Official reference: https://developer.android.com/privacy-and-security/keystore
- **Shizuku & `scrcpy-server` Integrity (Privilege Boundary)**:
  - Official/fork Shizuku manager package is pinned (`moe.shizuku.privileged.api`) instead of trusting any app declaring the permission.
  - `ShellAudioPipeline` copies and SHA-256 hashes the `scrcpy-server` JAR into a shell-owned `0600` temp file in `/data/local/tmp/` prior to `app_process` execution (closing shared-storage TOCTOU) and validates `LocalSocket.peerCredentials.uid == Process.myUid()`.
  - `ScrcpyClient` wraps `FileDescriptor` safely under Android 11+ `fdsan` ownership rules (`close()` owned solely by `ParcelFileDescriptor`).
  - `FileProvider` grants read access scoped strictly to exported vCards, photos, and shared recordings via `file_paths.xml` with `ClipData` URIs attached.
  - Official reference: https://developer.android.com/reference/androidx/core/content/FileProvider
