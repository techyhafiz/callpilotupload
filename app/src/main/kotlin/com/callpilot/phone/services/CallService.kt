package com.callpilot.phone.services

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import org.fossify.commons.extensions.canUseFullScreenIntent
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_POST_NOTIFICATIONS
import com.callpilot.phone.activities.CallActivity
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.isEmergencyPhoneNumber
import com.callpilot.phone.extensions.isOutgoing
import com.callpilot.phone.extensions.keyguardManager
import com.callpilot.phone.extensions.powerManager
import com.callpilot.phone.helpers.CallAudioManager
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallManagerListener
import com.callpilot.phone.helpers.CallNotificationManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.RingtoneVolumeHelper
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.Events
import org.greenrobot.eventbus.EventBus
import com.callpilot.phone.helpers.CallLogWatcher
import com.callpilot.phone.helpers.RecentsHelper

class CallService : InCallService() {
    private val callNotificationManager by lazy { CallNotificationManager(this) }
    private var activeRingingCallKey: String? = null
    private var activeRingingLowPriority = false

    override fun onCreate() {
        super.onCreate()
        CallManager.inCallService = this
        CallLogWatcher.ensureRegistered(this)
        CallManager.addListener(callManagerListener)
        ContactsCache.getContacts(this) { /* preload cache in background */ }
    }

    private fun currentRingingLowPriority(): Boolean {
        val ringing = CallManager.getRingingCall() ?: return false
        val key = CallNotificationManager.getCallKey(ringing)
        return if (key == activeRingingCallKey) activeRingingLowPriority else false
    }

    // CallManagerListener: drives notification updates from CallManager's post-update
    // state, ensuring the notification is always consistent with the call list.
    private val callManagerListener = object : CallManagerListener {
        override fun onStateChanged() {
            callNotificationManager.setupNotification(currentRingingLowPriority())
        }

        override fun onAudioStateChanged(audioState: AudioRoute) {
            // handled directly in onCallAudioStateChanged() — no-op here to avoid double update
        }

        override fun onPrimaryCallChanged(call: Call) {
            callNotificationManager.setupNotification(currentRingingLowPriority())
        }

        override fun onRingingCallEnded() {
            activeRingingCallKey = null
            activeRingingLowPriority = false
            callNotificationManager.setupNotification(false)
        }
    }

    // Per-call Call.Callback: handles ringtone volume changes and immediate notification updates.
    private val callListener = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            RingtoneVolumeHelper.handleCallStateChanged(this@CallService, call)
            if (state == Call.STATE_DISCONNECTED) {
                AiCallSessionManager.cancelAutoAnswer()
                if (CallManager.getPhoneState() == NoCall) {
                    callNotificationManager.cancelNotification()
                    AiCallSessionManager.onCallRemoved(this@CallService)
                } else {
                    callNotificationManager.setupNotification(currentRingingLowPriority())
                }
            } else if (state == Call.STATE_DIALING || state == Call.STATE_CONNECTING || state == Call.STATE_ACTIVE) {
                callNotificationManager.setupNotification(currentRingingLowPriority())
                if (state == Call.STATE_ACTIVE) {
                    AiCallSessionManager.cancelAutoAnswer()
                }
                AiCallSessionManager.onCallStateChanged(this@CallService, call, state)
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val isIncoming = !call.isOutgoing()
        val incomingNumber = call.details?.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }
        val isEmergency = call.details?.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) == true ||
            (incomingNumber != null && isEmergencyPhoneNumber(this, incomingNumber))
        if (isIncoming &&
            !isEmergency &&
            call.getStateCompat() == Call.STATE_RINGING &&
            config.block140Telemarketers &&
            SimpleCallScreeningService.is140TelemarketerNumber(incomingNumber)
        ) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    call.reject(Call.REJECT_REASON_UNWANTED)
                } else {
                    @Suppress("DEPRECATION")
                    call.reject(false, null)
                }
            } catch (_: Exception) {
            }
            return
        }

        CallManager.inCallService = this
        ContactsCache.getContacts(this) { /* ensure cache is warming */ }

        // Incoming/Outgoing (locked): high priority (FSI)
        // Incoming (unlocked): if user opted in, low priority -> manual activity start, otherwise high priority (FSI)
        // Outgoing (unlocked): low priority -> manual activity start
        val isDeviceLocked = !powerManager.isInteractive || keyguardManager.isDeviceLocked
        val lowPriority = when {
            isIncoming && isDeviceLocked -> false
            !isIncoming && isDeviceLocked -> false
            isIncoming && !isDeviceLocked -> config.alwaysShowFullscreen
            else -> true
        }
        if (call.getStateCompat() == Call.STATE_RINGING) {
            activeRingingCallKey = CallNotificationManager.getCallKey(call)
            activeRingingLowPriority = lowPriority
        }

        val hasExistingCall = CallManager.getActiveCall() != null || CallManager.getHeldCall() != null
        CallManager.onCallAdded(call)
        call.registerCallback(callListener)
        RingtoneVolumeHelper.handleCallStateChanged(this, call)
        if (isIncoming && !hasExistingCall && call.getStateCompat() == Call.STATE_RINGING) {
            AiCallSessionManager.scheduleAutoAnswerIfModeActive(applicationContext, call)
        }
        val initialState = call.getStateCompat()
        if (!isIncoming ||
            initialState == Call.STATE_DIALING ||
            initialState == Call.STATE_CONNECTING ||
            initialState == Call.STATE_ACTIVE
        ) {
            AiCallSessionManager.onCallStateChanged(applicationContext, call, initialState)
        }

        callNotificationManager.setupNotification(lowPriority)

        val shouldLaunch = when {
            !hasExistingCall && (
                lowPriority
                    || !hasPermission(PERMISSION_POST_NOTIFICATIONS)
                    || !canUseFullScreenIntent()
                ) -> true
            hasExistingCall && !CallActivity.isInForeground -> true
            else -> false
        }
        if (shouldLaunch) {
            try {
                startActivity(CallActivity.getStartIntent(this))
            } catch (_: Exception) {
                callNotificationManager.setupNotification(lowPriority = false)
            }
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callListener)
        RingtoneVolumeHelper.handleCallRemoved(this, call)

        if (CallNotificationManager.getCallKey(call) == activeRingingCallKey) {
            activeRingingCallKey = null
            activeRingingLowPriority = false
        }

        CallManager.onCallRemoved(call)
        AiCallSessionManager.cancelAutoAnswer()
        if (CallManager.getPhoneState() == NoCall) {
            CallManager.inCallService = null
            callNotificationManager.cancelNotification()
            AiCallSessionManager.onCallRemoved(this)
        } else {
            callNotificationManager.setupNotification(currentRingingLowPriority())
        }

        CallLogWatcher.ensureRegistered(this)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        if (audioState != null) {
            CallManager.onAudioStateChanged(audioState)
            callNotificationManager.setupNotification(currentRingingLowPriority())
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        CallManager.onCallEndpointChanged(callEndpoint)
        callNotificationManager.setupNotification(currentRingingLowPriority())
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        CallManager.onAvailableCallEndpointsChanged(availableEndpoints)
        callNotificationManager.setupNotification(currentRingingLowPriority())
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        CallManager.onMuteStateChanged(isMuted)
        callNotificationManager.setupNotification(currentRingingLowPriority())
    }

    /** Re-posts the call notification for the current call state (used by notification actions). */
    fun refreshCallNotification() {
        callNotificationManager.repostNotification()
    }

    fun cancelCallNotification() {
        callNotificationManager.cancelNotification()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (CallManager.inCallService === this) {
            CallManager.inCallService = null
        }
        CallManager.removeListener(callManagerListener)
        callNotificationManager.cancelNotification()
        RingtoneVolumeHelper.restoreVolume(this)
    }
}
