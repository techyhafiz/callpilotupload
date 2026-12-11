package com.callpilot.phone.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallNotificationManager
import com.callpilot.phone.helpers.DECLINE_CALL
import com.callpilot.phone.helpers.DISMISS_CALL_NOTIFICATION
import com.callpilot.phone.helpers.END_CALL
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.TOGGLE_MUTE
import com.callpilot.phone.helpers.TOGGLE_SPEAKER
import com.callpilot.phone.services.CallService

/**
 * Handles the call notification buttons. Every action is an explicit Phonexa broadcast carrying the key of the
 * call it was created for; Decline/End only act on that call while it matches the active notification state.
 * (Answering uses a direct Activity PendingIntent in [CallNotificationManager] to comply with Android 12+ trampoline limits.)
 */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val callKey = intent.getStringExtra(CallNotificationManager.EXTRA_CALL_KEY)
        when (intent.action) {
            DECLINE_CALL -> {
                com.callpilot.phone.ai.AiCallSessionManager.cancelAutoAnswer()
                val ringingCall = findRingingCall(callKey)
                if (ringingCall == null) {
                    refreshNotification()
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ringingCall.reject(Call.REJECT_REASON_DECLINED)
                } else {
                    ringingCall.reject(false, null)
                }
            }

            END_CALL -> {
                com.callpilot.phone.ai.AiCallSessionManager.cancelAutoAnswer()
                val primary = CallManager.getPrimaryCall()
                if (primary != null && (callKey == null || CallNotificationManager.getCallKey(primary) == callKey)) {
                    CallManager.endPrimaryCall()
                } else if (callKey == null) {
                    CallManager.endPrimaryCall()
                } else {
                    refreshNotification()
                }
            }

            TOGGLE_MUTE -> {
                CallManager.toggleMute()
            }

            TOGGLE_SPEAKER -> {
                CallManager.toggleSpeaker()
            }

            DISMISS_CALL_NOTIFICATION -> {
                if (CallManager.getPhoneState() != NoCall) {
                    val state = CallManager.getState()
                    if (state != Call.STATE_DISCONNECTED && state != Call.STATE_DISCONNECTING) {
                        refreshNotification()
                    }
                }
            }
        }
    }

    /** The ringing call this action belongs to, or null if it is no longer ringing. */
    private fun findRingingCall(callKey: String?): Call? {
        val ringingCall = CallManager.getRingingCall() ?: return null
        if (ringingCall.getStateCompat() != Call.STATE_RINGING) return null
        if (callKey != null && CallNotificationManager.getCallKey(ringingCall) != callKey) return null
        return ringingCall
    }

    /** Re-posts through CallService's own notification manager (never a second, competing instance). */
    private fun refreshNotification() {
        (CallManager.inCallService as? CallService)?.refreshCallNotification()
    }
}
