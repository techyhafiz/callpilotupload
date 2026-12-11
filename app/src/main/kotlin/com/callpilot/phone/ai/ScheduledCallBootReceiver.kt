package com.callpilot.phone.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms pending scheduled AI calls after device reboot, time/timezone changes, or exact-alarm grant.
 */
class ScheduledCallBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        ) {
            val appCtx = context.applicationContext
            ScheduledAiCallScheduler.rescheduleAllPending(appCtx)
            ModeScheduleManager.rescheduleAll(appCtx)
        }
    }
}
