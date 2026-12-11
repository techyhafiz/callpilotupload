package com.callpilot.phone.ai

import android.app.Application
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.stt.EnergyVadSegmenter
import com.callpilot.phone.ai.stt.SpeechDsp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiLiveSetupTest {

    @After
    fun tearDownSessionState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiCallSessionManager.stopCallSession(app)
        AiCallSessionManager.setTurnStateForTest(AiCallMode.IDLE, vad = null)
    }

    private fun synthTone16k(freqHz: Double, amp: Double, seconds: Double): ByteArray {
        val total = (SpeechDsp.SAMPLE_RATE * seconds).roundToInt()
        val out = ByteArray(total * 2)
        for (i in 0 until total) {
            val v = (amp * sin(2.0 * PI * freqHz * i / SpeechDsp.SAMPLE_RATE)).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort().toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    @Test
    fun buildSetupFrameConfiguresLowLatencyVadNonBlockingToolsAndOmitsThinkingConfig() {
        val client = GeminiLiveVoiceClient()
        val rootAuto = client.buildSetupFrame(resumeHandle = null, manualTurnControl = false)
        val setup = rootAuto.getJSONObject("setup")

        assertEquals("models/gemini-3.8-live", setup.getString("model"))
        assertFalse(setup.has("thinkingConfig"))
        assertFalse(setup.getJSONObject("generationConfig").has("thinkingConfig"))

        val rtInput = setup.getJSONObject("realtimeInputConfig")
        assertEquals("TURN_INCLUDES_ONLY_ACTIVITY", rtInput.getString("turnCoverage"))

        val vad = rtInput.getJSONObject("automaticActivityDetection")
        assertFalse(vad.getBoolean("disabled"))
        assertEquals("START_SENSITIVITY_HIGH", vad.getString("startOfSpeechSensitivity"))
        assertEquals(100, vad.getInt("prefixPaddingMs"))
        assertEquals("END_SENSITIVITY_HIGH", vad.getString("endOfSpeechSensitivity"))
        assertEquals(280, vad.getInt("silenceDurationMs"))

        // Manual turn control mode disables automatic server VAD cleanly for 2nd-review gating.
        val manualSetup = client.buildSetupFrame(resumeHandle = null, manualTurnControl = true)
            .getJSONObject("setup")
        assertTrue(
            manualSetup
                .getJSONObject("realtimeInputConfig")
                .getJSONObject("automaticActivityDetection")
                .getBoolean("disabled"),
        )

        val tools = setup.getJSONArray("tools")
        val declarations = tools.getJSONObject(0).getJSONArray("functionDeclarations")
        assertTrue(declarations.length() >= 5)
        for (i in 0 until declarations.length()) {
            assertEquals("NON_BLOCKING", declarations.getJSONObject(i).getString("behavior"))
        }
    }

    @Test
    fun binaryByteStringFramesDecodeSetupCompleteAudioAndTranscriptions() {
        val client = GeminiLiveVoiceClient()
        val latch = CompletableDeferred<Boolean>()
        var audioBytesLen = 0
        var firstTtfa = -1L
        var inputTxt = ""
        var outputTxt = ""
        var completed = false

        val callbacks = object : GeminiLiveVoiceClient.Callbacks {
            override fun onConnected() = Unit
            override fun onAudioOut24k(pcm24k: ByteArray) { audioBytesLen += pcm24k.size }
            override fun onFirstAudioChunk(ttfaMs: Long) { firstTtfa = ttfaMs }
            override fun onTurnComplete() { completed = true }
            override fun onInputTranscript(text: String) { inputTxt += text }
            override fun onOutputTranscript(text: String) { outputTxt += text }
            override fun onBargeInInterrupted() = Unit
            override fun onSaveCallerMessage(callerName: String, summary: String, urgency: String, callbackRequested: Boolean) = Unit
            override fun onCreateReminder(title: String, whenText: String) = Unit
            override fun onRequestHandoffToUser(reason: String) = Unit
            override fun onRequestEndCall(reason: String) = Unit
            override fun onError(message: String) = Unit
        }

        // 1. setupComplete arrives as binary ByteString frame
        client.handleIncomingBytesForTest("""{"setupComplete":{}}""".encodeUtf8(), latch, callbacks)
        assertTrue(latch.isCompleted)
        assertTrue(runBlocking { latch.await() })

        // 2. modelTurn + inputTranscription + outputTranscription + turnComplete in binary ByteString frame
        client.markUserSpeechEnded()
        val sampleB64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP)
        val msg = """
            {
              "serverContent": {
                "modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": "$sampleB64"}}]},
                "inputTranscription": {"text": "Hello"},
                "outputTranscription": {"text": "Hi there"},
                "turnComplete": true
              }
            }
        """.trimIndent().encodeUtf8()

        client.handleIncomingBytesForTest(msg, latch, callbacks)
        assertEquals(4, audioBytesLen)
        assertTrue(firstTtfa >= 0L)
        assertEquals("Hello", inputTxt)
        assertEquals("Hi there", outputTxt)
        assertTrue(completed)
    }

    @Test
    fun onTurnCompleteReportsWhetherAudioArrived() {
        val client = GeminiLiveVoiceClient()
        val latch = CompletableDeferred<Boolean>()
        val results = mutableListOf<Boolean>()
        val callbacks = object : GeminiLiveVoiceClient.Callbacks {
            override fun onConnected() = Unit
            override fun onAudioOut24k(pcm24k: ByteArray) = Unit
            override fun onTurnComplete(receivedAudio: Boolean) { results.add(receivedAudio) }
            override fun onInputTranscript(text: String) = Unit
            override fun onOutputTranscript(text: String) = Unit
            override fun onBargeInInterrupted() = Unit
            override fun onSaveCallerMessage(callerName: String, summary: String, urgency: String, callbackRequested: Boolean) = Unit
            override fun onCreateReminder(title: String, whenText: String) = Unit
            override fun onRequestHandoffToUser(reason: String) = Unit
            override fun onRequestEndCall(reason: String) = Unit
            override fun onError(message: String) = Unit
        }

        // Silent proactive-audio turnComplete -> receivedAudio=false
        val silentTurn = """{"serverContent":{"turnComplete":true}}""".encodeUtf8()
        client.handleIncomingBytesForTest(silentTurn, latch, callbacks)

        // Audio turn followed by turnComplete -> receivedAudio=true
        val sampleB64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP)
        val audioTurn = """
            {"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"$sampleB64"}}]},"turnComplete":true}}
        """.trimIndent().encodeUtf8()
        client.handleIncomingBytesForTest(audioTurn, latch, callbacks)

        assertEquals(listOf(false, true), results)
    }

    @Test
    fun aiSpeakingWatchdogAndSilentTurnRecoveryUnlockListening() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiSettingsStore.updateApiKeys(app, geminiKey = "test-gemini-key", groqKey = "")
        val vad = AiCallSessionManager.buildVadForSession(app, feedVoiceClient = true)
        AiCallSessionManager.setTurnStateForTest(AiCallMode.AI_HANDLING, vad = vad)

        // Silent turn #1 in AI_HANDLING enters retry; #2 unlocks LISTENING even if no audio arrives.
        AiCallSessionManager.onAiTurnDone(receivedAudio = false)
        assertEquals(AiCallSessionManager.TurnPhase.AI_THINKING, AiCallSessionManager.turnPhase)
        AiCallSessionManager.onAiTurnDone(receivedAudio = false)
        Thread.sleep(260L)
        assertEquals(AiCallSessionManager.TurnPhase.LISTENING, AiCallSessionManager.turnPhase)
        assertFalse(vad.isGated())

        // If onAiAudioChunkPlayed runs without onTurnComplete, AI_SPEAKING watchdog unlocks cleanly.
        AiCallSessionManager.onAiAudioChunkPlayed(ByteArray(4800)) // 100 ms audio
        assertEquals(AiCallSessionManager.TurnPhase.AI_SPEAKING, AiCallSessionManager.turnPhase)
        Thread.sleep(2_650L)
        assertEquals(AiCallSessionManager.TurnPhase.LISTENING, AiCallSessionManager.turnPhase)
        assertFalse(vad.isGated())
    }

    @Test
    fun takeOverCallFromMainThreadDoesNotThrowAndTransitionsToHandedBack() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiSettingsStore.updateApiKeys(app, geminiKey = "test-gemini-key", groqKey = "")
        assertTrue(AiCallSessionManager.armOutboundAiCall(app, "+15550101", "Alice", "Confirm time"))

        AiCallSessionManager.takeOverCall(app)

        val st = AiCallSessionManager.state.value
        assertEquals(AiCallMode.HANDED_BACK, st.mode)
        assertFalse(st.isMicMutedByAi)
        assertFalse(st.isBridgeConnected)
        assertFalse(st.handoffPending)
        assertFalse(st.isOutboundDialing)
        assertNull(st.pendingOutboundObjective)
        assertFalse(AiCallSessionManager.hasPendingAiCall())
        assertEquals(AiCallSessionManager.TurnPhase.LISTENING, AiCallSessionManager.turnPhase)
    }

    @Test
    fun armOutboundAiCallSetsDialingStateAndOnCallRemovedClearsPendingOutbound() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiSettingsStore.updateApiKeys(app, geminiKey = "test-gemini-key", groqKey = "")

        val armed = AiCallSessionManager.armOutboundAiCall(
            context = app,
            phoneNumber = "+15550199",
            recipientName = "Bob",
            objective = "Ask about delivery",
        )
        assertTrue(armed)
        val armedState = AiCallSessionManager.state.value
        assertEquals(AiCallMode.AI_HANDLING, armedState.mode)
        assertTrue(armedState.isOutboundDialing)
        assertEquals("Ask about delivery", armedState.pendingOutboundObjective)
        assertTrue(AiCallSessionManager.hasPendingAiCall())

        AiCallSessionManager.onCallRemoved(app)

        val cleared = AiCallSessionManager.state.value
        assertFalse(AiCallSessionManager.hasPendingAiCall())
        assertEquals(AiCallMode.IDLE, cleared.mode)
        assertFalse(cleared.isOutboundDialing)
        assertNull(cleared.pendingOutboundObjective)
    }

    @Test
    fun turnStateMachineLocksDuringReplyAndIgnoresInterruptNoise() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiSettingsStore.updateApiKeys(app, geminiKey = "test-gemini-key", groqKey = "")
        val vad = AiCallSessionManager.buildVadForSession(app, feedVoiceClient = true)
        AiCallSessionManager.setTurnStateForTest(AiCallMode.AI_HANDLING, vad = vad)

        val baselineSilence = ByteArray(16_000 * 2 * 300 / 1000)
        val speech = synthTone16k(freqHz = 500.0, amp = 6000.0, seconds = 0.3)
        val trailingSilence = ByteArray(16_000 * 2 * 450 / 1000)

        AiCallSessionManager.routeIncomingCallerPcm(baselineSilence, vad, feedVoiceClient = true)
        AiCallSessionManager.routeIncomingCallerPcm(speech, vad, feedVoiceClient = true)
        assertEquals(AiCallSessionManager.TurnPhase.HUMAN_SPEAKING, AiCallSessionManager.turnPhase)

        // End of human turn commits turn and gates VAD immediately.
        AiCallSessionManager.routeIncomingCallerPcm(trailingSilence, vad, feedVoiceClient = true)
        assertTrue(
            AiCallSessionManager.turnPhase == AiCallSessionManager.TurnPhase.FINALIZING_TURN ||
                AiCallSessionManager.turnPhase == AiCallSessionManager.TurnPhase.AI_THINKING,
        )
        assertTrue(vad.isGated())

        // AI begins streaming audio -> locked in AI_SPEAKING; noisy filler must NOT interrupt or reset phase.
        AiCallSessionManager.onAiAudioChunkPlayed(ByteArray(4800))
        assertEquals(AiCallSessionManager.TurnPhase.AI_SPEAKING, AiCallSessionManager.turnPhase)

        AiCallSessionManager.routeIncomingCallerPcm(speech, vad, feedVoiceClient = true)
        assertEquals(AiCallSessionManager.TurnPhase.AI_SPEAKING, AiCallSessionManager.turnPhase)
        assertFalse(AiCallSessionManager.state.value.isCallerSpeaking)

        // After AI turn completes + playback tail + 220ms guard elapses, listening unlocks cleanly.
        AiCallSessionManager.onAiTurnDone()
        Thread.sleep(500L)
        assertEquals(AiCallSessionManager.TurnPhase.LISTENING, AiCallSessionManager.turnPhase)
        assertFalse(vad.isGated())
    }

    @Test
    fun setupFrameGatesOwnerAdminToolsOnlyForSelfCall() {
        val client = GeminiLiveVoiceClient()

        val externalDecls = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = true,
            allowOwnerAdminTools = false,
        ).getJSONObject("setup")
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val externalNames = (0 until externalDecls.length()).map { externalDecls.getJSONObject(it).getString("name") }
        assertTrue("save_memory_rule" !in externalNames)
        assertTrue("schedule_ai_call" !in externalNames)

        val selfDecls = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = false,
            allowOwnerAdminTools = true,
        ).getJSONObject("setup")
            .getJSONArray("tools")
            .getJSONObject(0)
            .getJSONArray("functionDeclarations")
        val selfNames = (0 until selfDecls.length()).map { selfDecls.getJSONObject(it).getString("name") }
        assertTrue("save_memory_rule" in selfNames)
        assertTrue("schedule_ai_call" in selfNames)
    }

    @Test
    fun vaultStorePersistsMemoriesSchedulesCallRecordsAndMatchesHistory() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearAllMemories(app)
        AiVaultStore.clearAllCallRecords(app)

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
            objective = "Confirm dinner time",
            scheduledAtMs = System.currentTimeMillis() + 600_000L,
        )
        val startMs = System.currentTimeMillis()
        val rec = AiVaultStore.addCallRecord(
            context = app,
            record = AiCallRecord(
                id = 0L,
                callerName = "Ayush",
                phoneNumber = "+919876543210",
                direction = "incoming",
                startedAtMs = startMs,
                durationSec = 42,
                modeLabel = "Busy",
                shortSummary = "Ayush asked you to call back after practice.",
                needsAttention = true,
                callbackRequested = true,
                attentionReason = "Requested callback after 8 PM",
                transcript = listOf(
                    AiTranscriptEntry(1L, TranscriptSpeaker.CALLER, "Tell Harsh to call me back."),
                ),
            ),
        )

        AiVaultStore.reloadForTest(app)
        assertTrue(AiVaultStore.memories.value.any { it.id == mem.id && it.instruction.contains("football") })
        assertTrue(AiVaultStore.scheduledCalls.value.any { it.id == sched.id && it.recipientName == "Mom" })

        val matched = AiVaultStore.findMatchingCallRecord(
            records = AiVaultStore.callRecords.value,
            phoneNumber = "9876543210",
            callerName = "Ayush",
            callStartTsSec = startMs / 1000L,
        )
        assertEquals(rec.id, matched?.id)

        AiVaultStore.dismissCallAttention(app, rec.id)
        assertTrue(AiVaultStore.callRecords.value.first { it.id == rec.id }.attentionDismissed)

        AiVaultStore.deleteScheduledCall(app, sched.id)
        AiVaultStore.deleteMemory(app, mem.id)
        AiVaultStore.deleteCallRecord(app, rec.id)
    }

    @Test
    fun parseCommandJsonParsesMemoryAndScheduledCallActions() {
        val nowMs = 1_764_320_000_000L
        val json = """
            ```json
            {
              "reply": "Saved your evening rule for Ayush and scheduled a call to Mom.",
              "actions": [
                {
                  "type": "SAVE_MEMORY",
                  "instruction": "Tell him I am at football.",
                  "scope": "CONTACT_SPECIFIC",
                  "targetContactName": "Ayush",
                  "timeWindow": "EVENING",
                  "expiresToday": true
                },
                {
                  "type": "SCHEDULE_CALL",
                  "recipientName": "Mom",
                  "phoneNumber": "+919811122233",
                  "objective": "Confirm dinner plans",
                  "delayMinutes": 20
                }
              ]
            }
            ```
        """.trimIndent()
        val parsed = AiCommandAndSummaryClient.parseCommandJson(json, nowMs)
        assertTrue(parsed != null)
        assertEquals(2, parsed!!.actions.size)
        val memAction = parsed.actions[0] as AiCommandAndSummaryClient.ParsedAction.SaveMemory
        assertEquals(MemoryScope.CONTACT_SPECIFIC, memAction.scope)
        assertEquals(MemoryTimeWindow.EVENING, memAction.timeWindow)
        assertEquals("Ayush", memAction.targetContactName)
        assertTrue(memAction.expiresAtMs != null)

        val schedAction = parsed.actions[1] as AiCommandAndSummaryClient.ParsedAction.ScheduleCall
        assertEquals("Mom", schedAction.recipientName)
        assertEquals(nowMs + 20 * 60_000L, schedAction.scheduledAtMs)
    }

    @Test
    fun vaultStorePersistsJarvisChatAndInPlaceUpdates() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        AiVaultStore.clearAllMemories(app)
        AiVaultStore.scheduledCalls.value.toList().forEach { AiVaultStore.deleteScheduledCall(app, it.id) }

        val m1 = AiVaultStore.appendChatMessage(app, isUser = true, text = "Schedule call to Mom at 7 PM")
        val m2 = AiVaultStore.appendChatMessage(
            context = app,
            isUser = false,
            text = "Scheduled for 7 PM, Sir.",
            actionBadges = listOf("Scheduled • Mom"),
        )
        val mem = AiVaultStore.addMemory(
            context = app,
            instruction = "Tell Ayush I am busy",
            scope = MemoryScope.CONTACT_SPECIFIC,
            targetContactName = "Ayush",
            timeWindow = MemoryTimeWindow.EVENING,
        )
        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Dinner check",
            scheduledAtMs = 1_764_330_000_000L,
        )

        val updatedMem = AiVaultStore.updateMemory(
            context = app,
            id = mem.id,
            instruction = "Tell Ayush I am at football until 9 PM",
            timeWindow = MemoryTimeWindow.NIGHT,
        )
        val updatedSched = AiVaultStore.updateScheduledCall(
            context = app,
            id = sched.id,
            scheduledAtMs = 1_764_333_600_000L,
            objective = "Confirm dinner at 8 PM",
        )

        AiVaultStore.reloadForTest(app)
        val chat = AiVaultStore.chatMessages.value
        assertEquals(listOf(m1.id, m2.id), chat.map { it.id })
        assertEquals(listOf("Scheduled • Mom"), chat[1].actionBadges)
        assertEquals("Tell Ayush I am at football until 9 PM", updatedMem?.instruction)
        assertEquals(MemoryTimeWindow.NIGHT, AiVaultStore.memories.value.first { it.id == mem.id }.timeWindow)
        assertEquals("Confirm dinner at 8 PM", updatedSched?.objective)
        assertEquals(1_764_333_600_000L, AiVaultStore.scheduledCalls.value.first { it.id == sched.id }.scheduledAtMs)

        AiVaultStore.clearChatMessages(app)
        AiVaultStore.deleteMemory(app, mem.id)
        AiVaultStore.deleteScheduledCall(app, sched.id)
    }

    @Test
    fun jarvisChatBuildsMultiTurnContentsAndParsesFollowUpActions() {
        val history = listOf(
            JarvisChatMessage(id = 1L, isUser = false, text = "Leading model turn should be stripped"),
            JarvisChatMessage(id = 2L, isUser = true, text = "Schedule call to Mom at 7 PM"),
            JarvisChatMessage(id = 3L, isUser = false, text = "Scheduled for 7 PM, Sir."),
            JarvisChatMessage(id = 4L, isUser = false, text = "Also note: error ignored", isError = true),
            JarvisChatMessage(id = 5L, isUser = false, text = "Ready for follow-up."),
        )
        val contents = AiCommandAndSummaryClient.buildChatContentsJson(history, "Make it 8 PM instead")
        assertEquals(3, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals("model", contents.getJSONObject(1).getString("role"))
        assertEquals("user", contents.getJSONObject(2).getString("role"))
        assertTrue(contents.getJSONObject(1).getJSONArray("parts").getJSONObject(0).getString("text").contains("Scheduled for 7 PM, Sir."))
        assertEquals("Make it 8 PM instead", contents.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getString("text"))

        val followUpJson = """
            {
              "reply": "Adjusted Mom's call to 8 PM and switched to Driving mode, Sir.",
              "actions": [
                {"type": "UPDATE_SCHEDULE", "recipientName": "Mom", "delayMinutes": 60},
                {"type": "UPDATE_MEMORY", "targetContactName": "Ayush", "instruction": "Tell him I am back home", "timeWindow": "NIGHT"},
                {"type": "SET_MODE", "mode": "DRIVING"}
              ]
            }
        """.trimIndent()
        val parsed = AiCommandAndSummaryClient.parseCommandJson(followUpJson, 1_764_320_000_000L)
        assertTrue(parsed != null)
        assertEquals(3, parsed!!.actions.size)
        assertTrue(parsed.actions[0] is AiCommandAndSummaryClient.ParsedAction.UpdateSchedule)
        assertTrue(parsed.actions[1] is AiCommandAndSummaryClient.ParsedAction.UpdateMemory)
        assertEquals(
            com.callpilot.phone.ui.main.AssistantMode.DRIVING,
            (parsed.actions[2] as AiCommandAndSummaryClient.ParsedAction.SetMode).mode,
        )
    }

    @Test
    fun personaLibraryProtectsDefaultJarvisAndPersistsTemplatesAndGroups() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetToDefaultPersona(app)
        assertFalse(AiVaultStore.deletePersona(app, AiVaultStore.DEFAULT_JARVIS_PERSONA_ID))
        assertFalse(AiVaultStore.deletePersona(app, "Jarvis"))

        val importedPersonas = AiVaultStore.importPersonaTemplates(app, setOf("friday_common", "executive_common"))
        assertEquals(2, importedPersonas.size)
        val switched = AiVaultStore.switchActivePersona(app, "Friday")
        assertEquals("Friday", switched?.name)

        val custom = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "Alfred",
            ownerStylePrompt = "Ultra polite British butler",
            defaultLanguage = GroupLanguage.ENGLISH,
            activateNow = true,
        )
        assertEquals("Alfred", AiVaultStore.getActivePersona(app).name)

        val importedGroups = AiVaultStore.importGroupTemplates(
            context = app,
            groupNames = setOf("Family", "Faculties", "College"),
            familyRingInBusy = true,
            facultiesFormalEnglish = true,
        )
        assertEquals(3, importedGroups.size)
        val college = AiVaultStore.addMembersToGroup(
            context = app,
            groupName = "College",
            members = listOf("Aman College" to "+919800000001", "Riya College" to "+919800000002"),
        )
        assertEquals(2, college.memberNames.size)

        AiVaultStore.reloadForTest(app)
        assertTrue(AiVaultStore.personas.value.any { it.name == "Friday" })
        assertTrue(AiVaultStore.personas.value.any { it.name == "Alfred" })
        assertEquals("Alfred", AiVaultStore.getActivePersona(app).name)
        assertEquals(GroupLanguage.ENGLISH, AiVaultStore.callerGroups.value.first { it.name == "Faculties" }.defaultLanguage)
        assertTrue(AiVaultStore.deletePersona(app, custom.id))
        assertEquals("Jarvis", AiVaultStore.getActivePersona(app).name)
    }

    @Test
    fun parseCommandJsonParsesContactQueryGroupAssignConfigAndPersonas() {
        val json = """
            {
              "reply": "Here are the College contacts, Sir.",
              "actions": [
                {"type": "QUERY_CONTACTS", "lastName": "College"},
                {"type": "ASSIGN_CONTACTS_TO_GROUP", "groupName": "College", "selection": "1-5 and 7,8"},
                {"type": "CONFIGURE_GROUP", "groupName": "Family", "defaultLanguage": "HINDI", "modePolicies": {"BUSY": "RING_DIRECTLY"}},
                {"type": "CREATE_PERSONA", "personaName": "Nova", "ownerStylePrompt": "Sharp sci-fi AI", "defaultLanguage": "ENGLISH"},
                {"type": "SWITCH_PERSONA", "personaName": "Jarvis"}
              ]
            }
        """.trimIndent()
        val parsed = AiCommandAndSummaryClient.parseCommandJson(json, 1_764_320_000_000L)
        assertTrue(parsed != null)
        assertEquals(5, parsed!!.actions.size)
        assertEquals("College", (parsed.actions[0] as AiCommandAndSummaryClient.ParsedAction.QueryContacts).lastName)
        val assign = parsed.actions[1] as AiCommandAndSummaryClient.ParsedAction.AssignContactsToGroup
        assertEquals("College", assign.groupName)
        assertEquals("1-5 and 7,8", assign.selectionSpec)
        val cfg = parsed.actions[2] as AiCommandAndSummaryClient.ParsedAction.ConfigureGroup
        assertEquals(GroupCallAction.RING_DIRECTLY, cfg.modePolicies?.get(com.callpilot.phone.ui.main.AssistantMode.BUSY))
        assertEquals("Nova", (parsed.actions[3] as AiCommandAndSummaryClient.ParsedAction.CreatePersona).name)
        assertEquals("Jarvis", (parsed.actions[4] as AiCommandAndSummaryClient.ParsedAction.SwitchPersona).name)
    }

    @Test
    fun jarvisChatPersistsListedContactsQuickActionsAndSuggestedMode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.clearChatMessages(app)
        val listed = listOf(
            ListedContactCandidate(1, 10L, 10L, "Aman College", "+919800000001"),
            ListedContactCandidate(2, 11L, 11L, "Riya College", "+919800000002"),
        )
        val qa = listOf(
            JarvisQuickAction("Switch to Exam", "SWITCH_MODE", payload = "EXAM"),
            JarvisQuickAction("Undo", "UNDO_MEMORY", targetId = 77L),
        )
        val saved = AiVaultStore.appendChatMessage(
            context = app,
            isUser = false,
            text = "Found 2 College contacts, Sir.",
            listedContacts = listed,
            quickActions = qa,
        )
        AiVaultStore.reloadForTest(app)
        val loaded = AiVaultStore.chatMessages.value.first { it.id == saved.id }
        assertEquals(2, loaded.listedContacts.size)
        assertEquals("Aman College", loaded.listedContacts[0].name)
        assertEquals(listOf("Switch to Exam", "Undo"), loaded.quickActions.map { it.label })

        val json = """
            {
              "reply": "Understood, Sir. Best of luck for your exam — shall I activate Exam mode?",
              "suggestedMode": "EXAM",
              "suggestedReplies": [
                {"label": "Activate Exam Mode", "prompt": "Switch mode to Exam"}
              ],
              "actions": []
            }
        """.trimIndent()
        val parsed = AiCommandAndSummaryClient.parseCommandJson(json, 1_764_320_000_000L)
        assertEquals(com.callpilot.phone.ui.main.AssistantMode.EXAM, parsed?.suggestedMode)
        assertEquals(1, parsed?.suggestedReplies?.size)
        AiVaultStore.clearChatMessages(app)
    }

    @Test
    fun stopTestBenchResetsLiveAudioLevelToZero() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiCallSessionManager.stopTestBench(app)
        assertEquals(0f, AiCallSessionManager.liveAudioLevel.value, 0.0001f)
    }

    @Test
    fun inCallVoiceIsDefaultAndSynchronizedAcrossPersonasAndLiveSetup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)
        AiSettingsStore.updatePersona(
            context = app,
            assistantName = "Jarvis",
            ownerName = "Hafiz",
            voiceName = AiSettingsStore.IN_CALL_DEFAULT_VOICE,
            customInstructions = "",
        )
        assertEquals("Charon", AiSettingsStore.IN_CALL_DEFAULT_VOICE)
        assertEquals("Charon (In-Call Default)", AiSettingsStore.voiceDisplayLabel("Charon"))
        assertEquals("Charon", AiVaultStore.DEFAULT_JARVIS_PERSONA.voiceName)
        assertEquals("Charon", AiVaultStore.effectiveVoiceName(app))

        val custom = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "Boardroom",
            ownerStylePrompt = "Concise executive style",
            voiceName = "Kore",
            activateNow = true,
        )
        assertEquals("Kore", AiVaultStore.effectiveVoiceName(app, custom))
        AiVaultStore.resetToDefaultPersona(app)
        assertEquals("Charon", AiVaultStore.effectiveVoiceName(app))
        AiVaultStore.resetForTest(app)
    }

    @Test
    fun ownerAdminToolsDeclaredAndEnforcedOnlyInSelfCall() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)
        val client = GeminiLiveVoiceClient()

        val callerSetup = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = true,
            allowOwnerAdminTools = false,
        ).getJSONObject("setup")
        val callerDecls = callerSetup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val callerNames = (0 until callerDecls.length()).map { callerDecls.getJSONObject(it).getString("name") }
        assertFalse(callerNames.contains("get_daily_briefing"))
        assertFalse(callerNames.contains("query_call_logs"))
        assertFalse(callerNames.contains("switch_mode"))

        val selfCallSetup = client.buildSetupFrame(
            resumeHandle = null,
            allowHandoff = false,
            allowOwnerAdminTools = true,
        ).getJSONObject("setup")
        val selfDecls = selfCallSetup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val selfNames = (0 until selfDecls.length()).map { selfDecls.getJSONObject(it).getString("name") }
        assertFalse(selfNames.contains("handoff_to_user"))
        assertTrue(selfNames.contains("get_daily_briefing"))
        assertTrue(selfNames.contains("query_call_logs"))
        assertTrue(selfNames.contains("read_call_transcript"))
        assertTrue(selfNames.contains("query_contacts"))
        assertTrue(selfNames.contains("switch_mode"))
        assertTrue(selfNames.contains("toggle_call_shield"))
        assertTrue(selfNames.contains("prepare_phone_call"))
        assertTrue(selfNames.contains("launch_outbound_ai_call"))
        assertTrue(selfNames.contains("draft_message"))
        assertTrue(selfNames.contains("block_or_unblock_number"))
        assertTrue(selfNames.contains("teach_training_rule"))
        assertTrue(selfNames.contains("save_contact_alias"))
        assertTrue(selfNames.contains("manage_speed_dial_or_star"))

        val denied = AiCallSessionManager.handleSelfCallOwnerToolCall(
            context = app,
            toolName = "get_daily_briefing",
            args = org.json.JSONObject(),
            isSelfCallSession = false,
        )
        assertEquals("denied", denied.getString("status"))

        val switched = AiCallSessionManager.handleSelfCallOwnerToolCall(
            context = app,
            toolName = "switch_mode",
            args = org.json.JSONObject().put("mode", "DRIVING"),
            isSelfCallSession = true,
        )
        assertEquals("switched", switched.getString("status"))
        assertEquals(
            com.callpilot.phone.ui.main.AssistantMode.DRIVING,
            AiCallSessionManager.state.value.activePreset,
        )

        val taught = AiCallSessionManager.handleSelfCallOwnerToolCall(
            context = app,
            toolName = "teach_training_rule",
            args = org.json.JSONObject().put("instruction", "Keep all Self Call replies crisp").put("category", "STYLE"),
            isSelfCallSession = true,
        )
        assertEquals("saved", taught.getString("status"))
        assertTrue(AiVaultStore.trainingRules.value.any { it.instruction == "Keep all Self Call replies crisp" })
        assertTrue(AiCallSessionManager.state.value.selfCallMessages.isNotEmpty())

        // Verify Self Call tool declarations expose duration_minutes and switch_mode scheduling params
        val saveMemDecl = (0 until selfDecls.length())
            .map { selfDecls.getJSONObject(it) }
            .first { it.getString("name") == "save_memory_rule" }
        assertTrue(saveMemDecl.getJSONObject("parameters").getJSONObject("properties").has("duration_minutes"))
        val switchModeDecl = (0 until selfDecls.length())
            .map { selfDecls.getJSONObject(it) }
            .first { it.getString("name") == "switch_mode" }
        val modeProps = switchModeDecl.getJSONObject("parameters").getJSONObject("properties")
        assertTrue(modeProps.has("duration_minutes"))
        assertTrue(modeProps.has("start_iso_ist"))
        assertTrue(modeProps.has("revert_to_mode"))

        // Verify timed switch_mode sets expiry in ModeScheduleManager
        val timedSwitch = AiCallSessionManager.handleSelfCallOwnerToolCall(
            context = app,
            toolName = "switch_mode",
            args = org.json.JSONObject()
                .put("mode", "EXAM")
                .put("duration_minutes", 120)
                .put("revert_to_mode", "BUSY"),
            isSelfCallSession = true,
        )
        assertEquals("switched", timedSwitch.getString("status"))
        assertEquals(com.callpilot.phone.ui.main.AssistantMode.EXAM, ModeScheduleManager.state.value.activeMode)
        assertEquals(com.callpilot.phone.ui.main.AssistantMode.BUSY, ModeScheduleManager.state.value.activeRevertTo)
        assertTrue(ModeScheduleManager.state.value.activeExpiresAtMs > System.currentTimeMillis() + 110 * 60_000L)

        ModeScheduleManager.resetForTest(app)
        AiVaultStore.resetForTest(app)
    }

    @Test
    fun defaultJarvisVoicePersistsAcrossPersonaSwitchesAndResetsCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.resetForTest(app)

        val saved = AiVaultStore.updateActivePersonaVoice(app, "Fenrir")
        assertEquals("Fenrir", saved)
        assertEquals("Fenrir", AiVaultStore.effectiveVoiceName(app))

        val boardroom = AiVaultStore.createOrUpdatePersona(
            context = app,
            name = "Boardroom",
            ownerStylePrompt = "Short executive replies.",
            voiceName = "Kore",
            activateNow = true,
        )
        assertEquals("Kore", AiVaultStore.effectiveVoiceName(app, boardroom))
        assertEquals("Kore", AiSettingsStore.ensureLoaded(app).voiceName)

        AiVaultStore.switchActivePersona(app, AiVaultStore.DEFAULT_JARVIS_PERSONA_ID)
        assertEquals("Fenrir", AiVaultStore.effectiveVoiceName(app))
        assertEquals("Fenrir", AiSettingsStore.ensureLoaded(app).voiceName)

        AiVaultStore.resetToDefaultPersona(app)
        assertEquals(AiSettingsStore.IN_CALL_DEFAULT_VOICE, AiVaultStore.effectiveVoiceName(app))
        AiVaultStore.resetForTest(app)
    }

    @Test
    fun geminiTtsPreviewDecoderHandlesStreamingWavStereoAndMultiChunkWithoutHeaderBytes() {
        fun buildWav(sampleRate: Int, channels: Int, pcm: ByteArray, dataSizeOverride: Int? = null): ByteArray {
            val out = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            out.put("RIFF".toByteArray())
            out.putInt(36 + pcm.size)
            out.put("WAVE".toByteArray())
            out.put("fmt ".toByteArray())
            out.putInt(16)
            out.putShort(1.toShort())
            out.putShort(channels.toShort())
            out.putInt(sampleRate)
            out.putInt(sampleRate * channels * 2)
            out.putShort((channels * 2).toShort())
            out.putShort(16.toShort())
            out.put("data".toByteArray())
            out.putInt(dataSizeOverride ?: pcm.size)
            out.put(pcm)
            return out.array()
        }

        val monoPcm1 = byteArrayOf(10, 20, 30, 40, 50, 60)
        val monoPcm2 = byteArrayOf(70, 80, 90, 100)
        // Streaming WAV header sets data chunk length to 0xFFFFFFFF (-1)
        val streamingWav = buildWav(24000, 1, monoPcm1, dataSizeOverride = -1)
        val decodedStreaming = GeminiTtsPreviewClient.decodeWavOrRawPcmDetailed(streamingWav)
        assertEquals(24000, decodedStreaming.sampleRate)
        assertEquals(1, decodedStreaming.channels)
        org.junit.Assert.assertArrayEquals(monoPcm1, decodedStreaming.pcm)

        // Stereo WAV retains 2 channels and aligns frame boundaries cleanly
        val stereoPcm = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val stereoWav = buildWav(48000, 2, stereoPcm)
        val decodedStereo = GeminiTtsPreviewClient.decodeWavOrRawPcmDetailed(stereoWav)
        assertEquals(48000, decodedStereo.sampleRate)
        assertEquals(2, decodedStereo.channels)
        org.junit.Assert.assertArrayEquals(stereoPcm, decodedStereo.pcm)

        // Multi-chunk merge strips EVERY inner RIFF header so no click/noise enters PCM
        val wav2 = buildWav(24000, 1, monoPcm2)
        val merged = GeminiTtsPreviewClient.mergeEncodedAudioChunks(listOf(streamingWav, wav2))
        assertEquals(24000, merged?.sampleRate)
        assertEquals(monoPcm1.size + monoPcm2.size, merged?.pcm?.size)
        org.junit.Assert.assertArrayEquals(monoPcm1 + monoPcm2, merged?.pcm)

        // Generation token increments atomically on stop/bump
        val before = GeminiTtsPreviewClient.currentGenerationForTest()
        val bumped = GeminiTtsPreviewClient.bumpGenerationForTest()
        assertTrue(bumped > before)
        GeminiTtsPreviewClient.stop()
        assertTrue(GeminiTtsPreviewClient.currentGenerationForTest() > bumped)
    }
}
