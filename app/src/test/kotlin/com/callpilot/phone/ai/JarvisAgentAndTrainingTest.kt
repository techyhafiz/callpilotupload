package com.callpilot.phone.ai

import android.app.Application
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.extensions.config
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.main.AssistantMode
import kotlinx.coroutines.runBlocking
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JarvisAgentAndTrainingTest {

    private lateinit var app: Application

    private fun testContact(
        id: Int,
        firstName: String,
        surname: String,
        phone: String,
    ): Contact = Contact(
        id = id,
        prefix = "",
        firstName = firstName,
        middleName = "",
        surname = surname,
        suffix = "",
        nickname = "",
        photoUri = "",
        phoneNumbers = arrayListOf(PhoneNumber(phone, Phone.TYPE_MOBILE, "", phone, true)),
        emails = ArrayList(),
        addresses = ArrayList(),
        events = ArrayList(),
        source = "",
        starred = 0,
        contactId = id,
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

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AiVaultStore.resetForTest(app)
        AiSettingsStore.updateApiKeys(app, geminiKey = "", groqKey = "")
    }

    @After
    fun tearDown() {
        AiVaultStore.resetForTest(app)
    }

    @Test
    fun trainingRulesAndAliasesPersistAndInjectIntoLiveCallPrompt() {
        val styleRule = AiVaultStore.addTrainingRule(
            context = app,
            category = TrainingCategory.STYLE_PREFERENCE,
            instruction = "Keep all spoken answers ultra concise under 15 words.",
        )
        val faqRule = AiVaultStore.addTrainingRule(
            context = app,
            category = TrainingCategory.CALLER_FAQ,
            instruction = "My parcel drop-off code is Main Gate Desk.",
        )
        val chatOnlyRule = AiVaultStore.addTrainingRule(
            context = app,
            category = TrainingCategory.CHAT_CORRECTION,
            instruction = "Do not greet with long explanations in text chat.",
        )
        assertTrue(styleRule.appliesToLiveCalls)
        assertTrue(faqRule.appliesToLiveCalls)
        assertFalse(chatOnlyRule.appliesToLiveCalls)

        val alias = AiVaultStore.upsertContactAlias(
            context = app,
            alias = "Papa",
            contactName = "Ramesh Sharma",
            phoneNumber = "+919811112222",
        )
        AiVaultStore.toggleTrainingRule(app, styleRule.id, enabled = false)
        AiVaultStore.reloadForTest(app)

        val loadedRules = AiVaultStore.trainingRules.value
        assertEquals(3, loadedRules.size)
        assertFalse(loadedRules.first { it.id == styleRule.id }.enabled)
        assertEquals("Ramesh Sharma", AiVaultStore.findContactAlias("Papa")?.contactName)
        assertEquals(alias.phoneNumber, AiVaultStore.findContactAlias("papa")?.phoneNumber)

        val livePrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = AiSettingsStore.ensureLoaded(app),
            modePreset = AssistantMode.BUSY,
            callerName = "Delivery",
            callerNumber = "+919900001111",
            outboundObjective = null,
            trainingRules = AiVaultStore.activeTrainingRulesForLiveCalls(app),
        )
        assertTrue(livePrompt.contains("My parcel drop-off code is Main Gate Desk."))
        assertFalse(livePrompt.contains("Do not greet with long explanations in text chat."))
        assertFalse(livePrompt.contains("Keep all spoken answers ultra concise"))
    }

    @Test
    fun messageFeedbackAndRichCardsPersistAcrossVaultReload() {
        val confirmCard = JarvisAgentTools.buildConfirmationCard(
            cardId = "gate_call_1",
            title = "Dial Ramesh?",
            subtitle = "Direct call to +919811112222",
            actionKey = "PLACE_CALL",
            payload = "+919811112222",
            extra = "Ramesh",
        )
        val msg = AiVaultStore.appendChatMessage(
            context = app,
            isUser = false,
            text = "Ready to dial Ramesh.",
            actionBadges = listOf("Gate Ready"),
            richCards = listOf(confirmCard),
            toolTrace = listOf("Resolved nickname 'Papa'"),
            replyToPrompt = "Call Papa",
        )

        val autoRule = AiVaultStore.setChatMessageFeedback(
            context = app,
            messageId = msg.id,
            vote = FeedbackVote.DOWN,
            correctionNote = "Ask whether to use AI call or direct call for Papa.",
        )
        AiVaultStore.markChatCardResolved(app, msg.id, "gate_call_1", "CONFIRMED")
        AiVaultStore.reloadForTest(app)

        assertNotNull(autoRule)
        assertEquals(TrainingCategory.CHAT_CORRECTION, autoRule?.category)
        val loadedMsg = AiVaultStore.chatMessages.value.first { it.id == msg.id }
        assertEquals(FeedbackVote.DOWN, loadedMsg.feedbackVote)
        assertEquals("Ask whether to use AI call or direct call for Papa.", loadedMsg.feedbackNote)
        assertEquals("Call Papa", loadedMsg.replyToPrompt)
        assertEquals(listOf("Resolved nickname 'Papa'"), loadedMsg.toolTrace)
        assertEquals("CONFIRMED", loadedMsg.richCards.first().resolvedState)
        assertTrue(
            AiVaultStore.trainingRules.value.any {
                it.instruction == "Ask whether to use AI call or direct call for Papa."
            },
        )
    }

    @Test
    fun parseCommandJsonParsesAllAgenticPhoneAndTrainingActions() {
        val raw = """
            {
              "reply": "Checking your recent missed calls first, Sir.",
              "needsToolResult": true,
              "actions": [
                {"type": "QUERY_CALL_LOGS", "filter": "missed", "limit": 5},
                {"type": "READ_CALL_TRANSCRIPT", "query": "Mom"},
                {"type": "GET_BRIEFING", "period": "today"},
                {"type": "LIST_RULES_AND_STATE"},
                {"type": "PLACE_CALL", "recipientName": "Papa", "confirmed": false},
                {"type": "LAUNCH_AI_CALL", "recipientName": "Mom", "objective": "Confirm dinner", "confirmed": true},
                {"type": "DRAFT_MESSAGE", "channel": "WHATSAPP", "recipientName": "Aman", "body": "On my way"},
                {"type": "BLOCK_NUMBER", "phoneNumber": "+911409998888", "confirmed": false},
                {"type": "UNBLOCK_NUMBER", "phoneNumber": "+911409998888"},
                {"type": "TOGGLE_SCREENING", "setting": "BLOCK_140", "enabled": true},
                {"type": "DISMISS_ATTENTION", "recordId": 42},
                {"type": "COMPLETE_NOTE", "noteId": 19},
                {"type": "SET_SPEED_DIAL", "slot": 2, "recipientName": "Mom"},
                {"type": "STAR_CONTACT", "recipientName": "Mom", "starred": true},
                {"type": "TEACH_TRAINING_RULE", "category": "CALLER_FAQ", "instruction": "Desk is Room 304", "appliesToLiveCalls": true},
                {"type": "SAVE_CONTACT_ALIAS", "alias": "Papa", "targetContactName": "Ramesh Sharma"},
                {"type": "ADD_DICTIONARY_WORD", "word": "Bankhele"},
                {"type": "DELETE_PERSONA", "personaName": "Pirate", "confirmed": false}
              ]
            }
        """.trimIndent()

        val parsed = AiCommandAndSummaryClient.parseCommandJson(raw, 1_764_320_000_000L)
        assertNotNull(parsed)
        assertTrue(parsed!!.needsToolResult)
        assertEquals(18, parsed.actions.size)
        assertEquals("missed", (parsed.actions[0] as AiCommandAndSummaryClient.ParsedAction.QueryCallLogs).filter)
        assertEquals("Mom", (parsed.actions[1] as AiCommandAndSummaryClient.ParsedAction.ReadCallTranscript).query)
        assertEquals("today", (parsed.actions[2] as AiCommandAndSummaryClient.ParsedAction.GetBriefing).period)
        assertTrue(parsed.actions[3] is AiCommandAndSummaryClient.ParsedAction.ListRulesAndState)
        assertFalse((parsed.actions[4] as AiCommandAndSummaryClient.ParsedAction.PlaceCall).confirmed)
        assertTrue((parsed.actions[5] as AiCommandAndSummaryClient.ParsedAction.LaunchAiCall).confirmed)
        assertEquals("WHATSAPP", (parsed.actions[6] as AiCommandAndSummaryClient.ParsedAction.DraftMessage).channel)
        assertFalse((parsed.actions[7] as AiCommandAndSummaryClient.ParsedAction.BlockNumber).confirmed)
        assertEquals("+911409998888", (parsed.actions[8] as AiCommandAndSummaryClient.ParsedAction.UnblockNumber).phoneNumber)
        assertEquals("BLOCK_140", (parsed.actions[9] as AiCommandAndSummaryClient.ParsedAction.ToggleScreening).setting)
        assertEquals(42L, (parsed.actions[10] as AiCommandAndSummaryClient.ParsedAction.DismissAttention).recordId)
        assertEquals(19L, (parsed.actions[11] as AiCommandAndSummaryClient.ParsedAction.CompleteNote).noteId)
        assertEquals(2, (parsed.actions[12] as AiCommandAndSummaryClient.ParsedAction.SetSpeedDial).slot)
        assertTrue((parsed.actions[13] as AiCommandAndSummaryClient.ParsedAction.StarContact).starred)
        assertEquals(
            TrainingCategory.CALLER_FAQ,
            (parsed.actions[14] as AiCommandAndSummaryClient.ParsedAction.TeachTrainingRule).category,
        )
        assertEquals("Papa", (parsed.actions[15] as AiCommandAndSummaryClient.ParsedAction.SaveContactAlias).alias)
        assertEquals("Bankhele", (parsed.actions[16] as AiCommandAndSummaryClient.ParsedAction.AddDictionaryWord).word)
        assertFalse((parsed.actions[17] as AiCommandAndSummaryClient.ParsedAction.DeletePersona).confirmed)
    }

    @Test
    fun offlineAndSlashEngineExecutesBriefingMissedCallsTrainingAliasesAndSafetyGates() = runBlocking {
        val contacts = listOf(
            testContact(10, "Ramesh", "Sharma", "+919811112222"),
            testContact(11, "Aman", "College", "+919833334444"),
        )
        val now = System.currentTimeMillis()
        val recentCalls = listOf(
            RecentCall(
                id = 1,
                phoneNumber = "+919833334444",
                name = "Aman College",
                photoUri = "",
                startTS = now - 60_000L,
                duration = 0,
                type = Calls.MISSED_TYPE,
                simID = 1,
                simColor = 0,
                specificNumber = "",
                specificType = "",
                isUnknownNumber = false,
            ),
            RecentCall(
                id = 2,
                phoneNumber = "+919811112222",
                name = "Ramesh Sharma",
                photoUri = "",
                startTS = now - 120_000L,
                duration = 48,
                type = Calls.INCOMING_TYPE,
                simID = 1,
                simColor = 0,
                specificNumber = "",
                specificType = "",
                isUnknownNumber = false,
            ),
        )

        // 1. Natural language nickname alias teaching
        val aliasRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "When I say Papa I mean Ramesh Sharma",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(aliasRes.ok)
        assertTrue(aliasRes.actionBadges.any { it.contains("Papa") })
        assertEquals("+919811112222", AiVaultStore.findContactAlias("Papa")?.phoneNumber)

        // 2. Offline /brief returns executive briefing card
        val briefRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/brief",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(briefRes.ok)
        assertEquals(JarvisRichCardKind.BRIEFING_SUMMARY, briefRes.richCards.firstOrNull()?.kind)

        // 3. Offline natural language "show missed calls" returns CALL_LOG_LIST card with Aman College
        val missedRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "show missed calls",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(missedRes.ok)
        val missedCard = missedRes.richCards.firstOrNull()
        assertEquals(JarvisRichCardKind.CALL_LOG_LIST, missedCard?.kind)
        assertEquals("Aman College", missedCard?.rows?.firstOrNull()?.title)

        // 4. Calling by alias "/call Papa" enforces CONFIRMATION_GATE instead of auto-dialing
        val callGateRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/call Papa",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(callGateRes.ok)
        val gateCard = callGateRes.richCards.firstOrNull()
        assertEquals(JarvisRichCardKind.CONFIRMATION_GATE, gateCard?.kind)
        assertTrue(gateCard?.subtitle?.contains("+919811112222") == true)

        // 5. WhatsApp draft "/wa Papa Reaching soon" creates DRAFT_MESSAGE card
        val waRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/wa Papa Reaching in 10 mins",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(waRes.ok)
        assertEquals(JarvisRichCardKind.DRAFT_MESSAGE, waRes.richCards.firstOrNull()?.kind)
        assertEquals("WHATSAPP", waRes.richCards.firstOrNull()?.badge)

        // 6. Shield & training slash commands apply directly
        val shieldRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/shield 140 on",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(shieldRes.ok)
        assertTrue(app.config.block140Telemarketers)

        val trainRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/train Always keep responses crisp",
            contacts = contacts,
            recentCalls = recentCalls,
        )
        assertTrue(trainRes.ok)
        assertTrue(AiVaultStore.trainingRules.value.any { it.instruction == "Always keep responses crisp" })
    }

    @Test
    fun timedPartyCallerRuleForNextTwoHoursEnforcesExactTwoHourExpiryAndModeScheduleTransitions() = runBlocking {
        AiVaultStore.resetForTest(app)
        ModeScheduleManager.resetForTest(app)
        val beforeMs = System.currentTimeMillis()

        // 1. Natural speech: "if anyone calls me for next 2 hours tell them i'm at party"
        val memRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "if anyone calls me for next 2 hours tell them i'm at party",
        )
        assertTrue(memRes.ok)
        val rule = AiVaultStore.memories.value.lastOrNull()
        assertNotNull(rule)
        assertEquals(MemoryScope.GENERAL_CALLERS, rule!!.scope)
        assertTrue(rule.instruction.contains("party", ignoreCase = true))
        val exp = rule.expiresAtMs
        assertNotNull(exp)
        val expectedMin = beforeMs + 115 * 60_000L
        val expectedMax = System.currentTimeMillis() + 125 * 60_000L
        assertTrue("Expected ~2h expiry but got $exp", exp!! in expectedMin..expectedMax)

        // Applies to unknown or saved callers within 2 hours, auto-expires after 2 hours
        val activeNow = AiVaultStore.filterMemoriesForCall(
            memories = AiVaultStore.memories.value,
            verifiedCallerName = null,
            verifiedCallerNumber = "+919999999999",
            isSavedContact = false,
            isSelfCall = false,
            nowEpochMs = beforeMs + 60_000L,
        )
        assertTrue(activeNow.any { it.id == rule.id })
        val afterExpiry = AiVaultStore.filterMemoriesForCall(
            memories = AiVaultStore.memories.value,
            verifiedCallerName = null,
            verifiedCallerNumber = "+919999999999",
            isSavedContact = false,
            isSelfCall = false,
            nowEpochMs = exp + 60_000L,
        )
        assertTrue(afterExpiry.isEmpty())

        // 2. Offline slash command `/mode exam 2h` sets timed Exam mode reverting to Off
        val slashModeRes = AiCommandAndSummaryClient.sendJarvisChatMessage(
            context = app,
            userInput = "/mode exam 2h",
        )
        assertTrue(slashModeRes.ok)
        assertEquals(AssistantMode.EXAM, ModeScheduleManager.state.value.activeMode)
        val modeExp = ModeScheduleManager.state.value.activeExpiresAtMs
        assertTrue(modeExp > System.currentTimeMillis() + 110 * 60_000L)

        // Halfway through -> still EXAM; after end -> reverts to OFF
        assertEquals(
            AssistantMode.EXAM,
            ModeScheduleManager.resolveAndSyncCurrentMode(app, nowMs = modeExp - 60_000L, scheduleAlarms = false),
        )
        assertEquals(
            AssistantMode.OFF,
            ModeScheduleManager.resolveAndSyncCurrentMode(app, nowMs = modeExp + 5_000L, scheduleAlarms = false),
        )

        // 3. Future scheduled mode transitions cleanly from start -> end -> revertTo
        val baseNow = 1_800_000_000_000L
        ModeScheduleManager.scheduleFutureMode(
            context = app,
            mode = AssistantMode.SLEEPING,
            startsAtMs = baseNow + 30 * 60_000L,
            durationMinutes = 480,
            revertTo = AssistantMode.BUSY,
            nowMs = baseNow,
        )
        assertEquals(
            AssistantMode.OFF,
            ModeScheduleManager.resolveAndSyncCurrentMode(app, nowMs = baseNow + 10 * 60_000L, scheduleAlarms = false),
        )
        assertEquals(
            AssistantMode.SLEEPING,
            ModeScheduleManager.resolveAndSyncCurrentMode(app, nowMs = baseNow + 40 * 60_000L, scheduleAlarms = false),
        )
        assertEquals(
            AssistantMode.BUSY,
            ModeScheduleManager.resolveAndSyncCurrentMode(app, nowMs = baseNow + 520 * 60_000L, scheduleAlarms = false),
        )

        ModeScheduleManager.resetForTest(app)
        AiVaultStore.resetForTest(app)
    }
}
