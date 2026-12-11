package com.callpilot.phone.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.JarvisAgentTools
import com.callpilot.phone.ai.ModeScheduleManager
import com.callpilot.phone.ai.ScheduledModeRule
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import java.util.Calendar
import java.util.TimeZone

/**
 * Light-theme user-friendly bottom sheet for setting timed Assistant Modes
 * ("Keep active for 30m / 1h / 2h / custom or Until I turn off") or scheduling
 * future mode windows (e.g., Sleep at 11:00 PM -> 7:00 AM).
 */
@Composable
fun ModeScheduleSheetContent(
    initialMode: AssistantMode,
    activeRevertTo: AssistantMode,
    scheduledModes: List<ScheduledModeRule>,
    onActivateNow: (mode: AssistantMode, durationMinutes: Int?, revertTo: AssistantMode) -> Unit,
    onScheduleLater: (mode: AssistantMode, startsAtMs: Long, durationMinutes: Int?, revertTo: AssistantMode) -> Unit,
    onCancelScheduled: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeCandidateModes = remember {
        AssistantMode.entries.filter { it != AssistantMode.OFF }
    }
    var selectedMode by remember(initialMode) {
        mutableStateOf(if (initialMode == AssistantMode.OFF) AssistantMode.BUSY else initialMode)
    }
    var scheduleForLater by remember { mutableStateOf(false) }
    var durationMinutes by remember { mutableIntStateOf(120) } // friendly default 2h in customizer
    var isUntilTurnedOff by remember { mutableStateOf(false) }
    var revertToMode by remember(activeRevertTo) {
        mutableStateOf(if (activeRevertTo == AssistantMode.BUSY) AssistantMode.BUSY else AssistantMode.OFF)
    }

    val nowMs = remember { System.currentTimeMillis() }
    var startAtMs by remember(nowMs) { mutableLongStateOf(nowMs + 30 * 60_000L) }

    val startPresets = remember(nowMs) {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        fun nextClockIst(hour24: Int, minute: Int): Long {
            val cal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= nowMs + 60_000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
        listOf(
            "In 30m" to (nowMs + 30 * 60_000L),
            "In 1h" to (nowMs + 60 * 60_000L),
            "10:00 PM" to nextClockIst(22, 0),
            "11:00 PM" to nextClockIst(23, 0),
            "9:00 AM" to nextClockIst(9, 0),
        )
    }

    val durationPresets = remember {
        listOf(
            "Until off" to null,
            "30 mins" to 30,
            "1 hour" to 60,
            "2 hours" to 120,
            "4 hours" to 240,
            "8 hours" to 480,
        )
    }

    val effectiveStartMs = if (scheduleForLater) startAtMs else nowMs
    val effectiveDuration = if (isUntilTurnedOff && !scheduleForLater) null else durationMinutes.coerceAtLeast(15)
    val effectiveEndMs = effectiveDuration?.let { effectiveStartMs + it * 60_000L }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp),
                    )
                }
                Column {
                    Text(
                        text = "Mode Timer & Schedule",
                        style = RelayTextTokens.titleLg,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Set how long a mode stays on or schedule it for later",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close mode schedule sheet")
            }
        }

        // Mode picker grid (no horizontal scroll)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mode", style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
            activeCandidateModes.chunked(3).forEach { rowModes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowModes.forEach { m ->
                        val picked = selectedMode == m
                        Surface(
                            onClick = { selectedMode = m },
                            shape = RoundedCornerShape(14.dp),
                            color = if (picked) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                            border = if (picked) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = m.label,
                                    style = RelayTextTokens.labelMd,
                                    color = if (picked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(3 - rowModes.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // When to start: Start Now vs Schedule Later
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                false to "Start Now",
                true to "Schedule Later",
            ).forEach { (isLater, label) ->
                val picked = scheduleForLater == isLater
                Surface(
                    onClick = {
                        scheduleForLater = isLater
                        if (isLater) isUntilTurnedOff = false
                    },
                    shape = CircleShape,
                    color = if (picked) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = RelayTextTokens.labelMd,
                            color = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (scheduleForLater) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Starts at ${ModeScheduleManager.formatClockIst(startAtMs, nowMs)}",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    startPresets.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            row.forEach { (label, epochMs) ->
                                Surface(
                                    onClick = { startAtMs = epochMs },
                                    shape = RoundedCornerShape(12.dp),
                                    color = RelayTheme.colors.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(label, style = RelayTextTokens.labelSm, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            repeat(3 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    com.callpilot.phone.ui.components.RelayAdaptiveButtonRow(
                        horizontalSpacing = 8.dp,
                        verticalSpacing = 8.dp,
                    ) {
                        OutlinedButton(
                            onClick = { startAtMs = maxOf(nowMs + 5 * 60_000L, startAtMs - 15 * 60_000L) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("-15m", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { startAtMs += 15 * 60_000L },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("+15m", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { startAtMs += 60 * 60_000L },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("+1h", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // For how long?
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "For how long?",
                style = RelayTextTokens.labelMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            durationPresets.filter { !scheduleForLater || it.second != null }.chunked(3).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { (label, mins) ->
                        val picked = if (mins == null) isUntilTurnedOff else (!isUntilTurnedOff && durationMinutes == mins)
                        Surface(
                            onClick = {
                                if (mins == null) {
                                    isUntilTurnedOff = true
                                } else {
                                    isUntilTurnedOff = false
                                    durationMinutes = mins
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (picked) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                            border = if (picked) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = RelayTextTokens.labelMd,
                                    color = if (picked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(3 - pair.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            if (!isUntilTurnedOff) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { durationMinutes = (durationMinutes - 15).coerceAtLeast(15) },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("-15m") }
                    Text(
                        text = "${JarvisAgentTools.formatDurationMinutesShort(durationMinutes)} • Ends ${ModeScheduleManager.formatClockIst(effectiveEndMs ?: nowMs, nowMs)}",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    OutlinedButton(
                        onClick = { durationMinutes = (durationMinutes + 15).coerceAtMost(24 * 60) },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("+15m") }
                }
            }
        }

        // Revert mode when timer completes
        if (!isUntilTurnedOff || scheduleForLater) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "When time ends, switch to",
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        AssistantMode.OFF to "Turn Off",
                        AssistantMode.BUSY to "Busy mode",
                    ).filter { it.first != selectedMode }.forEach { (rMode, rLabel) ->
                        val picked = revertToMode == rMode
                        Surface(
                            onClick = { revertToMode = rMode },
                            shape = CircleShape,
                            color = if (picked) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = rLabel,
                                    style = RelayTextTokens.labelMd,
                                    color = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = {
                if (scheduleForLater) {
                    onScheduleLater(selectedMode, startAtMs, effectiveDuration, revertToMode)
                } else {
                    onActivateNow(selectedMode, effectiveDuration, revertToMode)
                }
                onDismiss()
            },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 50.dp),
        ) {
            Text(
                text = if (scheduleForLater) {
                    "Schedule ${selectedMode.label} Mode"
                } else if (effectiveDuration != null) {
                    "Set ${selectedMode.label} for ${JarvisAgentTools.formatDurationMinutesShort(effectiveDuration)}"
                } else {
                    "Keep ${selectedMode.label} On Until Turned Off"
                },
                style = RelayTextTokens.labelLg.copy(fontWeight = FontWeight.SemiBold),
            )
        }

        if (scheduledModes.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Upcoming Scheduled Modes (${scheduledModes.size})",
                    style = RelayTextTokens.labelLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                scheduledModes.forEach { rule ->
                    val startLabel = ModeScheduleManager.formatClockIst(rule.startsAtMs, nowMs)
                    val endLabel = rule.endsAtMs?.let { " -> ${ModeScheduleManager.formatClockIst(it, nowMs)} (${rule.revertTo.label})" }
                        ?: " -> Until turned off"
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${rule.mode.label} Mode",
                                    style = RelayTextTokens.labelLg,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "$startLabel$endLabel",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onCancelScheduled(rule.id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Cancel scheduled mode",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
