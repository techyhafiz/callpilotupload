package com.callpilot.phone.activities

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ScheduledAiCallReceiver
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.BridgeAutoSetupController
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.extensions.clearMissedCalls
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.ensureRelayLightThemeDefaults
import com.callpilot.phone.extensions.ensureValidAppIconColor
import com.callpilot.phone.extensions.launchCreateNewContactIntent
import com.callpilot.phone.extensions.safeExtractTelNumber
import com.callpilot.phone.extensions.startAddContactIntent
import com.callpilot.phone.extensions.startCallIntent
import com.callpilot.phone.extensions.startCallWithConfirmationCheck
import com.callpilot.phone.extensions.startNovaContactDetailsIntent
import com.callpilot.phone.helpers.CallLogWatcher
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.DIALPAD_TONE_LENGTH_MS
import com.callpilot.phone.helpers.FrequentContactsShortcutHelper
import com.callpilot.phone.helpers.NoCall
import com.callpilot.phone.helpers.SpecialCodeDispatcher
import com.callpilot.phone.helpers.SpecialCodeType
import com.callpilot.phone.helpers.ToneGeneratorHelper
import com.callpilot.phone.models.Events
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.ai.PhonexaSetupWizardSheetContent
import com.callpilot.phone.ui.components.RelayBottomNavBar
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelayOngoingCallBanner
import com.callpilot.phone.ui.components.RelayTab
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.main.AssistantScreen
import com.callpilot.phone.ui.main.ContactsScreen
import com.callpilot.phone.ui.main.DialerMainViewModel
import com.callpilot.phone.ui.main.JarvisFloatingDock
import com.callpilot.phone.ui.main.KeypadScreen
import com.callpilot.phone.ui.main.RecentScreen
import com.callpilot.phone.ui.theme.RelayTheme
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.deleteBlockedNumber
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.PERMISSION_WRITE_CALL_LOG
import org.fossify.commons.helpers.REQUEST_CODE_SET_DEFAULT_DIALER
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class MainActivity : SimpleActivity() {

    private enum class PendingMicAction {
        NONE,
        MIC_TEST,
        SELF_CALL,
        COMMAND_VOICE,
    }

    private val viewModel: DialerMainViewModel by viewModels()
    private val voiceCommandRequestTrigger = MutableStateFlow(0L)
    private val showWizardRequestTrigger = MutableStateFlow(0L)
    private val openFullChatTrigger = MutableStateFlow(0L)
    private val openAiBridgeSetupTrigger = MutableStateFlow(0L)
    private val showFullScreenOnboardingState = MutableStateFlow(false)
    private var toneGeneratorHelper: ToneGeneratorHelper? = null
    private var backCallback: OnBackPressedCallback? = null
    private var lastCallTapElapsedMs = 0L
    private var hasPermanentlyDeniedRuntimePerms = false
    private var pendingDialClearOnCallStart = false
    private var pendingDialClearArmedAtMs = 0L
    private var pendingMicTestVoiceReply = true
    private var pendingWavTestVoiceReply = true
    private var pendingMicAction = PendingMicAction.NONE

    private val recordAudioLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = PendingMicAction.NONE
        if (granted) {
            when (action) {
                PendingMicAction.SELF_CALL -> startSelfCallNow(viewModel.uiState.value.assistantMode)
                PendingMicAction.COMMAND_VOICE -> {
                    voiceCommandRequestTrigger.value = System.currentTimeMillis()
                }
                PendingMicAction.MIC_TEST, PendingMicAction.NONE -> {
                    AiCallSessionManager.startMicTestBench(applicationContext, withVoiceReply = pendingMicTestVoiceReply)
                }
            }
        } else {
            val msg = when (action) {
                PendingMicAction.SELF_CALL -> "Microphone permission is needed for Self Call (AI)"
                PendingMicAction.COMMAND_VOICE -> "Microphone permission is needed to speak commands"
                else -> "Microphone permission is needed for live Mic Test"
            }
            toast(msg, Toast.LENGTH_LONG)
        }
    }

    private val wavPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            AiCallSessionManager.runWavTestBench(applicationContext, uri, withVoiceReply = pendingWavTestVoiceReply)
        }
    }

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        config.runtimePermissionsRequestedOnce = true
        hasPermanentlyDeniedRuntimePerms = results.entries.any { (perm, granted) ->
            !granted && !shouldShowRequestPermissionRationale(perm)
        }
        syncEnvironmentAndData(forceContacts = true)
        CallLogWatcher.ensureRegistered(this)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        ensureRelayLightThemeDefaults()
        super.onCreate(savedInstanceState)
        AiCallSessionManager.initialize(applicationContext)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        appLaunched(BuildConfig.APPLICATION_ID)
        ensureValidAppIconColor()
        toneGeneratorHelper = ToneGeneratorHelper(this, DIALPAD_TONE_LENGTH_MS)
        EventBus.getDefault().register(this)

        backCallback = onBackPressedDispatcher.addCallback(this, enabled = false) {
            val state = viewModel.uiState.value
            when {
                state.isKeypadSheetOpen -> viewModel.closeKeypadSheet()
                state.searchQuery.isNotEmpty() -> viewModel.updateSearchQuery("")
                state.selectedTab != RelayTab.RECENT -> viewModel.selectTab(RelayTab.RECENT)
            }
        }

        setContent {
            RelayTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val aiSessionState by AiCallSessionManager.state.collectAsStateWithLifecycle()
                val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
                val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
                val scheduledCalls by AiVaultStore.scheduledCalls.collectAsStateWithLifecycle()
                val callRecords by AiVaultStore.callRecords.collectAsStateWithLifecycle()
                val savedNotes by AiSettingsStore.notes.collectAsStateWithLifecycle()
                val personas by AiVaultStore.personas.collectAsStateWithLifecycle()
                val activePersonaId by AiVaultStore.activePersonaId.collectAsStateWithLifecycle()
                val showFullScreenOnboarding by showFullScreenOnboardingState.collectAsStateWithLifecycle()
                val recentListState = rememberLazyListState()
                val contactsListState = rememberLazyListState()
                val assistantListState = rememberLazyListState()

                LaunchedEffect(Unit) {
                    AiSettingsStore.ensureLoaded(applicationContext)
                    AiVaultStore.ensureLoaded(applicationContext)
                    PhonexaAdbBridgeManager.refreshStatus(applicationContext)
                    val isScheduledAlarmLaunch = intent?.getLongExtra(ScheduledAiCallScheduler.EXTRA_TRIGGER_SCHEDULED_CALL_ID, -1L)?.let { it > 0L } == true
                    val isDirectShortcutLaunch = intent?.hasExtra(EXTRA_OPEN_TAB) == true ||
                        intent?.getBooleanExtra(EXTRA_OPEN_JARVIS_CHAT, false) == true ||
                        intent?.getBooleanExtra(EXTRA_START_SELF_CALL, false) == true ||
                        intent?.getBooleanExtra(EXTRA_OPEN_KEYPAD, false) == true ||
                        !intent?.getStringExtra(EXTRA_DIAL_NUMBER).isNullOrBlank() ||
                        intent?.action == Intent.ACTION_DIAL
                    if (!AiVaultStore.setupWizardCompleted.value && !isScheduledAlarmLaunch && !isDirectShortcutLaunch) {
                        showFullScreenOnboardingState.value = true
                    }
                }
                LaunchedEffect(uiState.searchQuery, uiState.selectedTab, uiState.isKeypadSheetOpen) {
                    backCallback?.isEnabled = uiState.isKeypadSheetOpen ||
                        uiState.searchQuery.isNotEmpty() ||
                        uiState.selectedTab != RelayTab.RECENT
                }
                LaunchedEffect(uiState.ongoingCallSummary) {
                    if (uiState.ongoingCallSummary != null && pendingDialClearOnCallStart) {
                        val withinWindow = (SystemClock.elapsedRealtime() - pendingDialClearArmedAtMs) < 15_000L
                        pendingDialClearOnCallStart = false
                        pendingDialClearArmedAtMs = 0L
                        if (withinWindow) {
                            viewModel.clearDialedNumber()
                        }
                    }
                }

                if (showFullScreenOnboarding) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        PhonexaSetupWizardSheetContent(
                            settings = aiSettings,
                            bridgeState = bridgeState,
                            contacts = uiState.contacts,
                            onRequestDefaultDialer = { launchSetDefaultDialerIntentSafe() },
                            onRequestPermissions = ::requestMissingRuntimePermissions,
                            onOpenExactAlarmSettings = { ScheduledAiCallScheduler.openExactAlarmSettings(this@MainActivity) },
                            onOpenAdbSetup = {
                                AiVaultStore.markSetupWizardCompleted(applicationContext, true)
                                showFullScreenOnboardingState.value = false
                                openFullChatTrigger.value = 0L
                                viewModel.selectTab(RelayTab.ASSISTANT)
                                openAiBridgeSetupTrigger.value = System.currentTimeMillis()
                            },
                            onFinishAndOpenChat = {
                                showFullScreenOnboardingState.value = false
                                viewModel.selectTab(RelayTab.ASSISTANT)
                                openFullChatTrigger.value = System.currentTimeMillis()
                            },
                            onSkip = {
                                showFullScreenOnboardingState.value = false
                                viewModel.selectTab(RelayTab.RECENT)
                            },
                            fullScreen = true,
                            isDefaultDialerOverride = uiState.isDefaultDialer,
                            hasCorePermissionsOverride = null,
                            hasCallScreeningRole = uiState.hasCallScreeningRole,
                            onRequestCallScreeningRole = {
                                requestCallScreeningRole { granted ->
                                    viewModel.refreshEnvironment(isPhonexaDefaultDialer(), granted)
                                }
                            },
                        )
                    }
                } else {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.surface,
                        bottomBar = {
                            RelayBottomNavBar(
                                selectedTab = uiState.selectedTab,
                                onTabSelected = { tab -> viewModel.selectTab(tab) },
                            )
                        },
                        floatingActionButton = {
                            if (uiState.selectedTab == RelayTab.RECENT || uiState.selectedTab == RelayTab.CONTACTS) {
                                FloatingActionButton(
                                    onClick = { viewModel.openKeypadSheet() },
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Dialpad,
                                        contentDescription = "Open keypad",
                                    )
                                }
                            }
                        },
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                .padding(bottom = innerPadding.calculateBottomPadding()),
                        ) {
                            val ongoing = uiState.ongoingCallSummary
                            val activeBannerCall = ongoing?.takeIf { uiState.selectedTab != RelayTab.RECENT }
                            val showTopOngoingBanner = activeBannerCall != null
                            if (activeBannerCall != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    RelayOngoingCallBanner(
                                        callerName = activeBannerCall.callerName,
                                        statusText = activeBannerCall.statusText,
                                        onReturnToCall = ::returnToOngoingCall,
                                        modifier = Modifier
                                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .then(
                                        if (showTopOngoingBanner) {
                                            Modifier.consumeWindowInsets(
                                                WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                when (uiState.selectedTab) {
                                    RelayTab.RECENT -> RecentScreen(
                                        uiState = uiState,
                                        bridgeState = bridgeState,
                                        listState = recentListState,
                                        onOpenSettings = ::openSettingsScreen,
                                        onOpenBridgeSetup = {
                                            openFullChatTrigger.value = 0L
                                            viewModel.selectTab(RelayTab.ASSISTANT)
                                            openAiBridgeSetupTrigger.value = System.currentTimeMillis()
                                        },
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onSelectFilter = viewModel::selectFilter,
                                        onSetDefaultDialer = { launchSetDefaultDialerIntentSafe() },
                                        onDismissDefaultDialerBanner = viewModel::dismissDefaultDialerBanner,
                                        onRequestPermissions = ::requestMissingRuntimePermissions,
                                        onReturnToOngoingCall = ::returnToOngoingCall,
                                        onCallNumber = { number, name, forceSim ->
                                            initiateCall(number, name, forceSim)
                                        },
                                        onCallContact = { contact ->
                                            startCallWithConfirmationCheck(contact)
                                        },
                                        onPlaceAiCall = { targetNumber, recipientName, objective ->
                                            placeOutboundAiCall(targetNumber, recipientName, objective)
                                        },
                                        onOpenAssistantTab = { viewModel.selectTab(RelayTab.ASSISTANT) },
                                        onOpenContactsTab = { viewModel.selectTab(RelayTab.CONTACTS) },
                                        onOpenContactDetails = { contact ->
                                            startNovaContactDetailsIntent(contact)
                                        },
                                        onViewOrAddContactByNumber = { phone ->
                                            val existing = viewModel.findContactForNumber(phone)
                                            if (existing != null) {
                                                startNovaContactDetailsIntent(existing)
                                            } else {
                                                startAddContactIntent(phone)
                                            }
                                        },
                                        onAddNewContact = { phone ->
                                            if (phone.isNullOrBlank()) {
                                                launchCreateNewContactIntent()
                                            } else {
                                                startAddContactIntent(phone)
                                            }
                                        },
                                        onOpenCallHistoryDetails = ::openCallHistoryDetails,
                                        onSendSms = { number -> launchSendSMSIntent(number) },
                                        onCopyNumber = { number -> copyToClipboard(number) },
                                        onBlockNumber = ::blockPhoneNumber,
                                        onUnblockNumber = ::unblockPhoneNumber,
                                        onDeleteRecentCall = ::handleDeleteRecentCall,
                                    )

                                    RelayTab.CONTACTS -> ContactsScreen(
                                        uiState = uiState,
                                        listState = contactsListState,
                                        onOpenSettings = ::openSettingsScreen,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onRequestPermissions = ::requestMissingRuntimePermissions,
                                        onCallContact = { contact -> startCallWithConfirmationCheck(contact) },
                                        onOpenContactDetails = { contact -> startNovaContactDetailsIntent(contact) },
                                        onAddNewContact = { launchCreateNewContactIntent() },
                                    )

                                    RelayTab.KEYPAD -> KeypadScreen(
                                        uiState = uiState,
                                        onOpenSettings = ::openSettingsScreen,
                                        onDigitPress = ::onDialpadDigitPressed,
                                        onDigitLongPress = ::onDialpadDigitLongPressed,
                                        onBackspaceClick = { viewModel.deleteLastDialChar() },
                                        onBackspaceLongClick = { viewModel.clearDialedNumber() },
                                        onPasteNumber = { pasted -> viewModel.setDialedNumber(pasted) },
                                        onSelectSuggestion = { suggestion ->
                                            viewModel.setDialedNumber(suggestion.phoneNumber)
                                        },
                                        onCallSuggestion = { suggestion ->
                                            initiateCall(
                                                recipient = suggestion.phoneNumber,
                                                name = suggestion.displayName,
                                                forceSimSelector = false,
                                            )
                                        },
                                        onSaveNumber = { number ->
                                            startAddContactIntent(number)
                                        },
                                        onOpenMatchedContact = { contact ->
                                            startNovaContactDetailsIntent(contact)
                                        },
                                        onCallClick = ::dialpadCallAction,
                                        onCallLongClick = ::dialpadLongCallAction,
                                        onPlaceAiCall = { targetNumber, recipientName, objective ->
                                            placeOutboundAiCall(targetNumber, recipientName, objective)
                                        },
                                    )

                                    RelayTab.ASSISTANT -> AssistantScreen(
                                        uiState = uiState,
                                        listState = assistantListState,
                                        showBottomHeroDock = false,
                                        onOpenSettings = ::openSettingsScreen,
                                        onOpenKeypad = { viewModel.openKeypadSheet() },
                                        onSelectMode = { mode ->
                                            viewModel.setAssistantMode(mode)
                                        },
                                        onSelectModeWithTimer = { mode, mins, revertTo ->
                                            viewModel.setAssistantModeTimer(mode, mins, revertTo)
                                        },
                                        onClearModeTimer = { viewModel.clearAssistantModeTimer() },
                                        onScheduleFutureMode = { mode, startsAt, mins, revertTo ->
                                            viewModel.scheduleFutureAssistantMode(mode, startsAt, mins, revertTo)
                                        },
                                        onCancelScheduledMode = { schedId ->
                                            viewModel.cancelScheduledAssistantMode(schedId)
                                        },
                                        voiceCommandTriggerFlow = voiceCommandRequestTrigger,
                                        onRequestMicPermissionForCommand = {
                                            val hasMic = ContextCompat.checkSelfPermission(
                                                this@MainActivity,
                                                Manifest.permission.RECORD_AUDIO,
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasMic) {
                                                voiceCommandRequestTrigger.value = System.currentTimeMillis()
                                            } else {
                                                pendingMicAction = PendingMicAction.COMMAND_VOICE
                                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        },
                                        onTriggerScheduledCallNow = { schedId ->
                                            ScheduledAiCallReceiver.triggerScheduledCall(this@MainActivity, schedId)
                                        },
                                        onRequestDefaultDialer = { launchSetDefaultDialerIntentSafe() },
                                        onRequestPermissions = ::requestMissingRuntimePermissions,
                                        showWizardTriggerFlow = showWizardRequestTrigger,
                                        openFullChatTriggerFlow = openFullChatTrigger,
                                        openBridgeSetupTriggerFlow = openAiBridgeSetupTrigger,
                                        onConsumeVoiceCommandTrigger = { voiceCommandRequestTrigger.value = 0L },
                                        onConsumeWizardTrigger = { showWizardRequestTrigger.value = 0L },
                                        onConsumeFullChatTrigger = { openFullChatTrigger.value = 0L },
                                        onConsumeBridgeSetupTrigger = { openAiBridgeSetupTrigger.value = 0L },
                                        onOpenContactsTab = { viewModel.selectTab(RelayTab.CONTACTS) },
                                        onPlaceAiCall = { targetNumber, recipientName, objective ->
                                            placeOutboundAiCall(targetNumber, recipientName, objective)
                                        },
                                        onPlaceDirectCall = { targetNumber, name ->
                                            initiateCall(
                                                recipient = targetNumber,
                                                name = name.ifBlank { targetNumber },
                                                forceSimSelector = false,
                                            )
                                        },
                                        onBlockPhoneNumber = ::blockPhoneNumber,
                                        onUnblockPhoneNumber = ::unblockPhoneNumber,
                                        onStartSelfCall = { launchSelfCallFlow(uiState.assistantMode) },
                                        onStartMicTest = { withVoiceReply ->
                                            pendingMicTestVoiceReply = withVoiceReply
                                            pendingMicAction = PendingMicAction.MIC_TEST
                                            val hasMic = ContextCompat.checkSelfPermission(
                                                this@MainActivity,
                                                Manifest.permission.RECORD_AUDIO,
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasMic) {
                                                pendingMicAction = PendingMicAction.NONE
                                                AiCallSessionManager.startMicTestBench(applicationContext, withVoiceReply)
                                            } else {
                                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        },
                                        onPickWavForTest = { withVoiceReply ->
                                            pendingWavTestVoiceReply = withVoiceReply
                                            wavPickerLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*"))
                                        },
                                        onToggleBlockUnknown = { enabled ->
                                            if (enabled && !isCallScreeningRoleHeld()) {
                                                requestCallScreeningRole { granted ->
                                                    viewModel.refreshEnvironment(isPhonexaDefaultDialer(), granted)
                                                    viewModel.setBlockUnknownNumbers(granted)
                                                    if (!granted) {
                                                        toast("Set CallPilot as Caller ID & spam app to block unknown callers")
                                                    }
                                                }
                                            } else {
                                                viewModel.setBlockUnknownNumbers(enabled)
                                            }
                                        },
                                        onToggleBlockHidden = { enabled ->
                                            if (enabled && !isCallScreeningRoleHeld()) {
                                                requestCallScreeningRole { granted ->
                                                    viewModel.refreshEnvironment(isPhonexaDefaultDialer(), granted)
                                                    viewModel.setBlockHiddenNumbers(granted)
                                                    if (!granted) {
                                                        toast("Set CallPilot as Caller ID & spam app to block hidden callers")
                                                    }
                                                }
                                            } else {
                                                viewModel.setBlockHiddenNumbers(enabled)
                                            }
                                        },
                                    )
                                }
                                val pendingSchedulesCount = scheduledCalls.count {
                                    it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED
                                }
                                val dockAttentionCount = callRecords.count {
                                    (it.needsAttention || it.callbackRequested) && !it.attentionDismissed
                                } + savedNotes.count {
                                    !it.dismissed && (
                                        it.callbackRequested ||
                                            it.urgency.equals("high", ignoreCase = true) ||
                                            it.kind.equals("reminder", ignoreCase = true)
                                        )
                                }
                                val activePersona = personas.firstOrNull { it.id == activePersonaId }
                                    ?: AiVaultStore.DEFAULT_JARVIS_PERSONA
                                val dockVoice = AiVaultStore.effectiveVoiceName(applicationContext, activePersona)
                                JarvisFloatingDock(
                                    assistantName = aiSettings.assistantName,
                                    activeMode = uiState.assistantMode,
                                    isOnJarvisTab = uiState.selectedTab == RelayTab.ASSISTANT,
                                    voiceName = dockVoice,
                                    attentionCount = dockAttentionCount,
                                    pendingSchedulesCount = pendingSchedulesCount,
                                    isCallActive = aiSessionState.isSelfCall,
                                    activeExpiresAtMs = uiState.activeModeExpiresAtMs,
                                    visible = !uiState.isKeypadSheetOpen && uiState.selectedTab != RelayTab.KEYPAD,
                                    onSelfCallClick = { launchSelfCallFlow(uiState.assistantMode) },
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }
                        }
                    }

                    if (uiState.isKeypadSheetOpen) {
                        val keypadSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        RelayModalBottomSheet(
                            onDismissRequest = { viewModel.closeKeypadSheet() },
                            sheetState = keypadSheetState,
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            KeypadScreen(
                                uiState = uiState,
                                isSheetMode = true,
                                onDismissSheet = { viewModel.closeKeypadSheet() },
                                onOpenSettings = {
                                    viewModel.closeKeypadSheet()
                                    openSettingsScreen()
                                },
                                onDigitPress = ::onDialpadDigitPressed,
                                onDigitLongPress = ::onDialpadDigitLongPressed,
                                onBackspaceClick = { viewModel.deleteLastDialChar() },
                                onBackspaceLongClick = { viewModel.clearDialedNumber() },
                                onPasteNumber = { pasted -> viewModel.setDialedNumber(pasted) },
                                onSelectSuggestion = { suggestion ->
                                    viewModel.setDialedNumber(suggestion.phoneNumber)
                                },
                                onCallSuggestion = { suggestion ->
                                    viewModel.closeKeypadSheet()
                                    initiateCall(
                                        recipient = suggestion.phoneNumber,
                                        name = suggestion.displayName,
                                        forceSimSelector = false,
                                    )
                                },
                                onSaveNumber = { number ->
                                    viewModel.closeKeypadSheet()
                                    startAddContactIntent(number)
                                },
                                onOpenMatchedContact = { contact ->
                                    viewModel.closeKeypadSheet()
                                    startNovaContactDetailsIntent(contact)
                                },
                                onCallClick = {
                                    dialpadCallAction { viewModel.closeKeypadSheet() }
                                },
                                onCallLongClick = {
                                    dialpadLongCallAction { viewModel.closeKeypadSheet() }
                                },
                                onPlaceAiCall = { targetNumber, recipientName, objective ->
                                    viewModel.closeKeypadSheet()
                                    placeOutboundAiCall(targetNumber, recipientName, objective)
                                },
                            )
                        }
                    }
                }
            }
        }

        if (savedInstanceState == null) {
            handleIncomingIntent(intent, isInitialLaunch = true)
        }
        requestMissingRuntimePermissionsIfNeeded()
        CallLogWatcher.ensureRegistered(this)
        ensureBackgroundThread {
            FrequentContactsShortcutHelper.refresh(applicationContext)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        ensureRelayLightThemeDefaults()
        val state = viewModel.uiState.value
        backCallback?.isEnabled = state.isKeypadSheetOpen ||
            state.searchQuery.isNotEmpty() ||
            state.selectedTab != RelayTab.RECENT
        clearMissedCalls()
        BridgeAutoSetupController.resumeAfterPermissionReturn(applicationContext)
        syncEnvironmentAndData(forceContacts = false)
        lifecycleScope.launch { PhonexaAdbBridgeManager.refreshStatus(applicationContext) }
        CallPilotWidgetUpdater.refreshAll(applicationContext)
    }

    override fun onDestroy() {
        EventBus.getDefault().unregister(this)
        toneGeneratorHelper?.release()
        toneGeneratorHelper = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in AndroidX Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == REQUEST_CODE_SET_DEFAULT_DIALER) {
            syncEnvironmentAndData(forceContacts = true)
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onEvent(event: Events) {
        when (event) {
            is Events.RefreshCallLog -> viewModel.refreshData(forceContactsRefresh = false, bypassThrottle = true)
            is Events.NewCallLogAdded -> viewModel.onNewRecentCall(event.newCall)
            is Events.ContactsUpdated -> {
                ContactsCache.invalidate()
                viewModel.refreshData(forceContactsRefresh = true, bypassThrottle = true)
            }
        }
    }

    private fun syncEnvironmentAndData(forceContacts: Boolean) {
        viewModel.refreshEnvironment(isPhonexaDefaultDialer(), isCallScreeningRoleHeld())
        viewModel.refreshData(forceContactsRefresh = forceContacts, bypassThrottle = forceContacts)
    }

    private fun handleIncomingIntent(intent: Intent?, isInitialLaunch: Boolean = false) {
        if (intent == null) return
        val scheduledId = intent.getLongExtra(ScheduledAiCallScheduler.EXTRA_TRIGGER_SCHEDULED_CALL_ID, -1L)
        if (scheduledId > 0L) {
            intent.removeExtra(ScheduledAiCallScheduler.EXTRA_TRIGGER_SCHEDULED_CALL_ID)
            showFullScreenOnboardingState.value = false
            ScheduledAiCallReceiver.triggerScheduledCall(this, scheduledId)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_WIZARD, false)) {
            intent.removeExtra(EXTRA_OPEN_WIZARD)
            showFullScreenOnboardingState.value = true
            return
        }
        if (intent.getBooleanExtra(EXTRA_START_SELF_CALL, false)) {
            intent.removeExtra(EXTRA_START_SELF_CALL)
            showFullScreenOnboardingState.value = false
            viewModel.selectTab(RelayTab.ASSISTANT)
            launchSelfCallFlow(viewModel.uiState.value.assistantMode)
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_JARVIS_CHAT, false)) {
            intent.removeExtra(EXTRA_OPEN_JARVIS_CHAT)
            showFullScreenOnboardingState.value = false
            viewModel.selectTab(RelayTab.ASSISTANT)
            openFullChatTrigger.value = System.currentTimeMillis()
            return
        }
        val explicitTabName = intent.getStringExtra(EXTRA_OPEN_TAB)
        if (!explicitTabName.isNullOrBlank()) {
            intent.removeExtra(EXTRA_OPEN_TAB)
            showFullScreenOnboardingState.value = false
            runCatching { RelayTab.valueOf(explicitTabName) }.getOrNull()?.let { targetTab ->
                viewModel.selectTab(targetTab)
                return
            }
        }
        val openKeypad = intent.getBooleanExtra(EXTRA_OPEN_KEYPAD, false)
        intent.removeExtra(EXTRA_OPEN_KEYPAD)
        val extraNumber = intent.getStringExtra(EXTRA_DIAL_NUMBER)
        intent.removeExtra(EXTRA_DIAL_NUMBER)
        val isMissedCallListIntent = intent.action == Intent.ACTION_VIEW &&
            intent.type == "vnd.android.cursor.dir/calls"
        val uriNumber = when (intent.action) {
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data?.scheme.equals("tel", ignoreCase = true)) {
                    safeExtractTelNumber(data?.schemeSpecificPart.orEmpty())
                } else {
                    null
                }
            }
            else -> null
        }

        val resolvedNumber = extraNumber ?: uriNumber
        when {
            !resolvedNumber.isNullOrBlank() -> {
                showFullScreenOnboardingState.value = false
                viewModel.setDialedNumber(resolvedNumber)
                viewModel.openKeypadSheet()
            }
            isMissedCallListIntent -> {
                showFullScreenOnboardingState.value = false
                viewModel.selectTab(RelayTab.RECENT)
            }
            openKeypad || intent.action == Intent.ACTION_DIAL -> {
                showFullScreenOnboardingState.value = false
                viewModel.openKeypadSheet()
            }
            isInitialLaunch && config.openDialPadAtLaunch && AiVaultStore.setupWizardCompleted.value -> {
                viewModel.openKeypadSheet()
            }
        }
    }

    private fun placeOutboundAiCall(targetNumber: String, recipientName: String?, objective: String) {
        val cleanNum = targetNumber.trim()
        if (cleanNum.isBlank()) return
        val armed = AiCallSessionManager.armOutboundAiCall(
            context = this,
            phoneNumber = cleanNum,
            recipientName = recipientName,
            objective = objective,
            preset = viewModel.uiState.value.assistantMode,
        )
        if (!armed) {
            toast("Add Gemini API key in Settings → AI Engines first", Toast.LENGTH_LONG)
        } else {
            lastCallTapElapsedMs = SystemClock.elapsedRealtime()
            startCallIntent(cleanNum, forceSimSelector = false)
        }
    }

    private fun dialpadCallAction(onCallDispatched: () -> Unit = {}) {
        val state = viewModel.uiState.value
        val current = state.dialedNumber
        if (current.isBlank()) {
            viewModel.populateLastOutgoingNumber { found ->
                if (!found) {
                    toast("Enter a number to call", Toast.LENGTH_SHORT)
                }
            }
        } else {
            val name = state.exactContactName.ifBlank { current }
            onCallDispatched()
            initiateCall(current, name, forceSimSelector = false)
        }
    }

    private fun dialpadLongCallAction(onCallDispatched: () -> Unit = {}) {
        val state = viewModel.uiState.value
        val current = state.dialedNumber
        if (current.isNotBlank()) {
            val name = state.exactContactName.ifBlank { current }
            onCallDispatched()
            initiateCall(current, name, forceSimSelector = state.hasMultipleSims)
        }
    }

    private fun onDialpadDigitPressed(digit: Char) {
        pendingDialClearOnCallStart = false
        pendingDialClearArmedAtMs = 0L
        viewModel.appendDialChar(digit)
        if (config.dialpadBeeps) {
            toneGeneratorHelper?.playShortTone(digit)
        }
        val current = viewModel.uiState.value.dialedNumber
        val codeType = SpecialCodeDispatcher.classify(current)
        if (codeType == SpecialCodeType.SECRET_CODE || current == "*#06#") {
            if (SpecialCodeDispatcher.dispatch(this, current, null)) {
                viewModel.clearDialedNumber()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun onDialpadDigitLongPressed(digit: Char) {
        when (digit) {
            '0' -> viewModel.appendDialChar('+')
            '1' -> {
                val voicemail = try {
                    val tm = getSystemService(TelecomManager::class.java)
                    if (tm != null &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                    ) {
                        val accountHandle = tm.getDefaultOutgoingPhoneAccount("tel")
                            ?: tm.callCapablePhoneAccounts.firstOrNull()
                        accountHandle?.let { tm.getVoiceMailNumber(it) }
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
                val speedDial1 = config.getSpeedDialValues().firstOrNull { it.id == 1 }
                val target = voicemail?.takeIf { it.isNotBlank() } ?: speedDial1?.number.orEmpty()
                val label = if (!voicemail.isNullOrBlank()) {
                    "Voicemail"
                } else {
                    speedDial1?.displayName?.ifBlank { target } ?: "Voicemail"
                }
                if (target.isNotBlank()) {
                    initiateCall(target, label, forceSimSelector = false)
                } else {
                    toast("No voicemail or speed dial #1 configured", Toast.LENGTH_SHORT)
                    startActivity(Intent(this, ManageSpeedDialActivity::class.java))
                }
            }
            in '2'..'9' -> {
                val id = digit.digitToInt()
                val match = config.getSpeedDialValues().firstOrNull { it.id == id }
                if (match != null && match.number.isNotBlank()) {
                    initiateCall(match.number, match.displayName.ifBlank { match.number }, forceSimSelector = false)
                } else {
                    toast("Speed dial #$id not assigned", Toast.LENGTH_SHORT)
                    startActivity(Intent(this, ManageSpeedDialActivity::class.java))
                }
            }
        }
    }

    private fun initiateCall(recipient: String, name: String, forceSimSelector: Boolean) {
        if (recipient.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastCallTapElapsedMs < 500L) return
        lastCallTapElapsedMs = now
        pendingDialClearOnCallStart = recipient == viewModel.uiState.value.dialedNumber
        pendingDialClearArmedAtMs = if (pendingDialClearOnCallStart) now else 0L
        startCallWithConfirmationCheck(recipient, name, forceSimSelector)
    }

    private fun openSettingsScreen() {
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    private fun returnToOngoingCall() {
        if (CallManager.getPhoneState() != NoCall) {
            startActivity(CallActivity.getStartIntent(this))
        }
    }

    private fun openCallHistoryDetails(call: RecentCall) {
        Intent(this, ContactCallHistoryActivity::class.java).apply {
            putExtra(ContactCallHistoryActivity.EXTRA_CALL_ID, call.id)
            putExtra(ContactCallHistoryActivity.EXTRA_PHONE_NUMBER, call.phoneNumber)
            putExtra(ContactCallHistoryActivity.EXTRA_NAME, call.name)
            putExtra(ContactCallHistoryActivity.EXTRA_PHOTO_URI, call.photoUri)
            putExtra(ContactCallHistoryActivity.EXTRA_START_TS, call.startTS)
            putExtra(ContactCallHistoryActivity.EXTRA_DURATION, call.duration)
            putExtra(ContactCallHistoryActivity.EXTRA_TYPE, call.type)
            putExtra(ContactCallHistoryActivity.EXTRA_SIM_ID, call.simID)
            putExtra(ContactCallHistoryActivity.EXTRA_SIM_COLOR, call.simColor)
            putExtra(ContactCallHistoryActivity.EXTRA_SPECIFIC_NUMBER, call.specificNumber)
            putExtra(ContactCallHistoryActivity.EXTRA_SPECIFIC_TYPE, call.specificType)
            putExtra(ContactCallHistoryActivity.EXTRA_IS_UNKNOWN_NUMBER, call.isUnknownNumber)
            startActivity(this)
        }
    }

    private fun handleDeleteRecentCall(call: RecentCall) {
        handlePermission(PERMISSION_WRITE_CALL_LOG) { granted ->
            if (granted) {
                viewModel.deleteRecentCall(call) { deleted ->
                    if (!deleted) {
                        toast("Could not delete call log entry")
                    }
                }
            } else {
                toast("Call log write permission required to delete entries")
            }
        }
    }

    private fun blockPhoneNumber(number: String) = setNumberBlocked(number, block = true)

    private fun unblockPhoneNumber(number: String) = setNumberBlocked(number, block = false)

    private fun setNumberBlocked(number: String, block: Boolean) {
        if (number.isBlank()) return
        if (!isPhonexaDefaultDialer()) {
            showDefaultDialerDialog()
            return
        }
        ensureBackgroundThread {
            val ok = try {
                if (block) {
                    addBlockedNumber(number)
                } else {
                    deleteBlockedNumber(number)
                }
                true
            } catch (_: Exception) {
                false
            }
            com.callpilot.phone.helpers.RecentsHelper(applicationContext).invalidateCache()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val verb = if (block) "block" else "unblock"
                val past = if (block) "Blocked" else "Unblocked"
                if (ok) {
                    toast("$past $number")
                    viewModel.refreshData(forceContactsRefresh = false, bypassThrottle = true)
                } else {
                    toast("Could not $verb $number")
                }
            }
        }
    }

    private fun requestMissingRuntimePermissionsIfNeeded() {
        if (config.runtimePermissionsRequestedOnce) return
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            config.runtimePermissionsRequestedOnce = true
            runtimePermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requestMissingRuntimePermissions() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            val permanentlyDenied = hasPermanentlyDeniedRuntimePerms && missing.none { perm ->
                shouldShowRequestPermissionRationale(perm)
            }
            if (permanentlyDenied) {
                try {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", BuildConfig.APPLICATION_ID, null)
                        }
                    )
                    toast("Enable permissions in App Settings", Toast.LENGTH_LONG)
                } catch (_: Exception) {
                    runtimePermissionsLauncher.launch(missing.toTypedArray())
                }
            } else {
                config.runtimePermissionsRequestedOnce = true
                runtimePermissionsLauncher.launch(missing.toTypedArray())
            }
        } else {
            viewModel.refreshData(forceContactsRefresh = true, bypassThrottle = true)
        }
    }

    private fun requiredPermissions(): List<String> {
        val perms = mutableListOf(
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return perms
    }

    private fun launchSelfCallFlow(preset: AssistantMode) {
        val active = AiCallSessionManager.state.value
        if (active.isSelfCall && active.mode == AiCallMode.AI_HANDLING) {
            startActivity(Intent(this, SelfCallActivity::class.java))
            return
        }
        if (AiSettingsStore.ensureLoaded(applicationContext).geminiApiKey.isBlank()) {
            toast("Add GEMINI_API_KEY in Settings → AI Engines first", Toast.LENGTH_LONG)
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            startSelfCallNow(preset)
        } else {
            pendingMicAction = PendingMicAction.SELF_CALL
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startSelfCallNow(preset: AssistantMode) {
        val started = AiCallSessionManager.startSelfCall(
            context = applicationContext,
            preset = preset,
            startOnSpeaker = true,
        )
        if (started) {
            startActivity(Intent(this, SelfCallActivity::class.java))
        } else {
            toast(
                AiCallSessionManager.state.value.errorBanner ?: "Unable to start Self Call (AI)",
                Toast.LENGTH_LONG,
            )
        }
    }

    companion object {
        const val EXTRA_OPEN_KEYPAD = "extra_open_keypad"
        const val EXTRA_DIAL_NUMBER = "extra_dial_number"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_OPEN_JARVIS_CHAT = "extra_open_jarvis_chat"
        const val EXTRA_START_SELF_CALL = "extra_start_self_call"
        const val EXTRA_OPEN_WIZARD = "extra_open_wizard"
    }
}
