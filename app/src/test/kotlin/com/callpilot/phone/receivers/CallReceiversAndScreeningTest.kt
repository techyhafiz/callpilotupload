package com.callpilot.phone.receivers

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallNotificationManager
import com.callpilot.phone.helpers.Config as AppConfig
import com.callpilot.phone.helpers.DECLINE_CALL
import com.callpilot.phone.helpers.DISMISS_CALL_NOTIFICATION
import com.callpilot.phone.helpers.END_CALL
import com.callpilot.phone.helpers.TOGGLE_MUTE
import com.callpilot.phone.helpers.TOGGLE_SPEAKER
import com.callpilot.phone.models.PhoneAccountHandleModel
import com.callpilot.phone.services.SimpleCallScreeningService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallReceiversAndScreeningTest {

    private lateinit var context: Context
    private val trackedCalls = mutableListOf<Call>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanUp()
    }

    @After
    fun tearDown() {
        cleanUp()
    }

    private fun cleanUp() {
        trackedCalls.toList().forEach { CallManager.onCallRemoved(it) }
        trackedCalls.clear()
        CallManager.inCallService = null
    }

    private fun mockCall(state: Int, number: String): Call {
        val details = mockk<Call.Details>(relaxed = true)
        every { details.state } returns state
        every { details.handle } returns Uri.fromParts("tel", number, null)
        val call = mockk<Call>(relaxed = true)
        every { call.details } returns details
        every { call.children } returns mutableListOf()
        every { call.parent } returns null
        trackedCalls.add(call)
        return call
    }

    @Test
    fun callActionReceiverValidatesCallKeyOnDeclineAndEndAndTogglesAudio() {
        val service = mockk<InCallService>(relaxed = true)
        @Suppress("DEPRECATION")
        every { service.callAudioState } returns CallAudioState(false, CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        CallManager.inCallService = service

        val ringing = mockCall(Call.STATE_RINGING, "+15550199")
        CallManager.onCallAdded(ringing)
        val receiver = CallActionReceiver()

        // Wrong key must not reject
        receiver.onReceive(context, Intent(DECLINE_CALL).putExtra(CallNotificationManager.EXTRA_CALL_KEY, "stale-key"))
        verify(exactly = 0) { ringing.reject(any<Int>()) }

        // Matching key rejects
        val key = CallNotificationManager.getCallKey(ringing)
        receiver.onReceive(context, Intent(DECLINE_CALL).putExtra(CallNotificationManager.EXTRA_CALL_KEY, key))
        verify(exactly = 1) { ringing.reject(Call.REJECT_REASON_DECLINED) }

        CallManager.onCallRemoved(ringing)
        val active = mockCall(Call.STATE_ACTIVE, "+15550101")
        CallManager.onCallAdded(active)

        receiver.onReceive(context, Intent(TOGGLE_MUTE))
        verify { service.setMuted(true) }

        receiver.onReceive(context, Intent(TOGGLE_SPEAKER))
        @Suppress("DEPRECATION")
        verify { service.setAudioRoute(CallAudioState.ROUTE_SPEAKER) }

        receiver.onReceive(context, Intent(END_CALL).putExtra(CallNotificationManager.EXTRA_CALL_KEY, "stale"))
        verify(exactly = 0) { active.disconnect() }

        receiver.onReceive(context, Intent(END_CALL).putExtra(CallNotificationManager.EXTRA_CALL_KEY, CallNotificationManager.getCallKey(active)))
        verify(exactly = 1) { active.disconnect() }

        // Safe when NoCall
        CallManager.onCallRemoved(active)
        receiver.onReceive(context, Intent(DISMISS_CALL_NOTIFICATION))
    }

    @Test
    fun missedCallActionReceiverAndPhoneAccountHandleValidationAreSafe() {
        val missedReceiver = MissedCallActionReceiver()
        missedReceiver.onReceive(context, Intent(MissedCallActionReceiver.ACTION_CALL_BACK))
        missedReceiver.onReceive(context, Intent(MissedCallActionReceiver.ACTION_CALL_BACK).putExtra(MissedCallActionReceiver.EXTRA_PHONE_NUMBER, "+15550123"))

        val invalid = PhoneAccountHandleModel("", "Cls", "id")
        assertFalse(invalid.isValid())
        assertNull(invalid.toPhoneAccountHandleOrNull())

        var threw = false
        try {
            invalid.toPhoneAccountHandle()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)

        val valid = PhoneAccountHandleModel("com.android.phone", "Service", "1")
        assertTrue(valid.isValid())
        assertTrue(valid.toPhoneAccountHandleOrNull() != null)
    }

    @Test
    fun block140TelemarketersSettingDefaultsToOffAndPersists() {
        val cfg = AppConfig.newInstance(context)
        assertFalse(cfg.block140Telemarketers)
        cfg.block140Telemarketers = true
        assertTrue(AppConfig.newInstance(context).block140Telemarketers)
        cfg.block140Telemarketers = false
        assertFalse(AppConfig.newInstance(context).block140Telemarketers)
    }

    @Test
    fun is140TelemarketerNumberMatchesTraiSeriesAndExcludesNonTelemarketers() {
        val shouldBlock = listOf(
            "1409876543",
            "+911409876543",
            "+91 140-987-6543",
            "01409876543",
            "00911409876543",
            "911409876543",
            "tel:%2B911408001234",
        )
        shouldBlock.forEach { num ->
            assertTrue("Expected $num to be identified as 140 telemarketer", SimpleCallScreeningService.is140TelemarketerNumber(num))
        }

        val shouldAllow = listOf(
            "+919114012345",
            "+91 91140 12345",
            "919114012345",
            "00919114012345",
            "09114012345",
            "+14085551234",
            "0014085551234",
            "+919814012345",
            "9114012345",
            "140",
            "112",
            null,
            "",
        )
        shouldAllow.forEach { num ->
            assertFalse("Expected $num NOT to match 140 telemarketer rule", SimpleCallScreeningService.is140TelemarketerNumber(num))
        }
    }

    @Test
    fun buildCallResponseSilencesAndRejectsBlockedCalls() {
        val service = SimpleCallScreeningService()
        val blocked = service.buildCallResponse(isBlocked = true)
        assertTrue(blocked.disallowCall)
        assertTrue(blocked.rejectCall)
        assertTrue(blocked.silenceCall)
        assertTrue(blocked.skipNotification)
        assertFalse(blocked.skipCallLog)

        val allowed = service.buildCallResponse(isBlocked = false)
        assertFalse(allowed.disallowCall)
        assertFalse(allowed.rejectCall)
        assertFalse(allowed.silenceCall)
        assertFalse(allowed.skipNotification)
        assertFalse(allowed.skipCallLog)
    }

    @Test
    fun missedCallActionReceiverFallsBackToDialIntentWhenPlaceCallFails() {
        val mockTelecom = mockk<TelecomManager>(relaxed = true)
        every { mockTelecom.placeCall(any(), any()) } throws SecurityException("Not default dialer")
        var launchedDialIntent: Intent? = null
        val wrappedContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.TELECOM_SERVICE) return mockTelecom
                return super.getSystemService(name)
            }

            override fun startActivity(intent: Intent?) {
                launchedDialIntent = intent
            }
        }
        val intent = Intent(MissedCallActionReceiver.ACTION_CALL_BACK).apply {
            putExtra(MissedCallActionReceiver.EXTRA_PHONE_NUMBER, "+919876543210")
        }
        MissedCallActionReceiver().onReceive(wrappedContext, intent)

        assertTrue(launchedDialIntent != null)
        assertTrue(launchedDialIntent?.action == Intent.ACTION_DIAL)
        assertTrue(launchedDialIntent?.data == Uri.fromParts("tel", "+919876543210", null))
        assertTrue(((launchedDialIntent?.flags ?: 0) and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun splashActivityForwardsBothIntentDataAndMimeTypeWithoutClearingUri() {
        val sampleUri = Uri.parse("content://com.android.contacts/contacts/42")
        val sampleMime = "vnd.android.cursor.item/contact"
        val launchIntent = Intent(Intent.ACTION_VIEW).setDataAndType(sampleUri, sampleMime)

        val splash = org.robolectric.Robolectric.buildActivity(
            com.callpilot.phone.activities.SplashActivity::class.java,
            launchIntent,
        ).create().get()

        val next = org.robolectric.Shadows.shadowOf(splash).nextStartedActivity
        assertTrue(next != null)
        assertTrue(next?.data == sampleUri)
        assertTrue(next?.type == sampleMime)
    }
}
