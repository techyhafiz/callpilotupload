package com.callpilot.phone.ui.main

import android.provider.CallLog.Calls
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.ScheduleSend
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneCallback
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.AiSavedNote
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.ScheduledAiCallReceiver
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.ai.AiCallDetailSheetContent
import com.callpilot.phone.ui.ai.ScheduledCallReviewSheetContent
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayBridgeStatusBanner
import com.callpilot.phone.ui.components.RelayDefaultDialerBanner
import com.callpilot.phone.ui.components.RelayFilterChip
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelayOngoingCallBanner
import com.callpilot.phone.ui.components.RelaySearchBar
import com.callpilot.phone.ui.components.RelaySettingsIconButton
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.contacts.Contact
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentScreen(
    uiState: DialerMainUiState,
    onOpenSettings: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (RecentFilter) -> Unit,
    onSetDefaultDialer: () -> Unit,
    onDismissDefaultDialerBanner: () -> Unit,
    onRequestPermissions: () -> Unit,
    onReturnToOngoingCall: () -> Unit,
    onCallNumber: (number: String, name: String, forceSimSelector: Boolean) -> Unit,
    onCallContact: (Contact) -> Unit,
    onOpenContactDetails: (Contact) -> Unit,
    onViewOrAddContactByNumber: (String) -> Unit,
    onAddNewContact: (String?) -> Unit,
    onOpenCallHistoryDetails: (RecentCall) -> Unit,
    onSendSms: (String) -> Unit,
    onCopyNumber: (String) -> Unit,
    onBlockNumber: (String) -> Unit,
    onDeleteRecentCall: (RecentCall) -> Unit,
    modifier: Modifier = Modifier,
    bridgeState: BridgeUiState = BridgeUiState(),
    listState: LazyListState = rememberLazyListState(),
    onOpenBridgeSetup: () -> Unit = {},
    onPlaceAiCall: (number: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    onOpenAssistantTab: () -> Unit = {},
    onOpenContactsTab: () -> Unit = { onSelectFilter(RecentFilter.CONTACTS) },
    onUnblockNumber: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scheduledCalls by AiVaultStore.scheduledCalls.collectAsStateWithLifecycle()
    val callRecords by AiVaultStore.callRecords.collectAsStateWithLifecycle()
    val savedNotes by AiSettingsStore.notes.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        AiSettingsStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
    }

    var selectedCallForSheet by remember { mutableStateOf<RecentCallUiItem?>(null) }
    var askAiTargetForRecent by remember { mutableStateOf<RecentCall?>(null) }
    var selectedAiRecordForDetail by remember { mutableStateOf<AiCallRecord?>(null) }
    var selectedScheduleForReview by remember { mutableStateOf<ScheduledAiCall?>(null) }
    var pendingDeleteCall by remember { mutableStateOf<RecentCall?>(null) }
    var pendingBlockNumber by remember { mutableStateOf<String?>(null) }
    var bridgeOffBannerDismissed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(bridgeState.health) {
        if (bridgeState.health == BridgeHealth.ON) {
            bridgeOffBannerDismissed = false
        }
    }

    LaunchedEffect(uiState.activeFilter) {
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            listState.scrollToItem(0)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Sticky Header (1-to-1 with recent/code.html: pt-4 pb-3 px-page-margin gap-3)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .relayTopBarInsets()
                    .padding(horizontal = RelayDimens.pageMargin)
                    .padding(top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RelaySearchBar(
                        query = uiState.searchQuery,
                        onQueryChange = onSearchQueryChange,
                        modifier = Modifier.weight(1f),
                    )
                    RelaySettingsIconButton(onClick = onOpenSettings)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RecentFilter.entries
                        .filter { it != RecentFilter.CONTACTS }
                        .forEach { filter ->
                            RelayFilterChip(
                                label = filter.label,
                                badge = filter.badge,
                                selected = uiState.activeFilter == filter,
                                onClick = { onSelectFilter(filter) },
                            )
                        }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
            contentPadding = PaddingValues(
                start = RelayDimens.pageMargin,
                end = RelayDimens.pageMargin,
                top = 16.dp,
                bottom = 88.dp,
            ),
        ) {
            if (uiState.ongoingCallSummary != null) {
                item(key = "ongoing_banner") {
                    RelayOngoingCallBanner(
                        callerName = uiState.ongoingCallSummary.callerName,
                        statusText = uiState.ongoingCallSummary.statusText,
                        onReturnToCall = onReturnToOngoingCall,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            if (bridgeState.health == BridgeHealth.BROKEN ||
                (bridgeState.health == BridgeHealth.OFF && !bridgeOffBannerDismissed)
            ) {
                item(key = "bridge_status_banner") {
                    RelayBridgeStatusBanner(
                        bridgeState = bridgeState,
                        onActionClick = onOpenBridgeSetup,
                        onDismissOffBanner = if (bridgeState.health == BridgeHealth.OFF) {
                            { bridgeOffBannerDismissed = true }
                        } else {
                            null
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            if (!uiState.isDefaultDialer && !uiState.defaultDialerBannerDismissed) {
                item(key = "default_dialer_banner") {
                    RelayDefaultDialerBanner(
                        onSetDefaultClick = onSetDefaultDialer,
                        onDismiss = onDismissDefaultDialerBanner,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            if (!uiState.hasCallLogPermission || !uiState.hasContactsPermission || !uiState.hasCallPhonePermission) {
                item(key = "permissions_banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Permissions needed",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Grant call log, contacts & phone access for full calling and history.",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onRequestPermissions,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            ) {
                                Text("Allow", style = RelayTextTokens.labelMd)
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            when (uiState.activeFilter) {
                RecentFilter.CONTACTS -> {
                    if (uiState.isLoadingContacts && uiState.filteredContacts.isEmpty()) {
                        items(4, key = { "cskel_$it" }) { idx ->
                            if (idx > 0) Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = RelayTheme.colors.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(70.dp),
                            ) {}
                        }
                    } else if (uiState.filteredContacts.isEmpty()) {
                        item(key = "empty_contacts") {
                            if (!uiState.hasContactsPermission) {
                                EmptyStateCard(
                                    title = "Contacts permission needed",
                                    subtitle = "Allow contacts access to browse, search, and call your saved contacts.",
                                    actionLabel = "Grant permission",
                                    onAction = onRequestPermissions,
                                )
                            } else {
                                EmptyStateCard(
                                    title = if (uiState.searchQuery.isBlank()) "No contacts found" else "No matching contacts",
                                    subtitle = "Create a contact or adjust your search query.",
                                    actionLabel = "Add contact",
                                    onAction = { onAddNewContact(null) },
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = uiState.filteredContacts,
                            key = { _, it -> "c_${it.contact.rawId}_${it.contact.contactId}" },
                        ) { index, item ->
                            if (index > 0) Spacer(Modifier.height(10.dp))
                            ContactRowCard(
                                item = item,
                                onOpenDetails = {
                                    if (uiState.clickOpensDetails) onOpenContactDetails(item.contact) else onCallContact(item.contact)
                                },
                                onCall = { onCallContact(item.contact) },
                            )
                        }
                    }
                }

                RecentFilter.AI_HANDLED -> {
                    val q = uiState.searchQuery.trim().lowercase()
                    val filteredAiRecords = if (q.isEmpty()) {
                        callRecords
                    } else {
                        callRecords.filter { rec ->
                            rec.callerName.lowercase().contains(q) ||
                                rec.phoneNumber.lowercase().contains(q) ||
                                rec.shortSummary.lowercase().contains(q) ||
                                rec.transcript.any { it.text.lowercase().contains(q) }
                        }
                    }
                    if (filteredAiRecords.isEmpty()) {
                        item(key = "ai_handled_empty") {
                            EmptyStateCard(
                                title = if (q.isEmpty()) "No AI-handled calls yet" else "No matching AI calls",
                                subtitle = if (q.isEmpty()) {
                                    "Calls answered or placed by Jarvis will appear here with a concise 1-line summary and a View call transcript button."
                                } else {
                                    "No AI call summaries or transcripts match \"${uiState.searchQuery}\"."
                                },
                                actionLabel = if (q.isEmpty()) "Open Assistant" else "Clear search",
                                onAction = if (q.isEmpty()) onOpenAssistantTab else { { onSearchQueryChange("") } },
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = filteredAiRecords,
                            key = { _, rec -> "ai_rec_${rec.id}" },
                        ) { index, rec ->
                            if (index > 0) Spacer(Modifier.height(10.dp))
                            AiCallRecordCard(
                                record = rec,
                                onViewCallClick = { selectedAiRecordForDetail = rec },
                                onCallBackClick = {
                                    if (rec.phoneNumber.isNotBlank() && rec.direction != "self") {
                                        onCallNumber(rec.phoneNumber, rec.callerName.ifBlank { rec.phoneNumber }, false)
                                    }
                                },
                            )
                        }
                    }
                }

                else -> {
                    // Favorites 4-column Grid (gap-6 below section, gap-3 inside section)
                    if (uiState.showHomeFavorites &&
                        uiState.favorites.isNotEmpty() &&
                        uiState.searchQuery.isBlank() &&
                        uiState.activeFilter == RecentFilter.ALL
                    ) {
                        item(key = "favorites_section") {
                            FavoritesGridSection(
                                favorites = uiState.favorites,
                                onManageClick = onOpenContactsTab,
                                onFavoriteClick = onCallContact,
                            )
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    // Stacked individual light-theme capsules above Call history:
                    // Scheduled AI calls, Callback requested, and Attention / urgent notes
                    if (uiState.showHomeActionInbox &&
                        uiState.activeFilter == RecentFilter.ALL &&
                        uiState.searchQuery.isBlank()
                    ) {
                        val pendingSchedules = scheduledCalls
                            .filter { it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED }
                            .sortedBy { it.scheduledAtMs }

                        val callbackRecords = callRecords.filter {
                            it.callbackRequested && !it.attentionDismissed
                        }
                        val attentionOnlyRecords = callRecords.filter {
                            it.needsAttention && !it.callbackRequested && !it.attentionDismissed
                        }

                        val activeNotes = savedNotes.filter { !it.dismissed }
                        val recordNoteKeys = (callbackRecords + attentionOnlyRecords)
                            .flatMap { rec -> listOf(rec.callerName.lowercase(), rec.phoneNumber.filter(Char::isDigit).takeLast(10)) }
                            .filter { it.isNotBlank() }
                            .toSet()

                        val callbackNotes = activeNotes.filter { note ->
                            note.callbackRequested &&
                                note.title.lowercase() !in recordNoteKeys &&
                                note.callerNumber.filter(Char::isDigit).takeLast(10).let { it.isBlank() || it !in recordNoteKeys }
                        }
                        val attentionNotes = activeNotes.filter { note ->
                            !note.callbackRequested &&
                                (note.urgency.equals("high", ignoreCase = true) || note.kind.equals("reminder", ignoreCase = true)) &&
                                note.title.lowercase() !in recordNoteKeys
                        }

                        if (pendingSchedules.isNotEmpty() ||
                            callbackRecords.isNotEmpty() ||
                            attentionOnlyRecords.isNotEmpty() ||
                            callbackNotes.isNotEmpty() ||
                            attentionNotes.isNotEmpty()
                        ) {
                            item(key = "attention_and_schedule_capsules") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pendingSchedules.forEach { sched ->
                                        ScheduledCallCapsuleCard(
                                            scheduled = sched,
                                            onReviewClick = { selectedScheduleForReview = sched },
                                        )
                                    }

                                    callbackRecords.forEach { rec ->
                                        AttentionOrCallbackCapsule(
                                            isCallback = true,
                                            isUrgent = (rec.attentionReason?.contains("urgent", ignoreCase = true) == true || rec.attentionReason?.contains("emergency", ignoreCase = true) == true),
                                            title = rec.callerName.ifBlank { rec.phoneNumber.ifBlank { "Callback requested" } },
                                            detail = rec.attentionReason?.takeIf { it.isNotBlank() } ?: rec.shortSummary,
                                            phoneNumber = rec.phoneNumber,
                                            showViewCall = true,
                                            onViewCall = { selectedAiRecordForDetail = rec },
                                            onCallBack = {
                                                if (rec.phoneNumber.isNotBlank()) {
                                                    onCallNumber(rec.phoneNumber, rec.callerName.ifBlank { rec.phoneNumber }, false)
                                                }
                                            },
                                            onDismiss = { AiVaultStore.dismissCallAttention(context, rec.id) },
                                        )
                                    }

                                    callbackNotes.forEach { note ->
                                        AttentionOrCallbackCapsule(
                                            isCallback = true,
                                            isUrgent = note.urgency.equals("high", ignoreCase = true),
                                            title = note.title,
                                            detail = note.detail,
                                            phoneNumber = note.callerNumber,
                                            showViewCall = false,
                                            onViewCall = {},
                                            onCallBack = {
                                                if (note.callerNumber.isNotBlank()) {
                                                    onCallNumber(note.callerNumber, note.title, false)
                                                } else {
                                                    onOpenAssistantTab()
                                                }
                                            },
                                            onDismiss = { AiSettingsStore.dismissNote(context, note.id) },
                                        )
                                    }

                                    attentionOnlyRecords.forEach { rec ->
                                        AttentionOrCallbackCapsule(
                                            isCallback = false,
                                            isUrgent = (rec.attentionReason?.contains("urgent", ignoreCase = true) == true || rec.attentionReason?.contains("emergency", ignoreCase = true) == true),
                                            title = rec.callerName.ifBlank { "Needs your attention" },
                                            detail = rec.attentionReason?.takeIf { it.isNotBlank() } ?: rec.shortSummary,
                                            phoneNumber = rec.phoneNumber,
                                            showViewCall = true,
                                            onViewCall = { selectedAiRecordForDetail = rec },
                                            onCallBack = {
                                                if (rec.phoneNumber.isNotBlank()) {
                                                    onCallNumber(rec.phoneNumber, rec.callerName.ifBlank { rec.phoneNumber }, false)
                                                }
                                            },
                                            onDismiss = { AiVaultStore.dismissCallAttention(context, rec.id) },
                                        )
                                    }

                                    attentionNotes.forEach { note ->
                                        AttentionOrCallbackCapsule(
                                            isCallback = false,
                                            isUrgent = note.urgency.equals("high", ignoreCase = true),
                                            title = note.title,
                                            detail = note.detail,
                                            phoneNumber = note.callerNumber,
                                            showViewCall = false,
                                            onViewCall = {},
                                            onCallBack = {
                                                if (note.callerNumber.isNotBlank()) {
                                                    onCallNumber(note.callerNumber, note.title, false)
                                                } else {
                                                    onOpenAssistantTab()
                                                }
                                            },
                                            onDismiss = { AiSettingsStore.dismissNote(context, note.id) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                            }
                        }
                    }

                    if (uiState.searchQuery.isNotBlank() &&
                        uiState.activeFilter == RecentFilter.ALL &&
                        uiState.filteredContacts.isNotEmpty()
                    ) {
                        item(key = "search_contacts_heading") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Contacts",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.semantics { heading() },
                                )
                                if (uiState.filteredContacts.size > 6) {
                                    Text(
                                        text = "See all (${uiState.filteredContacts.size})",
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable(role = Role.Button) { onOpenContactsTab() }
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        itemsIndexed(
                            items = uiState.filteredContacts.take(6),
                            key = { _, it -> "sc_${it.contact.rawId}_${it.contact.contactId}" },
                        ) { index, item ->
                            if (index > 0) Spacer(Modifier.height(10.dp))
                            ContactRowCard(
                                item = item,
                                onOpenDetails = {
                                    if (uiState.clickOpensDetails) onOpenContactDetails(item.contact) else onCallContact(item.contact)
                                },
                                onCall = { onCallContact(item.contact) },
                            )
                        }
                        item(key = "search_contacts_spacer") {
                            Spacer(Modifier.height(24.dp))
                        }
                    }

                    item(key = "history_heading") {
                        Text(
                            text = "Call history",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    if (!uiState.hasCallLogPermission && uiState.filteredRecents.isEmpty()) {
                        item(key = "perm_recents") {
                            EmptyStateCard(
                                title = "Call log permission needed",
                                subtitle = "Grant call log access above to display your call history.",
                                actionLabel = "Grant access",
                                onAction = onRequestPermissions,
                            )
                        }
                    } else if (uiState.isLoadingRecents && uiState.filteredRecents.isEmpty()) {
                        items(4, key = { "skel_$it" }) { idx ->
                            if (idx > 0) Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = RelayTheme.colors.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(70.dp),
                            ) {}
                        }
                    } else if (uiState.filteredRecents.isEmpty()) {
                        item(key = "empty_recents") {
                            val (emptyTitle, emptySubtitle) = when {
                                !uiState.hasCallLogPermission -> "Call log permission needed" to "Grant call log access above to display your call history."
                                uiState.searchQuery.isNotBlank() -> "No matching calls" to "No calls match \"${uiState.searchQuery}\"."
                                uiState.activeFilter == RecentFilter.MISSED -> "No missed calls" to "Missed and declined calls will appear here."
                                uiState.activeFilter == RecentFilter.OUTGOING -> "No outgoing calls" to "Calls you place will appear here."
                                uiState.activeFilter == RecentFilter.INCOMING -> "No incoming calls" to "Answered incoming calls will appear here."
                                else -> "No calls yet" to "Your recent incoming, outgoing, and missed calls will show up here."
                            }
                            EmptyStateCard(
                                title = emptyTitle,
                                subtitle = emptySubtitle,
                                actionLabel = when {
                                    !uiState.hasCallLogPermission -> "Grant access"
                                    uiState.searchQuery.isNotBlank() -> "Clear search"
                                    uiState.activeFilter != RecentFilter.ALL -> "Show all calls"
                                    else -> null
                                },
                                onAction = when {
                                    !uiState.hasCallLogPermission -> onRequestPermissions
                                    uiState.searchQuery.isNotBlank() -> { { onSearchQueryChange("") } }
                                    uiState.activeFilter != RecentFilter.ALL -> { { onSelectFilter(RecentFilter.ALL) } }
                                    else -> null
                                },
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = uiState.filteredRecents,
                            key = { _, it -> "rc_${it.recentCall.id}_${it.recentCall.startTS}" },
                        ) { index, item ->
                            if (index > 0) Spacer(Modifier.height(10.dp))
                            val matchedAiRecord = remember(callRecords, item.recentCall.phoneNumber, item.recentCall.name, item.recentCall.startTS) {
                                AiVaultStore.findMatchingCallRecord(
                                    records = callRecords,
                                    phoneNumber = item.recentCall.phoneNumber,
                                    callerName = item.recentCall.name,
                                    callStartTsSec = item.recentCall.startTS,
                                )
                            }
                            RecentCallCard(
                                item = item,
                                matchedAiRecord = matchedAiRecord,
                                onCardClick = { selectedCallForSheet = item },
                                onViewAiCallClick = {
                                    if (matchedAiRecord != null) {
                                        selectedAiRecordForDetail = matchedAiRecord
                                    }
                                },
                                onCallBackClick = {
                                    onCallNumber(
                                        item.recentCall.phoneNumber,
                                        item.displayTitle,
                                        false,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    selectedCallForSheet?.let { uiItem ->
        val callItem = uiItem.recentCall
        val actionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { selectedCallForSheet = null },
            sheetState = actionSheetState,
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            CallLogActionSheet(
                recent = callItem,
                isSavedContact = uiItem.isSavedContact,
                hasMultipleSims = uiState.hasMultipleSims,
                onCall = {
                    selectedCallForSheet = null
                    onCallNumber(callItem.phoneNumber, callItem.name.ifBlank { callItem.phoneNumber }, false)
                },
                onCallWithSim = {
                    selectedCallForSheet = null
                    onCallNumber(callItem.phoneNumber, callItem.name.ifBlank { callItem.phoneNumber }, true)
                },
                onAskAi = {
                    selectedCallForSheet = null
                    askAiTargetForRecent = callItem
                },
                onMessage = {
                    selectedCallForSheet = null
                    onSendSms(callItem.phoneNumber)
                },
                onViewHistory = {
                    selectedCallForSheet = null
                    onOpenCallHistoryDetails(callItem)
                },
                onContactAction = {
                    selectedCallForSheet = null
                    onViewOrAddContactByNumber(callItem.phoneNumber)
                },
                onCopy = {
                    selectedCallForSheet = null
                    onCopyNumber(callItem.phoneNumber)
                },
                onBlock = {
                    selectedCallForSheet = null
                    pendingBlockNumber = callItem.phoneNumber
                },
                onUnblock = {
                    selectedCallForSheet = null
                    onUnblockNumber(callItem.phoneNumber)
                },
                onDelete = {
                    selectedCallForSheet = null
                    pendingDeleteCall = callItem
                },
            )
        }
    }

    askAiTargetForRecent?.let { callTarget ->
        RelayModalBottomSheet(
            onDismissRequest = { askAiTargetForRecent = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AskAiToCallSheetContent(
                recipientName = callTarget.name.ifBlank { callTarget.phoneNumber },
                recipientNumber = callTarget.phoneNumber,
                recipientPhoto = callTarget.photoUri.takeIf { it.isNotBlank() },
                allowEditingNumber = false,
                initialPrompt = "",
                contacts = uiState.contacts,
                onPlaceAiCall = { targetNumber, name, objective ->
                    askAiTargetForRecent = null
                    onPlaceAiCall(targetNumber, name, objective)
                },
                onDismiss = { askAiTargetForRecent = null },
            )
        }
    }

    pendingBlockNumber?.let { numberToBlock ->
        AlertDialog(
            onDismissRequest = { pendingBlockNumber = null },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
            title = { Text("Block number", style = RelayTextTokens.titleLg) },
            text = {
                Text(
                    "Block calls from $numberToBlock? Future calls from this number will be rejected.",
                    style = RelayTextTokens.bodyMd,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingBlockNumber = null
                        onBlockNumber(numberToBlock)
                    },
                ) {
                    Text("Block", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBlockNumber = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingDeleteCall?.let { callToDelete ->
        val label = callToDelete.name.ifBlank { callToDelete.phoneNumber.ifBlank { "this entry" } }
        val count = callToDelete.getTotalCallCount()
        val msg = if (count > 1) {
            "Delete all $count calls in this group for $label from call history?"
        } else {
            "Delete this call log entry for $label?"
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteCall = null },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
            title = { Text("Delete call log entry", style = RelayTextTokens.titleLg) },
            text = { Text(msg, style = RelayTextTokens.bodyMd) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteCall = null
                        onDeleteRecentCall(callToDelete)
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCall = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    selectedAiRecordForDetail?.let { aiRecord ->
        RelayModalBottomSheet(
            onDismissRequest = { selectedAiRecordForDetail = null },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            AiCallDetailSheetContent(
                record = aiRecord,
                onCallBack = {
                    selectedAiRecordForDetail = null
                    if (aiRecord.phoneNumber.isNotBlank()) {
                        onCallNumber(
                            aiRecord.phoneNumber,
                            aiRecord.callerName.ifBlank { aiRecord.phoneNumber },
                            false,
                        )
                    }
                },
                onAskAiCall = {
                    selectedAiRecordForDetail = null
                    if (aiRecord.phoneNumber.isNotBlank()) {
                        onPlaceAiCall(
                            aiRecord.phoneNumber,
                            aiRecord.callerName.ifBlank { aiRecord.phoneNumber },
                            "Follow up on: ${aiRecord.shortSummary}",
                        )
                    } else {
                        onOpenAssistantTab()
                    }
                },
                onDismissAttention = {
                    AiVaultStore.dismissCallAttention(context, aiRecord.id)
                    selectedAiRecordForDetail = aiRecord.copy(
                        needsAttention = false,
                        callbackRequested = false,
                        attentionDismissed = true,
                    )
                },
                onDelete = {
                    AiVaultStore.deleteCallRecord(context, aiRecord.id)
                    selectedAiRecordForDetail = null
                },
                onDismiss = { selectedAiRecordForDetail = null },
            )
        }
    }

    selectedScheduleForReview?.let { sched ->
        val exactAllowed = remember(sched.id) {
            ScheduledAiCallScheduler.canScheduleExactAlarms(context)
        }
        RelayModalBottomSheet(
            onDismissRequest = { selectedScheduleForReview = null },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            ScheduledCallReviewSheetContent(
                scheduled = sched,
                exactAlarmsAllowed = exactAllowed,
                onOpenExactAlarmSettings = {
                    ScheduledAiCallScheduler.openExactAlarmSettings(context)
                },
                onTriggerNow = {
                    selectedScheduleForReview = null
                    ScheduledAiCallReceiver.triggerScheduledCall(context, sched.id)
                },
                onCancelSchedule = {
                    ScheduledAiCallScheduler.cancel(context, sched.id)
                    AiVaultStore.deleteScheduledCall(context, sched.id)
                    selectedScheduleForReview = null
                },
                onDismiss = { selectedScheduleForReview = null },
            )
        }
    }
}

@Composable
private fun FavoritesGridSection(
    favorites: List<FavoriteUiItem>,
    onManageClick: () -> Unit,
    onFavoriteClick: (Contact) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hasStarred = favorites.any { it.contact.starred == 1 }
            Text(
                text = if (hasStarred) "Favorites" else "Frequent contacts",
                style = RelayTextTokens.titleMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "Manage",
                style = RelayTextTokens.labelMd,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onManageClick)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }

        favorites.chunked(4).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (i in 0 until 4) {
                    val item = rowItems.getOrNull(i)
                    if (item != null) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onFavoriteClick(item.contact) }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RelayAvatar(
                                photoUri = item.contact.photoUri,
                                name = item.displayName,
                                size = 56.dp,
                                borderColor = RelayTheme.colors.surfaceContainerLowest,
                                borderWidth = 2.dp,
                            )
                            Text(
                                text = item.shortName,
                                style = RelayTextTokens.bodySm.copy(lineHeight = 15.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduledCallCapsuleCard(
    scheduled: ScheduledAiCall,
    onReviewClick: () -> Unit,
) {
    val timeLabel = remember(scheduled.scheduledAtMs) {
        ScheduledAiCallScheduler.formatScheduleTimeIst(scheduled.scheduledAtMs)
    }
    Surface(
        onClick = onReviewClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ScheduleSend,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Scheduled AI call",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                Text(
                    text = timeLabel,
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${scheduled.recipientName} • ${scheduled.preset.label}",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = scheduled.objective,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onReviewClick,
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest,
                ) {
                    Text(
                        text = "Review",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AttentionOrCallbackCapsule(
    isCallback: Boolean,
    isUrgent: Boolean,
    title: String,
    detail: String,
    phoneNumber: String,
    showViewCall: Boolean,
    onViewCall: () -> Unit,
    onCallBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val containerColor = when {
        isCallback -> MaterialTheme.colorScheme.secondaryContainer
        isUrgent -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = when {
        isCallback -> MaterialTheme.colorScheme.onSecondaryContainer
        isUrgent -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val badgeLabel = when {
        isCallback -> "Callback requested"
        isUrgent -> "Urgent • Needs attention"
        else -> "Needs your attention"
    }
    val badgeIcon = if (isCallback) Icons.Outlined.PhoneCallback else Icons.Outlined.NotificationsActive

    Surface(
        onClick = if (showViewCall) onViewCall else onCallBack,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = badgeLabel,
                        style = RelayTextTokens.labelMd,
                        color = contentColor,
                    )
                }
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Mark done",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Text(
                text = title,
                style = RelayTextTokens.titleMd,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = RelayTextTokens.bodySm,
                    color = contentColor.copy(alpha = 0.9f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showViewCall) {
                    Surface(
                        onClick = onViewCall,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                    ) {
                        Text(
                            text = "View call",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                if (phoneNumber.isNotBlank()) {
                    Surface(
                        onClick = onCallBack,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = if (isCallback) "Call back" else "Call",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCallRecordCard(
    record: AiCallRecord,
    onViewCallClick: () -> Unit,
    onCallBackClick: () -> Unit,
) {
    val timeText = remember(record.startedAtMs) {
        SimpleDateFormat("MMM d, h:mm a", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(Date(record.startedAtMs))
    }
    val directionLabel = when (record.direction) {
        "self" -> "Self Call (AI)"
        "outgoing", "outbound" -> "AI Outbound"
        else -> "AI Screened"
    }

    Surface(
        onClick = onViewCallClick,
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RelayAvatar(
                    photoUri = null,
                    name = record.callerName.ifBlank { record.phoneNumber.ifBlank { "Jarvis" } },
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.callerName.ifBlank { record.phoneNumber.ifBlank { "Jarvis Call" } },
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$directionLabel • ${record.modeLabel} • $timeText",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (record.phoneNumber.isNotBlank() && record.direction != "self") {
                    Surface(
                        onClick = onCallBackClick,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Call,
                                contentDescription = "Call back ${record.callerName}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Stitch recent/code.html inner summary + View call pill
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = record.shortSummary.ifBlank { "Tap to inspect transcript" },
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = onViewCallClick,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "View call",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentCallCard(
    item: RecentCallUiItem,
    matchedAiRecord: AiCallRecord? = null,
    onCardClick: () -> Unit,
    onViewAiCallClick: () -> Unit = {},
    onCallBackClick: () -> Unit,
) {
    val recent = item.recentCall
    val directionIcon = when (recent.type) {
        Calls.MISSED_TYPE, Calls.REJECTED_TYPE -> Icons.AutoMirrored.Outlined.CallMissed
        Calls.BLOCKED_TYPE -> Icons.Outlined.Block
        Calls.VOICEMAIL_TYPE -> Icons.Outlined.Voicemail
        Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Outlined.CallMade
        else -> Icons.AutoMirrored.Outlined.CallReceived
    }

    val monoStyle = RelayTextTokens.monoSm.toSpanStyle()
    val subtitle = remember(item.typeLabel, item.formattedTime, item.durationSuffix, monoStyle) {
        buildAnnotatedString {
            append("${item.typeLabel} • ")
            if (item.formattedTime.contains(':')) {
                withStyle(monoStyle) {
                    append(item.formattedTime)
                }
            } else {
                append(item.formattedTime)
            }
            append(item.durationSuffix)
        }
    }

    Surface(
        onClick = onCardClick,
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RelayAvatar(
                    photoUri = recent.photoUri,
                    name = item.displayTitle,
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${item.displayTitle}${item.countSuffix}",
                        style = RelayTextTokens.titleMd,
                        color = if (item.isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = directionIcon,
                            contentDescription = null,
                            tint = if (item.isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = subtitle,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (item.simBadgeLabel != null) {
                        Text(
                            text = item.simBadgeLabel,
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (!recent.isUnknownNumber && recent.phoneNumber.isNotBlank()) {
                    Surface(
                        onClick = onCallBackClick,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Call,
                                contentDescription = "Call back ${item.displayTitle}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (matchedAiRecord != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RelayTheme.colors.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = matchedAiRecord.shortSummary.ifBlank { "Tap to inspect transcript" },
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onViewAiCallClick,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "View call",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRowCard(
    item: ContactUiItem,
    onOpenDetails: () -> Unit,
    onCall: () -> Unit,
) {
    Surface(
        onClick = onOpenDetails,
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RelayAvatar(
                photoUri = item.contact.photoUri,
                name = item.displayName,
                size = 40.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.primaryNumber.isNotBlank()) {
                    Text(
                        text = item.primaryNumber,
                        style = RelayTextTokens.monoSm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.primaryNumber.isNotBlank()) {
                Surface(
                    onClick = onCall,
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLow,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = "Call ${item.displayName}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallLogActionSheet(
    recent: RecentCall,
    isSavedContact: Boolean,
    hasMultipleSims: Boolean,
    onCall: () -> Unit,
    onCallWithSim: () -> Unit,
    onAskAi: () -> Unit,
    onMessage: () -> Unit,
    onViewHistory: () -> Unit,
    onContactAction: () -> Unit,
    onCopy: () -> Unit,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    onDelete: () -> Unit,
) {
    val displayTitle = recent.name.ifBlank { recent.phoneNumber.ifBlank { "Unknown" } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val hasValidNumber = !recent.isUnknownNumber && recent.phoneNumber.isNotBlank()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RelayAvatar(photoUri = recent.photoUri, name = displayTitle, size = 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(displayTitle, style = RelayTextTokens.titleLg, color = MaterialTheme.colorScheme.onSurface)
                if (hasValidNumber) {
                    Text(recent.phoneNumber, style = RelayTextTokens.monoMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        if (hasValidNumber) {
            SheetActionItem(Icons.Outlined.Call, "Call", onClick = onCall)
            if (hasMultipleSims) {
                SheetActionItem(Icons.Outlined.SimCard, "Call with SIM picker", onClick = onCallWithSim)
            }
            SheetActionItem(Icons.Outlined.AutoAwesome, "Ask AI to call", tint = MaterialTheme.colorScheme.primary, onClick = onAskAi)
            SheetActionItem(Icons.Outlined.ChatBubbleOutline, "Send message", onClick = onMessage)
            SheetActionItem(Icons.Outlined.History, "Full call history", onClick = onViewHistory)
            SheetActionItem(
                Icons.Outlined.Person,
                if (isSavedContact) "View / edit contact" else "Save to contacts",
                onClick = onContactAction,
            )
            SheetActionItem(Icons.Outlined.ContentCopy, "Copy number", onClick = onCopy)
            if (recent.type == Calls.BLOCKED_TYPE) {
                SheetActionItem(Icons.Outlined.CheckCircleOutline, "Unblock number", tint = MaterialTheme.colorScheme.primary, onClick = onUnblock)
            } else {
                SheetActionItem(Icons.Outlined.Block, "Block number", tint = MaterialTheme.colorScheme.error, onClick = onBlock)
            }
        }
        SheetActionItem(Icons.Outlined.DeleteOutline, "Delete call log entry", tint = MaterialTheme.colorScheme.error, onClick = onDelete)
    }
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, style = RelayTextTokens.bodyLg, color = tint)
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, style = RelayTextTokens.titleMd, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = subtitle,
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
