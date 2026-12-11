package com.callpilot.phone.ui

import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.callpilot.phone.ai.FeedbackVote
import com.callpilot.phone.ai.JarvisAgentTools
import com.callpilot.phone.ai.JarvisCardRow
import com.callpilot.phone.ai.JarvisChatMessage
import com.callpilot.phone.ai.JarvisQuickAction
import com.callpilot.phone.ai.JarvisRichCard
import com.callpilot.phone.ai.JarvisRichCardKind
import com.callpilot.phone.ai.TrainingCategory
import com.callpilot.phone.ui.ai.JarvisFullChatSheetContent
import com.callpilot.phone.ui.ai.JarvisInlineChatCard
import com.callpilot.phone.ui.ai.JarvisTeachFeedbackContent
import com.callpilot.phone.ui.ai.JarvisTrainingStudioSheetContent
import com.callpilot.phone.ui.main.AssistantMode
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
class JarvisChatAndTrainingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleContact(first: String, last: String, phone: String): Contact = Contact(
        id = 2,
        prefix = "",
        firstName = first,
        middleName = "",
        surname = last,
        suffix = "",
        nickname = "",
        photoUri = "",
        phoneNumbers = arrayListOf(PhoneNumber(phone, Phone.TYPE_MOBILE, "", phone, true)),
        emails = ArrayList(),
        addresses = ArrayList(),
        events = ArrayList(),
        source = "",
        starred = 0,
        contactId = 2,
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
    fun fullChatRendersRichCardsConfirmationGatesToolTraceAndFeedbackActions() {
        val gateCard = JarvisAgentTools.buildConfirmationCard(
            cardId = "gate_1",
            title = "Dial Ramesh Sharma?",
            subtitle = "Direct call to +919811112222",
            actionKey = "PLACE_CALL",
            payload = "+919811112222",
            extra = "Ramesh Sharma",
        )
        val draftCard = JarvisAgentTools.buildDraftMessageCard(
            channel = "WHATSAPP",
            recipientName = "Aman",
            phoneNumber = "+919833334444",
            body = "Reaching in 10 mins",
        )
        val callCard = JarvisRichCard(
            id = "missed_1",
            kind = JarvisRichCardKind.CALL_LOG_LIST,
            title = "Recent Missed Calls",
            badge = "Missed",
            rows = listOf(
                JarvisCardRow(
                    title = "Aman College",
                    subtitle = "Missed • 5:10 PM",
                    primaryActionType = "DIAL_DIRECT",
                    primaryActionLabel = "Call",
                    primaryActionPayload = "+919833334444",
                ),
            ),
        )
        val msgs = listOf(
            JarvisChatMessage(
                id = 100L,
                isUser = true,
                text = "Check missed calls and dial Ramesh",
            ),
            JarvisChatMessage(
                id = 101L,
                isUser = false,
                text = "Prepared your call check and dial confirmation, Sir.",
                richCards = listOf(callCard, gateCard, draftCard),
                toolTrace = listOf("Checked 1 missed call", "Resolved alias 'Papa'"),
                replyToPrompt = "Check missed calls and dial Ramesh",
            ),
        )

        var lastAction: JarvisQuickAction? = null
        var voted: FeedbackVote? = null
        var teachClicked = false
        var trainOpened = false

        composeRule.setContent {
            RelayTheme {
                JarvisFullChatSheetContent(
                    assistantName = "Jarvis",
                    ownerName = "Aarav",
                    activeMode = AssistantMode.BUSY,
                    messages = msgs,
                    inputText = "",
                    isBusy = false,
                    isListening = false,
                    voiceNotice = null,
                    onInputChange = {},
                    onSend = {},
                    onMicClick = {},
                    onClearChat = {},
                    onDismiss = {},
                    trainingRulesCount = 2,
                    aliasesCount = 1,
                    onQuickAction = { lastAction = it },
                    onOpenTraining = { trainOpened = true },
                    onFeedbackVote = { _, v -> voted = v },
                    onTeachMessage = { teachClicked = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Recent Missed Calls").assertIsDisplayed()
        composeRule.onNodeWithText("Dial Ramesh Sharma?").assertIsDisplayed()
        composeRule.onNodeWithText("WhatsApp Draft • Aman").assertIsDisplayed()
        composeRule.onNodeWithText("Tools: Checked 1 missed call • Resolved alias 'Papa'").assertIsDisplayed()

        composeRule.onNodeWithText("Confirm").performClick()
        composeRule.waitForIdle()
        assertEquals("EXECUTE_CONFIRMED_ACTION", lastAction?.actionType)
        assertEquals(101L, lastAction?.targetId)

        composeRule.onAllNodesWithText("Train (3)").onFirst().performClick()
        composeRule.waitForIdle()
        assertTrue(trainOpened)

        composeRule.onNodeWithContentDescription("Helpful").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(FeedbackVote.UP, voted)

        composeRule.onNodeWithText("Teach").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(teachClicked)
    }

    @Test
    fun inlineChatFiltersSlashCommandsAndTriggersTraining() {
        var inputVal by mutableStateOf("/br")
        var trainOpened = false
        var sentPrompt = ""

        composeRule.setContent {
            RelayTheme {
                JarvisInlineChatCard(
                    assistantName = "Jarvis",
                    activeMode = AssistantMode.BUSY,
                    messages = emptyList(),
                    inputText = inputVal,
                    isBusy = false,
                    isListening = false,
                    voiceNotice = null,
                    onInputChange = { inputVal = it },
                    onSend = { sentPrompt = it },
                    onMicClick = {},
                    onExpandChat = {},
                    onOpenTraining = { trainOpened = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("/brief").assertIsDisplayed()
        composeRule.onNodeWithText("/brief").performClick()
        composeRule.waitForIdle()
        assertEquals("/brief", sentPrompt)

        composeRule.onNodeWithText("Train").performClick()
        composeRule.waitForIdle()
        assertTrue(trainOpened)
    }

    @Test
    fun trainingStudioAddsRuleStarterPackAndContactAlias() {
        val addedRules = mutableListOf<Triple<TrainingCategory, String, Boolean>>()
        val savedAliases = mutableListOf<Triple<String, String, String>>()
        val contacts = listOf(sampleContact("Ramesh", "Sharma", "+919811112222"))

        composeRule.setContent {
            RelayTheme {
                JarvisTrainingStudioSheetContent(
                    rules = emptyList(),
                    aliases = emptyList(),
                    contacts = contacts,
                    onAddRule = { cat, instr, live -> addedRules.add(Triple(cat, instr, live)) },
                    onToggleRule = { _, _ -> },
                    onToggleRuleLiveCalls = { _, _ -> },
                    onDeleteRule = {},
                    onUpsertAlias = { a, name, num -> savedAliases.add(Triple(a, name, num)) },
                    onDeleteAlias = {},
                    onTestPrompt = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Add Starter Pack").performClick()
        composeRule.waitForIdle()
        assertEquals(3, addedRules.size)

        composeRule.onNodeWithText("Nicknames (0)").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nickname (e.g. Papa, Boss)").performTextInput("Papa")
        composeRule.onNodeWithText("Ramesh Sharma").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save Nickname Mapping").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(Triple("Papa", "Ramesh Sharma", "+919811112222")), savedAliases)
    }

    @Test
    fun teachFeedbackDialogSavesCorrectionAndLiveCallsFlag() {
        var saved: Pair<String, Boolean>? = null
        composeRule.setContent {
            RelayTheme {
                JarvisTeachFeedbackContent(
                    message = JarvisChatMessage(id = 7L, isUser = false, text = "Long answer text"),
                    onDismiss = {},
                    onSaveCorrection = { note, live -> saved = note to live },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("How should Jarvis handle this?").performTextInput("Keep replies 1 line")
        composeRule.onNodeWithText("Save Correction").performClick()
        composeRule.waitForIdle()
        assertEquals("Keep replies 1 line" to false, saved)
    }

    @Test
    fun jarvisFloatingDockMorphsBetweenFloatingPillAndWideInfoHeroButton() {
        var onJarvisTab by mutableStateOf(false)
        var clicks = 0

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.main.JarvisFloatingDock(
                    assistantName = "Jarvis",
                    activeMode = AssistantMode.BUSY,
                    isOnJarvisTab = onJarvisTab,
                    voiceName = "Charon",
                    attentionCount = 2,
                    pendingSchedulesCount = 1,
                    onSelfCallClick = { clicks++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Jarvis").assertIsDisplayed()
        composeRule.onNodeWithText("Talk & Chat with Jarvis").assertDoesNotExist()

        onJarvisTab = true
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(650)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Talk & Chat with Jarvis").assertIsDisplayed()
        composeRule.onNodeWithText("Busy • 2 urgent • Charon voice & chat").assertIsDisplayed()
        composeRule.onNodeWithText("Self Call (AI)").assertIsDisplayed().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun modeScheduleSheetSupportsCustomTimerAndFutureSchedule() {
        var activated: Triple<AssistantMode, Int?, AssistantMode>? = null
        var cancelledId: Long? = null
        val upcoming = com.callpilot.phone.ai.ScheduledModeRule(
            id = 42L,
            mode = AssistantMode.SLEEPING,
            startsAtMs = System.currentTimeMillis() + 3_600_000L,
            endsAtMs = System.currentTimeMillis() + 32_400_000L,
            revertTo = AssistantMode.OFF,
        )

        composeRule.setContent {
            RelayTheme {
                com.callpilot.phone.ui.main.ModeScheduleSheetContent(
                    initialMode = AssistantMode.EXAM,
                    activeRevertTo = AssistantMode.OFF,
                    scheduledModes = listOf(upcoming),
                    onActivateNow = { m, mins, rev -> activated = Triple(m, mins, rev) },
                    onScheduleLater = { _, _, _, _ -> },
                    onCancelScheduled = { cancelledId = it },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Mode Timer & Schedule").assertIsDisplayed()
        composeRule.onNodeWithText("4 hours").performClick()
        composeRule.onNodeWithText("Busy mode").performClick()
        composeRule.onNodeWithText("Set Exam for 4 hours").performClick()
        assertEquals(Triple(AssistantMode.EXAM, 240, AssistantMode.BUSY), activated)

        composeRule.onNodeWithText("Upcoming Scheduled Modes (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Cancel scheduled mode").performClick()
        assertEquals(42L, cancelledId)
    }

    @Test
    fun fullChatNewChatRequiresConfirmationBeforeClearing() {
        var clearedCount = 0
        val msgs = listOf(
            JarvisChatMessage(id = 1L, isUser = true, text = "Brief me"),
            JarvisChatMessage(id = 2L, isUser = false, text = "No urgent missed calls, Sir."),
        )
        composeRule.setContent {
            RelayTheme {
                JarvisFullChatSheetContent(
                    assistantName = "Jarvis",
                    ownerName = "Aarav",
                    activeMode = AssistantMode.BUSY,
                    messages = msgs,
                    inputText = "",
                    isBusy = false,
                    isListening = false,
                    voiceNotice = null,
                    onInputChange = {},
                    onSend = {},
                    onMicClick = {},
                    onClearChat = { clearedCount++ },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("New chat").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Start a new chat?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(0, clearedCount)

        composeRule.onNodeWithText("New chat").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Clear chat").performClick()
        composeRule.waitForIdle()
        assertEquals(1, clearedCount)
    }
}
