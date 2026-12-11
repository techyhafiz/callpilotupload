package com.callpilot.phone.ui

import android.app.Application
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets as AndroidXInsets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.AiDictionaryEntry
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiTranscriptEntry
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GeminiLiveVoiceClient
import com.callpilot.phone.ai.GroupCallAction
import com.callpilot.phone.ai.MemoryScope
import com.callpilot.phone.ai.MemoryTimeWindow
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.TranscriptSpeaker
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeStatus
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.helpers.T9SuggestionMatch
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallAudioUiState
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.ui.ai.AiDictionaryContent
import com.callpilot.phone.ui.ai.AiHandlingCallView
import com.callpilot.phone.ui.ai.DictionaryContactOption
import com.callpilot.phone.ui.ai.PhonexaAiInCallSheetContent
import com.callpilot.phone.ui.call.CallParticipantSummary
import com.callpilot.phone.ui.call.RelayCallRootScreen
import com.callpilot.phone.ui.call.RelayCallUiModel
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.main.AssistantScreen
import com.callpilot.phone.ui.main.AskAiToCallSheetContent
import com.callpilot.phone.ui.main.ContactUiItem
import com.callpilot.phone.ui.main.ContactsScreen
import com.callpilot.phone.ui.main.DialerMainUiState
import com.callpilot.phone.ui.main.FavoriteUiItem
import com.callpilot.phone.ui.main.KeypadScreen
import com.callpilot.phone.ui.main.KeypadSuggestion
import com.callpilot.phone.ui.main.RecentCallUiItem
import com.callpilot.phone.ui.main.RecentFilter
import com.callpilot.phone.ui.main.RecentScreen
import com.callpilot.phone.ui.settings.PhonexaSettingsScreen
import com.callpilot.phone.ui.settings.SettingsUiSnapshot
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class RelayComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleContact(): Contact = Contact(
        id = 1,
        prefix = "",
        firstName = "Ada",
        middleName = "",
        surname = "Lovelace",
        suffix = "",
        nickname = "",
        photoUri = "",
        phoneNumbers = arrayListOf(PhoneNumber("+15550101", Phone.TYPE_MOBILE, "", "+15550101", true)),
        emails = ArrayList(),
        addresses = ArrayList(),
        events = ArrayList(),
        source = "",
        starred = 0,
        contactId = 1,
        thumbnailUri = "",
        photo = null,
        notes = "",
        groups = ArrayList(),
        organization = Organization("", ""),
        websites = ArrayList(),
        IMs = ArrayList(),
        mimetype = "",
        ringtone = null,
    )

    @Test
    fun keypadScreenRendersKeysTriggersDigitsBackspaceSuggestionAndCall() {
        val pressedDigits = mutableListOf<Char>()
        var backspaceCount = 0
        var callCount = 0
        var calledSuggestionCount = 0
        val suggestion = KeypadSuggestion(
            contact = sampleContact(),
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            formattedNumber = "+1 555-0101",
            match = T9SuggestionMatch(matchedDigitRange = 3..5, matchedByName = false, score = 100),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                KeypadScreen(
                    uiState = DialerMainUiState(
                        dialedNumber = "555",
                        formattedDialedNumber = "555",
                        keypadSuggestions = listOf(suggestion),
                    ),
                    onOpenSettings = {},
                    onDigitPress = { pressedDigits.add(it) },
                    onDigitLongPress = {},
                    onBackspaceClick = { backspaceCount++ },
                    onBackspaceLongClick = {},
                    onSelectSuggestion = {},
                    onCallSuggestion = { calledSuggestionCount++ },
                    onSaveNumber = {},
                    onCallClick = { callCount++ },
                    onCallLongClick = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#").forEach { keyLabel ->
            composeRule.onAllNodesWithText(keyLabel).onFirst().assertIsDisplayed()
        }
        composeRule.onNodeWithText("Ask AI").assertIsDisplayed()

        composeRule.onNodeWithText("2").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Delete last digit").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Call").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(listOf('2'), pressedDigits)
        assertEquals(1, backspaceCount)
        assertEquals(1, callCount)
        assertEquals(1, calledSuggestionCount)
    }

    @Test
    fun recentScreenFiltersAndRequiresBlockConfirmationBeforeCallback() {
        val recent = RecentCall(
            id = 7,
            phoneNumber = "+15550199",
            name = "Unknown Caller",
            photoUri = "",
            startTS = 1_700_000_000_000L,
            duration = 0,
            type = Calls.MISSED_TYPE,
            simID = -1,
            simColor = -1,
            specificNumber = "",
            specificType = "",
            isUnknownNumber = false,
        )
        val item = RecentCallUiItem(
            recentCall = recent,
            displayTitle = "+15550199",
            countSuffix = "",
            typeLabel = "Missed",
            formattedTime = "10:00",
            durationSuffix = "",
            isMissed = true,
            simBadgeLabel = null,
            isSavedContact = false,
        )
        val selectedFilters = mutableListOf<RecentFilter>()
        val blockedNumbers = mutableListOf<String>()

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = DialerMainUiState(
                        isDefaultDialer = true,
                        hasCallLogPermission = true,
                        hasContactsPermission = true,
                        hasCallPhonePermission = true,
                        isLoadingRecents = false,
                        isLoadingContacts = false,
                        recentCalls = listOf(recent),
                        filteredRecents = listOf(item),
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = {},
                    onSelectFilter = { selectedFilters.add(it) },
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = { blockedNumbers.add(it) },
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Missed").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(RecentFilter.MISSED), selectedFilters)

        composeRule.onNodeWithText("+15550199").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Block number").performClick()
        composeRule.waitForIdle()
        assertTrue("Block must await confirmation dialog", blockedNumbers.isEmpty())

        composeRule.onNodeWithText("Block").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("+15550199"), blockedNumbers)
    }

    @Test
    fun assistantScreenUpdatesModeAndGuardSwitches() {
        val modes = mutableListOf<AssistantMode>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                    onOpenSettings = {},
                    onOpenKeypad = {},
                    onSelectMode = { modes.add(it) },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Driving").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Exam").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(listOf(AssistantMode.DRIVING, AssistantMode.EXAM), modes)
    }

    @Test
    fun callRootScreenHandlesIncomingTapButtonsAndOngoingControls() {
        var accepted = false
        var declined = false
        var muted = false
        var ended = false

        val participant = CallParticipantSummary(
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = true,
        )

        val baseModel = RelayCallUiModel(
            isIncoming = true,
            isEnded = false,
            statusText = "Incoming call",
            durationText = "00:00",
            primaryParticipant = participant,
            isOnHold = false,
            heldParticipant = null,
            waitingParticipant = null,
            isConference = false,
            canManageConference = false,
            canHold = true,
            canAddCall = true,
            canSwap = false,
            canMerge = false,
            activeSimLabel = "SIM 1",
            availableSimsForSelection = emptyList(),
            audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
            showRecordButton = false,
            recordingState = CallRecordingManager.State.Idle,
            disableSwipeToAnswer = true,
        )

        var model by mutableStateOf(baseModel)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = { accepted = true },
                    onDeclineCall = { declined = true },
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = { ended = true },
                    onToggleMute = { muted = true },
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Accept for AI").assertIsDisplayed()
        composeRule.onNodeWithText("Answer").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Decline").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertTrue(accepted)
        assertTrue(declined)

        composeRule.runOnIdle {
            model = baseModel.copy(isIncoming = false, statusText = "00:42")
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Mute").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("End call").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Jarvis").assertIsDisplayed()

        assertTrue(muted)
        assertTrue(ended)
    }

    @Test
    fun askAiToCallSheetRendersSuggestionsWithoutCrash() {
        var placedNumber = ""
        var placedObjective = ""
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AskAiToCallSheetContent(
                    recipientName = "Select or type number",
                    recipientNumber = "+15550101",
                    recipientPhoto = null,
                    allowEditingNumber = true,
                    onPlaceAiCall = { num, _, obj ->
                        placedNumber = num
                        placedObjective = obj
                    },
                    onDismiss = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Quick suggestions").assertIsDisplayed()
        composeRule.onNodeWithText("Reschedule").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Place AI call").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals("+15550101", placedNumber)
        assertTrue(placedObjective.contains("reschedule", ignoreCase = true))
    }

    @Test
    fun assistantScreenRendersAndTriggersSelfCallTile() {
        var selfCallClicked = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                    onOpenSettings = {},
                    onOpenKeypad = {},
                    onSelectMode = {},
                    onToggleBlockUnknown = {},
                    onToggleBlockHidden = {},
                    onStartSelfCall = { selfCallClicked++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Self Call (AI)").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(1, selfCallClicked)
    }

    @Test
    fun selfCallAiHandlingViewHidesWhisperAndRendersChatPermissionsAndControls() {
        var speakerToggled = 0
        var muteToggled = 0
        var ended = 0
        var permsRequested = 0
        var trainingOpened = 0
        var sentChat = ""

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Jarvis • Self Call",
                        phoneNumber = "Busy mode",
                        numberLabel = "Live Voice & Chat",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:12",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is on Self Call",
                        isSelfCall = true,
                        selfCallSpeakerOn = true,
                        selfCallMicMuted = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = { ended++ },
                    isSelfCall = true,
                    isSpeakerOn = true,
                    isMicMuted = false,
                    onToggleSpeaker = { speakerToggled++ },
                    onToggleMicMute = { muteToggled++ },
                    selfCallMissingPermissionsCount = 3,
                    assistantName = "Jarvis",
                    voiceDisplayName = "Charon (In-Call Default)",
                    onSendSelfCallChat = { sentChat = it },
                    onRequestAllPermissions = { permsRequested++ },
                    onOpenTraining = { trainingOpened++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        // Purpose of Self Call changed: NO Whisper UI or stealth whisper chips
        composeRule.onNodeWithText("Whisper instruction to AI...").assertDoesNotExist()
        composeRule.onNodeWithText("Take a message").assertDoesNotExist()

        composeRule.onNodeWithText("Charon (In-Call Default)").assertIsDisplayed()
        composeRule.onNodeWithText("Grant All Permissions (3)").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Train").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Message Jarvis or tap / for commands...").assertIsDisplayed()
        composeRule.onNodeWithText("Daily briefing").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Mute").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Speaker").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("End Call").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(1, permsRequested)
        assertEquals(1, trainingOpened)
        assertEquals("Daily briefing", sentChat)
        assertEquals(1, muteToggled)
        assertEquals(1, speakerToggled)
        assertEquals(1, ended)
    }

    @Test
    fun externalCallAiHandlingViewRendersWhisperChipsAndTakeOver() {
        var whispered = ""
        var tookOver = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Caller",
                        phoneNumber = "+919800000001",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:18",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is screening",
                        isSelfCall = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = { whispered = it },
                    onTakeOverCall = { tookOver++ },
                    onEndCall = {},
                    isSelfCall = false,
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Whisper instruction to AI...").assertIsDisplayed()
        composeRule.onNodeWithText("Take a message").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Take Over Call").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertTrue(whispered.contains("message", ignoreCase = true))
        assertEquals(1, tookOver)
    }

    @Test
    fun dictionaryScreenAddsWordSelectsContactAndRemovesEntry() {
        var entries by mutableStateOf(listOf(AiDictionaryEntry("InitialTerm", source = "word")))
        val removed = mutableListOf<String>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiDictionaryContent(
                    entries = entries,
                    contacts = listOf(
                        DictionaryContactOption("Ada Lovelace", "+15550101"),
                        DictionaryContactOption("Grace Hopper", "+15550102"),
                    ),
                    isLoadingContacts = false,
                    hasContactsPermission = true,
                    onRequestContactsPermission = {},
                    onRefreshContacts = {},
                    onAddWord = { word ->
                        entries = listOf(AiDictionaryEntry(word.trim(), source = "word")) + entries
                    },
                    onAddContacts = { names ->
                        entries = names.map { AiDictionaryEntry(it, source = "contact") } + entries
                    },
                    onRemoveWord = { word ->
                        removed.add(word)
                        entries = entries.filterNot { it.word == word }
                    },
                    onClearAll = { entries = emptyList() },
                    onBack = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Add new word").performTextInput("Mujawar")
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Add").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Mujawar").assertIsDisplayed()

        composeRule.onNodeWithText("Add from Contacts").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Add (1)").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Remove InitialTerm").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(listOf("InitialTerm"), removed)
    }

    @Test
    fun ongoingCallScreenRendersHeartbeatAvatarOnAndOffWithoutGreenWaveIcon() {
        val participant = CallParticipantSummary(
            displayName = "Ada Lovelace",
            phoneNumber = "+15550101",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = false,
        )
        var model by mutableStateOf(
            RelayCallUiModel(
                isIncoming = false,
                isEnded = false,
                statusText = "Ongoing call",
                durationText = "00:18",
                primaryParticipant = participant,
                isOnHold = false,
                heldParticipant = null,
                waitingParticipant = null,
                isConference = false,
                canManageConference = false,
                canHold = true,
                canAddCall = true,
                canSwap = false,
                canMerge = false,
                activeSimLabel = "SIM 1",
                availableSimsForSelection = emptyList(),
                audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
                showRecordButton = false,
                recordingState = CallRecordingManager.State.Idle,
                showCallHeartbeat = true,
                callAudioLevel = 0.7f,
                callVolumeFraction = 0.8f,
                hasLiveAudioLevel = true,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Caller avatar").assertIsDisplayed()
        composeRule.onNodeWithText("HD Voice • SIM 1").assertIsDisplayed()

        composeRule.runOnIdle {
            model = model.copy(showCallHeartbeat = false, callAudioLevel = 0f, hasLiveAudioLevel = false)
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription("Caller avatar").assertIsDisplayed()
        composeRule.onNodeWithText("Mute").assertIsDisplayed()
        composeRule.onNodeWithText("End call").assertIsDisplayed()
    }

    @Test
    fun incomingCallDisplays3SecondAutoAnswerBannerAndAllowsCancel() {
        var cancelled = 0
        val participant = CallParticipantSummary(
            displayName = "Kunal Bankhele",
            phoneNumber = "+919876543210",
            numberLabel = "Mobile",
            photoUri = null,
            isFavorite = false,
        )
        val model = RelayCallUiModel(
            isIncoming = true,
            isEnded = false,
            statusText = "Incoming call",
            durationText = "00:00",
            primaryParticipant = participant,
            isOnHold = false,
            heldParticipant = null,
            waitingParticipant = null,
            isConference = false,
            canManageConference = false,
            canHold = true,
            canAddCall = true,
            canSwap = false,
            canMerge = false,
            activeSimLabel = "SIM 1",
            availableSimsForSelection = emptyList(),
            audioState = CallAudioUiState(activeRoute = AudioRoute.EARPIECE, isMuted = false),
            showRecordButton = false,
            recordingState = CallRecordingManager.State.Idle,
            disableSwipeToAnswer = true,
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onDeclineWithMessage = {},
                    onScheduleRemindMe = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeakerOrOpenAudio = {},
                    onSelectAudioEndpoint = {},
                    onToggleHold = {},
                    onSwapCalls = {},
                    onMergeCalls = {},
                    onEndHeldCall = {},
                    onAddCall = {},
                    onManageConference = {},
                    onAcceptWaitingCall = {},
                    onDeclineWaitingCall = {},
                    onSendDtmf = {},
                    onToggleRecording = {},
                    onSelectSimForPendingCall = {},
                    onCancelSimSelection = {},
                    aiState = AiCallSessionState(
                        activePreset = AssistantMode.EXAM,
                        autoAnswerSecondsRemaining = 3,
                    ),
                    onCancelAutoAnswer = { cancelled++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Exam mode • AI picking up in 3s").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(1, cancelled)
    }

    @Test
    fun geminiLiveSetupEnforcesManualTurnControlAndExcludesHandoffInExamMode() {
        val client = GeminiLiveVoiceClient()
        val examSetup = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = false,
            manualTurnControl = true,
        ).getJSONObject("setup")

        assertTrue(
            examSetup
                .getJSONObject("realtimeInputConfig")
                .getJSONObject("automaticActivityDetection")
                .getBoolean("disabled"),
        )
        val examDecls = examSetup
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val examToolNames = (0 until examDecls.length()).map { examDecls.getJSONObject(it).getString("name") }
        assertTrue("handoff_to_user" !in examToolNames)

        val normalDecls = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = true,
            manualTurnControl = true,
        ).getJSONObject("setup")
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val normalToolNames = (0 until normalDecls.length()).map { normalDecls.getJSONObject(it).getString("name") }
        assertTrue("handoff_to_user" in normalToolNames)
    }

    @Test
    fun urgentHandoffOverlayDisplaysReasonAndHandlesAcceptAndDecline() {
        var accepted = 0
        var declined = 0
        var ended = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Kunal Bankhele",
                        phoneNumber = "+919876543210",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:32",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        activePreset = AssistantMode.BUSY,
                        statusText = "Ringing you to take over...",
                        handoffPending = true,
                        handoffReason = "Caller says urgent medical emergency at home",
                        handoffCallerLabel = "Kunal Bankhele",
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = { accepted++ },
                    onEndCall = { ended++ },
                    onAcceptHandoff = { accepted++ },
                    onDeclineHandoff = { declined++ },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Urgent Handoff • Busy mode").assertIsDisplayed()
        composeRule.onNodeWithText("Caller says urgent medical emergency at home").assertIsDisplayed()
        composeRule.onNodeWithText("Take Over Call").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Keep AI Handling").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("End Call").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(1, accepted)
        assertEquals(1, declined)
        assertEquals(1, ended)
    }

    @Test
    fun recentScreenRendersStackedCapsulesAndOpensAiCallTranscriptSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearAllCallRecords(app)
        AiVaultStore.clearAllMemories(app)
        AiSettingsStore.clearNotes(app)
        val existingScheds = AiVaultStore.scheduledCalls.value.toList()
        existingScheds.forEach { AiVaultStore.deleteScheduledCall(app, it.id) }

        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Confirm dinner time",
            scheduledAtMs = System.currentTimeMillis() + 600_000L,
        )
        val callTsSec = 1_764_320_000L
        val record = AiVaultStore.addCallRecord(
            context = app,
            record = AiCallRecord(
                id = 0L,
                callerName = "Ayush",
                phoneNumber = "+919876543210",
                direction = "incoming",
                startedAtMs = callTsSec * 1000L,
                durationSec = 38,
                modeLabel = "Busy",
                shortSummary = "Ayush asked to meet at football ground at 6 PM",
                needsAttention = true,
                callbackRequested = true,
                attentionReason = "Requested callback after 6 PM",
                transcript = listOf(
                    AiTranscriptEntry(1L, TranscriptSpeaker.CALLER, "Tell Harsh I will wait at the ground."),
                ),
            ),
        )
        AiSettingsStore.addNote(
            context = app,
            kind = "reminder",
            title = "Electricity bill",
            detail = "Pay electricity bill tonight",
            urgency = "high",
        )

        val recentUiItem = RecentCallUiItem(
            recentCall = RecentCall(
                id = 101,
                phoneNumber = "+919876543210",
                name = "Ayush",
                photoUri = "",
                startTS = callTsSec,
                duration = 38,
                type = Calls.INCOMING_TYPE,
                simID = 1,
                simColor = -1,
                specificNumber = "",
                specificType = "",
                isUnknownNumber = false,
            ),
            displayTitle = "Ayush",
            countSuffix = "",
            typeLabel = "Incoming",
            formattedTime = "6:00 PM",
            durationSuffix = " • 38s",
            isMissed = false,
            isSavedContact = true,
            simBadgeLabel = null,
        )

        try {
            var targetScrollIndex by mutableStateOf(-1)
            var targetScrollOffset by mutableStateOf(0)
            composeRule.setContent {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                androidx.compose.runtime.LaunchedEffect(targetScrollIndex, targetScrollOffset) {
                    if (targetScrollIndex >= 0) {
                        listState.scrollToItem(targetScrollIndex, targetScrollOffset)
                    }
                }
                RelayTheme {
                    RecentScreen(
                        uiState = DialerMainUiState(
                            activeFilter = RecentFilter.ALL,
                            hasCallLogPermission = true,
                            filteredRecents = listOf(recentUiItem),
                        ),
                        listState = listState,
                        onOpenSettings = {},
                        onSearchQueryChange = {},
                        onSelectFilter = {},
                        onSetDefaultDialer = {},
                        onDismissDefaultDialerBanner = {},
                        onRequestPermissions = {},
                        onReturnToOngoingCall = {},
                        onCallNumber = { _, _, _ -> },
                        onCallContact = {},
                        onOpenContactDetails = {},
                        onViewOrAddContactByNumber = {},
                        onAddNewContact = {},
                        onOpenCallHistoryDetails = {},
                        onSendSms = {},
                        onCopyNumber = {},
                        onBlockNumber = {},
                        onDeleteRecentCall = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Scheduled AI call").assertIsDisplayed()
            composeRule.onNodeWithText("Callback requested").assertIsDisplayed()

            targetScrollIndex = 0
            targetScrollOffset = 450
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Urgent • Needs attention").assertIsDisplayed()

            targetScrollIndex = 2
            targetScrollOffset = 0
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ayush asked to meet at football ground at 6 PM").assertIsDisplayed()
            composeRule.onAllNodesWithText("View call").onFirst().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Call Transcript (1)").assertIsDisplayed()
            composeRule.onNodeWithText("Tell Harsh I will wait at the ground.").assertIsDisplayed()
        } finally {
            AiVaultStore.deleteScheduledCall(app, sched.id)
            AiVaultStore.deleteCallRecord(app, record.id)
            AiSettingsStore.clearNotes(app)
        }
    }

    @Test
    fun assistantScreenRendersNonScrollingCapsulesSchedulesAndSelfCallHero() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        AiVaultStore.clearAllMemories(app)
        AiVaultStore.scheduledCalls.value.toList().forEach { AiVaultStore.deleteScheduledCall(app, it.id) }

        val mem = AiVaultStore.addMemory(
            context = app,
            instruction = "Tell Ayush I am at football.",
            scope = MemoryScope.CONTACT_SPECIFIC,
            targetContactName = "Ayush",
            targetPhoneNumber = "+919876543210",
            timeWindow = MemoryTimeWindow.EVENING,
        )
        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Ask about dinner",
            scheduledAtMs = System.currentTimeMillis() + 900_000L,
        )
        var selfCallClicked = 0

        try {
            composeRule.setContent {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        listState = listState,
                        onOpenSettings = {},
                        onOpenKeypad = {},
                        onSelectMode = {},
                        onToggleBlockUnknown = {},
                        onToggleBlockHidden = {},
                        onStartSelfCall = { selfCallClicked++ },
                    )
                }
            }
            composeRule.waitForIdle()

            // Inline Chat card removed in favor of Self Call with Chat
            composeRule.onNodeWithContentDescription("Open full Jarvis chat").assertDoesNotExist()
            composeRule.onNodeWithText("Consider it done, Sir. I will brief Ayush if he rings this evening.").assertDoesNotExist()

            composeRule.onAllNodesWithText("Jarvis").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("Ask AI to call").assertIsDisplayed()
            composeRule.onNodeWithText("Train Jarvis").assertIsDisplayed()
            composeRule.onNodeWithText("Memory (1)").assertIsDisplayed()
            composeRule.onNodeWithText("Talk & Chat with Jarvis").assertIsDisplayed()

            composeRule.onNodeWithText("Self Call (AI)").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(1, selfCallClicked)

            composeRule.onNodeWithText("Schedules (1)").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Scheduled AI Calls (1)").assertIsDisplayed()
            composeRule.onNodeWithText("Mom • ${com.callpilot.phone.ai.ScheduledAiCallScheduler.formatScheduleTimeIst(sched.scheduledAtMs)}").assertIsDisplayed()
        } finally {
            AiVaultStore.clearChatMessages(app)
            AiVaultStore.deleteMemory(app, mem.id)
            AiVaultStore.deleteScheduledCall(app, sched.id)
        }
    }

    @Test
    fun assistantScreenQuickPillsOpenMemoryAndPersonasSheets() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearAllMemories(app)
        val mem = AiVaultStore.addMemory(
            context = app,
            instruction = "Tell Ayush I am at football.",
            scope = MemoryScope.CONTACT_SPECIFIC,
            targetContactName = "Ayush",
            targetPhoneNumber = "+919876543210",
            timeWindow = MemoryTimeWindow.EVENING,
        )
        try {
            composeRule.setContent {
                RelayTheme {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        onOpenSettings = {},
                        onSelectMode = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Memory (1)").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Persistent Memory (1)").assertIsDisplayed()
            composeRule.onNodeWithText("Tell Ayush I am at football.").assertIsDisplayed()
        } finally {
            AiVaultStore.deleteMemory(app, mem.id)
        }
    }

    @Test
    fun contactsScreenDisplaysFavoritesGroupsPolicyCardAndContacts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ada = sampleContact()
        val group = AiVaultStore.upsertCallerGroup(
            context = app,
            name = "College",
            tonePrompt = "Friendly campus tone",
        )
        AiVaultStore.addMembersToGroup(app, "College", listOf("Ada Lovelace" to "+15550101"))

        try {
            composeRule.setContent {
                RelayTheme {
                    ContactsScreen(
                        uiState = DialerMainUiState(
                            hasContactsPermission = true,
                            isLoadingContacts = false,
                            favorites = listOf(FavoriteUiItem(ada, "Ada Lovelace", "Ada")),
                            filteredContacts = listOf(ContactUiItem(ada, "Ada Lovelace", "+15550101")),
                        ),
                        onOpenSettings = {},
                        onSearchQueryChange = {},
                        onRequestPermissions = {},
                        onCallContact = {},
                        onOpenContactDetails = {},
                        onAddNewContact = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Favorites").assertIsDisplayed()
            composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
            composeRule.onNodeWithText("College (1)").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("College AI Policy").assertIsDisplayed()
            composeRule.onNodeWithText("Edit Rule").assertIsDisplayed()
        } finally {
            AiVaultStore.deleteCallerGroup(app, group.name)
        }
    }

    @Test
    fun settingsHubRendersFourCategoriesAndToggles140BlockingAndCardPins() {
        var block140Toggled = false
        var blockUnknownToggled = false
        var actionInboxToggled = false
        var jarvisModeBarToggled = false

        composeRule.setContent {
            RelayTheme {
                PhonexaSettingsScreen(
                    snapshot = SettingsUiSnapshot(
                        block140Telemarketers = false,
                        blockUnknownNumbers = false,
                        showHomeActionInbox = true,
                        showJarvisModeBar = true,
                    ),
                    onBack = {},
                    onSetDefaultDialer = {},
                    onEnableCallScreening = {},
                    onOpenCallingAccounts = {},
                    onToggleBlock140 = { block140Toggled = it },
                    onToggleBlockUnknown = { blockUnknownToggled = it },
                    onToggleBlockHidden = {},
                    onOpenManageBlocked = {},
                    onToggleShowHomeActionInbox = { actionInboxToggled = it },
                    onToggleShowHomeFavorites = {},
                    onToggleShowJarvisModeBar = { jarvisModeBarToggled = it },
                    onToggleOpenDialpadAtLaunch = {},
                    onToggleGroupSubsequentCalls = {},
                    onToggleShowCallConfirmation = {},
                    onToggleDisableSwipeToAnswer = {},
                    onToggleAlwaysShowFullscreen = {},
                    onToggleMaxVolumeIncoming = {},
                    onToggleVibrateOnConnect = {},
                    onToggleVibrateOnDisconnect = {},
                    onToggleDialpadVibration = {},
                    onToggleDialpadBeeps = {},
                    onToggleDisableProximity = {},
                    onToggleCallVolumeHeartbeat = {},
                    onToggleFormatPhoneNumbers = {},
                    onToggleStartNameWithSurname = {},
                    onToggleFrequentShortcuts = {},
                    onPickOnContactClick = {},
                    onPickContactNameFormat = {},
                    onPickDefaultContactAccount = {},
                    onSyncGoogleContacts = {},
                    onOpenSpeedDial = {},
                    onOpenCallRecordingSetup = {},
                    onOpenSavedRecordings = {},
                    onOpenAiDictionary = {},
                    onExportContacts = {},
                    onImportContacts = {},
                    onExportCallHistory = {},
                    onImportCallHistory = {},
                    onOpenDateTimeFormat = {},
                    onOpenLanguageSettings = {},
                    onToggleUseEnglish = {},
                    onPinJarvisWidget = {},
                    onPinInboxWidget = {},
                    onRerunSetupWizard = {},
                    onStartMicTest = {},
                    onPickWavForTest = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Settings lands on grouped hub rather than dumping call blocking toggles up front
        composeRule.onNodeWithText("Jarvis & Personas").assertIsDisplayed()
        composeRule.onNodeWithText("AI Engines & Call Bridge").assertIsDisplayed()
        composeRule.onNodeWithText("Spam & Call Blocking").assertIsDisplayed()
        composeRule.onNodeWithText("Calling, Dialer & Recordings").assertIsDisplayed()
        composeRule.onNodeWithText("Block all 140 telemarketers").assertDoesNotExist()

        // Tapping Jarvis & Personas opens ONLY the Jarvis & Personas subpage
        composeRule.onNodeWithText("Jarvis & Personas").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Choose Jarvis Voice & Hear Samples").assertIsDisplayed()
        composeRule.onNodeWithText("Persona Studio").assertIsDisplayed()
        composeRule.onNodeWithText("Block all 140 telemarketers").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Show Action Inbox on Home"))
        composeRule.onNodeWithText("Show Action Inbox on Home").performClick()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Show Mode bar on Jarvis"))
        composeRule.onNodeWithText("Show Mode bar on Jarvis").performClick()
        composeRule.waitForIdle()

        // Back button returns cleanly to the group hub
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        // Tapping Spam & Call Blocking opens ONLY the blocking rules subpage
        composeRule.onNodeWithText("Spam & Call Blocking").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Block all 140 telemarketers").performClick()
        composeRule.onNodeWithText("Block unknown numbers").performClick()
        composeRule.waitForIdle()

        assertTrue(block140Toggled)
        assertTrue(blockUnknownToggled)
        assertTrue(!actionInboxToggled)
        assertTrue(!jarvisModeBarToggled)
    }

    @Test
    fun aiHandlingCallViewCollapsesEngineChipsBehindEnginesToggle() {
        var groqToggled = false
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Caller",
                        phoneNumber = "+919876543210",
                        numberLabel = "Mobile",
                        photoUri = null,
                        isFavorite = false,
                    ),
                    durationText = "00:10",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is on the call",
                        useGroqRescue = false,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = { groqToggled = it },
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithText("Groq", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Engines", substring = true).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Groq", substring = true).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(groqToggled)
    }

    @Test
    fun setupWizardImportsCommonPersonasGroupsAndAssignsContacts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        AiVaultStore.markSetupWizardCompleted(app, false)
        val contact = sampleContact()
        var finished = 0

        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.PhonexaSetupWizardSheetContent(
                        settings = com.callpilot.phone.ai.AiSettingsSnapshot(),
                        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(),
                        contacts = listOf(contact),
                        onRequestDefaultDialer = {},
                        onRequestPermissions = {},
                        onOpenExactAlarmSettings = {},
                        onOpenAdbSetup = {},
                        onFinishAndOpenChat = { finished++ },
                        onSkip = {},
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Jarvis Setup Wizard").assertIsDisplayed()
            composeRule.onNodeWithText("Next").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("ADB Wireless Audio Bridge").assertIsDisplayed()
            composeRule.onNodeWithText("Next").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Import Common Personas").assertIsDisplayed()
            composeRule.onNodeWithText("Next").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Import Common Caller Groups").assertIsDisplayed()
            composeRule.onNodeWithText("Ada Lovelace").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Finish & Open Jarvis Chat").performClick()
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 3_000L) { finished == 1 }
            assertTrue(AiVaultStore.setupWizardCompleted.value)
            assertTrue(AiVaultStore.personas.value.any { it.name == "Friday" })
            val college = AiVaultStore.callerGroups.value.firstOrNull { it.name == "College" }
            assertTrue(college != null)
            assertTrue(college!!.memberNames.contains("Ada Lovelace"))
        } finally {
            AiVaultStore.deleteCallerGroup(app, "College")
            AiVaultStore.deleteCallerGroup(app, "Family")
            AiVaultStore.deleteCallerGroup(app, "Faculties")
            AiVaultStore.deleteCallerGroup(app, "Friends")
            AiVaultStore.deleteCallerGroup(app, "Relatives")
            AiVaultStore.deleteCallerGroup(app, "Work")
            AiVaultStore.deletePersona(app, "friday_common")
            AiVaultStore.deletePersona(app, "executive_common")
            AiVaultStore.deletePersona(app, "buddy_common")
            AiVaultStore.clearChatMessages(app)
        }
    }

    @Test
    fun jarvisFullChatboxRendersBriefingContactSelectionQuickActionsAndSlashMenu() {
        val candidates = listOf(
            com.callpilot.phone.ai.ListedContactCandidate(1, 10L, 10L, "Aman College", "+919800000001"),
            com.callpilot.phone.ai.ListedContactCandidate(2, 11L, 11L, "Riya College", "+919800000002"),
        )
        val msgs = listOf(
            com.callpilot.phone.ai.JarvisChatMessage(
                id = 1L,
                isUser = true,
                text = "List contacts having College as last name",
            ),
            com.callpilot.phone.ai.JarvisChatMessage(
                id = 2L,
                isUser = false,
                text = "Found 2 matching contacts, Sir.",
                actionBadges = listOf("Found 2 contacts"),
                listedContacts = candidates,
                quickActions = listOf(
                    com.callpilot.phone.ai.JarvisQuickAction("Switch to Exam", "SWITCH_MODE", payload = "EXAM"),
                ),
            ),
        )
        var assignedGroup = ""
        var assignedCount = 0
        var quickClicked = ""
        var inputValue by mutableStateOf("")

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.JarvisFullChatSheetContent(
                    assistantName = "Jarvis",
                    ownerName = "Hafiz",
                    activeMode = AssistantMode.BUSY,
                    messages = msgs,
                    inputText = inputValue,
                    isBusy = false,
                    isListening = false,
                    voiceNotice = null,
                    onInputChange = { inputValue = it },
                    onSend = {},
                    onMicClick = {},
                    onClearChat = {},
                    onDismiss = {},
                    pendingSchedulesCount = 2,
                    attentionCount = 1,
                    memoriesCount = 3,
                    onQuickAction = { quickClicked = it.label },
                    onAssignSelectedContacts = { gName, picks ->
                        assignedGroup = gName
                        assignedCount = picks.size
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Aman College").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add 1 to College").performClick()
        composeRule.waitForIdle()
        assertEquals("College", assignedGroup)
        assertEquals(1, assignedCount)

        composeRule.onNodeWithText("Switch to Exam").performClick()
        composeRule.waitForIdle()
        assertEquals("Switch to Exam", quickClicked)

        composeRule.onNodeWithText("/").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("/group").assertIsDisplayed()
        composeRule.onNodeWithText("/persona").assertIsDisplayed()
    }

    @Test
    fun personaStudioGeneratesOfflineDraftAndSavesCustomPersona() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.ensureLoaded(app)
        var tryLiveTriggered = 0

        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.PersonaStudioSheetContent(
                        settings = com.callpilot.phone.ai.AiSettingsSnapshot(ownerName = "Aarav"),
                        personas = AiVaultStore.personas.collectAsState().value,
                        activePersonaId = AiVaultStore.activePersonaId.collectAsState().value,
                        onSwitchPersona = { AiVaultStore.switchActivePersona(app, it) },
                        onTryLiveSelfCall = { tryLiveTriggered++ },
                        onDismiss = {},
                        onGenerateMagic = { desc ->
                            com.callpilot.phone.ai.AiCommandAndSummaryClient.buildOfflineFallbackPersonaDraft(desc)
                        },
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Persona Studio").assertIsDisplayed()
            composeRule.onNodeWithText("+ Create Persona").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("e.g. Strict executive secretary for clients in crisp English")
                .performTextInput("Strict executive secretary for clients")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Generate with AI").performClick()

            composeRule.waitUntil(timeoutMillis = 3_000L) {
                composeRule.onAllNodesWithText("Drafted offline preset").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onAllNodesWithText("Executive").onFirst().assertIsDisplayed()
            composeRule.onNodeWithText("Customize caller tone separately").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Hear Greeting").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Save Persona").performScrollTo().performClick()
            composeRule.waitForIdle()

            assertTrue(AiVaultStore.personas.value.any { it.name == "Executive" })
        } finally {
            AiVaultStore.deletePersona(app, "Executive")
            AiVaultStore.resetToDefaultPersona(app)
        }
    }

    @Test
    fun contactPersonaOverrideSheetSavesAndResetsRule() {
        var savedTags: List<String> = emptyList()
        var resetCalled = false
        val profile = com.callpilot.phone.ai.ResolvedCallProfile(
            persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            sourceLabel = "Inherited: Faculties • Jarvis",
            contactOverride = com.callpilot.phone.ai.AiContactPersonaOverride(
                id = 1L,
                contactKey = "num:9900112233",
                contactName = "Prof. Sharma",
                phoneNumber = "+919900112233",
            ),
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Prof. Sharma",
                    phoneNumber = "+919900112233",
                    resolvedProfile = profile,
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, tags, _, _, _, _, _ -> savedTags = tags },
                    onResetToInherited = { resetCalled = true },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Prof. Sharma • AI Persona").assertIsDisplayed()
        composeRule.onNodeWithText("Formal").performScrollTo().performClick()
        composeRule.onNodeWithText("Save Rule").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Formal" in savedTags)

        composeRule.onNodeWithText("Reset to Inherited").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(resetCalled)
    }

    @Test
    fun contactsScreenBuiltInUnknownGroupRendersPolicyAndCopy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.ensureLoaded(app)
        val contact = sampleContact()

        composeRule.setContent {
            RelayTheme {
                ContactsScreen(
                    uiState = DialerMainUiState(
                        contacts = listOf(contact),
                        filteredContacts = listOf(
                            ContactUiItem(contact, "Ada Lovelace", "+919876543210"),
                        ),
                        hasContactsPermission = true,
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = {},
                    onRequestPermissions = {},
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onAddNewContact = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unknown").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unknown Callers AI Policy").assertIsDisplayed()
        composeRule.onNodeWithText("Applies to all unsaved callers").assertIsDisplayed()
    }

    @Test
    fun askAiToCallSheetClearsPickedContactWhenPhoneNumberEdited() {
        val contact = sampleContact()
        composeRule.setContent {
            RelayTheme {
                AskAiToCallSheetContent(
                    recipientName = "",
                    recipientNumber = "",
                    recipientPhoto = null,
                    allowEditingNumber = true,
                    contacts = listOf(contact),
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Pick contact or enter number").onFirst().assertIsDisplayed()
        composeRule.onAllNodes(
            androidx.compose.ui.test.hasSetTextAction(),
            useUnmergedTree = true,
        )[0].performTextInput("Ada")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Ada Lovelace").onFirst().assertIsDisplayed()

        // Editing the dialed digits must clear stale picked contact metadata.
        composeRule.onAllNodes(androidx.compose.ui.test.hasSetTextAction(), useUnmergedTree = true)[0]
            .performTextInput("9")
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Pick contact or enter number").onFirst().assertIsDisplayed()
    }

    @Test
    fun contactPersonaOverrideSheetEditsMultiModePolicies() {
        var savedPolicies: Map<AssistantMode, GroupCallAction> = emptyMap()
        val profile = com.callpilot.phone.ai.ResolvedCallProfile(
            persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            sourceLabel = "Active: Jarvis",
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Dr. Sen",
                    phoneNumber = "+919900112244",
                    resolvedProfile = profile,
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, _, _, _, _, _, _ -> },
                    onResetToInherited = {},
                    onDismiss = {},
                    onSaveModePolicies = { savedPolicies = it },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Call Action by Assistant Mode").performScrollTo()
        composeRule.onNodeWithText("Driving").performClick()
        composeRule.onNodeWithText("Ring directly").performScrollTo().performClick()
        composeRule.onNodeWithText("Save Rule").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(GroupCallAction.RING_DIRECTLY, savedPolicies[AssistantMode.DRIVING])
    }

    @Test
    fun indicEngineChipShowsDownloadAndProgressInsteadOfMisleadingOff() {
        var indicState by mutableStateOf<IndicModelState>(IndicModelState.NotInstalled)
        composeRule.setContent {
            RelayTheme {
                PhonexaAiInCallSheetContent(
                    aiState = AiCallSessionState(),
                    indicState = indicState,
                    onToggleCaptions = {},
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onHandOverToAi = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Download IndicConformer-HI").assertIsDisplayed()

        indicState = IndicModelState.Downloading("model.int8.onnx", 50L, 100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("IndicConformer-HI (Downloading 50%)").assertIsDisplayed()
    }

    @Test
    fun assistantScreenInlineModeTimerBarTriggersPresetTimerAndClear() {
        val timerCalls = mutableListOf<Triple<AssistantMode, Int?, AssistantMode>>()
        var clearedCount = 0
        var uiState by mutableStateOf(
            DialerMainUiState(
                assistantMode = AssistantMode.BUSY,
                activeModeExpiresAtMs = 0L,
            ),
        )

        composeRule.setContent {
            RelayTheme {
                AssistantScreen(
                    uiState = uiState,
                    onOpenSettings = {},
                    onSelectMode = {},
                    onSelectModeWithTimer = { mode, mins, revert ->
                        timerCalls.add(Triple(mode, mins, revert))
                        uiState = uiState.copy(
                            assistantMode = mode,
                            activeModeExpiresAtMs = System.currentTimeMillis() + (mins ?: 0) * 60_000L,
                            activeModeRevertTo = revert,
                        )
                    },
                    onClearModeTimer = {
                        clearedCount++
                        uiState = uiState.copy(activeModeExpiresAtMs = 0L)
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("For how long?").assertIsDisplayed()
        composeRule.onNodeWithText("2h").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(Triple(AssistantMode.BUSY, 120, AssistantMode.OFF)), timerCalls)
        composeRule.onNodeWithText("Clear timer").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, clearedCount)

        // When OFF, timer strip hides automatically
        uiState = uiState.copy(assistantMode = AssistantMode.OFF)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("For how long?").assertDoesNotExist()
    }

    @Test
    fun keypadScreenAskAiSearchesContactsWhenNumberBlank() {
        var placedCall: Triple<String, String?, String>? = null
        composeRule.setContent {
            RelayTheme {
                KeypadScreen(
                    uiState = DialerMainUiState(
                        dialedNumber = "",
                        formattedDialedNumber = "",
                        contacts = listOf(sampleContact()),
                    ),
                    onOpenSettings = {},
                    onDigitPress = {},
                    onDigitLongPress = {},
                    onBackspaceClick = {},
                    onBackspaceLongClick = {},
                    onSelectSuggestion = {},
                    onCallSuggestion = {},
                    onSaveNumber = {},
                    onCallClick = {},
                    onCallLongClick = {},
                    onPlaceAiCall = { num, name, obj -> placedCall = Triple(num, name, obj) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ask AI").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Quick pick from contacts").assertIsDisplayed()
        composeRule.onNodeWithTag("ask_ai_number_input").performTextInput("Ada")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ada Lovelace").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Place AI call").performClick()
        composeRule.waitForIdle()

        assertEquals("+15550101", placedCall?.first)
        assertEquals("Ada Lovelace", placedCall?.second)
        assertTrue((placedCall?.third ?: "").isNotBlank())
    }

    @Test
    fun recentScreenEmptySearchBlockedSheetAndFrequentLabelWork() {
        val blockedRecent = RecentCall(
            id = 42,
            phoneNumber = "+919876543210",
            name = "Spam Caller",
            photoUri = "",
            startTS = 1_700_000_000_000L,
            duration = 0,
            type = Calls.BLOCKED_TYPE,
            simID = -1,
            simColor = -1,
            specificNumber = "",
            specificType = "",
            isUnknownNumber = false,
        )
        val blockedItem = RecentCallUiItem(
            recentCall = blockedRecent,
            displayTitle = "Spam Caller",
            countSuffix = "",
            typeLabel = "Blocked",
            formattedTime = "11:00 AM",
            durationSuffix = "",
            isMissed = false,
            simBadgeLabel = null,
            isSavedContact = false,
        )
        val favItem = FavoriteUiItem(
            contact = sampleContact(),
            displayName = "Ada Lovelace",
            shortName = "Ada",
        )
        var clearedSearch = false
        var unblocked: String? = null
        var showEmptySearch by mutableStateOf(true)

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = if (showEmptySearch) {
                        DialerMainUiState(
                            isDefaultDialer = true,
                            hasCallLogPermission = true,
                            hasContactsPermission = true,
                            hasCallPhonePermission = true,
                            isLoadingRecents = false,
                            searchQuery = "zz",
                            filteredRecents = emptyList(),
                        )
                    } else {
                        DialerMainUiState(
                            isDefaultDialer = true,
                            hasCallLogPermission = true,
                            hasContactsPermission = true,
                            hasCallPhonePermission = true,
                            isLoadingRecents = false,
                            favorites = listOf(favItem),
                            filteredRecents = listOf(blockedItem),
                        )
                    },
                    onOpenSettings = {},
                    onSearchQueryChange = { if (it.isEmpty()) clearedSearch = true },
                    onSelectFilter = {},
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = {},
                    onUnblockNumber = { unblocked = it },
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Clear search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(clearedSearch)

        showEmptySearch = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Frequent contacts").assertIsDisplayed()
        composeRule.onNodeWithText("Spam Caller").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ask AI to call").assertIsDisplayed()
        composeRule.onNodeWithText("Unblock number").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("+919876543210", unblocked)
    }

    @Test
    fun contactsScreenEmptySearchAndGroupOfferRecoveryActions() {
        var clearedQuery = false
        composeRule.setContent {
            RelayTheme {
                ContactsScreen(
                    uiState = DialerMainUiState(
                        hasContactsPermission = true,
                        isLoadingContacts = false,
                        searchQuery = "nobody",
                        filteredContacts = emptyList(),
                    ),
                    onOpenSettings = {},
                    onSearchQueryChange = { if (it.isEmpty()) clearedQuery = true },
                    onRequestPermissions = {},
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onAddNewContact = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Clear search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(clearedQuery)
    }

    @Test
    fun selfCallViewOmitsRedStopComposerMicAndSupportsExitSelfCall() {
        var exitedCount = 0
        composeRule.setContent {
            RelayTheme {
                AiHandlingCallView(
                    participant = CallParticipantSummary(
                        displayName = "Jarvis • Self Call",
                        phoneNumber = "Busy mode",
                        numberLabel = "Live Voice & Chat",
                        photoUri = null,
                    ),
                    durationText = "00:05",
                    aiState = AiCallSessionState(
                        mode = AiCallMode.AI_HANDLING,
                        statusText = "Jarvis is listening",
                        isSelfCall = true,
                    ),
                    indicState = IndicModelState.NotInstalled,
                    onToggleGroqRescue = {},
                    onToggleIndicHindi = {},
                    onSendWhisper = {},
                    onTakeOverCall = {},
                    onEndCall = {},
                    isSelfCall = true,
                    isMicMuted = false,
                    onExitSelfCall = { exitedCount++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Stop listening").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Minimize Self Call").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("End Self Call").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, exitedCount)
    }

    @Test
    fun addMemoryRuleSheetSupportsDurationOptions() {
        var savedExpiry: Long? = -1L
        var savedText = ""
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.AddMemoryRuleSheetContent(
                    contacts = emptyList(),
                    onSave = { instr, _, _, _, _, exp ->
                        savedText = instr
                        savedExpiry = exp
                    },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All callers").performClick()
        composeRule.onNodeWithTag("memory_rule_instruction_input")
            .performTextInput("Tell them I am in a workshop")
        composeRule.onNodeWithText("2 hours").performClick()
        composeRule.onNodeWithText("Save AI Memory").performClick()
        composeRule.waitForIdle()

        assertEquals("Tell them I am in a workshop", savedText)
        assertTrue((savedExpiry ?: 0L) > System.currentTimeMillis() + 100 * 60_000L)
    }

    @Test
    fun ongoingBannerAndChildScreenClearTopStatusInsetsWithoutDoublePadding() {
        var hostView: android.view.View? = null
        composeRule.setContent {
            RelayTheme {
                hostView = LocalView.current
                Column(modifier = Modifier.fillMaxSize()) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        com.callpilot.phone.ui.components.RelayOngoingCallBanner(
                            callerName = "Alice Johnson",
                            statusText = "Ongoing • 00:42",
                            onReturnToCall = {},
                            modifier = Modifier
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                    ) {
                        ContactsScreen(
                            uiState = DialerMainUiState(
                                selectedTab = com.callpilot.phone.ui.components.RelayTab.CONTACTS,
                                hasContactsPermission = true,
                            ),
                            onOpenSettings = {},
                            onSearchQueryChange = {},
                            onRequestPermissions = {},
                            onCallContact = {},
                            onOpenContactDetails = {},
                            onAddNewContact = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val view = requireNotNull(hostView)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), AndroidXInsets.of(0, 120, 0, 0))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        composeRule.waitForIdle()

        val bannerBounds = composeRule.onNodeWithText("Alice Johnson").getBoundsInRoot()
        val searchBounds = composeRule.onNodeWithText("Search contacts & groups").getBoundsInRoot()
        val statusBarDp = with(composeRule.density) { 120.toDp() }
        assertTrue(
            "Ongoing call banner (${bannerBounds.top}) must sit below status bar ($statusBarDp)",
            bannerBounds.top >= statusBarDp,
        )
        val gapBetweenBannerAndSearch = searchBounds.top - bannerBounds.bottom
        assertTrue(
            "Child header must not double-pad another status bar height ($gapBetweenBannerAndSearch)",
            gapBetweenBannerAndSearch < statusBarDp + 28.dp,
        )
    }

    @Test
    fun contactPersonaOverrideRespectsTopSafeDrawingInsets() {
        var hostView: android.view.View? = null
        composeRule.setContent {
            RelayTheme {
                hostView = LocalView.current
                com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent(
                    contactName = "Ada Lovelace",
                    phoneNumber = "9998887776",
                    resolvedProfile = com.callpilot.phone.ai.ResolvedCallProfile(
                        persona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
                        sourceLabel = "Default",
                    ),
                    personas = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
                    onSave = { _, _, _, _, _, _, _, _, _ -> },
                    onResetToInherited = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val view = requireNotNull(hostView)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), AndroidXInsets.of(0, 120, 0, 0))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        composeRule.waitForIdle()

        val titleBounds = composeRule.onNodeWithText("Ada Lovelace • AI Persona").getBoundsInRoot()
        val statusBarDp = with(composeRule.density) { 120.toDp() }
        assertTrue(
            "Contact persona header (${titleBounds.top}) must sit below status bar ($statusBarDp)",
            titleBounds.top >= statusBarDp,
        )
    }

    @Test
    fun jarvisFloatingDockReflectsActiveSelfCallInButton() {
        var clicks = 0
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.main.JarvisFloatingDock(
                    assistantName = "Jarvis",
                    activeMode = AssistantMode.BUSY,
                    isOnJarvisTab = true,
                    voiceName = "Charon",
                    attentionCount = 0,
                    pendingSchedulesCount = 0,
                    isCallActive = true,
                    onSelfCallClick = { clicks++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Live Self Call active • Tap to resume voice & chat").assertIsDisplayed()
        composeRule.onNodeWithText("Self Call (AI)").assertIsDisplayed().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun geminiVoicePickerShowsSampleDialogsVoicesAndSelectsChosenVoice() {
        var pickedVoice: String? = null
        var dismissed = false
        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.ai.GeminiVoicePickerSheetContent(
                    initialVoiceId = "Charon",
                    ownerName = "Alex",
                    activePersonaLabel = "Jarvis",
                    onSelectVoice = { pickedVoice = it },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Choose Gemini Voice").assertIsDisplayed()
        composeRule.onNodeWithText("Voice Intro").assertIsDisplayed()
        composeRule.onNodeWithText("Busy / Party").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Hinglish").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Puck").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Use Puck").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals("Puck", pickedVoice)
        assertTrue(dismissed)
    }

    @Test
    fun bridgeHealthClassifiesOnOffAndBrokenStatesDeterministically() {
        val activeOk = BridgeUiState(
            status = BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = true,
        )
        assertEquals(BridgeHealth.ON, activeOk.health)

        val pairedOff = BridgeUiState(
            status = BridgeStatus.NOT_READY,
            isPaired = true,
            daemonRunning = false,
        )
        assertEquals(BridgeHealth.OFF, pairedOff.health)

        val runningNoIntercept = BridgeUiState(
            status = BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = false,
        )
        assertEquals(BridgeHealth.BROKEN, runningNoIntercept.health)

        val errorStopped = BridgeUiState(
            status = BridgeStatus.ERROR,
            isPaired = true,
            daemonRunning = false,
            errorMessage = "Call Bridge stopped unexpectedly.",
        )
        assertEquals(BridgeHealth.BROKEN, errorStopped.health)
    }

    @Test
    fun recentScreenSurfacesCallBridgeOffAndBrokenBannersImmediately() {
        var bridgeState by mutableStateOf(
            com.callpilot.phone.ai.bridge.BridgeUiState(
                status = com.callpilot.phone.ai.bridge.BridgeStatus.NOT_READY,
                isPaired = true,
                daemonRunning = false,
            ),
        )
        var openSetupCount = 0

        composeRule.setContent {
            RelayTheme {
                RecentScreen(
                    uiState = DialerMainUiState(isDefaultDialer = true),
                    bridgeState = bridgeState,
                    onOpenSettings = {},
                    onOpenBridgeSetup = { openSetupCount++ },
                    onSearchQueryChange = {},
                    onSelectFilter = {},
                    onSetDefaultDialer = {},
                    onDismissDefaultDialerBanner = {},
                    onRequestPermissions = {},
                    onReturnToOngoingCall = {},
                    onCallNumber = { _, _, _ -> },
                    onCallContact = {},
                    onOpenContactDetails = {},
                    onViewOrAddContactByNumber = {},
                    onAddNewContact = {},
                    onOpenCallHistoryDetails = {},
                    onSendSms = {},
                    onCopyNumber = {},
                    onBlockNumber = {},
                    onDeleteRecentCall = {},
                )
            }
        }
        composeRule.waitForIdle()

        // OFF state shows Turn On and can be dismissed temporarily
        composeRule.onNodeWithText("Call Bridge is OFF").assertIsDisplayed()
        composeRule.onNodeWithText("Turn On").assertIsDisplayed().performClick()
        assertEquals(1, openSetupCount)
        composeRule.onNodeWithText("Not now").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Call Bridge is OFF").fetchSemanticsNodes().size)

        // Switching to BROKEN always surfaces the red Fix Bridge banner (never hidden by OFF dismissal)
        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(
            status = com.callpilot.phone.ai.bridge.BridgeStatus.ERROR,
            isPaired = true,
            daemonRunning = false,
            errorMessage = "Call Bridge stopped unexpectedly.",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Call Bridge Broken").assertIsDisplayed()
        composeRule.onNodeWithText("Call Bridge stopped unexpectedly.").assertIsDisplayed()
        composeRule.onNodeWithText("Fix Bridge").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Not now").fetchSemanticsNodes().size)

        // Switching to healthy ON hides the banner
        bridgeState = com.callpilot.phone.ai.bridge.BridgeUiState(
            status = com.callpilot.phone.ai.bridge.BridgeStatus.ACTIVE,
            isPaired = true,
            daemonRunning = true,
            isInterceptable = true,
        )
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Call Bridge Broken").fetchSemanticsNodes().size)
    }

    @Test
    fun adaptiveButtonRowWrapsOnNarrowViewportWithoutSquishingIntoMultiLineColumns() {
        var boxWidth by mutableStateOf(380.dp)
        composeRule.setContent {
            RelayTheme {
                Box(modifier = Modifier.width(boxWidth)) {
                    com.callpilot.phone.ui.components.RelayAdaptiveButtonRow {
                        Button(onClick = {}) {
                            Text("Save Training Rule", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {}) {
                            Text("Add Starter Pack", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val wideFirst = composeRule.onNodeWithText("Save Training Rule").getBoundsInRoot()
        val wideSecond = composeRule.onNodeWithText("Add Starter Pack").getBoundsInRoot()
        val wideFirstH = wideFirst.bottom - wideFirst.top
        val wideSecondH = wideSecond.bottom - wideSecond.top
        assertEquals(wideFirst.top, wideSecond.top)
        assertTrue(wideSecond.left > wideFirst.right)

        // Force narrow container (< 140dp sum): wraps to row 2 while keeping exact 1-line height
        boxWidth = 110.dp
        composeRule.waitForIdle()
        val firstBounds = composeRule.onNodeWithText("Save Training Rule").getBoundsInRoot()
        val secondBounds = composeRule.onNodeWithText("Add Starter Pack").getBoundsInRoot()
        val firstHeight = firstBounds.bottom - firstBounds.top
        val secondHeight = secondBounds.bottom - secondBounds.top
        assertTrue(
            "Buttons should wrap onto separate rows at 110.dp (first=$firstBounds, second=$secondBounds)",
            secondBounds.top >= firstBounds.bottom,
        )
        assertEquals("First button height must not grow vertically on narrow width", wideFirstH, firstHeight)
        assertEquals("Second button height must not grow vertically on narrow width", wideSecondH, secondHeight)
    }

    @Test
    fun aiSetupSheetDisablesManualBridgeSetupAndReflectsEffectiveVoice() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)
        AiVaultStore.updateActivePersonaVoice(app, "Aoede")
        val settings = com.callpilot.phone.ai.AiSettingsStore.ensureLoaded(app)
        try {
            composeRule.setContent {
                RelayTheme {
                    com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent(
                        settings = settings,
                        aiState = com.callpilot.phone.ai.AiCallSessionState(),
                        indicState = com.callpilot.phone.ai.stt.IndicModelState.NotInstalled,
                        onToggleGroqRescue = {},
                        onToggleIndicHindi = {},
                        onDownloadIndic = {},
                        onCancelIndicDownload = {},
                        onDeleteIndic = {},
                        onSaveKeys = { _, _ -> },
                        onSavePersona = { _, _, _, _ -> },
                        onDismiss = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("CallPilot Call Bridge").assertIsDisplayed()
            composeRule.onNodeWithText("Auto-Setup Call Bridge (Guided)").assertIsDisplayed()
            composeRule.onNodeWithText("Re-check Bridge Status").assertIsDisplayed()

            // Manual Bridge Setup UI must not be shown anywhere
            composeRule.onNodeWithText("Manual Setup (Without Accessibility)").assertDoesNotExist()
            composeRule.onNodeWithText("Hide Manual Setup").assertDoesNotExist()
            composeRule.onNodeWithText("1. Open Wireless Debugging Settings").assertDoesNotExist()
            composeRule.onNodeWithText("6-digit code").assertDoesNotExist()

            // Effective updated voice is shown in the Persona & Voice section
            composeRule.onNodeWithText("Aoede", substring = true).performScrollTo().assertIsDisplayed()
        } finally {
            AiVaultStore.resetForTest(app)
        }
    }

    @Test
    fun bridgeSetupTriggerOpensBridgeSetupWithoutReopeningConsumedFullChat() {
        val chatTrigger = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val bridgeTrigger = kotlinx.coroutines.flow.MutableStateFlow(0L)
        var showAssistant by mutableStateOf(true)

        composeRule.setContent {
            RelayTheme {
                if (showAssistant) {
                    AssistantScreen(
                        uiState = DialerMainUiState(assistantMode = AssistantMode.BUSY),
                        onOpenSettings = {},
                        onSelectMode = {},
                        openFullChatTriggerFlow = chatTrigger,
                        openBridgeSetupTriggerFlow = bridgeTrigger,
                        onConsumeFullChatTrigger = { chatTrigger.value = 0L },
                        onConsumeBridgeSetupTrigger = { bridgeTrigger.value = 0L },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // First trigger Jarvis Chat -> consumes chatTrigger back to 0L
        chatTrigger.value = 101L
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Toggle voice replies").assertIsDisplayed()
        assertEquals(0L, chatTrigger.value)

        // Simulate leaving Jarvis tab (e.g. switching back to Home) and then tapping Turn On Bridge
        showAssistant = false
        composeRule.waitForIdle()
        bridgeTrigger.value = 202L
        showAssistant = true
        composeRule.waitForIdle()

        // Must open Call Bridge Setup instead of re-opening stale Full Chat
        assertEquals(0L, bridgeTrigger.value)
        composeRule.onNodeWithText("CallPilot Call Bridge").assertIsDisplayed()
        composeRule.onNodeWithText("Auto-Setup Call Bridge (Guided)").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Toggle voice replies").assertDoesNotExist()
    }
}
