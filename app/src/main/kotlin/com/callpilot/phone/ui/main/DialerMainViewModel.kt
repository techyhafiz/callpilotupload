package com.callpilot.phone.ui.main

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.CallLog.Calls
import android.telecom.Call
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.callpilot.phone.extensions.areMultipleSIMsAvailable
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getCanonicalPhoneNumber
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.RecentsHelper
import com.callpilot.phone.helpers.T9Matcher
import com.callpilot.phone.helpers.T9SuggestionMatch
import com.callpilot.phone.helpers.getFastCallContact
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.components.RelayTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.canUseFullScreenIntent
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.models.contacts.Contact
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class RecentFilter(val label: String, val badge: String? = null) {
    ALL("All"),
    AI_HANDLED("AI handled"),
    MISSED("Missed"),
    OUTGOING("Outgoing"),
    INCOMING("Incoming"),
    CONTACTS("Contacts"),
}

enum class AssistantMode(val label: String) {
    BUSY("Busy"),
    DRIVING("Driving"),
    SLEEPING("Sleeping"),
    EXAM("Exam"),
    LECTURE("Lecture"),
    OFF("Off"),
}

data class KeypadSuggestion(
    val contact: Contact,
    val displayName: String,
    val phoneNumber: String,
    val formattedNumber: String,
    val match: T9SuggestionMatch,
)

data class RecentCallUiItem(
    val recentCall: RecentCall,
    val displayTitle: String,
    val countSuffix: String,
    val typeLabel: String,
    val formattedTime: String,
    val durationSuffix: String,
    val isMissed: Boolean,
    val simBadgeLabel: String?,
    val isSavedContact: Boolean = false,
)

data class ContactUiItem(
    val contact: Contact,
    val displayName: String,
    val primaryNumber: String,
)

data class FavoriteUiItem(
    val contact: Contact,
    val displayName: String,
    val shortName: String,
)

data class OngoingCallSummary(
    val callerName: String,
    val statusText: String,
)

private data class IndexedPhone(
    val raw: String,
    val canonical: String,
    val digits: String,
    val formatted: String,
    val label: String,
)

private data class IndexedContact(
    val contact: Contact,
    val displayName: String,
    val lowerName: String,
    val primaryNumber: String,
    val phones: List<IndexedPhone>,
)

data class DialerMainUiState(
    val selectedTab: RelayTab = RelayTab.RECENT,
    val isDefaultDialer: Boolean = true,
    val defaultDialerBannerDismissed: Boolean = false,
    val hasCallLogPermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val hasCallPhonePermission: Boolean = false,
    val canUseFullScreenIntent: Boolean = true,
    val hasCallScreeningRole: Boolean = false,
    val hasMultipleSims: Boolean = false,
    val dialpadVibration: Boolean = true,
    val clickOpensDetails: Boolean = true,
    val searchQuery: String = "",
    val activeFilter: RecentFilter = RecentFilter.ALL,
    val isLoadingRecents: Boolean = true,
    val isLoadingContacts: Boolean = true,
    val recentCalls: List<RecentCall> = emptyList(),
    val filteredRecents: List<RecentCallUiItem> = emptyList(),
    val contacts: List<Contact> = emptyList(),
    val favorites: List<FavoriteUiItem> = emptyList(),
    val filteredContacts: List<ContactUiItem> = emptyList(),
    val dialedNumber: String = "",
    val formattedDialedNumber: String = "",
    val exactContactMatch: Contact? = null,
    val exactContactName: String = "",
    val exactContactPhotoUri: String? = null,
    val exactContactTypeLabel: String = "",
    val keypadSuggestions: List<KeypadSuggestion> = emptyList(),
    val ongoingCallSummary: OngoingCallSummary? = null,
    val assistantMode: AssistantMode = AssistantMode.BUSY,
    val activeModeExpiresAtMs: Long = 0L,
    val activeModeRevertTo: AssistantMode = AssistantMode.OFF,
    val scheduledModes: List<com.callpilot.phone.ai.ScheduledModeRule> = emptyList(),
    val blockUnknownNumbers: Boolean = false,
    val blockHiddenNumbers: Boolean = false,
    val block140Telemarketers: Boolean = false,
    val isKeypadSheetOpen: Boolean = false,
    val showHomeActionInbox: Boolean = true,
    val showHomeFavorites: Boolean = true,
    val showJarvisModeBar: Boolean = true,
)

class DialerMainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        DialerMainUiState(
            selectedTab = savedStateHandle.get<String>(KEY_SELECTED_TAB)
                ?.let { runCatching { RelayTab.valueOf(it) }.getOrNull() }
                ?: RelayTab.RECENT,
            searchQuery = savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty(),
            activeFilter = savedStateHandle.get<String>(KEY_ACTIVE_FILTER)
                ?.let { runCatching { RecentFilter.valueOf(it) }.getOrNull() }
                ?: RecentFilter.ALL,
            dialedNumber = savedStateHandle.get<String>(KEY_DIALED_NUMBER).orEmpty(),
        )
    )
    val uiState: StateFlow<DialerMainUiState> = _uiState.asStateFlow()

    private val recentsHelper = RecentsHelper(application)
    @Volatile
    private var regionIso: String = Locale.getDefault().country.ifBlank { "US" }.uppercase(Locale.US)

    @Volatile
    private var indexedContacts: List<IndexedContact> = emptyList()

    @Volatile
    private var canonicalContactMap: Map<String, Pair<IndexedContact, IndexedPhone>> = emptyMap()

    @Volatile
    private var lastRefreshElapsedMs: Long = 0L

    private val jobLock = Any()
    private var keypadMatchJob: Job? = null
    private var filterJob: Job? = null

    init {
        val savedMode = com.callpilot.phone.ai.ModeScheduleManager.resolveAndSyncCurrentMode(
            context = application,
            scheduleAlarms = false,
        )
        val schedState = com.callpilot.phone.ai.ModeScheduleManager.state.value
        val initialDialed = _uiState.value.dialedNumber
        _uiState.update {
            it.copy(
                assistantMode = savedMode,
                activeModeExpiresAtMs = schedState.activeExpiresAtMs,
                activeModeRevertTo = schedState.activeRevertTo,
                scheduledModes = schedState.scheduledModes,
            )
        }
        if (initialDialed.isNotEmpty()) {
            updateDialedNumberFast(initialDialed)
        }
        viewModelScope.launch {
            CallManager.callTrigger.collect {
                refreshOngoingCallSummary()
            }
        }
        loadCachedRecents()
    }

    fun selectTab(tab: RelayTab) {
        savedStateHandle[KEY_SELECTED_TAB] = tab.name
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun openKeypadSheet() {
        _uiState.update { it.copy(isKeypadSheetOpen = true) }
    }

    fun closeKeypadSheet() {
        _uiState.update { it.copy(isKeypadSheetOpen = false) }
    }

    fun setDialedNumber(number: String) {
        val clean = number.filter { it.isDigit() || it in "+#*,;" }.take(MAX_DIALED_LENGTH)
        updateDialedNumberFast(clean)
    }

    fun appendDialChar(char: Char) {
        val current = _uiState.value.dialedNumber
        if (current.length >= MAX_DIALED_LENGTH) return
        updateDialedNumberFast(current + char)
    }

    fun deleteLastDialChar() {
        val current = _uiState.value.dialedNumber
        if (current.isEmpty()) return
        updateDialedNumberFast(current.dropLast(1))
    }

    fun clearDialedNumber() {
        updateDialedNumberFast("")
    }

    fun updateSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        _uiState.update { it.copy(searchQuery = query) }
        scheduleRecomputeFilteredLists()
    }

    fun selectFilter(filter: RecentFilter) {
        savedStateHandle[KEY_ACTIVE_FILTER] = filter.name
        _uiState.update { it.copy(activeFilter = filter) }
        scheduleRecomputeFilteredLists()
    }

    fun dismissDefaultDialerBanner() {
        getApplication<Application>().config.defaultDialerPromptDismissed = true
        _uiState.update { it.copy(defaultDialerBannerDismissed = true) }
    }

    fun setAssistantMode(mode: AssistantMode) {
        val app = getApplication<Application>()
        val st = com.callpilot.phone.ai.ModeScheduleManager.activateMode(app, mode)
        _uiState.update {
            it.copy(
                assistantMode = st.activeMode,
                activeModeExpiresAtMs = st.activeExpiresAtMs,
                activeModeRevertTo = st.activeRevertTo,
                scheduledModes = st.scheduledModes,
            )
        }
    }

    fun setAssistantModeTimer(
        mode: AssistantMode,
        durationMinutes: Int?,
        revertTo: AssistantMode = AssistantMode.OFF,
    ) {
        val app = getApplication<Application>()
        val st = com.callpilot.phone.ai.ModeScheduleManager.activateMode(
            context = app,
            mode = mode,
            durationMinutes = durationMinutes,
            revertTo = revertTo,
        )
        _uiState.update {
            it.copy(
                assistantMode = st.activeMode,
                activeModeExpiresAtMs = st.activeExpiresAtMs,
                activeModeRevertTo = st.activeRevertTo,
                scheduledModes = st.scheduledModes,
            )
        }
    }

    fun clearAssistantModeTimer() {
        val app = getApplication<Application>()
        val st = com.callpilot.phone.ai.ModeScheduleManager.clearActiveTimer(app)
        _uiState.update {
            it.copy(
                activeModeExpiresAtMs = st.activeExpiresAtMs,
                activeModeRevertTo = st.activeRevertTo,
                scheduledModes = st.scheduledModes,
            )
        }
    }

    fun scheduleFutureAssistantMode(
        mode: AssistantMode,
        startsAtMs: Long,
        durationMinutes: Int?,
        revertTo: AssistantMode = AssistantMode.OFF,
    ) {
        val app = getApplication<Application>()
        com.callpilot.phone.ai.ModeScheduleManager.scheduleFutureMode(
            context = app,
            mode = mode,
            startsAtMs = startsAtMs,
            durationMinutes = durationMinutes,
            revertTo = revertTo,
        )
        val st = com.callpilot.phone.ai.ModeScheduleManager.state.value
        _uiState.update { it.copy(scheduledModes = st.scheduledModes) }
    }

    fun cancelScheduledAssistantMode(id: Long) {
        val app = getApplication<Application>()
        val st = com.callpilot.phone.ai.ModeScheduleManager.cancelScheduledMode(app, id)
        _uiState.update { it.copy(scheduledModes = st.scheduledModes) }
    }

    fun setBlockUnknownNumbers(enabled: Boolean) {
        getApplication<Application>().baseConfig.blockUnknownNumbers = enabled
        _uiState.update { it.copy(blockUnknownNumbers = enabled) }
    }

    fun setBlockHiddenNumbers(enabled: Boolean) {
        getApplication<Application>().baseConfig.blockHiddenNumbers = enabled
        _uiState.update { it.copy(blockHiddenNumbers = enabled) }
    }

    fun setBlock140Telemarketers(enabled: Boolean) {
        getApplication<Application>().config.block140Telemarketers = enabled
        _uiState.update { it.copy(block140Telemarketers = enabled) }
    }

    fun setShowHomeActionInbox(enabled: Boolean) {
        getApplication<Application>().config.showHomeActionInbox = enabled
        _uiState.update { it.copy(showHomeActionInbox = enabled) }
    }

    fun setShowHomeFavorites(enabled: Boolean) {
        getApplication<Application>().config.showHomeFavorites = enabled
        _uiState.update { it.copy(showHomeFavorites = enabled) }
    }

    fun setShowJarvisModeBar(enabled: Boolean) {
        getApplication<Application>().config.showJarvisModeBar = enabled
        _uiState.update { it.copy(showJarvisModeBar = enabled) }
    }

    fun refreshEnvironment(isDefaultDialer: Boolean, hasCallScreeningRole: Boolean = _uiState.value.hasCallScreeningRole) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val tm = ctx.getSystemService(TelephonyManager::class.java)
            regionIso = listOf(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
                .firstOrNull { !it.isNullOrBlank() }
                ?.uppercase(Locale.US)
                ?: "US"
            val hasCallLog = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
            val hasContacts = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            val hasCallPhone = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
            val canFsi = ctx.canUseFullScreenIntent()
            val multiSim = ctx.areMultipleSIMsAvailable()
            val prevMultiSim = _uiState.value.hasMultipleSims
            if (isDefaultDialer && ctx.config.defaultDialerPromptDismissed) {
                ctx.config.defaultDialerPromptDismissed = false
            }
            val defaultDismissed = if (isDefaultDialer) false else ctx.config.defaultDialerPromptDismissed
            val blockUnknown = ctx.baseConfig.blockUnknownNumbers
            val blockHidden = ctx.baseConfig.blockHiddenNumbers
            val block140 = ctx.config.block140Telemarketers
            val showInbox = ctx.config.showHomeActionInbox
            val showFavs = ctx.config.showHomeFavorites
            val showModes = ctx.config.showJarvisModeBar
            val savedMode = com.callpilot.phone.ai.ModeScheduleManager.resolveAndSyncCurrentMode(ctx)
            val schedState = com.callpilot.phone.ai.ModeScheduleManager.state.value
            val dialpadVib = ctx.config.dialpadVibration
            val contactClickOpensDetails = ctx.config.onContactClick != org.fossify.commons.helpers.ON_CLICK_CALL_CONTACT

            _uiState.update {
                it.copy(
                    isDefaultDialer = isDefaultDialer,
                    defaultDialerBannerDismissed = defaultDismissed,
                    hasCallLogPermission = hasCallLog,
                    hasContactsPermission = hasContacts,
                    hasCallPhonePermission = hasCallPhone,
                    canUseFullScreenIntent = canFsi,
                    hasCallScreeningRole = hasCallScreeningRole,
                    hasMultipleSims = multiSim,
                    dialpadVibration = dialpadVib,
                    clickOpensDetails = contactClickOpensDetails,
                    assistantMode = savedMode,
                    activeModeExpiresAtMs = schedState.activeExpiresAtMs,
                    activeModeRevertTo = schedState.activeRevertTo,
                    scheduledModes = schedState.scheduledModes,
                    blockUnknownNumbers = blockUnknown,
                    blockHiddenNumbers = blockHidden,
                    block140Telemarketers = block140,
                    showHomeActionInbox = showInbox,
                    showHomeFavorites = showFavs,
                    showJarvisModeBar = showModes,
                )
            }
            if (prevMultiSim != multiSim) {
                scheduleRecomputeFilteredLists()
            }
            refreshOngoingCallSummary()
        }
    }

    fun refreshData(forceContactsRefresh: Boolean = false, bypassThrottle: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!forceContactsRefresh && !bypassThrottle &&
            lastRefreshElapsedMs != 0L &&
            (now - lastRefreshElapsedMs) < 1500L &&
            !_uiState.value.isLoadingRecents
        ) {
            return
        }
        lastRefreshElapsedMs = now

        val ctx = getApplication<Application>()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            ContactsCache.getContacts(ctx, forceRefresh = forceContactsRefresh) { loadedContacts ->
                viewModelScope.launch(Dispatchers.Default) {
                    val indexed = buildIndexedContacts(ctx, loadedContacts)
                    val map = buildCanonicalLookup(indexed)
                    indexedContacts = indexed
                    canonicalContactMap = map

                    val sortedContacts = indexed.map { it.contact }
                    val favs = buildFavorites(indexed, _uiState.value.recentCalls, map)
                    _uiState.update { state ->
                        state.copy(isLoadingContacts = false, contacts = sortedContacts, favorites = favs)
                    }
                    scheduleRecomputeFilteredLists()
                    scheduleRecomputeKeypadMatches(_uiState.value.dialedNumber)
                }
            }
        } else {
            indexedContacts = emptyList()
            canonicalContactMap = emptyMap()
            _uiState.update {
                it.copy(
                    isLoadingContacts = false,
                    contacts = emptyList(),
                    favorites = emptyList(),
                    filteredContacts = emptyList(),
                )
            }
        }

        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            recentsHelper.getGroupedRecentCalls(_uiState.value.recentCalls, RecentsHelper.QUERY_LIMIT) { items ->
                viewModelScope.launch(Dispatchers.Default) {
                    val calls = items.filterIsInstance<RecentCall>()
                    val favs = buildFavorites(indexedContacts, calls, canonicalContactMap)
                    _uiState.update { state ->
                        state.copy(isLoadingRecents = false, recentCalls = calls, favorites = favs)
                    }
                    scheduleRecomputeFilteredLists()
                }
            }
        } else {
            _uiState.update { it.copy(isLoadingRecents = false, recentCalls = emptyList(), filteredRecents = emptyList()) }
        }
    }

    fun onNewRecentCall(newCall: RecentCall) {
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { state ->
                val current = state.recentCalls.toMutableList()
                if (current.any { it.id == newCall.id || it.groupedCalls?.any { g -> g.id == newCall.id } == true }) {
                    return@update state
                }
                val top = current.firstOrNull()
                if (top != null && RecentsHelper.canGroupConsecutively(top, newCall)) {
                    val mergedGroup = ArrayList<RecentCall>(1 + (top.groupedCalls?.size ?: 1)).apply {
                        add(newCall.copy(groupedCalls = null))
                        if (top.groupedCalls != null) {
                            addAll(top.groupedCalls.map { it.copy(groupedCalls = null) })
                        } else {
                            add(top.copy(groupedCalls = null))
                        }
                    }
                    current[0] = newCall.copy(groupedCalls = mergedGroup)
                } else {
                    current.add(0, newCall.copy(groupedCalls = null))
                }
                val favs = buildFavorites(indexedContacts, current, canonicalContactMap)
                state.copy(recentCalls = current, favorites = favs, isLoadingRecents = false)
            }
            scheduleRecomputeFilteredLists()
        }
    }

    fun deleteRecentCall(recentCall: RecentCall, onDone: (Boolean) -> Unit = {}) {
        val ids = (recentCall.groupedCalls ?: listOf(recentCall)).map { it.id }
        val idSet = ids.toSet()
        recentsHelper.removeRecentCallsChecked(ids) { success ->
            if (!success) {
                viewModelScope.launch(Dispatchers.Main) { onDone(false) }
                return@removeRecentCallsChecked
            }
            viewModelScope.launch(Dispatchers.Default) {
                val shouldGroup = getApplication<Application>().config.groupSubsequentCalls
                _uiState.update { state ->
                    val flatRemaining = state.recentCalls
                        .flatMap { it.groupedCalls ?: listOf(it) }
                        .filterNot { it.id in idSet }
                        .map { it.copy(groupedCalls = null) }
                    val regrouped = if (shouldGroup) RecentsHelper.groupConsecutiveCalls(flatRemaining) else flatRemaining
                    val favs = buildFavorites(indexedContacts, regrouped, canonicalContactMap)
                    state.copy(recentCalls = regrouped, favorites = favs)
                }
                scheduleRecomputeFilteredLists()
                viewModelScope.launch(Dispatchers.Main) { onDone(true) }
            }
        }
    }

    fun findContactForNumber(number: String): Contact? {
        if (number.isBlank()) return null
        val canon = getCanonicalPhoneNumber(number)
        if (canon.isNotEmpty()) {
            canonicalContactMap[canon]?.first?.contact?.let { return it }
        }
        val digitsOnly = number.filter { it.isDigit() }
        if (digitsOnly.length >= 10) {
            canonicalContactMap[digitsOnly.takeLast(10)]?.first?.contact?.let { return it }
        }
        return ContactsCache.getContactByNumber(number)
    }

    fun populateLastOutgoingNumber(onResult: ((Boolean) -> Unit)? = null) {
        val latest = _uiState.value.recentCalls.firstOrNull { it.type == Calls.OUTGOING_TYPE }?.phoneNumber
            ?: _uiState.value.recentCalls.firstOrNull()?.phoneNumber
        if (!latest.isNullOrBlank()) {
            setDialedNumber(latest)
            onResult?.invoke(true)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            recentsHelper.getRecentCalls(queryLimit = 1) { recents ->
                val num = recents.firstOrNull()?.phoneNumber
                if (!num.isNullOrBlank()) {
                    setDialedNumber(num)
                    viewModelScope.launch(Dispatchers.Main) { onResult?.invoke(true) }
                } else {
                    viewModelScope.launch(Dispatchers.Main) { onResult?.invoke(false) }
                }
            }
        }
    }

    private fun loadCachedRecents() {
        viewModelScope.launch(Dispatchers.IO) {
            val cached = recentsHelper.getCachedRecentCalls()
            if (cached.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.recentCalls.isEmpty()) {
                        state.copy(isLoadingRecents = false, recentCalls = cached)
                    } else {
                        state
                    }
                }
                scheduleRecomputeFilteredLists()
            }
        }
    }

    private fun refreshOngoingCallSummary() {
        val phoneState = CallManager.getPhoneState()
        val primary = CallManager.getPrimaryCall()
        if (phoneState == NoCall || primary == null) {
            _uiState.update { it.copy(ongoingCallSummary = null) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val contact = getFastCallContact(ctx, primary)
            val statusText = when (primary.getStateCompat()) {
                Call.STATE_RINGING -> "Incoming call"
                Call.STATE_DIALING, Call.STATE_CONNECTING -> "Dialing"
                Call.STATE_HOLDING -> "On hold"
                else -> "Ongoing call"
            }
            _uiState.update {
                it.copy(
                    ongoingCallSummary = OngoingCallSummary(
                        callerName = contact.name.ifBlank { contact.number.ifBlank { "Active call" } },
                        statusText = statusText,
                    )
                )
            }
        }
    }

    private fun updateDialedNumberFast(raw: String) {
        savedStateHandle[KEY_DIALED_NUMBER] = raw
        val ctx = getApplication<Application>()
        val formatted = if (ctx.config.formatPhoneNumbers) {
            T9Matcher.formatDialedNumber(raw, regionIso)
        } else {
            raw
        }
        _uiState.update { state ->
            // Always clear previous exact match immediately to prevent stale caller name on rapid dial
            state.copy(
                dialedNumber = raw,
                formattedDialedNumber = formatted,
                exactContactMatch = null,
                exactContactName = "",
                exactContactPhotoUri = null,
                exactContactTypeLabel = "",
                keypadSuggestions = if (raw.isEmpty()) emptyList() else state.keypadSuggestions,
            )
        }
        scheduleRecomputeKeypadMatches(raw)
    }

    private fun scheduleRecomputeKeypadMatches(rawSnapshot: String) {
        synchronized(jobLock) {
            keypadMatchJob?.cancel()
            if (rawSnapshot.isBlank()) {
                keypadMatchJob = null
                return
            }

            keypadMatchJob = viewModelScope.launch(Dispatchers.Default) {
                val cleanDigits = rawSnapshot.filter { it.isDigit() }
                val canonicalMap = canonicalContactMap
                val exactPair = if (cleanDigits.length >= 4) {
                    canonicalMap[getCanonicalPhoneNumber(rawSnapshot)]
                        ?: cleanDigits.takeIf { it.length >= 10 }?.let { canonicalMap[it.takeLast(10)] }
                } else {
                    null
                }

                val suggestions = ArrayList<KeypadSuggestion>(6)
                if (cleanDigits.isNotEmpty()) {
                    for (entry in indexedContacts) {
                        ensureActive()
                        var bestForContact: KeypadSuggestion? = null
                        for (phone in entry.phones) {
                            val match = T9Matcher.match(
                                name = entry.displayName,
                                phoneNumber = phone.raw,
                                formattedNumber = phone.formatted,
                                digitsQuery = cleanDigits,
                            )
                            if (match != null && (bestForContact == null || match.score > bestForContact.match.score)) {
                                bestForContact = KeypadSuggestion(
                                    contact = entry.contact,
                                    displayName = entry.displayName,
                                    phoneNumber = phone.raw,
                                    formattedNumber = phone.formatted,
                                    match = match,
                                )
                            }
                        }
                        if (bestForContact != null) {
                            suggestions.add(bestForContact)
                        }
                    }
                    suggestions.sortWith(compareByDescending<KeypadSuggestion> { it.match.score }.thenBy { it.displayName })
                }

                ensureActive()
                _uiState.update { state ->
                    if (state.dialedNumber != rawSnapshot) {
                        state
                    } else {
                        state.copy(
                            exactContactMatch = exactPair?.first?.contact,
                            exactContactName = exactPair?.first?.displayName.orEmpty(),
                            exactContactPhotoUri = exactPair?.first?.contact?.photoUri?.takeIf { it.isNotBlank() },
                            exactContactTypeLabel = exactPair?.second?.label.orEmpty(),
                            keypadSuggestions = suggestions.take(6),
                        )
                    }
                }
            }
        }
    }

    private fun scheduleRecomputeFilteredLists() {
        synchronized(jobLock) {
            filterJob?.cancel()
            filterJob = viewModelScope.launch(Dispatchers.Default) {
                val snapshot = _uiState.value
                val query = snapshot.searchQuery.trim().lowercase(Locale.getDefault())
                val queryDigits = query.filter { it.isDigit() }
                val ctx = getApplication<Application>()
                val multiSim = snapshot.hasMultipleSims
                val is24h = DateFormat.is24HourFormat(ctx)
                val timePattern = if (is24h) "HH:mm" else "h:mm a"
                val timeFormatter = SimpleDateFormat(timePattern, Locale.getDefault())
                val sameYearFormatter = SimpleDateFormat("MMM d", Locale.getDefault())
                val otherYearFormatter = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                val nowCal = Calendar.getInstance()
                val todayYear = nowCal.get(Calendar.YEAR)
                val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)
                nowCal.add(Calendar.DAY_OF_YEAR, -1)
                val yestYear = nowCal.get(Calendar.YEAR)
                val yestDay = nowCal.get(Calendar.DAY_OF_YEAR)
                val callCal = Calendar.getInstance()
                val canonicalMap = canonicalContactMap

                val seenIds = HashSet<String>(snapshot.recentCalls.size)
                val filteredCalls = snapshot.recentCalls.mapNotNull { call ->
                    ensureActive()
                    val dedupeKey = "${call.id}_${call.startTS}"
                    if (!seenIds.add(dedupeKey)) return@mapNotNull null

                    val matchesFilter = when (snapshot.activeFilter) {
                        RecentFilter.ALL -> true
                        RecentFilter.MISSED -> call.type == Calls.MISSED_TYPE || call.type == Calls.REJECTED_TYPE || call.type == Calls.BLOCKED_TYPE
                        RecentFilter.OUTGOING -> call.type == Calls.OUTGOING_TYPE
                        RecentFilter.INCOMING -> call.type == Calls.INCOMING_TYPE
                        RecentFilter.AI_HANDLED, RecentFilter.CONTACTS -> false
                    }
                    if (!matchesFilter) return@mapNotNull null

                    val callDigits = call.phoneNumber.filter { it.isDigit() }
                    val matchesQuery = query.isEmpty() ||
                        call.name.lowercase(Locale.getDefault()).contains(query) ||
                        call.phoneNumber.lowercase(Locale.getDefault()).contains(query) ||
                        (queryDigits.isNotEmpty() && callDigits.contains(queryDigits)) ||
                        call.doesContainPhoneNumber(query)
                    if (!matchesQuery) return@mapNotNull null

                    val canon = getCanonicalPhoneNumber(call.phoneNumber)
                    val isSaved = !call.isUnknownNumber && call.phoneNumber.isNotBlank() && (
                        canonicalMap.containsKey(canon) ||
                            (callDigits.length >= 10 && canonicalMap.containsKey(callDigits.takeLast(10)))
                        )

                    RecentCallUiItem(
                        recentCall = call,
                        displayTitle = call.name.ifBlank { call.phoneNumber.ifBlank { "Unknown" } },
                        countSuffix = if (call.getTotalCallCount() > 1) " (${call.getTotalCallCount()})" else "",
                        typeLabel = when (call.type) {
                            Calls.MISSED_TYPE -> "Missed"
                            Calls.REJECTED_TYPE -> "Declined"
                            Calls.BLOCKED_TYPE -> "Blocked"
                            Calls.VOICEMAIL_TYPE -> "Voicemail"
                            Calls.OUTGOING_TYPE -> "Outgoing"
                            else -> "Incoming"
                        },
                        formattedTime = formatRecentTsFast(
                            call.startTS,
                            todayYear,
                            todayDay,
                            yestYear,
                            yestDay,
                            callCal,
                            timeFormatter,
                            sameYearFormatter,
                            otherYearFormatter,
                        ),
                        durationSuffix = if (call.duration > 0) " • ${formatDurationShort(call.duration)}" else "",
                        isMissed = call.type == Calls.MISSED_TYPE || call.type == Calls.REJECTED_TYPE || call.type == Calls.BLOCKED_TYPE,
                        simBadgeLabel = if (multiSim && call.simID > 0) "SIM ${call.simID}" else null,
                        isSavedContact = isSaved,
                    )
                }

                val contactsSource = indexedContacts
                val filteredContacts = contactsSource.mapNotNull { entry ->
                    ensureActive()
                    val matches = query.isEmpty() ||
                        entry.lowerName.contains(query) ||
                        entry.phones.any {
                            it.raw.lowercase(Locale.getDefault()).contains(query) ||
                                it.canonical.contains(query) ||
                                (queryDigits.isNotEmpty() && it.digits.contains(queryDigits))
                        }
                    if (!matches) return@mapNotNull null
                    ContactUiItem(
                        contact = entry.contact,
                        displayName = entry.displayName,
                        primaryNumber = entry.primaryNumber,
                    )
                }

                ensureActive()
                _uiState.update { state ->
                    if (state.searchQuery == snapshot.searchQuery &&
                        state.activeFilter == snapshot.activeFilter &&
                        state.recentCalls === snapshot.recentCalls &&
                        state.contacts === snapshot.contacts
                    ) {
                        state.copy(
                            filteredRecents = filteredCalls,
                            filteredContacts = filteredContacts,
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun buildIndexedContacts(ctx: Application, rawContacts: List<Contact>): List<IndexedContact> {
        val shouldFormat = ctx.config.formatPhoneNumbers
        val list = ArrayList<IndexedContact>(rawContacts.size)
        for (c in rawContacts) {
            val displayName = c.getNameToDisplay(ctx)
            val phones = c.phoneNumbers.map { pn ->
                IndexedPhone(
                    raw = pn.value,
                    canonical = getCanonicalPhoneNumber(pn.value),
                    digits = pn.value.filter { it.isDigit() },
                    formatted = if (shouldFormat) pn.value.formatPhoneNumber().ifBlank { pn.value } else pn.value,
                    label = pn.label.ifBlank { "Mobile" },
                )
            }
            list.add(
                IndexedContact(
                    contact = c,
                    displayName = displayName,
                    lowerName = displayName.lowercase(Locale.getDefault()),
                    primaryNumber = phones.firstOrNull()?.formatted.orEmpty(),
                    phones = phones,
                )
            )
        }
        list.sortBy { it.lowerName }
        return list
    }

    private fun buildCanonicalLookup(indexed: List<IndexedContact>): Map<String, Pair<IndexedContact, IndexedPhone>> {
        val map = HashMap<String, Pair<IndexedContact, IndexedPhone>>(indexed.size * 3)
        for (entry in indexed) {
            for (phone in entry.phones) {
                if (phone.canonical.isNotEmpty() && !map.containsKey(phone.canonical)) {
                    map[phone.canonical] = entry to phone
                }
                if (phone.digits.length >= 10) {
                    val last10 = phone.digits.takeLast(10)
                    if (!map.containsKey(last10)) {
                        map[last10] = entry to phone
                    }
                }
            }
        }
        return map
    }

    private fun buildFavorites(
        indexed: List<IndexedContact>,
        recents: List<RecentCall>,
        canonicalMap: Map<String, Pair<IndexedContact, IndexedPhone>>,
    ): List<FavoriteUiItem> {
        val starred = indexed.filter { it.contact.starred == 1 }.take(4)
        if (starred.isNotEmpty()) {
            return starred.map { entry ->
                FavoriteUiItem(
                    contact = entry.contact,
                    displayName = entry.displayName,
                    shortName = entry.displayName.substringBefore(' ').ifBlank { entry.displayName },
                )
            }
        }
        // Fallback when user has no starred contacts: show up to 4 distinct named recent contacts
        val seenIds = HashSet<Int>()
        val fallback = ArrayList<FavoriteUiItem>(4)
        for (call in recents) {
            if (call.isUnknownNumber || call.phoneNumber.isBlank()) continue
            val canon = getCanonicalPhoneNumber(call.phoneNumber)
            val entry = canonicalMap[canon]?.first
                ?: call.phoneNumber.filter { it.isDigit() }.takeIf { it.length >= 10 }?.let { canonicalMap[it.takeLast(10)]?.first }
                ?: continue
            if (seenIds.add(entry.contact.rawId)) {
                fallback.add(
                    FavoriteUiItem(
                        contact = entry.contact,
                        displayName = entry.displayName,
                        shortName = entry.displayName.substringBefore(' ').ifBlank { entry.displayName },
                    )
                )
                if (fallback.size >= 4) break
            }
        }
        return fallback
    }

    private fun formatRecentTsFast(
        startTsSeconds: Long,
        todayYear: Int,
        todayDay: Int,
        yestYear: Int,
        yestDay: Int,
        cal: Calendar,
        timeFormatter: SimpleDateFormat,
        sameYearFormatter: SimpleDateFormat,
        otherYearFormatter: SimpleDateFormat,
    ): String {
        if (startTsSeconds <= 0L) return ""
        val millis = if (startTsSeconds > 10_000_000_000L) startTsSeconds else startTsSeconds * 1000L
        cal.timeInMillis = millis
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        return when {
            y == todayYear && d == todayDay -> timeFormatter.format(Date(millis))
            y == yestYear && d == yestDay -> "Yesterday"
            y == todayYear -> sameYearFormatter.format(Date(millis))
            else -> otherYearFormatter.format(Date(millis))
        }
    }

    private fun formatDurationShort(seconds: Int): String {
        val hours = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hours > 0 -> String.format(Locale.getDefault(), "%dh %02dm", hours, mins)
            mins > 0 -> String.format(Locale.getDefault(), "%dm %02ds", mins, secs)
            else -> "${secs}s"
        }
    }

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab"
        private const val KEY_SEARCH_QUERY = "search_query"
        private const val KEY_ACTIVE_FILTER = "active_filter"
        private const val KEY_DIALED_NUMBER = "dialed_number"
        private const val MAX_DIALED_LENGTH = 24
    }
}
