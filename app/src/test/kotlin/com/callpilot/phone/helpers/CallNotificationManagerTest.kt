package com.callpilot.phone.helpers

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.R
import com.callpilot.phone.activities.CallActivity
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallNotificationManagerTest {

    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager
    private lateinit var manager: CallNotificationManager
    private val trackedCalls = mutableListOf<Call>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        notificationManager = context.getSystemService(NotificationManager::class.java)
        notificationManager.cancelAll()
        trackedCalls.clear()
        CallManager.inCallService = null
        manager = CallNotificationManager(context)
    }

    @After
    fun tearDown() {
        manager.cancelNotification()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        trackedCalls.toList().forEach { CallManager.onCallRemoved(it) }
        trackedCalls.clear()
        CallManager.inCallService = null
        notificationManager.cancelAll()
    }

    private fun mockCall(state: Int, number: String): Pair<Call, Call.Details> {
        val details = mockk<Call.Details>(relaxed = true)
        every { details.state } returns state
        every { details.handle } returns Uri.fromParts("tel", number, null)
        every { details.callDirection } returns Call.Details.DIRECTION_INCOMING
        val call = mockk<Call>(relaxed = true)
        every { call.details } returns details
        every { call.children } returns mutableListOf()
        every { call.parent } returns null
        trackedCalls.add(call)
        return call to details
    }

    @Test
    fun getCallKeyIsUniqueAcrossDistinctCallInstancesWithSameHandle() {
        val (c1, _) = mockCall(Call.STATE_RINGING, "+15550101")
        val (c2, _) = mockCall(Call.STATE_RINGING, "+15550101")
        assertNotEquals(CallNotificationManager.getCallKey(c1), CallNotificationManager.getCallKey(c2))
    }

    @Test
    fun ringingNotificationSeparatesContentTapFromAcceptAndDeduplicatesFsi() {
        val (ringing, _) = mockCall(Call.STATE_RINGING, "+15550199")
        CallManager.onCallAdded(ringing)

        manager.setupNotification(lowPriority = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))

        val posted = Shadows.shadowOf(notificationManager).allNotifications
        assertEquals(1, posted.size)
        val notification = posted.first()

        // Content intent must NOT carry EXTRA_ACCEPT_CALL (OPEN_APP_CODE != ACCEPT_CALL_CODE regression)
        val contentIntent = Shadows.shadowOf(notification.contentIntent).savedIntent
        assertFalse(contentIntent.getBooleanExtra(CallActivity.EXTRA_ACCEPT_CALL, false))
        if (notificationManager.canUseFullScreenIntent()) {
            assertNotNull("First incoming post attaches fullScreenIntent when not in foreground", notification.fullScreenIntent)
        }

        // Forced repost for same callKey must not re-attach fullScreenIntent
        manager.repostNotification()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val reposted = Shadows.shadowOf(notificationManager).allNotifications.first()
        assertNull(reposted.fullScreenIntent)
    }

    @Test
    fun callWaitingPrioritizesRingingAndActiveShowsMuteSpeakerAndCancelsCleanly() {
        val service = mockk<InCallService>(relaxed = true)
        @Suppress("DEPRECATION")
        every { service.callAudioState } returns CallAudioState(true, CallAudioState.ROUTE_SPEAKER, CallAudioState.ROUTE_SPEAKER or CallAudioState.ROUTE_EARPIECE)
        CallManager.inCallService = service

        val (active, _) = mockCall(Call.STATE_ACTIVE, "+15550101")
        CallManager.onCallAdded(active)
        val (waiting, _) = mockCall(Call.STATE_RINGING, "+15550202")
        CallManager.onCallAdded(waiting)

        // Call waiting exposes incoming notification
        manager.setupNotification(lowPriority = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val waitingNotif = Shadows.shadowOf(notificationManager).allNotifications.single()
        assertEquals(context.getString(R.string.is_calling), waitingNotif.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString())

        // Remove waiting -> ongoing notification has localized Unmute + Earpiece actions
        CallManager.onCallRemoved(waiting)
        manager.repostNotification()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val activeNotif = Shadows.shadowOf(notificationManager).allNotifications.single()
        val actionTitles = activeNotif.actions.orEmpty().mapNotNull { it.title?.toString() }
        assertTrue(actionTitles.contains(context.getString(R.string.unmute)))
        assertTrue(actionTitles.contains(context.getString(R.string.audio_route_earpiece)))

        manager.cancelNotification()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        assertTrue(Shadows.shadowOf(notificationManager).allNotifications.isEmpty())
    }
}
