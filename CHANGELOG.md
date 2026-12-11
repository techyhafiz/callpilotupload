# Phonexa Changelog

All notable changes produced during the engineering audit, remediation, testing, and compliance hardening effort are documented below with their corresponding commit references on branch `main`.

---

## [Audit Phase 4–6] Tests & Engineering Documentation (`e7f33db` + docs)
### Added
- 13 new unit, Robolectric (SDK 34), Compose UI, and security test suites totaling **125 passing tests across 21 suites** (`0` failures, `0` skipped):
  - `CallManagerTest`, `CallNotificationManagerTest`, `CallScreenViewModelTest`, `CallExtensionsAndAudioTest`, `SpecialCodeDispatcherTest`, `CallReceiversAndScreeningTest`, `ContactExtAndCanonicalPhoneTest`, `VcfExportImportTest`, `ConfigAndSecurityTest`, `ScrcpyProtocolAndConfigTest`, `RecordingPathsAndShizukuTest`, `DialerMainViewModelTest`, `RelayComposeUiTest`.
- Extended `AccountUtilsTest`, `FrequentContactsRankerTest`, and `ServerExtractorTest`.
- Added synchronized documentation: `PROJECT_DOCUMENTATION.md`, `AUDIT_TRACKER.md`, `TEST_REPORT.md`, `FUNCTION_TEST_MATRIX.md`, `INTERACTION_TEST_MATRIX.md`, `ANDROID_COMPLIANCE.md`, `CHANGELOG.md`.

### Fixed
- Cleared group/other file bits explicitly (`0600`) on shell-staged `scrcpy-server` copy in `ShellAudioPipeline`.
- Applied 720px / 200KB photo downscaling (`encodePhotoBytes`) during Local-to-Google contact migration in `ContactDetailsActivity`.
- Fixed Kotlin indentation Lint error (`SuspiciousIndentation`) in `ImportContactsDialog`.
- Exposed `computeAvatarInitials` internally in `RelayComponents` for direct unit verification.

---

## [Audit Phase 2–3] Telecom, Compose UI/UX, Contacts/VCF & Recorder Fixes (`7d5924f`)
### Fixed — Calling, Telecom, Audio & Notifications
- Separated notification `OPEN_APP_CODE` (`100`) and `ACCEPT_CALL_CODE` (`1`) in `CallNotificationManager` so tapping an incoming call notification never auto-answers; added unique `callKey` (`handle#identity`), prioritized ringing call on call-waiting, and localized Mute/Unmute labels.
- Synchronized `CallManager` state updates, filtered `STATE_DISCONNECTED` calls, added `acceptCallByKey`, returned `Boolean` from `rejectWithMessage`, used `REJECT_REASON_DECLINED` on Android 11+, and emitted immutable snapshot fields in `CallUiState`.
- Bypassed default-dialer/blocklist/confirmation/SIM-picker friction for emergency numbers (`isEmergencyPhoneNumber`), fixed `VideoProfile.STATE_AUDIO_ONLY` extra, and added `safeExtractTelNumber`.
- Hardened `SimpleCallScreeningService` (emergency exemption, background blocklist check, safe cursor closure), `FrequentContactsRanker` (`isExcluded` filter), `CallAudioManager`, `RingtoneVolumeHelper`, `ToneGeneratorHelper`, `SpecialCodeDispatcher`, `CallActionReceiver`, `MissedCallActionReceiver`, `MissedCallNotifier`, and `FloatingButtonService`.

### Fixed — Compose UI/UX & Light Theme Fidelity
- Eliminated hot-path `getPackageName()` stack walk in `SimpleActivity`, removed dark-theme leaks, restored 48dp minimum touch targets in `RelayTheme`, and wired `disableSwipeToAnswer` to accessible Decline/Answer buttons in `CallActivity` / `RelayCallScreens`.
- Added `SavedStateHandle` persistence (`selectedTab`, `searchQuery`, `activeFilter`, `dialedNumber`), `+#*,;` preservation, `isLoadingContacts`, `isSavedContact`, background `regionIso` & ongoing summary refresh in `DialerMainViewModel` and `MainActivity`.
- Improved accessibility, confirmation dialogs (including Block number confirmation in `RecentScreen`), scrollable/IME-padded sheets, and explicit `Soon` / `Phase 2` labels on preview AI features.

### Fixed — Contacts, Recents, VCF & Settings
- Fixed inverted structured-address condition in `VcfExporter`, added sampled photo decode, per-contact error handling, and stream `.use {}` in `VcfImporter`/`VcfExporter`, and added UI/lifecycle guards to import/export dialogs.
- Fixed Unicode word boundaries and middle-name handling across formats 1–5 in `ContactExt`, and preserved `*`/`#` in `getCanonicalPhoneNumber`.
- Removed shared mutable `queryLimit` in `RecentsHelper`, added `getNewCallLogEntriesSince` (`_ID > prevId`) and `AtomicBoolean`/`AtomicInteger` in `CallLogWatcher`, closed cursors cleanly in `ContactsCache`, and expanded OEM local account types in `AccountUtils`.
- Fixed `ContactIntentActivity` authority/forwarding flags, `ContactDetailsActivity` `TYPE_CUSTOM` label loss, photo size caps, premature dialog dismissal, QR `setPixels`, and `SettingsActivity` bounded JSON DTO import & state preservation.

### Fixed — Call Recorder & Shizuku Hardening
- Encrypted Shizuku auth key via Android Keystore AES-GCM in `ShizukuAuthKeyStore`.
- Eliminated shared-storage TOCTOU and added peer UID check, relay self-join protection, and `destroyForcibly` in `ShellAudioPipeline`.
- Fixed `fdsan` FD ownership in `ScrcpyClient`, `MediaMuxer.stop()` empty-sample guard in `ScrcpyAudioMuxer`, unique temp cleanup in `ServerExtractor`, package pinning in `ShizukuConnectionManager`, traversal/length guards in `RecordingPaths`, and `AudioFocusRequest` + noisy-receiver + `prepareAsync()` in `RecordingsActivity`.

---

## [Audit Phase 1] Dead Code Cleanup, Manifest & Baseline Lint (`fb09fc7`)
### Removed & Hardened
- Deleted 18 dead Fossify Kotlin files, 13 unused layouts, 4 unused menus, and unused dependencies (`-4,617` lines).
- Added `backup_rules.xml`, `data_extraction_rules.xml`, strict `file_paths.xml`, ProGuard keep/hardening rules, light nav bar styling (`values-v27/styles.xml`), and resolved all 8 baseline Lint errors.
