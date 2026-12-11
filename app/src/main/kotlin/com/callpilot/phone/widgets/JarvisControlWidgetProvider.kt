package com.callpilot.phone.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ModeScheduleManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ui.components.RelayTab
import com.callpilot.phone.ui.main.AssistantMode

class JarvisControlWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_SET_MODE) {
            val modeName = intent.getStringExtra(EXTRA_MODE).orEmpty()
            val targetMode = runCatching { AssistantMode.valueOf(modeName) }.getOrNull() ?: return
            ModeScheduleManager.activateMode(context.applicationContext, targetMode)
        }
    }

    companion object {
        const val ACTION_SET_MODE = "com.callpilot.phone.widget.ACTION_SET_MODE"
        const val EXTRA_MODE = "extra_mode"

        private val SELECTED_TEXT_COLOR = Color.parseColor("#FFFFFF")
        private val UNSELECTED_TEXT_COLOR = Color.parseColor("#1E293B")

        private val MODE_BUTTONS = listOf(
            R.id.widget_mode_busy to AssistantMode.BUSY,
            R.id.widget_mode_drive to AssistantMode.DRIVING,
            R.id.widget_mode_exam to AssistantMode.EXAM,
            R.id.widget_mode_sleep to AssistantMode.SLEEPING,
            R.id.widget_mode_off to AssistantMode.OFF,
        )

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            AiVaultStore.ensureLoaded(context)
            val activePersona = AiVaultStore.getActivePersona(context).name.ifBlank { "Jarvis" }
            val currentMode = ModeScheduleManager.resolveAndSyncCurrentMode(context, scheduleAlarms = false)
            val modeState = ModeScheduleManager.state.value

            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(context, activePersona, currentMode, modeState.activeExpiresAtMs)
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            activePersona: String,
            currentMode: AssistantMode,
            expiresAtMs: Long = 0L,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_jarvis_control)
            views.setTextViewText(R.id.widget_jarvis_title, "CallPilot • $activePersona")
            val nowMs = System.currentTimeMillis()
            val badgeText = when {
                currentMode == AssistantMode.OFF -> "Off"
                expiresAtMs > nowMs -> "${currentMode.label} • ${ModeScheduleManager.formatRemainingShort(expiresAtMs, nowMs)}"
                else -> "${currentMode.label} • 3s auto"
            }
            views.setTextViewText(R.id.widget_jarvis_mode_badge, badgeText)

            val rootIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, RelayTab.ASSISTANT.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_jarvis_root,
                PendingIntent.getActivity(
                    context,
                    1001,
                    rootIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )

            MODE_BUTTONS.forEachIndexed { idx, (viewId, mode) ->
                val isSelected = currentMode == mode
                views.setInt(
                    viewId,
                    "setBackgroundResource",
                    if (isSelected) R.drawable.bg_widget_pill_selected else R.drawable.bg_widget_pill_unselected,
                )
                views.setTextColor(viewId, if (isSelected) SELECTED_TEXT_COLOR else UNSELECTED_TEXT_COLOR)
                val setModeIntent = Intent(context, JarvisControlWidgetProvider::class.java).apply {
                    action = ACTION_SET_MODE
                    component = ComponentName(context, JarvisControlWidgetProvider::class.java)
                    putExtra(EXTRA_MODE, mode.name)
                }
                views.setOnClickPendingIntent(
                    viewId,
                    PendingIntent.getBroadcast(
                        context,
                        2000 + idx,
                        setModeIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }

            val askIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_JARVIS_CHAT, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_ask_jarvis,
                PendingIntent.getActivity(
                    context,
                    1002,
                    askIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )

            val selfCallIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_START_SELF_CALL, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_self_call,
                PendingIntent.getActivity(
                    context,
                    1003,
                    selfCallIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return views
        }
    }
}
