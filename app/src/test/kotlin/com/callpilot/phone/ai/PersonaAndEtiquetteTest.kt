package com.callpilot.phone.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ui.main.AssistantMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersonaAndEtiquetteTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        clearStores()
        AiSettingsStore.ensureLoaded(app)
        AiVaultStore.ensureLoaded(app)
    }

    @After
    fun tearDown() {
        clearStores()
    }

    private fun clearStores() {
        app.getSharedPreferences("phonexa_ai_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        AiVaultStore.resetForTest(app)
    }

    @Test
    fun resolveEffectiveCallProfileFollowsContactThenGroupThenUnknownThenGlobalHierarchy() {
        val exec = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "Executive",
            ownerStylePrompt = "Formal and crisp for {owner}.",
            defaultLanguage = GroupLanguage.ENGLISH,
            voiceName = "Fenrir",
            activateNow = false,
            toneTags = listOf("Formal", "Crisp"),
            replyLength = ReplyLength.ULTRA_BRIEF,
        )
        val warm = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "WarmBuddy",
            ownerStylePrompt = "Warm Hindi friend for {owner}.",
            defaultLanguage = GroupLanguage.HINDI,
            voiceName = "Puck",
            activateNow = false,
            toneTags = listOf("Warm"),
        )
        AiVaultStore.upsertCallerGroup(
            context = app,
            name = "Work",
            defaultLanguage = GroupLanguage.ENGLISH,
            tonePrompt = "Professional business tone",
            assignedPersonaId = exec.id,
        )
        AiVaultStore.addMembersToGroup(
            context = app,
            groupName = "Work",
            members = listOf("Rohan Client" to "+919811112222"),
        )

        // 1. Unknown unsaved caller resolves built-in Unknown group
        val unknownResolved = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = null,
            callerNumber = "+919899998888",
            isSavedContact = false,
        )
        assertNotNull(unknownResolved.callerGroup)
        assertTrue(unknownResolved.callerGroup!!.isBuiltInUnknown)
        assertEquals(AiVaultStore.DEFAULT_JARVIS_PERSONA.id, unknownResolved.persona.id)

        // 2. Saved contact in Work group inherits Work's Executive persona over global Jarvis
        val groupResolved = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Rohan Client",
            callerNumber = "+919811112222",
            isSavedContact = true,
        )
        assertEquals(exec.id, groupResolved.persona.id)
        assertTrue(groupResolved.sourceLabel.contains("Inherited: Work"))

        // 3. Per-contact override overrides Work group & Global
        AiVaultStore.upsertContactOverride(
            context = app,
            contactName = "Rohan Client",
            phoneNumber = "+919811112222",
            assignedPersonaId = warm.id,
            tonePrompt = "Always address playfully",
        )
        val contactResolved = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Rohan Client",
            callerNumber = "+919811112222",
            isSavedContact = true,
        )
        assertEquals(warm.id, contactResolved.persona.id)
        assertTrue(contactResolved.sourceLabel.startsWith("Custom:"))

        // 4. Clearing override reverts cleanly back to Work group's Executive persona
        assertTrue(AiVaultStore.clearContactOverride(app, "Rohan Client", "+919811112222"))
        val revertedResolved = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Rohan Client",
            callerNumber = "+919811112222",
            isSavedContact = true,
        )
        assertEquals(exec.id, revertedResolved.persona.id)
    }

    @Test
    fun buildSystemPromptInterpolatesOwnerEnforcesJustTalkManAndEmergencyPivot() {
        val snap = AiSettingsSnapshot(
            assistantName = "Jarvis",
            ownerName = "Aarav Mehta",
            customInstructions = "",
        )
        val custom = AiPersonaProfile(
            id = "human_pro",
            name = "Human Pro",
            ownerStylePrompt = "Speak cleanly on behalf of {owner}.",
            callerStylePrompt = "Warm concise colleague helping {owner}.",
            defaultLanguage = GroupLanguage.ADAPTIVE,
            addressOwnerAs = "Boss",
            voiceName = "Charon",
            toneTags = listOf("Formal", "Respectful"),
            replyLength = ReplyLength.ULTRA_BRIEF,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
            customCallerPersonaEnabled = true,
            customGreeting = "Hey there, {owner} asked me to pick up quickly.",
            catchphrases = listOf("Consider it noted"),
            avoidRules = listOf("Never use dude"),
        )
        val prompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.BUSY,
            callerName = "Dr. Sharma",
            callerNumber = "+919811223344",
            outboundObjective = null,
            activePersona = custom,
            inferredRegisterHint = "Respectful English or polite Aap/Ji",
            priorSummaries = listOf("Yesterday: Discovered lab report ready by 5 PM"),
        )

        assertFalse("Must never contain hardcoded Hafiz", prompt.contains("Hafiz"))
        assertTrue(prompt.contains("Aarav"))
        assertTrue(prompt.contains("JUST TALK, MAN") || prompt.contains("NEVER interrogate"))
        assertTrue(prompt.contains("Mid-Call Emergency Pivot"))
        assertTrue(prompt.contains("end_call"))
        assertTrue(prompt.contains("honestly confirm you are an AI"))
        assertTrue(prompt.contains("1 ultra-crisp sentence"))
        assertTrue(prompt.contains("Consider it noted"))
        assertTrue(prompt.contains("Never use dude"))
        assertTrue(prompt.contains("# Relationship Continuity (Verified Saved Contact Only)"))
        assertTrue(prompt.contains("Discovered lab report ready by 5 PM"))
    }

    @Test
    fun socialRegisterCuesAndIsolatedRelationshipContinuityDoNotLeakAcrossContacts() {
        val momCue = AiVaultStore.inferSocialRegisterCue("Mom", hasExplicitOverride = false)
        assertNotNull(momCue)
        assertTrue(momCue!!.contains("Aap") || momCue.contains("elder"))

        val profCue = AiVaultStore.inferSocialRegisterCue("Prof. Kulkarni", hasExplicitOverride = false)
        assertNotNull(profCue)
        assertTrue(profCue!!.contains("Professor") || profCue.contains("formal"))

        assertNull(AiVaultStore.inferSocialRegisterCue("Mom", hasExplicitOverride = true))

        AiVaultStore.addCallRecord(
            context = app,
            record = AiCallRecord(
                id = 0L,
                callerName = "Aman Friend",
                phoneNumber = "+919700001111",
                direction = "incoming",
                startedAtMs = System.currentTimeMillis() - 60_000L,
                durationSec = 42,
                modeLabel = "Busy",
                shortSummary = "Aman asked to borrow discrete math notes",
            ),
        )

        val amanProfile = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Aman Friend",
            callerNumber = "+919700001111",
            isSavedContact = true,
        )
        assertEquals(1, amanProfile.priorSummaries.size)
        assertTrue(amanProfile.priorSummaries[0].contains("discrete math notes"))

        val otherProfile = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Priya Boss",
            callerNumber = "+919700009999",
            isSavedContact = true,
        )
        assertTrue("Contact continuity must never leak to another contact", otherProfile.priorSummaries.isEmpty())

        val unsavedProfile = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = null,
            callerNumber = "+919700001111",
            isSavedContact = false,
        )
        assertTrue("Unsaved caller must not receive saved continuity summaries", unsavedProfile.priorSummaries.isEmpty())
    }

    @Test
    fun sanitizedJsonExportImportStripsPiiAndRejectsMalformedJson() {
        val persona = AiPersonaProfile(
            id = "p1",
            name = "Executive Secretary",
            ownerStylePrompt = "Speak cleanly for Aarav and coordinate meetings.",
            callerStylePrompt = "Polite caller style for Aarav.",
            defaultLanguage = GroupLanguage.ENGLISH,
            addressOwnerAs = "Sir",
            voiceName = "Charon",
            toneTags = listOf("Formal"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.ADAPTIVE,
        )
        val pJson = AiVaultStore.exportPersonaPresetJson(persona, ownerNameToStrip = "Aarav")
        assertFalse(pJson.contains("Aarav"))
        assertTrue(pJson.contains("{owner}"))
        val importedPersona = AiVaultStore.importPersonaPresetJson(app, pJson, activateNow = false)
        assertNotNull(importedPersona)
        assertEquals("Executive Secretary", importedPersona!!.name)

        val group = AiCallerGroup(
            id = 10L,
            name = "Clients",
            defaultLanguage = GroupLanguage.ENGLISH,
            tonePrompt = "Handle Aarav's enterprise clients crisply",
            handoffPriority = "high",
            memberNames = listOf("Secret VIP"),
            memberPhones = listOf("+919999988888"),
        )
        val gJson = AiVaultStore.exportGroupPresetJson(group, ownerNameToStrip = "Aarav")
        assertFalse(gJson.contains("Secret VIP"))
        assertFalse(gJson.contains("9999988888"))
        assertFalse(gJson.contains("Aarav"))
        val importedGroup = AiVaultStore.importGroupPresetJson(app, gJson)
        assertNotNull(importedGroup)
        assertEquals("Clients", importedGroup!!.name)
        assertTrue(importedGroup.memberPhones.isEmpty())

        assertNull(AiVaultStore.importPersonaPresetJson(app, "{not valid json"))
        assertNull(AiVaultStore.importGroupPresetJson(app, "{}"))
    }

    @Test
    fun commandParserParsesContactPersonaExtendedGroupAndOfflineGenerator() {
        val nowMs = 1_760_000_000_000L
        val rawJson = """
            {
              "reply": "Applied Executive persona for Prof. Sharma.",
              "actions": [
                {
                  "type": "SET_CONTACT_PERSONA",
                  "targetContactName": "Prof. Sharma",
                  "targetPhoneNumber": "+919811122233",
                  "personaName": "Executive",
                  "defaultLanguage": "ENGLISH",
                  "toneTags": ["Formal", "Respectful"],
                  "replyLength": "ULTRA_BRIEF",
                  "aiDisclosure": "ADAPTIVE"
                },
                {
                  "type": "CONFIGURE_GROUP",
                  "groupName": "Unknown",
                  "assignedPersonaName": "Jarvis",
                  "defaultLanguage": "ADAPTIVE",
                  "tonePrompt": "Neutral friendly gatekeeper",
                  "avoidRules": ["Never ask for password"]
                },
                {
                  "type": "CLEAR_CONTACT_PERSONA",
                  "targetContactName": "Rahul"
                }
              ]
            }
        """.trimIndent()
        val parsed = AiCommandAndSummaryClient.parseCommandJson(rawJson, nowMs)
        assertNotNull(parsed)
        assertEquals(3, parsed!!.actions.size)
        val setAction = parsed.actions[0] as AiCommandAndSummaryClient.ParsedAction.SetContactPersona
        assertEquals("Prof. Sharma", setAction.contactName)
        assertEquals("Executive", setAction.personaName)
        assertEquals(ReplyLength.ULTRA_BRIEF, setAction.replyLength)

        val cfgGroup = parsed.actions[1] as AiCommandAndSummaryClient.ParsedAction.ConfigureGroup
        assertEquals("Unknown", cfgGroup.groupName)
        assertEquals("Jarvis", cfgGroup.assignedPersonaName)
        assertEquals(listOf("Never ask for password"), cfgGroup.avoidRules)

        val clearAction = parsed.actions[2] as AiCommandAndSummaryClient.ParsedAction.ClearContactPersona
        assertEquals("Rahul", clearAction.contactName)

        val offline = AiCommandAndSummaryClient.buildOfflineFallbackPersonaDraft(
            "Formal Hindi Aap professor secretary never say AI",
        )
        assertEquals(GroupLanguage.HINDI, offline.defaultLanguage)
        assertEquals(ReplyLength.ULTRA_BRIEF, offline.replyLength)
        assertEquals(AiDisclosureMode.SUBTLE_ASSISTANT, offline.aiDisclosure)
        assertTrue(offline.toneTags.contains("Formal"))
        assertFalse(offline.usedAi)
    }

    @Test
    fun contactScreenFirstOverridesGroupRingDirectlyAndWidgetShowsNormalRemindersAndFailedSchedules() {
        AiVaultStore.upsertCallerGroup(
            context = app,
            name = "Family",
            modePolicies = mapOf(AssistantMode.BUSY to GroupCallAction.RING_DIRECTLY),
        )
        AiVaultStore.addMembersToGroup(
            context = app,
            groupName = "Family",
            members = listOf("Cousin Aman" to "+919822223333"),
        )
        AiVaultStore.upsertContactOverride(
            context = app,
            contactName = "Cousin Aman",
            phoneNumber = "+919822223333",
            modePolicies = mapOf(AssistantMode.BUSY to GroupCallAction.SCREEN_FIRST),
        )
        val profile = AiVaultStore.resolveEffectiveCallProfile(
            context = app,
            callerName = "Cousin Aman",
            callerNumber = "+919822223333",
            isSavedContact = true,
        )
        val contactPolicy = profile.contactOverride?.modePolicies?.get(AssistantMode.BUSY)
        assertEquals(GroupCallAction.SCREEN_FIRST, contactPolicy)
        assertTrue(AiVaultStore.shouldBypassAutoAnswerForGroup(profile.callerGroup, AssistantMode.BUSY))

        val failedSched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Bank Support",
            phoneNumber = "+919800001234",
            objective = "Check card dispatch",
            scheduledAtMs = System.currentTimeMillis() - 60_000L,
        )
        AiVaultStore.updateScheduledCallStatus(app, failedSched.id, ScheduledCallStatus.FAILED, "Missed")
        AiSettingsStore.clearNotes(app)
        val reminder = AiSettingsStore.addNote(
            context = app,
            kind = "reminder",
            title = "Pay electricity bill",
            detail = "Due tomorrow evening",
            urgency = "normal",
            callbackRequested = false,
        )
        try {
            val lines = com.callpilot.phone.widgets.ActionInboxWidgetProvider.buildInboxLines(app)
            assertTrue(lines.any { it.title.contains("Needs Retry") && it.title.contains("Bank Support") })
            assertTrue(lines.any { it.title.contains("Reminder") && it.title.contains("Pay electricity bill") })
        } finally {
            AiVaultStore.deleteScheduledCall(app, failedSched.id)
            AiSettingsStore.deleteNote(app, reminder.id)
        }
    }

    @Test
    fun switchPersonaDoesNotHijackCustomPersonaContainingDefaultAndRemoveGroupSafe() {
        val custom = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "Custom Default Lite",
            ownerStylePrompt = "Crisp executive helper",
            callerStylePrompt = "Short clear answers",
            activateNow = false,
        )
        try {
            val activatedCustom = AiCommandAndSummaryClient.resolveSwitchPersonaTarget(app, "Custom Default Lite")
            assertNotNull(activatedCustom)
            assertEquals(custom.id, activatedCustom?.id)
            assertEquals("Custom Default Lite", AiVaultStore.getActivePersona(app).name)

            val resetDefault = AiCommandAndSummaryClient.resolveSwitchPersonaTarget(app, "Default Jarvis")
            assertNotNull(resetDefault)
            assertEquals("Jarvis", resetDefault?.name)

            val removedWithoutPerm = com.callpilot.phone.helpers.ContactCategoryHelper.removeContactsFromGroup(
                context = app,
                contactIds = listOf(101L),
                groupTitle = "Family",
            )
            assertEquals(0, removedWithoutPerm)
        } finally {
            AiVaultStore.deletePersona(app, custom.id)
            AiVaultStore.resetToDefaultPersona(app)
        }
    }
}
