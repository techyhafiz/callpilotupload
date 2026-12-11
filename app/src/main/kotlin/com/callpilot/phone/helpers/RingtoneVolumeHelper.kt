package com.callpilot.phone.helpers

import android.content.Context
import android.media.AudioManager
import android.telecom.Call
import com.callpilot.phone.extensions.audioManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.isOutgoing

object RingtoneVolumeHelper {

    @Synchronized
    fun handleCallStateChanged(context: Context, call: Call) {
        if (call.isOutgoing()) return

        val state = call.getStateCompat()
        if (state == Call.STATE_RINGING) {
            if (!context.config.maxRingtoneVolumeIncoming) return
            if (CallManager.getActiveCall() == null && CallManager.getHeldCall() == null) {
                boostVolume(context)
            }
        } else {
            // Call transitioned out of RINGING (answered, rejected, missed, disconnected)
            if (!hasOtherRingingIncomingCalls(exclude = call)) {
                restoreVolume(context)
            }
        }
    }

    @Synchronized
    fun handleCallRemoved(context: Context, call: Call) {
        if (call.isOutgoing()) return

        // When a call is removed, if there are no other ringing incoming calls, restore volume.
        if (!hasOtherRingingIncomingCalls(exclude = call)) {
            restoreVolume(context)
        }
    }

    private fun hasOtherRingingIncomingCalls(exclude: Call? = null): Boolean {
        return CallManager.inCallService?.calls?.any {
            it !== exclude && !it.isOutgoing() && it.getStateCompat() == Call.STATE_RINGING
        } == true
    }

    @Synchronized
    private fun boostVolume(context: Context) {
        val config = context.config
        val audioManager = context.audioManager

        // Only boost in NORMAL (General) ringer mode.
        // In VIBRATE or SILENT mode, do nothing — preserve Android's native behavior.
        if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return

        if (!config.isRingtoneVolumeBoosted) {
            val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_RING)
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING)

            try {
                audioManager.setStreamVolume(AudioManager.STREAM_RING, maxVolume, 0)
                config.previousRingtoneVolume = currentVolume
                config.isRingtoneVolumeBoosted = true
            } catch (_: SecurityException) {
                // Ignore DND or policy restrictions
            } catch (_: Exception) {
                // Catch-all safety
            }
        }
    }

    @Synchronized
    fun restoreVolume(context: Context) {
        val config = context.config
        val audioManager = context.audioManager

        if (config.isRingtoneVolumeBoosted) {
            val prevVolume = config.previousRingtoneVolume
            if (prevVolume >= 0) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_RING, prevVolume, 0)
                } catch (e: SecurityException) {
                    // Ignore DND or policy restrictions
                } catch (e: Exception) {
                    // Catch-all safety
                }
            }
            config.isRingtoneVolumeBoosted = false
            config.previousRingtoneVolume = -1
        }
    }
}
