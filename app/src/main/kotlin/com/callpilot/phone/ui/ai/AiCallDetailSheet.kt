package com.callpilot.phone.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ScheduleSend
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneCallback
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiCallRecord
import com.callpilot.phone.ai.MemoryScope
import com.callpilot.phone.ai.MemoryTimeWindow
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.contacts.Contact
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun AiCallDetailSheetContent(
    record: AiCallRecord,
    onCallBack: () -> Unit,
    onAskAiCall: () -> Unit,
    onDismissAttention: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val timeText = remember(record.startedAtMs) {
        SimpleDateFormat("MMM d, h:mm a 'IST'", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(Date(record.startedAtMs))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            RelayAvatar(photoUri = null, name = record.callerName, size = 40.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.callerName,
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        val dirLabel = when (record.direction) {
                            "self" -> "Self Call (AI)"
                            "outgoing", "outbound" -> "AI Outbound"
                            else -> "AI Screened"
                        }
                        append(dirLabel)
                        append(" • ")
                        append(record.modeLabel)
                        if (record.durationSec > 0) append(" • ${record.durationSec}s")
                        append(" • $timeText")
                    },
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete call record",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        // AI Summary Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "AI Summary",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (record.callbackRequested) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhoneCallback,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "Callback",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = record.shortSummary.ifBlank { "AI handled call recorded." },
                    style = RelayTextTokens.bodyLg,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if ((record.needsAttention || record.callbackRequested) && !record.attentionDismissed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = record.attentionReason ?: "Needs your attention",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onDismissAttention,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLowest,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Mark done",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (record.savedNotesSummary.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Saved Caller Notes",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    record.savedNotesSummary.forEach { note ->
                        Text(
                            text = "• $note",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        Text(
            text = "Call Transcript (${record.transcript.size})",
            style = RelayTextTokens.titleMd,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 320.dp)
                .background(RelayTheme.colors.surfaceContainerLow, RoundedCornerShape(16.dp))
                .padding(10.dp),
        ) {
            if (record.transcript.isEmpty()) {
                Text(
                    text = "No spoken transcript captured for this call.",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(record.transcript, key = { "${it.id}_${it.speaker}" }) { entry ->
                        TranscriptBubble(entry)
                    }
                }
            }
        }

        if (record.phoneNumber.isNotBlank() && record.direction != "self") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onCallBack,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp),
                ) {
                    Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Call back", style = RelayTextTokens.labelLg)
                }
                OutlinedButton(
                    onClick = onAskAiCall,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ask AI", style = RelayTextTokens.labelLg)
                }
            }
        }
    }
}

@Composable
fun ScheduledCallReviewSheetContent(
    scheduled: ScheduledAiCall,
    exactAlarmsAllowed: Boolean,
    onOpenExactAlarmSettings: () -> Unit,
    onTriggerNow: () -> Unit,
    onCancelSchedule: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                text = "Scheduled AI Call",
                style = RelayTextTokens.headlineMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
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
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = ScheduledAiCallScheduler.formatScheduleTimeIst(scheduled.scheduledAtMs),
                            style = RelayTextTokens.monoMd,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    Surface(shape = CircleShape, color = RelayTheme.colors.surfaceContainerLowest) {
                        Text(
                            text = scheduled.preset.label,
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = scheduled.recipientName,
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = scheduled.phoneNumber,
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                )
                Text(
                    text = scheduled.objective,
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }

        if (!exactAlarmsAllowed) {
            Surface(
                onClick = onOpenExactAlarmSettings,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Allow Alarms & Reminders permission so scheduled AI calls fire on the exact minute.",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onTriggerNow,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .weight(1.2f)
                    .defaultMinSize(minHeight = 46.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Call Now", style = RelayTextTokens.labelLg)
            }
            OutlinedButton(
                onClick = onCancelSchedule,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 46.dp),
            ) {
                Text("Cancel", style = RelayTextTokens.labelLg, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun AddMemoryRuleSheetContent(
    contacts: List<Contact>,
    onSave: (
        instruction: String,
        scope: MemoryScope,
        contactName: String?,
        contactNumber: String?,
        timeWindow: MemoryTimeWindow,
        expiresAtMs: Long?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var instruction by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf(MemoryScope.CONTACT_SPECIFIC) }
    var contactQuery by remember { mutableStateOf("") }
    var selectedContactName by remember { mutableStateOf<String?>(null) }
    var selectedContactNumber by remember { mutableStateOf<String?>(null) }
    var timeWindow by remember { mutableStateOf(MemoryTimeWindow.ANYTIME) }
    var durationChoice by remember { mutableStateOf<Int?>(null) } // null = Forever, >0 = minutes, -1 = Until midnight

    val matchedContacts = remember(contactQuery, contacts, scope) {
        val q = contactQuery.trim().lowercase()
        if (scope != MemoryScope.CONTACT_SPECIFIC || q.isEmpty()) {
            emptyList()
        } else {
            contacts.mapNotNull { c ->
                val num = c.phoneNumbers.firstOrNull()?.normalizedNumber
                    ?: c.phoneNumbers.firstOrNull()?.value
                    ?: return@mapNotNull null
                val name = c.name.ifBlank { num }
                if (name.lowercase().contains(q) || num.contains(q)) Triple(c, name, num) else null
            }.take(4)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                }
            }
            Text("Add AI Memory Rule", style = RelayTextTokens.headlineMd, color = MaterialTheme.colorScheme.onSurface)
        }

        // Scope Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MemoryScope.entries.forEach { sc ->
                val sel = scope == sc
                Surface(
                    onClick = { scope = sc },
                    shape = CircleShape,
                    color = if (sel) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                ) {
                    Text(
                        text = sc.label,
                        style = RelayTextTokens.labelMd,
                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (scope == MemoryScope.CONTACT_SPECIFIC) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Verified saved contact", style = RelayTextTokens.labelSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (contactQuery.isEmpty()) {
                            Text("Search saved contact (e.g. Ayush)", style = RelayTextTokens.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        BasicTextField(
                            value = contactQuery,
                            onValueChange = {
                                contactQuery = it
                                selectedContactName = it.trim().takeIf { s -> s.isNotEmpty() }
                                selectedContactNumber = null
                            },
                            singleLine = true,
                            textStyle = RelayTextTokens.bodyLg.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    matchedContacts.forEach { (c, name, num) ->
                        Surface(
                            onClick = {
                                contactQuery = name
                                selectedContactName = name
                                selectedContactNumber = num
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                RelayAvatar(photoUri = c.photoUri.takeIf { it.isNotBlank() }, name = name, size = 30.dp)
                                Column {
                                    Text(name, style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.onSurface)
                                    Text(num, style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 84.dp)
                    .padding(12.dp),
            ) {
                if (instruction.isEmpty()) {
                    Text(
                        text = "What should Jarvis remember / say? (e.g. Tell him I am at football and free after 9 PM)",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    textStyle = RelayTextTokens.bodyLg.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_rule_instruction_input"),
                )
            }
        }

        // Time Window Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MemoryTimeWindow.entries.forEach { win ->
                val sel = timeWindow == win
                Surface(
                    onClick = { timeWindow = win },
                    shape = CircleShape,
                    color = if (sel) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                ) {
                    Text(
                        text = win.shortLabel,
                        style = RelayTextTokens.labelSm,
                        color = if (sel) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Duration",
                style = RelayTextTokens.labelMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val durationOptions = listOf(
                null to "Always keep",
                120 to "2 hours",
                -1 to "Until midnight",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                durationOptions.forEach { (mode, label) ->
                    val sel = durationChoice == mode
                    Surface(
                        onClick = { durationChoice = mode },
                        shape = CircleShape,
                        color = if (sel) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                    ) {
                        Text(
                            text = label,
                            style = RelayTextTokens.labelSm,
                            color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }

        val canSave = instruction.isNotBlank() &&
            (scope != MemoryScope.CONTACT_SPECIFIC || !selectedContactName.isNullOrBlank())
        if (!canSave) {
            Text(
                text = if (scope == MemoryScope.CONTACT_SPECIFIC && selectedContactName.isNullOrBlank()) {
                    "Pick a saved contact above and add an instruction"
                } else {
                    "Enter an instruction for Jarvis to remember"
                },
                style = RelayTextTokens.labelSm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = {
                val now = System.currentTimeMillis()
                val computedExpiryMs = when (val choice = durationChoice) {
                    null -> null
                    -1 -> {
                        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
                            set(java.util.Calendar.HOUR_OF_DAY, 23)
                            set(java.util.Calendar.MINUTE, 59)
                            set(java.util.Calendar.SECOND, 59)
                            set(java.util.Calendar.MILLISECOND, 999)
                        }
                        cal.timeInMillis
                    }
                    else -> now + choice * 60_000L
                }
                onSave(
                    instruction.trim(),
                    scope,
                    selectedContactName,
                    selectedContactNumber,
                    timeWindow,
                    computedExpiryMs,
                )
            },
            enabled = canSave,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp),
        ) {
            Text("Save AI Memory", style = RelayTextTokens.labelLg)
        }
    }
}

@Composable
fun ManualScheduleCallSheetContent(
    contacts: List<Contact>,
    onSchedule: (recipientName: String, phoneNumber: String, objective: String, scheduledAtMs: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var numberInput by remember { mutableStateOf("") }
    var selectedName by remember { mutableStateOf("") }
    var selectedNumber by remember { mutableStateOf("") }
    var objective by remember { mutableStateOf("") }
    var delayChoiceMinutes by remember { mutableIntStateOf(15) }

    val matching = remember(numberInput, contacts) {
        val q = numberInput.trim().lowercase()
        if (q.isEmpty()) emptyList() else {
            contacts.mapNotNull { c ->
                val num = c.phoneNumbers.firstOrNull()?.normalizedNumber
                    ?: c.phoneNumbers.firstOrNull()?.value
                    ?: return@mapNotNull null
                val name = c.name.ifBlank { num }
                if ((name.lowercase().contains(q) || num.contains(q)) && num != numberInput.trim()) {
                    Triple(c, name, num)
                } else {
                    null
                }
            }.take(4)
        }
    }

    val hasValidNumber = numberInput.count { it.isDigit() } >= 3
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                }
            }
            Text("Schedule AI Call", style = RelayTextTokens.headlineMd, color = MaterialTheme.colorScheme.onSurface)
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = selectedName.ifBlank { "Contact or phone number" },
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (numberInput.isEmpty()) {
                        Text("Search contact or type +91...", style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = numberInput,
                        onValueChange = { updated ->
                            numberInput = updated
                            if (selectedName.isNotEmpty() && updated.trim() != selectedNumber.trim()) {
                                selectedName = ""
                                selectedNumber = ""
                            }
                        },
                        singleLine = true,
                        textStyle = RelayTextTokens.monoMd.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                matching.forEach { (c, name, num) ->
                    Surface(
                        onClick = {
                            numberInput = num
                            selectedName = name
                            selectedNumber = num
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RelayAvatar(photoUri = c.photoUri.takeIf { it.isNotBlank() }, name = name, size = 30.dp)
                            Column {
                                Text(name, style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.onSurface)
                                Text(num, style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 76.dp)
                    .padding(12.dp),
            ) {
                if (objective.isEmpty()) {
                    Text(
                        text = "What should Jarvis say or ask on the call?",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = objective,
                    onValueChange = { objective = it },
                    textStyle = RelayTextTokens.bodyLg.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        com.callpilot.phone.ui.components.RelayFlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            listOf(1 to "1m", 5 to "5m", 15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h").forEach { (mins, label) ->
                val sel = delayChoiceMinutes == mins
                Surface(
                    onClick = { delayChoiceMinutes = mins },
                    shape = CircleShape,
                    color = if (sel) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "In $label",
                            style = RelayTextTokens.labelMd,
                            color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        val previewTriggerAtMs = System.currentTimeMillis() + delayChoiceMinutes * 60_000L
        val previewTimeLabel = remember(delayChoiceMinutes) {
            ScheduledAiCallScheduler.formatScheduleTimeIst(previewTriggerAtMs)
        }
        Text(
            text = "Call will start at $previewTimeLabel",
            style = RelayTextTokens.labelMd,
            color = MaterialTheme.colorScheme.primary,
        )

        val canSchedule = hasValidNumber && objective.isNotBlank()
        if (!canSchedule) {
            Text(
                text = if (!hasValidNumber) {
                    "Pick a contact or enter at least 3 digits above"
                } else {
                    "Add what Jarvis should say or ask above"
                },
                style = RelayTextTokens.labelSm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = {
                val triggerAt = System.currentTimeMillis() + delayChoiceMinutes * 60_000L
                onSchedule(
                    selectedName.ifBlank { numberInput.trim() },
                    numberInput.trim(),
                    objective.trim(),
                    triggerAt,
                )
            },
            enabled = canSchedule,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp),
        ) {
            Text("Schedule AI Call", style = RelayTextTokens.labelLg)
        }
    }
}
