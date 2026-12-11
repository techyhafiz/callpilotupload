# Interaction & Screen Flow Test Matrix

Traces key user interactions across screens: **UI Control -> Event Handler -> Logic / Android API -> State / Feedback -> Verification Coverage**.

## 1. Main Shell & Keypad (`MainActivity`, `KeypadScreen`, `DialerMainViewModel`)

| Interaction | Handler -> Logic -> Platform API | Expected State & UI Feedback | Automated Test / Justification |
| :--- | :--- | :--- | :--- |
| Tap dial digits `0`–`9`, `*`, `#` | `onDigitPress` -> `appendDialChar` + `ToneGeneratorHelper.playShortTone` -> `updateDialedNumberFast` | Formatted number updates end-scrolled; bounded short DTMF tone | `RelayComposeUiTest.keypadScreenRendersKeysTriggersDigitsBackspaceSuggestionAndCall`, `DialerMainViewModelTest` |
| Long-press `0` / `1` | `onDigitLongPress` -> `+` / Voicemail shortcut (`VoiceMail` Telecom) | Appends `+` or launches voicemail call if configured | `KeypadScreen.kt` (Voicemail icon rendered; live voicemail carrier dial requires hardware/SIM) |
| Tap / Long-press Backspace | `onBackspaceClick` -> `deleteLastDialChar`; `onBackspaceLongClick` -> `clearDialedNumber` | Removes 1 char (48dp target) or clears readout | `RelayComposeUiTest.keypadScreenRendersKeys...`, `DialerMainViewModelTest` |
| Paste into number display | `onPasteNumber` -> `setDialedNumber` | Keeps digits and `+#*,;`, caps at 24 chars | `DialerMainViewModelTest.dialpadMutationsFilterCharactersPreservePauseWaitAndCapAt32` |
| Tap T9 Suggestion Row | `onCallSuggestion` / `onSelectSuggestion` | Calls suggested number or fills dial display without moving keypad | `RelayComposeUiTest.keypadScreenRendersKeys...` |
| Tap `Call` / Long-press `Call` | `onCallClick` (`startCallIntent`) / `onCallLongClick` (`forceSimSelector = true`) | Places call or opens SIM selector; dial clears only once call starts | `RelayComposeUiTest.keypadScreenRendersKeys...`, `CallExtensionsAndAudioTest` |
| Tap `Ask AI • Soon` | Opens `AskAiToCallSheetContent` | Shows explicit `Soon` preview prompt sheet without mock dialing | `RelayComposeUiTest.keypadScreenRendersKeys...` (`"Ask AI • Soon"` asserted) |

## 2. Recent & Contacts (`RecentScreen`, `DialerMainViewModel`)

| Interaction | Handler -> Logic -> Platform API | Expected State & UI Feedback | Automated Test / Justification |
| :--- | :--- | :--- | :--- |
| Type search query / IME Search | `RelaySearchBar` -> `updateSearchQuery` -> background T9 & name filter | Debounced background filtering across contacts & recents; clear button clears text | `DialerMainViewModelTest.tabsFiltersAssistantAndScreeningSettingsPersistCleanly` |
| Tap filter chip (`All`, `AI handled`, `Missed`, `Outgoing`, `Incoming`, `Contacts`) | `onSelectFilter` -> `selectFilter` -> `SavedStateHandle` + filter recompute | Resets list scroll to top; `AI handled` displays `"Soon"` badge; permission/filter-aware empty states | `RelayComposeUiTest.recentScreenFiltersAndRequiresBlockConfirmationBeforeCallback`, `DialerMainViewModelTest` |
| Tap call log row -> Action sheet | Opens `CallLogActionSheet` (`ModalBottomSheet`) | Shows Call, SIM picker (multi-SIM), Message, Full history, View/edit or Save contact, Copy, Block, Delete | `RelayComposeUiTest.recentScreenFilters...` |
| Tap `Block number` inside sheet | Sets `pendingBlockNumber` -> `AlertDialog` `"Block number"` -> Confirm `"Block"` -> `onBlockNumber` | Requires explicit confirmation before calling `addBlockedNumber`; Reloads call log | `RelayComposeUiTest.recentScreenFiltersAndRequiresBlockConfirmationBeforeCallback` |
| Tap `Grant permission` / `Set default dialer` | `RoleManager` (`ROLE_DIALER`) / runtime permission launcher | Updates banner visibility in `refreshEnvironment` | `DialerMainViewModelTest` (`RoleManager` system consent sheet requires device/emulator UI) |

## 3. Assistant Screen (`AssistantScreen`, `DialerMainViewModel`)

| Interaction | Handler -> Logic -> Platform API | Expected State & UI Feedback | Automated Test / Justification |
| :--- | :--- | :--- | :--- |
| Select assistant mode (`Busy`..`Off`) | `onSelectMode` -> `setAssistantMode` -> `Config.assistantModeName` | Radio semantics update; persists selected mode | `RelayComposeUiTest.assistantScreenUpdatesModeAndGuardSwitches` |
| Toggle `Block unknown` / `Block hidden` | `onToggleBlockUnknown` / `onToggleBlockHidden` -> `MainActivity` screening role check -> `baseConfig` | Toggles screening config; requests `ROLE_CALL_SCREENING` if missing on Android 10+ | `RelayComposeUiTest.assistantScreenUpdatesModeAndGuardSwitches`, `DialerMainViewModelTest` |
| Tap `AI screen • Soon` / preview cards | Opens `RelayUnderDevelopmentDialog` / preview bottom sheet | Communicates Phase 2 status without fake enforcement | Verified via inspected compose tree (`AssistantScreen.kt`) |

## 4. In-Call Experience (`CallActivity`, `RelayCallRootScreen`, `CallNotificationManager`)

| Interaction | Handler -> Logic -> Platform API | Expected State & UI Feedback | Automated Test / Justification |
| :--- | :--- | :--- | :--- |
| Incoming Call: Answer / Decline (`disableSwipeToAnswer = true` or slider) | `onAcceptCall` / `onDeclineCall` -> `CallManager.acceptCallByKey` / `rejectRingingCall` | Displays explicit Answer/Decline buttons when swipe disabled; accepts `STATE_AUDIO_ONLY` or declines with `REJECT_REASON_DECLINED` | `RelayComposeUiTest.callRootScreenHandlesIncomingTapButtonsAndOngoingControls`, `CallManagerTest` |
| Ongoing Call: Mute / Unmute, Hold, End Call | `onToggleMute` / `onToggleHold` / `onEndCall` -> `InCallService.setMuted` / `Call.hold` / `Call.disconnect` | Immediate icon/label sync (`Mute`/`Unmute`), hold banner, auto-dismiss sheets on end | `RelayComposeUiTest.callRootScreen...`, `CallManagerTest`, `CallScreenViewModelTest` |
| Audio Route Sheet / Speaker Toggle | `onToggleSpeakerOrOpenAudio` -> `CallManager.selectAudioEndpoint` / `toggleSpeaker` | Uses `CallEndpoint` on API 34+, `CallAudioState` on API <34 | `CallManagerTest.audioRoutingMuteAndPhoneAccountSelection` (physical BT/headset requires hardware) |
| Call Waiting: Hold & Answer / Decline / Swap / Merge | `CallManager` + `CallScreenViewModel.secondCallEvent` + `CallAudioManager` | Priorities ringing notification; plays call-waiting burst; swap unholds held call; merge invokes `conference()` | `CallManagerTest`, `CallNotificationManagerTest`, `CallScreenViewModelTest` |
| Notification Tap / Accept / Decline / Mute / End | `PendingIntent` -> `CallActivity` or `CallActionReceiver` | Tapping notification opens `CallActivity` without auto-answering (`OPEN_APP_CODE = 100`); key-checked Decline/End | `CallNotificationManagerTest`, `CallReceiversAndScreeningTest` |

## 5. Contacts, VCF, Settings & Call Recording

| Interaction | Handler -> Logic -> API | Verification |
| :--- | :--- | :--- |
| Edit / Create / Migrate Local Contact to Google | `ContactDetailsActivity` validates non-empty fields, preserves `TYPE_CUSTOM` labels, downscales photo `<=200KB`, clones non-managed `Data` rows on migration, calls `AccountUtils.requestContactsSync` | `AccountUtilsTest`, `ContactExtAndCanonicalPhoneTest`; full `ContactsProvider` writes hardware/emulator |
| Export / Import `.vcf` Contacts | `ExportContactsDialog` / `ImportContactsDialog` -> `VcfExporter` / `VcfImporter` (addresses, events, notes, emails, sampled photos) | `VcfExportImportTest` (`ez-vcard` round-trip + error recovery) |
| Blocked Numbers & Speed Dial (`ManageBlockedNumbersActivity`, `ManageSpeedDialActivity`) | Validates dialable number & deduplicates blocklist; tracks per-switch screening role reset; uses `SpeedDial.id` stable selection key | Verified by code audit (`SpeedDial` tested in `ConfigAndSecurityTest`) |
| Call Recording Setup & Playback (`CallRecordingSettingsActivity`, `RecordingsActivity`) | Validates Android >= 10, Keystore AES-GCM auth key, SHA-256 `scrcpy-server` import; async playback with `AudioFocusRequest` & noisy receiver | `ConfigAndSecurityTest`, `RecordingPathsAndShizukuTest`, `ScrcpyProtocolAndConfigTest`, `ServerExtractorTest`; live recording requires Shizuku + hardware |
