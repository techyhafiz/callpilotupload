package com.callpilot.phone.ai

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong

data class ScheduledModeRule(
    val id: Long,
    val mode: AssistantMode,
    val startsAtMs: Long,
    val endsAtMs: Long? = null,
    val revertTo: AssistantMode = AssistantMode.OFF,
)

data class ModeScheduleState(
    val activeMode: AssistantMode = AssistantMode.BUSY,
    val activeExpiresAtMs: Long = 0L,
    val activeRevertTo: AssistantMode = AssistantMode.OFF,
    val scheduledModes: List<ScheduledModeRule> = emptyList(),
)

/**
 * Coordinates temporary timed Assistant Modes ("Exam for 2 hours, then Off") and
 * future scheduled mode windows ("Sleep at 11:00 PM for 8 hours") with AlarmManager wakeup
 * AND lazy synchronous expiration checks on every incoming call or UI resume.
 */
object ModeScheduleManager {
    private val lock = Any()
    private val idGen = AtomicLong(System.currentTimeMillis())

    @Volatile
    private var loaded = false

    private val _state = MutableStateFlow(ModeScheduleState())
    val state: StateFlow<ModeScheduleState> = _state.asStateFlow()

    private fun nextId(): Long = idGen.incrementAndGet()

    fun ensureLoaded(context: Context): ModeScheduleState {
        synchronized(lock) {
            if (!loaded) {
                val cfg = context.applicationContext.config
                val mode = runCatching { AssistantMode.valueOf(cfg.assistantModeName) }
                    .getOrDefault(AssistantMode.BUSY)
                val revert = runCatching { AssistantMode.valueOf(cfg.activeModeRevertToName) }
                    .getOrDefault(AssistantMode.OFF)
                val expiresAt = cfg.activeModeExpiresAtMs
                val scheduled = decodeScheduledModes(cfg.scheduledModesJson)
                _state.value = ModeScheduleState(
                    activeMode = mode,
                    activeExpiresAtMs = expiresAt,
                    activeRevertTo = revert,
                    scheduledModes = scheduled,
                )
                loaded = true
            }
            return _state.value
        }
    }

    /**
     * Evaluates elapsed scheduled mode starts and expirations synchronously against [nowMs],
     * updates persisted config + active call preset if anything transitioned, and returns
     * the authoritative current [AssistantMode].
     */
    fun resolveAndSyncCurrentMode(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        scheduleAlarms: Boolean = true,
    ): AssistantMode {
        val appCtx = context.applicationContext
        var mutated = false
        val nextState = synchronized(lock) {
            ensureLoaded(appCtx)
            var mode = _state.value.activeMode
            var expiresAt = _state.value.activeExpiresAtMs
            var revertTo = _state.value.activeRevertTo
            val remaining = mutableListOf<ScheduledModeRule>()

            for (rule in _state.value.scheduledModes.sortedBy { it.startsAtMs }) {
                if (rule.startsAtMs <= nowMs) {
                    mutated = true
                    val endMs = rule.endsAtMs
                    if (endMs == null || endMs > nowMs) {
                        mode = rule.mode
                        expiresAt = endMs ?: 0L
                        revertTo = rule.revertTo
                    }
                } else {
                    remaining.add(rule)
                }
            }

            if (expiresAt in 1L..nowMs && mode != AssistantMode.OFF) {
                mutated = true
                mode = revertTo
                expiresAt = 0L
                revertTo = AssistantMode.OFF
            }

            val updated = ModeScheduleState(
                activeMode = mode,
                activeExpiresAtMs = expiresAt,
                activeRevertTo = revertTo,
                scheduledModes = remaining,
            )
            if (mutated) {
                persistState(appCtx, updated)
                _state.value = updated
            }
            updated
        }

        if (mutated) {
            AiCallSessionManager.setActivePreset(nextState.activeMode)
            CallPilotWidgetUpdater.refreshAll(appCtx)
        }
        if (scheduleAlarms) {
            armNextBoundaryAlarm(appCtx, nextState, nowMs)
        }
        return nextState.activeMode
    }

    fun activateMode(
        context: Context,
        mode: AssistantMode,
        durationMinutes: Int? = null,
        explicitExpiresAtMs: Long? = null,
        revertTo: AssistantMode = AssistantMode.OFF,
        nowMs: Long = System.currentTimeMillis(),
    ): ModeScheduleState {
        val appCtx = context.applicationContext
        val cleanRevert = if (revertTo == mode) AssistantMode.OFF else revertTo
        val expiresAt = when {
            mode == AssistantMode.OFF -> 0L
            explicitExpiresAtMs != null && explicitExpiresAtMs > nowMs -> explicitExpiresAtMs
            durationMinutes != null && durationMinutes > 0 -> nowMs + durationMinutes * 60_000L
            else -> 0L
        }
        val next = synchronized(lock) {
            ensureLoaded(appCtx)
            val updated = _state.value.copy(
                activeMode = mode,
                activeExpiresAtMs = expiresAt,
                activeRevertTo = if (expiresAt > 0L) cleanRevert else AssistantMode.OFF,
            )
            persistState(appCtx, updated)
            _state.value = updated
            updated
        }
        AiCallSessionManager.setActivePreset(mode)
        armNextBoundaryAlarm(appCtx, next, nowMs)
        CallPilotWidgetUpdater.refreshAll(appCtx)
        return next
    }

    fun clearActiveTimer(context: Context): ModeScheduleState {
        val appCtx = context.applicationContext
        val next = synchronized(lock) {
            ensureLoaded(appCtx)
            val updated = _state.value.copy(
                activeExpiresAtMs = 0L,
                activeRevertTo = AssistantMode.OFF,
            )
            persistState(appCtx, updated)
            _state.value = updated
            updated
        }
        armNextBoundaryAlarm(appCtx, next, System.currentTimeMillis())
        CallPilotWidgetUpdater.refreshAll(appCtx)
        return next
    }

    fun scheduleFutureMode(
        context: Context,
        mode: AssistantMode,
        startsAtMs: Long,
        durationMinutes: Int? = null,
        explicitEndsAtMs: Long? = null,
        revertTo: AssistantMode = AssistantMode.OFF,
        nowMs: Long = System.currentTimeMillis(),
    ): ScheduledModeRule {
        val appCtx = context.applicationContext
        val cleanStart = maxOf(nowMs + 5_000L, startsAtMs)
        val endsAt = when {
            explicitEndsAtMs != null && explicitEndsAtMs > cleanStart -> explicitEndsAtMs
            durationMinutes != null && durationMinutes > 0 -> cleanStart + durationMinutes * 60_000L
            else -> null
        }
        val rule = ScheduledModeRule(
            id = nextId(),
            mode = mode,
            startsAtMs = cleanStart,
            endsAtMs = endsAt,
            revertTo = if (revertTo == mode) AssistantMode.OFF else revertTo,
        )
        val next = synchronized(lock) {
            ensureLoaded(appCtx)
            val updatedList = (_state.value.scheduledModes + rule)
                .sortedBy { it.startsAtMs }
                .take(24)
            val updated = _state.value.copy(scheduledModes = updatedList)
            persistState(appCtx, updated)
            _state.value = updated
            updated
        }
        armNextBoundaryAlarm(appCtx, next, nowMs)
        CallPilotWidgetUpdater.refreshAll(appCtx)
        return rule
    }

    fun cancelScheduledMode(context: Context, id: Long): ModeScheduleState {
        val appCtx = context.applicationContext
        val next = synchronized(lock) {
            ensureLoaded(appCtx)
            val updatedList = _state.value.scheduledModes.filterNot { it.id == id }
            val updated = _state.value.copy(scheduledModes = updatedList)
            persistState(appCtx, updated)
            _state.value = updated
            updated
        }
        armNextBoundaryAlarm(appCtx, next, System.currentTimeMillis())
        CallPilotWidgetUpdater.refreshAll(appCtx)
        return next
    }

    fun onAlarmTriggered(context: Context) {
        resolveAndSyncCurrentMode(context.applicationContext)
    }

    fun rescheduleAll(context: Context) {
        resolveAndSyncCurrentMode(context.applicationContext)
    }

    fun formatClockIst(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val targetCal = java.util.Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        val nowCal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val sameDay = targetCal.get(java.util.Calendar.YEAR) == nowCal.get(java.util.Calendar.YEAR) &&
            targetCal.get(java.util.Calendar.DAY_OF_YEAR) == nowCal.get(java.util.Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "h:mm a" else "MMM d, h:mm a"
        return SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = tz }.format(Date(epochMs))
    }

    fun formatRemainingShort(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffMs = expiresAtMs - nowMs
        if (diffMs <= 0L) return "Ending now"
        val totalMins = ((diffMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
        val hrs = totalMins / 60
        val mins = totalMins % 60
        return when {
            hrs > 0 && mins > 0 -> "${hrs}h ${mins}m left"
            hrs > 0 -> "${hrs}h left"
            else -> "${mins}m left"
        }
    }

    fun resetForTest(context: Context) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            loaded = true
            val reset = ModeScheduleState(
                activeMode = AssistantMode.BUSY,
                activeExpiresAtMs = 0L,
                activeRevertTo = AssistantMode.OFF,
                scheduledModes = emptyList(),
            )
            persistState(appCtx, reset)
            _state.value = reset
        }
    }

    private fun armNextBoundaryAlarm(
        context: Context,
        state: ModeScheduleState,
        nowMs: Long,
    ) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val nextStart = state.scheduledModes.minOfOrNull { it.startsAtMs }
        val activeEnd = state.activeExpiresAtMs.takeIf { it > nowMs && state.activeMode != AssistantMode.OFF }
        val nextBoundary = listOfNotNull(nextStart, activeEnd).minOrNull()

        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_MODE_ALARM,
            Intent(context, ModeScheduleReceiver::class.java).apply {
                action = ACTION_TRIGGER_MODE_BOUNDARY
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching { am.cancel(pi) }
        if (nextBoundary == null) return

        val triggerAt = maxOf(nowMs + 1_000L, nextBoundary)
        if (ScheduledAiCallScheduler.canScheduleExactAlarms(context)) {
            runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }.onFailure {
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
            }
        } else {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun persistState(context: Context, state: ModeScheduleState) {
        val cfg = context.config
        cfg.assistantModeName = state.activeMode.name
        cfg.activeModeExpiresAtMs = state.activeExpiresAtMs
        cfg.activeModeRevertToName = state.activeRevertTo.name
        cfg.scheduledModesJson = encodeScheduledModes(state.scheduledModes)
    }

    private fun encodeScheduledModes(list: List<ScheduledModeRule>): String {
        if (list.isEmpty()) return ""
        val arr = JSONArray()
        for (item in list) {
            val o = JSONObject()
                .put("id", item.id)
                .put("mode", item.mode.name)
                .put("startsAtMs", item.startsAtMs)
                .put("revertTo", item.revertTo.name)
            item.endsAtMs?.let { o.put("endsAtMs", it) }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun decodeScheduledModes(raw: String): List<ScheduledModeRule> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val mode = runCatching { AssistantMode.valueOf(o.optString("mode")) }.getOrNull() ?: continue
                    val start = o.optLong("startsAtMs", 0L)
                    if (start <= 0L) continue
                    val end = if (o.has("endsAtMs") && !o.isNull("endsAtMs")) o.optLong("endsAtMs") else null
                    val revert = runCatching { AssistantMode.valueOf(o.optString("revertTo")) }
                        .getOrDefault(AssistantMode.OFF)
                    add(
                        ScheduledModeRule(
                            id = o.optLong("id", nextId()),
                            mode = mode,
                            startsAtMs = start,
                            endsAtMs = end,
                            revertTo = revert,
                        ),
                    )
                }
            }.sortedBy { it.startsAtMs }
        }.getOrDefault(emptyList())
    }

    const val ACTION_TRIGGER_MODE_BOUNDARY = "com.callpilot.phone.action.MODE_SCHEDULE_TRIGGER"
    private const val REQUEST_CODE_MODE_ALARM = 42_901
}
