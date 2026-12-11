package com.callpilot.phone.extensions

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Looper
import android.telecom.Call
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.helpers.CallAudioManager
import com.callpilot.phone.helpers.RingtoneVolumeHelper
import com.callpilot.phone.helpers.ToneGeneratorHelper
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallExtensionsAndAudioTest {

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audioManager = context.getSystemService(AudioManager::class.java)
        context.config.maxRingtoneVolumeIncoming = false
        context.config.isRingtoneVolumeBoosted = false
        context.config.previousRingtoneVolume = -1
    }

    @Test
    fun safeExtractTelNumberAndCallExtensionHelpersWork() {
        assertEquals("+91 98765 43210", safeExtractTelNumber("tel:+91%2098765%2043210"))
        assertEquals("555-1234", safeExtractTelNumber("TEL:555-1234"))
        assertTrue(safeExtractTelNumber("tel:%ZZ").isNotEmpty())
        assertEquals("", safeExtractTelNumber("  "))

        val nullCall: Call? = null
        assertEquals(Call.STATE_DISCONNECTED, nullCall.getStateCompat())
        assertEquals(0, nullCall.getCallDuration())
        assertFalse(nullCall.isConference())

        val details = mockk<Call.Details>(relaxed = true)
        every { details.state } returns Call.STATE_ACTIVE
        every { details.connectTimeMillis } returns System.currentTimeMillis() + 60_000L
        every { details.callDirection } returns Call.Details.DIRECTION_OUTGOING
        every { details.callCapabilities } returns Call.Details.CAPABILITY_MUTE
        every { details.hasProperty(Call.Details.PROPERTY_CONFERENCE) } returns false
        every { details.handle } returns Uri.fromParts("tel", "5551234", null)

        val call = mockk<Call>(relaxed = true)
        every { call.details } returns details
        every { call.children } returns mutableListOf()

        assertEquals(Call.STATE_ACTIVE, call.getStateCompat())
        // Future clock skew clamps to >= 0
        assertEquals(0, call.getCallDuration())
        assertTrue(call.isOutgoing())
        assertTrue(call.hasCapability(Call.Details.CAPABILITY_MUTE))
        assertFalse(call.hasCapability(Call.Details.CAPABILITY_HOLD))

        every { details.connectTimeMillis } returns System.currentTimeMillis() - 10_500L
        assertTrue(call.getCallDuration() in 9..12)
    }

    @Test
    fun ringtoneVolumeHelperBoostsOnlyInNormalModeAndRestoresOnTransition() {
        context.config.maxRingtoneVolumeIncoming = true
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING)
        val initialVol = (maxVol / 2).coerceAtLeast(1)
        audioManager.setStreamVolume(AudioManager.STREAM_RING, initialVol, 0)

        val details = mockk<Call.Details>(relaxed = true)
        every { details.callDirection } returns Call.Details.DIRECTION_INCOMING
        every { details.state } returns Call.STATE_RINGING
        val incomingCall = mockk<Call>(relaxed = true)
        every { incomingCall.details } returns details

        RingtoneVolumeHelper.handleCallStateChanged(context, incomingCall)
        assertTrue(context.config.isRingtoneVolumeBoosted)
        assertEquals(maxVol, audioManager.getStreamVolume(AudioManager.STREAM_RING))

        every { details.state } returns Call.STATE_ACTIVE
        RingtoneVolumeHelper.handleCallStateChanged(context, incomingCall)
        assertFalse(context.config.isRingtoneVolumeBoosted)
        assertEquals(initialVol, audioManager.getStreamVolume(AudioManager.STREAM_RING))

        // Silent mode does not boost
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        every { details.state } returns Call.STATE_RINGING
        RingtoneVolumeHelper.handleCallStateChanged(context, incomingCall)
        assertFalse(context.config.isRingtoneVolumeBoosted)
    }

    @Test
    fun toneGeneratorAndCallAudioManagerLifecycleAreSafeUnderAllModes() {
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        val toneHelper = ToneGeneratorHelper(context, minToneLengthMs = 80L)
        toneHelper.playShortTone('5')
        toneHelper.startTone('1')
        toneHelper.stopTone()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        toneHelper.release()
        toneHelper.release()

        val callAudio = CallAudioManager(context)
        callAudio.startCallWaitingTone()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        callAudio.stopCallWaitingTone()
        callAudio.release()
        callAudio.startCallWaitingTone()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
}
