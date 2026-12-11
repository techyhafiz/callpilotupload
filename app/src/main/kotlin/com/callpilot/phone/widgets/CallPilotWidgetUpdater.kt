package com.callpilot.phone.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

object CallPilotWidgetUpdater {
    fun refreshAll(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            val manager = AppWidgetManager.getInstance(appCtx) ?: return
            val jarvisIds = manager.getAppWidgetIds(
                ComponentName(appCtx, JarvisControlWidgetProvider::class.java),
            )
            if (jarvisIds.isNotEmpty()) {
                JarvisControlWidgetProvider.updateWidgets(appCtx, manager, jarvisIds)
            }
            val inboxIds = manager.getAppWidgetIds(
                ComponentName(appCtx, ActionInboxWidgetProvider::class.java),
            )
            if (inboxIds.isNotEmpty()) {
                ActionInboxWidgetProvider.updateWidgets(appCtx, manager, inboxIds)
            }
        }
    }
}
