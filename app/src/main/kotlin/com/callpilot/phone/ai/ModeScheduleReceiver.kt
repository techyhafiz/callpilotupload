package com.callpilot.phone.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/**
 * Triggers scheduled Assistant Mode start / auto-revert boundaries via AlarmManager.
 */
class ModeScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ModeScheduleManager.ACTION_TRIGGER_MODE_BOUNDARY) return
        val appCtx = context.applicationContext
        val pm = appCtx.getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "callpilot:mode_schedule")?.apply {
                setReferenceCounted(false)
                acquire(6_000L)
            }
        }.getOrNull()
        try {
            ModeScheduleManager.onAlarmTriggered(appCtx)
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }
}
