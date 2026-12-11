package com.callpilot.phone.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.CalendarContract
import android.provider.Settings
import android.telecom.Call
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getAvailableSIMCardLabels
import com.callpilot.phone.extensions.getCallDuration
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.hasCapability
import com.callpilot.phone.extensions.isConference
import com.callpilot.phone.helpers.CallAudioLevelMonitor
import com.callpilot.phone.helpers.CallAudioManager
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallManagerListener
import com.callpilot.phone.helpers.CallNotificationManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.DIALPAD_TONE_LENGTH_MS
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.ToneGeneratorHelper
import com.callpilot.phone.helpers.getCallContact
import com.callpilot.phone.helpers.getFastCallContact
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallContact
import com.callpilot.phone.models.CallScreenViewModel
import com.callpilot.phone.models.CallUiState
import com.callpilot.phone.models.SIMAccount
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.recorder.ShizukuAuthKeyStore
import com.callpilot.phone.services.CallService
import com.callpilot.phone.services.FloatingButtonService
import com.callpilot.phone.ui.call.CallParticipantSummary
import com.callpilot.phone.ui.call.RelayCallRootScreen
import com.callpilot.phone.ui.call.RelayCallUiModel
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.fossify.commons.extensions.getFormattedDuration
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.MINUTE_SECONDS
import org.fossify.commons.helpers.isOreoMr1Plus
import org.fossify.commons.helpers.isOreoPlus
import java.util.concurrent.TimeUnit

class CallActivity : SimpleActivity() {

    private val viewModel: CallScreenViewModel by viewModels()
    private val callAudioManager by lazy { CallAudioManager(applicationContext) }
    private val callAudioLevelMonitor by lazy { CallAudioLevelMonitor(applicationContext) }
    private val callNotificationManager by lazy { CallNotificationManager(this) }
    private val toneGeneratorHelper by lazy { ToneGeneratorHelper(this, DIALPAD_TONE_LENGTH_MS) }

    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var screenOnWakeLock: PowerManager.WakeLock? = null

    private var isCallEnded = false
    private var hasPlayedDisconnectHaptic = false
    private var previousCallState: Int = -1
    private var resolvedContacts by mutableStateOf<Map<String, CallContact>>(emptyMap())
    private var favoriteByCallKey by mutableStateOf<Map<String, Boolean>>(emptyMap())
    private val resolvedFullContactKeys = mutableSetOf<String>()
    private var availableSims by mutableStateOf<List<SIMAccount>>(emptyList())
    private var callDurationSeconds by mutableIntStateOf(0)
    private var stateTick by mutableIntStateOf(0)

    private val durationHandler = Handler(Looper.getMainLooper())
    private val finishRunnable = Runnable { safeFinishAndRemoveTask() }
    private val durationRunnable = object : Runnable {
        override fun run() {
            val primary = CallManager.getPrimaryCall()
            if (!isCallEnded && primary != null) {
                callDurationSeconds = primary.getCallDuration()
                durationHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        addLockScreenFlags()

        AiCallSessionManager.initialize(applicationContext)
        CallManager.addListener(callCallback)

        lifecycleScope.launch {
            val sims = kotlinx.coroutines.withContext(Dispatchers.IO) {
                try {
                    getAvailableSIMCardLabels()
                } catch (_: Exception) {
                    emptyList()
                }
            }
            availableSims = sims
        }

        lifecycleScope.launch {
            viewModel.secondCallEvent.collect { shouldPlay ->
                if (shouldPlay) {
                    callAudioManager.startCallWaitingTone()
                    viewModel.consumeSecondCallEvent()
                }
            }
        }

        lifecycleScope.launch {
            CallRecordingManager.errors.collect { err ->
                val message = when (err) {
                    CallRecordingManager.Error.NOT_ENABLED -> "Enable Call Recording in Settings first."
                    CallRecordingManager.Error.NO_ACTIVE_CALL -> "Wait for the call to connect before recording."
                    CallRecordingManager.Error.SHIZUKU_NOT_INSTALLED -> "Install Shizuku to record calls."
                    CallRecordingManager.Error.SHIZUKU_NOT_RUNNING -> "Start Shizuku before recording calls."
                    CallRecordingManager.Error.SHIZUKU_PERMISSION_DENIED,
                    CallRecordingManager.Error.SHIZUKU_PERMISSION_DENIED_PERMANENTLY,
                    -> "Grant Shizuku permission in Recording Settings."
                    CallRecordingManager.Error.SERVER_MISSING -> "Import scrcpy-server in Recording Settings first."
                    CallRecordingManager.Error.NO_AUDIO_CAPTURED -> "No call audio was captured."
                    else -> "Recording failed (${err.name.replace('_', ' ').lowercase()})."
                }
                toast(message, Toast.LENGTH_LONG)
            }
        }

        setContent {
            RelayTheme {
                val callUiState by viewModel.uiState.collectAsStateWithLifecycle()
                val audioUiState by CallManager.audioUiState.collectAsStateWithLifecycle()
                val recordingState by CallRecordingManager.state.collectAsStateWithLifecycle()
                val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
                val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
                val audioLevelState by callAudioLevelMonitor.state.collectAsStateWithLifecycle()
                val aiLiveLevel by AiCallSessionManager.liveAudioLevel.collectAsStateWithLifecycle()
                val useAiLevel = aiState.mode != com.callpilot.phone.ai.AiCallMode.IDLE && aiLiveLevel > 0.005f

                // Recompute model whenever call state, resolved contacts, duration, audio, or ticks change
                val tick = stateTick
                val model = buildUiModel(
                    callUiState = callUiState,
                    audioUiState = audioUiState,
                    recordingState = recordingState,
                    durationSeconds = callDurationSeconds,
                    contactsMap = resolvedContacts,
                    isEnded = isCallEnded,
                    showCallHeartbeat = config.callVolumeHeartbeat,
                    callAudioLevel = if (useAiLevel) aiLiveLevel else audioLevelState.amplitude,
                    callVolumeFraction = audioLevelState.streamVolumeFraction,
                    hasLiveAudioLevel = useAiLevel || audioLevelState.hasLiveAcousticSignal,
                    tick = tick,
                )

                RelayCallRootScreen(
                    model = model,
                    onAcceptCall = {
                        AiCallSessionManager.cancelAutoAnswer()
                        CallManager.accept()
                    },
                    onDeclineCall = {
                        AiCallSessionManager.cancelAutoAnswer()
                        endCurrentOrRejectIncoming()
                    },
                    onDeclineWithMessage = { msg ->
                        AiCallSessionManager.cancelAutoAnswer()
                        rejectWithSmsMessage(msg)
                    },
                    onScheduleRemindMe = { minutes ->
                        AiCallSessionManager.cancelAutoAnswer()
                        scheduleCallbackReminder(minutes, model.primaryParticipant)
                    },
                    onEndCall = { endCurrentOrRejectIncoming() },
                    onToggleMute = { CallManager.toggleMute() },
                    onToggleSpeakerOrOpenAudio = { CallManager.toggleSpeaker() },
                    onSelectAudioEndpoint = { option -> CallManager.selectAudioEndpoint(option) },
                    onToggleHold = { CallManager.toggleHold() },
                    onSwapCalls = {
                        callAudioManager.playSwapHaptic()
                        CallManager.swap()
                    },
                    onMergeCalls = {
                        callAudioManager.playMergeHaptic()
                        CallManager.merge()
                    },
                    onEndHeldCall = { CallManager.endHeldCall() },
                    onAddCall = {
                        Intent(applicationContext, DialpadActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                            startActivity(this)
                        }
                    },
                    onManageConference = {
                        startActivity(Intent(this@CallActivity, ConferenceActivity::class.java))
                    },
                    onAcceptWaitingCall = {
                        callAudioManager.stopCallWaitingTone()
                        CallManager.acceptRingingCall()
                    },
                    onDeclineWaitingCall = {
                        callAudioManager.stopCallWaitingTone()
                        CallManager.rejectRingingCall()
                    },
                    onSendDtmf = { ch ->
                        CallManager.keypad(ch)
                        if (config.dialpadBeeps) {
                            toneGeneratorHelper.playShortTone(ch)
                        }
                    },
                    onToggleRecording = { handleRecordingToggle() },
                    onSelectSimForPendingCall = { sim ->
                        CallManager.getPendingPhoneAccountCall()?.let { pending ->
                            CallManager.selectPhoneAccount(pending, sim.handle)
                            syncWithCallManager()
                        }
                    },
                    onCancelSimSelection = {
                        CallManager.getPendingPhoneAccountCall()?.let { pending ->
                            CallManager.cancelPhoneAccountSelection(pending)
                            syncWithCallManager()
                        }
                    },
                    aiState = aiState,
                    indicState = indicState,
                    onAcceptForAi = {
                        AiCallSessionManager.acceptIncomingCallForAi(
                            context = this@CallActivity,
                            callerName = model.primaryParticipant.displayName,
                            callerNumber = model.primaryParticipant.phoneNumber,
                        )
                    },
                    onCancelAutoAnswer = {
                        AiCallSessionManager.cancelAutoAnswer()
                    },
                    onAcceptHandoff = {
                        AiCallSessionManager.acceptHandoffTakeover(this@CallActivity)
                    },
                    onDeclineHandoff = {
                        AiCallSessionManager.declineHandoffKeepAi(this@CallActivity)
                    },
                    onTakeOverCall = {
                        AiCallSessionManager.takeOverCall(this@CallActivity)
                    },
                    onSendWhisper = { hint ->
                        AiCallSessionManager.sendWhisperToAi(hint)
                    },
                    onToggleLiveCaptions = { enabled ->
                        if (enabled) {
                            AiCallSessionManager.startLiveCaptions(
                                context = this@CallActivity,
                                callerName = model.primaryParticipant.displayName,
                                callerNumber = model.primaryParticipant.phoneNumber,
                            )
                        } else {
                            AiCallSessionManager.stopLiveCaptions(this@CallActivity)
                        }
                    },
                    onHandOverToAiMidCall = {
                        AiCallSessionManager.escalateRegularCallToAi(
                            context = this@CallActivity,
                            callerName = model.primaryParticipant.displayName,
                            callerNumber = model.primaryParticipant.phoneNumber,
                        )
                    },
                    onToggleGroqRescue = { enabled ->
                        AiCallSessionManager.setGroqRescueEnabled(this@CallActivity, enabled)
                    },
                    onToggleIndicHindi = { enabled ->
                        AiCallSessionManager.setIndicHindiEnabled(this@CallActivity, enabled)
                    },
                )
            }
        }

        if (CallManager.getPhoneState() == NoCall) {
            safeFinishAndRemoveTask()
            return
        }

        handleIntentExtras(intent)
        syncWithCallManager()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (CallManager.getPhoneState() != NoCall) {
            durationHandler.removeCallbacks(finishRunnable)
            isCallEnded = false
            hasPlayedDisconnectHaptic = false
        }
        handleIntentExtras(intent)
        syncWithCallManager()
    }

    private fun handleIntentExtras(launchIntent: Intent?) {
        if (launchIntent?.getBooleanExtra(EXTRA_ACCEPT_CALL, false) == true) {
            AiCallSessionManager.cancelAutoAnswer()
            val requestedKey = launchIntent.getStringExtra(CallNotificationManager.EXTRA_CALL_KEY)
            launchIntent.removeExtra(EXTRA_ACCEPT_CALL)
            launchIntent.removeExtra(CallNotificationManager.EXTRA_CALL_KEY)
            if (requestedKey != null) {
                CallManager.acceptCallByKey(requestedKey)
            } else {
                CallManager.accept()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isInForeground = true
        if (CallManager.getPhoneState() != NoCall) {
            durationHandler.removeCallbacks(finishRunnable)
            isCallEnded = false
            hasPlayedDisconnectHaptic = false
        }
        stopFloatingButton()
        syncWithCallManager()
        syncAudioLevelMonitor()
    }

    override fun onPause() {
        super.onPause()
        isInForeground = false
        callAudioLevelMonitor.stop()
        releaseScreenOnWakeLock()
        val primary = CallManager.getPrimaryCall()
        if (!isCallEnded && primary != null && primary.getStateCompat() != Call.STATE_RINGING && CallManager.getPhoneState() != NoCall) {
            val phoneNumber = primary.details?.handle?.schemeSpecificPart
            startFloatingButton(phoneNumber)
        }
    }

    override fun onDestroy() {
        isInForeground = false
        CallManager.removeListener(callCallback)
        durationHandler.removeCallbacksAndMessages(null)
        callAudioLevelMonitor.stop()
        callAudioManager.stopCallWaitingTone()
        callAudioManager.release()
        toneGeneratorHelper.release()
        disableProximitySensor()
        releaseScreenOnWakeLock()
        super.onDestroy()
    }

    private fun releaseScreenOnWakeLock() {
        if (screenOnWakeLock?.isHeld == true) {
            try {
                screenOnWakeLock?.release()
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun buildUiModel(
        callUiState: CallUiState,
        audioUiState: com.callpilot.phone.models.CallAudioUiState,
        recordingState: CallRecordingManager.State,
        durationSeconds: Int,
        contactsMap: Map<String, CallContact>,
        isEnded: Boolean,
        showCallHeartbeat: Boolean,
        callAudioLevel: Float,
        callVolumeFraction: Float,
        hasLiveAudioLevel: Boolean,
        @Suppress("UNUSED_PARAMETER") tick: Int,
    ): RelayCallUiModel {
        val primaryCall = CallManager.getPrimaryCall()
        val heldCall = CallManager.getHeldCall()
        val ringingCall = CallManager.getRingingCall()
        val pendingSimCall = CallManager.getPendingPhoneAccountCall()

        val displayCall: Call? = when (callUiState) {
            is CallUiState.SingleRinging -> callUiState.call
            is CallUiState.ActiveCall -> callUiState.call
            is CallUiState.CallWaiting -> callUiState.active
            is CallUiState.TwoActiveCalls -> callUiState.primary
            is CallUiState.Conference -> callUiState.call
            else -> primaryCall
        }

        val isIncomingOnly = callUiState is CallUiState.SingleRinging
        val displayState = displayCall?.getStateCompat() ?: -1
        val isOnHold = displayState == Call.STATE_HOLDING

        val primarySummary = participantSummaryFor(displayCall, contactsMap)
        val heldSummary = if (callUiState is CallUiState.TwoActiveCalls) {
            participantSummaryFor(callUiState.held, contactsMap)
        } else if (heldCall != null && heldCall != displayCall) {
            participantSummaryFor(heldCall, contactsMap)
        } else {
            null
        }
        val waitingSummary = if (callUiState is CallUiState.CallWaiting) {
            participantSummaryFor(callUiState.waiting, contactsMap)
        } else if (!isIncomingOnly && ringingCall != null && ringingCall != displayCall) {
            participantSummaryFor(ringingCall, contactsMap)
        } else {
            null
        }

        val statusText = when {
            isEnded -> getString(R.string.call_ended)
            pendingSimCall != null -> getString(R.string.choose_sim_card)
            displayState == Call.STATE_RINGING -> getString(R.string.is_calling)
            displayState == Call.STATE_DIALING || displayState == Call.STATE_CONNECTING -> getString(R.string.dialing)
            isOnHold -> getString(R.string.call_on_hold)
            else -> getString(R.string.ongoing_call)
        }

        val sims = availableSims
        val activeSimLabel = if (sims.size > 1) {
            val handle = displayCall?.details?.accountHandle
            sims.firstOrNull { it.handle == handle }?.let { "SIM ${it.id}" }
        } else {
            null
        }
        val simOptions = if (pendingSimCall != null) sims else emptyList()

        val canMerge = !isEnded && (
            displayCall?.hasCapability(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true ||
                displayCall?.conferenceableCalls?.isNotEmpty() == true
            )
        val canHold = !isEnded &&
            (displayState == Call.STATE_ACTIVE || displayState == Call.STATE_HOLDING) &&
            (displayCall?.hasCapability(Call.Details.CAPABILITY_HOLD) == true ||
                displayCall?.hasCapability(Call.Details.CAPABILITY_SUPPORT_HOLD) == true ||
                displayState == Call.STATE_HOLDING)
        val canAddCall = !isEnded &&
            (displayState == Call.STATE_ACTIVE || displayState == Call.STATE_HOLDING) &&
            (CallManager.inCallService?.canAddCall() == true)
        val canManageConf = !isEnded && (displayCall?.hasCapability(Call.Details.CAPABILITY_MANAGE_CONFERENCE) == true)
        val showRec = !isEnded && (
            recordingState != CallRecordingManager.State.Idle ||
                (ShizukuAuthKeyStore.isRecordingAllowed(this) && CallRecordingManager.isEligibleCallActive())
            )

        return RelayCallUiModel(
            isIncoming = isIncomingOnly,
            isEnded = isEnded,
            statusText = statusText,
            durationText = durationSeconds.getFormattedDuration(),
            primaryParticipant = primarySummary,
            isOnHold = isOnHold,
            heldParticipant = heldSummary,
            waitingParticipant = waitingSummary,
            isConference = displayCall?.isConference() == true,
            canManageConference = canManageConf,
            canHold = canHold,
            canAddCall = canAddCall,
            canSwap = !isEnded && heldSummary != null,
            canMerge = canMerge,
            activeSimLabel = activeSimLabel,
            availableSimsForSelection = simOptions,
            audioState = audioUiState,
            showRecordButton = showRec,
            recordingState = recordingState,
            disableSwipeToAnswer = config.disableSwipeToAnswer,
            showCallHeartbeat = showCallHeartbeat,
            callAudioLevel = callAudioLevel,
            callVolumeFraction = callVolumeFraction,
            hasLiveAudioLevel = hasLiveAudioLevel,
        )
    }

    private fun participantSummaryFor(call: Call?, contactsMap: Map<String, CallContact>): CallParticipantSummary {
        if (call == null) {
            return CallParticipantSummary(
                displayName = getString(R.string.unknown_caller),
                phoneNumber = "",
                numberLabel = "",
                photoUri = null,
            )
        }
        val key = callKey(call)
        val resolved = contactsMap[key] ?: getFastCallContact(applicationContext, call)
        val name = resolved.name.ifBlank {
            resolved.number.ifBlank { getString(R.string.unknown_caller) }
        }
        val isFav = favoriteByCallKey[key] == true
        return CallParticipantSummary(
            displayName = name,
            phoneNumber = resolved.number,
            numberLabel = resolved.numberLabel,
            photoUri = resolved.photoUri.takeIf { it.isNotBlank() },
            isFavorite = isFav,
        )
    }

    private fun callKey(call: Call): String {
        return System.identityHashCode(call).toString()
    }

    private fun resolveContactsForActiveCalls() {
        val calls = listOfNotNull(
            CallManager.getPrimaryCall(),
            CallManager.getHeldCall(),
            CallManager.getRingingCall(),
        ).distinctBy { callKey(it) }

        val activeKeys = calls.map { callKey(it) }.toSet()
        if (resolvedContacts.keys.any { it !in activeKeys }) {
            resolvedContacts = resolvedContacts.filterKeys { it in activeKeys }
            favoriteByCallKey = favoriteByCallKey.filterKeys { it in activeKeys }
            resolvedFullContactKeys.removeAll { full -> full.substringBefore(':') !in activeKeys }
        }

        calls.forEach { call ->
            val key = callKey(call)
            val resolvedKey = "$key:${call.details?.handle}:${call.isConference()}"
            if (!resolvedContacts.containsKey(key)) {
                val fast = getFastCallContact(applicationContext, call)
                resolvedContacts = resolvedContacts + (key to fast)
            }
            if (resolvedFullContactKeys.add(resolvedKey)) {
                getCallContact(applicationContext, call) { contact ->
                    val isFav = contact.number.isNotBlank() &&
                        ContactsCache.getContactByNumber(contact.number)?.starred == 1
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing) {
                            resolvedContacts = resolvedContacts + (key to contact)
                            favoriteByCallKey = favoriteByCallKey + (key to isFav)
                        }
                    }
                }
            }
        }
    }

    private fun syncWithCallManager() {
        val phoneState = CallManager.getPhoneState()
        if (phoneState != NoCall && isCallEnded) {
            durationHandler.removeCallbacks(finishRunnable)
            isCallEnded = false
            hasPlayedDisconnectHaptic = false
        }
        val primary = CallManager.getPrimaryCall()
        if (primary != null &&
            primary.getStateCompat() == Call.STATE_ACTIVE &&
            AiCallSessionManager.hasPendingAiCall()
        ) {
            AiCallSessionManager.onCallStateChanged(applicationContext, primary, Call.STATE_ACTIVE)
        }
        resolveContactsForActiveCalls()
        updateProximityAndTimers()
        stateTick++

        if (phoneState == NoCall && !isCallEnded) {
            finishEndedCall()
        }
    }

    private fun updateProximityAndTimers() {
        val primary = CallManager.getPrimaryCall()
        val state = primary?.getStateCompat() ?: -1

        if (state != previousCallState) {
            if (state == Call.STATE_ACTIVE && previousCallState != Call.STATE_ACTIVE && config.vibrateOnConnect) {
                callAudioManager.playConnectHaptic()
            } else if (state == Call.STATE_DISCONNECTED && config.vibrateOnDisconnect && !hasPlayedDisconnectHaptic) {
                hasPlayedDisconnectHaptic = true
                callAudioManager.playDisconnectHaptic()
            }
            previousCallState = state
        }

        if (state == Call.STATE_ACTIVE) {
            callDurationSeconds = primary?.getCallDuration() ?: 0
            durationHandler.removeCallbacks(durationRunnable)
            durationHandler.postDelayed(durationRunnable, 1000L)
        } else {
            durationHandler.removeCallbacks(durationRunnable)
        }

        val speakerOn = CallManager.audioUiState.value.activeRoute == AudioRoute.SPEAKER ||
            CallManager.audioUiState.value.activeRoute == AudioRoute.BLUETOOTH ||
            CallManager.audioUiState.value.activeRoute == AudioRoute.WIRED_HEADSET
        val shouldUseProximity = !isCallEnded &&
            !speakerOn &&
            (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING)
        if (shouldUseProximity) {
            enableProximitySensor()
        } else {
            disableProximitySensor()
        }
        syncAudioLevelMonitor()
    }

    private fun syncAudioLevelMonitor() {
        val shouldRun = isInForeground &&
            !isCallEnded &&
            config.callVolumeHeartbeat &&
            CallManager.getPrimaryCall()?.getStateCompat() == Call.STATE_ACTIVE
        if (shouldRun) {
            callAudioLevelMonitor.start()
            callAudioLevelMonitor.refreshStreamVolume()
        } else {
            callAudioLevelMonitor.stop()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            durationHandler.postDelayed({ callAudioLevelMonitor.refreshStreamVolume() }, 80L)
        }
        return super.dispatchKeyEvent(event)
    }

    private fun endCurrentOrRejectIncoming() {
        CallManager.endPrimaryCall()
        if (CallManager.getPhoneState() == NoCall) {
            finishEndedCall()
        }
    }

    private fun finishEndedCall() {
        if (isCallEnded) return
        isCallEnded = true
        durationHandler.removeCallbacks(durationRunnable)
        callAudioLevelMonitor.stop()
        callAudioManager.stopCallWaitingTone()
        if (config.vibrateOnDisconnect && previousCallState != -1 && !hasPlayedDisconnectHaptic) {
            hasPlayedDisconnectHaptic = true
            callAudioManager.playDisconnectHaptic()
        }
        disableProximitySensor()
        (CallManager.inCallService as? CallService)?.cancelCallNotification()
            ?: callNotificationManager.cancelNotification()
        stopFloatingButton()
        stateTick++
        durationHandler.removeCallbacks(finishRunnable)
        durationHandler.postDelayed(finishRunnable, 600L)
    }

    private fun rejectWithSmsMessage(message: String) {
        // Call.reject(true, message) delegates Respond-via-SMS directly to Telecom on the receiving SIM.
        if (CallManager.rejectWithMessage(message)) {
            toast(R.string.reply_sent)
        }
    }

    private fun scheduleCallbackReminder(minutes: Int, participant: CallParticipantSummary) {
        CallManager.reject()
        com.callpilot.phone.ai.AiSettingsStore.addNote(
            context = applicationContext,
            kind = "reminder",
            title = "Call back ${participant.displayName}",
            detail = "Reminder set for $minutes min from now",
            urgency = "normal",
            callbackRequested = true,
            callerNumber = participant.phoneNumber,
        )
        val startMillis = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes.toLong())
        val endMillis = startMillis + TimeUnit.MINUTES.toMillis(15L)
        val title = "Call back ${participant.displayName}"
        val desc = if (participant.phoneNumber.isNotBlank()) "Phone: ${participant.phoneNumber}" else ""

        val calIntent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, desc)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
        }
        if (isOreoPlus()) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) {
                km.requestDismissKeyguard(this, null)
            }
        }
        try {
            startActivity(calIntent)
            toast(getString(R.string.relay_reminder_scheduled, minutes))
        } catch (_: Exception) {
            toast(R.string.calendar_not_available)
        }
    }

    private fun handleRecordingToggle() {
        when (CallRecordingManager.state.value) {
            CallRecordingManager.State.Idle -> {
                val number = CallManager.getPrimaryCall()?.details?.handle?.schemeSpecificPart.orEmpty()
                CallRecordingManager.start(this, number)
            }
            is CallRecordingManager.State.Recording -> CallRecordingManager.stop()
            else -> Unit
        }
    }

    private val callCallback = object : CallManagerListener {
        override fun onStateChanged() {
            runOnUiThread {
                val phoneState = CallManager.getPhoneState()
                if (phoneState == NoCall) {
                    finishEndedCall()
                } else {
                    syncWithCallManager()
                }
            }
        }

        override fun onAudioStateChanged(audioState: AudioRoute) {
            runOnUiThread { syncWithCallManager() }
        }

        override fun onPrimaryCallChanged(call: Call) {
            runOnUiThread { syncWithCallManager() }
        }

        override fun onSecondCallArrived(call: Call) {
            runOnUiThread { syncWithCallManager() }
        }

        override fun onRingingCallEnded() {
            callAudioManager.stopCallWaitingTone()
            runOnUiThread { syncWithCallManager() }
        }
    }

    @SuppressLint("NewApi")
    private fun addLockScreenFlags() {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (isOreoMr1Plus()) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
            try {
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                @Suppress("DEPRECATION")
                screenOnWakeLock = powerManager.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "com.callpilot.phone:screen_wake_lock",
                )
                screenOnWakeLock?.acquire(5 * 1000L)
            } catch (_: Exception) {
            }
        }
    }

    private fun enableProximitySensor() {
        if (!config.disableProximitySensor && (proximityWakeLock == null || proximityWakeLock?.isHeld == false)) {
            try {
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                proximityWakeLock = powerManager.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "com.callpilot.phone:wake_lock")
                proximityWakeLock?.acquire(60 * MINUTE_SECONDS * 1000L)
            } catch (_: Exception) {
            }
        }
    }

    private fun disableProximitySensor() {
        try {
            if (proximityWakeLock?.isHeld == true) {
                proximityWakeLock?.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            }
        } catch (_: Exception) {
        }
    }

    private fun startFloatingButton(phoneNumber: String? = null) {
        if (!Settings.canDrawOverlays(this)) return
        val intent = Intent(this, FloatingButtonService::class.java).apply {
            putExtra("phone_number", phoneNumber)
        }
        try {
            if (isOreoPlus()) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            FloatingButtonService.isStartRequested = true
        } catch (_: Exception) {
        }
    }

    private fun stopFloatingButton() {
        if (!FloatingButtonService.isStartRequested) return
        try {
            startService(Intent(this, FloatingButtonService::class.java).setAction(FloatingButtonService.ACTION_STOP))
        } catch (_: Exception) {
        }
    }

    private fun safeFinishAndRemoveTask() {
        try {
            if (intent != null) finishAndRemoveTask() else finish()
        } catch (_: Exception) {
            finish()
        }
    }

    companion object {
        const val EXTRA_ACCEPT_CALL = "com.callpilot.phone.extra.ACCEPT_CALL"

        @Volatile
        var isInForeground = false
            private set

        fun getStartIntent(context: Context): Intent {
            return Intent(context, CallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
        }
    }
}
