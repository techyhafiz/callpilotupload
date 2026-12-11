package com.callpilot.phone.widgets

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ui.main.AssistantMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallPilotWidgetsTest {

    @Test
    fun jarvisWidgetModeBroadcastUpdatesConfigAndBuildsRemoteViews() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val provider = JarvisControlWidgetProvider()

        provider.onReceive(
            app,
            Intent(JarvisControlWidgetProvider.ACTION_SET_MODE).apply {
                putExtra(JarvisControlWidgetProvider.EXTRA_MODE, AssistantMode.DRIVING.name)
            },
        )
        assertEquals(AssistantMode.DRIVING.name, app.config.assistantModeName)
        assertEquals(AssistantMode.DRIVING, AiCallSessionManager.state.value.activePreset)

        provider.onReceive(
            app,
            Intent(JarvisControlWidgetProvider.ACTION_SET_MODE).apply {
                putExtra(JarvisControlWidgetProvider.EXTRA_MODE, AssistantMode.OFF.name)
            },
        )
        assertEquals(AssistantMode.OFF.name, app.config.assistantModeName)

        val views = JarvisControlWidgetProvider.buildRemoteViews(app, "Jarvis", AssistantMode.OFF)
        assertEquals(app.packageName, views.`package`)
    }

    @Test
    fun actionInboxWidgetReflectsScheduledCallsHighNotesAndEmptyState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AiVaultStore.scheduledCalls.value.toList().forEach { AiVaultStore.deleteScheduledCall(app, it.id) }
        AiVaultStore.callRecords.value.toList().forEach { AiVaultStore.deleteCallRecord(app, it.id) }
        AiSettingsStore.clearNotes(app)

        assertTrue(ActionInboxWidgetProvider.buildInboxLines(app).isEmpty())

        val sched = AiVaultStore.addScheduledCall(
            context = app,
            recipientName = "Mom",
            phoneNumber = "+919811122233",
            objective = "Check dinner plans",
            scheduledAtMs = System.currentTimeMillis() + 600_000L,
        )
        val note = AiSettingsStore.addNote(
            context = app,
            kind = "message",
            title = "Ayush",
            detail = "Call back urgently",
            urgency = "high",
            callbackRequested = true,
        )
        try {
            val lines = ActionInboxWidgetProvider.buildInboxLines(app)
            assertEquals(2, lines.size)
            assertTrue(lines[0].title.contains("Mom"))
            assertTrue(lines[1].title.contains("Ayush"))

            val views = ActionInboxWidgetProvider.buildRemoteViews(app, lines)
            assertEquals(app.packageName, views.`package`)
        } finally {
            AiVaultStore.deleteScheduledCall(app, sched.id)
            AiSettingsStore.deleteNote(app, note.id)
        }
    }
}
