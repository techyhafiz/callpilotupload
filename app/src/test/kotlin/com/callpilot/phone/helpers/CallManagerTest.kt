package com.callpilot.phone.helpers

import android.net.Uri
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import android.content.ComponentName
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallManagerTest {

    private val trackedCalls = mutableListOf<Call>()
    private val attachedListeners = mutableListOf<CallManagerListener>()

    @Before
    fun setUp() {
        cleanUpCallManager()
    }

    @After
    fun tearDown() {
        cleanUpCallManager()
    }

    private fun cleanUpCallManager() {
        attachedListeners.forEach { CallManager.removeListener(it) }
        attachedListeners.clear()
        trackedCalls.toList().forEach { CallManager.onCallRemoved(it) }
        trackedCalls.clear()
        CallManager.inCallService = null
    }

    private fun createMockCall(
        state: Int,
        number: String = "+15550101",
        isOutgoing: Boolean = false,
        capabilities: Int = 0,
        isConference: Boolean = false,
        children: List<Call> = emptyList(),
        parent: Call? = null,
    ): Pair<Call, Call.Details> {
        val details = mockk<Call.Details>(relaxed = true)
        every { details.state } returns state
        every { details.handle } returns Uri.fromParts("tel", number, null)
        every { details.callDirection } returns if (isOutgoing) Call.Details.DIRECTION_OUTGOING else Call.Details.DIRECTION_INCOMING
        every { details.callCapabilities } returns capabilities
        every { details.hasProperty(Call.Details.PROPERTY_CONFERENCE) } returns isConference

        val call = mockk<Call>(relaxed = true)
        every { call.details } returns details
        every { call.children } returns children.toMutableList()
        every { call.parent } returns parent
        every { call.conferenceableCalls } returns mutableListOf()
        trackedCalls.add(call)
        return call to details
    }

    @Test
    fun singleRingingCallLifecycleAndKeyedAcceptReject() {
        val (ringing, _) = createMockCall(Call.STATE_RINGING, "+15550199")
        CallManager.onCallAdded(ringing)

        assertSame(ringing, CallManager.getRingingCall())
        assertSame(ringing, CallManager.getPrimaryCall())
        assertTrue(CallManager.getPhoneState() is SingleCall)

        // Mismatched key does NOT answer
        CallManager.acceptCallByKey("wrong-key")
        verify(exactly = 0) { ringing.answer(any()) }

        // Matching key answers audio-only
        val key = CallNotificationManager.getCallKey(ringing)
        CallManager.acceptCallByKey(key)
        verify(exactly = 1) { ringing.answer(VideoProfile.STATE_AUDIO_ONLY) }

        assertTrue(CallManager.rejectWithMessage("In a meeting"))
        verify(exactly = 1) { ringing.reject(true, "In a meeting") }

        CallManager.rejectRingingCall()
        verify(exactly = 1) { ringing.reject(Call.REJECT_REASON_DECLINED) }
    }

    @Test
    fun callWaitingAndTwoCallsAndAutoUnholdOnRemoved() {
        val (active, activeDetails) = createMockCall(Call.STATE_ACTIVE, "+15550101")
        CallManager.onCallAdded(active)

        var secondCallArrivedCount = 0
        var ringingEndedCount = 0
        val listener = object : CallManagerListener {
            override fun onStateChanged() = Unit
            override fun onAudioStateChanged(audioState: com.callpilot.phone.models.AudioRoute) = Unit
            override fun onPrimaryCallChanged(call: Call) = Unit
            override fun onSecondCallArrived(call: Call) { secondCallArrivedCount++ }
            override fun onRingingCallEnded() { ringingEndedCount++ }
        }
        attachedListeners.add(listener)
        CallManager.addListener(listener)

        val (waiting, _) = createMockCall(Call.STATE_RINGING, "+15550202")
        CallManager.onCallAdded(waiting)

        assertEquals(1, secondCallArrivedCount)
        assertSame(active, CallManager.getPrimaryCall())
        assertSame(waiting, CallManager.getRingingCall())

        CallManager.onCallRemoved(waiting)
        assertEquals(1, ringingEndedCount)

        // Move active to holding and add second active call -> TwoCalls
        every { activeDetails.state } returns Call.STATE_HOLDING
        val (secondActive, _) = createMockCall(Call.STATE_ACTIVE, "+15550303")
        CallManager.onCallAdded(secondActive)

        val state = CallManager.getPhoneState()
        assertTrue(state is TwoCalls)
        assertSame(secondActive, CallManager.getPrimaryCall())
        assertSame(active, CallManager.getHeldCall())

        CallManager.endHeldCall()
        verify(exactly = 1) { active.disconnect() }

        // Removing second active auto-unholds remaining held call
        CallManager.onCallRemoved(secondActive)
        verify(atLeast = 1) { active.unhold() }
    }

    @Test
    fun conferenceHidesChildrenFromTopLevelCallsAndFiltersDisconnected() {
        val child1 = createMockCall(Call.STATE_ACTIVE, "+15550111").first
        val child2 = createMockCall(Call.STATE_DISCONNECTED, "+15550222").first
        val (conf, _) = createMockCall(
            state = Call.STATE_ACTIVE,
            number = "conf",
            isConference = true,
            children = listOf(child1, child2),
        )
        every { child1.parent } returns conf
        every { child2.parent } returns conf

        CallManager.onCallAdded(child1)
        CallManager.onCallAdded(child2)
        CallManager.onCallAdded(conf)

        assertTrue(CallManager.getPhoneState() is SingleCall)
        assertSame(conf, CallManager.getPrimaryCall())
        assertEquals(listOf(child1), CallManager.getConferenceCalls())
    }

    @Test
    fun audioRoutingMuteAndPhoneAccountSelection() {
        val service = mockk<InCallService>(relaxed = true)
        @Suppress("DEPRECATION")
        val audioState = CallAudioState(
            false,
            CallAudioState.ROUTE_SPEAKER,
            CallAudioState.ROUTE_SPEAKER or CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_BLUETOOTH
        )
        @Suppress("DEPRECATION")
        every { service.callAudioState } returns audioState
        CallManager.inCallService = service

        @Suppress("DEPRECATION")
        CallManager.onAudioStateChanged(audioState)

        assertEquals(com.callpilot.phone.models.AudioRoute.SPEAKER, CallManager.getCallAudioRoute())
        assertFalse(CallManager.isMicMuted())

        assertTrue(CallManager.toggleMute())
        verify { service.setMuted(true) }

        CallManager.toggleSpeaker()
        @Suppress("DEPRECATION")
        verify { service.setAudioRoute(CallAudioState.ROUTE_BLUETOOTH) }

        val (pending, _) = createMockCall(Call.STATE_SELECT_PHONE_ACCOUNT, "+15550404")
        CallManager.onCallAdded(pending)
        assertSame(pending, CallManager.getPendingPhoneAccountCall())

        val handle = PhoneAccountHandle(ComponentName("com.android.phone", "Sim"), "1")
        CallManager.selectPhoneAccount(pending, handle)
        verify { pending.phoneAccountSelected(handle, false) }

        CallManager.cancelPhoneAccountSelection(pending)
        verify { pending.disconnect() }
    }
}
