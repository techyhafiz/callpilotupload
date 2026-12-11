package com.callpilot.phone.ai

import android.content.Context
import com.callpilot.phone.extensions.config
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.ui.main.AssistantMode
import org.fossify.commons.extensions.baseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.fossify.commons.models.contacts.Contact
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Gemini REST JSON command executor & automatic call summarizer.
 *
 * Uses `models/gemini-3.5-flash-lite` primary (verified ~760 ms structured JSON) with automatic
 * fallback to `models/gemini-3.6-flash` and `models/gemini-2.5-flash`.
 */
object AiCommandAndSummaryClient {
    private val MODEL_ORDER = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-2.5-flash",
    )

    sealed class ParsedAction {
        data class SaveMemory(
            val instruction: String,
            val scope: MemoryScope,
            val targetContactName: String?,
            val targetPhoneNumber: String?,
            val timeWindow: MemoryTimeWindow,
            val expiresAtMs: Long?,
        ) : ParsedAction()

        data class UpdateMemory(
            val matchId: Long?,
            val targetContactName: String?,
            val instruction: String?,
            val scope: MemoryScope?,
            val timeWindow: MemoryTimeWindow?,
            val expiresAtMs: Long?,
        ) : ParsedAction()

        data class ScheduleCall(
            val recipientName: String,
            val phoneNumber: String?,
            val objective: String,
            val scheduledAtMs: Long,
        ) : ParsedAction()

        data class UpdateSchedule(
            val matchId: Long?,
            val recipientName: String?,
            val objective: String?,
            val scheduledAtMs: Long?,
        ) : ParsedAction()

        data class SaveReminder(
            val title: String,
            val detail: String,
            val urgency: String,
        ) : ParsedAction()

        data class CancelSchedule(
            val matchId: Long?,
            val recipientName: String?,
        ) : ParsedAction()

        data class DeleteMemory(
            val matchId: Long?,
            val targetContactName: String?,
        ) : ParsedAction()

        data class SetMode(
            val mode: AssistantMode,
            val durationMinutes: Int = 0,
            val startIsoIst: String? = null,
            val revertTo: AssistantMode = AssistantMode.OFF,
        ) : ParsedAction()

        data class QueryContacts(
            val lastName: String? = null,
            val firstName: String? = null,
            val nameContains: String? = null,
            val startsWith: String? = null,
            val phoneContains: String? = null,
            val groupName: String? = null,
        ) : ParsedAction()

        data class AssignContactsToGroup(
            val groupName: String,
            val selectionSpec: String? = null,
            val contactNames: List<String> = emptyList(),
            val defaultLanguage: GroupLanguage? = null,
            val tonePrompt: String? = null,
        ) : ParsedAction()

        data class ConfigureGroup(
            val groupName: String,
            val defaultLanguage: GroupLanguage? = null,
            val tonePrompt: String? = null,
            val handoffPriority: String? = null,
            val modePolicies: Map<AssistantMode, GroupCallAction>? = null,
            val assignedPersonaName: String? = null,
            val toneTags: List<String>? = null,
            val replyLength: ReplyLength? = null,
            val aiDisclosure: AiDisclosureMode? = null,
            val customGreeting: String? = null,
            val catchphrases: List<String>? = null,
            val avoidRules: List<String>? = null,
        ) : ParsedAction()

        data class SetContactPersona(
            val contactName: String,
            val phoneNumber: String? = null,
            val personaName: String? = null,
            val defaultLanguage: GroupLanguage? = null,
            val tonePrompt: String? = null,
            val toneTags: List<String>? = null,
            val replyLength: ReplyLength? = null,
            val aiDisclosure: AiDisclosureMode? = null,
            val customGreeting: String? = null,
            val catchphrases: List<String>? = null,
            val avoidRules: List<String>? = null,
            val modePolicies: Map<AssistantMode, GroupCallAction>? = null,
        ) : ParsedAction()

        data class ClearContactPersona(
            val contactName: String,
            val phoneNumber: String? = null,
        ) : ParsedAction()

        data class RemoveFromGroup(
            val groupName: String,
            val selectionSpec: String? = null,
            val contactNames: List<String> = emptyList(),
        ) : ParsedAction()

        data object ListGroups : ParsedAction()

        data class CreatePersona(
            val name: String,
            val ownerStylePrompt: String,
            val callerStylePrompt: String? = null,
            val defaultLanguage: GroupLanguage? = null,
            val addressOwnerAs: String? = null,
            val voiceName: String? = null,
            val activateNow: Boolean = true,
            val toneTags: List<String> = emptyList(),
            val replyLength: ReplyLength? = null,
            val aiDisclosure: AiDisclosureMode? = null,
            val customGreeting: String? = null,
            val catchphrases: List<String> = emptyList(),
            val avoidRules: List<String> = emptyList(),
        ) : ParsedAction()

        data class UpdatePersona(
            val name: String,
            val ownerStylePrompt: String? = null,
            val callerStylePrompt: String? = null,
            val defaultLanguage: GroupLanguage? = null,
            val addressOwnerAs: String? = null,
            val voiceName: String? = null,
            val toneTags: List<String>? = null,
            val replyLength: ReplyLength? = null,
            val aiDisclosure: AiDisclosureMode? = null,
            val customGreeting: String? = null,
            val catchphrases: List<String>? = null,
            val avoidRules: List<String>? = null,
        ) : ParsedAction()

        data class SwitchPersona(
            val name: String,
        ) : ParsedAction()

        data class DeletePersona(
            val name: String,
            val confirmed: Boolean = false,
        ) : ParsedAction()

        data object ListPersonas : ParsedAction()

        data class QueryCallLogs(
            val filter: String = "all", // "all" | "missed" | "incoming" | "outgoing" | "blocked" | "ai" | "attention"
            val query: String? = null,
            val limit: Int = 8,
        ) : ParsedAction()

        data class ReadCallTranscript(
            val query: String? = null,
            val recordId: Long? = null,
        ) : ParsedAction()

        data class GetBriefing(
            val period: String = "today",
        ) : ParsedAction()

        data object ListRulesAndState : ParsedAction()

        data class PlaceCall(
            val recipientName: String? = null,
            val phoneNumber: String? = null,
            val confirmed: Boolean = false,
        ) : ParsedAction()

        data class LaunchAiCall(
            val recipientName: String? = null,
            val phoneNumber: String? = null,
            val objective: String = "",
            val confirmed: Boolean = false,
        ) : ParsedAction()

        data class DraftMessage(
            val channel: String = "SMS", // "SMS" | "WHATSAPP"
            val recipientName: String? = null,
            val phoneNumber: String? = null,
            val body: String,
        ) : ParsedAction()

        data class BlockNumber(
            val recipientName: String? = null,
            val phoneNumber: String? = null,
            val confirmed: Boolean = false,
        ) : ParsedAction()

        data class UnblockNumber(
            val recipientName: String? = null,
            val phoneNumber: String? = null,
        ) : ParsedAction()

        data class ToggleScreening(
            val setting: String, // "BLOCK_UNKNOWN" | "BLOCK_HIDDEN" | "BLOCK_140"
            val enabled: Boolean,
        ) : ParsedAction()

        data class DismissAttention(
            val recordId: Long? = null,
            val query: String? = null,
        ) : ParsedAction()

        data class CompleteNote(
            val noteId: Long? = null,
            val query: String? = null,
        ) : ParsedAction()

        data class SetSpeedDial(
            val slot: Int,
            val recipientName: String? = null,
            val phoneNumber: String? = null,
        ) : ParsedAction()

        data class StarContact(
            val recipientName: String? = null,
            val phoneNumber: String? = null,
            val starred: Boolean = true,
        ) : ParsedAction()

        data class TeachTrainingRule(
            val category: TrainingCategory = TrainingCategory.STYLE_PREFERENCE,
            val instruction: String,
            val appliesToLiveCalls: Boolean = true,
        ) : ParsedAction()

        data class SaveContactAlias(
            val alias: String,
            val contactName: String,
            val phoneNumber: String? = null,
            val notes: String = "",
        ) : ParsedAction()

        data class AddDictionaryWord(
            val word: String,
        ) : ParsedAction()
    }

    data class ParsedCommandResponse(
        val reply: String,
        val actions: List<ParsedAction>,
        val suggestedMode: AssistantMode? = null,
        val suggestedReplies: List<Pair<String, String>> = emptyList(),
        val needsToolResult: Boolean = false,
    )

    data class CommandExecutionResult(
        val ok: Boolean,
        val reply: String,
        val createdMemories: List<AiMemoryRule> = emptyList(),
        val createdSchedules: List<ScheduledAiCall> = emptyList(),
        val createdNotesCount: Int = 0,
        val deletedCount: Int = 0,
        val actionBadges: List<String> = emptyList(),
        val requestedMode: AssistantMode? = null,
        val listedContacts: List<ListedContactCandidate> = emptyList(),
        val quickActions: List<JarvisQuickAction> = emptyList(),
        val richCards: List<JarvisRichCard> = emptyList(),
        val toolTrace: List<String> = emptyList(),
        val replyToPrompt: String? = null,
    )

    data class CallSummaryResult(
        val shortSummary: String,
        val needsAttention: Boolean,
        val callbackRequested: Boolean,
        val attentionReason: String?,
    )

    data class GeneratedPersonaDraft(
        val name: String,
        val ownerStylePrompt: String,
        val callerStylePrompt: String,
        val defaultLanguage: GroupLanguage,
        val addressOwnerAs: String,
        val voiceName: String,
        val toneTags: List<String>,
        val replyLength: ReplyLength,
        val aiDisclosure: AiDisclosureMode,
        val customGreeting: String,
        val catchphrases: List<String>,
        val avoidRules: List<String>,
        val usedAi: Boolean = false,
    )

    fun timeOfDayGreetingIst(addressAs: String = "Sir"): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        val hr = cal.get(Calendar.HOUR_OF_DAY)
        val part = when {
            hr in 5..11 -> "Good morning"
            hr in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        val honorific = addressAs.trim().ifEmpty { "Sir" }
        return "$part, $honorific"
    }

    suspend fun sendJarvisChatMessage(
        context: Context,
        userInput: String,
        contacts: List<Contact> = emptyList(),
        recentCalls: List<com.callpilot.phone.models.RecentCall> = emptyList(),
        onModeChange: ((AssistantMode) -> Unit)? = null,
    ): CommandExecutionResult {
        val clean = userInput.trim()
        if (clean.isEmpty()) {
            return CommandExecutionResult(ok = false, reply = "Say or type something for Jarvis first, Sir.")
        }
        val appCtx = context.applicationContext
        AiVaultStore.ensureLoaded(appCtx)
        val priorHistory = AiVaultStore.chatMessages.value
        AiVaultStore.appendChatMessage(appCtx, isUser = true, text = clean)

        val result = executeNaturalLanguageCommand(
            context = appCtx,
            userInput = clean,
            contacts = contacts,
            chatHistory = priorHistory,
            recentCalls = recentCalls,
            onModeChange = onModeChange,
        )
        AiVaultStore.appendChatMessage(
            context = appCtx,
            isUser = false,
            text = result.reply,
            actionBadges = result.actionBadges,
            isError = !result.ok,
            listedContacts = result.listedContacts,
            quickActions = result.quickActions,
            richCards = result.richCards,
            toolTrace = result.toolTrace,
            replyToPrompt = result.replyToPrompt ?: clean,
        )
        return result
    }

    private fun OfflineResultToCommandResult(
        dec: JarvisAgentTools.OfflineDecision,
        cleanPrompt: String,
    ): CommandExecutionResult = CommandExecutionResult(
        ok = true,
        reply = dec.reply,
        actionBadges = dec.actionBadges.distinct(),
        requestedMode = dec.suggestedMode,
        listedContacts = dec.listedContacts,
        quickActions = dec.quickActions,
        richCards = dec.richCards,
        toolTrace = dec.toolTrace,
        replyToPrompt = cleanPrompt,
    )

    suspend fun executeNaturalLanguageCommand(
        context: Context,
        userInput: String,
        contacts: List<Contact> = emptyList(),
        chatHistory: List<JarvisChatMessage> = emptyList(),
        recentCalls: List<com.callpilot.phone.models.RecentCall> = emptyList(),
        onModeChange: ((AssistantMode) -> Unit)? = null,
    ): CommandExecutionResult = withContext(Dispatchers.IO) {
        val clean = userInput.trim()
        if (clean.isEmpty()) {
            return@withContext CommandExecutionResult(ok = false, reply = "Type or speak a command first, Sir.")
        }
        val appCtx = context.applicationContext
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        AiVaultStore.ensureLoaded(appCtx)

        val allContacts = if (contacts.isNotEmpty()) contacts else ContactsCache.getCachedContacts()
        val recentOverride = recentCalls.takeIf { it.isNotEmpty() }
        val activePreset = AiCallSessionManager.state.value.activePreset

        // Instant deterministic handling for `/` slash commands & explicit alias training
        JarvisAgentTools.tryLocalSlashOrOffline(
            context = appCtx,
            rawInput = clean,
            contacts = allContacts,
            recentCallsOverride = recentOverride,
            activeMode = activePreset,
            onModeChange = onModeChange,
            forceOfflineFallback = false,
        )?.let { localHit ->
            return@withContext OfflineResultToCommandResult(localHit, clean)
        }

        if (settings.geminiApiKey.isBlank()) {
            JarvisAgentTools.tryLocalSlashOrOffline(
                context = appCtx,
                rawInput = clean,
                contacts = allContacts,
                recentCallsOverride = recentOverride,
                activeMode = activePreset,
                onModeChange = onModeChange,
                forceOfflineFallback = true,
            )?.let { offlineHit ->
                return@withContext OfflineResultToCommandResult(offlineHit, clean)
            }
            return@withContext CommandExecutionResult(
                ok = false,
                reply = "Add your Gemini API key in Settings -> AI Engines to unlock open-ended reasoning, Sir — or try `/brief`, `/missed`, `/calls`, or `/train <rule>` offline right now.",
                quickActions = listOf(
                    JarvisQuickAction(label = "Daily Briefing", actionType = "SEND_PROMPT", payload = "/brief"),
                    JarvisQuickAction(label = "Missed Calls", actionType = "SEND_PROMPT", payload = "/missed"),
                    JarvisQuickAction(label = "Train Jarvis", actionType = "OPEN_TRAINING"),
                    JarvisQuickAction(label = "Open Setup Wizard", actionType = "OPEN_WIZARD"),
                ),
                replyToPrompt = clean,
            )
        }

        val combinedHintQuery = (chatHistory.takeLast(4).map { it.text } + clean).joinToString(" ")
        val contactHints = buildContactHints(combinedHintQuery, allContacts)
        val activePersona = AiVaultStore.getActivePersona(appCtx)
        val personasSummary = AiVaultStore.personas.value.joinToString("\n") { p ->
            "- name=${p.name} (active=${p.id == activePersona.id}, lockedDefault=${p.isLockedDefault}, ownerCall='${p.addressOwnerAs}', lang=${p.defaultLanguage.name}): ownerStyle='${p.ownerStylePrompt}'"
        }
        val groupsSummary = AiVaultStore.callerGroups.value.joinToString("\n") { g ->
            val policies = g.modePolicies.entries.joinToString(",") { "${it.key.name}=${it.value.name}" }.ifEmpty { "default" }
            "- name=${g.name} lang=${g.defaultLanguage.name} priority=${g.handoffPriority} persona=${g.assignedPersonaId ?: "global"} members=${g.memberNames.size} modePolicies=[$policies] tone='${g.tonePrompt}'"
        }.ifEmpty { "None configured yet" }
        val overridesSummary = AiVaultStore.contactOverrides.value.take(20).joinToString("\n") { o ->
            "- contact=${o.contactName.ifBlank { o.phoneNumber }} persona=${o.assignedPersonaId ?: "inherit"} lang=${o.defaultLanguage?.name ?: "inherit"} tone='${o.tonePrompt}'"
        }.ifEmpty { "None configured yet" }
        val lastListedSummary = AiVaultStore.getLastListedContacts().take(40).joinToString("\n") { c ->
            "${c.index}. ${c.name} (${c.phoneNumber})"
        }.ifEmpty { "None" }
        val existingMemories = AiVaultStore.memories.value.take(20).joinToString("\n") { m ->
            "- id=${m.id} scope=${m.scope.name} contact=${m.targetContactName ?: "-"} window=${m.timeWindow.name}: ${m.instruction}"
        }.ifEmpty { "None" }
        val existingSchedules = AiVaultStore.scheduledCalls.value
            .filter { it.status == ScheduledCallStatus.PENDING }
            .take(15)
            .joinToString("\n") { s ->
                "- id=${s.id} name=${s.recipientName} phone=${s.phoneNumber} at=${ScheduledAiCallScheduler.formatScheduleTimeIst(s.scheduledAtMs)}: ${s.objective}"
            }.ifEmpty { "None" }
        val recentCallsSummary = AiVaultStore.callRecords.value.take(8).joinToString("\n") { r ->
            "- id=${r.id} ${r.callerName.ifBlank { r.phoneNumber }} (${r.direction}, ${r.modeLabel}): ${r.shortSummary}"
        }.ifEmpty { "None" }
        val activeNotesSummary = AiSettingsStore.notes.value.filter { !it.dismissed }.take(8).joinToString("\n") { n ->
            "- id=${n.id} [${n.kind}/${n.urgency}] ${n.title}: ${n.detail}"
        }.ifEmpty { "None" }
        val trainingRulesSummary = AiVaultStore.activeTrainingRulesForChat(appCtx).take(20).joinToString("\n") { r ->
            "- [${r.category.label}${if (r.appliesToLiveCalls) ", LiveCalls" else ""}] ${r.instruction}"
        }.ifEmpty { "None trained yet" }
        val aliasesSummary = AiVaultStore.contactAliases.value.take(25).joinToString("\n") { a ->
            "- '${a.alias}' -> ${a.contactName} (${a.phoneNumber})"
        }.ifEmpty { "None saved yet" }

        val nowMs = System.currentTimeMillis()
        val cfg = appCtx.config
        val bc = appCtx.baseConfig
        val systemInstruction = buildString {
            appendLine("You are ${activePersona.name}, ${settings.ownerName}'s loyal, hyper-capable personal Jarvis AI companion inside CallPilot.")
            appendLine("Active Owner-Facing Persona: ${activePersona.ownerStylePrompt}")
            appendLine("Address the owner as '${activePersona.addressOwnerAs}'. Respond in 1 to 3 crisp, witty, effortless sentences in character unless asked for detail.")
            appendLine("Context: Multi-turn agentic text/voice assistant for CallPilot (Android dialer, call screening, call log, AI calls, contacts, SMS/WhatsApp, training).")
            appendLine("Current IST time: ${AiSettingsStore.nowIstString()} (epochMs=$nowMs). Active mode: ${activePreset.name}. Call shields: BlockUnknown=${bc.blockUnknownNumbers}, BlockHidden=${bc.blockHiddenNumbers}, Block140Spam=${cfg.block140Telemarketers}.")
            appendLine("Return strict JSON ONLY matching:")
            appendLine("""{"reply": "concise reply from ${activePersona.name} (never fabricate call logs or stats; use inspection actions with needsToolResult=true first when you need device data; never write numbered contact lists in prose if QUERY_CONTACTS renders UI cards)", "needsToolResult": false, "suggestedMode": "OPTIONAL: BUSY|DRIVING|SLEEPING|EXAM|LECTURE|OFF", "suggestedReplies": [{"label": "button label", "prompt": "exact follow-up command"}], "actions": [{"type": "QUERY_CALL_LOGS|READ_CALL_TRANSCRIPT|GET_BRIEFING|LIST_RULES_AND_STATE|PLACE_CALL|LAUNCH_AI_CALL|DRAFT_MESSAGE|BLOCK_NUMBER|UNBLOCK_NUMBER|TOGGLE_SCREENING|DISMISS_ATTENTION|COMPLETE_NOTE|SET_SPEED_DIAL|STAR_CONTACT|TEACH_TRAINING_RULE|SAVE_CONTACT_ALIAS|ADD_DICTIONARY_WORD|SAVE_MEMORY|UPDATE_MEMORY|SCHEDULE_CALL|UPDATE_SCHEDULE|SAVE_REMINDER|CANCEL_SCHEDULE|DELETE_MEMORY|SET_MODE|QUERY_CONTACTS|ASSIGN_CONTACTS_TO_GROUP|CONFIGURE_GROUP|SET_CONTACT_PERSONA|CLEAR_CONTACT_PERSONA|REMOVE_FROM_GROUP|LIST_GROUPS|CREATE_PERSONA|UPDATE_PERSONA|SWITCH_PERSONA|DELETE_PERSONA|LIST_PERSONAS|NONE", "filter": "all|missed|incoming|outgoing|blocked|ai|attention", "query": "...", "recordId": 0, "limit": 8, "channel": "SMS|WHATSAPP", "body": "...", "confirmed": false, "setting": "BLOCK_UNKNOWN|BLOCK_HIDDEN|BLOCK_140", "enabled": true, "slot": 2, "starred": true, "category": "STYLE_PREFERENCE|CALLER_FAQ|BEHAVIOR_RULE|CHAT_CORRECTION", "appliesToLiveCalls": true, "alias": "...", "word": "...", "instruction": "...", "scope": "CONTACT_SPECIFIC|GENERAL_CALLERS|OWNER_PRIVATE", "targetContactName": "...", "targetPhoneNumber": "...", "timeWindow": "ANYTIME|MORNING|AFTERNOON|EVENING|NIGHT", "expiresToday": false, "durationMinutes": 0, "recipientName": "...", "phoneNumber": "...", "objective": "...", "scheduledIsoIst": "YYYY-MM-DDTHH:mm:ss+05:30", "delayMinutes": 0, "title": "...", "detail": "...", "urgency": "normal|high", "mode": "BUSY|DRIVING|SLEEPING|EXAM|LECTURE|OFF", "startIsoIst": "", "revertToMode": "OFF|BUSY", "matchId": 0, "lastName": "...", "firstName": "...", "nameContains": "...", "startsWith": "...", "phoneContains": "...", "groupName": "...", "selection": "1-5,7,8", "contactNames": ["..."], "defaultLanguage": "HINDI|ENGLISH|ADAPTIVE", "tonePrompt": "...", "toneTags": ["Formal","Warm"], "replyLength": "ULTRA_BRIEF|BALANCED|CONVERSATIONAL", "aiDisclosure": "ADAPTIVE|ALWAYS_UPFRONT|SUBTLE_ASSISTANT", "customGreeting": "...", "catchphrases": ["..."], "avoidRules": ["..."], "handoffPriority": "high|normal|strict", "modePolicies": {"BUSY": "RING_DIRECTLY|SCREEN_FIRST|MODE_DEFAULT"}, "assignedPersonaName": "...", "personaName": "...", "ownerStylePrompt": "...", "callerStylePrompt": "...", "addressOwnerAs": "...", "voiceName": "Charon|Puck|Kore|Aoede|Fenrir", "activateNow": true}]}""")
            appendLine()
            appendLine("Agentic Tool Loop & Phone Capability Rules:")
            appendLine("- Two-Step Inspection: When asked about recent/missed calls, call transcripts, daily briefing/analytics, or full device rules/blocked/speed-dial state that aren't in the snippet below, emit `QUERY_CALL_LOGS`, `READ_CALL_TRANSCRIPT`, `GET_BRIEFING`, or `LIST_RULES_AND_STATE` with `\"needsToolResult\": true` so the runtime feeds back real observations for your final grounded answer.")
            appendLine("- Timed Caller Rules & Scheduled Modes: If owner says 'if anyone calls for next 2 hours tell them I'm at a party', emit `SAVE_MEMORY` with `scope=\"GENERAL_CALLERS\"` and `durationMinutes=120`. If owner asks to turn on a mode for a duration or at a later time (e.g. 'Exam mode for 2 hours', 'Sleep mode at 11 PM for 8 hours'), emit `SET_MODE` with `durationMinutes`, optional `startIsoIst`, and `revertToMode` ('OFF' or 'BUSY').")
            appendLine("- Placing Calls & Safety Gates: Use `PLACE_CALL` to dial directly, `LAUNCH_AI_CALL` (with `objective`) to send AI on an outbound call, `BLOCK_NUMBER` to block spam/callers, `DRAFT_MESSAGE` (channel SMS or WHATSAPP, with helpful natural `body`) to compose messages. Keep `\"confirmed\": false` unless the user already typed explicit confirmation.")
            appendLine("- Training & Nicknames: Whenever ${settings.ownerName} teaches a preference/habit/FAQ ('from now on...', 'always...', 'tell callers...', 'remember my gate closes at 10'), emit `TEACH_TRAINING_RULE`. Whenever they define a nickname ('Papa is Ramesh', 'when I say Boss call Rajeev'), emit `SAVE_CONTACT_ALIAS`. Always follow every rule listed under Learned Training Preferences below.")
            appendLine("- Device & Screening Actions: `TOGGLE_SCREENING` (BLOCK_UNKNOWN / BLOCK_HIDDEN / BLOCK_140), `SET_SPEED_DIAL` (slot 1..9), `STAR_CONTACT`, `DISMISS_ATTENTION`, `COMPLETE_NOTE`, `ADD_DICTIONARY_WORD`.")
            appendLine("- Groups, Personas & Contacts: `QUERY_CONTACTS`, `ASSIGN_CONTACTS_TO_GROUP`, `CONFIGURE_GROUP`, `SET_CONTACT_PERSONA`, `CLEAR_CONTACT_PERSONA`, `CREATE_PERSONA`, `UPDATE_PERSONA`, `SWITCH_PERSONA`, `DELETE_PERSONA`, `LIST_PERSONAS`. Never invent contact names or phone numbers; check Aliases, Matched Contacts, or Last Listed Contacts.")
            appendLine()
            appendLine("Learned Training Preferences (MUST FOLLOW):")
            appendLine(trainingRulesSummary)
            appendLine()
            appendLine("Saved Contact Nicknames / Aliases:")
            appendLine(aliasesSummary)
            appendLine()
            appendLine("Persona Library (Total=${AiVaultStore.personas.value.size}):")
            appendLine(personasSummary)
            appendLine()
            appendLine("Caller Groups:")
            appendLine(groupsSummary)
            appendLine()
            appendLine("Per-Contact Persona Overrides:")
            appendLine(overridesSummary)
            appendLine()
            appendLine("Last Listed Numbered Contacts (use indices for 'selection'):")
            appendLine(lastListedSummary)
            appendLine()
            appendLine("Matched/Saved Contacts:")
            appendLine(contactHints.ifEmpty { "None loaded" })
            appendLine()
            appendLine("Current Memories:")
            appendLine(existingMemories)
            appendLine()
            appendLine("Pending Scheduled Calls:")
            appendLine(existingSchedules)
            appendLine()
            appendLine("Recent AI Call Summaries:")
            appendLine(recentCallsSummary)
            appendLine()
            appendLine("Active Notes & Reminders:")
            appendLine(activeNotesSummary)
        }

        val contents = buildChatContentsJson(chatHistory, clean)
        val rawJson = callGeminiChatJson(settings.geminiApiKey, systemInstruction, contents)
        val hop1Parsed = rawJson?.let { parseCommandJson(it, nowMs) }
        if (hop1Parsed == null) {
            JarvisAgentTools.tryLocalSlashOrOffline(
                context = appCtx,
                rawInput = clean,
                contacts = allContacts,
                recentCallsOverride = recentOverride,
                activeMode = activePreset,
                onModeChange = onModeChange,
                forceOfflineFallback = true,
            )?.let { offlineHit ->
                return@withContext OfflineResultToCommandResult(offlineHit, clean)
            }
            val msg = if (rawJson == null) {
                "Apologies, ${activePersona.addressOwnerAs} — I couldn't reach Gemini right now. You can still run `/brief`, `/missed`, `/calls`, or `/train` offline."
            } else {
                "I didn't quite catch that structure, ${activePersona.addressOwnerAs}. Could you phrase that again?"
            }
            return@withContext CommandExecutionResult(
                ok = false,
                reply = msg,
                quickActions = listOf(
                    JarvisQuickAction("Daily Briefing", "SEND_PROMPT", payload = "/brief"),
                    JarvisQuickAction("Missed Calls", "SEND_PROMPT", payload = "/missed"),
                ),
                replyToPrompt = clean,
            )
        }

        val richCardsOut = mutableListOf<JarvisRichCard>()
        val toolTraceOut = mutableListOf<String>()
        val collectedObservations = mutableListOf<String>()

        val createdMemories = mutableListOf<AiMemoryRule>()
        val createdSchedules = mutableListOf<ScheduledAiCall>()
        val unresolvedContacts = mutableListOf<String>()
        val actionBadges = mutableListOf<String>()
        val quickActions = mutableListOf<JarvisQuickAction>()
        val appendedTextBlocks = mutableListOf<String>()

        // Multi-step Agentic Inspection Loop (Hop 1 -> Local Tool Observations -> Optional Hop 2 Gemini Synthesis)
        val inspectOutputs = mutableListOf<JarvisAgentTools.ToolRunOutput>()
        for (action in hop1Parsed.actions) {
            when (action) {
                is ParsedAction.QueryCallLogs -> {
                    val out = JarvisAgentTools.queryCallLogsTool(
                        context = appCtx,
                        contacts = allContacts,
                        recentCallsOverride = recentOverride,
                        filter = action.filter,
                        query = action.query,
                        limit = action.limit,
                    )
                    inspectOutputs.add(out)
                }
                is ParsedAction.ReadCallTranscript -> {
                    inspectOutputs.add(JarvisAgentTools.readCallTranscriptTool(action.query, action.recordId))
                }
                is ParsedAction.GetBriefing -> {
                    inspectOutputs.add(JarvisAgentTools.buildBriefingTool(appCtx, allContacts, recentOverride, activePreset))
                }
                ParsedAction.ListRulesAndState -> {
                    inspectOutputs.add(JarvisAgentTools.inspectRulesAndStateTool(appCtx))
                }
                is ParsedAction.QueryContacts -> if (hop1Parsed.needsToolResult) {
                    val memberFilter = action.groupName?.takeIf { it.isNotBlank() }?.let { gName ->
                        AiVaultStore.callerGroups.value.firstOrNull { it.name.equals(gName, ignoreCase = true) }
                            ?.memberPhones
                            ?.map { AiVaultStore.normalizedDigitsLast10(it) }
                            ?.filter { it.isNotBlank() }
                            ?.toSet()
                    }
                    val found = queryContactsMatching(
                        contacts = allContacts,
                        lastName = action.lastName,
                        firstName = action.firstName,
                        nameContains = action.nameContains,
                        startsWith = action.startsWith,
                        phoneContains = action.phoneContains,
                        memberPhonesFilter = memberFilter,
                    )
                    val obs = if (found.isEmpty()) {
                        "CONTACT_SEARCH: No contacts matched."
                    } else {
                        "CONTACT_SEARCH (${found.size} matches):\n" + found.take(12).joinToString("\n") {
                            "${it.index}. ${it.name} (${it.phoneNumber})"
                        }
                    }
                    inspectOutputs.add(
                        JarvisAgentTools.ToolRunOutput(
                            observationText = obs,
                            traceLabel = "Searched contacts (${found.size} found)",
                            listedContacts = found,
                            actionBadges = if (found.isNotEmpty()) listOf("Found ${found.size} contact${if (found.size == 1) "" else "s"}") else emptyList(),
                        ),
                    )
                }
                else -> Unit
            }
        }

        inspectOutputs.forEach { out ->
            collectedObservations.add(out.observationText)
            toolTraceOut.add(out.traceLabel)
            richCardsOut.addAll(out.richCards)
            actionBadges.addAll(out.actionBadges)
            quickActions.addAll(out.quickActions)
        }

        val parsed = if (collectedObservations.isNotEmpty() && hop1Parsed.needsToolResult) {
            val followUpContents = JSONArray(contents.toString()).apply {
                put(
                    JSONObject()
                        .put("role", "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", rawJson))),
                )
                put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "[TOOL_RESULTS]\n" + collectedObservations.joinToString("\n\n") +
                                        "\n\nUsing ONLY the real data above, provide the final concise Jarvis JSON response (set needsToolResult=false and do NOT re-emit already-executed inspection tools unless searching something new).",
                                ),
                            ),
                        ),
                )
            }
            val hop2Raw = callGeminiChatJson(settings.geminiApiKey, systemInstruction, followUpContents)
            hop2Raw?.let { parseCommandJson(it, nowMs) } ?: hop1Parsed
        } else {
            hop1Parsed
        }

        var notesAdded = 0
        var deletedCount = 0
        var requestedMode: AssistantMode? = null
        var listedContactsOut: List<ListedContactCandidate> = inspectOutputs.lastOrNull { it.listedContacts.isNotEmpty() }?.listedContacts.orEmpty()

        for (action in parsed.actions) {
            when (action) {
                is ParsedAction.SaveMemory -> {
                    val resolvedContact = findContact(allContacts, action.targetContactName, action.targetPhoneNumber)
                    val resolvedName = resolvedContact?.first ?: action.targetContactName
                    val resolvedNum = resolvedContact?.second ?: action.targetPhoneNumber
                    val mem = AiVaultStore.addMemory(
                        context = appCtx,
                        instruction = action.instruction,
                        scope = action.scope,
                        targetContactName = resolvedName,
                        targetPhoneNumber = resolvedNum,
                        timeWindow = action.timeWindow,
                        expiresAtMs = action.expiresAtMs,
                    )
                    createdMemories.add(mem)
                    val label = resolvedName ?: action.scope.label
                    val expTag = mem.expiresAtMs?.let { " • Until ${ModeScheduleManager.formatClockIst(it, nowMs)}" }.orEmpty()
                    actionBadges.add("Saved memory • $label (${action.timeWindow.shortLabel})$expTag")
                    quickActions.add(JarvisQuickAction(label = "Undo", actionType = "UNDO_MEMORY", targetId = mem.id))
                }

                is ParsedAction.UpdateMemory -> {
                    val existing = AiVaultStore.memories.value.firstOrNull { item ->
                        (action.matchId != null && item.id == action.matchId) ||
                            (!action.targetContactName.isNullOrBlank() &&
                                (item.targetContactName?.contains(action.targetContactName, ignoreCase = true) == true ||
                                    item.instruction.contains(action.targetContactName, ignoreCase = true)))
                    } ?: AiVaultStore.memories.value.singleOrNull()
                    if (existing != null) {
                        val resolvedTarget = action.targetContactName?.let { findContact(allContacts, it, null) }
                        val updated = AiVaultStore.updateMemory(
                            context = appCtx,
                            id = existing.id,
                            instruction = action.instruction,
                            scope = action.scope,
                            targetContactName = resolvedTarget?.first ?: action.targetContactName,
                            targetPhoneNumber = resolvedTarget?.second,
                            timeWindow = action.timeWindow,
                            expiresAtMs = action.expiresAtMs,
                        )
                        if (updated != null) {
                            createdMemories.add(updated)
                            actionBadges.add("Updated memory • ${updated.targetContactName ?: updated.scope.label}")
                        }
                    } else if (!action.instruction.isNullOrBlank()) {
                        val resolvedContact = findContact(allContacts, action.targetContactName, null)
                        val mem = AiVaultStore.addMemory(
                            context = appCtx,
                            instruction = action.instruction,
                            scope = action.scope ?: if (action.targetContactName != null) MemoryScope.CONTACT_SPECIFIC else MemoryScope.GENERAL_CALLERS,
                            targetContactName = resolvedContact?.first ?: action.targetContactName,
                            targetPhoneNumber = resolvedContact?.second,
                            timeWindow = action.timeWindow ?: MemoryTimeWindow.ANYTIME,
                            expiresAtMs = action.expiresAtMs,
                        )
                        createdMemories.add(mem)
                        actionBadges.add("Saved memory • ${mem.targetContactName ?: mem.scope.label}")
                    }
                }

                is ParsedAction.ScheduleCall -> {
                    val resolvedContact = findContact(allContacts, action.recipientName, action.phoneNumber)
                    val resolvedName = resolvedContact?.first ?: action.recipientName
                    val resolvedNum = (resolvedContact?.second ?: action.phoneNumber)?.trim().orEmpty()
                    val digits = resolvedNum.filter { it.isDigit() }
                    if (digits.length < 3) {
                        unresolvedContacts.add(resolvedName.ifBlank { "recipient" })
                    } else {
                        val sched = AiVaultStore.addScheduledCall(
                            context = appCtx,
                            recipientName = resolvedName.ifBlank { resolvedNum },
                            phoneNumber = resolvedNum,
                            objective = action.objective,
                            scheduledAtMs = action.scheduledAtMs,
                            preset = if (activePreset == AssistantMode.OFF) AssistantMode.BUSY else activePreset,
                        )
                        ScheduledAiCallScheduler.schedule(appCtx, sched)
                        createdSchedules.add(sched)
                        actionBadges.add("Scheduled • ${sched.recipientName} (${ScheduledAiCallScheduler.formatScheduleTimeIst(sched.scheduledAtMs)})")
                        quickActions.add(JarvisQuickAction(label = "Call Now", actionType = "CALL_SCHEDULE_NOW", targetId = sched.id))
                        quickActions.add(JarvisQuickAction(label = "Undo", actionType = "UNDO_SCHEDULE", targetId = sched.id))
                    }
                }

                is ParsedAction.UpdateSchedule -> {
                    val candidates = AiVaultStore.scheduledCalls.value.filter {
                        it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED
                    }
                    val existing = candidates.firstOrNull { item ->
                        (action.matchId != null && item.id == action.matchId) ||
                            (!action.recipientName.isNullOrBlank() &&
                                item.recipientName.contains(action.recipientName, ignoreCase = true))
                    } ?: candidates.singleOrNull()
                    if (existing != null) {
                        val updated = AiVaultStore.updateScheduledCall(
                            context = appCtx,
                            id = existing.id,
                            scheduledAtMs = action.scheduledAtMs,
                            objective = action.objective,
                            recipientName = action.recipientName,
                        )
                        if (updated != null) {
                            ScheduledAiCallScheduler.schedule(appCtx, updated)
                            createdSchedules.add(updated)
                            actionBadges.add("Rescheduled • ${updated.recipientName} (${ScheduledAiCallScheduler.formatScheduleTimeIst(updated.scheduledAtMs)})")
                        }
                    } else {
                        appendedTextBlocks.add("No matching pending or failed scheduled call found to update.")
                    }
                }

                is ParsedAction.SaveReminder -> {
                    AiSettingsStore.addNote(
                        context = appCtx,
                        kind = "reminder",
                        title = action.title,
                        detail = action.detail,
                        urgency = action.urgency,
                        callbackRequested = false,
                    )
                    notesAdded++
                    actionBadges.add("Saved reminder • ${action.title}")
                }

                is ParsedAction.CancelSchedule -> {
                    val candidates = AiVaultStore.scheduledCalls.value.filter {
                        it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED
                    }
                    val match = candidates.firstOrNull { item ->
                        (action.matchId != null && item.id == action.matchId) ||
                            (!action.recipientName.isNullOrBlank() &&
                                item.recipientName.contains(action.recipientName, ignoreCase = true))
                    } ?: candidates.singleOrNull()
                    if (match != null) {
                        ScheduledAiCallScheduler.cancel(appCtx, match.id)
                        AiVaultStore.deleteScheduledCall(appCtx, match.id)
                        deletedCount++
                        actionBadges.add("Cancelled • ${match.recipientName}")
                    } else {
                        appendedTextBlocks.add("No matching pending or failed scheduled call found to cancel.")
                    }
                }

                is ParsedAction.DeleteMemory -> {
                    val match = AiVaultStore.memories.value.firstOrNull { item ->
                        (action.matchId != null && item.id == action.matchId) ||
                            (!action.targetContactName.isNullOrBlank() &&
                                (item.targetContactName?.contains(action.targetContactName, ignoreCase = true) == true ||
                                    item.instruction.contains(action.targetContactName, ignoreCase = true)))
                    }
                    if (match != null) {
                        AiVaultStore.deleteMemory(appCtx, match.id)
                        deletedCount++
                        actionBadges.add("Deleted memory")
                    }
                }

                is ParsedAction.SetMode -> {
                    val startMs = action.startIsoIst?.let { parseIsoIstToEpochMs(it) }
                    if (startMs != null && startMs > nowMs + 30_000L) {
                        val sched = ModeScheduleManager.scheduleFutureMode(
                            context = appCtx,
                            mode = action.mode,
                            startsAtMs = startMs,
                            durationMinutes = action.durationMinutes.takeIf { it > 0 },
                            revertTo = action.revertTo,
                            nowMs = nowMs,
                        )
                        val startStr = ModeScheduleManager.formatClockIst(sched.startsAtMs, nowMs)
                        actionBadges.add("Scheduled • ${action.mode.label} ($startStr)")
                    } else if (action.durationMinutes > 0 && action.mode != AssistantMode.OFF) {
                        val st = ModeScheduleManager.activateMode(
                            context = appCtx,
                            mode = action.mode,
                            durationMinutes = action.durationMinutes,
                            revertTo = action.revertTo,
                            nowMs = nowMs,
                        )
                        requestedMode = action.mode
                        onModeChange?.invoke(action.mode)
                        val durLabel = JarvisAgentTools.formatDurationMinutesShort(action.durationMinutes)
                        val endStr = ModeScheduleManager.formatClockIst(st.activeExpiresAtMs, nowMs)
                        actionBadges.add("Mode • ${action.mode.label} ($durLabel, until $endStr)")
                    } else {
                        ModeScheduleManager.activateMode(appCtx, action.mode, nowMs = nowMs)
                        requestedMode = action.mode
                        onModeChange?.invoke(action.mode)
                        actionBadges.add("Mode • ${action.mode.label}")
                    }
                }

                is ParsedAction.QueryContacts -> {
                    val groupPhones = action.groupName?.let { gName ->
                        AiVaultStore.callerGroups.value.firstOrNull { it.name.equals(gName, ignoreCase = true) }
                            ?.memberPhones?.map { AiVaultStore.normalizedDigitsLast10(it) }?.toSet()
                    }
                    val matches = queryContactsMatching(
                        contacts = allContacts,
                        lastName = action.lastName,
                        firstName = action.firstName,
                        nameContains = action.nameContains,
                        startsWith = action.startsWith,
                        phoneContains = action.phoneContains,
                        memberPhonesFilter = groupPhones,
                    )
                    AiVaultStore.setLastListedContacts(matches)
                    listedContactsOut = matches
                    if (matches.isEmpty()) {
                        appendedTextBlocks.add("No contacts matched that query.")
                        actionBadges.add("0 contacts matched")
                    } else {
                        actionBadges.add("Found ${matches.size} contacts")
                    }
                }

                is ParsedAction.AssignContactsToGroup -> {
                    val lastListed = AiVaultStore.getLastListedContacts()
                    val selectedMembers = mutableListOf<Pair<String, String>>()
                    val contactIds = mutableListOf<Long>()

                    val spec = action.selectionSpec?.trim().orEmpty()
                    if (spec.isNotEmpty() && lastListed.isNotEmpty()) {
                        val idxs = parseSelectionIndices(spec, lastListed.size)
                        for (idx in idxs) {
                            val item = lastListed.firstOrNull { it.index == idx } ?: continue
                            selectedMembers.add(item.name to item.phoneNumber)
                            if (item.contactId > 0L) contactIds.add(item.contactId)
                        }
                    }
                    for (nameOrNum in action.contactNames) {
                        val found = findContact(allContacts, nameOrNum, nameOrNum)
                        if (found != null) {
                            selectedMembers.add(found)
                            allContacts.firstOrNull { it.name.equals(found.first, ignoreCase = true) }
                                ?.let { c -> if (c.contactId > 0) contactIds.add(c.contactId.toLong()) }
                        }
                    }
                    if (selectedMembers.isNotEmpty()) {
                        val grp = AiVaultStore.addMembersToGroup(
                            context = appCtx,
                            groupName = action.groupName,
                            members = selectedMembers,
                            defaultLanguage = action.defaultLanguage,
                            tonePrompt = action.tonePrompt,
                        )
                        val synced = com.callpilot.phone.helpers.ContactCategoryHelper.assignContactsToGroup(
                            context = appCtx,
                            contactIds = contactIds,
                            groupTitle = grp.name,
                        )
                        val syncSuffix = if (synced > 0) " (Contacts synced)" else ""
                        actionBadges.add("Added ${selectedMembers.size} -> ${grp.name}$syncSuffix")
                    } else {
                        unresolvedContacts.add("selected contacts for ${action.groupName}")
                    }
                }

                is ParsedAction.ConfigureGroup -> {
                    val assignedId = action.assignedPersonaName?.let { pName ->
                        AiVaultStore.personas.value.firstOrNull {
                            it.id.equals(pName, ignoreCase = true) || it.name.equals(pName, ignoreCase = true)
                        }?.id
                    }
                    val grp = AiVaultStore.upsertCallerGroup(
                        context = appCtx,
                        name = action.groupName,
                        defaultLanguage = action.defaultLanguage,
                        tonePrompt = action.tonePrompt,
                        handoffPriority = action.handoffPriority,
                        modePolicies = action.modePolicies,
                        assignedPersonaId = assignedId,
                        toneTags = action.toneTags,
                        replyLength = action.replyLength,
                        aiDisclosure = action.aiDisclosure,
                        customGreeting = action.customGreeting,
                        catchphrases = action.catchphrases,
                        avoidRules = action.avoidRules,
                    )
                    actionBadges.add("Configured • ${grp.name} (${grp.defaultLanguage.label})")
                }

                is ParsedAction.SetContactPersona -> {
                    val resolved = findContact(allContacts, action.contactName, action.phoneNumber)
                    val resolvedName = resolved?.first ?: action.contactName.ifBlank { action.phoneNumber.orEmpty() }
                    val resolvedPhone = resolved?.second ?: action.phoneNumber.orEmpty()
                    val matchedPersona = action.personaName?.let { pName ->
                        AiVaultStore.personas.value.firstOrNull {
                            it.id.equals(pName, ignoreCase = true) || it.name.equals(pName, ignoreCase = true)
                        }
                    }
                    if (resolvedName.isNotBlank() || resolvedPhone.isNotBlank()) {
                        val savedOv = AiVaultStore.upsertContactOverride(
                            context = appCtx,
                            contactName = resolvedName,
                            phoneNumber = resolvedPhone,
                            assignedPersonaId = matchedPersona?.id,
                            defaultLanguage = action.defaultLanguage,
                            tonePrompt = action.tonePrompt,
                            toneTags = action.toneTags,
                            replyLength = action.replyLength,
                            aiDisclosure = action.aiDisclosure,
                            customGreeting = action.customGreeting,
                            catchphrases = action.catchphrases,
                            avoidRules = action.avoidRules,
                            modePolicies = action.modePolicies,
                        )
                        val personaLabel = matchedPersona?.name ?: action.defaultLanguage?.label ?: "Custom rules"
                        actionBadges.add("${savedOv.contactName.ifBlank { savedOv.phoneNumber }} • $personaLabel")
                    } else if (action.contactName.isNotBlank()) {
                        unresolvedContacts.add(action.contactName)
                    }
                }

                is ParsedAction.ClearContactPersona -> {
                    val resolved = findContact(allContacts, action.contactName, action.phoneNumber)
                    val targetName = resolved?.first ?: action.contactName
                    val targetPhone = resolved?.second ?: action.phoneNumber
                    val cleared = AiVaultStore.clearContactOverride(appCtx, targetName, targetPhone)
                    if (cleared) {
                        deletedCount++
                        actionBadges.add("Reset • ${targetName.ifBlank { targetPhone.orEmpty() }}")
                    }
                }

                is ParsedAction.RemoveFromGroup -> {
                    val lastListed = AiVaultStore.getLastListedContacts()
                    val targets = mutableListOf<String>()
                    val contactIds = mutableListOf<Long>()
                    val spec = action.selectionSpec?.trim().orEmpty()
                    if (spec.isNotEmpty() && lastListed.isNotEmpty()) {
                        parseSelectionIndices(spec, lastListed.size).forEach { idx ->
                            lastListed.firstOrNull { it.index == idx }?.let { item ->
                                targets.add(item.phoneNumber)
                                if (item.contactId > 0L) contactIds.add(item.contactId)
                            }
                        }
                    }
                    for (nameOrNum in action.contactNames) {
                        val found = findContact(allContacts, nameOrNum, nameOrNum)
                        if (found != null) {
                            targets.add(found.second.ifBlank { found.first })
                            allContacts.firstOrNull { it.name.equals(found.first, ignoreCase = true) }
                                ?.let { c -> if (c.contactId > 0) contactIds.add(c.contactId.toLong()) }
                        } else {
                            targets.add(nameOrNum)
                        }
                    }
                    if (targets.isNotEmpty()) {
                        AiVaultStore.removeMembersFromGroup(appCtx, action.groupName, targets)
                        val syncedRemoved = if (contactIds.isNotEmpty()) {
                            com.callpilot.phone.helpers.ContactCategoryHelper.removeContactsFromGroup(
                                context = appCtx,
                                contactIds = contactIds.distinct(),
                                groupTitle = action.groupName,
                            )
                        } else {
                            0
                        }
                        val syncSuffix = if (syncedRemoved > 0) " (Contacts synced)" else ""
                        actionBadges.add("Updated • ${action.groupName}$syncSuffix")
                    }
                }

                ParsedAction.ListGroups -> {
                    val listText = AiVaultStore.callerGroups.value.joinToString("\n") { g ->
                        "• ${g.name} (${g.memberNames.size} members, ${g.defaultLanguage.label})"
                    }.ifEmpty { "No caller groups configured yet." }
                    appendedTextBlocks.add(listText)
                    actionBadges.add("${AiVaultStore.callerGroups.value.size} groups")
                }

                is ParsedAction.CreatePersona -> {
                    val created = AiVaultStore.createOrUpdatePersona(
                        context = appCtx,
                        name = action.name,
                        ownerStylePrompt = action.ownerStylePrompt,
                        callerStylePrompt = action.callerStylePrompt ?: "Friendly, casual smart friend tone.",
                        defaultLanguage = action.defaultLanguage ?: GroupLanguage.ADAPTIVE,
                        addressOwnerAs = action.addressOwnerAs ?: "Sir",
                        voiceName = action.voiceName ?: "Charon",
                        activateNow = action.activateNow,
                        toneTags = action.toneTags,
                        replyLength = action.replyLength ?: ReplyLength.BALANCED,
                        aiDisclosure = action.aiDisclosure ?: AiDisclosureMode.ADAPTIVE,
                        customCallerPersonaEnabled = !action.callerStylePrompt.isNullOrBlank(),
                        customGreeting = action.customGreeting.orEmpty(),
                        catchphrases = action.catchphrases,
                        avoidRules = action.avoidRules,
                    )
                    actionBadges.add("Persona • ${created.name}" + if (action.activateNow) " (Active)" else "")
                }

                is ParsedAction.UpdatePersona -> {
                    val existing = AiVaultStore.personas.value.firstOrNull {
                        !it.isLockedDefault && it.name.equals(action.name, ignoreCase = true)
                    }
                    val targetName = existing?.name ?: action.name
                    val ownerPrompt = action.ownerStylePrompt ?: existing?.ownerStylePrompt ?: AiVaultStore.DEFAULT_JARVIS_PERSONA.ownerStylePrompt
                    val callerPrompt = action.callerStylePrompt ?: existing?.callerStylePrompt ?: AiVaultStore.DEFAULT_JARVIS_PERSONA.callerStylePrompt
                    val updated = AiVaultStore.createOrUpdatePersona(
                        context = appCtx,
                        name = targetName,
                        ownerStylePrompt = ownerPrompt,
                        callerStylePrompt = callerPrompt,
                        defaultLanguage = action.defaultLanguage ?: existing?.defaultLanguage ?: GroupLanguage.ADAPTIVE,
                        addressOwnerAs = action.addressOwnerAs ?: existing?.addressOwnerAs ?: "Sir",
                        voiceName = action.voiceName ?: existing?.voiceName ?: "Charon",
                        activateNow = true,
                        toneTags = action.toneTags ?: existing?.toneTags.orEmpty(),
                        replyLength = action.replyLength ?: existing?.replyLength ?: ReplyLength.BALANCED,
                        aiDisclosure = action.aiDisclosure ?: existing?.aiDisclosure ?: AiDisclosureMode.ADAPTIVE,
                        customCallerPersonaEnabled = (action.callerStylePrompt != null) || (existing?.customCallerPersonaEnabled == true),
                        customGreeting = action.customGreeting ?: existing?.customGreeting.orEmpty(),
                        catchphrases = action.catchphrases ?: existing?.catchphrases.orEmpty(),
                        avoidRules = action.avoidRules ?: existing?.avoidRules.orEmpty(),
                    )
                    actionBadges.add("Updated persona • ${updated.name}")
                }

                is ParsedAction.SwitchPersona -> {
                    val switched = resolveSwitchPersonaTarget(appCtx, action.name)
                    if (switched != null) {
                        actionBadges.add("Persona • ${switched.name}")
                    }
                }

                is ParsedAction.DeletePersona -> {
                    val isDefault = action.name.equals("Jarvis", ignoreCase = true) ||
                        action.name.equals("Default Jarvis", ignoreCase = true)
                    if (isDefault) {
                        actionBadges.add("Default Jarvis kept safe")
                    } else if (!action.confirmed) {
                        richCardsOut.add(
                            JarvisAgentTools.buildConfirmationCard(
                                cardId = "confirm_del_persona_${System.currentTimeMillis()}",
                                title = "Delete '${action.name}' Persona?",
                                subtitle = "Custom instructions and voice profile for ${action.name} will be removed.",
                                actionKey = "DELETE_PERSONA",
                                payload = action.name,
                                badge = "Confirm Delete",
                            ),
                        )
                    } else {
                        val deleted = AiVaultStore.deletePersona(appCtx, action.name)
                        if (deleted) {
                            deletedCount++
                            actionBadges.add("Deleted persona • ${action.name}")
                        }
                    }
                }

                ParsedAction.ListPersonas -> {
                    val curId = AiVaultStore.activePersonaId.value
                    val textList = AiVaultStore.personas.value.joinToString("\n") { p ->
                        val mark = if (p.id == curId) " (Active)" else if (p.isLockedDefault) " (Default)" else ""
                        "• ${p.name}$mark — ${p.defaultLanguage.label}"
                    }
                    appendedTextBlocks.add(textList)
                    actionBadges.add("${AiVaultStore.personas.value.size} personas")
                }

                is ParsedAction.QueryCallLogs -> if (parsed !== hop1Parsed) {
                    val out = JarvisAgentTools.queryCallLogsTool(
                        context = appCtx,
                        contacts = allContacts,
                        recentCallsOverride = recentOverride,
                        filter = action.filter,
                        query = action.query,
                        limit = action.limit,
                    )
                    toolTraceOut.add(out.traceLabel)
                    richCardsOut.addAll(out.richCards)
                    actionBadges.addAll(out.actionBadges)
                }

                is ParsedAction.ReadCallTranscript -> if (parsed !== hop1Parsed) {
                    val out = JarvisAgentTools.readCallTranscriptTool(action.query, action.recordId)
                    toolTraceOut.add(out.traceLabel)
                    richCardsOut.addAll(out.richCards)
                    actionBadges.addAll(out.actionBadges)
                }

                is ParsedAction.GetBriefing -> if (parsed !== hop1Parsed) {
                    val out = JarvisAgentTools.buildBriefingTool(appCtx, allContacts, recentOverride, activePreset)
                    toolTraceOut.add(out.traceLabel)
                    richCardsOut.addAll(out.richCards)
                    actionBadges.addAll(out.actionBadges)
                }

                ParsedAction.ListRulesAndState -> if (parsed !== hop1Parsed) {
                    val out = JarvisAgentTools.inspectRulesAndStateTool(appCtx)
                    toolTraceOut.add(out.traceLabel)
                    appendedTextBlocks.add(out.observationText.lines().drop(1).take(6).joinToString("\n"))
                }

                is ParsedAction.PlaceCall -> {
                    val target = action.recipientName ?: action.phoneNumber
                    val resolved = JarvisAgentTools.resolveRecipient(target, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    val name = resolved?.name ?: action.recipientName ?: num
                    if (num.isBlank()) {
                        unresolvedContacts.add(action.recipientName ?: "that contact")
                    } else if (!action.confirmed) {
                        richCardsOut.add(
                            JarvisAgentTools.buildConfirmationCard(
                                cardId = "confirm_call_${System.currentTimeMillis()}",
                                title = "Call $name?",
                                subtitle = "Direct voice call to $num",
                                actionKey = "PLACE_CALL",
                                payload = num,
                                extra = name,
                                badge = "Confirm Dial",
                            ),
                        )
                        toolTraceOut.add("Prepared confirmation card to dial $name")
                    } else {
                        quickActions.add(
                            JarvisQuickAction(
                                label = "Call $name Now",
                                actionType = "DIAL_DIRECT",
                                payload = num,
                                extra = name,
                                style = "primary",
                            ),
                        )
                        actionBadges.add("Dial ready • $name")
                    }
                }

                is ParsedAction.LaunchAiCall -> {
                    val target = action.recipientName ?: action.phoneNumber
                    val resolved = JarvisAgentTools.resolveRecipient(target, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    val name = resolved?.name ?: action.recipientName ?: num
                    val obj = action.objective.ifBlank { "Check in on my behalf" }
                    if (num.isBlank()) {
                        unresolvedContacts.add(action.recipientName ?: "that contact")
                    } else if (!action.confirmed) {
                        richCardsOut.add(
                            JarvisAgentTools.buildConfirmationCard(
                                cardId = "confirm_aicall_${System.currentTimeMillis()}",
                                title = "Launch AI Call to $name?",
                                subtitle = "$num\nObjective: $obj",
                                actionKey = "LAUNCH_AI_CALL",
                                payload = num,
                                extra = "$name::$obj",
                                badge = "AI Call Gate",
                            ),
                        )
                        toolTraceOut.add("Prepared AI call confirmation for $name")
                    } else {
                        quickActions.add(
                            JarvisQuickAction(
                                label = "Launch AI Call • $name",
                                actionType = "START_AI_CALL",
                                payload = num,
                                extra = "$name::$obj",
                                style = "primary",
                            ),
                        )
                        actionBadges.add("AI call ready • $name")
                    }
                }

                is ParsedAction.DraftMessage -> {
                    val target = action.recipientName ?: action.phoneNumber
                    val resolved = JarvisAgentTools.resolveRecipient(target, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    val name = resolved?.name ?: action.recipientName ?: num
                    if (num.isBlank()) {
                        unresolvedContacts.add(action.recipientName ?: "recipient")
                    } else {
                        richCardsOut.add(
                            JarvisAgentTools.buildDraftMessageCard(
                                channel = action.channel,
                                recipientName = name,
                                phoneNumber = num,
                                body = action.body,
                            ),
                        )
                        actionBadges.add("${action.channel.uppercase(Locale.US)} Draft • $name")
                    }
                }

                is ParsedAction.BlockNumber -> {
                    val target = action.recipientName ?: action.phoneNumber
                    val resolved = JarvisAgentTools.resolveRecipient(target, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    val name = resolved?.name ?: action.recipientName ?: num
                    if (num.isBlank()) {
                        unresolvedContacts.add(action.recipientName ?: "number")
                    } else if (!action.confirmed) {
                        richCardsOut.add(
                            JarvisAgentTools.buildConfirmationCard(
                                cardId = "confirm_block_${System.currentTimeMillis()}",
                                title = "Block $name?",
                                subtitle = "Incoming calls from $num will be blocked.",
                                actionKey = "BLOCK_NUMBER",
                                payload = num,
                                extra = name,
                                badge = "Block Gate",
                            ),
                        )
                    } else {
                        val blocked = JarvisAgentTools.blockNumberNow(appCtx, num)
                        actionBadges.add(if (blocked) "Blocked • $num" else "Block requires default dialer")
                    }
                }

                is ParsedAction.UnblockNumber -> {
                    val target = action.recipientName ?: action.phoneNumber
                    val resolved = JarvisAgentTools.resolveRecipient(target, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    if (num.isNotBlank()) {
                        val ok = JarvisAgentTools.unblockNumberNow(appCtx, num)
                        actionBadges.add(if (ok) "Unblocked • $num" else "Unblock requires default dialer")
                    }
                }

                is ParsedAction.ToggleScreening -> {
                    when (action.setting.uppercase(Locale.US)) {
                        "BLOCK_UNKNOWN" -> {
                            appCtx.baseConfig.blockUnknownNumbers = action.enabled
                            actionBadges.add("Unknown shield • ${if (action.enabled) "ON" else "OFF"}")
                        }
                        "BLOCK_HIDDEN" -> {
                            appCtx.baseConfig.blockHiddenNumbers = action.enabled
                            actionBadges.add("Hidden shield • ${if (action.enabled) "ON" else "OFF"}")
                        }
                        "BLOCK_140" -> {
                            appCtx.config.block140Telemarketers = action.enabled
                            actionBadges.add("140 spam shield • ${if (action.enabled) "ON" else "OFF"}")
                        }
                    }
                }

                is ParsedAction.DismissAttention -> {
                    val matchId = action.recordId?.takeIf { it > 0L }
                        ?: action.query?.takeIf { it.isNotBlank() }?.let { q ->
                            AiVaultStore.callRecords.value.firstOrNull {
                                !it.attentionDismissed && (it.callerName.contains(q, ignoreCase = true) || it.phoneNumber.contains(q))
                            }?.id
                        }
                    if (matchId != null) {
                        AiVaultStore.dismissCallAttention(appCtx, matchId)
                        actionBadges.add("Resolved attention")
                    }
                }

                is ParsedAction.CompleteNote -> {
                    val matchId = action.noteId?.takeIf { it > 0L }
                        ?: action.query?.takeIf { it.isNotBlank() }?.let { q ->
                            AiSettingsStore.notes.value.firstOrNull {
                                !it.dismissed && (it.title.contains(q, ignoreCase = true) || it.detail.contains(q, ignoreCase = true))
                            }?.id
                        }
                    if (matchId != null) {
                        AiSettingsStore.dismissNote(appCtx, matchId)
                        actionBadges.add("Completed reminder")
                    }
                }

                is ParsedAction.SetSpeedDial -> {
                    val resolved = JarvisAgentTools.resolveRecipient(action.recipientName ?: action.phoneNumber, allContacts)
                    val num = resolved?.phoneNumber ?: action.phoneNumber?.trim().orEmpty()
                    val name = resolved?.name ?: action.recipientName ?: num
                    if (action.slot in 1..9 && num.isNotBlank()) {
                        if (JarvisAgentTools.setSpeedDialSlot(appCtx, action.slot, name, num)) {
                            actionBadges.add("Speed dial #${action.slot} -> $name")
                        }
                    }
                }

                is ParsedAction.StarContact -> {
                    val resolved = JarvisAgentTools.resolveRecipient(action.recipientName ?: action.phoneNumber, allContacts)
                    if (resolved != null && resolved.contactId > 0L) {
                        if (JarvisAgentTools.setContactStarredNow(appCtx, resolved.contactId, action.starred)) {
                            actionBadges.add(if (action.starred) "Starred • ${resolved.name}" else "Unstarred • ${resolved.name}")
                        }
                    }
                }

                is ParsedAction.TeachTrainingRule -> {
                    val rule = AiVaultStore.addTrainingRule(
                        context = appCtx,
                        category = action.category,
                        instruction = action.instruction,
                        examplePrompt = clean,
                        appliesToLiveCalls = action.appliesToLiveCalls,
                    )
                    actionBadges.add("Trained • ${rule.category.label}")
                    quickActions.add(JarvisQuickAction("Manage Training", "OPEN_TRAINING"))
                }

                is ParsedAction.SaveContactAlias -> {
                    val resolved = findContact(allContacts, action.contactName, action.phoneNumber)
                    val targetName = resolved?.first ?: action.contactName.trim()
                    val targetNum = resolved?.second ?: action.phoneNumber?.trim().orEmpty()
                    if (targetName.isNotBlank() && targetNum.isNotBlank()) {
                        val saved = AiVaultStore.upsertContactAlias(
                            context = appCtx,
                            alias = action.alias,
                            contactName = targetName,
                            phoneNumber = targetNum,
                            notes = action.notes,
                        )
                        actionBadges.add("Alias • ${saved.alias} -> ${saved.contactName}")
                        quickActions.add(JarvisQuickAction("Manage Training", "OPEN_TRAINING"))
                    } else {
                        unresolvedContacts.add(action.contactName)
                    }
                }

                is ParsedAction.AddDictionaryWord -> {
                    val added = AiSettingsStore.addDictionaryWord(appCtx, action.word)
                    if (added) actionBadges.add("Dictionary • ${action.word}")
                }
            }
        }

        parsed.suggestedMode?.let { mode ->
            if (requestedMode != mode) {
                quickActions.add(
                    JarvisQuickAction(
                        label = "Switch to ${mode.label}",
                        actionType = "SWITCH_MODE",
                        payload = mode.name,
                    ),
                )
            }
        }
        parsed.suggestedReplies.take(2).forEach { (label, promptText) ->
            if (label.isNotBlank() && promptText.isNotBlank()) {
                quickActions.add(
                    JarvisQuickAction(
                        label = label,
                        actionType = "SEND_PROMPT",
                        payload = promptText,
                    ),
                )
            }
        }

        val combinedReply = buildString {
            val base = if (unresolvedContacts.isNotEmpty() && createdSchedules.isEmpty() && actionBadges.isEmpty() && richCardsOut.isEmpty()) {
                "I couldn't find ${unresolvedContacts.joinToString(", ")}, ${activePersona.addressOwnerAs}. Reply with the number or search your contacts first."
            } else {
                parsed.reply
            }
            append(base.trim())
            for (block in appendedTextBlocks) {
                if (block.isNotBlank()) {
                    append("\n\n")
                    append(block)
                }
            }
        }

        CommandExecutionResult(
            ok = true,
            reply = combinedReply,
            createdMemories = createdMemories,
            createdSchedules = createdSchedules,
            createdNotesCount = notesAdded,
            deletedCount = deletedCount,
            actionBadges = actionBadges.distinct(),
            requestedMode = requestedMode,
            listedContacts = listedContactsOut,
            quickActions = quickActions.distinctBy { "${it.label}|${it.actionType}|${it.targetId}|${it.payload}" },
            richCards = richCardsOut.distinctBy { it.id },
            toolTrace = toolTraceOut.distinct(),
            replyToPrompt = clean,
        )
    }

    internal fun buildChatContentsJson(
        history: List<JarvisChatMessage>,
        latestUserText: String,
    ): JSONArray {
        val mergedTurns = mutableListOf<Pair<String, String>>()
        for (msg in history.takeLast(14)) {
            if (msg.isError || msg.text.isBlank()) continue
            val role = if (msg.isUser) "user" else "model"
            val partText = if (msg.isUser) {
                msg.text.trim()
            } else {
                JSONObject()
                    .put("reply", msg.text.trim())
                    .put("actions", JSONArray())
                    .apply {
                        if (msg.actionBadges.isNotEmpty()) {
                            put("executedBadges", JSONArray(msg.actionBadges))
                        }
                        if (msg.listedContacts.isNotEmpty()) {
                            put(
                                "shownContacts",
                                JSONArray(msg.listedContacts.take(12).map { "${it.index}. ${it.name} (${it.phoneNumber})" }),
                            )
                        }
                    }
                    .toString()
            }
            if (mergedTurns.isNotEmpty() && mergedTurns.last().first == role) {
                val prev = mergedTurns.removeAt(mergedTurns.lastIndex)
                mergedTurns.add(role to "${prev.second}\n$partText")
            } else {
                mergedTurns.add(role to partText)
            }
        }
        val cleanLatest = latestUserText.trim()
        if (mergedTurns.isNotEmpty() && mergedTurns.last().first == "user") {
            val prev = mergedTurns.last().second
            if (prev != cleanLatest) {
                mergedTurns[mergedTurns.lastIndex] = "user" to "$prev\n$cleanLatest"
            }
        } else if (cleanLatest.isNotEmpty()) {
            mergedTurns.add("user" to cleanLatest)
        }
        // Gemini requires contents to begin with a user turn when possible
        while (mergedTurns.isNotEmpty() && mergedTurns.first().first != "user") {
            mergedTurns.removeAt(0)
        }
        return JSONArray().apply {
            mergedTurns.forEach { (role, text) ->
                put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", text))),
                )
            }
        }
    }

    suspend fun generateCallSummary(
        apiKey: String,
        callerName: String,
        direction: String,
        transcript: List<AiTranscriptEntry>,
        savedNotes: List<String>,
    ): CallSummaryResult = withContext(Dispatchers.IO) {
        val fallback = buildFallbackSummary(callerName, direction, transcript, savedNotes)
        val cleanKey = apiKey.trim()
        val spokenLines = transcript.filter {
            it.speaker == TranscriptSpeaker.CALLER || it.speaker == TranscriptSpeaker.AI
        }
        if (cleanKey.isEmpty() || spokenLines.isEmpty()) {
            return@withContext fallback
        }

        val convo = spokenLines.takeLast(30).joinToString("\n") { e ->
            val who = if (e.speaker == TranscriptSpeaker.CALLER) callerName else "AI"
            "$who: ${e.text}"
        }
        val prompt = buildString {
            appendLine("Summarize this phone call handled by the owner's AI assistant.")
            appendLine("Return strict JSON ONLY matching:")
            appendLine("""{"shortSummary": "1 concise sentence <= 14 words summarizing what happened / key outcome", "needsAttention": true/false, "callbackRequested": true/false, "attentionReason": "short phrase if owner needs to act, else empty"}""")
            appendLine()
            appendLine("Caller: $callerName | Direction: $direction")
            if (savedNotes.isNotEmpty()) {
                appendLine("Saved notes: ${savedNotes.joinToString("; ")}")
            }
            appendLine("Transcript:")
            appendLine(convo)
        }

        val raw = callGeminiJson(cleanKey, prompt) ?: return@withContext fallback
        parseSummaryJson(raw) ?: fallback
    }

    fun buildFallbackSummary(
        callerName: String,
        direction: String,
        transcript: List<AiTranscriptEntry>,
        savedNotes: List<String>,
    ): CallSummaryResult {
        if (savedNotes.isNotEmpty()) {
            val firstNote = savedNotes.first().trim()
            val lower = firstNote.lowercase()
            val callback = lower.contains("call back") || lower.contains("callback") || lower.contains("ring back")
            return CallSummaryResult(
                shortSummary = firstNote.take(96),
                needsAttention = true,
                callbackRequested = callback,
                attentionReason = if (callback) "Caller asked for callback" else "Note recorded",
            )
        }
        val callerMsgs = transcript.filter { it.speaker == TranscriptSpeaker.CALLER }.map { it.text.trim() }
        val combinedLower = callerMsgs.joinToString(" ").lowercase()
        val callback = combinedLower.contains("call me back") ||
            combinedLower.contains("call back") ||
            combinedLower.contains("callback") ||
            combinedLower.contains("speak to") ||
            combinedLower.contains("urgent")
        val snippet = callerMsgs.lastOrNull { it.isNotBlank() }
            ?: transcript.lastOrNull { it.speaker == TranscriptSpeaker.AI }?.text?.trim()
            ?: if (direction == "outgoing") "AI placed call to $callerName." else "AI answered call from $callerName."
        return CallSummaryResult(
            shortSummary = snippet.take(96),
            needsAttention = callback,
            callbackRequested = callback,
            attentionReason = if (callback) "Caller requested follow-up" else null,
        )
    }

    internal fun parseSummaryJson(rawJson: String): CallSummaryResult? {
        val obj = runCatching { JSONObject(stripCodeFences(rawJson)) }.getOrNull() ?: return null
        val summary = obj.optString("shortSummary", "").trim()
        if (summary.isEmpty()) return null
        return CallSummaryResult(
            shortSummary = summary.take(120),
            needsAttention = obj.optBoolean("needsAttention", false),
            callbackRequested = obj.optBoolean("callbackRequested", false),
            attentionReason = obj.optString("attentionReason", "").trim().takeIf { it.isNotEmpty() },
        )
    }

    internal fun parseCommandJson(rawJson: String, nowMs: Long): ParsedCommandResponse? {
        val obj = runCatching { JSONObject(stripCodeFences(rawJson)) }.getOrNull() ?: return null
        val reply = obj.optString("reply", "").trim().ifEmpty { "Done." }
        val arr = obj.optJSONArray("actions") ?: JSONArray()
        val parsedActions = buildList {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                when (a.optString("type", "").uppercase(Locale.US)) {
                    "SAVE_MEMORY" -> {
                        val instr = a.optString("instruction", "").trim()
                        if (instr.isEmpty()) continue
                        val scope = runCatching {
                            MemoryScope.valueOf(a.optString("scope", "GENERAL_CALLERS").uppercase(Locale.US))
                        }.getOrDefault(MemoryScope.GENERAL_CALLERS)
                        val window = runCatching {
                            MemoryTimeWindow.valueOf(a.optString("timeWindow", "ANYTIME").uppercase(Locale.US))
                        }.getOrDefault(MemoryTimeWindow.ANYTIME)
                        val expiresToday = a.optBoolean("expiresToday", false)
                        val durationMins = a.optInt("durationMinutes", 0)
                        val expiresAt = when {
                            durationMins > 0 -> nowMs + durationMins * 60_000L
                            expiresToday -> endOfTodayIstMs(nowMs)
                            else -> null
                        }
                        add(
                            ParsedAction.SaveMemory(
                                instruction = instr,
                                scope = scope,
                                targetContactName = a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() },
                                targetPhoneNumber = a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() },
                                timeWindow = window,
                                expiresAtMs = expiresAt,
                            ),
                        )
                    }

                    "UPDATE_MEMORY" -> {
                        val matchId = a.optLong("matchId", 0L).takeIf { it > 0L }
                        val contactName = a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val instr = a.optString("instruction", "").trim().takeIf { it.isNotEmpty() }
                        val scopeStr = a.optString("scope", "").trim().uppercase(Locale.US)
                        val scope = scopeStr.takeIf { it.isNotEmpty() }?.let {
                            runCatching { MemoryScope.valueOf(it) }.getOrNull()
                        }
                        val winStr = a.optString("timeWindow", "").trim().uppercase(Locale.US)
                        val window = winStr.takeIf { it.isNotEmpty() }?.let {
                            runCatching { MemoryTimeWindow.valueOf(it) }.getOrNull()
                        }
                        val durationMins = a.optInt("durationMinutes", 0)
                        val expiresAt = when {
                            durationMins > 0 -> nowMs + durationMins * 60_000L
                            a.optBoolean("expiresToday", false) -> endOfTodayIstMs(nowMs)
                            else -> null
                        }
                        if (matchId != null || contactName != null || instr != null || expiresAt != null) {
                            add(
                                ParsedAction.UpdateMemory(
                                    matchId = matchId,
                                    targetContactName = contactName,
                                    instruction = instr,
                                    scope = scope,
                                    timeWindow = window,
                                    expiresAtMs = expiresAt,
                                ),
                            )
                        }
                    }

                    "SCHEDULE_CALL" -> {
                        val recipient = a.optString("recipientName", "").trim()
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        val objective = a.optString("objective", "").trim().ifEmpty { "Call on owner's behalf" }
                        val iso = a.optString("scheduledIsoIst", "").trim()
                        val delayMins = a.optInt("delayMinutes", 0)
                        val isoMs = iso.takeIf { it.isNotEmpty() }?.let { parseIsoIstToEpochMs(it) }
                        val triggerMs = when {
                            isoMs != null && isoMs > nowMs - 60_000L -> maxOf(nowMs + 5_000L, isoMs)
                            delayMins > 0 -> nowMs + delayMins * 60_000L
                            else -> nowMs + 15 * 60_000L
                        }
                        add(
                            ParsedAction.ScheduleCall(
                                recipientName = recipient.ifEmpty { phone ?: "Contact" },
                                phoneNumber = phone,
                                objective = objective,
                                scheduledAtMs = triggerMs,
                            ),
                        )
                    }

                    "UPDATE_SCHEDULE" -> {
                        val matchId = a.optLong("matchId", 0L).takeIf { it > 0L }
                        val recipient = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                        val objective = a.optString("objective", "").trim().takeIf { it.isNotEmpty() }
                        val iso = a.optString("scheduledIsoIst", "").trim()
                        val delayMins = a.optInt("delayMinutes", 0)
                        val isoMs = iso.takeIf { it.isNotEmpty() }?.let { parseIsoIstToEpochMs(it) }
                        val triggerMs = when {
                            isoMs != null && isoMs > nowMs - 60_000L -> maxOf(nowMs + 5_000L, isoMs)
                            delayMins > 0 -> nowMs + delayMins * 60_000L
                            else -> null
                        }
                        if (matchId != null || recipient != null || objective != null || triggerMs != null) {
                            add(
                                ParsedAction.UpdateSchedule(
                                    matchId = matchId,
                                    recipientName = recipient,
                                    objective = objective,
                                    scheduledAtMs = triggerMs,
                                ),
                            )
                        }
                    }

                    "SAVE_REMINDER" -> {
                        val title = a.optString("title", "").trim().ifEmpty { "Reminder" }
                        val detail = a.optString("detail", "").trim().ifEmpty { title }
                        val urgency = a.optString("urgency", "normal").trim().ifEmpty { "normal" }
                        add(ParsedAction.SaveReminder(title = title, detail = detail, urgency = urgency))
                    }

                    "CANCEL_SCHEDULE" -> {
                        val matchId = a.optLong("matchId", 0L).takeIf { it > 0L }
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                        if (matchId != null || name != null) {
                            add(ParsedAction.CancelSchedule(matchId, name))
                        }
                    }

                    "DELETE_MEMORY" -> {
                        val matchId = a.optLong("matchId", 0L).takeIf { it > 0L }
                        val name = a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        if (matchId != null || name != null) {
                            add(ParsedAction.DeleteMemory(matchId, name))
                        }
                    }

                    "SET_MODE" -> {
                        val rawMode = a.optString("mode", "").trim().uppercase(Locale.US)
                        val mode = runCatching { AssistantMode.valueOf(rawMode) }.getOrNull()
                        val durationMins = a.optInt("durationMinutes", 0)
                        val startIso = a.optString("startIsoIst", "").trim().takeIf { it.isNotEmpty() }
                        val revertStr = a.optString("revertToMode", "OFF").trim().uppercase(Locale.US)
                        val revertMode = runCatching { AssistantMode.valueOf(revertStr) }.getOrDefault(AssistantMode.OFF)
                        if (mode != null) {
                            add(
                                ParsedAction.SetMode(
                                    mode = mode,
                                    durationMinutes = durationMins,
                                    startIsoIst = startIso,
                                    revertTo = revertMode,
                                ),
                            )
                        }
                    }

                    "QUERY_CONTACTS" -> {
                        add(
                            ParsedAction.QueryContacts(
                                lastName = a.optString("lastName", "").trim().takeIf { it.isNotEmpty() },
                                firstName = a.optString("firstName", "").trim().takeIf { it.isNotEmpty() },
                                nameContains = a.optString("nameContains", "").trim().takeIf { it.isNotEmpty() },
                                startsWith = a.optString("startsWith", "").trim().takeIf { it.isNotEmpty() },
                                phoneContains = a.optString("phoneContains", "").trim().takeIf { it.isNotEmpty() },
                                groupName = a.optString("groupName", "").trim().takeIf { it.isNotEmpty() },
                            ),
                        )
                    }

                    "ASSIGN_CONTACTS_TO_GROUP" -> {
                        val groupName = a.optString("groupName", "").trim()
                        if (groupName.isNotEmpty()) {
                            val namesArr = a.optJSONArray("contactNames")
                            val names = if (namesArr != null) {
                                List(namesArr.length()) { k -> namesArr.optString(k).trim() }.filter { it.isNotEmpty() }
                            } else emptyList()
                            val langStr = a.optString("defaultLanguage", "").trim().uppercase(Locale.US)
                            val lang = langStr.takeIf { it.isNotEmpty() }?.let {
                                runCatching { GroupLanguage.valueOf(it) }.getOrNull()
                            }
                            add(
                                ParsedAction.AssignContactsToGroup(
                                    groupName = groupName,
                                    selectionSpec = a.optString("selection", "").trim().takeIf { it.isNotEmpty() },
                                    contactNames = names,
                                    defaultLanguage = lang,
                                    tonePrompt = a.optString("tonePrompt", "").trim().takeIf { it.isNotEmpty() },
                                ),
                            )
                        }
                    }

                    "CONFIGURE_GROUP" -> {
                        val groupName = a.optString("groupName", "").trim()
                        if (groupName.isNotEmpty()) {
                            add(
                                ParsedAction.ConfigureGroup(
                                    groupName = groupName,
                                    defaultLanguage = parseGroupLanguageOrNull(a),
                                    tonePrompt = a.optString("tonePrompt", "").trim().takeIf { it.isNotEmpty() },
                                    handoffPriority = a.optString("handoffPriority", "").trim().takeIf { it.isNotEmpty() },
                                    modePolicies = parseModePoliciesOrNull(a),
                                    assignedPersonaName = a.optString("assignedPersonaName", "").trim()
                                        .ifEmpty { a.optString("personaName", "").trim() }
                                        .takeIf { it.isNotEmpty() },
                                    toneTags = parseStringListOrNull(a, "toneTags"),
                                    replyLength = parseReplyLengthOrNull(a),
                                    aiDisclosure = parseAiDisclosureOrNull(a),
                                    customGreeting = a.optString("customGreeting", "").trim().takeIf { it.isNotEmpty() },
                                    catchphrases = parseStringListOrNull(a, "catchphrases"),
                                    avoidRules = parseStringListOrNull(a, "avoidRules"),
                                ),
                            )
                        }
                    }

                    "SET_CONTACT_PERSONA" -> {
                        val cName = a.optString("targetContactName", "").trim()
                            .ifEmpty { a.optString("recipientName", "").trim() }
                            .ifEmpty { a.optString("contactName", "").trim() }
                        val cPhone = a.optString("targetPhoneNumber", "").trim()
                            .ifEmpty { a.optString("phoneNumber", "").trim() }
                            .takeIf { it.isNotEmpty() }
                        if (cName.isNotEmpty() || cPhone != null) {
                            add(
                                ParsedAction.SetContactPersona(
                                    contactName = cName,
                                    phoneNumber = cPhone,
                                    personaName = a.optString("assignedPersonaName", "").trim()
                                        .ifEmpty { a.optString("personaName", "").trim() }
                                        .takeIf { it.isNotEmpty() },
                                    defaultLanguage = parseGroupLanguageOrNull(a),
                                    tonePrompt = a.optString("tonePrompt", "").trim()
                                        .ifEmpty { a.optString("instruction", "").trim() }
                                        .takeIf { it.isNotEmpty() },
                                    toneTags = parseStringListOrNull(a, "toneTags"),
                                    replyLength = parseReplyLengthOrNull(a),
                                    aiDisclosure = parseAiDisclosureOrNull(a),
                                    customGreeting = a.optString("customGreeting", "").trim().takeIf { it.isNotEmpty() },
                                    catchphrases = parseStringListOrNull(a, "catchphrases"),
                                    avoidRules = parseStringListOrNull(a, "avoidRules"),
                                    modePolicies = parseModePoliciesOrNull(a),
                                ),
                            )
                        }
                    }

                    "CLEAR_CONTACT_PERSONA" -> {
                        val cName = a.optString("targetContactName", "").trim()
                            .ifEmpty { a.optString("recipientName", "").trim() }
                            .ifEmpty { a.optString("contactName", "").trim() }
                        val cPhone = a.optString("targetPhoneNumber", "").trim()
                            .ifEmpty { a.optString("phoneNumber", "").trim() }
                            .takeIf { it.isNotEmpty() }
                        if (cName.isNotEmpty() || cPhone != null) {
                            add(ParsedAction.ClearContactPersona(contactName = cName, phoneNumber = cPhone))
                        }
                    }

                    "REMOVE_FROM_GROUP" -> {
                        val groupName = a.optString("groupName", "").trim()
                        if (groupName.isNotEmpty()) {
                            val names = parseStringListOrNull(a, "contactNames").orEmpty()
                            add(
                                ParsedAction.RemoveFromGroup(
                                    groupName = groupName,
                                    selectionSpec = a.optString("selection", "").trim().takeIf { it.isNotEmpty() },
                                    contactNames = names,
                                ),
                            )
                        }
                    }

                    "LIST_GROUPS" -> add(ParsedAction.ListGroups)

                    "CREATE_PERSONA" -> {
                        val pName = a.optString("personaName", "").trim()
                            .ifEmpty { a.optString("name", "").trim() }
                        val ownerStyle = a.optString("ownerStylePrompt", "").trim()
                            .ifEmpty { a.optString("instruction", "").trim() }
                        if (pName.isNotEmpty() && ownerStyle.isNotEmpty()) {
                            add(
                                ParsedAction.CreatePersona(
                                    name = pName,
                                    ownerStylePrompt = ownerStyle,
                                    callerStylePrompt = a.optString("callerStylePrompt", "").trim().takeIf { it.isNotEmpty() },
                                    defaultLanguage = parseGroupLanguageOrNull(a),
                                    addressOwnerAs = a.optString("addressOwnerAs", "").trim().takeIf { it.isNotEmpty() },
                                    voiceName = a.optString("voiceName", "").trim().takeIf { it.isNotEmpty() },
                                    activateNow = a.optBoolean("activateNow", true),
                                    toneTags = parseStringListOrNull(a, "toneTags").orEmpty(),
                                    replyLength = parseReplyLengthOrNull(a),
                                    aiDisclosure = parseAiDisclosureOrNull(a),
                                    customGreeting = a.optString("customGreeting", "").trim().takeIf { it.isNotEmpty() },
                                    catchphrases = parseStringListOrNull(a, "catchphrases").orEmpty(),
                                    avoidRules = parseStringListOrNull(a, "avoidRules").orEmpty(),
                                ),
                            )
                        }
                    }

                    "UPDATE_PERSONA" -> {
                        val pName = a.optString("personaName", "").trim()
                            .ifEmpty { a.optString("name", "").trim() }
                        if (pName.isNotEmpty()) {
                            add(
                                ParsedAction.UpdatePersona(
                                    name = pName,
                                    ownerStylePrompt = a.optString("ownerStylePrompt", "").trim().takeIf { it.isNotEmpty() },
                                    callerStylePrompt = a.optString("callerStylePrompt", "").trim().takeIf { it.isNotEmpty() },
                                    defaultLanguage = parseGroupLanguageOrNull(a),
                                    addressOwnerAs = a.optString("addressOwnerAs", "").trim().takeIf { it.isNotEmpty() },
                                    voiceName = a.optString("voiceName", "").trim().takeIf { it.isNotEmpty() },
                                    toneTags = parseStringListOrNull(a, "toneTags"),
                                    replyLength = parseReplyLengthOrNull(a),
                                    aiDisclosure = parseAiDisclosureOrNull(a),
                                    customGreeting = a.optString("customGreeting", "").trim().takeIf { it.isNotEmpty() },
                                    catchphrases = parseStringListOrNull(a, "catchphrases"),
                                    avoidRules = parseStringListOrNull(a, "avoidRules"),
                                ),
                            )
                        }
                    }

                    "SWITCH_PERSONA" -> {
                        val pName = a.optString("personaName", "").trim()
                            .ifEmpty { a.optString("name", "").trim() }
                        if (pName.isNotEmpty()) {
                            add(ParsedAction.SwitchPersona(pName))
                        }
                    }

                    "DELETE_PERSONA" -> {
                        val pName = a.optString("personaName", "").trim()
                            .ifEmpty { a.optString("name", "").trim() }
                        if (pName.isNotEmpty()) {
                            add(
                                ParsedAction.DeletePersona(
                                    name = pName,
                                    confirmed = a.optBoolean("confirmed", false),
                                ),
                            )
                        }
                    }

                    "LIST_PERSONAS" -> add(ParsedAction.ListPersonas)

                    "QUERY_CALL_LOGS" -> {
                        add(
                            ParsedAction.QueryCallLogs(
                                filter = a.optString("filter", "all").trim().ifEmpty { "all" },
                                query = a.optString("query", "").trim().takeIf { it.isNotEmpty() }
                                    ?: a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() },
                                limit = a.optInt("limit", 8).coerceIn(1, 15),
                            ),
                        )
                    }

                    "READ_CALL_TRANSCRIPT" -> {
                        val recId = a.optLong("recordId", 0L).takeIf { it > 0L }
                            ?: a.optLong("matchId", 0L).takeIf { it > 0L }
                        val q = a.optString("query", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                        add(ParsedAction.ReadCallTranscript(query = q, recordId = recId))
                    }

                    "GET_BRIEFING" -> {
                        add(ParsedAction.GetBriefing(period = a.optString("period", "today").trim().ifEmpty { "today" }))
                    }

                    "LIST_RULES_AND_STATE" -> add(ParsedAction.ListRulesAndState)

                    "PLACE_CALL" -> {
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (name != null || phone != null) {
                            add(
                                ParsedAction.PlaceCall(
                                    recipientName = name,
                                    phoneNumber = phone,
                                    confirmed = a.optBoolean("confirmed", false),
                                ),
                            )
                        }
                    }

                    "LAUNCH_AI_CALL" -> {
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        val objText = a.optString("objective", "").trim()
                        if (name != null || phone != null) {
                            add(
                                ParsedAction.LaunchAiCall(
                                    recipientName = name,
                                    phoneNumber = phone,
                                    objective = objText,
                                    confirmed = a.optBoolean("confirmed", false),
                                ),
                            )
                        }
                    }

                    "DRAFT_MESSAGE" -> {
                        val body = a.optString("body", "").trim()
                            .ifEmpty { a.optString("instruction", "").trim() }
                            .ifEmpty { a.optString("detail", "").trim() }
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (body.isNotEmpty() && (name != null || phone != null)) {
                            add(
                                ParsedAction.DraftMessage(
                                    channel = a.optString("channel", "SMS").trim().uppercase(Locale.US).ifEmpty { "SMS" },
                                    recipientName = name,
                                    phoneNumber = phone,
                                    body = body,
                                ),
                            )
                        }
                    }

                    "BLOCK_NUMBER" -> {
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (name != null || phone != null) {
                            add(
                                ParsedAction.BlockNumber(
                                    recipientName = name,
                                    phoneNumber = phone,
                                    confirmed = a.optBoolean("confirmed", false),
                                ),
                            )
                        }
                    }

                    "UNBLOCK_NUMBER" -> {
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (name != null || phone != null) {
                            add(ParsedAction.UnblockNumber(recipientName = name, phoneNumber = phone))
                        }
                    }

                    "TOGGLE_SCREENING" -> {
                        val setting = a.optString("setting", "").trim().uppercase(Locale.US)
                        if (setting in setOf("BLOCK_UNKNOWN", "BLOCK_HIDDEN", "BLOCK_140")) {
                            add(
                                ParsedAction.ToggleScreening(
                                    setting = setting,
                                    enabled = a.optBoolean("enabled", true),
                                ),
                            )
                        }
                    }

                    "DISMISS_ATTENTION" -> {
                        val recId = a.optLong("recordId", 0L).takeIf { it > 0L }
                            ?: a.optLong("matchId", 0L).takeIf { it > 0L }
                        val q = a.optString("query", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                        add(ParsedAction.DismissAttention(recordId = recId, query = q))
                    }

                    "COMPLETE_NOTE" -> {
                        val noteId = a.optLong("noteId", 0L).takeIf { it > 0L }
                            ?: a.optLong("matchId", 0L).takeIf { it > 0L }
                        val q = a.optString("query", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("title", "").trim().takeIf { it.isNotEmpty() }
                        add(ParsedAction.CompleteNote(noteId = noteId, query = q))
                    }

                    "SET_SPEED_DIAL" -> {
                        val slot = a.optInt("slot", 0)
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (slot in 1..9 && (name != null || phone != null)) {
                            add(ParsedAction.SetSpeedDial(slot = slot, recipientName = name, phoneNumber = phone))
                        }
                    }

                    "STAR_CONTACT" -> {
                        val name = a.optString("recipientName", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetContactName", "").trim().takeIf { it.isNotEmpty() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (name != null || phone != null) {
                            add(
                                ParsedAction.StarContact(
                                    recipientName = name,
                                    phoneNumber = phone,
                                    starred = a.optBoolean("starred", true),
                                ),
                            )
                        }
                    }

                    "TEACH_TRAINING_RULE" -> {
                        val instr = a.optString("instruction", "").trim()
                        if (instr.isNotEmpty()) {
                            val cat = runCatching {
                                TrainingCategory.valueOf(a.optString("category", "STYLE_PREFERENCE").trim().uppercase(Locale.US))
                            }.getOrDefault(TrainingCategory.STYLE_PREFERENCE)
                            val live = if (a.has("appliesToLiveCalls")) {
                                a.optBoolean("appliesToLiveCalls", cat.appliesToLiveCallsByDefault)
                            } else {
                                cat.appliesToLiveCallsByDefault
                            }
                            add(
                                ParsedAction.TeachTrainingRule(
                                    category = cat,
                                    instruction = instr,
                                    appliesToLiveCalls = live,
                                ),
                            )
                        }
                    }

                    "SAVE_CONTACT_ALIAS" -> {
                        val aliasWord = a.optString("alias", "").trim()
                        val targetName = a.optString("targetContactName", "").trim()
                            .ifEmpty { a.optString("recipientName", "").trim() }
                            .ifEmpty { a.optString("contactName", "").trim() }
                        val phone = a.optString("phoneNumber", "").trim().takeIf { it.isNotEmpty() }
                            ?: a.optString("targetPhoneNumber", "").trim().takeIf { it.isNotEmpty() }
                        if (aliasWord.isNotEmpty() && (targetName.isNotEmpty() || phone != null)) {
                            add(
                                ParsedAction.SaveContactAlias(
                                    alias = aliasWord,
                                    contactName = targetName.ifEmpty { phone.orEmpty() },
                                    phoneNumber = phone,
                                    notes = a.optString("detail", "").trim(),
                                ),
                            )
                        }
                    }

                    "ADD_DICTIONARY_WORD" -> {
                        val word = a.optString("word", "").trim()
                            .ifEmpty { a.optString("title", "").trim() }
                        if (word.isNotEmpty()) {
                            add(ParsedAction.AddDictionaryWord(word = word))
                        }
                    }
                }
            }
        }
        val suggestedModeStr = obj.optString("suggestedMode", "").trim().uppercase(Locale.US)
        val suggestedMode = suggestedModeStr.takeIf { it.isNotEmpty() }?.let {
            runCatching { AssistantMode.valueOf(it) }.getOrNull()
        }
        val suggestedArr = obj.optJSONArray("suggestedReplies")
        val suggestedReplies = if (suggestedArr != null) {
            buildList {
                for (k in 0 until suggestedArr.length()) {
                    val so = suggestedArr.optJSONObject(k) ?: continue
                    val lbl = so.optString("label", "").trim()
                    val prm = so.optString("prompt", "").trim()
                    if (lbl.isNotEmpty() && prm.isNotEmpty()) {
                        add(lbl to prm)
                    }
                }
            }
        } else emptyList()
        val needsToolResult = obj.optBoolean("needsToolResult", false)
        return ParsedCommandResponse(
            reply = reply,
            actions = parsedActions,
            suggestedMode = suggestedMode,
            suggestedReplies = suggestedReplies,
            needsToolResult = needsToolResult,
        )
    }

    private fun parseGroupLanguageOrNull(obj: JSONObject): GroupLanguage? =
        obj.optString("defaultLanguage", "").trim().uppercase(Locale.US)
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { GroupLanguage.valueOf(it) }.getOrNull() }

    private fun parseReplyLengthOrNull(obj: JSONObject): ReplyLength? =
        obj.optString("replyLength", "").trim().uppercase(Locale.US)
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { ReplyLength.valueOf(it) }.getOrNull() }

    private fun parseAiDisclosureOrNull(obj: JSONObject): AiDisclosureMode? =
        obj.optString("aiDisclosure", "").trim().uppercase(Locale.US)
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { AiDisclosureMode.valueOf(it) }.getOrNull() }

    private fun parseStringListOrNull(obj: JSONObject, key: String): List<String>? {
        val arr = obj.optJSONArray(key) ?: return null
        return List(arr.length()) { k -> arr.optString(k).trim() }.filter { it.isNotEmpty() }
    }

    private fun parseModePoliciesOrNull(obj: JSONObject): Map<AssistantMode, GroupCallAction>? {
        val pObj = obj.optJSONObject("modePolicies") ?: return null
        return LinkedHashMap<AssistantMode, GroupCallAction>().apply {
            val keys = pObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val mode = runCatching { AssistantMode.valueOf(k.uppercase(Locale.US)) }.getOrNull() ?: continue
                val act = runCatching { GroupCallAction.valueOf(pObj.optString(k).uppercase(Locale.US)) }.getOrNull() ?: continue
                put(mode, act)
            }
        }
    }

    /**
     * Generates a complete persona draft from a 1-line user description.
     * Uses Gemini structured JSON when configured and reachable; otherwise falls back cleanly to [buildOfflineFallbackPersonaDraft].
     */
    suspend fun generatePersonaFromDescription(
        context: Context,
        description: String,
    ): GeneratedPersonaDraft = withContext(Dispatchers.IO) {
        val clean = description.trim()
        val fallback = buildOfflineFallbackPersonaDraft(clean)
        if (clean.isEmpty()) return@withContext fallback
        val settings = AiSettingsStore.ensureLoaded(context.applicationContext)
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isEmpty()) return@withContext fallback

        val prompt = """
            Turn the following 1-line user request into a structured CallPilot phone-assistant persona JSON.
            CallPilot rule ("Just Talk, Man"): the assistant MUST converse naturally and NEVER interrogate callers on Turn 1 with "what is the reason for calling?" or "leave a message".
            Never hardcode any specific owner name inside prompts; use "{owner}" as placeholder whenever referring to the phone owner.
            
            User description: "$clean"
            
            Return strict JSON ONLY matching this schema:
            {
              "name": "Short 1-3 word persona name",
              "ownerStylePrompt": "1-2 sentences describing tone with the owner ({owner}) and general callers",
              "callerStylePrompt": "1-2 sentences for external callers speaking naturally in the requested vibe",
              "defaultLanguage": "ADAPTIVE|HINDI|ENGLISH",
              "addressOwnerAs": "Sir|Boss|Ma'am|first name|etc",
              "voiceName": "Charon|Puck|Kore|Aoede|Fenrir",
              "toneTags": ["1-4 short tags from: Warm, Formal, Casual, Witty, Crisp, Respectful, Gatekeeper, Empathetic"],
              "replyLength": "ULTRA_BRIEF|BALANCED|CONVERSATIONAL",
              "aiDisclosure": "ADAPTIVE|ALWAYS_UPFRONT|SUBTLE_ASSISTANT",
              "customGreeting": "Optional crisp opening line or empty string",
              "catchphrases": ["0-2 natural phrases"],
              "avoidRules": ["1-3 things never to do/say"]
            }
        """.trimIndent()

        val raw = callGeminiJson(apiKey, prompt) ?: return@withContext fallback
        val obj = runCatching { JSONObject(stripCodeFences(raw)) }.getOrNull() ?: return@withContext fallback
        val allowedVoices = setOf("Charon", "Puck", "Kore", "Aoede", "Fenrir")
        val voice = obj.optString("voiceName", fallback.voiceName).trim().let {
            if (it in allowedVoices) it else fallback.voiceName
        }
        return@withContext GeneratedPersonaDraft(
            name = obj.optString("name", fallback.name).trim().ifEmpty { fallback.name }.take(32),
            ownerStylePrompt = obj.optString("ownerStylePrompt", fallback.ownerStylePrompt).trim().ifEmpty { fallback.ownerStylePrompt },
            callerStylePrompt = obj.optString("callerStylePrompt", fallback.callerStylePrompt).trim().ifEmpty { fallback.callerStylePrompt },
            defaultLanguage = parseGroupLanguageOrNull(obj) ?: fallback.defaultLanguage,
            addressOwnerAs = obj.optString("addressOwnerAs", fallback.addressOwnerAs).trim().ifEmpty { fallback.addressOwnerAs },
            voiceName = voice,
            toneTags = parseStringListOrNull(obj, "toneTags")?.takeIf { it.isNotEmpty() } ?: fallback.toneTags,
            replyLength = parseReplyLengthOrNull(obj) ?: fallback.replyLength,
            aiDisclosure = parseAiDisclosureOrNull(obj) ?: fallback.aiDisclosure,
            customGreeting = obj.optString("customGreeting", fallback.customGreeting).trim(),
            catchphrases = parseStringListOrNull(obj, "catchphrases") ?: fallback.catchphrases,
            avoidRules = parseStringListOrNull(obj, "avoidRules") ?: fallback.avoidRules,
            usedAi = true,
        )
    }

    internal fun buildOfflineFallbackPersonaDraft(description: String): GeneratedPersonaDraft {
        val clean = description.trim()
        val lower = clean.lowercase(Locale.US)

        val isHindi = lower.contains("hindi") || lower.contains("hinglish") || lower.contains("aap") || lower.contains("ji")
        val isEnglishOnly = !isHindi && lower.contains("english")
        val lang = when {
            isHindi -> GroupLanguage.HINDI
            isEnglishOnly -> GroupLanguage.ENGLISH
            else -> GroupLanguage.ADAPTIVE
        }

        val isFormal = listOf("formal", "executive", "prof", "professor", "office", "client", "business", "strict", "respect")
            .any { lower.contains(it) }
        val isWarm = listOf("warm", "friendly", "casual", "chill", "buddy", "mom", "family", "sweet")
            .any { lower.contains(it) }
        val isWitty = listOf("witty", "jarvis", "funny", "sarcastic", "sharp", "smart").any { lower.contains(it) }
        val isGatekeeper = listOf("gatekeeper", "spam", "filter", "guard", "screen").any { lower.contains(it) }
        val isHumanNoAi = listOf("never say ai", "sound human", "don't mention ai", "dont mention ai", "like human").any { lower.contains(it) }
        val isAlwaysAi = listOf("always say ai", "always disclose", "transparent ai").any { lower.contains(it) }

        val tags = buildList {
            if (isFormal) {
                add("Formal")
                add("Crisp")
                add("Respectful")
            }
            if (isWarm) add("Warm")
            if (lower.contains("casual") || lower.contains("chill") || lower.contains("buddy")) add("Casual")
            if (isWitty) add("Witty")
            if (isGatekeeper) add("Gatekeeper")
            if (isEmpty()) {
                add("Warm")
                add("Crisp")
            }
        }.distinct()

        val replyLen = when {
            isFormal || lower.contains("brief") || lower.contains("short") || isGatekeeper -> ReplyLength.ULTRA_BRIEF
            lower.contains("detailed") || lower.contains("chatty") || lower.contains("conversational") -> ReplyLength.CONVERSATIONAL
            else -> ReplyLength.BALANCED
        }

        val disclosure = when {
            isHumanNoAi -> AiDisclosureMode.SUBTLE_ASSISTANT
            isAlwaysAi -> AiDisclosureMode.ALWAYS_UPFRONT
            else -> AiDisclosureMode.ADAPTIVE
        }

        val voice = when {
            lower.contains("female") || lower.contains("woman") || lower.contains("kore") -> "Kore"
            lower.contains("calm") || lower.contains("soft") || lower.contains("aoede") -> "Aoede"
            isWarm && !isFormal -> "Puck"
            lower.contains("deep") || lower.contains("bold") -> "Fenrir"
            else -> "Charon"
        }

        val addressAs = when {
            lower.contains("boss") -> "Boss"
            lower.contains("ma'am") || lower.contains("maam") -> "Ma'am"
            isWarm && !isFormal -> "Friend"
            else -> "Sir"
        }

        val derivedName = when {
            lower.contains("executive") -> "Executive"
            lower.contains("hinglish") && isWarm -> "Warm Hinglish"
            isFormal && isHindi -> "Polite Aap"
            isFormal -> "Crisp Pro"
            isWitty -> "Sharp Jarvis"
            isGatekeeper -> "Smart Guard"
            clean.isNotEmpty() -> clean.split(Regex("\\s+")).take(2)
                .joinToString(" ") { w -> w.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() } }
                .take(24)
            else -> "Custom Persona"
        }

        val baseDesc = clean.ifEmpty { "Natural, helpful phone companion for {owner}" }
        val ownerPrompt = "$baseDesc. Address {owner} respectfully and answer naturally without interrogating callers on Turn 1."
        val callerPrompt = if (isFormal) {
            "Speak politely and concisely using respectful forms ('Aap'/'Ji' in Hindi or crisp English). Focus naturally on helping the caller reach or coordinate with {owner}."
        } else {
            "Speak warmly and naturally like a helpful friend coordinating on behalf of {owner}, mirroring the caller's language effortlessly."
        }
        val avoid = buildList {
            if (isFormal) add("Never use casual buddy slang like bro, yaar, or tu")
            add("Never demand why are you calling or ask to leave a message on Turn 1")
        }

        return GeneratedPersonaDraft(
            name = derivedName,
            ownerStylePrompt = ownerPrompt,
            callerStylePrompt = callerPrompt,
            defaultLanguage = lang,
            addressOwnerAs = addressAs,
            voiceName = voice,
            toneTags = tags,
            replyLength = replyLen,
            aiDisclosure = disclosure,
            customGreeting = "",
            catchphrases = emptyList(),
            avoidRules = avoid,
            usedAi = false,
        )
    }

    internal fun parseSelectionIndices(spec: String, maxIndex: Int): List<Int> {
        if (maxIndex <= 0 || spec.isBlank()) return emptyList()
        val normalized = spec.trim().lowercase()
        if (normalized == "all" || normalized == "everything") {
            return (1..maxIndex).toList()
        }
        val selected = LinkedHashSet<Int>()
        val cleaned = normalized
            .replace(Regex("\\b(?:and)\\b"), ",")
            .replace("&", ",")
            .replace(Regex("\\s*(?:\\bto\\b|\\.\\.|-)\\s*"), "-")
        for (part in cleaned.split(Regex("[,\\s;]+"))) {
            val token = part.trim()
            if (token.isEmpty()) continue
            val rangeMatch = Regex("^(\\d+)-(\\d+)$").find(token)
            if (rangeMatch != null) {
                val a = rangeMatch.groupValues[1].toIntOrNull() ?: continue
                val b = rangeMatch.groupValues[2].toIntOrNull() ?: continue
                val lo = minOf(a, b).coerceAtLeast(1)
                val hi = maxOf(a, b).coerceAtMost(maxIndex)
                for (i in lo..hi) selected.add(i)
            } else {
                val single = token.toIntOrNull() ?: continue
                if (single in 1..maxIndex) selected.add(single)
            }
        }
        return selected.sorted()
    }

    internal fun queryContactsMatching(
        contacts: List<Contact>,
        lastName: String? = null,
        firstName: String? = null,
        nameContains: String? = null,
        startsWith: String? = null,
        phoneContains: String? = null,
        memberPhonesFilter: Set<String>? = null,
    ): List<ListedContactCandidate> {
        val lastLower = lastName?.trim()?.lowercase().orEmpty()
        val firstLower = firstName?.trim()?.lowercase().orEmpty()
        val containsLower = nameContains?.trim()?.lowercase().orEmpty()
        val startsLower = startsWith?.trim()?.lowercase().orEmpty()
        val phoneDigits = phoneContains?.filter { it.isDigit() }.orEmpty()

        val matched = mutableListOf<ListedContactCandidate>()
        val seenKeys = HashSet<String>()
        for (c in contacts) {
            val phone = c.phoneNumbers.firstOrNull()?.normalizedNumber
                ?.takeIf { it.isNotBlank() }
                ?: c.phoneNumbers.firstOrNull()?.value?.trim()
                ?: continue
            val d10 = AiVaultStore.normalizedDigitsLast10(phone)
            if (d10.length < 3) continue
            if (memberPhonesFilter != null && d10 !in memberPhonesFilter) continue

            val fullName = c.name.trim().ifEmpty { phone }
            val nameTokens = fullName.split(Regex("\\s+")).filter { it.isNotBlank() }
            val computedLast = (c.surname.takeIf { it.isNotBlank() } ?: nameTokens.lastOrNull().orEmpty()).lowercase()
            val computedFirst = (c.firstName.takeIf { it.isNotBlank() } ?: nameTokens.firstOrNull().orEmpty()).lowercase()

            if (lastLower.isNotEmpty() && !(computedLast == lastLower || computedLast.contains(lastLower) || nameTokens.drop(1).any { it.lowercase() == lastLower })) {
                continue
            }
            if (firstLower.isNotEmpty() && !(computedFirst == firstLower || computedFirst.startsWith(firstLower))) {
                continue
            }
            if (containsLower.isNotEmpty() && !fullName.lowercase().contains(containsLower)) {
                continue
            }
            if (startsLower.isNotEmpty() && !fullName.lowercase().startsWith(startsLower)) {
                continue
            }
            if (phoneDigits.isNotEmpty() && !phone.filter { it.isDigit() }.contains(phoneDigits)) {
                continue
            }
            val key = "${fullName.lowercase()}|$d10"
            if (seenKeys.add(key)) {
                matched.add(
                    ListedContactCandidate(
                        index = matched.size + 1,
                        contactId = c.contactId.toLong(),
                        rawId = c.rawId.toLong(),
                        name = fullName,
                        phoneNumber = phone,
                    ),
                )
            }
            if (matched.size >= 40) break
        }
        return matched
    }

    internal fun parseIsoIstToEpochMs(iso: String): Long? {
        val clean = iso.trim()
        if (clean.isEmpty()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mmXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm",
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                    isLenient = false
                }.parse(clean)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return null
    }

    private fun endOfTodayIstMs(nowMs: Long): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
        }
        return cal.timeInMillis
    }

    private fun buildContactHints(query: String, contacts: List<Contact>): String {
        if (contacts.isEmpty()) return ""
        val tokens = query.lowercase().split(Regex("""[^a-z0-9]+""")).filter { it.length >= 2 }.toSet()
        val matched = contacts.filter { c ->
            val lower = c.name.lowercase()
            tokens.any { t -> lower.contains(t) }
        }
        val selected = (matched + contacts.take(30)).distinctBy { it.rawId }.take(35)
        return selected.mapNotNull { c ->
            val num = c.phoneNumbers.firstOrNull()?.normalizedNumber
                ?: c.phoneNumbers.firstOrNull()?.value
                ?: return@mapNotNull null
            "- ${c.name.ifBlank { num }}: $num"
        }.joinToString("\n")
    }

    private fun findContact(
        contacts: List<Contact>,
        nameQuery: String?,
        phoneQuery: String?,
    ): Pair<String, String>? {
        val nameLower = nameQuery?.trim()?.lowercase().orEmpty()
        if (nameLower.isNotEmpty()) {
            AiVaultStore.findContactAlias(nameLower)?.let { aliasHit ->
                val resolved = JarvisAgentTools.resolveRecipient(aliasHit.alias, contacts)
                if (resolved != null && resolved.phoneNumber.isNotBlank()) {
                    return resolved.name to resolved.phoneNumber
                }
                if (aliasHit.phoneNumber.isNotBlank()) {
                    return aliasHit.contactName.ifBlank { aliasHit.alias } to aliasHit.phoneNumber
                }
            }
        }
        val qDigits = AiVaultStore.normalizedDigitsLast10(phoneQuery)
        if (qDigits.length >= 7) {
            for (c in contacts) {
                for (pn in c.phoneNumbers) {
                    val raw = pn.normalizedNumber.ifBlank { pn.value }
                    if (AiVaultStore.normalizedDigitsLast10(raw) == qDigits) {
                        return c.name.ifBlank { raw } to raw
                    }
                }
            }
        }
        if (nameLower.isNotEmpty()) {
            val exact = contacts.firstOrNull { it.name.trim().lowercase() == nameLower }
            if (exact != null) {
                val num = exact.phoneNumbers.firstOrNull()?.normalizedNumber
                    ?: exact.phoneNumbers.firstOrNull()?.value
                if (!num.isNullOrBlank()) return exact.name to num
            }
            val partial = contacts.firstOrNull { c ->
                val cl = c.name.trim().lowercase()
                cl.contains(nameLower) ||
                    AiSettingsStore.extractFirstName(c.name)?.equals(nameLower, ignoreCase = true) == true
            }
            if (partial != null) {
                val num = partial.phoneNumbers.firstOrNull()?.normalizedNumber
                    ?: partial.phoneNumbers.firstOrNull()?.value
                if (!num.isNullOrBlank()) return partial.name to num
            }
        }
        return null
    }

    private fun stripCodeFences(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }
        if (!cleaned.startsWith("{")) {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start in 0 until end) {
                cleaned = cleaned.substring(start, end + 1).trim()
            }
        }
        return cleaned
    }

    private fun callGeminiChatJson(
        apiKey: String,
        systemInstruction: String,
        contents: JSONArray,
    ): String? {
        val bodyJson = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))),
            )
            .put("contents", contents)
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.35),
            )
            .toString()

        return executeGeminiRest(apiKey, bodyJson)
    }

    private fun callGeminiJson(apiKey: String, prompt: String): String? {
        val bodyJson = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))),
                ),
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.1),
            )
            .toString()

        return executeGeminiRest(apiKey, bodyJson)
    }

    private fun executeGeminiRest(apiKey: String, bodyJson: String): String? {
        for (model in MODEL_ORDER) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            for (attempt in 0..1) {
                val req = Request.Builder()
                    .url(url)
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                var retryable = false
                val text = runCatching {
                    AiHttpClients.restApiClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            retryable = resp.code == 429 || resp.code in 500..503
                            return@use null
                        }
                        val raw = resp.body?.string().orEmpty()
                        val root = JSONObject(raw)
                        root.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text", "")
                            ?.takeIf { it.isNotBlank() }
                    }
                }.getOrNull()
                if (text != null) return text
                if (!retryable) break
                runCatching { Thread.sleep(260L) }
            }
        }
        return null
    }

    internal fun resolveSwitchPersonaTarget(appCtx: Context, requestedName: String): AiPersonaProfile? {
        val cleanPersonaName = requestedName.trim()
        return if (
            cleanPersonaName.equals("default", ignoreCase = true) ||
            cleanPersonaName.equals("default jarvis", ignoreCase = true) ||
            cleanPersonaName.equals("jarvis default", ignoreCase = true) ||
            cleanPersonaName.equals("jarvis", ignoreCase = true)
        ) {
            AiVaultStore.resetToDefaultPersona(appCtx)
        } else {
            AiVaultStore.switchActivePersona(appCtx, requestedName)
        }
    }
}
