package com.callpilot.phone.ai

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.callpilot.phone.ui.main.AssistantMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class MemoryScope(val label: String) {
    CONTACT_SPECIFIC("Contact rule"),
    GENERAL_CALLERS("All callers"),
    OWNER_PRIVATE("Private (only you)"),
}

enum class MemoryTimeWindow(
    val label: String,
    val shortLabel: String,
    val startHourIst: Int,
    val endHourIst: Int,
) {
    ANYTIME("Anytime", "Anytime", 0, 24),
    MORNING("Morning (5 AM–12 PM)", "Morning", 5, 12),
    AFTERNOON("Afternoon (12–5 PM)", "Afternoon", 12, 17),
    EVENING("Evening (5–10 PM)", "Evening", 17, 22),
    NIGHT("Night (10 PM–5 AM)", "Night", 22, 5),
    ;

    fun matchesHour(hourOfDay24: Int): Boolean {
        val h = hourOfDay24.coerceIn(0, 23)
        return if (startHourIst == 0 && endHourIst == 24) {
            true
        } else if (startHourIst < endHourIst) {
            h in startHourIst until endHourIst
        } else {
            // Wrap-around window (e.g., 22..24 and 0..5)
            h >= startHourIst || h < endHourIst
        }
    }
}

data class AiMemoryRule(
    val id: Long,
    val instruction: String,
    val scope: MemoryScope,
    val targetContactName: String? = null,
    val targetPhoneNumber: String? = null,
    val timeWindow: MemoryTimeWindow = MemoryTimeWindow.ANYTIME,
    val expiresAtMs: Long? = null,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

enum class ScheduledCallStatus(val label: String) {
    PENDING("Scheduled"),
    TRIGGERED("Dialing"),
    COMPLETED("Completed"),
    FAILED("Missed / Failed"),
    CANCELLED("Cancelled"),
}

data class ScheduledAiCall(
    val id: Long,
    val recipientName: String,
    val phoneNumber: String,
    val objective: String,
    val scheduledAtMs: Long,
    val preset: AssistantMode = AssistantMode.BUSY,
    val status: ScheduledCallStatus = ScheduledCallStatus.PENDING,
    val statusNote: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class AiCallRecord(
    val id: Long,
    val callerName: String,
    val phoneNumber: String,
    val direction: String, // "incoming" | "outgoing" | "self"
    val startedAtMs: Long,
    val durationSec: Int,
    val modeLabel: String,
    val shortSummary: String,
    val needsAttention: Boolean = false,
    val callbackRequested: Boolean = false,
    val attentionReason: String? = null,
    val attentionDismissed: Boolean = false,
    val transcript: List<AiTranscriptEntry> = emptyList(),
    val savedNotesSummary: List<String> = emptyList(),
)

enum class FeedbackVote(val label: String) {
    NONE("None"),
    UP("Helpful"),
    DOWN("Needs improvement"),
}

enum class TrainingCategory(
    val label: String,
    val appliesToLiveCallsByDefault: Boolean,
) {
    STYLE_PREFERENCE("Reply & Tone", true),
    CALLER_FAQ("Caller Fact / FAQ", true),
    BEHAVIOR_RULE("Behavior & Limits", true),
    CHAT_CORRECTION("Chat Correction", false),
}

enum class JarvisRichCardKind {
    CALL_LOG_LIST,
    SCHEDULE_LIST,
    BRIEFING_SUMMARY,
    ANALYTICS_SUMMARY,
    DRAFT_MESSAGE,
    CONFIRMATION_GATE,
    TRANSCRIPT_PREVIEW,
    TRAINING_APPLIED,
}

data class JarvisQuickAction(
    val label: String,
    val actionType: String, // "UNDO_MEMORY" | "UNDO_SCHEDULE" | "CALL_SCHEDULE_NOW" | "SWITCH_MODE" | "SEND_PROMPT" | "OPEN_WIZARD" | "EXECUTE_CONFIRMED_ACTION" | "CANCEL_CONFIRMED_ACTION" | "DIAL_DIRECT" | "START_AI_CALL" | "SEND_SMS" | "SEND_WHATSAPP" | "COPY_TEXT" | "OPEN_TRAINING" | "BLOCK_NUMBER" | "UNBLOCK_NUMBER" | "DISMISS_ATTENTION" | "COMPLETE_NOTE"
    val targetId: Long? = null,
    val payload: String? = null,
    val extra: String? = null,
    val style: String = "default", // "default" | "primary" | "danger"
)

data class JarvisCardRow(
    val title: String,
    val subtitle: String = "",
    val badge: String = "",
    val phoneNumber: String = "",
    val primaryActionType: String? = null,
    val primaryActionLabel: String? = null,
    val primaryActionPayload: String? = null,
    val primaryActionTargetId: Long? = null,
    val primaryActionExtra: String? = null,
    val secondaryActionType: String? = null,
    val secondaryActionLabel: String? = null,
    val secondaryActionPayload: String? = null,
)

data class JarvisRichCard(
    val id: String,
    val kind: JarvisRichCardKind,
    val title: String,
    val subtitle: String = "",
    val badge: String = "",
    val rows: List<JarvisCardRow> = emptyList(),
    val primaryAction: JarvisQuickAction? = null,
    val secondaryAction: JarvisQuickAction? = null,
    val resolvedState: String? = null, // "CONFIRMED" | "CANCELLED" | null
)

data class JarvisTrainingRule(
    val id: Long,
    val category: TrainingCategory,
    val instruction: String,
    val examplePrompt: String = "",
    val idealBehavior: String = "",
    val appliesToLiveCalls: Boolean = category.appliesToLiveCallsByDefault,
    val enabled: Boolean = true,
    val hitCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class JarvisContactAlias(
    val id: Long,
    val alias: String,
    val contactName: String,
    val phoneNumber: String,
    val notes: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class JarvisChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val actionBadges: List<String> = emptyList(),
    val isError: Boolean = false,
    val listedContacts: List<ListedContactCandidate> = emptyList(),
    val quickActions: List<JarvisQuickAction> = emptyList(),
    val richCards: List<JarvisRichCard> = emptyList(),
    val toolTrace: List<String> = emptyList(),
    val feedbackVote: FeedbackVote = FeedbackVote.NONE,
    val feedbackNote: String? = null,
    val replyToPrompt: String? = null,
)

enum class GroupLanguage(val label: String, val promptDirective: String) {
    HINDI(
        label = "Hindi / Hinglish",
        promptDirective = "Speak primarily in natural conversational Hindi/Hinglish by default; switch to English naturally if the caller speaks English.",
    ),
    ENGLISH(
        label = "English",
        promptDirective = "Speak primarily in clear, natural English by default; switch to Hindi/Hinglish only if the caller prefers Hindi.",
    ),
    ADAPTIVE(
        label = "Adaptive",
        promptDirective = "Mirror whichever language (Hindi/Hinglish or English) the caller uses.",
    ),
}

enum class GroupCallAction(val label: String) {
    MODE_DEFAULT("Mode default"),
    RING_DIRECTLY("Ring directly"),
    SCREEN_FIRST("Screen with AI"),
}

enum class ReplyLength(val label: String, val directive: String) {
    ULTRA_BRIEF("Ultra-brief", "Keep every spoken reply to 1 ultra-crisp sentence (under ~15 words)."),
    BALANCED("Balanced", "Keep replies concise and natural (1 to 2 short sentences per turn)."),
    CONVERSATIONAL("Conversational", "Speak naturally in 1 to 3 relaxed sentences while staying on point."),
}

enum class AiDisclosureMode(val label: String, val directive: String) {
    ADAPTIVE("Adaptive", "Adapt intro naturally to the relationship: casual AI intro for Friends/College, polite personal assistant for Family/Faculties/Work, neutral gatekeeper for Unknown callers."),
    ALWAYS_UPFRONT("Upfront AI", "Always mention upfront that you are {owner}'s AI assistant on your opening line."),
    SUBTLE_ASSISTANT("Subtle assistant", "Introduce yourself simply as {owner}'s assistant helping with calls; honestly confirm you are an AI if the caller asks."),
}

data class AiPersonaProfile(
    val id: String,
    val name: String,
    val isLockedDefault: Boolean = false,
    val addressOwnerAs: String = "Sir",
    val ownerStylePrompt: String,
    val callerStylePrompt: String,
    val defaultLanguage: GroupLanguage = GroupLanguage.HINDI,
    val voiceName: String = "Charon",
    val toneTags: List<String> = emptyList(),
    val replyLength: ReplyLength = ReplyLength.BALANCED,
    val aiDisclosure: AiDisclosureMode = AiDisclosureMode.ADAPTIVE,
    val customCallerPersonaEnabled: Boolean = false,
    val customGreeting: String = "",
    val catchphrases: List<String> = emptyList(),
    val avoidRules: List<String> = emptyList(),
)

data class AiCallerGroup(
    val id: Long,
    val name: String,
    val defaultLanguage: GroupLanguage = GroupLanguage.HINDI,
    val tonePrompt: String = "",
    val handoffPriority: String = "normal", // "high" | "normal" | "strict"
    val modePolicies: Map<AssistantMode, GroupCallAction> = emptyMap(),
    val memberPhones: List<String> = emptyList(),
    val memberNames: List<String> = emptyList(),
    val assignedPersonaId: String? = null,
    val toneTags: List<String> = emptyList(),
    val replyLength: ReplyLength? = null,
    val aiDisclosure: AiDisclosureMode? = null,
    val customGreeting: String = "",
    val catchphrases: List<String> = emptyList(),
    val avoidRules: List<String> = emptyList(),
    val isBuiltInUnknown: Boolean = false,
)

data class AiContactPersonaOverride(
    val id: Long,
    val contactKey: String,
    val contactName: String,
    val phoneNumber: String = "",
    val assignedPersonaId: String? = null,
    val defaultLanguage: GroupLanguage? = null,
    val tonePrompt: String = "",
    val toneTags: List<String> = emptyList(),
    val replyLength: ReplyLength? = null,
    val aiDisclosure: AiDisclosureMode? = null,
    val customGreeting: String = "",
    val catchphrases: List<String> = emptyList(),
    val avoidRules: List<String> = emptyList(),
    val modePolicies: Map<AssistantMode, GroupCallAction> = emptyMap(),
)

data class ResolvedCallProfile(
    val persona: AiPersonaProfile,
    val sourceLabel: String,
    val contactOverride: AiContactPersonaOverride? = null,
    val callerGroup: AiCallerGroup? = null,
    val inferredRegisterHint: String? = null,
    val priorSummaries: List<String> = emptyList(),
)

data class ListedContactCandidate(
    val index: Int,
    val contactId: Long,
    val rawId: Long,
    val name: String,
    val phoneNumber: String,
)

/**
 * Hardware-backed encrypted local vault for persistent AI memories/rules, scheduled AI calls,
 * AI-handled call summaries + full transcripts, Jarvis chat history, persona library, and caller groups.
 *
 * Security & privacy design:
 *  - Encrypted with AndroidKeyStore AES-256-GCM before persisting to SharedPreferences
 *    (and excluded from Android cloud backup & device transfer).
 *  - Enforces strict caller/scope/time-window isolation in [filterMemoriesForCall] so private
 *    owner memories or contact-specific instructions NEVER leak to unverified/wrong callers.
 */
object AiVaultStore {
    const val DEFAULT_JARVIS_PERSONA_ID = "jarvis_default"
    const val UNKNOWN_GROUP_NAME = "Unknown"

    val availableToneTags = listOf(
        "Warm",
        "Witty",
        "Formal",
        "Casual",
        "Desi",
        "Respectful",
        "Crisp",
    )

    val DEFAULT_JARVIS_PERSONA = AiPersonaProfile(
        id = DEFAULT_JARVIS_PERSONA_ID,
        name = "Jarvis",
        isLockedDefault = true,
        addressOwnerAs = "Sir",
        ownerStylePrompt = "Classic MCU Iron Man Jarvis: dry British poise, subtle deadpan wit ('Right away, Sir', 'Consider it handled, Sir'), effortlessly sharp and loyal. Address the owner as Sir. Keep replies concise (1 to 3 crisp sentences). Chat naturally as a full personal assistant and proactively suggest helpful phone rules or mode switches when the owner mentions plans.",
        callerStylePrompt = "Warm, natural, socially sharp human-like representative answering {owner}'s phone. Talk naturally with callers first — NEVER interrogate them or ask 'kya kaam hai?' / 'leave a message' right on Turn 1. Match formality to relationship and mirror Hindi/Hinglish/English naturally.",
        defaultLanguage = GroupLanguage.HINDI,
        voiceName = "Charon",
        toneTags = listOf("Warm", "Witty", "Crisp"),
        replyLength = ReplyLength.BALANCED,
        aiDisclosure = AiDisclosureMode.ADAPTIVE,
        customCallerPersonaEnabled = true,
    )

    val DEFAULT_UNKNOWN_GROUP = AiCallerGroup(
        id = 999L,
        name = UNKNOWN_GROUP_NAME,
        defaultLanguage = GroupLanguage.ADAPTIVE,
        tonePrompt = "Calm, polite gatekeeper for {owner}. Protect {owner}'s location, personal details, and OTPs/PINs. Coordinate deliveries smoothly. If pushy spam or telemarketing, give one firm polite decline and hang up.",
        handoffPriority = "strict",
        modePolicies = mapOf(
            AssistantMode.BUSY to GroupCallAction.SCREEN_FIRST,
            AssistantMode.DRIVING to GroupCallAction.SCREEN_FIRST,
            AssistantMode.EXAM to GroupCallAction.SCREEN_FIRST,
        ),
        toneTags = listOf("Crisp", "Respectful"),
        replyLength = ReplyLength.ULTRA_BRIEF,
        aiDisclosure = AiDisclosureMode.ADAPTIVE,
        isBuiltInUnknown = true,
    )

    val COMMON_PERSONA_TEMPLATES = listOf(
        AiPersonaProfile(
            id = "friday_common",
            name = "Friday",
            isLockedDefault = false,
            addressOwnerAs = "Boss",
            ownerStylePrompt = "Upbeat, quick-witted Friday AI partner speaking crisp Hinglish with a touch of humor, addressing the owner as Boss.",
            callerStylePrompt = "Warm, friendly, cheerful smart friend handling calls smoothly in natural Hinglish or English.",
            defaultLanguage = GroupLanguage.HINDI,
            voiceName = "Aoede",
            toneTags = listOf("Warm", "Witty"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.ADAPTIVE,
        ),
        AiPersonaProfile(
            id = "executive_common",
            name = "Executive",
            isLockedDefault = false,
            addressOwnerAs = "Sir",
            ownerStylePrompt = "Crisp tactical executive assistant: concise, structured, zero fluff, mission-control clarity addressing the owner as Sir.",
            callerStylePrompt = "Polished, courteous executive assistant keeping calls crisp, structured, and polite.",
            defaultLanguage = GroupLanguage.ENGLISH,
            voiceName = "Kore",
            toneTags = listOf("Formal", "Crisp", "Respectful"),
            replyLength = ReplyLength.ULTRA_BRIEF,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
        ),
        AiPersonaProfile(
            id = "buddy_common",
            name = "Chill Buddy",
            isLockedDefault = false,
            addressOwnerAs = "Bro",
            ownerStylePrompt = "Relaxed, supportive friend speaking easy casual Hindi/Hinglish while getting tasks, schedules, and rules done fast.",
            callerStylePrompt = "Easygoing, relatable casual friend answering naturally in everyday Hinglish.",
            defaultLanguage = GroupLanguage.HINDI,
            voiceName = "Puck",
            toneTags = listOf("Casual", "Desi", "Warm"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.ADAPTIVE,
        ),
    )

    val COMMON_GROUP_TEMPLATES = listOf(
        AiCallerGroup(
            id = 1L,
            name = "Family",
            defaultLanguage = GroupLanguage.HINDI,
            tonePrompt = "Extra warm, respectful family tone in natural Hindi/Hinglish with Aap/Ji honorifics. Prioritize letting urgent family calls reach {owner}.",
            handoffPriority = "high",
            modePolicies = mapOf(
                AssistantMode.BUSY to GroupCallAction.RING_DIRECTLY,
                AssistantMode.EXAM to GroupCallAction.SCREEN_FIRST,
            ),
            toneTags = listOf("Warm", "Respectful"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
        ),
        AiCallerGroup(
            id = 2L,
            name = "College",
            defaultLanguage = GroupLanguage.HINDI,
            tonePrompt = "Casual, friendly college-mate vibe in natural Hinglish.",
            handoffPriority = "normal",
            toneTags = listOf("Casual", "Warm", "Desi"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.ADAPTIVE,
        ),
        AiCallerGroup(
            id = 3L,
            name = "Faculties",
            defaultLanguage = GroupLanguage.ENGLISH,
            tonePrompt = "Polite, respectful formal academic tone addressing them as Sir or Ma'am.",
            handoffPriority = "normal",
            modePolicies = mapOf(
                AssistantMode.LECTURE to GroupCallAction.SCREEN_FIRST,
                AssistantMode.EXAM to GroupCallAction.SCREEN_FIRST,
            ),
            toneTags = listOf("Formal", "Respectful", "Crisp"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
        ),
        AiCallerGroup(
            id = 4L,
            name = "Friends",
            defaultLanguage = GroupLanguage.HINDI,
            tonePrompt = "Friendly, casual smart-friend vibe in natural Hinglish.",
            handoffPriority = "normal",
            toneTags = listOf("Casual", "Witty", "Desi"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.ADAPTIVE,
        ),
        AiCallerGroup(
            id = 5L,
            name = "Relatives",
            defaultLanguage = GroupLanguage.HINDI,
            tonePrompt = "Warm, polite, respectful tone with Aap/Ji honorifics in Hindi.",
            handoffPriority = "normal",
            toneTags = listOf("Warm", "Respectful"),
            replyLength = ReplyLength.BALANCED,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
        ),
        AiCallerGroup(
            id = 6L,
            name = "Work",
            defaultLanguage = GroupLanguage.ENGLISH,
            tonePrompt = "Crisp, courteous, professional assistant tone.",
            handoffPriority = "normal",
            toneTags = listOf("Formal", "Crisp"),
            replyLength = ReplyLength.ULTRA_BRIEF,
            aiDisclosure = AiDisclosureMode.SUBTLE_ASSISTANT,
        ),
    )

    private const val PREFS_NAME = "phonexa_ai_vault_prefs"
    private const val KEY_MEMORIES = "vault_memories_v1"
    private const val KEY_SCHEDULES = "vault_schedules_v1"
    private const val KEY_CALL_RECORDS = "vault_call_records_v1"
    private const val KEY_CHAT_MESSAGES = "vault_jarvis_chat_v1"
    private const val KEY_PERSONAS = "vault_personas_v1"
    private const val KEY_ACTIVE_PERSONA_ID = "vault_active_persona_id_v1"
    private const val KEY_DEFAULT_JARVIS_VOICE = "vault_default_jarvis_voice_v1"
    private const val KEY_CALLER_GROUPS = "vault_caller_groups_v1"
    private const val KEY_CONTACT_OVERRIDES = "vault_contact_overrides_v1"
    private const val KEY_TRAINING_RULES = "vault_training_rules_v1"
    private const val KEY_CONTACT_ALIASES = "vault_contact_aliases_v1"
    private const val KEY_SETUP_WIZARD_DONE = "vault_setup_wizard_done_v1"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "phonexa_ai_vault_aes_v1"
    private const val ENC_PREFIX = "enc1:"
    private const val PLAIN_PREFIX = "plain1:"
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_BITS = 128

    private val idGenerator = AtomicLong(System.currentTimeMillis())

    private val _memories = MutableStateFlow<List<AiMemoryRule>>(emptyList())
    val memories: StateFlow<List<AiMemoryRule>> = _memories.asStateFlow()

    private val _scheduledCalls = MutableStateFlow<List<ScheduledAiCall>>(emptyList())
    val scheduledCalls: StateFlow<List<ScheduledAiCall>> = _scheduledCalls.asStateFlow()

    private val _callRecords = MutableStateFlow<List<AiCallRecord>>(emptyList())
    val callRecords: StateFlow<List<AiCallRecord>> = _callRecords.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<JarvisChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<JarvisChatMessage>> = _chatMessages.asStateFlow()

    private val _personas = MutableStateFlow<List<AiPersonaProfile>>(listOf(DEFAULT_JARVIS_PERSONA))
    val personas: StateFlow<List<AiPersonaProfile>> = _personas.asStateFlow()

    private val _activePersonaId = MutableStateFlow(DEFAULT_JARVIS_PERSONA_ID)
    val activePersonaId: StateFlow<String> = _activePersonaId.asStateFlow()

    private val _callerGroups = MutableStateFlow<List<AiCallerGroup>>(listOf(DEFAULT_UNKNOWN_GROUP))
    val callerGroups: StateFlow<List<AiCallerGroup>> = _callerGroups.asStateFlow()

    private val _contactOverrides = MutableStateFlow<List<AiContactPersonaOverride>>(emptyList())
    val contactOverrides: StateFlow<List<AiContactPersonaOverride>> = _contactOverrides.asStateFlow()

    private val _trainingRules = MutableStateFlow<List<JarvisTrainingRule>>(emptyList())
    val trainingRules: StateFlow<List<JarvisTrainingRule>> = _trainingRules.asStateFlow()

    private val _contactAliases = MutableStateFlow<List<JarvisContactAlias>>(emptyList())
    val contactAliases: StateFlow<List<JarvisContactAlias>> = _contactAliases.asStateFlow()

    private val _setupWizardCompleted = MutableStateFlow(false)
    val setupWizardCompleted: StateFlow<Boolean> = _setupWizardCompleted.asStateFlow()

    @Volatile
    private var lastListedContactsCache: List<ListedContactCandidate> = emptyList()

    private val _encryptedWithKeystore = MutableStateFlow(false)
    val encryptedWithKeystore: StateFlow<Boolean> = _encryptedWithKeystore.asStateFlow()

    private val lock = Any()

    @Volatile
    private var loaded = false

    private fun nextId(): Long {
        val now = System.currentTimeMillis()
        return idGenerator.updateAndGet { prev -> if (now > prev) now else prev + 1L }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val p = prefs(context)
            _memories.value = loadMemoriesInternal(p)
            _scheduledCalls.value = loadSchedulesInternal(p)
            _callRecords.value = loadCallRecordsInternal(p)
            _chatMessages.value = loadChatMessagesInternal(p)
            val loadedPersonas = loadPersonasInternal(p)
            _personas.value = ensureDefaultPersonaPresent(loadedPersonas)
            val storedActive = p.getString(KEY_ACTIVE_PERSONA_ID, DEFAULT_JARVIS_PERSONA_ID).orEmpty()
            _activePersonaId.value = _personas.value.firstOrNull { it.id == storedActive }?.id ?: DEFAULT_JARVIS_PERSONA_ID
            _callerGroups.value = ensureBuiltInUnknownGroup(loadCallerGroupsInternal(p))
            _contactOverrides.value = loadContactOverridesInternal(p)
            _trainingRules.value = loadTrainingRulesInternal(p)
            _contactAliases.value = loadContactAliasesInternal(p)
            _setupWizardCompleted.value = p.getBoolean(KEY_SETUP_WIZARD_DONE, false)
            _encryptedWithKeystore.value = isKeystoreAvailable()
            loaded = true
        }
    }

    internal fun reloadForTest(context: Context) {
        synchronized(lock) {
            loaded = false
        }
        ensureLoaded(context)
    }

    internal fun resetForTest(context: Context) {
        synchronized(lock) {
            prefs(context).edit().clear().commit()
            _memories.value = emptyList()
            _scheduledCalls.value = emptyList()
            _callRecords.value = emptyList()
            _chatMessages.value = emptyList()
            _personas.value = listOf(DEFAULT_JARVIS_PERSONA)
            _activePersonaId.value = DEFAULT_JARVIS_PERSONA_ID
            _callerGroups.value = listOf(DEFAULT_UNKNOWN_GROUP)
            _contactOverrides.value = emptyList()
            _trainingRules.value = emptyList()
            _contactAliases.value = emptyList()
            _setupWizardCompleted.value = false
            lastListedContactsCache = emptyList()
            loaded = false
        }
        ensureLoaded(context)
    }

    fun markSetupWizardCompleted(context: Context, completed: Boolean = true) {
        ensureLoaded(context)
        synchronized(lock) {
            _setupWizardCompleted.value = completed
            prefs(context).edit().putBoolean(KEY_SETUP_WIZARD_DONE, completed).apply()
        }
    }

    fun setLastListedContacts(list: List<ListedContactCandidate>) {
        lastListedContactsCache = list
    }

    fun getLastListedContacts(): List<ListedContactCandidate> = lastListedContactsCache

    // -------------------------------------------------------------------------
    // Persona Library (Default Jarvis Locked + Custom Multi-Persona Support)
    // -------------------------------------------------------------------------

    private fun ensureDefaultPersonaPresent(list: List<AiPersonaProfile>): List<AiPersonaProfile> {
        val others = list.filterNot { it.id == DEFAULT_JARVIS_PERSONA_ID }
        return listOf(DEFAULT_JARVIS_PERSONA) + others
    }

    fun getActivePersona(context: Context): AiPersonaProfile {
        ensureLoaded(context)
        val activeId = _activePersonaId.value
        return _personas.value.firstOrNull { it.id == activeId } ?: DEFAULT_JARVIS_PERSONA
    }

    /**
     * Resolves the single authoritative Gemini voice name used everywhere for [persona]
     * (in-call screening, Self Call, Persona Studio display/preview, and Settings).
     * Locked default Jarvis inherits the user's configured in-call default voice ("Charon" by default),
     * while custom personas use their own saved voice falling back to that default.
     */
    fun effectiveVoiceName(context: Context, persona: AiPersonaProfile? = null): String {
        val resolved = persona ?: getActivePersona(context)
        val fallbackVoice = AiSettingsStore.ensureLoaded(context).voiceName
            .trim()
            .ifEmpty { AiSettingsStore.IN_CALL_DEFAULT_VOICE }
        return if (resolved.isLockedDefault) {
            fallbackVoice
        } else {
            resolved.voiceName.trim().ifEmpty { fallbackVoice }
        }
    }

    private fun ensureBuiltInUnknownGroup(list: List<AiCallerGroup>): List<AiCallerGroup> {
        val hasUnknown = list.any { it.isBuiltInUnknown || it.name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true) }
        val normalized = list.map {
            if (it.name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true) && !it.isBuiltInUnknown) {
                it.copy(isBuiltInUnknown = true)
            } else {
                it
            }
        }
        return if (hasUnknown) normalized else listOf(DEFAULT_UNKNOWN_GROUP) + normalized
    }

    fun createOrUpdatePersona(
        context: Context,
        name: String,
        ownerStylePrompt: String,
        callerStylePrompt: String = "Warm, friendly smart-friend vibe in natural Hindi/Hinglish or English.",
        defaultLanguage: GroupLanguage = GroupLanguage.HINDI,
        addressOwnerAs: String = "Sir",
        voiceName: String = "Charon",
        activateNow: Boolean = true,
        toneTags: List<String> = emptyList(),
        replyLength: ReplyLength = ReplyLength.BALANCED,
        aiDisclosure: AiDisclosureMode = AiDisclosureMode.ADAPTIVE,
        customCallerPersonaEnabled: Boolean = false,
        customGreeting: String = "",
        catchphrases: List<String> = emptyList(),
        avoidRules: List<String> = emptyList(),
        explicitId: String? = null,
    ): AiPersonaProfile {
        ensureLoaded(context)
        val cleanName = name.trim().ifEmpty { "Custom AI" }
        val existing = _personas.value.firstOrNull {
            !it.isLockedDefault && (
                (explicitId != null && it.id == explicitId) ||
                    it.name.equals(cleanName, ignoreCase = true)
                )
        }
        val cleanId = existing?.id ?: explicitId?.takeIf { it.isNotBlank() && it != DEFAULT_JARVIS_PERSONA_ID } ?: if (cleanName.equals("Jarvis", ignoreCase = true)) {
            "persona_jarvis_${nextId()}"
        } else {
            "persona_${cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { nextId().toString() }}"
        }
        val cleanOwnerStyle = ownerStylePrompt.trim().ifEmpty { DEFAULT_JARVIS_PERSONA.ownerStylePrompt }
        val cleanCallerStyle = if (customCallerPersonaEnabled) {
            callerStylePrompt.trim().ifEmpty { cleanOwnerStyle }
        } else {
            callerStylePrompt.trim().ifEmpty { cleanOwnerStyle }
        }
        val profile = AiPersonaProfile(
            id = cleanId,
            name = cleanName,
            isLockedDefault = false,
            addressOwnerAs = addressOwnerAs.trim().ifEmpty { "Sir" },
            ownerStylePrompt = cleanOwnerStyle,
            callerStylePrompt = cleanCallerStyle,
            defaultLanguage = defaultLanguage,
            voiceName = voiceName.trim().ifEmpty { "Charon" },
            toneTags = toneTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            replyLength = replyLength,
            aiDisclosure = aiDisclosure,
            customCallerPersonaEnabled = customCallerPersonaEnabled,
            customGreeting = customGreeting.trim(),
            catchphrases = catchphrases.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            avoidRules = avoidRules.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        )
        synchronized(lock) {
            val withoutSame = _personas.value.filterNot { it.id == profile.id }
            val next = ensureDefaultPersonaPresent(withoutSame + profile)
            _personas.value = next
            persistPersonas(prefs(context), next)
        }
        if (activateNow) {
            switchActivePersona(context, profile.id)
        }
        return profile
    }

    fun importPersonaTemplates(context: Context, templateIds: Set<String>): List<AiPersonaProfile> {
        ensureLoaded(context)
        if (templateIds.isEmpty()) return emptyList()
        val chosen = COMMON_PERSONA_TEMPLATES.filter { it.id in templateIds }
        if (chosen.isEmpty()) return emptyList()
        synchronized(lock) {
            val map = _personas.value.associateBy { it.id }.toMutableMap()
            chosen.forEach { tpl -> map[tpl.id] = tpl }
            val next = ensureDefaultPersonaPresent(map.values.toList())
            _personas.value = next
            persistPersonas(prefs(context), next)
        }
        return chosen
    }

    fun switchActivePersona(context: Context, idOrName: String): AiPersonaProfile? {
        ensureLoaded(context)
        val q = idOrName.trim()
        val target = _personas.value.firstOrNull {
            it.id.equals(q, ignoreCase = true) || it.name.equals(q, ignoreCase = true)
        } ?: if (q.equals("default", ignoreCase = true)) DEFAULT_JARVIS_PERSONA else null
        if (target == null) return null

        synchronized(lock) {
            _activePersonaId.value = target.id
            prefs(context).edit().putString(KEY_ACTIVE_PERSONA_ID, target.id).apply()
        }
        val curSettings = AiSettingsStore.ensureLoaded(context)
        val resolvedVoice = if (target.isLockedDefault) {
            prefs(context).getString(KEY_DEFAULT_JARVIS_VOICE, null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: target.voiceName
        } else {
            target.voiceName
        }
        AiSettingsStore.updatePersona(
            context = context,
            assistantName = target.name,
            ownerName = curSettings.ownerName,
            voiceName = resolvedVoice,
            customInstructions = target.ownerStylePrompt,
        )
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
        return target
    }

    fun resetToDefaultPersona(context: Context): AiPersonaProfile {
        prefs(context).edit().remove(KEY_DEFAULT_JARVIS_VOICE).apply()
        return switchActivePersona(context, DEFAULT_JARVIS_PERSONA_ID) ?: DEFAULT_JARVIS_PERSONA
    }

    /**
     * Updates the selected Gemini voice for both the active persona (including default Jarvis
     * via `KEY_DEFAULT_JARVIS_VOICE`) and the global default setting so voice changes take
     * effect immediately on calls & Self Call and persist across persona switches.
     */
    fun updateActivePersonaVoice(context: Context, voiceName: String): String {
        ensureLoaded(context)
        val clean = AiSettingsStore.voiceOptionFor(voiceName).id
        val active = getActivePersona(context)
        if (active.isLockedDefault) {
            prefs(context).edit().putString(KEY_DEFAULT_JARVIS_VOICE, clean).apply()
        } else {
            synchronized(lock) {
                val next = ensureDefaultPersonaPresent(
                    _personas.value.map {
                        if (it.id == active.id) it.copy(voiceName = clean) else it
                    },
                )
                _personas.value = next
                persistPersonas(prefs(context), next)
            }
        }
        AiSettingsStore.updateVoice(context, clean)
        return clean
    }

    fun deletePersona(context: Context, idOrName: String): Boolean {
        ensureLoaded(context)
        val q = idOrName.trim()
        val target = _personas.value.firstOrNull {
            it.id.equals(q, ignoreCase = true) || it.name.equals(q, ignoreCase = true)
        } ?: return false
        if (target.isLockedDefault) return false

        var switchedToDefault = false
        synchronized(lock) {
            val next = ensureDefaultPersonaPresent(_personas.value.filterNot { it.id == target.id })
            _personas.value = next
            persistPersonas(prefs(context), next)
            if (_activePersonaId.value == target.id) {
                switchedToDefault = true
            }
        }
        if (switchedToDefault) {
            resetToDefaultPersona(context)
        }
        return true
    }

    // -------------------------------------------------------------------------
    // Caller Groups (Language, Tone, Mode Policies, Members)
    // -------------------------------------------------------------------------

    fun upsertCallerGroup(
        context: Context,
        name: String,
        defaultLanguage: GroupLanguage? = null,
        tonePrompt: String? = null,
        handoffPriority: String? = null,
        modePolicies: Map<AssistantMode, GroupCallAction>? = null,
        assignedPersonaId: String? = null,
        clearAssignedPersona: Boolean = false,
        toneTags: List<String>? = null,
        replyLength: ReplyLength? = null,
        clearReplyLength: Boolean = false,
        aiDisclosure: AiDisclosureMode? = null,
        clearAiDisclosure: Boolean = false,
        customGreeting: String? = null,
        catchphrases: List<String>? = null,
        avoidRules: List<String>? = null,
    ): AiCallerGroup {
        ensureLoaded(context)
        val cleanName = name.trim().ifEmpty { "Group" }
        var result: AiCallerGroup
        synchronized(lock) {
            val existing = _callerGroups.value.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            val mergedPolicies = if (modePolicies != null) {
                (existing?.modePolicies.orEmpty()) + modePolicies
            } else {
                existing?.modePolicies.orEmpty()
            }
            val tpl = if (cleanName.equals(UNKNOWN_GROUP_NAME, ignoreCase = true)) {
                DEFAULT_UNKNOWN_GROUP
            } else {
                COMMON_GROUP_TEMPLATES.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            }
            val resolvedPersonaId = when {
                clearAssignedPersona -> null
                assignedPersonaId != null -> assignedPersonaId.trim().takeIf { it.isNotEmpty() }
                else -> existing?.assignedPersonaId ?: tpl?.assignedPersonaId
            }
            result = if (existing != null) {
                existing.copy(
                    name = existing.name,
                    defaultLanguage = defaultLanguage ?: existing.defaultLanguage,
                    tonePrompt = tonePrompt?.trim() ?: existing.tonePrompt,
                    handoffPriority = handoffPriority?.trim()?.takeIf { it.isNotEmpty() } ?: existing.handoffPriority,
                    modePolicies = mergedPolicies,
                    assignedPersonaId = resolvedPersonaId,
                    toneTags = toneTags?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing.toneTags,
                    replyLength = if (clearReplyLength) null else replyLength ?: existing.replyLength,
                    aiDisclosure = if (clearAiDisclosure) null else aiDisclosure ?: existing.aiDisclosure,
                    customGreeting = customGreeting?.trim() ?: existing.customGreeting,
                    catchphrases = catchphrases?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing.catchphrases,
                    avoidRules = avoidRules?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing.avoidRules,
                    isBuiltInUnknown = existing.isBuiltInUnknown || existing.name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true),
                )
            } else {
                AiCallerGroup(
                    id = if (tpl == DEFAULT_UNKNOWN_GROUP) DEFAULT_UNKNOWN_GROUP.id else nextId(),
                    name = tpl?.name ?: cleanName,
                    defaultLanguage = defaultLanguage ?: tpl?.defaultLanguage ?: GroupLanguage.HINDI,
                    tonePrompt = tonePrompt?.trim() ?: tpl?.tonePrompt.orEmpty(),
                    handoffPriority = handoffPriority?.trim()?.takeIf { it.isNotEmpty() } ?: tpl?.handoffPriority ?: "normal",
                    modePolicies = modePolicies ?: tpl?.modePolicies.orEmpty(),
                    assignedPersonaId = resolvedPersonaId,
                    toneTags = toneTags?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: tpl?.toneTags.orEmpty(),
                    replyLength = replyLength ?: tpl?.replyLength,
                    aiDisclosure = aiDisclosure ?: tpl?.aiDisclosure,
                    customGreeting = customGreeting?.trim() ?: tpl?.customGreeting.orEmpty(),
                    catchphrases = catchphrases?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: tpl?.catchphrases.orEmpty(),
                    avoidRules = avoidRules?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: tpl?.avoidRules.orEmpty(),
                    isBuiltInUnknown = cleanName.equals(UNKNOWN_GROUP_NAME, ignoreCase = true),
                )
            }
            val next = ensureBuiltInUnknownGroup(
                _callerGroups.value.filterNot { it.id == result.id || it.name.equals(cleanName, ignoreCase = true) } + result,
            )
            _callerGroups.value = next
            persistCallerGroups(prefs(context), next)
        }
        return result
    }

    fun importGroupTemplates(
        context: Context,
        groupNames: Set<String>,
        familyRingInBusy: Boolean = true,
        facultiesFormalEnglish: Boolean = true,
    ): List<AiCallerGroup> {
        ensureLoaded(context)
        val imported = mutableListOf<AiCallerGroup>()
        val lowerWanted = groupNames.map { it.trim().lowercase() }.toSet()
        for (tpl in COMMON_GROUP_TEMPLATES) {
            if (tpl.name.lowercase() !in lowerWanted) continue
            val policies = when {
                tpl.name.equals("Family", ignoreCase = true) -> {
                    val busyAction = if (familyRingInBusy) GroupCallAction.RING_DIRECTLY else GroupCallAction.SCREEN_FIRST
                    mapOf(AssistantMode.BUSY to busyAction, AssistantMode.EXAM to GroupCallAction.SCREEN_FIRST)
                }
                else -> tpl.modePolicies
            }
            val lang = if (tpl.name.equals("Faculties", ignoreCase = true) && !facultiesFormalEnglish) {
                GroupLanguage.HINDI
            } else {
                tpl.defaultLanguage
            }
            imported.add(
                upsertCallerGroup(
                    context = context,
                    name = tpl.name,
                    defaultLanguage = lang,
                    tonePrompt = tpl.tonePrompt,
                    handoffPriority = tpl.handoffPriority,
                    modePolicies = policies,
                ),
            )
        }
        return imported
    }

    fun addMembersToGroup(
        context: Context,
        groupName: String,
        members: List<Pair<String, String>>,
        defaultLanguage: GroupLanguage? = null,
        tonePrompt: String? = null,
    ): AiCallerGroup {
        ensureLoaded(context)
        val base = upsertCallerGroup(
            context = context,
            name = groupName,
            defaultLanguage = defaultLanguage,
            tonePrompt = tonePrompt,
        )
        synchronized(lock) {
            val phoneMap = LinkedHashMap<String, String>()
            base.memberPhones.forEach { ph ->
                val d = normalizedDigitsLast10(ph)
                if (d.isNotEmpty()) phoneMap[d] = ph
            }
            val nameSet = LinkedHashSet<String>(base.memberNames)
            for ((memberName, memberPhone) in members) {
                val cleanN = memberName.trim()
                val cleanP = memberPhone.trim()
                if (cleanN.isNotEmpty()) nameSet.add(cleanN)
                val d = normalizedDigitsLast10(cleanP)
                if (d.length >= 3) phoneMap[d] = cleanP
            }
            val updated = base.copy(
                memberPhones = phoneMap.values.toList(),
                memberNames = nameSet.toList(),
            )
            val next = _callerGroups.value.map { if (it.id == updated.id) updated else it }
            _callerGroups.value = next
            persistCallerGroups(prefs(context), next)
            return updated
        }
    }

    fun removeMembersFromGroup(
        context: Context,
        groupName: String,
        memberNamesOrPhones: List<String>,
    ): AiCallerGroup? {
        ensureLoaded(context)
        val cleanName = groupName.trim()
        synchronized(lock) {
            val existing = _callerGroups.value.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
                ?: return null
            val targetsLower = memberNamesOrPhones.map { it.trim().lowercase() }.toSet()
            val targetDigits = memberNamesOrPhones.map { normalizedDigitsLast10(it) }.filter { it.length >= 3 }.toSet()
            val updated = existing.copy(
                memberNames = existing.memberNames.filterNot { it.trim().lowercase() in targetsLower },
                memberPhones = existing.memberPhones.filterNot {
                    val d = normalizedDigitsLast10(it)
                    it.trim().lowercase() in targetsLower || (d.length >= 3 && d in targetDigits)
                },
            )
            val next = _callerGroups.value.map { if (it.id == updated.id) updated else it }
            _callerGroups.value = next
            persistCallerGroups(prefs(context), next)
            return updated
        }
    }

    fun deleteCallerGroup(context: Context, groupName: String): Boolean {
        ensureLoaded(context)
        val q = groupName.trim()
        if (q.equals(UNKNOWN_GROUP_NAME, ignoreCase = true)) {
            return false
        }
        synchronized(lock) {
            val before = _callerGroups.value.size
            val next = ensureBuiltInUnknownGroup(
                _callerGroups.value.filterNot { it.name.equals(q, ignoreCase = true) && !it.isBuiltInUnknown },
            )
            if (next.size == before) return false
            _callerGroups.value = next
            persistCallerGroups(prefs(context), next)
            return true
        }
    }

    fun findGroupForCaller(
        groups: List<AiCallerGroup>,
        callerName: String?,
        callerNumber: String?,
        androidGroupTitles: List<String> = emptyList(),
    ): AiCallerGroup? {
        val customGroups = groups.filterNot { it.isBuiltInUnknown || it.name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true) }
        if (customGroups.isEmpty()) return null
        val digits10 = normalizedDigitsLast10(callerNumber)
        if (digits10.length >= 7) {
            customGroups.firstOrNull { g ->
                g.memberPhones.any { mp -> normalizedDigitsLast10(mp) == digits10 }
            }?.let { return it }
        }
        val cleanName = callerName?.trim()?.lowercase().orEmpty()
        if (cleanName.isNotEmpty() && !AiSettingsStore.isLikelyPhoneOrUnknown(callerName)) {
            customGroups.firstOrNull { g ->
                g.memberNames.any { mn -> mn.trim().equals(cleanName, ignoreCase = true) }
            }?.let { return it }
        }
        if (androidGroupTitles.isNotEmpty()) {
            val androidLower = androidGroupTitles.map { it.trim().lowercase() }.toSet()
            customGroups.firstOrNull { g -> g.name.trim().lowercase() in androidLower }?.let { return it }
        }
        return null
    }

    fun shouldBypassAutoAnswerForGroup(
        group: AiCallerGroup?,
        activeMode: AssistantMode,
    ): Boolean = group?.modePolicies?.get(activeMode) == GroupCallAction.RING_DIRECTLY

    // -------------------------------------------------------------------------
    // Per-Contact Persona Overrides & 3-Tier Resolution (Contact -> Group -> Global)
    // -------------------------------------------------------------------------

    internal fun buildContactOverrideKey(contactName: String?, phoneNumber: String?): String {
        val d10 = normalizedDigitsLast10(phoneNumber)
        if (d10.length >= 7) return "num:$d10"
        val cleanName = contactName?.trim()?.lowercase().orEmpty()
        return if (cleanName.isNotEmpty()) "name:$cleanName" else ""
    }

    fun findContactOverride(
        overrides: List<AiContactPersonaOverride>,
        contactName: String?,
        phoneNumber: String?,
    ): AiContactPersonaOverride? {
        if (overrides.isEmpty()) return null
        val d10 = normalizedDigitsLast10(phoneNumber)
        if (d10.length >= 7) {
            overrides.firstOrNull { ov ->
                ov.contactKey == "num:$d10" || normalizedDigitsLast10(ov.phoneNumber) == d10
            }?.let { return it }
        }
        val cleanName = contactName?.trim()?.lowercase().orEmpty()
        if (cleanName.isNotEmpty() && !AiSettingsStore.isLikelyPhoneOrUnknown(contactName)) {
            overrides.firstOrNull { ov ->
                ov.contactName.trim().equals(cleanName, ignoreCase = true) || ov.contactKey == "name:$cleanName"
            }?.let { return it }
        }
        return null
    }

    fun upsertContactOverride(
        context: Context,
        contactName: String,
        phoneNumber: String,
        assignedPersonaId: String? = null,
        clearAssignedPersona: Boolean = false,
        defaultLanguage: GroupLanguage? = null,
        clearDefaultLanguage: Boolean = false,
        tonePrompt: String? = null,
        toneTags: List<String>? = null,
        replyLength: ReplyLength? = null,
        clearReplyLength: Boolean = false,
        aiDisclosure: AiDisclosureMode? = null,
        clearAiDisclosure: Boolean = false,
        customGreeting: String? = null,
        catchphrases: List<String>? = null,
        avoidRules: List<String>? = null,
        modePolicies: Map<AssistantMode, GroupCallAction>? = null,
    ): AiContactPersonaOverride {
        ensureLoaded(context)
        val cleanName = contactName.trim().ifEmpty { phoneNumber.trim().ifEmpty { "Contact" } }
        val cleanPhone = phoneNumber.trim()
        val key = buildContactOverrideKey(cleanName, cleanPhone)
        var result: AiContactPersonaOverride
        synchronized(lock) {
            val existing = findContactOverride(_contactOverrides.value, cleanName, cleanPhone)
            val resolvedPersonaId = when {
                clearAssignedPersona -> null
                assignedPersonaId != null -> assignedPersonaId.trim().takeIf { it.isNotEmpty() }
                else -> existing?.assignedPersonaId
            }
            result = AiContactPersonaOverride(
                id = existing?.id ?: nextId(),
                contactKey = existing?.contactKey ?: key,
                contactName = cleanName,
                phoneNumber = cleanPhone.ifEmpty { existing?.phoneNumber.orEmpty() },
                assignedPersonaId = resolvedPersonaId,
                defaultLanguage = if (clearDefaultLanguage) null else defaultLanguage ?: existing?.defaultLanguage,
                tonePrompt = tonePrompt?.trim() ?: existing?.tonePrompt.orEmpty(),
                toneTags = toneTags?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing?.toneTags.orEmpty(),
                replyLength = if (clearReplyLength) null else replyLength ?: existing?.replyLength,
                aiDisclosure = if (clearAiDisclosure) null else aiDisclosure ?: existing?.aiDisclosure,
                customGreeting = customGreeting?.trim() ?: existing?.customGreeting.orEmpty(),
                catchphrases = catchphrases?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing?.catchphrases.orEmpty(),
                avoidRules = avoidRules?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: existing?.avoidRules.orEmpty(),
                modePolicies = modePolicies ?: existing?.modePolicies.orEmpty(),
            )
            val next = _contactOverrides.value.filterNot { it.id == result.id || (key.isNotEmpty() && it.contactKey == key) } + result
            _contactOverrides.value = next
            persistContactOverrides(prefs(context), next)
        }
        return result
    }

    fun clearContactOverride(context: Context, contactName: String?, phoneNumber: String?): Boolean {
        ensureLoaded(context)
        synchronized(lock) {
            val existing = findContactOverride(_contactOverrides.value, contactName, phoneNumber) ?: return false
            val next = _contactOverrides.value.filterNot { it.id == existing.id }
            _contactOverrides.value = next
            persistContactOverrides(prefs(context), next)
            return true
        }
    }

    fun inferSocialRegisterCue(callerName: String?, hasExplicitOverride: Boolean): String? {
        if (hasExplicitOverride) return null
        if (callerName.isNullOrBlank() || AiSettingsStore.isLikelyPhoneOrUnknown(callerName)) return null
        val lower = " ${callerName.trim().lowercase()} "
        val elderCues = listOf(" mom ", " maa ", " ammi ", " mummy ", " papa ", " dad ", " abbu ", " dadi ", " dada ", " nani ", " nana ", " uncle ", " aunty ", " auntie ", " chacha ", " mama ", " mami ", " bua ", " phuphi ", " bhaiya ", " didi ")
        if (elderCues.any { lower.contains(it) }) {
            return "Family/elder contact detected from name: speak warmly with respectful Hindi/Hinglish honorifics ('Aap', 'Ji') and never use casual buddy slang."
        }
        val academicOrWorkCues = listOf(" prof", " dr.", " dr ", " sir", " ma'am", " madam", " dean", " hod", " principal", " teacher")
        if (academicOrWorkCues.any { lower.contains(it) }) {
            return "Academic/senior contact detected from name: maintain polite, formal demeanor addressing them respectfully as Sir or Ma'am."
        }
        return null
    }

    fun findRecentSummariesForVerifiedCaller(
        records: List<AiCallRecord>,
        callerName: String?,
        callerNumber: String?,
        isSavedContact: Boolean,
        maxItems: Int = 2,
    ): List<String> {
        if (!isSavedContact || records.isEmpty()) return emptyList()
        val callerDigits10 = normalizedDigitsLast10(callerNumber)
        val cleanName = callerName?.trim()?.lowercase().orEmpty()
        return records
            .asSequence()
            .filter { it.direction != "self" && it.shortSummary.isNotBlank() }
            .filter { rec ->
                val recDigits10 = normalizedDigitsLast10(rec.phoneNumber)
                val phoneMatch = callerDigits10.length >= 7 && recDigits10.length >= 7 && callerDigits10 == recDigits10
                val nameMatch = cleanName.isNotEmpty() && !AiSettingsStore.isLikelyPhoneOrUnknown(callerName) &&
                    rec.callerName.trim().equals(cleanName, ignoreCase = true)
                phoneMatch || nameMatch
            }
            .take(maxItems)
            .map { rec -> rec.shortSummary.trim() }
            .toList()
    }

    fun resolveEffectiveCallProfile(
        context: Context,
        callerName: String?,
        callerNumber: String?,
        isSavedContact: Boolean,
        androidGroupTitles: List<String> = emptyList(),
    ): ResolvedCallProfile {
        ensureLoaded(context)
        val personasList = _personas.value
        val globalPersona = getActivePersona(context)
        val contactOv = if (isSavedContact) {
            findContactOverride(_contactOverrides.value, callerName, callerNumber)
        } else {
            null
        }
        val explicitGroup = if (isSavedContact) {
            findGroupForCaller(_callerGroups.value, callerName, callerNumber, androidGroupTitles)
        } else {
            null
        }
        val effectiveGroup = explicitGroup ?: if (!isSavedContact) {
            _callerGroups.value.firstOrNull { it.isBuiltInUnknown || it.name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true) }
                ?: DEFAULT_UNKNOWN_GROUP
        } else {
            null
        }

        val contactPersona = contactOv?.assignedPersonaId?.let { pid ->
            personasList.firstOrNull { it.id == pid || it.name.equals(pid, ignoreCase = true) }
        }
        val groupPersona = effectiveGroup?.assignedPersonaId?.let { pid ->
            personasList.firstOrNull { it.id == pid || it.name.equals(pid, ignoreCase = true) }
        }

        val winningPersona = contactPersona ?: groupPersona ?: globalPersona
        val sourceLabel = when {
            contactOv != null && (contactPersona != null || contactOv.tonePrompt.isNotBlank() || contactOv.toneTags.isNotEmpty() || contactOv.customGreeting.isNotBlank()) ->
                "Custom: ${winningPersona.name}"
            effectiveGroup != null && groupPersona != null ->
                "Inherited: ${effectiveGroup.name} • ${winningPersona.name}"
            effectiveGroup != null ->
                "Inherited: ${effectiveGroup.name} • ${globalPersona.name}"
            else ->
                "Inherited: Global • ${globalPersona.name}"
        }
        val hasExplicitToneOrGroup = (contactOv != null) || (explicitGroup != null)
        val registerHint = if (isSavedContact) inferSocialRegisterCue(callerName, hasExplicitToneOrGroup) else null
        val continuity = findRecentSummariesForVerifiedCaller(
            records = _callRecords.value,
            callerName = callerName,
            callerNumber = callerNumber,
            isSavedContact = isSavedContact,
        )
        return ResolvedCallProfile(
            persona = winningPersona,
            sourceLabel = sourceLabel,
            contactOverride = contactOv,
            callerGroup = effectiveGroup,
            inferredRegisterHint = registerHint,
            priorSummaries = continuity,
        )
    }

    // -------------------------------------------------------------------------
    // Sanitized JSON Import / Export (Zero Personal Data Leaks)
    // -------------------------------------------------------------------------

    private fun sanitizeTemplateText(text: String, ownerNameToStrip: String): String {
        val cleanOwner = ownerNameToStrip.trim()
        var out = text.trim()
        if (cleanOwner.length >= 2) {
            out = out.replace(Regex("""\b${Regex.escape(cleanOwner)}\b""", RegexOption.IGNORE_CASE), "{owner}")
        }
        return out
    }

    fun exportPersonaPresetJson(persona: AiPersonaProfile, ownerNameToStrip: String = ""): String {
        return JSONObject()
            .put("type", "callpilot_persona_v1")
            .put("name", persona.name)
            .put("addressOwnerAs", persona.addressOwnerAs)
            .put("ownerStylePrompt", sanitizeTemplateText(persona.ownerStylePrompt, ownerNameToStrip))
            .put("callerStylePrompt", sanitizeTemplateText(persona.callerStylePrompt, ownerNameToStrip))
            .put("defaultLanguage", persona.defaultLanguage.name)
            .put("voiceName", persona.voiceName)
            .put("toneTags", JSONArray(persona.toneTags))
            .put("replyLength", persona.replyLength.name)
            .put("aiDisclosure", persona.aiDisclosure.name)
            .put("customCallerPersonaEnabled", persona.customCallerPersonaEnabled)
            .put("customGreeting", sanitizeTemplateText(persona.customGreeting, ownerNameToStrip))
            .put("catchphrases", JSONArray(persona.catchphrases.map { sanitizeTemplateText(it, ownerNameToStrip) }))
            .put("avoidRules", JSONArray(persona.avoidRules.map { sanitizeTemplateText(it, ownerNameToStrip) }))
            .toString(2)
    }

    fun importPersonaPresetJson(context: Context, rawJson: String, activateNow: Boolean = false): AiPersonaProfile? {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
        val name = obj.optString("name", "").trim()
        val ownerStyle = obj.optString("ownerStylePrompt", "").trim()
        if (name.isEmpty() || ownerStyle.isEmpty()) return null
        val lang = runCatching { GroupLanguage.valueOf(obj.optString("defaultLanguage")) }.getOrDefault(GroupLanguage.HINDI)
        val replyLen = runCatching { ReplyLength.valueOf(obj.optString("replyLength")) }.getOrDefault(ReplyLength.BALANCED)
        val disclosure = runCatching { AiDisclosureMode.valueOf(obj.optString("aiDisclosure")) }.getOrDefault(AiDisclosureMode.ADAPTIVE)
        val tones = optStringList(obj, "toneTags")
        val phrases = optStringList(obj, "catchphrases")
        val avoids = optStringList(obj, "avoidRules")
        return createOrUpdatePersona(
            context = context,
            name = name,
            ownerStylePrompt = ownerStyle,
            callerStylePrompt = obj.optString("callerStylePrompt", ownerStyle).ifBlank { ownerStyle },
            defaultLanguage = lang,
            addressOwnerAs = obj.optString("addressOwnerAs", "Sir").ifBlank { "Sir" },
            voiceName = obj.optString("voiceName", "Charon").ifBlank { "Charon" },
            activateNow = activateNow,
            toneTags = tones,
            replyLength = replyLen,
            aiDisclosure = disclosure,
            customCallerPersonaEnabled = obj.optBoolean("customCallerPersonaEnabled", false),
            customGreeting = obj.optString("customGreeting", ""),
            catchphrases = phrases,
            avoidRules = avoids,
        )
    }

    fun exportGroupPresetJson(group: AiCallerGroup, ownerNameToStrip: String = ""): String {
        val policiesObj = JSONObject()
        group.modePolicies.forEach { (mode, action) -> policiesObj.put(mode.name, action.name) }
        return JSONObject()
            .put("type", "callpilot_group_v1")
            .put("name", group.name)
            .put("defaultLanguage", group.defaultLanguage.name)
            .put("tonePrompt", sanitizeTemplateText(group.tonePrompt, ownerNameToStrip))
            .put("handoffPriority", group.handoffPriority)
            .put("modePolicies", policiesObj)
            .put("toneTags", JSONArray(group.toneTags))
            .apply {
                group.replyLength?.let { put("replyLength", it.name) }
                group.aiDisclosure?.let { put("aiDisclosure", it.name) }
            }
            .put("customGreeting", sanitizeTemplateText(group.customGreeting, ownerNameToStrip))
            .put("catchphrases", JSONArray(group.catchphrases.map { sanitizeTemplateText(it, ownerNameToStrip) }))
            .put("avoidRules", JSONArray(group.avoidRules.map { sanitizeTemplateText(it, ownerNameToStrip) }))
            .toString(2)
    }

    fun importGroupPresetJson(context: Context, rawJson: String): AiCallerGroup? {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
        val name = obj.optString("name", "").trim()
        if (name.isEmpty()) return null
        val lang = runCatching { GroupLanguage.valueOf(obj.optString("defaultLanguage")) }.getOrDefault(GroupLanguage.HINDI)
        val replyLen = obj.optString("replyLength", "").takeIf { it.isNotBlank() }?.let {
            runCatching { ReplyLength.valueOf(it) }.getOrNull()
        }
        val disclosure = obj.optString("aiDisclosure", "").takeIf { it.isNotBlank() }?.let {
            runCatching { AiDisclosureMode.valueOf(it) }.getOrNull()
        }
        val policiesMap = LinkedHashMap<AssistantMode, GroupCallAction>()
        val pObj = obj.optJSONObject("modePolicies")
        if (pObj != null) {
            val keys = pObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val m = runCatching { AssistantMode.valueOf(k) }.getOrNull() ?: continue
                val act = runCatching { GroupCallAction.valueOf(pObj.optString(k)) }.getOrNull() ?: continue
                policiesMap[m] = act
            }
        }
        return upsertCallerGroup(
            context = context,
            name = name,
            defaultLanguage = lang,
            tonePrompt = obj.optString("tonePrompt", ""),
            handoffPriority = obj.optString("handoffPriority", "normal"),
            modePolicies = policiesMap,
            toneTags = optStringList(obj, "toneTags"),
            replyLength = replyLen,
            aiDisclosure = disclosure,
            customGreeting = obj.optString("customGreeting", ""),
            catchphrases = optStringList(obj, "catchphrases"),
            avoidRules = optStringList(obj, "avoidRules"),
        )
    }

    private fun optStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        return List(arr.length()) { idx -> arr.optString(idx, "").trim() }.filter { it.isNotEmpty() }
    }

    // -------------------------------------------------------------------------
    // Jarvis Multi-Turn Chat History
    // -------------------------------------------------------------------------

    fun appendChatMessage(
        context: Context,
        isUser: Boolean,
        text: String,
        actionBadges: List<String> = emptyList(),
        isError: Boolean = false,
        listedContacts: List<ListedContactCandidate> = emptyList(),
        quickActions: List<JarvisQuickAction> = emptyList(),
        richCards: List<JarvisRichCard> = emptyList(),
        toolTrace: List<String> = emptyList(),
        replyToPrompt: String? = null,
    ): JarvisChatMessage {
        ensureLoaded(context)
        val cleanText = text.trim()
        val msg = JarvisChatMessage(
            id = nextId(),
            isUser = isUser,
            text = cleanText,
            timestampMs = System.currentTimeMillis(),
            actionBadges = actionBadges.filter { it.isNotBlank() },
            isError = isError,
            listedContacts = listedContacts,
            quickActions = quickActions,
            richCards = richCards,
            toolTrace = toolTrace.filter { it.isNotBlank() },
            replyToPrompt = replyToPrompt?.trim()?.takeIf { it.isNotEmpty() },
        )
        synchronized(lock) {
            val next = (_chatMessages.value + msg).takeLast(60)
            _chatMessages.value = next
            persistChatMessages(prefs(context), next)
        }
        return msg
    }

    fun setChatMessageFeedback(
        context: Context,
        messageId: Long,
        vote: FeedbackVote,
        correctionNote: String? = null,
    ): JarvisTrainingRule? {
        ensureLoaded(context)
        val cleanNote = correctionNote?.trim()?.takeIf { it.isNotEmpty() }
        var targetPrompt = ""
        var createdRule: JarvisTrainingRule? = null
        synchronized(lock) {
            val updatedList = _chatMessages.value.map { m ->
                if (m.id == messageId) {
                    targetPrompt = m.replyToPrompt.orEmpty()
                    m.copy(
                        feedbackVote = vote,
                        feedbackNote = cleanNote ?: if (vote == FeedbackVote.NONE) null else m.feedbackNote,
                    )
                } else {
                    m
                }
            }
            _chatMessages.value = updatedList
            persistChatMessages(prefs(context), updatedList)
        }
        if (cleanNote != null) {
            createdRule = addTrainingRule(
                context = context,
                category = TrainingCategory.CHAT_CORRECTION,
                instruction = cleanNote,
                examplePrompt = targetPrompt,
                idealBehavior = cleanNote,
                appliesToLiveCalls = false,
            )
        }
        return createdRule
    }

    fun markChatCardResolved(
        context: Context,
        messageId: Long,
        cardId: String,
        resolvedState: String,
    ) {
        ensureLoaded(context)
        synchronized(lock) {
            val updatedList = _chatMessages.value.map { m ->
                if (m.id == messageId) {
                    m.copy(
                        richCards = m.richCards.map { card ->
                            if (card.id == cardId) card.copy(resolvedState = resolvedState) else card
                        },
                    )
                } else {
                    m
                }
            }
            _chatMessages.value = updatedList
            persistChatMessages(prefs(context), updatedList)
        }
    }

    fun clearChatMessages(context: Context) {
        synchronized(lock) {
            _chatMessages.value = emptyList()
            prefs(context).edit().remove(KEY_CHAT_MESSAGES).apply()
        }
    }

    // -------------------------------------------------------------------------
    // Trainable Knowledge, Behavioral Rules & Contact Nickname Aliases
    // -------------------------------------------------------------------------

    fun addTrainingRule(
        context: Context,
        category: TrainingCategory,
        instruction: String,
        examplePrompt: String = "",
        idealBehavior: String = "",
        appliesToLiveCalls: Boolean = category.appliesToLiveCallsByDefault,
    ): JarvisTrainingRule {
        ensureLoaded(context)
        val cleanInstr = instruction.trim()
        synchronized(lock) {
            val duplicate = _trainingRules.value.firstOrNull {
                it.instruction.equals(cleanInstr, ignoreCase = true)
            }
            if (duplicate != null) {
                val refreshed = duplicate.copy(
                    category = category,
                    enabled = true,
                    appliesToLiveCalls = appliesToLiveCalls || duplicate.appliesToLiveCalls,
                    examplePrompt = examplePrompt.trim().ifBlank { duplicate.examplePrompt },
                    idealBehavior = idealBehavior.trim().ifBlank { duplicate.idealBehavior },
                    hitCount = duplicate.hitCount + 1,
                )
                val next = (_trainingRules.value.filterNot { it.id == duplicate.id } + refreshed).takeLast(120)
                _trainingRules.value = next
                persistTrainingRules(prefs(context), next)
                return refreshed
            }
            val item = JarvisTrainingRule(
                id = nextId(),
                category = category,
                instruction = cleanInstr,
                examplePrompt = examplePrompt.trim(),
                idealBehavior = idealBehavior.trim(),
                appliesToLiveCalls = appliesToLiveCalls,
                enabled = true,
                hitCount = 0,
                createdAtMs = System.currentTimeMillis(),
            )
            val next = (_trainingRules.value + item).takeLast(120)
            _trainingRules.value = next
            persistTrainingRules(prefs(context), next)
            return item
        }
    }

    fun toggleTrainingRule(context: Context, id: Long, enabled: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _trainingRules.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
            _trainingRules.value = next
            persistTrainingRules(prefs(context), next)
        }
    }

    fun toggleTrainingRuleLiveCalls(context: Context, id: Long, appliesToLiveCalls: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _trainingRules.value.map {
                if (it.id == id) it.copy(appliesToLiveCalls = appliesToLiveCalls) else it
            }
            _trainingRules.value = next
            persistTrainingRules(prefs(context), next)
        }
    }

    fun deleteTrainingRule(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _trainingRules.value.filterNot { it.id == id }
            _trainingRules.value = next
            persistTrainingRules(prefs(context), next)
        }
    }

    fun clearTrainingRules(context: Context) {
        synchronized(lock) {
            _trainingRules.value = emptyList()
            prefs(context).edit().remove(KEY_TRAINING_RULES).apply()
        }
    }

    fun activeTrainingRulesForChat(context: Context? = null): List<JarvisTrainingRule> {
        if (context != null) ensureLoaded(context)
        return _trainingRules.value.filter { it.enabled }
    }

    fun activeTrainingRulesForLiveCalls(context: Context? = null): List<JarvisTrainingRule> {
        if (context != null) ensureLoaded(context)
        return _trainingRules.value.filter { it.enabled && it.appliesToLiveCalls }
    }

    fun upsertContactAlias(
        context: Context,
        alias: String,
        contactName: String,
        phoneNumber: String,
        notes: String = "",
    ): JarvisContactAlias {
        ensureLoaded(context)
        val cleanAlias = alias.trim()
        synchronized(lock) {
            val existing = _contactAliases.value.firstOrNull {
                it.alias.equals(cleanAlias, ignoreCase = true)
            }
            val item = JarvisContactAlias(
                id = existing?.id ?: nextId(),
                alias = cleanAlias,
                contactName = contactName.trim(),
                phoneNumber = phoneNumber.trim(),
                notes = notes.trim().ifBlank { existing?.notes.orEmpty() },
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
            )
            val next = (_contactAliases.value.filterNot { it.id == item.id } + item).takeLast(120)
            _contactAliases.value = next
            persistContactAliases(prefs(context), next)
            return item
        }
    }

    fun deleteContactAlias(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _contactAliases.value.filterNot { it.id == id }
            _contactAliases.value = next
            persistContactAliases(prefs(context), next)
        }
    }

    fun findContactAlias(query: String): JarvisContactAlias? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        return _contactAliases.value.firstOrNull { it.alias.equals(q, ignoreCase = true) }
            ?: _contactAliases.value.firstOrNull { it.alias.lowercase().contains(q) || q.contains(it.alias.lowercase()) }
    }

    // -------------------------------------------------------------------------
    // Memory Rules & Strict Privacy Filter
    // -------------------------------------------------------------------------

    fun addMemory(
        context: Context,
        instruction: String,
        scope: MemoryScope,
        targetContactName: String? = null,
        targetPhoneNumber: String? = null,
        timeWindow: MemoryTimeWindow = MemoryTimeWindow.ANYTIME,
        expiresAtMs: Long? = null,
    ): AiMemoryRule {
        ensureLoaded(context)
        val cleanInstr = instruction.trim()
        val entry = AiMemoryRule(
            id = nextId(),
            instruction = cleanInstr,
            scope = scope,
            targetContactName = targetContactName?.trim()?.takeIf { it.isNotEmpty() },
            targetPhoneNumber = targetPhoneNumber?.trim()?.takeIf { it.isNotEmpty() },
            timeWindow = timeWindow,
            expiresAtMs = expiresAtMs,
            enabled = true,
            createdAtMs = System.currentTimeMillis(),
        )
        synchronized(lock) {
            val next = (listOf(entry) + _memories.value).take(80)
            _memories.value = next
            persistMemories(prefs(context), next)
        }
        return entry
    }

    fun updateMemory(
        context: Context,
        id: Long,
        instruction: String? = null,
        scope: MemoryScope? = null,
        targetContactName: String? = null,
        targetPhoneNumber: String? = null,
        timeWindow: MemoryTimeWindow? = null,
        expiresAtMs: Long? = null,
    ): AiMemoryRule? {
        ensureLoaded(context)
        var updated: AiMemoryRule? = null
        synchronized(lock) {
            val next = _memories.value.map { cur ->
                if (cur.id == id) {
                    cur.copy(
                        instruction = instruction?.trim()?.takeIf { it.isNotEmpty() } ?: cur.instruction,
                        scope = scope ?: cur.scope,
                        targetContactName = targetContactName?.trim()?.takeIf { it.isNotEmpty() } ?: cur.targetContactName,
                        targetPhoneNumber = targetPhoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: cur.targetPhoneNumber,
                        timeWindow = timeWindow ?: cur.timeWindow,
                        expiresAtMs = expiresAtMs ?: cur.expiresAtMs,
                    ).also { updated = it }
                } else {
                    cur
                }
            }
            if (updated != null) {
                _memories.value = next
                persistMemories(prefs(context), next)
            }
        }
        return updated
    }

    fun toggleMemoryEnabled(context: Context, id: Long, enabled: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _memories.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
            _memories.value = next
            persistMemories(prefs(context), next)
        }
    }

    fun deleteMemory(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _memories.value.filterNot { it.id == id }
            _memories.value = next
            persistMemories(prefs(context), next)
        }
    }

    fun clearAllMemories(context: Context) {
        synchronized(lock) {
            _memories.value = emptyList()
            prefs(context).edit().remove(KEY_MEMORIES).apply()
        }
    }

    /**
     * Strict zero-leak privacy filter deciding which persistent memories can enter a call's prompt:
     *  - Disabled or expired rules are always excluded.
     *  - [MemoryScope.OWNER_PRIVATE] rules ONLY appear in verified local [isSelfCall] sessions.
     *  - [MemoryScope.CONTACT_SPECIFIC] rules ONLY appear in [isSelfCall] OR when [isSavedContact]
     *    is true AND the caller identity (last-10 phone digits or saved contact name/first-name)
     *    strictly matches [AiMemoryRule.targetPhoneNumber] / [AiMemoryRule.targetContactName].
     *    Unsaved numbers claiming a name never unlock contact-specific instructions.
     *  - Non-self calls also enforce [AiMemoryRule.timeWindow] against current IST hour.
     */
    fun filterMemoriesForCall(
        memories: List<AiMemoryRule>,
        verifiedCallerName: String?,
        verifiedCallerNumber: String?,
        isSavedContact: Boolean,
        isSelfCall: Boolean,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<AiMemoryRule> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = nowEpochMs
        }
        val istHour = cal.get(Calendar.HOUR_OF_DAY)
        val callerDigits10 = normalizedDigitsLast10(verifiedCallerNumber)
        val callerNameLower = verifiedCallerName?.trim()?.lowercase().orEmpty()
        val callerFirstLower = AiSettingsStore.extractFirstName(verifiedCallerName)?.lowercase().orEmpty()

        return memories.filter { rule ->
            if (!rule.enabled) return@filter false
            if (rule.instruction.isBlank()) return@filter false
            if (rule.expiresAtMs != null && nowEpochMs > rule.expiresAtMs) return@filter false

            if (isSelfCall) {
                return@filter true
            }

            if (!rule.timeWindow.matchesHour(istHour)) {
                return@filter false
            }

            when (rule.scope) {
                MemoryScope.OWNER_PRIVATE -> false
                MemoryScope.GENERAL_CALLERS -> true
                MemoryScope.CONTACT_SPECIFIC -> {
                    if (!isSavedContact) return@filter false
                    val ruleDigits10 = normalizedDigitsLast10(rule.targetPhoneNumber)
                    if (ruleDigits10.length >= 7 && callerDigits10.length >= 7 && ruleDigits10 == callerDigits10) {
                        return@filter true
                    }
                    val targetLower = rule.targetContactName?.trim()?.lowercase().orEmpty()
                    if (targetLower.isEmpty() || callerNameLower.isEmpty()) return@filter false
                    val targetFirstLower = AiSettingsStore.extractFirstName(rule.targetContactName)?.lowercase().orEmpty()
                    callerNameLower == targetLower ||
                        callerNameLower.contains(targetLower) ||
                        (targetFirstLower.isNotEmpty() && callerFirstLower == targetFirstLower)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Scheduled AI Calls
    // -------------------------------------------------------------------------

    fun addScheduledCall(
        context: Context,
        recipientName: String,
        phoneNumber: String,
        objective: String,
        scheduledAtMs: Long,
        preset: AssistantMode = AssistantMode.BUSY,
    ): ScheduledAiCall {
        ensureLoaded(context)
        val cleanNum = phoneNumber.trim()
        val cleanName = recipientName.trim().ifEmpty { cleanNum }
        val entry = ScheduledAiCall(
            id = nextId(),
            recipientName = cleanName,
            phoneNumber = cleanNum,
            objective = objective.trim(),
            scheduledAtMs = scheduledAtMs,
            preset = preset,
            status = ScheduledCallStatus.PENDING,
            createdAtMs = System.currentTimeMillis(),
        )
        synchronized(lock) {
            val next = (_scheduledCalls.value + entry)
                .sortedWith(compareBy<ScheduledAiCall> { it.status != ScheduledCallStatus.PENDING }.thenBy { it.scheduledAtMs })
                .take(80)
            _scheduledCalls.value = next
            persistSchedules(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
        return entry
    }

    fun getScheduledCall(context: Context, id: Long): ScheduledAiCall? {
        ensureLoaded(context)
        return _scheduledCalls.value.firstOrNull { it.id == id }
    }

    fun updateScheduledCallStatus(
        context: Context,
        id: Long,
        status: ScheduledCallStatus,
        statusNote: String? = null,
    ) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _scheduledCalls.value.map {
                if (it.id == id) {
                    it.copy(status = status, statusNote = statusNote ?: it.statusNote)
                } else {
                    it
                }
            }
            _scheduledCalls.value = next
            persistSchedules(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
    }

    fun updateScheduledCall(
        context: Context,
        id: Long,
        scheduledAtMs: Long? = null,
        objective: String? = null,
        recipientName: String? = null,
        phoneNumber: String? = null,
    ): ScheduledAiCall? {
        ensureLoaded(context)
        var updated: ScheduledAiCall? = null
        synchronized(lock) {
            val next = _scheduledCalls.value.map { cur ->
                if (cur.id == id) {
                    cur.copy(
                        recipientName = recipientName?.trim()?.takeIf { it.isNotEmpty() } ?: cur.recipientName,
                        phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: cur.phoneNumber,
                        objective = objective?.trim()?.takeIf { it.isNotEmpty() } ?: cur.objective,
                        scheduledAtMs = scheduledAtMs ?: cur.scheduledAtMs,
                        status = ScheduledCallStatus.PENDING,
                        statusNote = null,
                    ).also { updated = it }
                } else {
                    cur
                }
            }
            if (updated != null) {
                _scheduledCalls.value = next
                persistSchedules(prefs(context), next)
            }
        }
        if (updated != null) {
            com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
        }
        return updated
    }

    fun deleteScheduledCall(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _scheduledCalls.value.filterNot { it.id == id }
            _scheduledCalls.value = next
            persistSchedules(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
    }

    // -------------------------------------------------------------------------
    // AI Call Records (Summary + Full Transcript)
    // -------------------------------------------------------------------------

    fun addCallRecord(context: Context, record: AiCallRecord): AiCallRecord {
        ensureLoaded(context)
        val finalRecord = if (record.id == 0L) record.copy(id = nextId()) else record
        synchronized(lock) {
            val next = (listOf(finalRecord) + _callRecords.value.filterNot { it.id == finalRecord.id }).take(100)
            _callRecords.value = next
            persistCallRecords(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
        return finalRecord
    }

    fun updateCallRecordSummary(
        context: Context,
        id: Long,
        shortSummary: String,
        needsAttention: Boolean,
        callbackRequested: Boolean,
        attentionReason: String?,
    ) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _callRecords.value.map { rec ->
                if (rec.id == id) {
                    rec.copy(
                        shortSummary = shortSummary.trim().ifEmpty { rec.shortSummary },
                        needsAttention = needsAttention,
                        callbackRequested = callbackRequested,
                        attentionReason = attentionReason?.trim()?.takeIf { it.isNotEmpty() },
                    )
                } else {
                    rec
                }
            }
            _callRecords.value = next
            persistCallRecords(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
    }

    fun dismissCallAttention(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _callRecords.value.map {
                if (it.id == id) it.copy(attentionDismissed = true) else it
            }
            _callRecords.value = next
            persistCallRecords(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
    }

    fun deleteCallRecord(context: Context, id: Long) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _callRecords.value.filterNot { it.id == id }
            _callRecords.value = next
            persistCallRecords(prefs(context), next)
        }
        com.callpilot.phone.widgets.CallPilotWidgetUpdater.refreshAll(context)
    }

    fun clearAllCallRecords(context: Context) {
        synchronized(lock) {
            _callRecords.value = emptyList()
            prefs(context).edit().remove(KEY_CALL_RECORDS).apply()
        }
    }

    /**
     * Matches a system [RecentCall] entry (`startTS` in seconds) against recorded [AiCallRecord]s
     * by normalized last-10 digits (or non-phone display name) within ±180 seconds.
     */
    fun findMatchingCallRecord(
        records: List<AiCallRecord>,
        phoneNumber: String,
        callerName: String,
        callStartTsSec: Long,
    ): AiCallRecord? {
        if (records.isEmpty()) return null
        val callDigits = normalizedDigitsLast10(phoneNumber)
        val callStartMs = callStartTsSec * 1000L
        val cleanName = callerName.trim().lowercase()

        var best: AiCallRecord? = null
        var bestDiffMs = Long.MAX_VALUE
        for (rec in records) {
            if (rec.direction == "self") continue
            val diffMs = kotlin.math.abs(rec.startedAtMs - callStartMs)
            if (diffMs > 180_000L) continue
            val recDigits = normalizedDigitsLast10(rec.phoneNumber)
            val phoneMatch = callDigits.length >= 7 && recDigits.length >= 7 && callDigits == recDigits
            val nameMatch = !AiSettingsStore.isLikelyPhoneOrUnknown(callerName) &&
                cleanName.isNotEmpty() &&
                rec.callerName.trim().lowercase() == cleanName
            if ((phoneMatch || nameMatch) && diffMs < bestDiffMs) {
                best = rec
                bestDiffMs = diffMs
            }
        }
        return best
    }

    internal fun normalizedDigitsLast10(raw: String?): String {
        val digits = raw?.filter { it.isDigit() }.orEmpty()
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    // -------------------------------------------------------------------------
    // Encrypted Serialization Helpers
    // -------------------------------------------------------------------------

    private fun isKeystoreAvailable(): Boolean = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        true
    }.getOrDefault(false)

    private fun getOrCreateAesKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        val existing = (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return@runCatching existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
    }.getOrNull()

    private fun encryptString(plain: String): String {
        val key = getOrCreateAesKey()
        if (key != null) {
            val encrypted = runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val ct = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
                val packed = ByteArray(iv.size + ct.size)
                System.arraycopy(iv, 0, packed, 0, iv.size)
                System.arraycopy(ct, 0, packed, iv.size, ct.size)
                ENC_PREFIX + Base64.encodeToString(packed, Base64.NO_WRAP)
            }.getOrNull()
            if (encrypted != null) return encrypted
        }
        return PLAIN_PREFIX + Base64.encodeToString(plain.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
    }

    private fun decryptString(stored: String?): String? {
        if (stored.isNullOrBlank()) return null
        if (stored.startsWith(ENC_PREFIX)) {
            val key = getOrCreateAesKey() ?: return null
            return runCatching {
                val packed = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.DEFAULT)
                if (packed.size <= GCM_IV_LEN) return null
                val iv = packed.copyOfRange(0, GCM_IV_LEN)
                val ct = packed.copyOfRange(GCM_IV_LEN, packed.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), StandardCharsets.UTF_8)
            }.getOrNull()
        }
        if (stored.startsWith(PLAIN_PREFIX)) {
            return runCatching {
                String(Base64.decode(stored.removePrefix(PLAIN_PREFIX), Base64.DEFAULT), StandardCharsets.UTF_8)
            }.getOrNull()
        }
        return stored
    }

    private fun persistMemories(p: SharedPreferences, list: List<AiMemoryRule>) {
        val arr = JSONArray()
        for (m in list) {
            val o = JSONObject()
                .put("id", m.id)
                .put("instruction", m.instruction)
                .put("scope", m.scope.name)
                .put("timeWindow", m.timeWindow.name)
                .put("enabled", m.enabled)
                .put("createdAtMs", m.createdAtMs)
            m.targetContactName?.let { o.put("targetContactName", it) }
            m.targetPhoneNumber?.let { o.put("targetPhoneNumber", it) }
            m.expiresAtMs?.let { o.put("expiresAtMs", it) }
            arr.put(o)
        }
        p.edit().putString(KEY_MEMORIES, encryptString(arr.toString())).apply()
    }

    private fun loadMemoriesInternal(p: SharedPreferences): List<AiMemoryRule> {
        val raw = decryptString(p.getString(KEY_MEMORIES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val instr = o.optString("instruction", "").trim()
                    if (instr.isEmpty()) continue
                    val scope = runCatching { MemoryScope.valueOf(o.optString("scope")) }
                        .getOrDefault(MemoryScope.GENERAL_CALLERS)
                    val window = runCatching { MemoryTimeWindow.valueOf(o.optString("timeWindow")) }
                        .getOrDefault(MemoryTimeWindow.ANYTIME)
                    add(
                        AiMemoryRule(
                            id = o.optLong("id", nextId()),
                            instruction = instr,
                            scope = scope,
                            targetContactName = o.optString("targetContactName", "").takeIf { it.isNotBlank() },
                            targetPhoneNumber = o.optString("targetPhoneNumber", "").takeIf { it.isNotBlank() },
                            timeWindow = window,
                            expiresAtMs = if (o.has("expiresAtMs") && !o.isNull("expiresAtMs")) o.optLong("expiresAtMs") else null,
                            enabled = o.optBoolean("enabled", true),
                            createdAtMs = o.optLong("createdAtMs", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSchedules(p: SharedPreferences, list: List<ScheduledAiCall>) {
        val arr = JSONArray()
        for (s in list) {
            val o = JSONObject()
                .put("id", s.id)
                .put("recipientName", s.recipientName)
                .put("phoneNumber", s.phoneNumber)
                .put("objective", s.objective)
                .put("scheduledAtMs", s.scheduledAtMs)
                .put("preset", s.preset.name)
                .put("status", s.status.name)
                .put("createdAtMs", s.createdAtMs)
            s.statusNote?.let { o.put("statusNote", it) }
            arr.put(o)
        }
        p.edit().putString(KEY_SCHEDULES, encryptString(arr.toString())).apply()
    }

    private fun loadSchedulesInternal(p: SharedPreferences): List<ScheduledAiCall> {
        val raw = decryptString(p.getString(KEY_SCHEDULES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val phone = o.optString("phoneNumber", "").trim()
                    val obj = o.optString("objective", "").trim()
                    if (phone.isEmpty() || obj.isEmpty()) continue
                    val preset = runCatching { AssistantMode.valueOf(o.optString("preset")) }
                        .getOrDefault(AssistantMode.BUSY)
                    val status = runCatching { ScheduledCallStatus.valueOf(o.optString("status")) }
                        .getOrDefault(ScheduledCallStatus.PENDING)
                    add(
                        ScheduledAiCall(
                            id = o.optLong("id", nextId()),
                            recipientName = o.optString("recipientName", phone),
                            phoneNumber = phone,
                            objective = obj,
                            scheduledAtMs = o.optLong("scheduledAtMs", 0L),
                            preset = preset,
                            status = status,
                            statusNote = o.optString("statusNote", "").takeIf { it.isNotBlank() },
                            createdAtMs = o.optLong("createdAtMs", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistCallRecords(p: SharedPreferences, list: List<AiCallRecord>) {
        val arr = JSONArray()
        for (r in list) {
            val txArr = JSONArray()
            for (entry in r.transcript.takeLast(120)) {
                val eo = JSONObject()
                    .put("id", entry.id)
                    .put("speaker", entry.speaker.name)
                    .put("text", entry.text)
                entry.routeBadge?.let { eo.put("routeBadge", it) }
                if (entry.slotFlags.isNotEmpty()) eo.put("slotFlags", JSONArray(entry.slotFlags))
                entry.snrDb?.let { eo.put("snrDb", it) }
                entry.latencyMs?.let { eo.put("latencyMs", it) }
                txArr.put(eo)
            }
            val notesArr = JSONArray(r.savedNotesSummary)
            val o = JSONObject()
                .put("id", r.id)
                .put("callerName", r.callerName)
                .put("phoneNumber", r.phoneNumber)
                .put("direction", r.direction)
                .put("startedAtMs", r.startedAtMs)
                .put("durationSec", r.durationSec)
                .put("modeLabel", r.modeLabel)
                .put("shortSummary", r.shortSummary)
                .put("needsAttention", r.needsAttention)
                .put("callbackRequested", r.callbackRequested)
                .put("attentionDismissed", r.attentionDismissed)
                .put("transcript", txArr)
                .put("savedNotesSummary", notesArr)
            r.attentionReason?.let { o.put("attentionReason", it) }
            arr.put(o)
        }
        p.edit().putString(KEY_CALL_RECORDS, encryptString(arr.toString())).apply()
    }

    private fun loadCallRecordsInternal(p: SharedPreferences): List<AiCallRecord> {
        val raw = decryptString(p.getString(KEY_CALL_RECORDS, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val txArr = o.optJSONArray("transcript") ?: JSONArray()
                    val transcript = buildList {
                        for (j in 0 until txArr.length()) {
                            val eo = txArr.optJSONObject(j) ?: continue
                            val speaker = runCatching { TranscriptSpeaker.valueOf(eo.optString("speaker")) }
                                .getOrDefault(TranscriptSpeaker.SYSTEM)
                            val flagsJson = eo.optJSONArray("slotFlags")
                            val flags = if (flagsJson != null) {
                                List(flagsJson.length()) { k -> flagsJson.optString(k) }.filter { it.isNotBlank() }
                            } else {
                                emptyList()
                            }
                            add(
                                AiTranscriptEntry(
                                    id = eo.optLong("id", j.toLong() + 1L),
                                    speaker = speaker,
                                    text = eo.optString("text", ""),
                                    routeBadge = eo.optString("routeBadge", "").takeIf { it.isNotBlank() },
                                    slotFlags = flags,
                                    snrDb = if (eo.has("snrDb")) eo.optDouble("snrDb") else null,
                                    latencyMs = if (eo.has("latencyMs")) eo.optLong("latencyMs") else null,
                                ),
                            )
                        }
                    }
                    val notesArr = o.optJSONArray("savedNotesSummary")
                    val notes = if (notesArr != null) {
                        List(notesArr.length()) { k -> notesArr.optString(k) }.filter { it.isNotBlank() }
                    } else {
                        emptyList()
                    }
                    add(
                        AiCallRecord(
                            id = o.optLong("id", nextId()),
                            callerName = o.optString("callerName", "Caller"),
                            phoneNumber = o.optString("phoneNumber", ""),
                            direction = o.optString("direction", "incoming"),
                            startedAtMs = o.optLong("startedAtMs", 0L),
                            durationSec = o.optInt("durationSec", 0),
                            modeLabel = o.optString("modeLabel", "Busy"),
                            shortSummary = o.optString("shortSummary", ""),
                            needsAttention = o.optBoolean("needsAttention", false),
                            callbackRequested = o.optBoolean("callbackRequested", false),
                            attentionReason = o.optString("attentionReason", "").takeIf { it.isNotBlank() },
                            attentionDismissed = o.optBoolean("attentionDismissed", false),
                            transcript = transcript,
                            savedNotesSummary = notes,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun quickActionToJson(qa: JarvisQuickAction): JSONObject {
        val qo = JSONObject()
            .put("label", qa.label)
            .put("actionType", qa.actionType)
            .put("style", qa.style)
        qa.targetId?.let { qo.put("targetId", it) }
        qa.payload?.let { qo.put("payload", it) }
        qa.extra?.let { qo.put("extra", it) }
        return qo
    }

    private fun parseQuickAction(qo: JSONObject?): JarvisQuickAction? {
        if (qo == null) return null
        val label = qo.optString("label", "").trim()
        val actionType = qo.optString("actionType", "").trim()
        if (label.isEmpty() || actionType.isEmpty()) return null
        return JarvisQuickAction(
            label = label,
            actionType = actionType,
            targetId = if (qo.has("targetId") && !qo.isNull("targetId")) qo.optLong("targetId") else null,
            payload = qo.optString("payload", "").takeIf { it.isNotBlank() },
            extra = qo.optString("extra", "").takeIf { it.isNotBlank() },
            style = qo.optString("style", "default").ifBlank { "default" },
        )
    }

    private fun persistChatMessages(p: SharedPreferences, list: List<JarvisChatMessage>) {
        val arr = JSONArray()
        for (m in list) {
            val badgesArr = JSONArray().apply { m.actionBadges.forEach { put(it) } }
            val traceArr = JSONArray().apply { m.toolTrace.forEach { put(it) } }
            val contactsArr = JSONArray().apply {
                m.listedContacts.forEach { c ->
                    put(
                        JSONObject()
                            .put("index", c.index)
                            .put("contactId", c.contactId)
                            .put("rawId", c.rawId)
                            .put("name", c.name)
                            .put("phoneNumber", c.phoneNumber),
                    )
                }
            }
            val qaArr = JSONArray().apply { m.quickActions.forEach { put(quickActionToJson(it)) } }
            val cardsArr = JSONArray().apply {
                m.richCards.forEach { card ->
                    val rowsArr = JSONArray().apply {
                        card.rows.forEach { r ->
                            val ro = JSONObject()
                                .put("title", r.title)
                                .put("subtitle", r.subtitle)
                                .put("badge", r.badge)
                                .put("phoneNumber", r.phoneNumber)
                            r.primaryActionType?.let { ro.put("primaryActionType", it) }
                            r.primaryActionLabel?.let { ro.put("primaryActionLabel", it) }
                            r.primaryActionPayload?.let { ro.put("primaryActionPayload", it) }
                            r.primaryActionTargetId?.let { ro.put("primaryActionTargetId", it) }
                            r.primaryActionExtra?.let { ro.put("primaryActionExtra", it) }
                            r.secondaryActionType?.let { ro.put("secondaryActionType", it) }
                            r.secondaryActionLabel?.let { ro.put("secondaryActionLabel", it) }
                            r.secondaryActionPayload?.let { ro.put("secondaryActionPayload", it) }
                            put(ro)
                        }
                    }
                    val co = JSONObject()
                        .put("id", card.id)
                        .put("kind", card.kind.name)
                        .put("title", card.title)
                        .put("subtitle", card.subtitle)
                        .put("badge", card.badge)
                        .put("rows", rowsArr)
                    card.primaryAction?.let { co.put("primaryAction", quickActionToJson(it)) }
                    card.secondaryAction?.let { co.put("secondaryAction", quickActionToJson(it)) }
                    card.resolvedState?.let { co.put("resolvedState", it) }
                    put(co)
                }
            }
            val o = JSONObject()
                .put("id", m.id)
                .put("isUser", m.isUser)
                .put("text", m.text)
                .put("timestampMs", m.timestampMs)
                .put("actionBadges", badgesArr)
                .put("isError", m.isError)
                .put("listedContacts", contactsArr)
                .put("quickActions", qaArr)
                .put("richCards", cardsArr)
                .put("toolTrace", traceArr)
                .put("feedbackVote", m.feedbackVote.name)
            m.feedbackNote?.let { o.put("feedbackNote", it) }
            m.replyToPrompt?.let { o.put("replyToPrompt", it) }
            arr.put(o)
        }
        p.edit().putString(KEY_CHAT_MESSAGES, encryptString(arr.toString())).apply()
    }

    private fun loadChatMessagesInternal(p: SharedPreferences): List<JarvisChatMessage> {
        val raw = decryptString(p.getString(KEY_CHAT_MESSAGES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val text = o.optString("text", "").trim()
                    if (text.isEmpty()) continue
                    val badges = optStringList(o, "actionBadges")
                    val trace = optStringList(o, "toolTrace")
                    val contactsArr = o.optJSONArray("listedContacts")
                    val listed = if (contactsArr != null) {
                        buildList {
                            for (k in 0 until contactsArr.length()) {
                                val co = contactsArr.optJSONObject(k) ?: continue
                                add(
                                    ListedContactCandidate(
                                        index = co.optInt("index", k + 1),
                                        contactId = co.optLong("contactId", 0L),
                                        rawId = co.optLong("rawId", 0L),
                                        name = co.optString("name", ""),
                                        phoneNumber = co.optString("phoneNumber", ""),
                                    ),
                                )
                            }
                        }
                    } else emptyList()
                    val qaArr = o.optJSONArray("quickActions")
                    val quickActions = if (qaArr != null) {
                        buildList {
                            for (k in 0 until qaArr.length()) {
                                parseQuickAction(qaArr.optJSONObject(k))?.let { add(it) }
                            }
                        }
                    } else emptyList()
                    val cardsArr = o.optJSONArray("richCards")
                    val richCards = if (cardsArr != null) {
                        buildList {
                            for (k in 0 until cardsArr.length()) {
                                val co = cardsArr.optJSONObject(k) ?: continue
                                val kind = runCatching {
                                    JarvisRichCardKind.valueOf(co.optString("kind", ""))
                                }.getOrNull() ?: continue
                                val cardId = co.optString("id", "").ifBlank { "card_$k" }
                                val title = co.optString("title", "").trim()
                                val rowsArr = co.optJSONArray("rows")
                                val rows = if (rowsArr != null) {
                                    buildList {
                                        for (rIdx in 0 until rowsArr.length()) {
                                            val ro = rowsArr.optJSONObject(rIdx) ?: continue
                                            val rTitle = ro.optString("title", "").trim()
                                            if (rTitle.isEmpty()) continue
                                            add(
                                                JarvisCardRow(
                                                    title = rTitle,
                                                    subtitle = ro.optString("subtitle", ""),
                                                    badge = ro.optString("badge", ""),
                                                    phoneNumber = ro.optString("phoneNumber", ""),
                                                    primaryActionType = ro.optString("primaryActionType", "").takeIf { it.isNotBlank() },
                                                    primaryActionLabel = ro.optString("primaryActionLabel", "").takeIf { it.isNotBlank() },
                                                    primaryActionPayload = ro.optString("primaryActionPayload", "").takeIf { it.isNotBlank() },
                                                    primaryActionTargetId = if (ro.has("primaryActionTargetId") && !ro.isNull("primaryActionTargetId")) ro.optLong("primaryActionTargetId") else null,
                                                    primaryActionExtra = ro.optString("primaryActionExtra", "").takeIf { it.isNotBlank() },
                                                    secondaryActionType = ro.optString("secondaryActionType", "").takeIf { it.isNotBlank() },
                                                    secondaryActionLabel = ro.optString("secondaryActionLabel", "").takeIf { it.isNotBlank() },
                                                    secondaryActionPayload = ro.optString("secondaryActionPayload", "").takeIf { it.isNotBlank() },
                                                ),
                                            )
                                        }
                                    }
                                } else emptyList()
                                add(
                                    JarvisRichCard(
                                        id = cardId,
                                        kind = kind,
                                        title = title,
                                        subtitle = co.optString("subtitle", ""),
                                        badge = co.optString("badge", ""),
                                        rows = rows,
                                        primaryAction = parseQuickAction(co.optJSONObject("primaryAction")),
                                        secondaryAction = parseQuickAction(co.optJSONObject("secondaryAction")),
                                        resolvedState = co.optString("resolvedState", "").takeIf { it.isNotBlank() },
                                    ),
                                )
                            }
                        }
                    } else emptyList()
                    val vote = runCatching {
                        FeedbackVote.valueOf(o.optString("feedbackVote", FeedbackVote.NONE.name))
                    }.getOrDefault(FeedbackVote.NONE)
                    add(
                        JarvisChatMessage(
                            id = o.optLong("id", nextId()),
                            isUser = o.optBoolean("isUser", false),
                            text = text,
                            timestampMs = o.optLong("timestampMs", 0L),
                            actionBadges = badges,
                            isError = o.optBoolean("isError", false),
                            listedContacts = listed,
                            quickActions = quickActions,
                            richCards = richCards,
                            toolTrace = trace,
                            feedbackVote = vote,
                            feedbackNote = o.optString("feedbackNote", "").takeIf { it.isNotBlank() },
                            replyToPrompt = o.optString("replyToPrompt", "").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistPersonas(p: SharedPreferences, list: List<AiPersonaProfile>) {
        val arr = JSONArray()
        for (item in list.filterNot { it.isLockedDefault }) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("addressOwnerAs", item.addressOwnerAs)
                    .put("ownerStylePrompt", item.ownerStylePrompt)
                    .put("callerStylePrompt", item.callerStylePrompt)
                    .put("defaultLanguage", item.defaultLanguage.name)
                    .put("voiceName", item.voiceName)
                    .put("toneTags", JSONArray(item.toneTags))
                    .put("replyLength", item.replyLength.name)
                    .put("aiDisclosure", item.aiDisclosure.name)
                    .put("customCallerPersonaEnabled", item.customCallerPersonaEnabled)
                    .put("customGreeting", item.customGreeting)
                    .put("catchphrases", JSONArray(item.catchphrases))
                    .put("avoidRules", JSONArray(item.avoidRules)),
            )
        }
        p.edit().putString(KEY_PERSONAS, encryptString(arr.toString())).apply()
    }

    private fun loadPersonasInternal(p: SharedPreferences): List<AiPersonaProfile> {
        val raw = decryptString(p.getString(KEY_PERSONAS, null)) ?: return listOf(DEFAULT_JARVIS_PERSONA)
        val parsed = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    val name = o.optString("name", "").trim()
                    val ownerStyle = o.optString("ownerStylePrompt", "").trim()
                    if (id.isEmpty() || name.isEmpty() || ownerStyle.isEmpty() || id == DEFAULT_JARVIS_PERSONA_ID) continue
                    val lang = runCatching { GroupLanguage.valueOf(o.optString("defaultLanguage")) }
                        .getOrDefault(GroupLanguage.HINDI)
                    val rLen = runCatching { ReplyLength.valueOf(o.optString("replyLength")) }
                        .getOrDefault(ReplyLength.BALANCED)
                    val disc = runCatching { AiDisclosureMode.valueOf(o.optString("aiDisclosure")) }
                        .getOrDefault(AiDisclosureMode.ADAPTIVE)
                    add(
                        AiPersonaProfile(
                            id = id,
                            name = name,
                            isLockedDefault = false,
                            addressOwnerAs = o.optString("addressOwnerAs", "Sir").ifBlank { "Sir" },
                            ownerStylePrompt = ownerStyle,
                            callerStylePrompt = o.optString("callerStylePrompt", ownerStyle).ifBlank { ownerStyle },
                            defaultLanguage = lang,
                            voiceName = o.optString("voiceName", "Charon").ifBlank { "Charon" },
                            toneTags = optStringList(o, "toneTags"),
                            replyLength = rLen,
                            aiDisclosure = disc,
                            customCallerPersonaEnabled = o.optBoolean("customCallerPersonaEnabled", false),
                            customGreeting = o.optString("customGreeting", ""),
                            catchphrases = optStringList(o, "catchphrases"),
                            avoidRules = optStringList(o, "avoidRules"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
        return ensureDefaultPersonaPresent(parsed)
    }

    private fun persistCallerGroups(p: SharedPreferences, list: List<AiCallerGroup>) {
        val arr = JSONArray()
        for (g in list) {
            val policiesObj = JSONObject()
            g.modePolicies.forEach { (mode, action) ->
                policiesObj.put(mode.name, action.name)
            }
            val obj = JSONObject()
                .put("id", g.id)
                .put("name", g.name)
                .put("defaultLanguage", g.defaultLanguage.name)
                .put("tonePrompt", g.tonePrompt)
                .put("handoffPriority", g.handoffPriority)
                .put("modePolicies", policiesObj)
                .put("memberPhones", JSONArray().apply { g.memberPhones.forEach { put(it) } })
                .put("memberNames", JSONArray().apply { g.memberNames.forEach { put(it) } })
                .put("toneTags", JSONArray(g.toneTags))
                .put("customGreeting", g.customGreeting)
                .put("catchphrases", JSONArray(g.catchphrases))
                .put("avoidRules", JSONArray(g.avoidRules))
                .put("isBuiltInUnknown", g.isBuiltInUnknown)
            g.assignedPersonaId?.let { obj.put("assignedPersonaId", it) }
            g.replyLength?.let { obj.put("replyLength", it.name) }
            g.aiDisclosure?.let { obj.put("aiDisclosure", it.name) }
            arr.put(obj)
        }
        p.edit().putString(KEY_CALLER_GROUPS, encryptString(arr.toString())).apply()
    }

    private fun loadCallerGroupsInternal(p: SharedPreferences): List<AiCallerGroup> {
        val raw = decryptString(p.getString(KEY_CALLER_GROUPS, null)) ?: return listOf(DEFAULT_UNKNOWN_GROUP)
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    val lang = runCatching { GroupLanguage.valueOf(o.optString("defaultLanguage")) }
                        .getOrDefault(GroupLanguage.HINDI)
                    val policiesMap = LinkedHashMap<AssistantMode, GroupCallAction>()
                    val pObj = o.optJSONObject("modePolicies")
                    if (pObj != null) {
                        val keys = pObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val mode = runCatching { AssistantMode.valueOf(k) }.getOrNull() ?: continue
                            val act = runCatching { GroupCallAction.valueOf(pObj.optString(k)) }.getOrNull() ?: continue
                            policiesMap[mode] = act
                        }
                    }
                    val phonesArr = o.optJSONArray("memberPhones")
                    val phones = if (phonesArr != null) {
                        List(phonesArr.length()) { k -> phonesArr.optString(k) }.filter { it.isNotBlank() }
                    } else emptyList()
                    val namesArr = o.optJSONArray("memberNames")
                    val names = if (namesArr != null) {
                        List(namesArr.length()) { k -> namesArr.optString(k) }.filter { it.isNotBlank() }
                    } else emptyList()
                    val rLen = o.optString("replyLength", "").takeIf { it.isNotBlank() }?.let {
                        runCatching { ReplyLength.valueOf(it) }.getOrNull()
                    }
                    val disc = o.optString("aiDisclosure", "").takeIf { it.isNotBlank() }?.let {
                        runCatching { AiDisclosureMode.valueOf(it) }.getOrNull()
                    }
                    add(
                        AiCallerGroup(
                            id = o.optLong("id", nextId()),
                            name = name,
                            defaultLanguage = lang,
                            tonePrompt = o.optString("tonePrompt", ""),
                            handoffPriority = o.optString("handoffPriority", "normal").ifBlank { "normal" },
                            modePolicies = policiesMap,
                            memberPhones = phones,
                            memberNames = names,
                            assignedPersonaId = o.optString("assignedPersonaId", "").takeIf { it.isNotBlank() },
                            toneTags = optStringList(o, "toneTags"),
                            replyLength = rLen,
                            aiDisclosure = disc,
                            customGreeting = o.optString("customGreeting", ""),
                            catchphrases = optStringList(o, "catchphrases"),
                            avoidRules = optStringList(o, "avoidRules"),
                            isBuiltInUnknown = o.optBoolean("isBuiltInUnknown", name.equals(UNKNOWN_GROUP_NAME, ignoreCase = true)),
                        ),
                    )
                }
            }
        }.getOrDefault(listOf(DEFAULT_UNKNOWN_GROUP))
    }

    private fun persistContactOverrides(p: SharedPreferences, list: List<AiContactPersonaOverride>) {
        val arr = JSONArray()
        for (ov in list) {
            val policiesObj = JSONObject()
            ov.modePolicies.forEach { (m, act) -> policiesObj.put(m.name, act.name) }
            val o = JSONObject()
                .put("id", ov.id)
                .put("contactKey", ov.contactKey)
                .put("contactName", ov.contactName)
                .put("phoneNumber", ov.phoneNumber)
                .put("tonePrompt", ov.tonePrompt)
                .put("toneTags", JSONArray(ov.toneTags))
                .put("customGreeting", ov.customGreeting)
                .put("catchphrases", JSONArray(ov.catchphrases))
                .put("avoidRules", JSONArray(ov.avoidRules))
                .put("modePolicies", policiesObj)
            ov.assignedPersonaId?.let { o.put("assignedPersonaId", it) }
            ov.defaultLanguage?.let { o.put("defaultLanguage", it.name) }
            ov.replyLength?.let { o.put("replyLength", it.name) }
            ov.aiDisclosure?.let { o.put("aiDisclosure", it.name) }
            arr.put(o)
        }
        p.edit().putString(KEY_CONTACT_OVERRIDES, encryptString(arr.toString())).apply()
    }

    private fun loadContactOverridesInternal(p: SharedPreferences): List<AiContactPersonaOverride> {
        val raw = decryptString(p.getString(KEY_CONTACT_OVERRIDES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val cKey = o.optString("contactKey", "").trim()
                    val cName = o.optString("contactName", "").trim()
                    if (cKey.isEmpty() && cName.isEmpty()) continue
                    val policiesMap = LinkedHashMap<AssistantMode, GroupCallAction>()
                    val pObj = o.optJSONObject("modePolicies")
                    if (pObj != null) {
                        val keys = pObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val m = runCatching { AssistantMode.valueOf(k) }.getOrNull() ?: continue
                            val act = runCatching { GroupCallAction.valueOf(pObj.optString(k)) }.getOrNull() ?: continue
                            policiesMap[m] = act
                        }
                    }
                    add(
                        AiContactPersonaOverride(
                            id = o.optLong("id", nextId()),
                            contactKey = cKey.ifEmpty { buildContactOverrideKey(cName, o.optString("phoneNumber", "")) },
                            contactName = cName.ifEmpty { o.optString("phoneNumber", "Contact") },
                            phoneNumber = o.optString("phoneNumber", ""),
                            assignedPersonaId = o.optString("assignedPersonaId", "").takeIf { it.isNotBlank() },
                            defaultLanguage = o.optString("defaultLanguage", "").takeIf { it.isNotBlank() }?.let {
                                runCatching { GroupLanguage.valueOf(it) }.getOrNull()
                            },
                            tonePrompt = o.optString("tonePrompt", ""),
                            toneTags = optStringList(o, "toneTags"),
                            replyLength = o.optString("replyLength", "").takeIf { it.isNotBlank() }?.let {
                                runCatching { ReplyLength.valueOf(it) }.getOrNull()
                            },
                            aiDisclosure = o.optString("aiDisclosure", "").takeIf { it.isNotBlank() }?.let {
                                runCatching { AiDisclosureMode.valueOf(it) }.getOrNull()
                            },
                            customGreeting = o.optString("customGreeting", ""),
                            catchphrases = optStringList(o, "catchphrases"),
                            avoidRules = optStringList(o, "avoidRules"),
                            modePolicies = policiesMap,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistTrainingRules(p: SharedPreferences, list: List<JarvisTrainingRule>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("category", r.category.name)
                    .put("instruction", r.instruction)
                    .put("examplePrompt", r.examplePrompt)
                    .put("idealBehavior", r.idealBehavior)
                    .put("appliesToLiveCalls", r.appliesToLiveCalls)
                    .put("enabled", r.enabled)
                    .put("hitCount", r.hitCount)
                    .put("createdAtMs", r.createdAtMs),
            )
        }
        p.edit().putString(KEY_TRAINING_RULES, encryptString(arr.toString())).apply()
    }

    private fun loadTrainingRulesInternal(p: SharedPreferences): List<JarvisTrainingRule> {
        val raw = decryptString(p.getString(KEY_TRAINING_RULES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val instr = o.optString("instruction", "").trim()
                    if (instr.isEmpty()) continue
                    val cat = runCatching {
                        TrainingCategory.valueOf(o.optString("category", TrainingCategory.STYLE_PREFERENCE.name))
                    }.getOrDefault(TrainingCategory.STYLE_PREFERENCE)
                    add(
                        JarvisTrainingRule(
                            id = o.optLong("id", nextId()),
                            category = cat,
                            instruction = instr,
                            examplePrompt = o.optString("examplePrompt", ""),
                            idealBehavior = o.optString("idealBehavior", ""),
                            appliesToLiveCalls = o.optBoolean("appliesToLiveCalls", cat.appliesToLiveCallsByDefault),
                            enabled = o.optBoolean("enabled", true),
                            hitCount = o.optInt("hitCount", 0),
                            createdAtMs = o.optLong("createdAtMs", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistContactAliases(p: SharedPreferences, list: List<JarvisContactAlias>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("alias", a.alias)
                    .put("contactName", a.contactName)
                    .put("phoneNumber", a.phoneNumber)
                    .put("notes", a.notes)
                    .put("createdAtMs", a.createdAtMs),
            )
        }
        p.edit().putString(KEY_CONTACT_ALIASES, encryptString(arr.toString())).apply()
    }

    private fun loadContactAliasesInternal(p: SharedPreferences): List<JarvisContactAlias> {
        val raw = decryptString(p.getString(KEY_CONTACT_ALIASES, null)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val alias = o.optString("alias", "").trim()
                    if (alias.isEmpty()) continue
                    add(
                        JarvisContactAlias(
                            id = o.optLong("id", nextId()),
                            alias = alias,
                            contactName = o.optString("contactName", ""),
                            phoneNumber = o.optString("phoneNumber", ""),
                            notes = o.optString("notes", ""),
                            createdAtMs = o.optLong("createdAtMs", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
