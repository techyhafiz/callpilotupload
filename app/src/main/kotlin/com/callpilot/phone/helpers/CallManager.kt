package com.callpilot.phone.helpers

import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import androidx.annotation.RequiresApi
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.hasCapability
import com.callpilot.phone.extensions.isConference
import com.callpilot.phone.models.AudioEndpointOption
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallAudioUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

// inspired by https://github.com/Chooloo/call_manage
class CallManager {
    companion object {
        private val stateLock = Any()

        @SuppressLint("StaticFieldLeak")
        @Volatile
        var inCallService: InCallService? = null
        @Volatile
        private var call: Call? = null
        private val calls = CopyOnWriteArrayList<Call>()
        private val ringingCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        private val callCallbacks = ConcurrentHashMap<Call, Call.Callback>()
        private val listeners = CopyOnWriteArraySet<CallManagerListener>()
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var dtmfStopRunnable: Runnable? = null
        @Volatile
        private var dtmfTargetCall: Call? = null

        @Volatile
        private var currentEndpoint: CallEndpoint? = null
        @Volatile
        private var availableEndpoints: List<CallEndpoint> = emptyList()
        @Volatile
        private var api34Muted: Boolean? = null

        private val _audioUiState = MutableStateFlow(CallAudioUiState())
        val audioUiState: StateFlow<CallAudioUiState> = _audioUiState.asStateFlow()

        private val _callTrigger = MutableStateFlow(0L)
        val callTrigger: StateFlow<Long> = _callTrigger.asStateFlow()

        fun onCallAdded(call: Call) {
            val hadExistingCall = getActiveCall() != null || getHeldCall() != null
            if (!calls.contains(call)) {
                calls.add(call)
            }
            if (call.getStateCompat() == Call.STATE_RINGING) {
                ringingCalls.add(call)
            }
            if (!callCallbacks.containsKey(call)) {
                val callback = object : Call.Callback() {
                    override fun onStateChanged(call: Call, state: Int) {
                        updateState()
                    }

                    override fun onDetailsChanged(call: Call, details: Call.Details) {
                        updateState()
                    }

                    override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) {
                        updateState()
                    }

                    override fun onChildrenChanged(call: Call, children: MutableList<Call>) {
                        updateState()
                    }

                    override fun onParentChanged(call: Call, parent: Call?) {
                        updateState()
                    }
                }
                callCallbacks[call] = callback
                call.registerCallback(callback)
            }

            if (call.getStateCompat() == Call.STATE_RINGING && hadExistingCall) {
                for (listener in listeners) {
                    listener.onSecondCallArrived(call)
                }
            }

            updateState()
        }

        fun onCallRemoved(call: Call) {
            val wasTrackedRinging = ringingCalls.remove(call)
            val wasRingingState = call.getStateCompat() == Call.STATE_RINGING
            callCallbacks.remove(call)?.let { cb ->
                try {
                    call.unregisterCallback(cb)
                } catch (_: Exception) {
                }
            }
            calls.remove(call)
            if (wasTrackedRinging || wasRingingState) {
                for (listener in listeners) {
                    listener.onRingingCallEnded()
                }
            }
            updateState()
            val topLevel = calls.filter { !isChildCall(it) }
            val remainingCall = if (topLevel.size == 1) topLevel.first() else null
            if (remainingCall != null && remainingCall.getStateCompat() == Call.STATE_HOLDING) {
                remainingCall.unhold()
            }
            if (calls.isEmpty()) {
                ringingCalls.clear()
                currentEndpoint = null
                availableEndpoints = emptyList()
                api34Muted = null
                dtmfStopRunnable?.let { mainHandler.removeCallbacks(it) }
                dtmfStopRunnable = null
                dtmfTargetCall = null
                _audioUiState.value = CallAudioUiState()
            }
        }

        @Suppress("DEPRECATION")
        fun onAudioStateChanged(audioState: CallAudioState) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && currentEndpoint != null) {
                return
            }
            val route = AudioRoute.fromRoute(audioState.route) ?: return
            publishAudioState(route, audioState.isMuted)
            for (listener in listeners) {
                listener.onAudioStateChanged(route)
            }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        fun onCallEndpointChanged(endpoint: CallEndpoint) {
            currentEndpoint = endpoint
            val route = endpointTypeToRoute(endpoint.endpointType)
            publishAudioState(route, isMicMuted())
            for (listener in listeners) {
                listener.onAudioStateChanged(route)
            }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        fun onAvailableCallEndpointsChanged(endpoints: List<CallEndpoint>) {
            availableEndpoints = endpoints.toList()
            val route = currentEndpoint?.let { endpointTypeToRoute(it.endpointType) }
                ?: getCallAudioRoute()
                ?: AudioRoute.EARPIECE
            publishAudioState(route, isMicMuted())
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        fun onMuteStateChanged(muted: Boolean) {
            api34Muted = muted
            val route = getCallAudioRoute() ?: AudioRoute.EARPIECE
            publishAudioState(route, muted)
        }

        private fun publishAudioState(activeRoute: AudioRoute, muted: Boolean) {
            val options = buildAudioEndpointOptions(activeRoute)
            _audioUiState.value = CallAudioUiState(
                activeRoute = activeRoute,
                isMuted = muted,
                availableEndpoints = options,
            )
            _callTrigger.update { it + 1 }
        }

        private fun buildAudioEndpointOptions(activeRoute: AudioRoute): List<AudioEndpointOption> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && availableEndpoints.isNotEmpty()) {
                return availableEndpoints.map { endpoint ->
                    val route = endpointTypeToRoute(endpoint.endpointType)
                    val label = endpoint.endpointName.toString().ifBlank { defaultLabelForRoute(route) }
                    AudioEndpointOption(
                        id = endpoint.identifier.toString(),
                        label = label,
                        route = route,
                        isSelected = currentEndpoint?.identifier == endpoint.identifier,
                    )
                }
            }
            return getSupportedAudioRoutes().map { route ->
                AudioEndpointOption(
                    id = route.name,
                    label = defaultLabelForRoute(route),
                    route = route,
                    isSelected = route == activeRoute,
                )
            }
        }

        private fun defaultLabelForRoute(route: AudioRoute): String = when (route) {
            AudioRoute.SPEAKER -> "Speaker"
            AudioRoute.BLUETOOTH -> "Bluetooth"
            AudioRoute.WIRED_HEADSET -> "Wired headset"
            AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> "Phone earpiece"
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun endpointTypeToRoute(endpointType: Int): AudioRoute = when (endpointType) {
            CallEndpoint.TYPE_SPEAKER -> AudioRoute.SPEAKER
            CallEndpoint.TYPE_BLUETOOTH -> AudioRoute.BLUETOOTH
            CallEndpoint.TYPE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun routeToEndpointType(route: AudioRoute): Int = when (route) {
            AudioRoute.SPEAKER -> CallEndpoint.TYPE_SPEAKER
            AudioRoute.BLUETOOTH -> CallEndpoint.TYPE_BLUETOOTH
            AudioRoute.WIRED_HEADSET -> CallEndpoint.TYPE_WIRED_HEADSET
            AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> CallEndpoint.TYPE_EARPIECE
        }

        private fun isChildCall(c: Call): Boolean {
            return c.parent != null || calls.any { it.isConference() && it.children.contains(c) }
        }

        private fun liveTopLevelCalls(): List<Call> {
            return calls.filter { !isChildCall(it) && it.getStateCompat() != Call.STATE_DISCONNECTED }
        }

        fun getActiveCall(): Call? = liveTopLevelCalls().find { it.getStateCompat() == Call.STATE_ACTIVE }
        fun getConnectingCall(): Call? = liveTopLevelCalls().find {
            val s = it.getStateCompat()
            s == Call.STATE_CONNECTING || s == Call.STATE_DIALING
        }
        fun getHeldCall(): Call? {
            val primary = getPrimaryCall()
            val topLevel = liveTopLevelCalls()
            return topLevel.find { it != primary && it.getStateCompat() == Call.STATE_HOLDING }
                ?: topLevel.find { it.getStateCompat() == Call.STATE_HOLDING }
        }
        fun getRingingCall(): Call? = calls.find { it.getStateCompat() == Call.STATE_RINGING }
        fun getPendingPhoneAccountCall(): Call? = liveTopLevelCalls().find { it.getStateCompat() == Call.STATE_SELECT_PHONE_ACCOUNT }

        fun getPhoneState(): PhoneState {
            val topLevelCalls = liveTopLevelCalls()
            return when (topLevelCalls.size) {
                0 -> NoCall
                1 -> SingleCall(topLevelCalls.first())
                else -> {
                    val primary = getPrimaryCall() ?: return NoCall
                    val held = topLevelCalls.find { it != primary && it.getStateCompat() == Call.STATE_HOLDING }
                        ?: topLevelCalls.find {
                            it != primary &&
                                it.getStateCompat() != Call.STATE_RINGING &&
                                it.getStateCompat() != Call.STATE_DISCONNECTED &&
                                it.getStateCompat() != Call.STATE_DISCONNECTING
                        }
                    if (held != null) {
                        TwoCalls(primary, held)
                    } else {
                        SingleCall(primary)
                    }
                }
            }
        }

        @Suppress("DEPRECATION")
        private fun getCallAudioState() = inCallService?.callAudioState

        @Suppress("DEPRECATION")
        fun isMicMuted(): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && api34Muted != null) {
                api34Muted == true
            } else {
                getCallAudioState()?.isMuted == true
            }
        }

        @Suppress("DEPRECATION")
        fun getSupportedAudioRoutes(): Array<AudioRoute> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && availableEndpoints.isNotEmpty()) {
                return availableEndpoints.map { endpointTypeToRoute(it.endpointType) }.distinct().toTypedArray()
            }
            return AudioRoute.values().filter {
                val supportedRouteMask = getCallAudioState()?.supportedRouteMask
                if (supportedRouteMask != null) {
                    supportedRouteMask and it.route == it.route
                } else {
                    false
                }
            }.toTypedArray()
        }

        @Suppress("DEPRECATION")
        fun getCallAudioRoute(): AudioRoute? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && currentEndpoint != null) {
                return endpointTypeToRoute(currentEndpoint!!.endpointType)
            }
            return AudioRoute.fromRoute(getCallAudioState()?.route)
        }

        @Suppress("DEPRECATION")
        fun setAudioRoute(newRoute: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && availableEndpoints.isNotEmpty()) {
                val mappedRoute = AudioRoute.fromRoute(newRoute) ?: AudioRoute.EARPIECE
                val targetType = routeToEndpointType(mappedRoute)
                val targetEndpoint = availableEndpoints.firstOrNull { it.endpointType == targetType }
                if (targetEndpoint != null) {
                    requestEndpointChange(targetEndpoint)
                    return
                }
            }
            inCallService?.setAudioRoute(newRoute)
        }

        fun selectAudioEndpoint(option: AudioEndpointOption) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && availableEndpoints.isNotEmpty()) {
                val target = availableEndpoints.firstOrNull { it.identifier.toString() == option.id }
                    ?: availableEndpoints.firstOrNull { endpointTypeToRoute(it.endpointType) == option.route }
                if (target != null) {
                    requestEndpointChange(target)
                    return
                }
            }
            @Suppress("DEPRECATION")
            inCallService?.setAudioRoute(option.route.route)
        }

        fun toggleMute(): Boolean {
            val next = !isMicMuted()
            setMuted(next)
            return next
        }

        fun setMuted(muted: Boolean) {
            inCallService?.setMuted(muted)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || api34Muted == null) {
                publishAudioState(getCallAudioRoute() ?: AudioRoute.EARPIECE, muted)
            }
        }

        fun toggleSpeaker() {
            val currentRoute = getCallAudioRoute()
            val isSpeakerOn = currentRoute == AudioRoute.SPEAKER
            if (isSpeakerOn) {
                val routes = getSupportedAudioRoutes()
                val nextRoute = when {
                    routes.contains(AudioRoute.BLUETOOTH) -> CallAudioState.ROUTE_BLUETOOTH
                    routes.contains(AudioRoute.WIRED_HEADSET) -> CallAudioState.ROUTE_WIRED_HEADSET
                    else -> CallAudioState.ROUTE_WIRED_OR_EARPIECE
                }
                setAudioRoute(nextRoute)
            } else {
                setAudioRoute(CallAudioState.ROUTE_SPEAKER)
            }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun requestEndpointChange(endpoint: CallEndpoint) {
            val service = inCallService ?: return
            service.requestCallEndpointChange(
                endpoint,
                service.mainExecutor,
                object : OutcomeReceiver<Void?, CallEndpointException> {
                    override fun onResult(result: Void?) = Unit
                    override fun onError(error: CallEndpointException) = Unit
                }
            )
        }

        private fun updateState() {
            val ringingEnded: Boolean
            val newPrimaryCall: Call?
            synchronized(stateLock) {
                calls.removeAll { it.getStateCompat() == Call.STATE_DISCONNECTED }

                val endedRinging = ringingCalls.filter { !calls.contains(it) || it.getStateCompat() != Call.STATE_RINGING }
                ringingEnded = endedRinging.isNotEmpty()
                if (ringingEnded) {
                    endedRinging.forEach { ringingCalls.remove(it) }
                }
                calls.forEach { c ->
                    if (c.getStateCompat() == Call.STATE_RINGING) {
                        ringingCalls.add(c)
                    }
                }

                val primaryCall = getPrimaryCall()
                if (primaryCall == null) {
                    call = null
                    newPrimaryCall = null
                } else if (primaryCall != call) {
                    call = primaryCall
                    newPrimaryCall = primaryCall
                } else {
                    newPrimaryCall = null
                }
                _callTrigger.update { it + 1 }
            }
            if (ringingEnded) {
                for (listener in listeners) {
                    listener.onRingingCallEnded()
                }
            }
            if (newPrimaryCall != null) {
                for (listener in listeners) {
                    listener.onPrimaryCallChanged(newPrimaryCall)
                }
            }
            for (listener in listeners) {
                listener.onStateChanged()
            }
        }

        fun getPrimaryCall(): Call? {
            val topLevelCalls = liveTopLevelCalls()
            return topLevelCalls.find { it.getStateCompat() == Call.STATE_ACTIVE }
                ?: topLevelCalls.find { it.getStateCompat() == Call.STATE_CONNECTING || it.getStateCompat() == Call.STATE_DIALING }
                ?: topLevelCalls.find { it.getStateCompat() == Call.STATE_HOLDING }
                ?: topLevelCalls.find { it.isConference() }
                ?: topLevelCalls.firstOrNull { it.getStateCompat() != Call.STATE_RINGING }
                ?: getRingingCall()
        }

        fun getConferenceCalls(): List<Call> {
            return calls.find { it.isConference() && it.getStateCompat() != Call.STATE_DISCONNECTED }
                ?.children
                ?.filter { it.getStateCompat() != Call.STATE_DISCONNECTED }
                ?: emptyList()
        }

        fun acceptRingingCall() {
            getRingingCall()?.answer(VideoProfile.STATE_AUDIO_ONLY)
        }

        fun acceptCallByKey(callKey: String?) {
            val target = if (!callKey.isNullOrBlank()) {
                calls.find {
                    it.getStateCompat() == Call.STATE_RINGING &&
                        CallNotificationManager.getCallKey(it) == callKey
                }
            } else {
                getRingingCall()
            }
            target?.answer(VideoProfile.STATE_AUDIO_ONLY)
        }

        fun rejectRingingCall() {
            val ringingCall = getRingingCall()
            if (ringingCall != null) {
                if (ringingCall.getStateCompat() == Call.STATE_RINGING) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        ringingCall.reject(Call.REJECT_REASON_DECLINED)
                    } else {
                        ringingCall.reject(false, null)
                    }
                } else {
                    ringingCall.disconnect()
                }
            }
        }

        fun rejectWithMessage(message: String): Boolean {
            val target = getRingingCall() ?: return false
            return if (target.getStateCompat() == Call.STATE_RINGING) {
                target.reject(true, message)
                true
            } else {
                false
            }
        }

        fun selectPhoneAccount(targetCall: Call, handle: PhoneAccountHandle) {
            targetCall.phoneAccountSelected(handle, false)
            updateState()
        }

        fun cancelPhoneAccountSelection(targetCall: Call) {
            targetCall.disconnect()
            updateState()
        }

        fun endHeldCall() {
            val primary = getPrimaryCall()
            val heldCall = getHeldCall()
            if (heldCall != null && heldCall != primary && heldCall.getStateCompat() != Call.STATE_DISCONNECTED && heldCall.getStateCompat() != Call.STATE_DISCONNECTING) {
                heldCall.disconnect()
            }
        }

        fun endPrimaryCall() {
            val target = getPrimaryCall() ?: call ?: return
            val state = target.getStateCompat()
            if (state == Call.STATE_RINGING) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    target.reject(Call.REJECT_REASON_DECLINED)
                } else {
                    target.reject(false, null)
                }
            } else if (state != Call.STATE_DISCONNECTED && state != Call.STATE_DISCONNECTING) {
                target.disconnect()
            }
        }

        fun accept() {
            val ringingCall = getRingingCall()
            if (ringingCall != null) {
                acceptRingingCall()
            } else {
                getPrimaryCall()?.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
        }

        fun reject() {
            val ringingCall = getRingingCall()
            if (ringingCall != null && ringingCall != getPrimaryCall()) {
                rejectRingingCall()
            } else {
                endPrimaryCall()
            }
        }

        fun toggleHold(): Boolean {
            val target = getPrimaryCall() ?: call ?: return false
            val isOnHold = target.getStateCompat() == Call.STATE_HOLDING
            if (isOnHold) {
                target.unhold()
            } else {
                target.hold()
            }
            return !isOnHold
        }

        fun swap() {
            val primaryCall = getPrimaryCall()
            if (primaryCall?.hasCapability(Call.Details.CAPABILITY_SWAP_CONFERENCE) == true) {
                primaryCall.swapConference()
                return
            }
            if (calls.size > 1) {
                val heldCall = getHeldCall()
                if (heldCall != null && heldCall != primaryCall) {
                    heldCall.unhold()
                }
            }
        }

        fun merge() {
            val primaryCall = getPrimaryCall() ?: return
            val conferenceableCalls = primaryCall.conferenceableCalls
            if (conferenceableCalls.isNotEmpty()) {
                primaryCall.conference(conferenceableCalls.first())
            } else {
                if (primaryCall.hasCapability(Call.Details.CAPABILITY_MERGE_CONFERENCE)) {
                    primaryCall.mergeConference()
                }
            }
        }

        fun addListener(listener: CallManagerListener) {
            listeners.add(listener)
        }

        fun removeListener(listener: CallManagerListener) {
            listeners.remove(listener)
        }

        fun getState() = getPrimaryCall()?.getStateCompat()

        fun keypad(char: Char) {
            val target = getPrimaryCall() ?: call ?: return
            if (target.getStateCompat() == Call.STATE_DISCONNECTED) return
            dtmfStopRunnable?.let { mainHandler.removeCallbacks(it) }
            dtmfTargetCall?.let { prev ->
                try {
                    prev.stopDtmfTone()
                } catch (_: Exception) {
                }
            }
            dtmfTargetCall = target
            try {
                target.playDtmfTone(char)
            } catch (_: Exception) {
                dtmfTargetCall = null
                dtmfStopRunnable = null
                return
            }
            val stopTask = Runnable {
                try {
                    target.stopDtmfTone()
                } catch (_: Exception) {
                }
                if (dtmfTargetCall == target) {
                    dtmfTargetCall = null
                }
            }
            dtmfStopRunnable = stopTask
            mainHandler.postDelayed(stopTask, DIALPAD_TONE_LENGTH_MS)
        }
    }
}

interface CallManagerListener {
    fun onStateChanged()
    fun onAudioStateChanged(audioState: AudioRoute)
    fun onPrimaryCallChanged(call: Call)

    fun onSecondCallArrived(call: Call) {}

    fun onRingingCallEnded() {}
}

sealed class PhoneState
object NoCall : PhoneState()
class SingleCall(val call: Call) : PhoneState()
class TwoCalls(val active: Call, val onHold: Call) : PhoneState()
