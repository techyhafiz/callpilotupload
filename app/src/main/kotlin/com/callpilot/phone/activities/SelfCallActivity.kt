package com.callpilot.phone.activities

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.FeedbackVote
import com.callpilot.phone.ai.JarvisAgentTools
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.SelfCallExternalAction
import com.callpilot.phone.ai.TrainingCategory
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.ensureRelayLightThemeDefaults
import com.callpilot.phone.extensions.startCallIntent
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.ai.AiHandlingCallView
import com.callpilot.phone.ui.ai.JarvisQuickActionDispatcher
import com.callpilot.phone.ui.ai.JarvisTrainingStudioSheetContent
import com.callpilot.phone.ui.call.CallParticipantSummary
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.theme.RelayTheme
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.models.contacts.Contact
import java.util.Locale

class SelfCallActivity : SimpleActivity() {

    private fun requiredPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.WRITE_CALL_LOG)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.WRITE_CONTACTS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        ensureRelayLightThemeDefaults()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            RelayTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
                val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
                val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
                val callerGroups by AiVaultStore.callerGroups.collectAsStateWithLifecycle()
                val trainingRules by AiVaultStore.trainingRules.collectAsStateWithLifecycle()
                val contactAliases by AiVaultStore.contactAliases.collectAsStateWithLifecycle()

                var permTick by remember { mutableIntStateOf(0) }
                val allPerms = remember { requiredPermissions() }
                val missingPerms = remember(permTick) {
                    allPerms.filter { perm ->
                        ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
                    }
                }
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    permTick += 1
                    ContactsCache.invalidate()
                }

                var contacts by remember { mutableStateOf<List<Contact>>(ContactsCache.getCachedContacts()) }
                var recentCalls by remember { mutableStateOf<List<RecentCall>>(emptyList()) }
                LaunchedEffect(permTick) {
                    ContactsCache.getContacts(applicationContext) { loaded ->
                        contacts = loaded
                        scope.launch {
                            recentCalls = withContext(Dispatchers.IO) {
                                JarvisAgentTools.getDeviceRecentCalls(applicationContext, loaded, limit = 60)
                            }
                        }
                    }
                }

                var showTrainingSheet by remember { mutableStateOf(false) }

                BackHandler(enabled = !showTrainingSheet) {
                    AiCallSessionManager.stopSelfCall(applicationContext)
                    finish()
                }

                var hasSeenActive by remember {
                    mutableStateOf(aiState.isSelfCall && aiState.mode == AiCallMode.AI_HANDLING)
                }

                LaunchedEffect(aiState.isSelfCall, aiState.mode) {
                    if (aiState.isSelfCall && aiState.mode == AiCallMode.AI_HANDLING) {
                        hasSeenActive = true
                    } else if (hasSeenActive) {
                        finish()
                    } else if (!aiState.isSelfCall && aiState.mode == AiCallMode.IDLE) {
                        delay(1200)
                        val cur = AiCallSessionManager.state.value
                        if (!cur.isSelfCall && cur.mode == AiCallMode.IDLE && cur.errorBanner.isNullOrBlank()) {
                            finish()
                        }
                    }
                }

                fun launchDirectDialFromSelfCall(phoneNumber: String) {
                    val clean = phoneNumber.trim()
                    if (clean.isBlank()) return
                    hasSeenActive = false
                    AiCallSessionManager.stopSelfCall(applicationContext)
                    startCallIntent(clean, forceSimSelector = false)
                    finish()
                }

                fun launchOutboundAiDialFromSelfCall(phoneNumber: String, recipientName: String?, objective: String) {
                    val clean = phoneNumber.trim()
                    if (clean.isBlank()) return
                    hasSeenActive = false
                    AiCallSessionManager.stopSelfCall(applicationContext)
                    val armed = AiCallSessionManager.armOutboundAiCall(
                        context = applicationContext,
                        phoneNumber = clean,
                        recipientName = recipientName,
                        objective = objective,
                        preset = AiCallSessionManager.state.value.activePreset,
                    )
                    if (!armed) {
                        Toast.makeText(
                            applicationContext,
                            "Add Gemini API key in Settings -> AI Engines first",
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        startCallIntent(clean, forceSimSelector = false)
                        finish()
                    }
                }

                LaunchedEffect(aiState.pendingSelfCallAction) {
                    val pending = aiState.pendingSelfCallAction ?: return@LaunchedEffect
                    AiCallSessionManager.consumePendingSelfCallAction()
                    when (pending) {
                        is SelfCallExternalAction.DialDirect -> {
                            delay(250)
                            launchDirectDialFromSelfCall(pending.phoneNumber)
                        }
                        is SelfCallExternalAction.StartAiCall -> {
                            delay(250)
                            launchOutboundAiDialFromSelfCall(
                                phoneNumber = pending.phoneNumber,
                                recipientName = pending.recipientName,
                                objective = pending.objective,
                            )
                        }
                    }
                }

                var elapsedSec by remember { mutableLongStateOf(0L) }
                LaunchedEffect(aiState.selfCallStartedAtMs, aiState.isSelfCall) {
                    while (aiState.isSelfCall && aiState.selfCallStartedAtMs > 0L) {
                        elapsedSec = ((System.currentTimeMillis() - aiState.selfCallStartedAtMs) / 1000L)
                            .coerceAtLeast(0L)
                        delay(1000)
                    }
                }

                val participant = remember(aiSettings.assistantName, aiState.activePreset) {
                    CallParticipantSummary(
                        displayName = "${aiSettings.assistantName} • Self Call",
                        phoneNumber = "${aiState.activePreset.label} mode",
                        numberLabel = "Live Voice & Chat",
                        photoUri = null,
                        isFavorite = false,
                    )
                }
                val resolvedVoiceLabel = remember(aiSettings.voiceName) {
                    AiSettingsStore.voiceDisplayLabel(AiVaultStore.effectiveVoiceName(applicationContext))
                }

                fun sendSelfCallPrompt(prompt: String) {
                    val clean = prompt.trim()
                    if (clean.isEmpty()) return
                    scope.launch {
                        AiCallSessionManager.sendSelfCallChatMessage(
                            context = applicationContext,
                            userInput = clean,
                            contacts = contacts,
                            recentCalls = recentCalls,
                            onModeChange = { mode ->
                                com.callpilot.phone.ai.ModeScheduleManager.activateMode(applicationContext, mode)
                            },
                        )
                    }
                }

                AiHandlingCallView(
                    participant = participant,
                    durationText = formatSelfCallDuration(elapsedSec),
                    aiState = aiState,
                    indicState = indicState,
                    onToggleGroqRescue = { enabled ->
                        AiCallSessionManager.setGroqRescueEnabled(applicationContext, enabled)
                    },
                    onToggleIndicHindi = { enabled ->
                        AiCallSessionManager.setIndicHindiEnabled(applicationContext, enabled)
                    },
                    onSendWhisper = {},
                    onTakeOverCall = {
                        AiCallSessionManager.stopSelfCall(applicationContext)
                        finish()
                    },
                    onEndCall = {
                        AiCallSessionManager.stopSelfCall(applicationContext)
                        finish()
                    },
                    onExitSelfCall = {
                        AiCallSessionManager.stopSelfCall(applicationContext)
                        finish()
                    },
                    isSelfCall = true,
                    isSpeakerOn = aiState.selfCallSpeakerOn,
                    isMicMuted = aiState.selfCallMicMuted,
                    onToggleSpeaker = {
                        AiCallSessionManager.toggleSelfCallSpeaker(applicationContext)
                    },
                    onToggleMicMute = {
                        AiCallSessionManager.toggleSelfCallMicMute()
                    },
                    onAcceptHandoff = {
                        AiCallSessionManager.acceptHandoffTakeover(applicationContext)
                    },
                    onDeclineHandoff = {
                        AiCallSessionManager.declineHandoffKeepAi(applicationContext)
                    },
                    selfCallMessages = aiState.selfCallMessages,
                    selfCallChatBusy = aiState.selfCallChatBusy,
                    selfCallMissingPermissionsCount = missingPerms.size,
                    callerGroups = callerGroups,
                    assistantName = aiSettings.assistantName,
                    voiceDisplayName = resolvedVoiceLabel,
                    onSendSelfCallChat = ::sendSelfCallPrompt,
                    onRequestAllPermissions = {
                        if (missingPerms.isNotEmpty()) {
                            permissionLauncher.launch(missingPerms.toTypedArray())
                        } else {
                            Toast.makeText(
                                applicationContext,
                                "All CallPilot permissions already granted",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    onOpenTraining = { showTrainingSheet = true },
                    onQuickAction = { action ->
                        JarvisQuickActionDispatcher.dispatch(
                            context = this@SelfCallActivity,
                            action = action,
                            onSendPrompt = ::sendSelfCallPrompt,
                            onOpenTraining = { showTrainingSheet = true },
                            onSelectMode = { mode ->
                                com.callpilot.phone.ai.ModeScheduleManager.activateMode(applicationContext, mode)
                            },
                            onTriggerScheduledCallNow = { schedId ->
                                val target = AiVaultStore.scheduledCalls.value.firstOrNull { it.id == schedId }
                                if (target != null) {
                                    AiVaultStore.updateScheduledCallStatus(
                                        context = applicationContext,
                                        id = target.id,
                                        status = ScheduledCallStatus.COMPLETED,
                                        statusNote = "Initiated manually from Self Call",
                                    )
                                    launchOutboundAiDialFromSelfCall(
                                        phoneNumber = target.phoneNumber,
                                        recipientName = target.recipientName,
                                        objective = target.objective,
                                    )
                                }
                            },
                            onPlaceDirectCall = { num, _ -> launchDirectDialFromSelfCall(num) },
                            onPlaceAiCall = { num, rName, obj ->
                                launchOutboundAiDialFromSelfCall(num, rName, obj)
                            },
                            onBlockPhoneNumber = { num ->
                                runCatching { addBlockedNumber(num) }
                            },
                            onMutated = { AiCallSessionManager.refreshSelfCallMessages(applicationContext) },
                        )
                    },
                    onAssignSelectedContacts = { groupName, selected ->
                        scope.launch {
                            JarvisQuickActionDispatcher.assignContactsToGroup(applicationContext, groupName, selected)
                            AiCallSessionManager.refreshSelfCallMessages(applicationContext)
                        }
                    },
                    onFeedbackVote = { messageId, vote ->
                        AiVaultStore.setChatMessageFeedback(applicationContext, messageId, vote)
                        AiCallSessionManager.refreshSelfCallMessages(applicationContext)
                    },
                    onTeachMessage = { showTrainingSheet = true },
                    onCopyMessage = { text ->
                        JarvisQuickActionDispatcher.copyToClipboard(applicationContext, text, "Copied response")
                    },
                )

                if (showTrainingSheet) {
                    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    RelayModalBottomSheet(
                        onDismissRequest = { showTrainingSheet = false },
                        sheetState = sheetState,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        JarvisTrainingStudioSheetContent(
                            rules = trainingRules,
                            aliases = contactAliases,
                            contacts = contacts,
                            onAddRule = { cat, instr, liveCalls ->
                                AiVaultStore.addTrainingRule(
                                    context = applicationContext,
                                    category = cat,
                                    instruction = instr,
                                    appliesToLiveCalls = liveCalls,
                                )
                            },
                            onToggleRule = { id, enabled ->
                                AiVaultStore.toggleTrainingRule(applicationContext, id, enabled)
                            },
                            onToggleRuleLiveCalls = { id, liveCalls ->
                                AiVaultStore.toggleTrainingRuleLiveCalls(applicationContext, id, liveCalls)
                            },
                            onDeleteRule = { id ->
                                AiVaultStore.deleteTrainingRule(applicationContext, id)
                            },
                            onUpsertAlias = { alias, cName, phone ->
                                AiVaultStore.upsertContactAlias(applicationContext, alias, cName, phone)
                            },
                            onDeleteAlias = { id ->
                                AiVaultStore.deleteContactAlias(applicationContext, id)
                            },
                            onTestPrompt = { testPrompt ->
                                showTrainingSheet = false
                                sendSelfCallPrompt(testPrompt)
                            },
                            onDismiss = { showTrainingSheet = false },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing && AiCallSessionManager.state.value.isSelfCall) {
            AiCallSessionManager.stopSelfCall(applicationContext)
        }
        super.onDestroy()
    }
}

private fun formatSelfCallDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
