# Phonexa Codebase Audit Tracker

All remediation commits are recorded chronologically on branch `main`:
- **Baseline**: `fac5824` (`chore: baseline before full engineering audit remediation`)
- **Phase 1 — Cleanup, Manifest, Backup & Lint**: `fb09fc7` (`refactor: remove dead Fossify code, harden manifest/backup/ProGuard, fix lint errors`, 53 files changed, +132 / -4,617 lines)
- **Phase 2 & 3 — Core Bugs, UI/UX, Contacts/VCF & Recorder Hardening**: `7d5924f` (`fix: resolve P0/P1/P2 bugs across telecom, UI, contacts, VCF, and call recorder`, 70 files changed, +3,152 / -1,431 lines)
- **Phase 4 & 5 — Polish & Comprehensive Automated Test Suites**: `e7f33db` (`test: add comprehensive unit, Robolectric, Compose UI, and security test suites`, 20 files changed, +1,884 / -18 lines)

---

## 1. Dead Code, Unused Resources & Dependency Removal (`fb09fc7`)

- **Deleted 18 dead Kotlin classes**: `AboutActivity`, `RecentCallsAdapter`, `ViewPagerAdapter`, `ChangeSortingDialog`, `DynamicBottomSheetChooserDialog`, `FilterContactSourcesDialog`, `ManageVisibleTabsDialog`, `ShowGroupedCallsDialog`, `EditText.kt`, `RecyclerView.kt`, `View.kt`, `ContactsFragment`, `FavoritesFragment`, `MyViewPagerFragment`, `RecentsFragment`, `Converters`, `SocialUtils`, `RefreshItemsListener`.
- **Deleted 13 unused XML layouts & 4 unused menus**: `activity_call.xml`, `activity_dialpad.xml`, `activity_main.xml`, `dialpad.xml`, `fragment_*` (`contacts`, `favorites`, `letters_layout`, `recents`), `dialog_*` (`change_sorting`, `filter_contact_sources`, `manage_visible_tabs`, `show_grouped_calls`), `layout_simple_recycler_view.xml`, `cab_recent_calls.xml`, `menu.xml`, `menu_dialpad.xml`, `menu_recent_item_options.xml`.
- **Removed unused dependencies** in `gradle/libs.versions.toml` & `app/build.gradle.kts` (e.g., `autofit-text-view`, `libphonenumber`, `geocoder`), preserving `ez-vcard`, `zxing`, `shizuku`, `eventbus`, `kotlinx-serialization`, Compose BOM, and test/JaCoCo dependencies.
- **Hardened platform configuration**: Added `backup_rules.xml`, `data_extraction_rules.xml` (excluding `shizuku_recorder_prefs` & internal recordings), restricted `file_paths.xml`, tightened `AndroidManifest.xml` & `proguard-rules.pro`, enforced light nav bar in `values-v27/styles.xml`, and eliminated 8 baseline Lint errors.

---

## 2. File-Wise Application Audit & Remediation Log

### A. Telecom, Audio, Notifications, Receivers & Services (`7d5924f`)

| File (Lines) | Key Findings Remediated | Status |
| :--- | :--- | :--- |
| `helpers/CallNotificationManager.kt` (447) | Separated `OPEN_APP_CODE` (100) from `ACCEPT_CALL_CODE` (1) to stop notification taps auto-answering; prioritized ringing call on call-waiting; `@Volatile` contact snapshot & FSI call-key dedup; `$handle#${identityHashCode}` key uniqueness; localized Mute/Unmute; `SecurityException` guards. | Fixed & Tested |
| `helpers/CallManager.kt` (624) | Added `synchronized(stateLock)` with listener notifications outside lock; `liveTopLevelCalls()` filters `STATE_DISCONNECTED` & conference children; added `acceptCallByKey`, `rejectWithMessage: Boolean`, API 30+ `REJECT_REASON_DECLINED`; fixed `_callTrigger.update`. | Fixed & Tested |
| `extensions/CallExt.kt` (339) & `Call.kt` (43) | Null-safe `details?.`, `.coerceAtLeast(0L)` duration; `safeExtractTelNumber` + `isEmergencyPhoneNumber`; replaced broken boolean video extra with `VideoProfile.STATE_AUDIO_ONLY`; bypassed default-dialer/blocklist/SIM-picker/confirmation on emergency numbers. | Fixed & Tested |
| `models/CallScreenViewModel.kt` (204) | Immutable snapshot fields (`callState`, `isMicMuted`, `capabilities`, `heldState`, `childrenCount`) inside `CallUiState` so `StateFlow` emits every call transition reliably. | Fixed & Tested |
| `services/CallService.kt` (205) & `FloatingButtonService.kt` (577) | Lowered ringing notification priority during active call; full `onDestroy` cleanup; `startForeground` try/catch, mainHandler dispatch, `canDrawOverlays` check, `ACTION_CANCEL` handling, sampled bitmap + request token. | Fixed (Service lifecycle partially host/emulator) |
| `services/SimpleCallScreeningService.kt` (98) | Exempted `PROPERTY_EMERGENCY_CALLBACK_MODE` and emergency numbers; moved DB/blocklist check to background thread; closed `privateCursor`; smart-cast non-null `number` without `!!`. | Fixed |
| `helpers/CallAudioManager.kt` (250), `RingtoneVolumeHelper.kt` (92), `ToneGeneratorHelper.kt` (119) | `isReleased` flag, API 33+ `VibrationAttributes`, `RINGER_MODE_SILENT` checks, `@Synchronized` ringtone boost/restore, `SystemClock.elapsedRealtime()` & cancellable stop task. | Fixed & Tested |
| `receivers/CallActionReceiver.kt` (83) & `MissedCallActionReceiver.kt` (53) & `MissedCallNotifier.kt` (194) | Validated `EXTRA_CALL_KEY` on Decline/End; removed notification trampoline broadcasts; `PhoneLookup` resolution & guaranteed `onComplete?.invoke()` in `finally`. | Fixed & Tested |
| `helpers/SpecialCodeDispatcher.kt` (298), `FrequentContactsRanker.kt` (102), `FrequentContactsShortcutHelper.kt` (273) | Safe classification, `*#06#` dialog handling, PII redaction, `WeakReference`; `isExcluded` filter on emergency/blocked numbers; `.mutate()` on drawables & `setPackage(...)` on shortcuts. | Fixed & Tested |
| `activities/CallActivity.kt` (702), `DialerActivity.kt` (130), `DialpadActivity.kt` (30), `ConferenceCallsAdapter.kt` (144), `SelectSIMDialog.kt` (87) | Matched `EXTRA_CALL_KEY`; silent finish when `NoCall`; single disconnect haptic; `RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY`; removed `FULL_WAKE_LOCK` on API 27+; IO/Main separation for SIMs; wired `disableSwipeToAnswer`; view tag & `.mutate()`. | Fixed |

### B. Compose UI/UX, Contacts, Recents, VCF & Settings (`7d5924f` & `e7f33db`)

| File (Lines) | Key Findings Remediated | Status |
| :--- | :--- | :--- |
| `ui/theme/RelayTheme.kt` (268) & `ui/components/RelayComponents.kt` (586) | Restored 48dp minimum interactive touch targets (removed `Dp.Unspecified` override); hoisted `DefaultRelayExtendedColors`; surrogate-safe `computeAvatarInitials`; `Role.Tab`, `selectableGroup()`, IME Search action, `LiveRegionMode.Polite`. | Fixed & Tested |
| `ui/main/DialerMainViewModel.kt` (835) & `activities/MainActivity.kt` (577) & `SimpleActivity.kt` (248) | `SavedStateHandle` state restoration; preserved `+#*,;` in dial input; `isLoadingContacts`; `isSavedContact` flag; offloaded `regionIso` & ongoing summary off Main; cleared stale contact match on edit; deferred dial clear until call starts; `isInBaseOnCreate` flag eliminated hot `getPackageName()` stack walk; removed dark-theme leaks. | Fixed & Tested |
| `ui/main/KeypadScreen.kt` (638), `RecentScreen.kt` (1049), `AssistantScreen.kt` (1287) | Compact scroll fallback, 48dp backspace/suggestion targets, voicemail icon on `'1'`, honest `"Soon"`/`"(Preview)"` badges, block confirmation dialog, light dialog surfaces, permission/filter-aware empty states, `Role.RadioButton` & `toggleable`. | Fixed & Tested |
| `ui/call/RelayCallScreens.kt` (1917) | Auto-dismiss stale call sheets & DTMF digits on call end; wired `disableSwipeToAnswer` accessible Decline/Answer buttons; draw-phase animations; demoted Phase 2 AI controls; semantic `on*` color tokens. | Fixed & Tested |
| `extensions/ContactExt.kt` (169) & `ActivityExt.kt` (135) & `Context.kt` (237) | Unicode word-boundary regex `(?<!\p{L})...(?!\p{L})`; formats 1–3 omit middle name while formats 4–5 include it; preserved `*`/`#` in `getCanonicalPhoneNumber`; background safe `tryImportContactsFromFile`; `Config` singleton defaults check. | Fixed & Tested |
| `helpers/ContactsCache.kt` (472), `RecentsHelper.kt` (1093), `CallLogWatcher.kt` (126), `AccountUtils.kt` (327) | `loadGeneration` + `privateCursor.close()` + single debounced `ContentObserver`; removed mutable `queryLimit` field, O(1) lookup maps, chunked `bulkInsert` + `getNewCallLogEntriesSince(_ID > prevId)`; atomic `CallLogWatcher` without PII logs; expanded OEM local account types & stopped forcing `setSyncAutomatically`. | Fixed & Audited |
| `helpers/VcfExporter.kt` (263), `VcfImporter.kt` (494), `dialogs/ImportContactsDialog.kt` (121), `ExportContactsDialog.kt` (121) | Fixed inverted address condition (`any { field.isNotEmpty() }`) so structured addresses without street export properly; per-contact `try/catch`; sampled photo decode + `use {}` stream close; UI thread & lifecycle guards in dialogs; fixed `SuspiciousIndentation` Lint error. | Fixed & Tested |
| `activities/ContactIntentActivity.kt` (187), `ContactDetailsActivity.kt` (2650), `SettingsActivity.kt` (989), `ManageBlockedNumbersActivity.kt` (221), `ManageSpeedDialActivity.kt` (149), `ContactFullHistoryActivity.kt` (192) | `&&` authority check & removed forwarding on `ACTION_VIEW`; distinct capture/crop URIs & `"text/uri-list"`; preserved `TYPE_CUSTOM` phone label; validated non-empty contact & kept edit dialog open on error; migrated non-managed `Data` rows; `encodePhotoBytes` 720px/200KB cap in create/edit/migrate; `ez-vcard` share + `setPixels` QR; bounded DTO call history import; orphan SAF delete; saved `ignoredExportContactSources`. | Fixed |
| `helpers/Config.kt` (262), `extensions/SharedPreferences.kt` (39), `models/PhoneAccountHandleModel.kt` (24), `models/SpeedDial.kt` (20) | Shared `Gson` singletons; `try/catch` corrupt speed-dial recovery; `isValid()` check on handle deserialization; remove both primary & alt custom SIM keys; safe nullable `label` formatting. | Fixed & Tested |

### C. Call Recorder & Shizuku Pipeline (`7d5924f` & `e7f33db`)

| File (Lines) | Key Findings Remediated | Status |
| :--- | :--- | :--- |
| `recorder/ShizukuAuthKeyStore.kt` (99) | Encrypted Shizuku intent auth key with Android Keystore `AES/GCM/NoPadding` (`v1:` prefix) with seamless migration from legacy plaintext preference. | Fixed & Tested |
| `recorder/ShellAudioPipeline.kt` (459) & `ShellService.kt` (52) | Eliminated `/storage/emulated/0` TOCTOU by copying & SHA-256 verifying JAR into shell-owned `0600` `/data/local/tmp/` file; validated `LocalSocket.peerCredentials.uid`; prevented relay self-join deadlock; `destroyForcibly()` fallback; nullable `@Volatile` pipeline. | Fixed & Hardened |
| `recorder/scrcpy/ScrcpyClient.kt` (306) & `ScrcpyAudioMuxer.kt` (247) & `ServerExtractor.kt` (203) | Prevented API 30+ `fdsan` double-close on `ParcelFileDescriptor`; `AudioPacket` `equals`/`hashCode`; `writePacket(): Boolean` & `hasWrittenSample` `MediaMuxer.stop()` guard; unique temp file + `finally` delete. | Fixed & Tested |
| `recorder/CallRecordingManager.kt` (405), `ShizukuConnectionManager.kt` (297), `RecordingPaths.kt` (81) | Set `serverStartedWithKey` prior to `waitForServer()`; proper `CancellationException` handling; pinned `moe.shizuku.privileged.api`; ASCII + 32-char + canonical parent validation on recording files; excluded `.tmp`. | Fixed & Tested |
| `activities/CallRecordingSettingsActivity.kt` (353) & `RecordingsActivity.kt` (475) | WCAG AA status colors & Android <10 guard; `AudioFocusRequest` + `ACTION_AUDIO_BECOMING_NOISY` receiver; `prepareAsync()`; IO-thread deletion; `ClipData` on `FileProvider` share URI. | Fixed |
