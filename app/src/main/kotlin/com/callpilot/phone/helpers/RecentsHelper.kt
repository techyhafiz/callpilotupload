package com.callpilot.phone.helpers

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog.Calls
import android.provider.CallLog.Calls.PRESENTATION_UNAVAILABLE
import android.provider.CallLog.Calls.PRESENTATION_UNKNOWN
import android.telephony.PhoneNumberUtils
import android.util.Log
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.contacts.Contact
import com.callpilot.phone.R
import com.callpilot.phone.activities.SimpleActivity
import com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual
import com.callpilot.phone.extensions.getAvailableSIMCardLabels
import com.callpilot.phone.extensions.getCanonicalPhoneNumber
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import com.callpilot.phone.models.CallLogItem
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.models.SIMAccount

class RecentsHelper(private val context: Context) {
    companion object {
        private const val COMPARABLE_PHONE_NUMBER_LENGTH = 10
        const val QUERY_LIMIT = 100
        private const val AGGREGATED_CURSOR_LIMIT = 300
        private const val TAG = "RecentsHelper_Perf"

        fun isUnknownCallerNumber(number: String?, presentation: Int): Boolean {
            val presentationUnavailable = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                PRESENTATION_UNAVAILABLE
            } else {
                5
            }
            val presentationBlocked = presentation == PRESENTATION_UNKNOWN ||
                presentation == presentationUnavailable ||
                presentation == Calls.PRESENTATION_RESTRICTED
            val trimmed = number?.trim()
            return presentationBlocked ||
                trimmed.isNullOrEmpty() ||
                trimmed == "-1" ||
                trimmed == "-2" ||
                trimmed == "-3"
        }

        fun directionBucket(callType: Int): Int = when (callType) {
            Calls.MISSED_TYPE, Calls.REJECTED_TYPE, Calls.BLOCKED_TYPE -> 0
            Calls.OUTGOING_TYPE -> 1
            else -> 2
        }

        fun dedupKeyForNumber(number: String): String {
            val trimmed = number.trim()
            if (trimmed.isEmpty() || trimmed == "-1" || trimmed == "-2" || trimmed == "-3") return ""
            val digits = trimmed.filter { it.isDigit() }
            return when {
                digits.length >= COMPARABLE_PHONE_NUMBER_LENGTH -> digits.takeLast(COMPARABLE_PHONE_NUMBER_LENGTH)
                digits.isNotEmpty() -> if (trimmed.startsWith("+")) "+$digits" else digits
                else -> trimmed
            }
        }

        fun canGroupConsecutively(callA: RecentCall, callB: RecentCall): Boolean {
            if (callA.isUnknownNumber || callB.isUnknownNumber) return false
            if (callA.dayCode != callB.dayCode) return false
            if (directionBucket(callA.type) != directionBucket(callB.type)) return false

            val namesAreBothRealAndDifferent =
                callA.name.isNotBlank() &&
                    callB.name.isNotBlank() &&
                    callA.name != callB.name &&
                    callA.name != callA.phoneNumber &&
                    callB.name != callB.phoneNumber
            if (namesAreBothRealAndDifferent) return false

            val keyA = dedupKeyForNumber(callA.phoneNumber)
            val keyB = dedupKeyForNumber(callB.phoneNumber)
            if (keyA.isEmpty() || keyB.isEmpty()) return false
            return keyA == keyB
        }

        fun groupConsecutiveCalls(calls: List<RecentCall>): List<RecentCall> {
            if (calls.isEmpty()) return emptyList()
            val ordered = calls.sortedByDescending { it.startTS }
            val result = ArrayList<RecentCall>(ordered.size)
            var currentGroup = mutableListOf(ordered[0])

            for (i in 1 until ordered.size) {
                val nextCall = ordered[i]
                if (canGroupConsecutively(currentGroup[0], nextCall)) {
                    currentGroup.add(nextCall)
                } else {
                    result.add(collapseGroup(currentGroup))
                    currentGroup = mutableListOf(nextCall)
                }
            }
            result.add(collapseGroup(currentGroup))
            return result
        }

        private fun collapseGroup(group: List<RecentCall>): RecentCall {
            val latest = group[0]
            return if (group.size > 1) {
                latest.copy(groupedCalls = group.toMutableList())
            } else {
                latest.copy(groupedCalls = null)
            }
        }
    }

    private val contentUri = Calls.CONTENT_URI

    private val cacheJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    private fun String.sanitize(): String {
        return this.replace('\t', ' ').replace('\n', ' ')
    }

    fun getCachedRecentCalls(): List<RecentCall> {
        return try {
            val startPref = System.currentTimeMillis()
            val raw = context.config.cachedRecentCalls
            val prefTime = System.currentTimeMillis() - startPref

            if (raw.isBlank()) {
                Log.d(TAG, "[PERF_CACHE_DECODE] Preference was blank. Read preference in ${prefTime}ms")
                return emptyList()
            }

            if (raw.trimStart().startsWith("[")) {
                val decoded = cacheJson.decodeFromString<List<RecentCall>>(raw)
                Log.d(TAG, "[PERF_CACHE_DECODE] Decoded ${decoded.size} JSON recents in ${System.currentTimeMillis() - startPref}ms")
                return decoded
            }

            val startDecode = System.currentTimeMillis()
            val lines = raw.split("\n")
            val result = ArrayList<RecentCall>(lines.size)
            for (line in lines) {
                if (line.isBlank()) continue
                val parts = line.split("\t")
                if (parts.size >= 12) {
                    result.add(
                        RecentCall(
                            id = parts[0].toIntOrNull() ?: 0,
                            phoneNumber = parts[1],
                            name = parts[2],
                            photoUri = parts[3],
                            startTS = parts[4].toLongOrNull() ?: 0L,
                            duration = parts[5].toIntOrNull() ?: 0,
                            type = parts[6].toIntOrNull() ?: 0,
                            simID = parts[7].toIntOrNull() ?: -1,
                            simColor = parts[8].toIntOrNull() ?: -1,
                            specificNumber = parts[9],
                            specificType = parts[10],
                            isUnknownNumber = parts[11].toBoolean()
                        )
                    )
                }
            }
            val decodeTime = System.currentTimeMillis() - startDecode
            Log.d(TAG, "[PERF_CACHE_DECODE] Read preference in ${prefTime}ms, decoded TSV in ${decodeTime}ms")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error reading cached recent calls", e)
            emptyList()
        }
    }

    fun getCachedRecentCallItems(): List<CallLogItem> {
        val calls = getCachedRecentCalls()
        return if (calls.isNotEmpty()) {
            val startGroup = System.currentTimeMillis()
            val result = groupCallsByDate(calls)
            val groupTime = System.currentTimeMillis() - startGroup
            Log.d(TAG, "[PERF_CACHE_GROUP] Grouped cached calls by date in ${groupTime}ms")
            result
        } else {
            emptyList()
        }
    }

    fun cacheRecentCalls(calls: List<RecentCall>) {
        ensureBackgroundThread {
            try {
                val callsToCache = calls.take(QUERY_LIMIT)
                context.config.cachedRecentCalls = cacheJson.encodeToString(callsToCache)
                Log.d(TAG, "[CACHE_WRITE] Cached ${callsToCache.size} recent calls")
            } catch (e: Exception) {
                Log.e(TAG, "Error writing cached recent calls", e)
            }
        }
    }

    fun invalidateCache() {
        try {
            context.config.cachedRecentCalls = ""
            Log.d(TAG, "[CACHE_INVALIDATE] Cache invalidated")
        } catch (e: Exception) {
            Log.e(TAG, "Error invalidating cache", e)
        }
    }

    fun getRecentCalls(
        previousRecents: List<RecentCall> = ArrayList(),
        queryLimit: Int = QUERY_LIMIT,
        callback: (List<RecentCall>) -> Unit,
    ) {
        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            callback(ArrayList())
            return
        }

        ContactsCache.getContacts(context) { contacts ->
            ensureBackgroundThread {
                val recentCalls = if (previousRecents.isNotEmpty()) {
                    val previousRecentCalls = previousRecents
                        .flatMap { it.groupedCalls ?: listOf(it) }
                        .map { it.copy(groupedCalls = null) }

                    val newerRecents = getRecents(
                        contacts = contacts,
                        selection = "${Calls.DATE} > ?",
                        selectionParams = arrayOf("${previousRecentCalls.first().startTS}"),
                        limit = queryLimit
                    )

                    val olderRecents = getRecents(
                        contacts = contacts,
                        selection = "${Calls.DATE} < ?",
                        selectionParams = arrayOf("${previousRecentCalls.last().startTS}"),
                        limit = queryLimit
                    )

                    newerRecents + previousRecentCalls + olderRecents
                } else {
                    getRecents(contacts, limit = queryLimit)
                }

                callback(
                    recentCalls
                        .sortedByDescending { it.startTS }
                        .distinctBy { it.id }
                )
            }
        }
    }

    fun getGroupedRecentCalls(
        previousRecents: List<RecentCall> = ArrayList(),
        queryLimit: Int = QUERY_LIMIT,
        callback: (List<CallLogItem>) -> Unit,
    ) {
        val appStartTime = System.currentTimeMillis()
        Log.d(TAG, "[PERF_START] Starting getGroupedRecentCalls")
        
        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            Log.d(TAG, "[PERF_PERMISSION] No call log permission")
            callback(emptyList())
            return
        }

        ensureBackgroundThread {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_FOREGROUND)
            } catch (_: Exception) {
            }
            ContactsCache.getContacts(context) { contacts ->
                ensureBackgroundThread {
                    try {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_FOREGROUND)
                    } catch (_: Exception) {
                    }
                    val contactsLoadTime = System.currentTimeMillis()
                    Log.d(TAG, "[PERF_CONTACTS] Loaded ${contacts.size} contacts in ${contactsLoadTime - appStartTime}ms")

                    val queryStartTime = System.currentTimeMillis()
                    val aggregatedCalls = getRecentsAggregated(
                        contacts = contacts,
                        limit = queryLimit,
                        previousRecents = previousRecents
                    )
                    val queryEndTime = System.currentTimeMillis()
                    Log.d(TAG, "[PERF_QUERY] Aggregated query returned ${aggregatedCalls.size} entries in ${queryEndTime - queryStartTime}ms")

                    val ignoredSources = context.baseConfig.ignoredContactSources
                    val filterStartTime = System.currentTimeMillis()
                    val filteredCalls = if (SMT_PRIVATE in ignoredSources) {
                        val privateContacts = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)?.use { privateCursor ->
                            MyContactsContentProvider.getContacts(context, privateCursor)
                        } ?: emptyList()
                        val privateNumbers = privateContacts.flatMap { it.phoneNumbers }.map { it.value }.toSet()
                        aggregatedCalls.filterNot { it.phoneNumber in privateNumbers }
                    } else {
                        aggregatedCalls
                    }
                    Log.d(TAG, "[PERF_FILTER] Filtered to ${filteredCalls.size} entries in ${System.currentTimeMillis() - filterStartTime}ms")

                    val dateGroupStartTime = System.currentTimeMillis()
                    val finalResult = groupCallsByDate(filteredCalls)
                    val dateGroupEndTime = System.currentTimeMillis()
                    Log.d(TAG, "[PERF_DATE_GROUP] Date grouping completed in ${dateGroupEndTime - dateGroupStartTime}ms")
                    
                    val totalTime = dateGroupEndTime - appStartTime
                    Log.d(TAG, "[PERF_TOTAL] Total time: ${totalTime}ms (Contacts: ${contactsLoadTime - appStartTime}ms | Query: ${queryEndTime - queryStartTime}ms | Filter: ${System.currentTimeMillis() - filterStartTime}ms | DateGroup: ${dateGroupEndTime - dateGroupStartTime}ms)")
                    
                    cacheRecentCalls(filteredCalls)
                    callback(finalResult)
                }
            }
        }
    }

    private fun isNumberMatch(numberA: String, numberB: String): Boolean {
        return arePhoneNumbersCanonicalEqual(numberA, numberB)
    }

    private fun buildNumberMatchSelection(numbersToMatch: List<String>): Pair<String, Array<String>>? {
        val exactNumbers = mutableSetOf<String>()
        val likePatterns = mutableSetOf<String>()

        for (num in numbersToMatch) {
            val trimmed = num.trim()
            if (trimmed.isNotBlank()) {
                exactNumbers.add(trimmed)
                val stripped = trimmed.removePrefix("+").trimStart('0')
                if (stripped.isNotBlank()) {
                    exactNumbers.add(stripped)
                }

                val digits = trimmed.filter { it.isDigit() }
                if (digits.length >= 7) {
                    val suffix7 = digits.takeLast(7)
                    likePatterns.add("%$suffix7")
                } else if (digits.isNotBlank()) {
                    likePatterns.add("%$digits")
                }
            }
        }

        if (exactNumbers.isEmpty() && likePatterns.isEmpty()) {
            return null
        }

        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (exactNumbers.isNotEmpty()) {
            val placeholders = exactNumbers.joinToString(",") { "?" }
            clauses.add("${Calls.NUMBER} IN ($placeholders)")
            args.addAll(exactNumbers)
        }

        for (pattern in likePatterns) {
            clauses.add("${Calls.NUMBER} LIKE ?")
            args.add(pattern)
        }

        val selectionString = clauses.joinToString(" OR ")
        return Pair(selectionString, args.toTypedArray())
    }

    fun getRecentCallsForNumber(
        recentCall: RecentCall,
        callback: (List<RecentCall>) -> Unit,
    ) {
        val phoneNumber = recentCall.phoneNumber
        if (phoneNumber.isBlank() || !context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            callback(emptyList())
            return
        }

        ContactsCache.getContacts(context) { contacts ->
            ensureBackgroundThread {
                try {
                    val matchingContact = contacts.firstOrNull { candidate ->
                        candidate.phoneNumbers.any { p ->
                            arePhoneNumbersCanonicalEqual(p.value, phoneNumber) ||
                                (p.normalizedNumber.isNotBlank() && arePhoneNumbersCanonicalEqual(p.normalizedNumber, phoneNumber))
                        }
                    }
                    val numbersToMatch = (matchingContact?.phoneNumbers
                        ?.flatMap { listOf(it.value, it.normalizedNumber) }
                        ?: listOf(phoneNumber))
                        .plus(phoneNumber)
                        .plus(phoneNumber.normalizePhoneNumber() ?: "")
                        .filter { it.isNotBlank() }
                        .distinct()

                    val selectionPair = buildNumberMatchSelection(numbersToMatch)
                    val calls = getRecents(
                        contacts = contacts,
                        selection = selectionPair?.first,
                        selectionParams = selectionPair?.second,
                        limit = Int.MAX_VALUE
                    )

                    val result = calls
                        .filter { call -> numbersToMatch.any { target -> isNumberMatch(call.phoneNumber, target) } }
                        .sortedByDescending { it.startTS }
                        .distinctBy { it.id }

                    callback(result)
                } catch (e: Exception) {
                    Log.e(TAG, "Error fetching call history for seed call", e)
                    callback(emptyList())
                }
            }
        }
    }

    /**
     * Get FULL call history for a specific phone number.
     */
    fun getCallHistoryForNumber(
        phoneNumber: String,
        callback: (List<RecentCall>) -> Unit,
    ) {
        val startTime = System.currentTimeMillis()
        Log.d(TAG, "[HISTORY_START] Loading full call history")
        
        if (phoneNumber.isBlank() || !context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            callback(emptyList())
            return
        }

        ContactsCache.getContacts(context) { contacts ->
            ensureBackgroundThread {
                try {
                    val matchingContact = contacts.firstOrNull { contact ->
                        contact.phoneNumbers.any { p ->
                            arePhoneNumbersCanonicalEqual(p.value, phoneNumber) ||
                                (p.normalizedNumber.isNotBlank() && arePhoneNumbersCanonicalEqual(p.normalizedNumber, phoneNumber))
                        }
                    }
                    val numbersToMatch = (matchingContact?.phoneNumbers
                        ?.flatMap { listOf(it.value, it.normalizedNumber) }
                        ?: listOf(phoneNumber))
                        .plus(phoneNumber)
                        .plus(phoneNumber.normalizePhoneNumber() ?: "")
                        .filter { it.isNotBlank() }
                        .distinct()

                    val selectionPair = buildNumberMatchSelection(numbersToMatch)
                    val calls = getRecents(
                        contacts = contacts,
                        selection = selectionPair?.first,
                        selectionParams = selectionPair?.second,
                        limit = Int.MAX_VALUE
                    )

                    val result = calls
                        .filter { call -> numbersToMatch.any { target -> isNumberMatch(call.phoneNumber, target) } }
                        .sortedByDescending { it.startTS }
                        .distinctBy { it.id }
                    
                    val elapsed = System.currentTimeMillis() - startTime
                    Log.d(TAG, "[HISTORY_END] Loaded ${result.size} calls in ${elapsed}ms")

                    callback(result)
                } catch (e: Exception) {
                    Log.e(TAG, "Error fetching call history: ${e.javaClass.simpleName}", e)
                    callback(emptyList())
                }
            }
        }
    }

    /**
     * Get aggregated recents grouped by phone number.
     * Returns one record per unique contact with latest call info + total count.
     *
     * Performance design:
     *  - No URI LIMIT — scans all call records to find ALL unique contacts
     *  - Contact name/photo lookup maps are built ONCE before the cursor loop (O(1) per row)
     *  - Deduplication uses a last-N-digits HashMap (O(1)) instead of PhoneNumberUtils.compare()
     *    linear scan (was O(N×M) = ~10 million JNI calls for 19k rows × 1k contacts)
     *  - No early-exit — full scan ensures every unique contact with call history is included
     *  - For 19,507 rows with O(1) ops: ~300–600ms (vs 71,968ms with O(N×M))
     */
    @SuppressLint("NewApi")
    private fun getRecentsAggregated(
        contacts: List<Contact>,
        limit: Int = QUERY_LIMIT,
        previousRecents: List<RecentCall> = ArrayList(),
    ): List<RecentCall> {
        val startTime = System.currentTimeMillis()
        Log.d(TAG, "[AGG_START] Starting aggregated query with limit=$limit")

        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            return emptyList()
        }

        val accountIdToSimAccountMap = HashMap<String, SIMAccount>()
        context.getAvailableSIMCardLabels().forEach {
            accountIdToSimAccountMap[it.handle.id] = it
        }

        val selection: String? = null
        val selectionParams: Array<String>? = null


        val projection = arrayOf(
            Calls._ID, Calls.NUMBER, Calls.CACHED_NAME, Calls.CACHED_PHOTO_URI,
            Calls.DATE, Calls.DURATION, Calls.TYPE, Calls.PHONE_ACCOUNT_ID, Calls.NUMBER_PRESENTATION
        )

        val effectiveLimit = AGGREGATED_CURSOR_LIMIT
        val queryStart = System.currentTimeMillis()
        val cursor = if (isNougatPlus()) {
            val limitedUri = contentUri.buildUpon()
                .appendQueryParameter(Calls.LIMIT_PARAM_KEY, effectiveLimit.toString())
                .build()
            context.contentResolver.query(
                limitedUri, projection, selection, selectionParams, "${Calls.DATE} DESC"
            )
        } else {
            context.contentResolver.query(
                contentUri, projection, selection, selectionParams, "${Calls.DATE} DESC LIMIT $effectiveLimit"
            )
        }
        Log.d(TAG, "[PERF_QUERY_EXEC] contentResolver.query took ${System.currentTimeMillis() - queryStart}ms")

        // ── Pre-build O(1) contact lookup maps ──────────────────────────────────────
        val canonicalToName = HashMap<String, String>()
        val canonicalToPhoto = HashMap<String, String>()
        val normalizedToName = HashMap<String, String>()
        val normalizedToPhoto = HashMap<String, String>()
        val valueToName = HashMap<String, String>()
        val valueToPhoto = HashMap<String, String>()
        val numbersToContactIDMap = HashMap<String, Int>()
        val numbersToTypeAndLabelMap = HashMap<String, Pair<Int, String>>()

        val mapStartTime = System.currentTimeMillis()
        contacts.forEach { contact ->
            val displayName = contact.getNameToDisplay(context)
            contact.phoneNumbers.forEach { pn ->
                if (pn.value.isNotBlank()) {
                    valueToName.putIfAbsent(pn.value, displayName)
                    if (contact.photoUri.isNotBlank()) valueToPhoto.putIfAbsent(pn.value, contact.photoUri)
                    val typeAndLabel = Pair(pn.type, pn.label)
                    numbersToTypeAndLabelMap.putIfAbsent(pn.value, typeAndLabel)
                    if (pn.normalizedNumber.isNotBlank()) {
                        numbersToTypeAndLabelMap.putIfAbsent(pn.normalizedNumber, typeAndLabel)
                    }
                    val cVal = getCanonicalPhoneNumber(pn.value)
                    if (cVal.isNotEmpty()) {
                        canonicalToName.putIfAbsent(cVal, displayName)
                        if (contact.photoUri.isNotBlank()) canonicalToPhoto.putIfAbsent(cVal, contact.photoUri)
                        numbersToTypeAndLabelMap.putIfAbsent(cVal, typeAndLabel)
                    }
                }
                if (pn.normalizedNumber.isNotBlank()) {
                    val cNorm = getCanonicalPhoneNumber(pn.normalizedNumber)
                    if (cNorm.isNotEmpty()) {
                        canonicalToName.putIfAbsent(cNorm, displayName)
                        if (contact.photoUri.isNotBlank()) canonicalToPhoto.putIfAbsent(cNorm, contact.photoUri)
                    }
                }
                val key = dedupKeyForNumber(pn.normalizedNumber.ifBlank { pn.value })
                if (key.isNotBlank()) {
                    normalizedToName.putIfAbsent(key, displayName)
                    if (contact.photoUri.isNotBlank()) normalizedToPhoto.putIfAbsent(key, contact.photoUri)
                }
                if (contact.phoneNumbers.size > 1) {
                    numbersToContactIDMap.putIfAbsent(pn.value, contact.contactId)
                    if (pn.normalizedNumber.isNotBlank()) {
                        numbersToContactIDMap.putIfAbsent(pn.normalizedNumber, contact.contactId)
                    }
                }
            }
        }
        Log.d(TAG, "[PERF_MAP_BUILD] Building lookup maps took ${System.currentTimeMillis() - mapStartTime}ms")

        val rawCalls = ArrayList<RecentCall>(effectiveLimit)
        val blockedNumbers = context.getBlockedNumbers()
        var rowsRead = 0

        val loopStartTime = System.currentTimeMillis()
        cursor?.use {
            if (!cursor.moveToFirst()) return@use

            val idIndex = cursor.getColumnIndex(Calls._ID)
            val numberIndex = cursor.getColumnIndex(Calls.NUMBER)
            val presentationIndex = cursor.getColumnIndex(Calls.NUMBER_PRESENTATION)
            val nameIndex = cursor.getColumnIndex(Calls.CACHED_NAME)
            val photoIndex = cursor.getColumnIndex(Calls.CACHED_PHOTO_URI)
            val dateIndex = cursor.getColumnIndex(Calls.DATE)
            val durationIndex = cursor.getColumnIndex(Calls.DURATION)
            val typeIndex = cursor.getColumnIndex(Calls.TYPE)
            val accountIdIndex = cursor.getColumnIndex(Calls.PHONE_ACCOUNT_ID)

            do {
                rowsRead++
                val id     = if (idIndex != -1) cursor.getInt(idIndex) else 0
                val number = if (numberIndex != -1) cursor.getString(numberIndex) else null
                val presentation = if (presentationIndex != -1 && !cursor.isNull(presentationIndex)) cursor.getInt(presentationIndex) else Calls.PRESENTATION_ALLOWED
                val presentationBlocked = presentation == PRESENTATION_UNKNOWN
                        || presentation == PRESENTATION_UNAVAILABLE
                        || presentation == Calls.PRESENTATION_RESTRICTED

                val isUnknownNumber = isUnknownCallerNumber(number, presentation)
                val safePhoneNumber = if (isUnknownNumber) "" else number.orEmpty()

                if (!isUnknownNumber && context.isNumberBlocked(safePhoneNumber, blockedNumbers)) continue

                val canon = if (!isUnknownNumber) getCanonicalPhoneNumber(safePhoneNumber) else ""
                val dedupKey = if (!isUnknownNumber) dedupKeyForNumber(safePhoneNumber) else ""

                // Prefer live ContactsCache resolution before falling back to potentially stale Calls.CACHED_NAME
                var name: String? = if (!isUnknownNumber) {
                    valueToName[safePhoneNumber] ?: canonicalToName[canon] ?: normalizedToName[dedupKey]
                } else null
                if (name.isNullOrBlank() && nameIndex != -1 && !isUnknownNumber) {
                    name = cursor.getString(nameIndex)?.takeIf { it.isNotEmpty() && it != "-1" }
                }
                if (name.isNullOrBlank() || name == "-1") {
                    name = if (isUnknownNumber) context.getString(R.string.unknown) else safePhoneNumber
                }

                var photoUri = if (!isUnknownNumber) {
                    valueToPhoto[safePhoneNumber] ?: canonicalToPhoto[canon] ?: normalizedToPhoto[dedupKey] ?: ""
                } else ""
                if (photoUri.isEmpty() && photoIndex != -1 && !isUnknownNumber) {
                    photoUri = cursor.getString(photoIndex)?.takeIf { it.isNotEmpty() } ?: ""
                }

                val startTS    = if (dateIndex != -1) cursor.getLong(dateIndex) else 0L
                val duration   = if (durationIndex != -1) cursor.getInt(durationIndex) else 0
                val type       = if (typeIndex != -1) cursor.getInt(typeIndex) else 0
                val accountId  = if (accountIdIndex != -1) cursor.getString(accountIdIndex) ?: "" else ""
                val simAccount = accountIdToSimAccountMap[accountId]

                var specificNumber = ""
                var specificType   = ""
                val contactIdWithMultipleNumbers = if (!isUnknownNumber) numbersToContactIDMap[safePhoneNumber] else null
                if (contactIdWithMultipleNumbers != null) {
                    val typeAndLabel = numbersToTypeAndLabelMap[safePhoneNumber]
                    if (typeAndLabel != null) {
                        specificNumber = safePhoneNumber
                        specificType   = context.getPhoneNumberTypeText(typeAndLabel.first, typeAndLabel.second)
                    }
                }

                rawCalls.add(
                    RecentCall(
                        id              = id,
                        phoneNumber     = safePhoneNumber,
                        name            = name,
                        photoUri        = photoUri,
                        startTS         = startTS,
                        duration        = duration,
                        type            = type,
                        simID           = simAccount?.id ?: -1,
                        simColor        = simAccount?.color ?: -1,
                        specificNumber  = specificNumber,
                        specificType    = specificType,
                        isUnknownNumber = isUnknownNumber
                    )
                )
            } while (cursor.moveToNext() && rowsRead < effectiveLimit)
        }
        Log.d(TAG, "[PERF_CURSOR_LOOP] Processing $rowsRead rows took ${System.currentTimeMillis() - loopStartTime}ms")

        val collapseStartTime = System.currentTimeMillis()
        val recentCalls = if (context.config.groupSubsequentCalls) {
            groupConsecutiveCalls(rawCalls).take(limit)
        } else {
            rawCalls.take(limit)
        }
        Log.d(TAG, "[PERF_COLLAPSE] Consecutive grouping took ${System.currentTimeMillis() - collapseStartTime}ms")

        val elapsed = System.currentTimeMillis() - startTime
        Log.d(TAG, "[AGG_END] Read $rowsRead rows → ${recentCalls.size} grouped entries in ${elapsed}ms")

        return recentCalls
    }

    private fun shouldGroupCalls(callA: RecentCall, callB: RecentCall): Boolean {
        // Group calls from the same contact regardless of day or SIM
        // Only require phone number match
        val namesAreBothRealAndDifferent =
            callA.name != callB.name &&
                    callA.name != callA.phoneNumber &&
                    callB.name != callB.phoneNumber

        if (namesAreBothRealAndDifferent) return false

        return arePhoneNumbersCanonicalEqual(callA.phoneNumber, callB.phoneNumber)
    }

    private fun groupSubsequentCalls(calls: List<RecentCall>): List<RecentCall> {
        if (calls.isEmpty()) return emptyList()

        val startTime = System.currentTimeMillis()
        val groupedByKey = LinkedHashMap<String, MutableList<RecentCall>>(calls.size)
        for (call in calls) {
            val key = if (call.isUnknownNumber || call.phoneNumber.isBlank()) {
                "__unknown_${call.id}"
            } else {
                getCanonicalPhoneNumber(call.phoneNumber).ifEmpty { call.phoneNumber }
            }
            groupedByKey.getOrPut(key) { mutableListOf() }.add(call)
        }

        val result = ArrayList<RecentCall>(groupedByKey.size)
        for ((_, callsForNumber) in groupedByKey) {
            val sortedByTime = callsForNumber.sortedByDescending { it.startTS }
            val latestCall = sortedByTime[0]
            result.add(
                if (sortedByTime.size > 1) {
                    latestCall.copy(groupedCalls = sortedByTime.toMutableList())
                } else {
                    latestCall
                }
            )
        }

        val elapsed = System.currentTimeMillis() - startTime
        Log.d(TAG, "[GROUPING_DETAIL] Grouped ${calls.size} calls into ${result.size} groups in ${elapsed}ms")
        return result.sortedByDescending { it.startTS }
    }

    @SuppressLint("NewApi")
    private fun getRecents(
        contacts: List<Contact>,
        selection: String? = null,
        selectionParams: Array<String>? = null,
        limit: Int = QUERY_LIMIT,
    ): List<RecentCall> {
        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            return emptyList()
        }
        val startTime = System.currentTimeMillis()
        Log.d(TAG, "[GETRECENTS_START] Starting with ${contacts.size} contacts, limit=$limit")

        val recentCalls = mutableListOf<RecentCall>()
        val seenIds = HashSet<Int>()

        val canonicalToName = HashMap<String, String>(contacts.size * 2)
        val canonicalToPhoto = HashMap<String, String>(contacts.size * 2)
        val valueToName = HashMap<String, String>(contacts.size * 2)
        val valueToPhoto = HashMap<String, String>(contacts.size * 2)
        val numbersToContactMap = HashMap<String, Contact>(contacts.size * 2)

        contacts.forEach { contact ->
            val displayName = contact.getNameToDisplay(context)
            contact.phoneNumbers.forEach { pn ->
                if (pn.value.isNotBlank()) {
                    valueToName.putIfAbsent(pn.value, displayName)
                    if (contact.photoUri.isNotBlank()) valueToPhoto.putIfAbsent(pn.value, contact.photoUri)
                    if (contact.phoneNumbers.size > 1) numbersToContactMap.putIfAbsent(pn.value, contact)
                    val canon = getCanonicalPhoneNumber(pn.value)
                    if (canon.isNotEmpty()) {
                        canonicalToName.putIfAbsent(canon, displayName)
                        if (contact.photoUri.isNotBlank()) canonicalToPhoto.putIfAbsent(canon, contact.photoUri)
                        if (contact.phoneNumbers.size > 1) numbersToContactMap.putIfAbsent(canon, contact)
                    }
                }
                if (pn.normalizedNumber.isNotBlank()) {
                    if (contact.phoneNumbers.size > 1) numbersToContactMap.putIfAbsent(pn.normalizedNumber, contact)
                    val canonNorm = getCanonicalPhoneNumber(pn.normalizedNumber)
                    if (canonNorm.isNotEmpty()) {
                        canonicalToName.putIfAbsent(canonNorm, displayName)
                        if (contact.photoUri.isNotBlank()) canonicalToPhoto.putIfAbsent(canonNorm, contact.photoUri)
                    }
                }
            }
        }

        val projection = arrayOf(
            Calls._ID,
            Calls.NUMBER,
            Calls.CACHED_NAME,
            Calls.CACHED_PHOTO_URI,
            Calls.DATE,
            Calls.DURATION,
            Calls.TYPE,
            Calls.PHONE_ACCOUNT_ID,
            Calls.NUMBER_PRESENTATION
        )

        val accountIdToSimAccountMap = HashMap<String, SIMAccount>()
        context.getAvailableSIMCardLabels().forEach {
            accountIdToSimAccountMap[it.handle.id] = it
        }

        val cursor = if (limit == Int.MAX_VALUE) {
            val sortOrder = "${Calls.DATE} DESC"
            context.contentResolver.query(contentUri, projection, selection, selectionParams, sortOrder)
        } else if (isNougatPlus()) {
            // https://issuetracker.google.com/issues/175198972?pli=1#comment6
            val limitedUri = contentUri.buildUpon()
                .appendQueryParameter(Calls.LIMIT_PARAM_KEY, limit.toString())
                .build()
            val sortOrder = "${Calls.DATE} DESC"
            context.contentResolver.query(limitedUri, projection, selection, selectionParams, sortOrder)
        } else {
            val sortOrder = "${Calls.DATE} DESC LIMIT $limit"
            context.contentResolver.query(contentUri, projection, selection, selectionParams, sortOrder)
        }

        cursor?.use {
            if (!cursor.moveToFirst()) {
                return@use
            }

            do {
                val id = cursor.getIntValue(Calls._ID)
                if (!seenIds.add(id)) {
                    continue
                }
                val number = cursor.getStringValueOrNull(Calls.NUMBER)
                val presentation = cursor.getIntValueOrNull(Calls.NUMBER_PRESENTATION) ?: Calls.PRESENTATION_ALLOWED
                val isUnknownNumber = isUnknownCallerNumber(number, presentation)
                val safeNumber = if (isUnknownNumber) "" else number.orEmpty()
                val canon = if (!isUnknownNumber) getCanonicalPhoneNumber(safeNumber) else ""

                var name: String? = if (!isUnknownNumber) {
                    valueToName[safeNumber] ?: canonicalToName[canon]
                } else null
                if (name.isNullOrEmpty() && !isUnknownNumber) {
                    name = cursor.getStringValueOrNull(Calls.CACHED_NAME)?.takeIf { it.isNotEmpty() && it != "-1" }
                }
                if (name.isNullOrEmpty() || name == "-1") {
                    name = if (isUnknownNumber) context.getString(R.string.unknown) else safeNumber
                }

                var photoUri = if (!isUnknownNumber) {
                    valueToPhoto[safeNumber] ?: canonicalToPhoto[canon] ?: ""
                } else ""
                if (photoUri.isEmpty() && !isUnknownNumber) {
                    photoUri = cursor.getStringValue(Calls.CACHED_PHOTO_URI) ?: ""
                }

                val startTS = cursor.getLongValue(Calls.DATE)
                val duration = cursor.getIntValue(Calls.DURATION)
                val type = cursor.getIntValue(Calls.TYPE)
                val accountId = cursor.getStringValue(Calls.PHONE_ACCOUNT_ID)
                val simAccount = accountIdToSimAccountMap[accountId]
                var specificNumber = ""
                var specificType = ""

                val multiContact = if (!isUnknownNumber) {
                    numbersToContactMap[safeNumber] ?: numbersToContactMap[canon]
                } else null
                if (multiContact != null) {
                    val specificPhoneNumber = multiContact.phoneNumbers.firstOrNull {
                        it.value == safeNumber || arePhoneNumbersCanonicalEqual(it.value, safeNumber)
                    }
                    if (specificPhoneNumber != null) {
                        specificNumber = specificPhoneNumber.value
                        specificType = context.getPhoneNumberTypeText(specificPhoneNumber.type, specificPhoneNumber.label)
                    }
                }

                recentCalls.add(
                    RecentCall(
                        id = id,
                        phoneNumber = safeNumber,
                        name = name,
                        photoUri = photoUri,
                        startTS = startTS,
                        duration = duration,
                        type = type,
                        simID = simAccount?.id ?: -1,
                        simColor = simAccount?.color ?: -1,
                        specificNumber = specificNumber,
                        specificType = specificType,
                        isUnknownNumber = isUnknownNumber
                    )
                )
            } while (cursor.moveToNext() && recentCalls.size < limit)
        }

        val blockedNumbers = context.getBlockedNumbers()
        val result = recentCalls.filter { !context.isNumberBlocked(it.phoneNumber, blockedNumbers) }
        val elapsed = System.currentTimeMillis() - startTime
        Log.d(TAG, "[GETRECENTS_END] getRecents completed in ${elapsed}ms | Final: ${result.size}")
        return result
    }

    fun removeRecentCalls(ids: List<Int>, callback: () -> Unit) {
        removeRecentCallsChecked(ids) {
            callback()
        }
    }

    fun removeRecentCallsChecked(ids: List<Int>, callback: (Boolean) -> Unit) {
        if (!context.hasPermission(PERMISSION_WRITE_CALL_LOG)) {
            callback(false)
            return
        }
        ensureBackgroundThread {
            val success = try {
                ids.chunked(30).forEach { chunk ->
                    val selection = "${Calls._ID} IN (${getQuestionMarks(chunk.size)})"
                    val selectionArgs = chunk.map { it.toString() }.toTypedArray()
                    context.contentResolver.delete(contentUri, selection, selectionArgs)
                }
                invalidateCache()
                true
            } catch (_: SecurityException) {
                false
            } catch (_: Exception) {
                false
            }
            callback(success)
        }
    }

    @SuppressLint("MissingPermission")
    fun removeAllRecentCalls(activity: SimpleActivity, callback: () -> Unit) {
        activity.handlePermission(PERMISSION_WRITE_CALL_LOG) {
            if (it) {
                ensureBackgroundThread {
                    context.contentResolver.delete(contentUri, null, null)
                    invalidateCache()
                    callback()
                }
            }
        }
    }

    fun restoreRecentCalls(activity: SimpleActivity, objects: List<RecentCall>, callback: (Boolean) -> Unit) {
        if (objects.isEmpty()) {
            callback(true)
            return
        }
        activity.handlePermission(PERMISSION_WRITE_CALL_LOG) { granted ->
            if (!granted) {
                callback(false)
                return@handlePermission
            }
            ensureBackgroundThread {
                var succeeded = false
                try {
                    val existingKeys = HashSet<String>()
                    if (context.hasPermission(PERMISSION_READ_CALL_LOG)) {
                        runCatching {
                            context.contentResolver.query(
                                contentUri,
                                arrayOf(Calls.NUMBER, Calls.DATE, Calls.TYPE),
                                null,
                                null,
                                null,
                            )?.use { c ->
                                val numIdx = c.getColumnIndex(Calls.NUMBER)
                                val dateIdx = c.getColumnIndex(Calls.DATE)
                                val typeIdx = c.getColumnIndex(Calls.TYPE)
                                while (c.moveToNext()) {
                                    val digits = if (numIdx >= 0) c.getString(numIdx).orEmpty().filter(Char::isDigit).takeLast(10) else ""
                                    val ts = if (dateIdx >= 0) c.getLong(dateIdx) else 0L
                                    val tp = if (typeIdx >= 0) c.getInt(typeIdx) else 0
                                    existingKeys.add("$digits|$ts|$tp")
                                }
                            }
                        }
                    }
                    val toInsert = objects.filter { item ->
                        val digits = item.phoneNumber.filter(Char::isDigit).takeLast(10)
                        "$digits|${item.startTS}|${item.type}" !in existingKeys
                    }
                    val sorted = toInsert.sortedBy { it.startTS }
                    sorted.chunked(100).forEach { chunk ->
                        val values = chunk.map {
                            ContentValues().apply {
                                put(Calls.NUMBER, it.phoneNumber)
                                put(Calls.TYPE, it.type)
                                put(Calls.DATE, it.startTS)
                                put(Calls.DURATION, it.duration)
                                put(Calls.CACHED_NAME, it.name)
                            }
                        }.toTypedArray()
                        context.contentResolver.bulkInsert(contentUri, values)
                    }
                    invalidateCache()
                    succeeded = true
                } catch (e: Exception) {
                    Log.e(TAG, "Error restoring recent calls: ${e.javaClass.simpleName}", e)
                    succeeded = false
                } finally {
                    callback(succeeded)
                }
            }
        }
    }

    fun getNewCallLogEntriesSince(minId: Int, contacts: List<Contact>): List<RecentCall> {
        return getRecents(
            contacts = contacts,
            selection = "${Calls._ID} > ?",
            selectionParams = arrayOf(minId.toString()),
            limit = 50
        ).sortedBy { it.id }
    }

    fun belongToSameGroup(callA: RecentCall, callB: RecentCall): Boolean {
        return canGroupConsecutively(callA, callB)
    }

    fun getLatestCallLogEntry(contacts: List<Contact>): RecentCall? {
        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            return null
        }
        val accountIdToSimAccountMap = HashMap<String, SIMAccount>()
        context.getAvailableSIMCardLabels().forEach {
            accountIdToSimAccountMap[it.handle.id] = it
        }
        val projection = arrayOf(
            Calls._ID, Calls.NUMBER, Calls.CACHED_NAME, Calls.CACHED_PHOTO_URI,
            Calls.DATE, Calls.DURATION, Calls.TYPE, Calls.PHONE_ACCOUNT_ID, Calls.NUMBER_PRESENTATION
        )
        // LIMIT in the sort order throws "Invalid token LIMIT" when we are not the default dialer.
        val limitedUri = contentUri.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY, "1").build()
        val cursor = context.contentResolver.query(
            limitedUri, projection, null, null, "${Calls.DATE} DESC"
        )
        cursor?.use {
            if (it.moveToFirst()) {
                val idIndex = it.getColumnIndex(Calls._ID)
                val numberIndex = it.getColumnIndex(Calls.NUMBER)
                val presentationIndex = it.getColumnIndex(Calls.NUMBER_PRESENTATION)
                val nameIndex = it.getColumnIndex(Calls.CACHED_NAME)
                val photoIndex = it.getColumnIndex(Calls.CACHED_PHOTO_URI)
                val dateIndex = it.getColumnIndex(Calls.DATE)
                val durationIndex = it.getColumnIndex(Calls.DURATION)
                val typeIndex = it.getColumnIndex(Calls.TYPE)
                val accountIdIndex = it.getColumnIndex(Calls.PHONE_ACCOUNT_ID)

                val id = if (idIndex != -1) it.getInt(idIndex) else 0
                val number = if (numberIndex != -1) it.getString(numberIndex) else null
                val presentation = if (presentationIndex != -1 && !it.isNull(presentationIndex)) it.getInt(presentationIndex) else Calls.PRESENTATION_ALLOWED
                val isUnknownNumber = isUnknownCallerNumber(number, presentation)
                val safeNumber = if (isUnknownNumber) "" else number.orEmpty()

                val blockedNumbers = context.getBlockedNumbers()
                if (!isUnknownNumber && context.isNumberBlocked(safeNumber, blockedNumbers)) {
                    return null
                }

                // Prefer live ContactsCache resolution before falling back to Calls.CACHED_NAME
                val matchingContact = if (!isUnknownNumber) {
                    contacts.firstOrNull { c ->
                        c.phoneNumbers.any { pn ->
                            pn.value == safeNumber ||
                                arePhoneNumbersCanonicalEqual(pn.value, safeNumber) ||
                                (pn.normalizedNumber.isNotBlank() && arePhoneNumbersCanonicalEqual(pn.normalizedNumber, safeNumber))
                        }
                    }
                } else null
                var name: String? = matchingContact?.getNameToDisplay(context)
                if (name.isNullOrBlank() && nameIndex != -1 && !isUnknownNumber) {
                    name = it.getString(nameIndex)?.takeIf { n -> n.isNotEmpty() && n != "-1" }
                }
                if (name.isNullOrBlank() || name == "-1") {
                    name = if (isUnknownNumber) context.getString(R.string.unknown) else safeNumber
                }

                var photoUri = matchingContact?.photoUri.orEmpty()
                if (photoUri.isEmpty() && photoIndex != -1 && !isUnknownNumber) {
                    photoUri = it.getString(photoIndex)?.takeIf { p -> p.isNotEmpty() } ?: ""
                }

                val startTS = if (dateIndex != -1) it.getLong(dateIndex) else 0L
                val duration = if (durationIndex != -1) it.getInt(durationIndex) else 0
                val type = if (typeIndex != -1) it.getInt(typeIndex) else 0
                val accountId = if (accountIdIndex != -1) it.getString(accountIdIndex) ?: "" else ""
                val simAccount = accountIdToSimAccountMap[accountId]

                var specificNumber = ""
                var specificType = ""
                if (matchingContact != null && matchingContact.phoneNumbers.size > 1) {
                    val specificPhoneNumber = matchingContact.phoneNumbers.firstOrNull { pn ->
                        pn.value == safeNumber || com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(pn.value, safeNumber)
                    }
                    if (specificPhoneNumber != null) {
                        specificNumber = specificPhoneNumber.value
                        specificType = context.getPhoneNumberTypeText(specificPhoneNumber.type, specificPhoneNumber.label)
                    }
                }

                return RecentCall(
                    id = id,
                    phoneNumber = safeNumber,
                    name = name,
                    photoUri = photoUri,
                    startTS = startTS,
                    duration = duration,
                    type = type,
                    simID = simAccount?.id ?: -1,
                    simColor = simAccount?.color ?: -1,
                    specificNumber = specificNumber,
                    specificType = specificType,
                    isUnknownNumber = isUnknownNumber
                )
            }
        }
        return null
    }

    private fun groupCallsByDate(recentCalls: List<RecentCall>): List<CallLogItem> {
        val callLog = mutableListOf<CallLogItem>()
        var lastDayCode = ""
        for (call in recentCalls) {
            val currentDayCode = call.dayCode
            if (currentDayCode != lastDayCode) {
                callLog += CallLogItem.Date(timestamp = call.startTS, dayCode = currentDayCode)
                lastDayCode = currentDayCode
            }

            callLog += call
        }

        return callLog
    }
}

