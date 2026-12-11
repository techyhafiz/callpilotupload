package com.callpilot.phone.ai

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.helpers.Config
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.main.AssistantMode
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.deleteBlockedNumber
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.models.contacts.Contact
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure Kotlin + safe Android-wrapper execution toolkit for the agentic Jarvis assistant.
 * Supplies:
 *  - Multi-step read/inspection tools (Call Log, AI Transcripts, Briefings, Rules/Shields/SpeedDial)
 *  - Alias-aware contact resolution (`Papa` -> saved contact)
 *  - Training / Alias / SpeedDial / Star / Shield / Blocking helpers
 *  - Deterministic offline NLP & `/` slash-command engine
 */
internal object JarvisAgentTools {

    data class ToolRunOutput(
        val observationText: String,
        val traceLabel: String,
        val richCards: List<JarvisRichCard> = emptyList(),
        val quickActions: List<JarvisQuickAction> = emptyList(),
        val actionBadges: List<String> = emptyList(),
        val listedContacts: List<ListedContactCandidate> = emptyList(),
    )

    data class ResolvedRecipient(
        val name: String,
        val phoneNumber: String,
        val aliasUsed: String? = null,
        val contactId: Long = 0L,
        val rawId: Long = 0L,
    )

    data class OfflineDecision(
        val reply: String,
        val actionBadges: List<String> = emptyList(),
        val listedContacts: List<ListedContactCandidate> = emptyList(),
        val quickActions: List<JarvisQuickAction> = emptyList(),
        val richCards: List<JarvisRichCard> = emptyList(),
        val toolTrace: List<String> = emptyList(),
        val suggestedMode: AssistantMode? = null,
    )

    private val istZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    fun startOfTodayIstMs(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance(istZone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun formatIstShort(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        val sdf = SimpleDateFormat("dd MMM, h:mm a", Locale.ENGLISH).apply {
            timeZone = istZone
        }
        return sdf.format(Date(epochMs))
    }

    fun formatDurationShort(durationSec: Int): String {
        if (durationSec <= 0) return "0s"
        val mins = durationSec / 60
        val secs = durationSec % 60
        return when {
            mins > 0 && secs > 0 -> "${mins}m ${secs}s"
            mins > 0 -> "${mins}m"
            else -> "${secs}s"
        }
    }

    fun normalizeDigitsLast10(raw: String?): String {
        val d = raw?.filter { it.isDigit() }.orEmpty()
        return if (d.length > 10) d.takeLast(10) else d
    }

    /**
     * Resolves a name/nickname/number against user-trained [AiVaultStore.contactAliases] first,
     * then saved [contacts]. Returns null if neither matches reliably.
     */
    fun resolveRecipient(
        query: String?,
        contacts: List<Contact>,
        aliases: List<JarvisContactAlias> = AiVaultStore.contactAliases.value,
    ): ResolvedRecipient? {
        val clean = query?.trim().orEmpty()
        if (clean.isEmpty()) return null

        val cleanLower = clean.lowercase()
        val aliasHit = aliases.firstOrNull { it.alias.equals(clean, ignoreCase = true) }
            ?: aliases.firstOrNull { a ->
                val aLower = a.alias.lowercase()
                aLower == cleanLower || cleanLower.split(Regex("\\s+")).any { tok -> tok == aLower }
            }
        if (aliasHit != null) {
            val contactMatch = findMatchingContact(aliasHit.contactName, aliasHit.phoneNumber, contacts)
            val resolvedNumber = contactMatch?.phoneNumbers?.firstOrNull()?.value?.takeIf { it.isNotBlank() }
                ?: aliasHit.phoneNumber
            val resolvedName = contactMatch?.phoneNumbers?.let {
                aliasHit.contactName.ifBlank { clean }
            } ?: aliasHit.contactName.ifBlank { clean }
            if (resolvedNumber.isNotBlank()) {
                return ResolvedRecipient(
                    name = resolvedName,
                    phoneNumber = resolvedNumber,
                    aliasUsed = aliasHit.alias,
                    contactId = contactMatch?.contactId?.toLong() ?: 0L,
                    rawId = contactMatch?.id?.toLong() ?: 0L,
                )
            }
        }

        // Direct phone digits passed in query
        val rawPhone = clean.filter { it.isDigit() || it == '+' }
        if (rawPhone.count { it.isDigit() } >= 6 && clean.none { it.isLetter() }) {
            val existing = findMatchingContact(null, rawPhone, contacts)
            return ResolvedRecipient(
                name = existing?.name?.takeIf { it.isNotBlank() } ?: rawPhone,
                phoneNumber = rawPhone,
                contactId = existing?.contactId?.toLong() ?: 0L,
                rawId = existing?.id?.toLong() ?: 0L,
            )
        }

        val c = findMatchingContact(clean, null, contacts) ?: return null
        val phone = c.phoneNumbers.firstOrNull()?.value.orEmpty()
        if (phone.isBlank()) return null
        return ResolvedRecipient(
            name = c.name.ifBlank { phone },
            phoneNumber = phone,
            contactId = c.contactId.toLong(),
            rawId = c.id.toLong(),
        )
    }

    fun findMatchingContact(
        nameQuery: String?,
        phoneQuery: String?,
        contacts: List<Contact>,
    ): Contact? {
        val nq = nameQuery?.trim()?.lowercase().orEmpty()
        val pq = normalizeDigitsLast10(phoneQuery)
        if (nq.isEmpty() && pq.isEmpty()) return null
        if (nq.isNotEmpty()) {
            contacts.firstOrNull { it.name.trim().equals(nq, ignoreCase = true) }?.let { return it }
            contacts.firstOrNull { c ->
                val parts = c.name.trim().lowercase().split(Regex("\\s+"))
                parts.firstOrNull() == nq || parts.lastOrNull() == nq
            }?.let { return it }
            contacts.firstOrNull { it.name.trim().lowercase().startsWith(nq) }?.let { return it }
            contacts.firstOrNull { it.name.trim().lowercase().contains(nq) }?.let { return it }
        }
        if (pq.isNotEmpty()) {
            contacts.firstOrNull { c ->
                c.phoneNumbers.any { pn -> normalizeDigitsLast10(pn.value) == pq }
            }?.let { return it }
        }
        return null
    }

    /**
     * Safely reads recent calls from Android [Calls.CONTENT_URI] when permission is granted,
     * or returns passed [recentCallsOverride].
     */
    fun getDeviceRecentCalls(
        context: Context,
        contacts: List<Contact>,
        recentCallsOverride: List<RecentCall>? = null,
        limit: Int = 40,
    ): List<RecentCall> {
        if (!recentCallsOverride.isNullOrEmpty()) return recentCallsOverride
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return emptyList()

        return runCatching {
            val byDigits = HashMap<String, String>(contacts.size * 2)
            contacts.forEach { c ->
                val title = runCatching { c.getNameToDisplay(context) }.getOrDefault(c.name)
                c.phoneNumbers.forEach { pn ->
                    val d = normalizeDigitsLast10(pn.value)
                    if (d.isNotEmpty()) byDigits.putIfAbsent(d, title.ifBlank { c.name })
                }
            }
            val projection = arrayOf(
                Calls._ID,
                Calls.NUMBER,
                Calls.CACHED_NAME,
                Calls.DATE,
                Calls.DURATION,
                Calls.TYPE,
                Calls.NUMBER_PRESENTATION,
            )
            val uri = Calls.CONTENT_URI.buildUpon()
                .appendQueryParameter(Calls.LIMIT_PARAM_KEY, limit.coerceIn(5, 100).toString())
                .build()
            val out = mutableListOf<RecentCall>()
            context.contentResolver.query(uri, projection, null, null, "${Calls.DATE} DESC")?.use { cursor ->
                val idxId = cursor.getColumnIndex(Calls._ID)
                val idxNum = cursor.getColumnIndex(Calls.NUMBER)
                val idxName = cursor.getColumnIndex(Calls.CACHED_NAME)
                val idxDate = cursor.getColumnIndex(Calls.DATE)
                val idxDur = cursor.getColumnIndex(Calls.DURATION)
                val idxType = cursor.getColumnIndex(Calls.TYPE)
                val idxPres = cursor.getColumnIndex(Calls.NUMBER_PRESENTATION)
                while (cursor.moveToNext()) {
                    val id = if (idxId >= 0) cursor.getInt(idxId) else out.size + 1
                    val rawNum = if (idxNum >= 0) cursor.getString(idxNum).orEmpty() else ""
                    val pres = if (idxPres >= 0) cursor.getInt(idxPres) else Calls.PRESENTATION_ALLOWED
                    val isUnknown = rawNum.isBlank() || pres != Calls.PRESENTATION_ALLOWED
                    val digits = normalizeDigitsLast10(rawNum)
                    val cachedName = if (idxName >= 0) cursor.getString(idxName).orEmpty().trim() else ""
                    val resolvedName = when {
                        isUnknown -> "Private / Hidden"
                        digits.isNotEmpty() && byDigits[digits]?.isNotBlank() == true -> byDigits.getValue(digits)
                        cachedName.isNotBlank() && cachedName != "-1" -> cachedName
                        else -> rawNum
                    }
                    val ts = if (idxDate >= 0) cursor.getLong(idxDate) else 0L
                    val dur = if (idxDur >= 0) cursor.getInt(idxDur) else 0
                    val type = if (idxType >= 0) cursor.getInt(idxType) else Calls.INCOMING_TYPE
                    out.add(
                        RecentCall(
                            id = id,
                            phoneNumber = if (isUnknown) "" else rawNum,
                            name = resolvedName,
                            photoUri = "",
                            startTS = ts,
                            duration = dur,
                            type = type,
                            simID = 1,
                            simColor = 0,
                            specificNumber = "",
                            specificType = "",
                            isUnknownNumber = isUnknown,
                        ),
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun queryCallLogsTool(
        context: Context,
        contacts: List<Contact>,
        recentCallsOverride: List<RecentCall>?,
        filter: String,
        query: String?,
        limit: Int = 8,
    ): ToolRunOutput {
        val normFilter = filter.trim().lowercase().ifBlank { "all" }
        val cleanQuery = query?.trim().orEmpty()
        val alias = if (cleanQuery.isNotBlank()) AiVaultStore.findContactAlias(cleanQuery) else null
        val matchTerm = alias?.contactName?.takeIf { it.isNotBlank() } ?: cleanQuery
        val matchDigits = normalizeDigitsLast10(alias?.phoneNumber ?: cleanQuery)

        val aiRecords = AiVaultStore.callRecords.value.sortedByDescending { it.startedAtMs }
        val deviceCalls = getDeviceRecentCalls(context, contacts, recentCallsOverride, limit = 50)

        val showAiOnly = normFilter == "ai" || normFilter == "attention" || normFilter == "callback"
        if (showAiOnly || (deviceCalls.isEmpty() && aiRecords.isNotEmpty())) {
            val filteredAi = aiRecords.filter { rec ->
                val filterMatch = when (normFilter) {
                    "attention", "callback" -> (rec.needsAttention || rec.callbackRequested) && !rec.attentionDismissed
                    "incoming" -> rec.direction.equals("incoming", ignoreCase = true)
                    "outgoing" -> rec.direction.equals("outgoing", ignoreCase = true)
                    else -> true
                }
                val queryMatch = if (cleanQuery.isBlank()) {
                    true
                } else {
                    rec.callerName.contains(matchTerm, ignoreCase = true) ||
                        rec.callerName.contains(cleanQuery, ignoreCase = true) ||
                        rec.shortSummary.contains(cleanQuery, ignoreCase = true) ||
                        (matchDigits.isNotEmpty() && normalizeDigitsLast10(rec.phoneNumber) == matchDigits)
                }
                filterMatch && queryMatch
            }.take(limit.coerceIn(1, 10))

            if (filteredAi.isEmpty() && normFilter != "ai" && deviceCalls.isNotEmpty()) {
                // Fall through to device call log below
            } else {
                val obs = buildString {
                    appendLine("AI_CALL_RECORDS (filter=$normFilter, matches=${filteredAi.size}):")
                    if (filteredAi.isEmpty()) {
                        appendLine("- No matching AI call records.")
                    } else {
                        filteredAi.forEach { rec ->
                            val attn = if (rec.needsAttention && !rec.attentionDismissed) " [NEEDS ATTENTION: ${rec.attentionReason ?: "callback"}]" else ""
                            appendLine("- id=${rec.id} | ${rec.callerName} (${rec.phoneNumber}) | ${rec.direction} | ${rec.modeLabel} | ${formatIstShort(rec.startedAtMs)} | ${formatDurationShort(rec.durationSec)}$attn | Summary: ${rec.shortSummary}")
                        }
                    }
                }
                val rows = filteredAi.take(6).map { rec ->
                    val attnTag = if (rec.needsAttention && !rec.attentionDismissed) "Action" else rec.modeLabel
                    JarvisCardRow(
                        title = rec.callerName.ifBlank { rec.phoneNumber.ifBlank { "Caller" } },
                        subtitle = "${formatIstShort(rec.startedAtMs)} • ${rec.shortSummary}",
                        badge = attnTag,
                        phoneNumber = rec.phoneNumber,
                        primaryActionType = if (rec.transcript.isNotEmpty()) "SEND_PROMPT" else "DIAL_DIRECT",
                        primaryActionLabel = if (rec.transcript.isNotEmpty()) "Transcript" else "Call",
                        primaryActionPayload = if (rec.transcript.isNotEmpty()) "Read transcript for ${rec.callerName}" else rec.phoneNumber,
                        primaryActionExtra = rec.callerName,
                        secondaryActionType = if (rec.phoneNumber.isNotBlank()) "DIAL_DIRECT" else null,
                        secondaryActionLabel = if (rec.phoneNumber.isNotBlank()) "Call" else null,
                        secondaryActionPayload = rec.phoneNumber.takeIf { it.isNotBlank() },
                    )
                }
                val cards = if (rows.isNotEmpty()) {
                    listOf(
                        JarvisRichCard(
                            id = "ai_calls_${normFilter}_${System.currentTimeMillis()}",
                            kind = JarvisRichCardKind.CALL_LOG_LIST,
                            title = if (normFilter == "attention") "Callbacks & AI Attention" else "AI Handled Calls",
                            subtitle = "${filteredAi.size} matching record${if (filteredAi.size == 1) "" else "s"}",
                            badge = "AI Calls",
                            rows = rows,
                        ),
                    )
                } else emptyList()
                return ToolRunOutput(
                    observationText = obs,
                    traceLabel = "Checked ${filteredAi.size} AI call record${if (filteredAi.size == 1) "" else "s"}",
                    richCards = cards,
                    actionBadges = listOf("${filteredAi.size} AI call${if (filteredAi.size == 1) "" else "s"}"),
                )
            }
        }

        val filteredCalls = deviceCalls.filter { rc ->
            val typeOk = when (normFilter) {
                "missed" -> rc.type == Calls.MISSED_TYPE || rc.type == Calls.REJECTED_TYPE
                "incoming" -> rc.type == Calls.INCOMING_TYPE
                "outgoing" -> rc.type == Calls.OUTGOING_TYPE
                "blocked" -> rc.type == Calls.BLOCKED_TYPE
                else -> true
            }
            val queryOk = if (cleanQuery.isBlank()) {
                true
            } else {
                rc.name.contains(matchTerm, ignoreCase = true) ||
                    rc.name.contains(cleanQuery, ignoreCase = true) ||
                    rc.phoneNumber.contains(cleanQuery, ignoreCase = true) ||
                    (matchDigits.isNotEmpty() && normalizeDigitsLast10(rc.phoneNumber) == matchDigits)
            }
            typeOk && queryOk
        }.take(limit.coerceIn(1, 10))

        val obs = buildString {
            appendLine("DEVICE_CALL_LOG (filter=$normFilter, matches=${filteredCalls.size}):")
            if (filteredCalls.isEmpty()) {
                appendLine("- No matching call log entries found (permission=${ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED}).")
            } else {
                filteredCalls.forEach { rc ->
                    val typeLabel = callTypeLabel(rc.type)
                    appendLine("- ${rc.name} (${rc.phoneNumber.ifBlank { "hidden" }}) | $typeLabel | ${formatIstShort(rc.startTS)} | ${formatDurationShort(rc.duration)}")
                }
            }
        }
        val rows = filteredCalls.take(6).map { rc ->
            val tLabel = callTypeLabel(rc.type)
            val durPart = if (rc.duration > 0) " • ${formatDurationShort(rc.duration)}" else ""
            JarvisCardRow(
                title = rc.name.ifBlank { rc.phoneNumber.ifBlank { "Private Caller" } },
                subtitle = "$tLabel • ${formatIstShort(rc.startTS)}$durPart",
                badge = tLabel,
                phoneNumber = rc.phoneNumber,
                primaryActionType = if (rc.phoneNumber.isNotBlank()) "DIAL_DIRECT" else null,
                primaryActionLabel = if (rc.phoneNumber.isNotBlank()) "Call" else null,
                primaryActionPayload = rc.phoneNumber.takeIf { it.isNotBlank() },
                primaryActionExtra = rc.name,
                secondaryActionType = if (rc.phoneNumber.isNotBlank()) "SEND_SMS" else null,
                secondaryActionLabel = if (rc.phoneNumber.isNotBlank()) "SMS" else null,
                secondaryActionPayload = rc.phoneNumber.takeIf { it.isNotBlank() },
            )
        }
        val title = when (normFilter) {
            "missed" -> "Recent Missed Calls"
            "incoming" -> "Recent Incoming Calls"
            "outgoing" -> "Recent Outgoing Calls"
            "blocked" -> "Blocked Calls"
            else -> "Recent Call Log"
        }
        val cards = if (rows.isNotEmpty()) {
            listOf(
                JarvisRichCard(
                    id = "call_log_${normFilter}_${System.currentTimeMillis()}",
                    kind = JarvisRichCardKind.CALL_LOG_LIST,
                    title = title,
                    subtitle = "${filteredCalls.size} matching entr${if (filteredCalls.size == 1) "y" else "ies"}",
                    badge = normFilter.replaceFirstChar { it.uppercase() },
                    rows = rows,
                ),
            )
        } else emptyList()
        return ToolRunOutput(
            observationText = obs,
            traceLabel = "Checked ${filteredCalls.size} call log entr${if (filteredCalls.size == 1) "y" else "ies"}",
            richCards = cards,
            actionBadges = listOf("Calls • $normFilter (${filteredCalls.size})"),
        )
    }

    fun readCallTranscriptTool(
        query: String?,
        recordId: Long?,
    ): ToolRunOutput {
        val clean = query?.trim().orEmpty()
        val alias = if (clean.isNotBlank()) AiVaultStore.findContactAlias(clean) else null
        val matchTerm = alias?.contactName?.takeIf { it.isNotBlank() } ?: clean
        val digits = normalizeDigitsLast10(alias?.phoneNumber ?: clean)
        val records = AiVaultStore.callRecords.value.sortedByDescending { it.startedAtMs }
        val hit = when {
            recordId != null && recordId > 0L -> records.firstOrNull { it.id == recordId }
            clean.isNotBlank() -> records.firstOrNull { rec ->
                rec.callerName.contains(matchTerm, ignoreCase = true) ||
                    rec.callerName.contains(clean, ignoreCase = true) ||
                    (digits.isNotEmpty() && normalizeDigitsLast10(rec.phoneNumber) == digits) ||
                    rec.shortSummary.contains(clean, ignoreCase = true)
            }
            else -> records.firstOrNull()
        }
        if (hit == null) {
            return ToolRunOutput(
                observationText = "TRANSCRIPT_LOOKUP: No AI call record found matching '${clean.ifBlank { recordId?.toString().orEmpty() }}'.",
                traceLabel = "Searched AI transcripts (no match)",
            )
        }
        val transcriptLines = hit.transcript.take(18)
        val obs = buildString {
            appendLine("TRANSCRIPT_FOR: ${hit.callerName} (${hit.phoneNumber}) at ${formatIstShort(hit.startedAtMs)}, mode=${hit.modeLabel}")
            appendLine("Summary: ${hit.shortSummary}")
            if (hit.savedNotesSummary.isNotEmpty()) {
                appendLine("Saved notes: ${hit.savedNotesSummary.joinToString("; ")}")
            }
            if (transcriptLines.isEmpty()) {
                appendLine("(No detailed transcript lines recorded for this call.)")
            } else {
                transcriptLines.forEach { entry ->
                    val speaker = if (entry.speaker == TranscriptSpeaker.AI) "Jarvis" else hit.callerName.ifBlank { "Caller" }
                    appendLine("$speaker: ${entry.text}")
                }
            }
        }
        val rows = transcriptLines.take(5).map { entry ->
            val speaker = if (entry.speaker == TranscriptSpeaker.AI) "Jarvis" else hit.callerName.ifBlank { "Caller" }
            JarvisCardRow(
                title = "$speaker: ${entry.text}",
                subtitle = if (entry.speaker == TranscriptSpeaker.AI) "AI Assistant" else "Caller",
            )
        }
        val card = JarvisRichCard(
            id = "transcript_${hit.id}",
            kind = JarvisRichCardKind.TRANSCRIPT_PREVIEW,
            title = "Transcript • ${hit.callerName.ifBlank { hit.phoneNumber }}",
            subtitle = "${formatIstShort(hit.startedAtMs)} • ${hit.shortSummary}",
            badge = hit.modeLabel,
            rows = rows,
            primaryAction = hit.phoneNumber.takeIf { it.isNotBlank() }?.let { num ->
                JarvisQuickAction(
                    label = "Call Back",
                    actionType = "DIAL_DIRECT",
                    payload = num,
                    extra = hit.callerName,
                    style = "primary",
                )
            },
            secondaryAction = if (hit.needsAttention && !hit.attentionDismissed) {
                JarvisQuickAction(
                    label = "Mark Handled",
                    actionType = "DISMISS_ATTENTION",
                    targetId = hit.id,
                )
            } else null,
        )
        return ToolRunOutput(
            observationText = obs,
            traceLabel = "Read transcript for ${hit.callerName}",
            richCards = listOf(card),
            actionBadges = listOf("Transcript • ${hit.callerName}"),
        )
    }

    fun buildBriefingTool(
        context: Context,
        contacts: List<Contact>,
        recentCallsOverride: List<RecentCall>?,
        activeMode: AssistantMode,
    ): ToolRunOutput {
        val now = System.currentTimeMillis()
        val todayStart = startOfTodayIstMs(now)
        val deviceCalls = getDeviceRecentCalls(context, contacts, recentCallsOverride, limit = 60)
        val todayCalls = deviceCalls.filter { it.startTS >= todayStart }
        val missedToday = todayCalls.count { it.type == Calls.MISSED_TYPE || it.type == Calls.REJECTED_TYPE }
        val totalMissed = deviceCalls.count { it.type == Calls.MISSED_TYPE || it.type == Calls.REJECTED_TYPE }

        val aiCalls = AiVaultStore.callRecords.value
        val attentionCalls = aiCalls.filter { (it.needsAttention || it.callbackRequested) && !it.attentionDismissed }
        val pendingSchedules = AiVaultStore.scheduledCalls.value
            .filter { it.status == ScheduledCallStatus.PENDING }
            .sortedBy { it.scheduledAtMs }
        val activeNotes = AiSettingsStore.notes.value.filter { !it.dismissed }
        val memoriesCount = AiVaultStore.memories.value.count { it.enabled }
        val trainedCount = AiVaultStore.trainingRules.value.count { it.enabled }
        val aliasesCount = AiVaultStore.contactAliases.value.size
        val activePersona = AiVaultStore.getActivePersona(context)
        val cfg = context.config
        val bc = context.baseConfig
        val shields = buildList {
            if (bc.blockUnknownNumbers) add("Block Unknown")
            if (bc.blockHiddenNumbers) add("Block Hidden")
            if (cfg.block140Telemarketers) add("Block 140 Spam")
        }

        val obs = buildString {
            appendLine("DAILY_BRIEFING:")
            appendLine("- Active Mode: ${activeMode.label} | Active Persona: ${activePersona.name} (addresses you as ${activePersona.addressOwnerAs})")
            appendLine("- Today's Phone Calls: ${todayCalls.size} total, $missedToday missed (last 60 calls: $totalMissed missed)")
            appendLine("- AI Screened Calls: ${aiCalls.size} logged, ${attentionCalls.size} needing callback/attention")
            if (attentionCalls.isNotEmpty()) {
                attentionCalls.take(3).forEach { c ->
                    appendLine("  * Attention: ${c.callerName} (${c.phoneNumber}) — ${c.attentionReason ?: c.shortSummary}")
                }
            }
            appendLine("- Pending Scheduled AI Calls: ${pendingSchedules.size}")
            pendingSchedules.take(3).forEach { s ->
                appendLine("  * ${s.recipientName} at ${formatIstShort(s.scheduledAtMs)}: ${s.objective}")
            }
            appendLine("- Active Notes/Reminders: ${activeNotes.size} | Rules: $memoriesCount | Trained Prefs: $trainedCount | Aliases: $aliasesCount")
            appendLine("- Spam Shields: ${shields.ifEmpty { listOf("None active") }.joinToString(", ")}")
        }

        val rows = buildList {
            add(
                JarvisCardRow(
                    title = "Calls Today: ${todayCalls.size} • Missed: $missedToday",
                    subtitle = "AI handled ${aiCalls.size} call${if (aiCalls.size == 1) "" else "s"} • ${attentionCalls.size} waiting callback",
                    badge = activeMode.label,
                    primaryActionType = if (missedToday > 0 || totalMissed > 0) "SEND_PROMPT" else null,
                    primaryActionLabel = if (missedToday > 0 || totalMissed > 0) "Missed" else null,
                    primaryActionPayload = "/missed",
                ),
            )
            add(
                JarvisCardRow(
                    title = "Pending Schedules: ${pendingSchedules.size} • Reminders: ${activeNotes.size}",
                    subtitle = pendingSchedules.firstOrNull()?.let {
                        "Next: ${it.recipientName} at ${formatIstShort(it.scheduledAtMs)}"
                    } ?: "No pending outbound AI calls",
                    badge = if (pendingSchedules.isNotEmpty()) "Scheduled" else "Clear",
                ),
            )
            add(
                JarvisCardRow(
                    title = "Trained Rules: $trainedCount • Nicknames: $aliasesCount • Rules: $memoriesCount",
                    subtitle = if (shields.isEmpty()) "Call shields: off" else "Shields: ${shields.joinToString(", ")}",
                    badge = activePersona.name,
                    primaryActionType = "OPEN_TRAINING",
                    primaryActionLabel = "Train",
                ),
            )
        }
        val card = JarvisRichCard(
            id = "briefing_${System.currentTimeMillis()}",
            kind = JarvisRichCardKind.BRIEFING_SUMMARY,
            title = "CallPilot Briefing",
            subtitle = "${activeMode.label} Mode • ${activePersona.name}",
            badge = formatIstShort(now),
            rows = rows,
            primaryAction = if (attentionCalls.isNotEmpty()) {
                JarvisQuickAction("Review Pending", "SEND_PROMPT", payload = "Show AI calls needing attention")
            } else {
                JarvisQuickAction("Missed Calls", "SEND_PROMPT", payload = "/missed")
            },
            secondaryAction = JarvisQuickAction("Train Jarvis", "OPEN_TRAINING"),
        )
        return ToolRunOutput(
            observationText = obs,
            traceLabel = "Compiled CallPilot briefing",
            richCards = listOf(card),
            actionBadges = listOf("Briefing"),
        )
    }

    fun inspectRulesAndStateTool(context: Context): ToolRunOutput {
        val memories = AiVaultStore.memories.value
        val rules = AiVaultStore.trainingRules.value
        val aliases = AiVaultStore.contactAliases.value
        val schedules = AiVaultStore.scheduledCalls.value.filter { it.status == ScheduledCallStatus.PENDING }
        val activePersona = AiVaultStore.getActivePersona(context)
        val groups = AiVaultStore.callerGroups.value
        val speedDial = runCatching { context.config.getSpeedDialValues().filter { it.isValid() } }.getOrDefault(emptyList())
        val blockedCount = runCatching { context.getBlockedNumbers().size }.getOrDefault(0)
        val obs = buildString {
            appendLine("DEVICE_AND_VAULT_STATE:")
            appendLine("- Active Persona: ${activePersona.name} (voice=${activePersona.voiceName}, language=${activePersona.defaultLanguage.label})")
            appendLine("- Caller Groups (${groups.size}): ${groups.joinToString(", ") { "${it.name}(${it.memberPhones.size})" }}")
            appendLine("- Memories (${memories.size}):")
            memories.take(15).forEach { m ->
                appendLine("  * [${m.scope.label}${if (m.targetContactName != null) " -> ${m.targetContactName}" else ""}] ${m.instruction} (enabled=${m.enabled})")
            }
            appendLine("- Training Rules (${rules.size}):")
            rules.take(15).forEach { r ->
                appendLine("  * [${r.category.label}${if (r.appliesToLiveCalls) ", LiveCalls" else ""}] ${r.instruction} (enabled=${r.enabled})")
            }
            appendLine("- Contact Nicknames/Aliases (${aliases.size}): ${aliases.joinToString(", ") { "${it.alias}->${it.contactName}(${it.phoneNumber})" }}")
            appendLine("- Pending Schedules (${schedules.size}): ${schedules.joinToString("; ") { "${it.recipientName} at ${formatIstShort(it.scheduledAtMs)}" }}")
            appendLine("- Speed Dial Assigned (${speedDial.size}): ${speedDial.joinToString(", ") { "${it.id}=${it.displayName}(${it.number})" }}")
            appendLine("- Call Shields: Unknown=${context.baseConfig.blockUnknownNumbers}, Hidden=${context.baseConfig.blockHiddenNumbers}, Block140=${context.config.block140Telemarketers}, BlockedList=$blockedCount")
        }
        return ToolRunOutput(
            observationText = obs,
            traceLabel = "Inspected rules, training & dialer state",
        )
    }

    fun buildConfirmationCard(
        cardId: String,
        title: String,
        subtitle: String,
        actionKey: String,
        payload: String,
        extra: String? = null,
        badge: String = "Action Gate",
    ): JarvisRichCard = JarvisRichCard(
        id = cardId,
        kind = JarvisRichCardKind.CONFIRMATION_GATE,
        title = title,
        subtitle = subtitle,
        badge = badge,
        primaryAction = JarvisQuickAction(
            label = "Confirm",
            actionType = "EXECUTE_CONFIRMED_ACTION",
            payload = actionKey,
            extra = listOfNotNull(payload, extra, cardId).joinToString("||"),
            style = "danger",
        ),
        secondaryAction = JarvisQuickAction(
            label = "Cancel",
            actionType = "CANCEL_CONFIRMED_ACTION",
            payload = cardId,
        ),
    )

    fun buildDraftMessageCard(
        channel: String,
        recipientName: String,
        phoneNumber: String,
        body: String,
    ): JarvisRichCard {
        val normChannel = if (channel.equals("WHATSAPP", ignoreCase = true)) "WHATSAPP" else "SMS"
        val encodedExtra = "$phoneNumber||$body"
        return JarvisRichCard(
            id = "draft_${normChannel}_${System.currentTimeMillis()}",
            kind = JarvisRichCardKind.DRAFT_MESSAGE,
            title = if (normChannel == "WHATSAPP") "WhatsApp Draft • $recipientName" else "SMS Draft • $recipientName",
            subtitle = body,
            badge = normChannel,
            rows = listOf(
                JarvisCardRow(
                    title = recipientName,
                    subtitle = phoneNumber,
                ),
            ),
            primaryAction = JarvisQuickAction(
                label = if (normChannel == "WHATSAPP") "Open WhatsApp" else "Open SMS",
                actionType = if (normChannel == "WHATSAPP") "SEND_WHATSAPP" else "SEND_SMS",
                payload = phoneNumber,
                extra = encodedExtra,
                style = "primary",
            ),
            secondaryAction = JarvisQuickAction(
                label = "Copy Text",
                actionType = "COPY_TEXT",
                payload = body,
            ),
        )
    }

    fun blockNumberNow(context: Context, number: String): Boolean {
        val clean = number.trim()
        if (clean.isBlank()) return false
        return runCatching {
            context.addBlockedNumber(clean)
            true
        }.getOrDefault(false)
    }

    fun unblockNumberNow(context: Context, number: String): Boolean {
        val clean = number.trim()
        if (clean.isBlank()) return false
        return runCatching {
            context.deleteBlockedNumber(clean)
            true
        }.getOrDefault(false)
    }

    fun setContactStarredNow(context: Context, contactId: Long, starred: Boolean): Boolean {
        if (contactId <= 0L) return false
        val hasWrite = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasWrite) return false
        return runCatching {
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            }
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
            val updated = context.contentResolver.update(uri, values, null, null)
            ContactsCache.invalidate()
            updated > 0
        }.getOrDefault(false)
    }

    fun setSpeedDialSlot(
        context: Context,
        slot: Int,
        recipientName: String,
        phoneNumber: String,
    ): Boolean {
        if (slot !in 1..9 || phoneNumber.isBlank()) return false
        return runCatching {
            val cfg = context.config
            val list = cfg.getSpeedDialValues()
            val entry = list.firstOrNull { it.id == slot }
            if (entry != null) {
                entry.number = phoneNumber.trim()
                entry.displayName = recipientName.trim().ifBlank { phoneNumber.trim() }
            }
            cfg.speedDial = com.google.gson.Gson().toJson(list)
            true
        }.getOrDefault(false)
    }

    /**
     * Handles all `/` slash commands directly + common offline natural-language intents when
     * no Gemini key is configured or the network fails. Returns null only when [forceFallback] is false
     * and the prompt should go to the LLM tool loop.
     */
    fun tryLocalSlashOrOffline(
        context: Context,
        rawInput: String,
        contacts: List<Contact>,
        recentCallsOverride: List<RecentCall>?,
        activeMode: AssistantMode,
        onModeChange: ((AssistantMode) -> Unit)?,
        forceOfflineFallback: Boolean,
    ): OfflineDecision? {
        val trimmed = rawInput.trim()
        val lower = trimmed.lowercase()

        if (trimmed.startsWith("/")) {
            return handleSlashCommand(
                context = context,
                trimmed = trimmed,
                contacts = contacts,
                recentCallsOverride = recentCallsOverride,
                activeMode = activeMode,
                onModeChange = onModeChange,
            )
        }

        // Fast deterministic alias teaching: "When I say Papa I mean Ramesh Sharma" or "Remember Papa is Ramesh"
        val aliasMatch = Regex(
            pattern = """^(?:when\s+i\s+say|remember\s+that|note\s+that)\s+([a-zA-Z0-9 ._-]{2,28}?)\s+(?:is|means|i\s+mean|call\s+means|refers\s+to)\s+(.+)$""",
            option = RegexOption.IGNORE_CASE,
        ).find(trimmed)
        if (aliasMatch != null) {
            val aliasWord = aliasMatch.groupValues[1].trim()
            val targetText = aliasMatch.groupValues[2].trim().trimEnd('.', '!')
            val resolved = resolveRecipient(targetText, contacts)
            if (resolved != null) {
                val saved = AiVaultStore.upsertContactAlias(
                    context = context,
                    alias = aliasWord,
                    contactName = resolved.name,
                    phoneNumber = resolved.phoneNumber,
                )
                return OfflineDecision(
                    reply = "Understood, Sir. Learned that '${saved.alias}' refers to ${saved.contactName} (${saved.phoneNumber}).",
                    actionBadges = listOf("Alias • ${saved.alias} -> ${saved.contactName}"),
                    quickActions = listOf(JarvisQuickAction("Open Training", "OPEN_TRAINING")),
                    toolTrace = listOf("Saved contact alias '${saved.alias}'"),
                )
            }
        }

        // Fast deterministic conditional caller-rule parser (works online & offline for natural speech like
        // "if anyone calls me for next 2 hours tell them I'm at party")
        val conditionalCallerMatch = Regex(
            pattern = """^(?:if\s+)?(anyone|someone|anybody|everybody|everyone|[a-zA-Z0-9 ._-]{2,32}?)\s+calls?(?:\s+me)?(?:\s+(?:in\s+(?:the\s+)?(morning|afternoon|evening|night)|for\s+(?:the\s+)?(?:next\s+)?[0-9.]+\s*(?:hours?|hrs?|h|minutes?|mins?|m)|today|tonight))*\s*(?:,?\s*(?:then\s+)?(?:tell|say|inform|let)\s+(?:them|him|her|it)(?:\s+that)?\s+|[,:-]\s*)(.+)$""",
            option = RegexOption.IGNORE_CASE,
        ).find(trimmed)
        if (conditionalCallerMatch != null) {
            val subject = conditionalCallerMatch.groupValues[1].trim()
            val messageBody = conditionalCallerMatch.groupValues[3].trim().trimEnd('.')
            val durationMins = extractDurationMinutes(trimmed)
            if (messageBody.isNotBlank() && durationMins != null) {
                val isAnyone = subject.lowercase() in setOf("anyone", "someone", "anybody", "everybody", "everyone")
                val resolved = if (isAnyone) null else resolveRecipient(subject, contacts)
                val nowMs = System.currentTimeMillis()
                val expiresAtMs = nowMs + durationMins * 60_000L
                val timeWin = detectTimeWindow(lower)
                val saved = AiVaultStore.addMemory(
                    context = context,
                    instruction = "Tell ${if (isAnyone) "callers" else (resolved?.name ?: subject)}: $messageBody",
                    scope = if (isAnyone) MemoryScope.GENERAL_CALLERS else MemoryScope.CONTACT_SPECIFIC,
                    targetContactName = if (isAnyone) null else (resolved?.name ?: subject),
                    targetPhoneNumber = resolved?.phoneNumber,
                    timeWindow = timeWin,
                    expiresAtMs = expiresAtMs,
                )
                val durLabel = formatDurationMinutesShort(durationMins)
                val endClock = ModeScheduleManager.formatClockIst(expiresAtMs, nowMs)
                return OfflineDecision(
                    reply = "Noted, Sir. For the next $durLabel (until $endClock), if ${if (isAnyone) "anyone" else (saved.targetContactName ?: subject)} calls I'll tell them: \"$messageBody\".",
                    actionBadges = listOf("Saved rule • ${saved.targetContactName ?: "All callers"} • $durLabel (Until $endClock)"),
                    quickActions = listOf(JarvisQuickAction("Undo", "UNDO_MEMORY", targetId = saved.id)),
                    toolTrace = listOf("Saved timed caller rule until $endClock"),
                )
            }
        }

        // Fast deterministic natural-language handlers when offline / no API key
        if (!forceOfflineFallback) return null

        // 1. Train / preference learning
        if (lower.startsWith("train:") || lower.startsWith("teach jarvis") || lower.startsWith("from now on") || lower.startsWith("always reply")) {
            val cleaned = trimmed
                .replace(Regex("^(train:|teach jarvis:?|from now on,?)", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { trimmed }
            val saved = AiVaultStore.addTrainingRule(
                context = context,
                category = TrainingCategory.STYLE_PREFERENCE,
                instruction = cleaned,
                examplePrompt = trimmed,
                appliesToLiveCalls = true,
            )
            return OfflineDecision(
                reply = "Noted and stored in my training matrix, Sir: \"${saved.instruction}\". I will follow this across chat and live calls.",
                actionBadges = listOf("Trained • ${saved.category.label}"),
                quickActions = listOf(JarvisQuickAction("Manage Training", "OPEN_TRAINING")),
                toolTrace = listOf("Saved training preference"),
            )
        }

        // 2. Daily briefing / stats
        if (lower.contains("brief") || lower.contains("summary of today") || lower.contains("today's stats") || lower == "stats" || lower == "status") {
            val tool = buildBriefingTool(context, contacts, recentCallsOverride, activeMode)
            return OfflineDecision(
                reply = "Here is your CallPilot briefing, Sir.",
                actionBadges = tool.actionBadges,
                richCards = tool.richCards,
                toolTrace = listOf(tool.traceLabel),
            )
        }

        // 3. Call log / missed / who called queries
        if (lower.contains("missed call") || lower.contains("who called") || lower.contains("recent call") || lower.contains("call log")) {
            val filter = when {
                lower.contains("missed") -> "missed"
                lower.contains("outgoing") -> "outgoing"
                lower.contains("incoming") -> "incoming"
                lower.contains("ai") -> "ai"
                else -> "all"
            }
            val tool = queryCallLogsTool(context, contacts, recentCallsOverride, filter, null)
            return OfflineDecision(
                reply = if (tool.richCards.isNotEmpty()) {
                    "Here are your ${if (filter == "all") "recent" else filter} calls, Sir."
                } else {
                    "No matching calls were found in your log, Sir."
                },
                actionBadges = tool.actionBadges,
                richCards = tool.richCards,
                toolTrace = listOf(tool.traceLabel),
            )
        }

        // 4. Mode switch & timed mode offline
        for (m in AssistantMode.entries) {
            if (lower.contains("mode") && lower.contains(m.label.lowercase())) {
                val mins = extractDurationMinutes(trimmed)
                val nowMs = System.currentTimeMillis()
                val revertTo = if (lower.contains("then busy")) AssistantMode.BUSY else AssistantMode.OFF
                if (mins != null && m != AssistantMode.OFF) {
                    val state = ModeScheduleManager.activateMode(
                        context = context,
                        mode = m,
                        durationMinutes = mins,
                        revertTo = revertTo,
                        nowMs = nowMs,
                    )
                    val endClock = ModeScheduleManager.formatClockIst(state.activeExpiresAtMs, nowMs)
                    val durLabel = formatDurationMinutesShort(mins)
                    onModeChange?.invoke(m)
                    return OfflineDecision(
                        reply = "Activated ${m.label} mode for $durLabel (auto-${revertTo.label.lowercase()} at $endClock), Sir.",
                        actionBadges = listOf("Mode • ${m.label} ($durLabel)"),
                        suggestedMode = m,
                        toolTrace = listOf("Activated timed ${m.label} mode until $endClock"),
                    )
                }
                ModeScheduleManager.activateMode(context, m)
                onModeChange?.invoke(m)
                return OfflineDecision(
                    reply = "Switched CallPilot to ${m.label} mode until you turn it off, Sir.",
                    actionBadges = listOf("Mode • ${m.label}"),
                    suggestedMode = m,
                    toolTrace = listOf("Applied ${m.label} mode"),
                )
            }
        }

        // 5. Persona switch offline
        if (lower.contains("persona")) {
            val hit = AiVaultStore.personas.value.firstOrNull { p ->
                lower.contains(p.name.lowercase())
            }
            if (hit != null) {
                AiVaultStore.switchActivePersona(context, hit.id)
                return OfflineDecision(
                    reply = "Switched active AI persona to ${hit.name}, Sir.",
                    actionBadges = listOf("Persona • ${hit.name}"),
                    toolTrace = listOf("Switched persona to ${hit.name}"),
                )
            }
        }

        // 6. Rules / schedules inspection
        if (lower.contains("my rules") || lower.contains("list rules") || lower.contains("show schedules") || lower.contains("what rules")) {
            val memCount = AiVaultStore.memories.value.count { it.enabled }
            val trainCount = AiVaultStore.trainingRules.value.count { it.enabled }
            val schedCount = AiVaultStore.scheduledCalls.value.count { it.status == ScheduledCallStatus.PENDING }
            return OfflineDecision(
                reply = "You currently have $memCount active caller rule(s), $trainCount trained preference(s), and $schedCount pending scheduled AI call(s), Sir.",
                actionBadges = listOf("Rules: $memCount", "Trained: $trainCount", "Schedules: $schedCount"),
                quickActions = listOf(JarvisQuickAction("Open Training", "OPEN_TRAINING")),
                toolTrace = listOf("Inspected vault rules"),
            )
        }

        // 7. Call / AI call request offline -> Confirmation gate!
        val callReq = Regex("""^(?:call|dial|phone)\s+(.+)$""", RegexOption.IGNORE_CASE).find(trimmed)
        if (callReq != null) {
            val target = callReq.groupValues[1].trim()
            val resolved = resolveRecipient(target, contacts)
            if (resolved != null) {
                val card = buildConfirmationCard(
                    cardId = "confirm_call_${System.currentTimeMillis()}",
                    title = "Dial ${resolved.name}?",
                    subtitle = "Direct phone call to ${resolved.phoneNumber}",
                    actionKey = "PLACE_CALL",
                    payload = resolved.phoneNumber,
                    extra = resolved.name,
                    badge = "Confirm Call",
                )
                return OfflineDecision(
                    reply = "Ready to dial ${resolved.name} (${resolved.phoneNumber}). Please confirm below, Sir.",
                    richCards = listOf(card),
                    toolTrace = listOf("Resolved recipient ${resolved.name}"),
                )
            }
        }

        return null
    }

    private fun handleSlashCommand(
        context: Context,
        trimmed: String,
        contacts: List<Contact>,
        recentCallsOverride: List<RecentCall>?,
        activeMode: AssistantMode,
        onModeChange: ((AssistantMode) -> Unit)?,
    ): OfflineDecision? {
        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        return when (cmd) {
            "/brief" -> {
                val t = buildBriefingTool(context, contacts, recentCallsOverride, activeMode)
                OfflineDecision(
                    reply = "Here is your CallPilot executive briefing, Sir.",
                    actionBadges = t.actionBadges,
                    richCards = t.richCards,
                    toolTrace = listOf(t.traceLabel),
                )
            }
            "/missed" -> {
                val t = queryCallLogsTool(context, contacts, recentCallsOverride, "missed", arg.takeIf { it.isNotBlank() })
                OfflineDecision(
                    reply = if (t.richCards.isNotEmpty()) "Here are your recent missed calls, Sir." else "No missed calls found, Sir.",
                    actionBadges = t.actionBadges,
                    richCards = t.richCards,
                    toolTrace = listOf(t.traceLabel),
                )
            }
            "/calls" -> {
                val tokens = arg.split(Regex("\\s+")).filter { it.isNotBlank() }
                val knownFilters = setOf("all", "missed", "incoming", "outgoing", "blocked", "ai", "attention")
                val filter = tokens.firstOrNull()?.lowercase()?.takeIf { it in knownFilters } ?: "all"
                val q = if (tokens.firstOrNull()?.lowercase() in knownFilters) tokens.drop(1).joinToString(" ") else arg
                val t = queryCallLogsTool(context, contacts, recentCallsOverride, filter, q.takeIf { it.isNotBlank() })
                OfflineDecision(
                    reply = if (t.richCards.isNotEmpty()) "Here are the matching calls, Sir." else "No matching call history found, Sir.",
                    actionBadges = t.actionBadges,
                    richCards = t.richCards,
                    toolTrace = listOf(t.traceLabel),
                )
            }
            "/transcript" -> {
                val t = readCallTranscriptTool(arg.takeIf { it.isNotBlank() }, null)
                OfflineDecision(
                    reply = if (t.richCards.isNotEmpty()) "Here is the AI call transcript, Sir." else "No matching AI call transcript found, Sir.",
                    actionBadges = t.actionBadges,
                    richCards = t.richCards,
                    toolTrace = listOf(t.traceLabel),
                )
            }
            "/mode" -> {
                val modeToken = arg.split(Regex("\\s+")).firstOrNull().orEmpty()
                val modeMatch = AssistantMode.entries.firstOrNull {
                    it.label.equals(modeToken, ignoreCase = true) ||
                        it.name.equals(modeToken, ignoreCase = true) ||
                        it.label.equals(arg, ignoreCase = true)
                }
                if (modeMatch != null) {
                    val mins = extractDurationMinutes(arg)
                    val revertTo = if (arg.contains("busy", ignoreCase = true) && modeMatch != AssistantMode.BUSY) {
                        AssistantMode.BUSY
                    } else {
                        AssistantMode.OFF
                    }
                    if (mins != null && modeMatch != AssistantMode.OFF) {
                        val nowMs = System.currentTimeMillis()
                        val st = ModeScheduleManager.activateMode(
                            context = context,
                            mode = modeMatch,
                            durationMinutes = mins,
                            revertTo = revertTo,
                            nowMs = nowMs,
                        )
                        val durLabel = formatDurationMinutesShort(mins)
                        val endClock = ModeScheduleManager.formatClockIst(st.activeExpiresAtMs, nowMs)
                        onModeChange?.invoke(modeMatch)
                        OfflineDecision(
                            reply = "Switched to ${modeMatch.label} mode for $durLabel (auto-${revertTo.label.lowercase()} at $endClock), Sir.",
                            actionBadges = listOf("Mode • ${modeMatch.label} ($durLabel)"),
                            suggestedMode = modeMatch,
                        )
                    } else {
                        ModeScheduleManager.activateMode(context, modeMatch)
                        onModeChange?.invoke(modeMatch)
                        OfflineDecision(
                            reply = if (modeMatch == AssistantMode.OFF) {
                                "Turned CallPilot AI mode Off, Sir."
                            } else {
                                "Switched to ${modeMatch.label} mode until you turn it off, Sir."
                            },
                            actionBadges = listOf("Mode • ${modeMatch.label}"),
                            suggestedMode = modeMatch,
                        )
                    }
                } else {
                    OfflineDecision(
                        reply = "Available modes, Sir: ${AssistantMode.entries.joinToString(", ") { it.label }}. Example: `/mode exam 2h`",
                        quickActions = AssistantMode.entries.take(4).map {
                            JarvisQuickAction("Switch to ${it.label}", "SWITCH_MODE", payload = it.name)
                        },
                    )
                }
            }
            "/train" -> {
                if (arg.isBlank()) {
                    OfflineDecision(
                        reply = "Tell me a preference after `/train`, or open the Training Studio directly, Sir.",
                        quickActions = listOf(JarvisQuickAction("Open Training Studio", "OPEN_TRAINING")),
                    )
                } else {
                    val saved = AiVaultStore.addTrainingRule(
                        context = context,
                        category = TrainingCategory.STYLE_PREFERENCE,
                        instruction = arg,
                        examplePrompt = trimmed,
                        appliesToLiveCalls = true,
                    )
                    OfflineDecision(
                        reply = "Learned, Sir: \"${saved.instruction}\". Applied to chat and live calls.",
                        actionBadges = listOf("Trained • ${saved.category.label}"),
                        quickActions = listOf(JarvisQuickAction("Manage Training", "OPEN_TRAINING")),
                    )
                }
            }
            "/alias" -> {
                val splitAlias = arg.split(Regex("=|->|\\bas\\b"), limit = 2)
                if (splitAlias.size == 2) {
                    val alias = splitAlias[0].trim()
                    val target = splitAlias[1].trim()
                    val resolved = resolveRecipient(target, contacts)
                    if (resolved != null) {
                        val saved = AiVaultStore.upsertContactAlias(
                            context = context,
                            alias = alias,
                            contactName = resolved.name,
                            phoneNumber = resolved.phoneNumber,
                        )
                        OfflineDecision(
                            reply = "Saved nickname '${saved.alias}' -> ${saved.contactName} (${saved.phoneNumber}), Sir.",
                            actionBadges = listOf("Alias • ${saved.alias}"),
                            quickActions = listOf(JarvisQuickAction("Manage Training", "OPEN_TRAINING")),
                        )
                    } else {
                        OfflineDecision(
                            reply = "Could not find saved contact '$target' for nickname '$alias', Sir.",
                            quickActions = listOf(JarvisQuickAction("Open Training Studio", "OPEN_TRAINING")),
                        )
                    }
                } else {
                    OfflineDecision(
                        reply = "Use `/alias Nickname = Contact Name`, or open Training Studio to map contacts, Sir.",
                        quickActions = listOf(JarvisQuickAction("Open Training Studio", "OPEN_TRAINING")),
                    )
                }
            }
            "/remember" -> {
                if (arg.isBlank()) return null
                val rule = AiVaultStore.addMemory(
                    context = context,
                    instruction = arg,
                    scope = MemoryScope.GENERAL_CALLERS,
                )
                OfflineDecision(
                    reply = "Remembered for callers, Sir: \"${rule.instruction}\".",
                    actionBadges = listOf("Rule • All callers"),
                    quickActions = listOf(JarvisQuickAction("Undo", "UNDO_MEMORY", targetId = rule.id)),
                )
            }
            "/rules" -> {
                val stateOut = inspectRulesAndStateTool(context)
                val mem = AiVaultStore.memories.value.count { it.enabled }
                val tr = AiVaultStore.trainingRules.value.count { it.enabled }
                val al = AiVaultStore.contactAliases.value.size
                val sc = AiVaultStore.scheduledCalls.value.count { it.status == ScheduledCallStatus.PENDING }
                OfflineDecision(
                    reply = "Active vault summary, Sir: $mem caller rule(s), $tr trained rule(s), $al alias(es), and $sc pending scheduled call(s).",
                    actionBadges = listOf("Rules: $mem", "Trained: $tr", "Aliases: $al"),
                    quickActions = listOf(JarvisQuickAction("Open Training Studio", "OPEN_TRAINING")),
                    toolTrace = listOf(stateOut.traceLabel),
                )
            }
            "/call" -> {
                val resolved = resolveRecipient(arg, contacts)
                if (resolved == null) {
                    OfflineDecision(reply = "Which contact or number should I dial, Sir? Example: `/call Mom`")
                } else {
                    val card = buildConfirmationCard(
                        cardId = "confirm_slash_call_${System.currentTimeMillis()}",
                        title = "Place Phone Call?",
                        subtitle = "${resolved.name} (${resolved.phoneNumber})",
                        actionKey = "PLACE_CALL",
                        payload = resolved.phoneNumber,
                        extra = resolved.name,
                        badge = "Confirm Dial",
                    )
                    OfflineDecision(
                        reply = "Ready to dial ${resolved.name}, Sir. Confirm when ready.",
                        richCards = listOf(card),
                    )
                }
            }
            "/aicall" -> {
                val sub = arg.split(Regex("\\s+"), limit = 2)
                val targetName = sub.getOrNull(0).orEmpty()
                val obj = sub.getOrNull(1)?.trim().orEmpty().ifBlank { "Check in on my behalf" }
                val resolved = resolveRecipient(targetName, contacts)
                if (resolved == null) {
                    OfflineDecision(reply = "Specify target and objective, Sir. Example: `/aicall Mom Confirm dinner at 8`")
                } else {
                    val card = buildConfirmationCard(
                        cardId = "confirm_slash_aicall_${System.currentTimeMillis()}",
                        title = "Launch Outbound AI Call?",
                        subtitle = "${resolved.name} (${resolved.phoneNumber})\nObjective: $obj",
                        actionKey = "LAUNCH_AI_CALL",
                        payload = resolved.phoneNumber,
                        extra = "${resolved.name}::$obj",
                        badge = "AI Call Gate",
                    )
                    OfflineDecision(
                        reply = "Prepared outbound AI call to ${resolved.name}, Sir. Confirm to place the call.",
                        richCards = listOf(card),
                    )
                }
            }
            "/sms", "/wa" -> {
                val isWa = cmd == "/wa"
                val sub = arg.split(Regex("\\s+"), limit = 2)
                val targetName = sub.getOrNull(0).orEmpty()
                val msgBody = sub.getOrNull(1)?.trim().orEmpty()
                val resolved = resolveRecipient(targetName, contacts)
                if (resolved == null || msgBody.isBlank()) {
                    OfflineDecision(
                        reply = if (isWa) {
                            "Specify recipient and text, Sir. Example: `/wa Mom Reaching in 10 mins`"
                        } else {
                            "Specify recipient and message, Sir. Example: `/sms Aman Call me when free`"
                        },
                    )
                } else {
                    val card = buildDraftMessageCard(
                        channel = if (isWa) "WHATSAPP" else "SMS",
                        recipientName = resolved.name,
                        phoneNumber = resolved.phoneNumber,
                        body = msgBody,
                    )
                    OfflineDecision(
                        reply = "Drafted a ${if (isWa) "WhatsApp message" else "text message"} for ${resolved.name}, Sir.",
                        richCards = listOf(card),
                    )
                }
            }
            "/shield" -> {
                val tokens = arg.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
                val which = tokens.getOrNull(0).orEmpty()
                val enable = when (tokens.getOrNull(1)) {
                    "on", "enable", "true" -> true
                    "off", "disable", "false" -> false
                    else -> null
                }
                if (which !in setOf("unknown", "hidden", "140") || enable == null) {
                    OfflineDecision(
                        reply = "Use `/shield unknown on|off`, `/shield hidden on|off`, or `/shield 140 on|off`, Sir.",
                    )
                } else {
                    when (which) {
                        "unknown" -> context.baseConfig.blockUnknownNumbers = enable
                        "hidden" -> context.baseConfig.blockHiddenNumbers = enable
                        "140" -> context.config.block140Telemarketers = enable
                    }
                    OfflineDecision(
                        reply = "${if (enable) "Enabled" else "Disabled"} $which caller shield, Sir.",
                        actionBadges = listOf("Shield • $which=${if (enable) "ON" else "OFF"}"),
                    )
                }
            }
            "/block" -> {
                val resolved = resolveRecipient(arg, contacts)
                val num = resolved?.phoneNumber ?: arg.filter { it.isDigit() || it == '+' }
                if (num.length < 4) {
                    OfflineDecision(reply = "Which number or contact should I block, Sir? Example: `/block +919876543210`")
                } else {
                    val label = resolved?.name ?: num
                    val card = buildConfirmationCard(
                        cardId = "confirm_block_${System.currentTimeMillis()}",
                        title = "Block Number?",
                        subtitle = "$label ($num) will be blocked from ringing.",
                        actionKey = "BLOCK_NUMBER",
                        payload = num,
                        extra = label,
                        badge = "Block Gate",
                    )
                    OfflineDecision(
                        reply = "Please confirm blocking $label ($num), Sir.",
                        richCards = listOf(card),
                    )
                }
            }
            "/unblock" -> {
                val resolved = resolveRecipient(arg, contacts)
                val num = resolved?.phoneNumber ?: arg.filter { it.isDigit() || it == '+' }
                if (num.length < 4) {
                    OfflineDecision(reply = "Which number should I unblock, Sir?")
                } else {
                    val ok = unblockNumberNow(context, num)
                    OfflineDecision(
                        reply = if (ok) "Unblocked $num, Sir." else "Could not unblock $num (CallPilot needs default dialer role), Sir.",
                        actionBadges = if (ok) listOf("Unblocked • $num") else emptyList(),
                    )
                }
            }
            "/persona" -> {
                if (arg.isBlank()) {
                    val list = AiVaultStore.personas.value
                    OfflineDecision(
                        reply = "Available personas, Sir: ${list.joinToString(", ") { it.name }}.",
                        quickActions = list.take(4).map { p ->
                            JarvisQuickAction("Use ${p.name}", "SEND_PROMPT", payload = "/persona ${p.name}")
                        },
                    )
                } else {
                    val target = AiCommandAndSummaryClient.resolveSwitchPersonaTarget(context, arg)
                    if (target != null) {
                        OfflineDecision(
                            reply = "Activated ${target.name} persona, Sir.",
                            actionBadges = listOf("Persona • ${target.name}"),
                        )
                    } else null
                }
            }
            "/help" -> OfflineDecision(
                reply = "Quick slash commands, Sir:\n• `/brief` daily stats • `/missed` missed calls • `/calls <filter>` call log • `/transcript <name>` AI notes\n• `/call <name>` • `/aicall <name> <task>` • `/sms <name> <text>` • `/wa <name> <text>`\n• `/train <rule>` • `/alias <nick> = <contact>` • `/mode <name>` • `/shield 140 on`",
                quickActions = listOf(
                    JarvisQuickAction("Daily Briefing", "SEND_PROMPT", payload = "/brief"),
                    JarvisQuickAction("Missed Calls", "SEND_PROMPT", payload = "/missed"),
                    JarvisQuickAction("Open Training", "OPEN_TRAINING"),
                ),
            )
            else -> null
        }
    }

    private fun callTypeLabel(type: Int): String = when (type) {
        Calls.MISSED_TYPE -> "Missed"
        Calls.INCOMING_TYPE -> "Incoming"
        Calls.OUTGOING_TYPE -> "Outgoing"
        Calls.REJECTED_TYPE -> "Declined"
        Calls.BLOCKED_TYPE -> "Blocked"
        Calls.VOICEMAIL_TYPE -> "Voicemail"
        else -> "Call"
    }

    internal fun extractDurationMinutes(text: String): Int? {
        val m = Regex(
            """(?:for\s+(?:the\s+)?(?:next\s+)?|next\s+|until\s+)?(\d+(?:\.\d+)?)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""",
            RegexOption.IGNORE_CASE,
        ).find(text) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        if (value <= 0.0) return null
        val unit = m.groupValues[2].lowercase()
        val mins = if (unit.startsWith("h")) (value * 60.0).toInt() else value.toInt()
        return mins.coerceIn(1, 24 * 60 * 7)
    }

    internal fun formatDurationMinutesShort(minutes: Int): String {
        val safe = minutes.coerceAtLeast(1)
        val hrs = safe / 60
        val rem = safe % 60
        return when {
            hrs > 0 && rem > 0 -> "${hrs}h ${rem}m"
            hrs > 0 -> if (hrs == 1) "1 hour" else "$hrs hours"
            else -> if (rem == 1) "1 min" else "$rem mins"
        }
    }

    private fun detectTimeWindow(lower: String): MemoryTimeWindow = when {
        lower.contains("morning") -> MemoryTimeWindow.MORNING
        lower.contains("afternoon") -> MemoryTimeWindow.AFTERNOON
        lower.contains("evening") -> MemoryTimeWindow.EVENING
        lower.contains("night") -> MemoryTimeWindow.NIGHT
        else -> MemoryTimeWindow.ANYTIME
    }
}
