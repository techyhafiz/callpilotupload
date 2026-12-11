package com.callpilot.phone.models

import android.net.Uri
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.callpilot.phone.helpers.CallManager
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallScreenViewModelTest {

    private val trackedCalls = mutableListOf<Call>()
    private var viewModel: CallScreenViewModel? = null

    @Before
    fun setUp() {
        cleanUp()
    }

    @After
    fun tearDown() {
        cleanUp()
    }

    private fun cleanUp() {
        viewModel?.let { vm ->
            CallScreenViewModel::class.java.getDeclaredMethod("onCleared").apply {
                isAccessible = true
                invoke(vm)
            }
        }
        viewModel = null
        trackedCalls.toList().forEach { CallManager.onCallRemoved(it) }
        trackedCalls.clear()
        CallManager.inCallService = null
    }

    private fun mockCall(
        state: Int,
        number: String,
        capabilities: Int = Call.Details.CAPABILITY_HOLD,
        isConference: Boolean = false,
        children: List<Call> = emptyList(),
    ): Pair<Call, Call.Details> {
        val details = mockk<Call.Details>(relaxed = true)
        every { details.state } returns state
        every { details.handle } returns Uri.fromParts("tel", number, null)
        every { details.callCapabilities } returns capabilities
        every { details.hasProperty(Call.Details.PROPERTY_CONFERENCE) } returns isConference
        val call = mockk<Call>(relaxed = true)
        every { call.details } returns details
        every { call.children } returns children.toMutableList()
        every { call.parent } returns null
        every { call.conferenceableCalls } returns mutableListOf()
        trackedCalls.add(call)
        return call to details
    }

    @Test
    fun transitionsThroughAllCallUiStatesAndConsumesSecondCallEvent() {
        val service = mockk<InCallService>(relaxed = true)
        @Suppress("DEPRECATION")
        every { service.callAudioState } returns CallAudioState(true, CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        CallManager.inCallService = service

        val vm = CallScreenViewModel().also { viewModel = it }
        assertTrue(vm.uiState.value is CallUiState.Idle)

        val (c1, d1) = mockCall(Call.STATE_RINGING, "+15550101")
        CallManager.onCallAdded(c1)
        val ringingState = vm.uiState.value as CallUiState.SingleRinging
        assertEquals(Call.STATE_RINGING, ringingState.callState)

        every { d1.state } returns Call.STATE_ACTIVE
        CallManager.onCallRemoved(c1) // clear then re-add active to mimic clean state transition
        trackedCalls.remove(c1)
        val (active, activeDetails) = mockCall(Call.STATE_ACTIVE, "+15550101", Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_MUTE)
        CallManager.onCallAdded(active)
        val activeState = vm.uiState.value as CallUiState.ActiveCall
        assertEquals(Call.STATE_ACTIVE, activeState.callState)
        assertTrue(activeState.isMicMuted)
        assertEquals(Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_MUTE, activeState.capabilities)

        // Second call arrives -> CallWaiting + secondCallEvent
        val (waiting, _) = mockCall(Call.STATE_RINGING, "+15550202")
        CallManager.onCallAdded(waiting)
        assertTrue(vm.secondCallEvent.value)
        assertTrue(vm.uiState.value is CallUiState.CallWaiting)
        vm.consumeSecondCallEvent()
        assertFalse(vm.secondCallEvent.value)

        // Hold active + answer waiting -> TwoActiveCalls
        CallManager.onCallRemoved(waiting)
        every { activeDetails.state } returns Call.STATE_HOLDING
        val (secondActive, _) = mockCall(Call.STATE_ACTIVE, "+15550202")
        CallManager.onCallAdded(secondActive)
        val twoState = vm.uiState.value as CallUiState.TwoActiveCalls
        assertSame(secondActive, twoState.primary)
        assertSame(active, twoState.held)

        // End both -> Conference -> Idle
        CallManager.onCallRemoved(secondActive)
        CallManager.onCallRemoved(active)
        assertTrue(vm.uiState.value is CallUiState.Idle)

        val childA = mockCall(Call.STATE_ACTIVE, "+15550303").first
        val childB = mockCall(Call.STATE_ACTIVE, "+15550404").first
        val (conf, _) = mockCall(Call.STATE_ACTIVE, "conf", isConference = true, children = listOf(childA, childB))
        every { childA.parent } returns conf
        every { childB.parent } returns conf
        CallManager.onCallAdded(conf)
        val confState = vm.uiState.value as CallUiState.Conference
        assertEquals(2, confState.childrenCount)
    }
}
