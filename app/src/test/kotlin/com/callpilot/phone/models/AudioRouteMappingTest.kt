package com.callpilot.phone.models

import android.telecom.CallAudioState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioRouteMappingTest {

    @Test
    fun mapsTelecomAudioRouteConstants() {
        assertEquals(AudioRoute.SPEAKER, AudioRoute.fromRoute(CallAudioState.ROUTE_SPEAKER))
        assertEquals(AudioRoute.BLUETOOTH, AudioRoute.fromRoute(CallAudioState.ROUTE_BLUETOOTH))
        assertEquals(AudioRoute.EARPIECE, AudioRoute.fromRoute(CallAudioState.ROUTE_EARPIECE))
        assertEquals(AudioRoute.WIRED_HEADSET, AudioRoute.fromRoute(CallAudioState.ROUTE_WIRED_HEADSET))
        assertEquals(AudioRoute.WIRED_OR_EARPIECE, AudioRoute.fromRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE))
        assertNull(AudioRoute.fromRoute(9999))
    }

    @Test
    fun callAudioUiStateDefaultsToEarpieceUnmuted() {
        val state = CallAudioUiState()
        assertEquals(AudioRoute.EARPIECE, state.activeRoute)
        assertEquals(false, state.isMuted)
        assertEquals(emptyList<AudioEndpointOption>(), state.availableEndpoints)
    }
}
