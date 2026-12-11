package com.callpilot.phone.models

import android.telecom.Call
import androidx.lifecycle.ViewModel
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallManagerListener
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.SingleCall
import com.callpilot.phone.helpers.TwoCalls
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.isConference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ViewModel for [com.callpilot.phone.activities.CallActivity].
 *
 * Acts as a lifecycle-aware bridge between [CallManager] (singleton, no lifecycle) and
 * the Activity. Exposes [uiState] as a [StateFlow] so the UI can collect it inside
 * [androidx.lifecycle.lifecycleScope.repeatOnLifecycle] — state survives orientation
 * changes without re-registering listeners.
 *
 * The ViewModel registers itself as a [CallManagerListener] on creation and removes
 * itself on [onCleared], so there is no listener leak across rotations.
 */
class CallScreenViewModel : ViewModel() {

    private val _uiState = MutableStateFlow<CallUiState>(CallUiState.Idle)
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    /**
     * Emits true exactly once when a second call arrives (call-waiting scenario).
     * The Activity should observe this to trigger [com.callpilot.phone.helpers.CallAudioManager.startCallWaitingTone].
     * Reset to false after the Activity consumes it.
     */
    private val _secondCallEvent = MutableStateFlow(false)
    val secondCallEvent: StateFlow<Boolean> = _secondCallEvent.asStateFlow()

    private val callManagerListener = object : CallManagerListener {
        override fun onStateChanged() {
            refreshState()
        }

        override fun onAudioStateChanged(audioState: AudioRoute) {
            refreshState()
        }

        override fun onPrimaryCallChanged(call: Call) {
            refreshState()
        }

        override fun onSecondCallArrived(call: Call) {
            // Signal the UI to start the call-waiting tone
            _secondCallEvent.value = true
            refreshState()
        }
    }

    init {
        CallManager.addListener(callManagerListener)
        refreshState()
    }

    override fun onCleared() {
        super.onCleared()
        CallManager.removeListener(callManagerListener)
    }

    /** Called by the UI after it has consumed the second-call event. */
    fun consumeSecondCallEvent() {
        _secondCallEvent.value = false
    }

    // ─────────────────────────────────────────────────────────────────────────
    // State computation
    // ─────────────────────────────────────────────────────────────────────────

    private fun refreshState() {
        _uiState.value = computeUiState()
    }

    private fun computeUiState(): CallUiState {
        val phoneState = CallManager.getPhoneState()
        val ringingCall = CallManager.getRingingCall()
        val activeOrHeld = CallManager.getActiveCall() ?: CallManager.getHeldCall()
        val audioRoute = CallManager.getCallAudioRoute()

        return when {
            phoneState == NoCall -> CallUiState.Idle

            // Call-waiting: active/held call exists AND a ringing call exists
            ringingCall != null && activeOrHeld != null -> {
                CallUiState.CallWaiting(
                    active = activeOrHeld,
                    waiting = ringingCall,
                    audioRoute = audioRoute,
                    activeState = activeOrHeld.getStateCompat(),
                    capabilities = activeOrHeld.details?.callCapabilities ?: 0,
                )
            }

            // First incoming call only
            ringingCall != null -> CallUiState.SingleRinging(
                call = ringingCall,
                callState = ringingCall.getStateCompat(),
            )

            // Two calls (one active, one held) — no ringing
            phoneState is TwoCalls -> CallUiState.TwoActiveCalls(
                primary = phoneState.active,
                held = phoneState.onHold,
                audioRoute = audioRoute,
                primaryState = phoneState.active.getStateCompat(),
                heldState = phoneState.onHold.getStateCompat(),
                capabilities = phoneState.active.details?.callCapabilities ?: 0,
            )

            // Single call — may be conference
            phoneState is SingleCall -> {
                val call = phoneState.call
                if (call.isConference()) {
                    CallUiState.Conference(
                        call = call,
                        audioRoute = audioRoute,
                        callState = call.getStateCompat(),
                        childrenCount = call.children.size,
                        capabilities = call.details?.callCapabilities ?: 0,
                    )
                } else {
                    val state = call.getStateCompat()
                    if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                        CallUiState.CallEnded
                    } else {
                        CallUiState.ActiveCall(
                            call = call,
                            audioRoute = audioRoute,
                            callState = state,
                            isMicMuted = CallManager.isMicMuted(),
                            capabilities = call.details?.callCapabilities ?: 0,
                        )
                    }
                }
            }

            else -> CallUiState.Idle
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// UI State sealed hierarchy
// ─────────────────────────────────────────────────────────────────────────────

sealed class CallUiState {
    /** No calls at all — Activity should finish. */
    object Idle : CallUiState()

    /** A single incoming call, no active call exists. */
    data class SingleRinging(
        val call: Call,
        val callState: Int = call.getStateCompat(),
    ) : CallUiState()

    /** One call, active or dialing/connecting. */
    data class ActiveCall(
        val call: Call,
        val audioRoute: AudioRoute?,
        val callState: Int = call.getStateCompat(),
        val isMicMuted: Boolean = false,
        val capabilities: Int = call.details?.callCapabilities ?: 0,
    ) : CallUiState()

    /** Active (or held) call + a second ringing call-waiting. */
    data class CallWaiting(
        val active: Call,
        val waiting: Call,
        val audioRoute: AudioRoute?,
        val activeState: Int = active.getStateCompat(),
        val capabilities: Int = active.details?.callCapabilities ?: 0,
    ) : CallUiState()

    /** Two calls: one active, one held. No ringing call. */
    data class TwoActiveCalls(
        val primary: Call,
        val held: Call,
        val audioRoute: AudioRoute?,
        val primaryState: Int = primary.getStateCompat(),
        val heldState: Int = held.getStateCompat(),
        val capabilities: Int = primary.details?.callCapabilities ?: 0,
    ) : CallUiState()

    /** Conference call. */
    data class Conference(
        val call: Call,
        val audioRoute: AudioRoute?,
        val callState: Int = call.getStateCompat(),
        val childrenCount: Int = call.children.size,
        val capabilities: Int = call.details?.callCapabilities ?: 0,
    ) : CallUiState()

    /** All calls ended — Activity should finish after a brief delay. */
    object CallEnded : CallUiState()
}
