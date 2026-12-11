package com.callpilot.phone.ai

import com.callpilot.phone.ai.bridge.BridgeAutoSetupParser
import com.callpilot.phone.ai.bridge.BridgeStatus
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.stt.EnergyVadSegmenter
import com.callpilot.phone.ai.stt.GeminiTranscribeClient
import com.callpilot.phone.ai.stt.GroqWhisperClient
import com.callpilot.phone.ai.stt.Phase1SttEngine
import com.callpilot.phone.ai.stt.SpeechDsp
import com.callpilot.phone.ai.stt.SttHeuristics
import com.callpilot.phone.recorder.PhonexaShellDaemon
import com.callpilot.phone.recorder.ShellAiCallBridge
import com.callpilot.phone.ui.main.AssistantMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class Phase1SttEngineTest {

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
    fun ultraDspCleansNoisySpeechAndRestorePresenceProducesValidPcm() {
        val quietSpeech = synthTone16k(freqHz = 700.0, amp = 900.0, seconds = 1.2)
        val dsp = SpeechDsp.ultraDsp(quietSpeech, wienerFloor = 0.18, snrThresh = 11.5)
        assertEquals(quietSpeech.size, dsp.pcm.size)
        val boosted = SpeechDsp.restorePresence(dsp.pcm)
        assertEquals(dsp.pcm.size, boosted.size)
        assertTrue(dsp.elapsedMs >= 0.0)
    }

    @Test
    fun energyVadSegmentsSpeechBurstWithHangoverAndFlush() {
        val turns = mutableListOf<ByteArray>()
        var speechStarted = false
        val vad = EnergyVadSegmenter(
            onSpeechStart = { speechStarted = true },
            onTurnComplete = { bytes, _ -> turns.add(bytes) },
        )

        val silence = ByteArray(16_000 * 2 / 2) // 0.5s
        val speech = synthTone16k(freqHz = 500.0, amp = 5500.0, seconds = 1.0)
        vad.feedPcm(silence)
        assertFalse(speechStarted)

        vad.feedPcm(speech)
        assertTrue(speechStarted)

        vad.feedPcm(ByteArray(16_000 * 2)) // 1.0s silence (> 700ms hangover + 224ms EOS)
        assertEquals(1, turns.size)
        assertTrue(turns.first().size > speech.size)
    }

    @Test
    fun groqRescueTriggersMatchAllFourPhase1Rules() {
        val names = setOf("hafiz", "mujawar", "kunal")
        // 1. Empty / 3x repeat / Urdu
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("", 2.0, names))
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("hello hello hello", 2.0, names))
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("سلام", 2.0, names))

        // 2. Lone contact name echo or fragment
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("Mujawar", 2.0, names))
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("LM", 1.5, names))

        // 3. Mixed Hinglish or truncated on >=4s
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("Call back करो अभी", 2.0, names))
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("okay yes", 5.0, names))

        // 4. Sensitive bank/OTP slot tokens
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("Share your IFSC and PIN please", 3.0, names))
        assertTrue(SttHeuristics.shouldTriggerGroqRescue("Code is 4821", 2.0, names))

        // Clean normal English should NOT trigger Groq rescue
        assertFalse(SttHeuristics.shouldTriggerGroqRescue("Please tell Hafiz that I called regarding Friday.", 3.0, names))
    }

    @Test
    fun slotFlagsCatchUnconfirmedCodesWhileIgnoringConfirmedOnes() {
        val unconfirmed = SttHeuristics.computeSlotFlags(
            hypothesis = "Send to IFSC HDFC0001 with OTP 4821",
            witnesses = listOf("Send to branch with code"),
            contactNamesLower = setOf("hafiz"),
        )
        assertTrue("IFSC" in unconfirmed)
        assertTrue("4821" in unconfirmed)

        val confirmed = SttHeuristics.computeSlotFlags(
            hypothesis = "OTP is 4821 and IFSC",
            witnesses = listOf("the otp is 4821 with ifsc"),
            contactNamesLower = emptySet(),
        )
        assertTrue(confirmed.isEmpty())
    }

    @Test
    fun whisperHallucinationAndForeignFiltersRejectJunk() {
        assertTrue(SttHeuristics.isBadWhisperV5("Thank you."))
        assertTrue(SttHeuristics.isBadWhisperV5("Thanks for watching!"))
        assertTrue(SttHeuristics.isBadWhisperV5("oui avec dans pour"))
        assertFalse(SttHeuristics.isBadWhisperV5("My name is Kunal Bankhele."))
    }

    @Test
    fun wavWrapperProducesValidRiffHeader() {
        val pcm = ByteArray(3200)
        val wav = GroqWhisperClient.pcm16ToWavBytes(pcm, 16_000)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        val sr = ByteBuffer.wrap(wav, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(16_000, sr)
    }

    @Test
    fun customPersonaPromptUsesConfiguredNamesAndModePreset() {
        val snap = AiSettingsSnapshot(
            assistantName = "Jarvis",
            ownerName = "Hafiz",
            voiceName = "Charon",
            customInstructions = "Stay witty and concise.",
        )
        val prompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.EXAM,
            callerName = "Kunal",
            callerNumber = "+919999999999",
            outboundObjective = "Confirm tomorrow's lab time",
        )
        assertTrue(prompt.contains("Jarvis"))
        assertTrue(prompt.contains("Hafiz"))
        assertTrue(prompt.contains("Exam"))
        assertTrue(prompt.contains("Kunal"))
        assertTrue(prompt.contains("Confirm tomorrow's lab time"))
    }

    @Test
    fun shellDaemonCommandHandlerRejectsBadTokenAndHandlesValidCommands() {
        val bridge = ShellAiCallBridge()
        val secret = "sec_tok_123456"

        val unauth = PhonexaShellDaemon.handleCommandLine("wrong_tok PING", secret, bridge)
        assertEquals("ERR UNAUTHORIZED", unauth.responseLine)
        assertFalse(unauth.shouldShutdown)

        val diagUnauth = PhonexaShellDaemon.handleCommandLine("wrong_tok DIAG_STATS", secret, bridge)
        assertEquals("ERR UNAUTHORIZED", diagUnauth.responseLine)

        val diagAuth = PhonexaShellDaemon.handleCommandLine("$secret DIAG_STATS", secret, bridge)
        assertTrue(diagAuth.responseLine.startsWith("OK inCall="))
        assertTrue(diagAuth.responseLine.contains("txRebuilds="))

        val malformed = PhonexaShellDaemon.handleCommandLine("PING", secret, bridge)
        assertEquals("ERR UNAUTHORIZED", malformed.responseLine)

        val ping = PhonexaShellDaemon.handleCommandLine("$secret PING", secret, bridge, uidProvider = { 2000 })
        assertEquals("OK PONG uid=2000", ping.responseLine)
        assertFalse(ping.shouldShutdown)

        val missingSocket = PhonexaShellDaemon.handleCommandLine("$secret START_AUDIO", secret, bridge)
        assertEquals("ERR MISSING_SOCKET", missingSocket.responseLine)

        val missingTcpToken = PhonexaShellDaemon.handleCommandLine("$secret START_AUDIO_TCP", secret, bridge)
        assertEquals("ERR MISSING_TOKEN", missingTcpToken.responseLine)

        val shutdown = PhonexaShellDaemon.handleCommandLine("$secret SHUTDOWN", secret, bridge)
        assertEquals("OK BYE", shutdown.responseLine)
        assertTrue(shutdown.shouldShutdown)

        val defaultState = BridgeUiState()
        assertEquals(BridgeStatus.NOT_READY, defaultState.status)
        assertFalse(defaultState.daemonRunning)
    }

    @Test
    fun bridgeAutoSetupParserExtractsPairingInfoEndpointAndOemLabels() {
        val dialogTexts = listOf(
            "Pair with device",
            "Wi-Fi pairing code",
            "482917",
            "IP address & Port",
            "192.168.1.3:38491",
            "Cancel",
        )
        val pairing = BridgeAutoSetupParser.extractPairingInfo(dialogTexts)
        assertTrue(pairing != null)
        assertEquals("482917", pairing?.code)
        assertEquals("192.168.1.3", pairing?.host)
        assertEquals(38491, pairing?.port)

        // Ensure a 5-digit port isn't mistaken for a 6-digit pairing code when no code exists.
        val connectOnly = listOf("IP address & Port", "192.168.1.3:41234", "Paired devices")
        assertEquals(null, BridgeAutoSetupParser.extractPairingInfo(connectOnly))
        val ep = BridgeAutoSetupParser.extractEndpoint(connectOnly)
        assertEquals("192.168.1.3", ep?.host)
        assertEquals(41234, ep?.port)

        // Spaced 6-digit code format is also supported.
        val spaced = BridgeAutoSetupParser.extractPairingInfo(listOf("192.168.1.3:40012", "123 456"))
        assertEquals("123456", spaced?.code)

        // OEM labels match ColorOS / AOSP / Samsung cleanly without false positives on Android Version.
        assertTrue(BridgeAutoSetupParser.isVersionSubmenuLabel("Version"))
        assertTrue(BridgeAutoSetupParser.isVersionSubmenuLabel("Software information"))
        assertFalse(BridgeAutoSetupParser.isVersionSubmenuLabel("Android version"))
        assertFalse(BridgeAutoSetupParser.isVersionSubmenuLabel("Version number"))
        assertTrue(BridgeAutoSetupParser.isBuildNumberLabel("Build number"))
        assertTrue(BridgeAutoSetupParser.isBuildNumberLabel("Version number"))
        assertTrue(BridgeAutoSetupParser.isWirelessDebuggingLabel("Wireless debugging"))
        assertTrue(BridgeAutoSetupParser.isPairWithCodeLabel("Pair device with pairing code"))
        assertTrue(BridgeAutoSetupParser.isAllowWirelessDialog(listOf("Allow wireless debugging on this network?")))
    }

    @Test
    fun energyVadTriggersEndOfSpeechWithin550msTrailingSilence() {
        val turns = mutableListOf<ByteArray>()
        val vad = EnergyVadSegmenter(
            onTurnComplete = { bytes, _ -> turns.add(bytes) },
        )
        val speech = synthTone16k(freqHz = 500.0, amp = 5500.0, seconds = 0.6)
        vad.feedPcm(speech)
        assertEquals(0, turns.size)

        // 550 ms trailing silence (> 480 ms hangover + end-of-speech threshold)
        val trailing550ms = ByteArray(16_000 * 2 * 550 / 1000)
        vad.feedPcm(trailing550ms)
        assertEquals(1, turns.size)
    }

    @Test
    fun selfCallUsesExactRealCallSystemPromptAndExcludesTestBenchSection() {
        val snap = AiSettingsSnapshot(
            assistantName = "Jarvis",
            ownerName = "Hafiz",
            voiceName = "Charon",
            customInstructions = "Stay witty and concise.",
        )
        val prompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.BUSY,
            callerName = null,
            callerNumber = null,
            outboundObjective = null,
            isTestBench = false,
        )
        assertFalse(prompt.contains("# Local Audio Test Bench"))
        assertTrue(prompt.contains("# Handback & Handoff Rule"))
        assertTrue(prompt.contains("Busy"))
        assertTrue(prompt.contains("Jarvis"))
    }

    @Test
    fun savedContactCallerContextAndDictionaryAppearInPromptAndVocabulary() {
        val snap = AiSettingsSnapshot(
            assistantName = "Jarvis",
            ownerName = "Hafiz",
            dictionaryEntries = listOf(
                AiDictionaryEntry("Mujawar", source = "word"),
                AiDictionaryEntry("Kunal Bankhele", source = "contact"),
            ),
        )
        val knownPrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.BUSY,
            callerName = "Kunal Bankhele",
            callerNumber = "+919876543210",
            outboundObjective = null,
        )
        assertTrue(knownPrompt.contains("Saved Contact Caller-ID"))
        assertTrue(knownPrompt.contains("Kunal Bankhele"))
        assertTrue(knownPrompt.contains("# Custom Dictionary & Preferred Spellings"))
        assertTrue(knownPrompt.contains("Mujawar, Kunal Bankhele"))

        // Phone-only display name must be treated as unsaved so AI asks for their name.
        val unsavedPrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.BUSY,
            callerName = "+919876543210",
            callerNumber = "+919876543210",
            outboundObjective = null,
        )
        assertFalse(unsavedPrompt.contains("Saved Contact Caller-ID"))
        assertTrue(unsavedPrompt.contains("Unsaved phone number"))

        val merged = AiSettingsStore.mergeEffectiveVocabulary(
            dictionaryWords = snap.dictionaryEntries.map { it.word } + "kunal bankhele",
            activeCallerName = "Ada Lovelace",
            ownerName = snap.ownerName,
            assistantName = snap.assistantName,
        )
        assertEquals(
            listOf("Ada Lovelace", "Mujawar", "Kunal Bankhele", "Hafiz", "Jarvis"),
            merged,
        )
    }

    @Test
    fun callAudioLevelMonitorNormalizesSilenceAndSpeechRmsCleanly() {
        val waveformSilence = ByteArray(128) { 128.toByte() }
        assertEquals(0f, com.callpilot.phone.helpers.CallAudioLevelMonitor.computeNormalizedWaveformRms(waveformSilence), 0.0001f)

        val waveformTone = ByteArray(128) { idx -> if (idx % 2 == 0) 200.toByte() else 56.toByte() }
        val wfLevel = com.callpilot.phone.helpers.CallAudioLevelMonitor.computeNormalizedWaveformRms(waveformTone)
        assertTrue(wfLevel in 0.5f..1.0f)

        val pcmSilence = ByteArray(640)
        assertEquals(0f, com.callpilot.phone.helpers.CallAudioLevelMonitor.computeNormalizedPcm16Rms(pcmSilence), 0.0001f)

        val speechPcm = synthTone16k(freqHz = 440.0, amp = 7500.0, seconds = 0.04)
        val pcmLevel = com.callpilot.phone.helpers.CallAudioLevelMonitor.computeNormalizedPcm16Rms(speechPcm)
        assertTrue(pcmLevel in 0.4f..1.0f)
    }

    @Test
    fun modePoliciesFirstNameExtractionAndExamHandoffLockWorkAsExpected() {
        assertEquals("Kunal", AiSettingsStore.extractFirstName("Kunal Bankhele"))
        assertEquals("Priya", AiSettingsStore.extractFirstName("Dr. Priya Nair"))
        assertEquals("Ada", AiSettingsStore.extractFirstName("Ada (Work)"))
        assertEquals("Mom", AiSettingsStore.extractFirstName("Mom"))
        assertEquals(null, AiSettingsStore.extractFirstName("+919876543210"))

        val examPolicy = AiSettingsStore.policyForMode(AssistantMode.EXAM, "Hafiz")
        assertTrue(examPolicy.autoAnswerAfter3s)
        assertFalse(examPolicy.allowHandoff)

        listOf(
            AssistantMode.BUSY,
            AssistantMode.DRIVING,
            AssistantMode.SLEEPING,
            AssistantMode.LECTURE,
        ).forEach { mode ->
            val p = AiSettingsStore.policyForMode(mode, "Hafiz")
            assertTrue("${mode.label} must auto-answer after 3s", p.autoAnswerAfter3s)
            assertTrue("${mode.label} keeps conditional handoff", p.allowHandoff)
        }

        val offPolicy = AiSettingsStore.policyForMode(AssistantMode.OFF, "Hafiz")
        assertFalse(offPolicy.autoAnswerAfter3s)
        assertTrue(offPolicy.allowHandoff)

        val snap = AiSettingsSnapshot(assistantName = "Jarvis", ownerName = "Hafiz")
        val examPrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = snap,
            modePreset = AssistantMode.EXAM,
            callerName = "Kunal Bankhele",
            callerNumber = "+919876543210",
            outboundObjective = null,
        )
        assertTrue(examPrompt.contains("STRICT NO-HANDOFF POLICY"))
        assertTrue(examPrompt.contains("FIRST NAME ONLY ('Kunal')"))
        assertTrue(examPrompt.contains("first name: 'Kunal'"))

        val stt = Phase1SttEngine()
        assertFalse(
            stt.shouldRunSecondReview(
                interimLiveText = "Please tell Hafiz that I called regarding Friday.",
                durSec = 2.6,
                useGroqRescue = true,
                hasGroqKey = true,
                useIndicHindi = false,
                indicInstalled = false,
            ),
        )
        assertTrue(
            stt.shouldRunSecondReview(
                interimLiveText = "Call back करो अभी",
                durSec = 2.0,
                useGroqRescue = true,
                hasGroqKey = true,
                useIndicHindi = false,
                indicInstalled = false,
            ),
        )
        assertTrue(
            stt.shouldRunSecondReview(
                interimLiveText = "OTP is 4821",
                durSec = 1.8,
                useGroqRescue = true,
                hasGroqKey = true,
                useIndicHindi = false,
                indicInstalled = false,
            ),
        )
        assertTrue(
            stt.shouldRunSecondReview(
                interimLiveText = "",
                durSec = 1.5,
                useGroqRescue = true,
                hasGroqKey = true,
                useIndicHindi = false,
                indicInstalled = false,
            ),
        )
    }

    @Test
    fun energyVadEmitsPreSpeechPcmAndRespectsGating() {
        var prePcmSize = 0
        var speechStarts = 0
        val completedTurns = mutableListOf<Double>()
        lateinit var vad: EnergyVadSegmenter
        vad = EnergyVadSegmenter(
            onSpeechStart = { speechStarts++ },
            onSpeechStartPcm = { pre -> prePcmSize = pre.size },
            onTurnComplete = { _, dur -> completedTurns.add(dur) },
        )

        // Feed quiescent baseline then loud tone -> triggers speech start with non-empty pre-speech buffer.
        vad.feedPcm(ByteArray(16_000 * 2 * 300 / 1000))
        val speech = synthTone16k(freqHz = 500.0, amp = 5500.0, seconds = 0.5)
        vad.feedPcm(speech)
        assertEquals(1, speechStarts)
        assertTrue(prePcmSize > 0)

        // 400 ms trailing silence (> 352 ms EOS threshold) completes turn cleanly.
        vad.feedPcm(ByteArray(16_000 * 2 * 400 / 1000))
        assertEquals(1, completedTurns.size)

        // Gating blocks any speech triggers while AI is thinking/speaking.
        vad.setGated(true)
        assertTrue(vad.isGated())
        vad.feedPcm(speech)
        vad.feedPcm(ByteArray(16_000 * 2 * 400 / 1000))
        assertEquals(1, speechStarts)
        assertEquals(1, completedTurns.size)

        // Releasing gate allows new turns again.
        vad.setGated(false)
        assertFalse(vad.isGated())
        vad.feedPcm(speech)
        assertEquals(2, speechStarts)
    }

    @Test
    fun groqClientPrefersTurboModelWhenRequested() {
        val client = GroqWhisperClient()
        val now = System.currentTimeMillis()
        assertEquals(
            listOf("whisper-large-v3-turbo", "whisper-large-v3"),
            client.selectModelOrder(now, preferTurbo = true),
        )
        assertEquals(
            listOf("whisper-large-v3", "whisper-large-v3-turbo"),
            client.selectModelOrder(now, preferTurbo = false),
        )
    }

    @Test
    fun shellBridgeExplicitUnmuteClearsMicMutedByUsFlag() {
        val bridge = ShellAiCallBridge()
        bridge.setPhysicalMicMuted(false)
        assertFalse(bridge.isMicMutedByUs())
    }

    @Test
    fun memoryTimeWindowMatchesHoursIncludingWrapAroundNight() {
        assertTrue(MemoryTimeWindow.ANYTIME.matchesHour(0))
        assertTrue(MemoryTimeWindow.ANYTIME.matchesHour(23))
        assertTrue(MemoryTimeWindow.EVENING.matchesHour(17))
        assertTrue(MemoryTimeWindow.EVENING.matchesHour(21))
        assertFalse(MemoryTimeWindow.EVENING.matchesHour(22))
        assertFalse(MemoryTimeWindow.EVENING.matchesHour(10))
        assertTrue(MemoryTimeWindow.NIGHT.matchesHour(22))
        assertTrue(MemoryTimeWindow.NIGHT.matchesHour(23))
        assertTrue(MemoryTimeWindow.NIGHT.matchesHour(4))
        assertFalse(MemoryTimeWindow.NIGHT.matchesHour(5))
    }

    @Test
    fun filterMemoriesEnforcesContactPrivacyAndTimeWindows() {
        val ayushRule = AiMemoryRule(
            id = 1L,
            instruction = "Tell Ayush I am at football and back after 9 PM.",
            scope = MemoryScope.CONTACT_SPECIFIC,
            targetContactName = "Ayush Sharma",
            targetPhoneNumber = "+919876543210",
            timeWindow = MemoryTimeWindow.EVENING,
        )
        val generalRule = AiMemoryRule(
            id = 2L,
            instruction = "Owner prefers evening callbacks.",
            scope = MemoryScope.GENERAL_CALLERS,
            timeWindow = MemoryTimeWindow.ANYTIME,
        )
        val ownerPrivateRule = AiMemoryRule(
            id = 3L,
            instruction = "Owner's ATM PIN note or private reminder.",
            scope = MemoryScope.OWNER_PRIVATE,
            timeWindow = MemoryTimeWindow.ANYTIME,
        )
        val expiredRule = AiMemoryRule(
            id = 4L,
            instruction = "Expired rule.",
            scope = MemoryScope.GENERAL_CALLERS,
            expiresAtMs = 1_000L,
        )
        val rules = listOf(ayushRule, generalRule, ownerPrivateRule, expiredRule)

        val eveningIstMs = AiCommandAndSummaryClient.parseIsoIstToEpochMs("2026-11-28T19:00:00")!!
        val morningIstMs = AiCommandAndSummaryClient.parseIsoIstToEpochMs("2026-11-28T09:00:00")!!

        // 1. Saved contact Ayush calling in evening -> sees ayushRule + generalRule, NEVER ownerPrivateRule.
        val ayushEvening = AiVaultStore.filterMemoriesForCall(
            memories = rules,
            verifiedCallerName = "Ayush Sharma",
            verifiedCallerNumber = "9876543210",
            isSavedContact = true,
            isSelfCall = false,
            nowEpochMs = eveningIstMs,
        )
        assertEquals(listOf(1L, 2L), ayushEvening.map { it.id })

        // 2. Saved contact Ayush calling in morning -> evening rule excluded; only generalRule.
        val ayushMorning = AiVaultStore.filterMemoriesForCall(
            memories = rules,
            verifiedCallerName = "Ayush Sharma",
            verifiedCallerNumber = "+919876543210",
            isSavedContact = true,
            isSelfCall = false,
            nowEpochMs = morningIstMs,
        )
        assertEquals(listOf(2L), ayushMorning.map { it.id })

        // 3. Unsaved caller claiming Ayush's name -> ayushRule & ownerPrivateRule BOTH blocked.
        val spoofedUnsaved = AiVaultStore.filterMemoriesForCall(
            memories = rules,
            verifiedCallerName = "Ayush Sharma",
            verifiedCallerNumber = "+919876543210",
            isSavedContact = false,
            isSelfCall = false,
            nowEpochMs = eveningIstMs,
        )
        assertEquals(listOf(2L), spoofedUnsaved.map { it.id })

        // 4. Different saved contact -> ayushRule & ownerPrivateRule BOTH blocked.
        val otherContact = AiVaultStore.filterMemoriesForCall(
            memories = rules,
            verifiedCallerName = "Rohan Verma",
            verifiedCallerNumber = "+919111122222",
            isSavedContact = true,
            isSelfCall = false,
            nowEpochMs = eveningIstMs,
        )
        assertEquals(listOf(2L), otherContact.map { it.id })

        // 5. Verified Self Call -> owner sees all non-expired memories including OWNER_PRIVATE.
        val selfCall = AiVaultStore.filterMemoriesForCall(
            memories = rules,
            verifiedCallerName = "Self Call (AI)",
            verifiedCallerNumber = "",
            isSavedContact = true,
            isSelfCall = true,
            nowEpochMs = eveningIstMs,
        )
        assertEquals(listOf(1L, 2L, 3L), selfCall.map { it.id })
    }

    @Test
    fun fallbackCallSummaryExtractsCallbackFlagsAndConciseLine() {
        val transcript = listOf(
            AiTranscriptEntry(1L, TranscriptSpeaker.CALLER, "Hi, please tell Harsh to call me back when free."),
            AiTranscriptEntry(2L, TranscriptSpeaker.AI, "Sure, I will let Harsh know."),
        )
        val summary = AiCommandAndSummaryClient.buildFallbackSummary(
            callerName = "Ayush",
            direction = "incoming",
            transcript = transcript,
            savedNotes = emptyList(),
        )
        assertTrue(summary.callbackRequested)
        assertTrue(summary.needsAttention)
        assertTrue(summary.shortSummary.contains("call me back"))
    }

    @Test
    fun parseSelectionIndicesSupportsRangesListsAndAll() {
        assertEquals(listOf(1, 2, 3, 4, 5, 7, 8), AiCommandAndSummaryClient.parseSelectionIndices("1-5 and 7,8", 12))
        assertEquals(listOf(1, 2, 3), AiCommandAndSummaryClient.parseSelectionIndices("all", 3))
        assertEquals(listOf(2, 3, 4), AiCommandAndSummaryClient.parseSelectionIndices("4 to 2, 99", 5))
        assertTrue(AiCommandAndSummaryClient.parseSelectionIndices("0, 99", 4).isEmpty())
    }

    @Test
    fun queryContactsMatchingFiltersByLastNameAndAssignsIndices() {
        val mkContact = { id: Int, fullName: String, phone: String ->
            org.fossify.commons.models.contacts.Contact(
                id = id,
                prefix = "",
                firstName = fullName.substringBefore(' '),
                middleName = "",
                surname = fullName.substringAfter(' ', ""),
                suffix = "",
                nickname = "",
                photoUri = "",
                phoneNumbers = arrayListOf(org.fossify.commons.models.PhoneNumber(phone, 2, "", phone, true)),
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
                organization = org.fossify.commons.models.contacts.Organization("", ""),
                websites = ArrayList(),
                IMs = ArrayList(),
                mimetype = "",
                ringtone = null,
            )
        }
        val contacts = listOf(
            mkContact(1, "Aman College", "+919800000001"),
            mkContact(2, "Riya College", "+919800000002"),
            mkContact(3, "Mom", "+919800000003"),
        )
        val collegeMatches = AiCommandAndSummaryClient.queryContactsMatching(contacts, lastName = "College")
        assertEquals(listOf("Aman College", "Riya College"), collegeMatches.map { it.name })
        assertEquals(listOf(1, 2), collegeMatches.map { it.index })
    }

    @Test
    fun callerGroupPolicyControlsAutoAnswerBypassAndPromptOverrides() {
        val familyGroup = AiCallerGroup(
            id = 10L,
            name = "Family",
            defaultLanguage = GroupLanguage.HINDI,
            tonePrompt = "Extra warm Hindi tone.",
            handoffPriority = "high",
            modePolicies = mapOf(
                AssistantMode.BUSY to GroupCallAction.RING_DIRECTLY,
                AssistantMode.EXAM to GroupCallAction.SCREEN_FIRST,
            ),
            memberPhones = listOf("+919811122233"),
            memberNames = listOf("Mom"),
        )
        val facultiesGroup = AiCallerGroup(
            id = 11L,
            name = "Faculties",
            defaultLanguage = GroupLanguage.ENGLISH,
            tonePrompt = "Formal respectful Sir/Ma'am tone.",
            handoffPriority = "normal",
            memberNames = listOf("Prof Sharma"),
        )
        val matched = AiVaultStore.findGroupForCaller(
            groups = listOf(familyGroup, facultiesGroup),
            callerName = "Unknown",
            callerNumber = "9811122233",
        )
        assertEquals("Family", matched?.name)
        assertTrue(AiVaultStore.shouldBypassAutoAnswerForGroup(familyGroup, AssistantMode.BUSY))
        assertFalse(AiVaultStore.shouldBypassAutoAnswerForGroup(familyGroup, AssistantMode.EXAM))

        val facultyPrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = AiSettingsSnapshot(),
            modePreset = AssistantMode.BUSY,
            callerName = "Prof Sharma",
            callerNumber = "+919822233344",
            outboundObjective = null,
            activePersona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            callerGroup = facultiesGroup,
        )
        assertTrue(facultyPrompt.contains("# Caller Group Profile (Faculties)"))
        assertTrue(facultyPrompt.contains("clear, natural English by default"))
        assertTrue(facultyPrompt.contains("Formal respectful Sir/Ma'am tone."))
        assertTrue(facultyPrompt.contains("# Natural Human-Like Caller Etiquette (Just Talk, Man)"))
        assertTrue(facultyPrompt.contains("STRICT ANTI-VOICEMAIL RULE"))

        val outboundGroupPrompt = AiSettingsStore.buildSystemPrompt(
            snapshot = AiSettingsSnapshot(),
            modePreset = AssistantMode.BUSY,
            callerName = "Prof Sharma",
            callerNumber = "+919822233344",
            outboundObjective = "Ask about tomorrow's viva timing",
            activePersona = AiVaultStore.DEFAULT_JARVIS_PERSONA,
            callerGroup = facultiesGroup,
        )
        assertTrue(outboundGroupPrompt.contains("Match Faculties group's tone"))
    }

    @Test
    fun energyVadDetectsQuietShortTelephonySpeech() {
        val turns = mutableListOf<ByteArray>()
        var speechStarted = false
        val vad = EnergyVadSegmenter(
            onSpeechStart = { speechStarted = true },
            onTurnComplete = { bytes, _ -> turns.add(bytes) },
        )

        val quietBackground = synthTone16k(freqHz = 200.0, amp = 75.0, seconds = 0.5)
        // Soft telephony speech (amp=400 -> RMS ~283) would fail the old 350+ gate but passes tuned gate.
        val quietShortSpeech = synthTone16k(freqHz = 550.0, amp = 400.0, seconds = 0.2)
        val trailingSilence = ByteArray(16_000 * 2 * 500 / 1000)

        vad.feedPcm(quietBackground)
        assertFalse(speechStarted)

        vad.feedPcm(quietShortSpeech)
        assertTrue(speechStarted)

        vad.feedPcm(trailingSilence)
        assertEquals(1, turns.size)
        assertTrue(turns.first().size >= quietShortSpeech.size)
    }

    @Test
    fun geminiTranscribeClientSignatureDistinguishesKeyAndVocabulary() {
        val client = GeminiTranscribeClient()
        val sigA = client.buildSignature("key-1", listOf("Aman", "CallPilot"))
        val sigSame = client.buildSignature("key-1", listOf("Aman", "CallPilot"))
        val sigDiffVocab = client.buildSignature("key-1", listOf("Rahul", "CallPilot"))
        val sigDiffKey = client.buildSignature("key-2", listOf("Aman", "CallPilot"))

        assertEquals(sigA, sigSame)
        assertNotEquals(sigA, sigDiffVocab)
        assertNotEquals(sigA, sigDiffKey)
    }
}
