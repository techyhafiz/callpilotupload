package com.callpilot.phone.ai

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.callpilot.phone.activities.MainActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Coordinates exact-alarm scheduling for [ScheduledAiCall]s using `AlarmManager.setAlarmClock`
 * (when exact-alarm permission is granted) so calls wake cleanly from Doze/idle and can launch
 * the dialer foreground service reliably on Android 14–16.
 */
object ScheduledAiCallScheduler {
    const val ACTION_TRIGGER_SCHEDULED_AI_CALL = "com.callpilot.phone.action.TRIGGER_SCHEDULED_AI_CALL"
    const val EXTRA_SCHEDULED_CALL_ID = "extra_scheduled_call_id"
    const val EXTRA_TRIGGER_SCHEDULED_CALL_ID = "extra_trigger_scheduled_call_id"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
    }

    fun openExactAlarmSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun schedule(context: Context, call: ScheduledAiCall) {
        if (call.status != ScheduledCallStatus.PENDING) return
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = maxOf(System.currentTimeMillis() + 1_000L, call.scheduledAtMs)
        val pi = buildTriggerPendingIntent(appCtx, call.id)

        runCatching { am.cancel(pi) }
        if (canScheduleExactAlarms(appCtx)) {
            val showPi = PendingIntent.getActivity(
                appCtx,
                requestCodeFor(call.id) + 100_000,
                Intent(appCtx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val info = AlarmManager.AlarmClockInfo(triggerAt, showPi)
            runCatching {
                am.setAlarmClock(info, pi)
            }.onFailure {
                runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
                    .onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
            }
        } else {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    fun cancel(context: Context, callId: Long) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(appCtx, ScheduledAiCallReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULED_AI_CALL
            putExtra(EXTRA_SCHEDULED_CALL_ID, callId)
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            requestCodeFor(callId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        runCatching {
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun rescheduleAllPending(context: Context) {
        val appCtx = context.applicationContext
        AiVaultStore.ensureLoaded(appCtx)
        val now = System.currentTimeMillis()
        for (item in AiVaultStore.scheduledCalls.value) {
            if (item.status != ScheduledCallStatus.PENDING) continue
            val overdueMs = now - item.scheduledAtMs
            when {
                overdueMs <= 0L -> schedule(appCtx, item)
                overdueMs <= 3 * 60_000L -> schedule(appCtx, item.copy(scheduledAtMs = now + 1_500L))
                overdueMs > 15 * 60_000L -> AiVaultStore.updateScheduledCallStatus(
                    appCtx,
                    item.id,
                    ScheduledCallStatus.FAILED,
                    statusNote = "Missed while phone was off",
                )
                else -> schedule(appCtx, item.copy(scheduledAtMs = now + 2_000L))
            }
        }
    }

    fun formatScheduleTimeIst(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val targetCal = Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        val nowCal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val timeFmt = SimpleDateFormat("h:mm a", Locale.ENGLISH).apply { timeZone = tz }
        val dateTimeFmt = SimpleDateFormat("MMM d, h:mm a", Locale.ENGLISH).apply { timeZone = tz }

        val sameYear = targetCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)
        val dayDiff = targetCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR)
        val timePart = timeFmt.format(Date(epochMs))
        return when {
            sameYear && dayDiff == 0 -> "Today, $timePart"
            sameYear && dayDiff == 1 -> "Tomorrow, $timePart"
            else -> dateTimeFmt.format(Date(epochMs))
        }
    }

    private fun buildTriggerPendingIntent(context: Context, callId: Long): PendingIntent {
        val intent = Intent(context, ScheduledAiCallReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULED_AI_CALL
            putExtra(EXTRA_SCHEDULED_CALL_ID, callId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(callId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestCodeFor(callId: Long): Int =
        ((callId xor (callId ushr 32)).toInt() and 0x0FFFFFFF) + 700_000
}
