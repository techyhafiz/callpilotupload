package com.callpilot.phone.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ui.components.RelayTab

data class WidgetInboxLine(
    val title: String,
    val body: String,
)

class ActionInboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        private val ROW_CONTAINER_IDS = listOf(
            R.id.widget_inbox_row_1,
            R.id.widget_inbox_row_2,
            R.id.widget_inbox_row_3,
        )
        private val ROW_TITLE_IDS = listOf(
            R.id.widget_inbox_row_1_title,
            R.id.widget_inbox_row_2_title,
            R.id.widget_inbox_row_3_title,
        )
        private val ROW_BODY_IDS = listOf(
            R.id.widget_inbox_row_1_body,
            R.id.widget_inbox_row_2_body,
            R.id.widget_inbox_row_3_body,
        )

        fun buildInboxLines(context: Context): List<WidgetInboxLine> {
            AiVaultStore.ensureLoaded(context)
            AiSettingsStore.ensureLoaded(context)
            val lines = mutableListOf<WidgetInboxLine>()

            AiVaultStore.scheduledCalls.value
                .filter { it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED }
                .sortedBy { it.scheduledAtMs }
                .forEach { sched ->
                    val prefix = if (sched.status == ScheduledCallStatus.FAILED) "Needs Retry" else "Scheduled"
                    lines.add(
                        WidgetInboxLine(
                            title = "$prefix • ${sched.recipientName} (${ScheduledAiCallScheduler.formatScheduleTimeIst(sched.scheduledAtMs)})",
                            body = sched.objective,
                        ),
                    )
                }

            AiVaultStore.callRecords.value
                .filter { (it.needsAttention || it.callbackRequested) && !it.attentionDismissed }
                .forEach { rec ->
                    val label = rec.callerName.ifBlank { rec.phoneNumber.ifBlank { "Caller" } }
                    val tag = if (rec.needsAttention) "Urgent" else "Callback"
                    lines.add(
                        WidgetInboxLine(
                            title = "$tag • $label",
                            body = rec.shortSummary.ifBlank { rec.attentionReason.orEmpty().ifBlank { "Tap to view transcript" } },
                        ),
                    )
                }

            AiSettingsStore.notes.value
                .filter {
                    !it.dismissed && (
                        it.callbackRequested ||
                            it.urgency.equals("high", ignoreCase = true) ||
                            it.kind.equals("reminder", ignoreCase = true)
                        )
                }
                .forEach { note ->
                    lines.add(
                        WidgetInboxLine(
                            title = "${if (note.kind == "reminder") "Reminder" else "Note"} • ${note.title}",
                            body = note.detail,
                        ),
                    )
                }

            return lines
        }

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val lines = buildInboxLines(context)
            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(context, lines)
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            lines: List<WidgetInboxLine>,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_action_inbox)
            views.setTextViewText(R.id.widget_inbox_title, "CallPilot Inbox")
            val totalCount = lines.size
            views.setTextViewText(
                R.id.widget_inbox_count_badge,
                if (totalCount == 0) "All clear" else "$totalCount pending",
            )
            views.setViewVisibility(
                R.id.widget_inbox_empty,
                if (lines.isEmpty()) View.VISIBLE else View.GONE,
            )

            ROW_CONTAINER_IDS.forEachIndexed { idx, containerId ->
                val item = lines.getOrNull(idx)
                if (item != null) {
                    views.setViewVisibility(containerId, View.VISIBLE)
                    views.setTextViewText(ROW_TITLE_IDS[idx], item.title)
                    views.setTextViewText(ROW_BODY_IDS[idx], item.body)
                } else {
                    views.setViewVisibility(containerId, View.GONE)
                }
            }

            val openHomeIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, RelayTab.RECENT.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_inbox_root,
                PendingIntent.getActivity(
                    context,
                    3001,
                    openHomeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return views
        }
    }
}
