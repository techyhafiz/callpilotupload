package com.callpilot.phone.ui.main

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiCommandAndSummaryClient
import com.callpilot.phone.ai.AiMemoryRule
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.MemoryScope
import com.callpilot.phone.ai.ScheduledAiCall
import com.callpilot.phone.ai.ScheduledAiCallReceiver
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.ScheduledCallStatus
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeStatus
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.ui.ai.AddMemoryRuleSheetContent
import com.callpilot.phone.ui.ai.AiMicWavTestBenchSheetContent
import com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent
import com.callpilot.phone.ui.ai.JarvisFullChatSheetContent
import com.callpilot.phone.ui.ai.ManualScheduleCallSheetContent
import com.callpilot.phone.ui.ai.PersonaStudioSheetContent
import com.callpilot.phone.ui.ai.PhonexaSetupWizardSheetContent
import com.callpilot.phone.ui.ai.ScheduledCallReviewSheetContent
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelaySettingsIconButton
import com.callpilot.phone.ui.components.RelayUnderDevelopmentBadge
import com.callpilot.phone.ui.components.RelayUnderDevelopmentDialog
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.fossify.commons.models.contacts.Contact

private val ASSISTANT_MODE_CHIPS = listOf(
    Triple(AssistantMode.BUSY, "Busy", Icons.Outlined.DoNotDisturbOn),
    Triple(AssistantMode.DRIVING, "Driving", Icons.Outlined.DirectionsCar),
    Triple(AssistantMode.SLEEPING, "Sleeping", Icons.Outlined.Bedtime),
    Triple(AssistantMode.EXAM, "Exam", Icons.Outlined.EditNote),
    Triple(AssistantMode.LECTURE, "Lecture", Icons.Outlined.School),
    Triple(AssistantMode.OFF, "Off", Icons.Outlined.PowerSettingsNew),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    uiState: DialerMainUiState,
    onOpenSettings: () -> Unit,
    onSelectMode: (AssistantMode) -> Unit,
    modifier: Modifier = Modifier,
    showBottomHeroDock: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    onOpenKeypad: () -> Unit = {},
    onToggleBlockUnknown: (Boolean) -> Unit = {},
    onToggleBlockHidden: (Boolean) -> Unit = {},
    voiceCommandTriggerFlow: StateFlow<Long>? = null,
    onRequestMicPermissionForCommand: () -> Unit = {},
    onTriggerScheduledCallNow: (Long) -> Unit = {},
    onRequestDefaultDialer: () -> Unit = {},
    onRequestPermissions: () -> Unit = {},
    showWizardTriggerFlow: StateFlow<Long>? = null,
    openFullChatTriggerFlow: StateFlow<Long>? = null,
    openBridgeSetupTriggerFlow: StateFlow<Long>? = null,
    onConsumeVoiceCommandTrigger: () -> Unit = {},
    onConsumeWizardTrigger: () -> Unit = {},
    onConsumeFullChatTrigger: () -> Unit = {},
    onConsumeBridgeSetupTrigger: () -> Unit = {},
    onOpenContactsTab: () -> Unit = {},
    onPlaceAiCall: (number: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    onPlaceDirectCall: (number: String, name: String) -> Unit = { _, _ -> },
    onBlockPhoneNumber: (number: String) -> Unit = {},
    onUnblockPhoneNumber: (number: String) -> Unit = {},
    onStartSelfCall: () -> Unit = {},
    onStartMicTest: (withVoiceReply: Boolean) -> Unit = {},
    onPickWavForTest: (withVoiceReply: Boolean) -> Unit = {},
    onSelectModeWithTimer: ((mode: AssistantMode, durationMinutes: Int?, revertTo: AssistantMode) -> Unit)? = null,
    onClearModeTimer: (() -> Unit)? = null,
    onScheduleFutureMode: ((mode: AssistantMode, startsAtMs: Long, durationMinutes: Int?, revertTo: AssistantMode) -> Unit)? = null,
    onCancelScheduledMode: ((Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
    val modeSchedState by com.callpilot.phone.ai.ModeScheduleManager.state.collectAsStateWithLifecycle()
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
    val bridgeState by com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val savedNotes by AiSettingsStore.notes.collectAsStateWithLifecycle()
    val scheduledCalls by AiVaultStore.scheduledCalls.collectAsStateWithLifecycle()
    val memories by AiVaultStore.memories.collectAsStateWithLifecycle()
    val chatMessages by AiVaultStore.chatMessages.collectAsStateWithLifecycle()
    val personas by AiVaultStore.personas.collectAsStateWithLifecycle()
    val activePersonaId by AiVaultStore.activePersonaId.collectAsStateWithLifecycle()
    val callerGroups by AiVaultStore.callerGroups.collectAsStateWithLifecycle()
    val callRecords by AiVaultStore.callRecords.collectAsStateWithLifecycle()
    val trainingRules by AiVaultStore.trainingRules.collectAsStateWithLifecycle()
    val contactAliases by AiVaultStore.contactAliases.collectAsStateWithLifecycle()
    val encryptedWithKeystore by AiVaultStore.encryptedWithKeystore.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        AiSettingsStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
        com.callpilot.phone.ai.ModeScheduleManager.resolveAndSyncCurrentMode(context, scheduleAlarms = false)
        com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.refreshStatus(context)
    }

    var showModeScheduleSheet by remember { mutableStateOf(false) }
    var modeScheduleSeed by remember { mutableStateOf(AssistantMode.BUSY) }
    var showAskAiSheet by remember { mutableStateOf(false) }
    var showTestBenchSheet by remember { mutableStateOf(false) }
    var showAiSetupSheet by remember { mutableStateOf(false) }
    var showSetupWizardSheet by remember { mutableStateOf(false) }
    var showAddMemorySheet by remember { mutableStateOf(false) }
    var showScheduleCallSheet by remember { mutableStateOf(false) }
    var showFullJarvisChat by remember { mutableStateOf(false) }
    var showTrainingStudioSheet by remember { mutableStateOf(false) }
    var teachingFeedbackMessage by remember { mutableStateOf<com.callpilot.phone.ai.JarvisChatMessage?>(null) }
    var showSchedulesSheet by remember { mutableStateOf(false) }
    var showMemorySheet by remember { mutableStateOf(false) }
    var showPersonasSheet by remember { mutableStateOf(false) }
    var showGroupsQuickSheet by remember { mutableStateOf(false) }
    var reviewingSchedule by remember { mutableStateOf<ScheduledAiCall?>(null) }

    val wizardTriggerTick by (showWizardTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(wizardTriggerTick) {
        if (wizardTriggerTick > 0L) {
            showSetupWizardSheet = true
            onConsumeWizardTrigger()
        }
    }

    val fullChatTriggerTick by (openFullChatTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(fullChatTriggerTick) {
        if (fullChatTriggerTick > 0L) {
            showAiSetupSheet = false
            showFullJarvisChat = true
            onConsumeFullChatTrigger()
        }
    }

    val bridgeSetupTriggerTick by (openBridgeSetupTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(bridgeSetupTriggerTick) {
        if (bridgeSetupTriggerTick > 0L) {
            showFullJarvisChat = false
            showSetupWizardSheet = false
            showAiSetupSheet = true
            onConsumeBridgeSetupTrigger()
        }
    }

    var commandInput by remember { mutableStateOf("") }
    var isCommandBusy by remember { mutableStateOf(false) }
    var isListeningForCommand by remember { mutableStateOf(false) }
    var voiceRepliesEnabled by remember { mutableStateOf(false) }
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    val speechRecognizerHolder = remember { arrayOfNulls<SpeechRecognizer>(1) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { speechRecognizerHolder[0]?.destroy() }
            speechRecognizerHolder[0] = null
            com.callpilot.phone.ai.GeminiTtsPreviewClient.stop()
        }
    }

    fun copyJarvisText(value: String) {
        if (value.isBlank()) return
        runCatching {
            val cb = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cb?.setPrimaryClip(android.content.ClipData.newPlainText("CallPilot Jarvis", value))
            android.widget.Toast.makeText(context, "Copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun speakJarvisReplyIfEnabled(text: String) {
        if (!voiceRepliesEnabled || text.isBlank()) return
        val cleanSpeak = text.lines().firstOrNull { it.isNotBlank() }?.take(220) ?: return
        com.callpilot.phone.ai.GeminiTtsPreviewClient.speakPreview(
            context = context,
            text = cleanSpeak,
            voiceName = AiVaultStore.effectiveVoiceName(context),
        )
    }

    fun submitJarvisCommand(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || isCommandBusy) return
        commandInput = ""
        voiceNotice = null
        isCommandBusy = true
        scope.launch {
            val res = AiCommandAndSummaryClient.sendJarvisChatMessage(
                context = context,
                userInput = trimmed,
                contacts = uiState.contacts,
                recentCalls = uiState.recentCalls,
                onModeChange = onSelectMode,
            )
            isCommandBusy = false
            speakJarvisReplyIfEnabled(res.reply)
        }
    }

    fun handleJarvisQuickAction(action: com.callpilot.phone.ai.JarvisQuickAction) {
        com.callpilot.phone.ui.ai.JarvisQuickActionDispatcher.dispatch(
            context = context,
            action = action,
            onSendPrompt = ::submitJarvisCommand,
            onOpenWizard = {
                showFullJarvisChat = false
                showSetupWizardSheet = true
            },
            onOpenTraining = {
                showTrainingStudioSheet = true
            },
            onSelectMode = onSelectMode,
            onTriggerScheduledCallNow = onTriggerScheduledCallNow,
            onPlaceDirectCall = onPlaceDirectCall,
            onPlaceAiCall = onPlaceAiCall,
            onBlockPhoneNumber = onBlockPhoneNumber,
            onUnblockPhoneNumber = onUnblockPhoneNumber,
        )
    }

    fun handleAssignSelectedContacts(
        groupName: String,
        selected: List<com.callpilot.phone.ai.ListedContactCandidate>,
    ) {
        if (selected.isEmpty()) return
        scope.launch {
            val synced = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                AiVaultStore.addMembersToGroup(
                    context = context,
                    groupName = groupName,
                    members = selected.map { it.name to it.phoneNumber },
                )
                com.callpilot.phone.helpers.ContactCategoryHelper.assignContactsToGroup(
                    context = context,
                    contactIds = selected.mapNotNull { c -> c.contactId.takeIf { it > 0L } },
                    groupTitle = groupName,
                )
            }
            val syncTag = if (synced > 0) " (Contacts synced)" else ""
            AiVaultStore.appendChatMessage(
                context = context,
                isUser = false,
                text = "Consider it handled, Sir. Added ${selected.size} contact${if (selected.size == 1) "" else "s"} to $groupName.",
                actionBadges = listOf("Added ${selected.size} -> $groupName$syncTag"),
            )
        }
    }

    fun startSpeechRecognition() {
        runCatching {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                voiceNotice = "Voice recognition unavailable — type below"
                return
            }
            speechRecognizerHolder[0]?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizerHolder[0] = recognizer
            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListeningForCommand = true
                        voiceNotice = "Listening..."
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        isListeningForCommand = false
                    }

                    override fun onError(error: Int) {
                        isListeningForCommand = false
                        voiceNotice = "Didn't catch that — tap mic or type"
                    }

                    override fun onResults(results: Bundle?) {
                        isListeningForCommand = false
                        voiceNotice = null
                        val spoken = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (spoken.isNotBlank()) {
                            submitJarvisCommand(spoken)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            commandInput = partial
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                },
            )
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }.onFailure {
            isListeningForCommand = false
            voiceNotice = "Voice error — type your message"
        }
    }

    fun toggleMicCapture() {
        if (isListeningForCommand) {
            runCatching { speechRecognizerHolder[0]?.stopListening() }
            isListeningForCommand = false
            voiceNotice = null
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startSpeechRecognition() else onRequestMicPermissionForCommand()
        }
    }

    val voiceTriggerTick by (voiceCommandTriggerFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableLongStateOf(0L) })
    LaunchedEffect(voiceTriggerTick) {
        if (voiceTriggerTick > 0L) {
            startSpeechRecognition()
            onConsumeVoiceCommandTrigger()
        }
    }

    val activePersona = personas.firstOrNull { it.id == activePersonaId } ?: AiVaultStore.DEFAULT_JARVIS_PERSONA
    val pendingSchedulesCount = scheduledCalls.count {
        it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED
    }
    val attentionCount = callRecords.count { (it.needsAttention || it.callbackRequested) && !it.attentionDismissed } +
        savedNotes.count {
            !it.dismissed && (
                it.callbackRequested ||
                    it.urgency.equals("high", ignoreCase = true) ||
                    it.kind.equals("reminder", ignoreCase = true)
                )
        }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            // Calm Header: Active Persona pill + Call Bridge health badge on left, Settings gear on right
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .relayTopBarInsets()
                        .padding(horizontal = RelayDimens.pageMargin)
                        .padding(top = 12.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.callpilot_logo),
                            contentDescription = "CallPilot",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .width(34.dp)
                                .height(19.dp),
                        )
                        Surface(
                            onClick = { showPersonasSheet = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = activePersona.name,
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "Switch persona",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        val bridgeHealth = bridgeState.health
                        val (bridgeDotColor, bridgeContainer, bridgeTextColor, bridgeLabel) = when {
                            bridgeState.status == BridgeStatus.STARTING_BRIDGE -> listOf(
                                MaterialTheme.colorScheme.tertiary,
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                                MaterialTheme.colorScheme.onTertiaryContainer,
                                "Starting...",
                            )
                            bridgeHealth == BridgeHealth.BROKEN -> listOf(
                                MaterialTheme.colorScheme.error,
                                MaterialTheme.colorScheme.errorContainer,
                                MaterialTheme.colorScheme.onErrorContainer,
                                "Bridge Broken",
                            )
                            bridgeHealth == BridgeHealth.ON -> listOf(
                                RelayTheme.colors.success,
                                RelayTheme.colors.successContainer,
                                RelayTheme.colors.onSuccessContainer,
                                "Bridge ON",
                            )
                            else -> listOf(
                                MaterialTheme.colorScheme.tertiary,
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                                MaterialTheme.colorScheme.onTertiaryContainer,
                                "Bridge OFF",
                            )
                        }
                        Surface(
                            onClick = { showAiSetupSheet = true },
                            shape = CircleShape,
                            color = bridgeContainer as Color,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(bridgeDotColor as Color),
                                )
                                Text(
                                    text = bridgeLabel as String,
                                    style = RelayTextTokens.labelSm,
                                    color = bridgeTextColor as Color,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    RelaySettingsIconButton(onClick = onOpenSettings)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                contentPadding = PaddingValues(
                    start = RelayDimens.pageMargin,
                    end = RelayDimens.pageMargin,
                    top = 6.dp,
                    bottom = if (showBottomHeroDock) 12.dp else 104.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Zone 1: Larger Mode Capsules (2-column grid, zero horizontal scroll)
                if (uiState.showJarvisModeBar) {
                    item(key = "modes_card") {
                        val modePolicy = AiSettingsStore.policyForMode(
                            uiState.assistantMode,
                            aiSettings.ownerName,
                        )
                        val modeSubtitles = remember {
                            mapOf(
                                AssistantMode.BUSY to "Screen calls",
                                AssistantMode.DRIVING to "Urgent alerts",
                                AssistantMode.SLEEPING to "Quiet guard",
                                AssistantMode.EXAM to "Strict DND",
                                AssistantMode.LECTURE to "Mute rings",
                                AssistantMode.OFF to "AI paused",
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            shadowElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val nowModeMs = System.currentTimeMillis()
                                val effectiveExpiresAtMs = maxOf(uiState.activeModeExpiresAtMs, modeSchedState.activeExpiresAtMs)
                                val effectiveRevertTo = if (uiState.activeModeExpiresAtMs > 0L) uiState.activeModeRevertTo else modeSchedState.activeRevertTo
                                val upcomingModeSchedules = (uiState.scheduledModes + modeSchedState.scheduledModes).distinctBy { it.id }
                                val timerActive = uiState.assistantMode != AssistantMode.OFF && effectiveExpiresAtMs > nowModeMs

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Mode",
                                            style = RelayTextTokens.titleMd,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Surface(
                                            onClick = {
                                                modeScheduleSeed = if (uiState.assistantMode == AssistantMode.OFF) {
                                                    AssistantMode.BUSY
                                                } else {
                                                    uiState.assistantMode
                                                }
                                                showModeScheduleSheet = true
                                            },
                                            shape = CircleShape,
                                            color = RelayTheme.colors.surfaceContainerLow,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                        ) {
                                            Text(
                                                text = if (upcomingModeSchedules.isNotEmpty()) {
                                                    "Schedule (${upcomingModeSchedules.size})"
                                                } else {
                                                    "Schedule"
                                                },
                                                style = RelayTextTokens.labelSm,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            modeScheduleSeed = if (uiState.assistantMode == AssistantMode.OFF) {
                                                AssistantMode.BUSY
                                            } else {
                                                uiState.assistantMode
                                            }
                                            showModeScheduleSheet = true
                                        },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = when {
                                                uiState.assistantMode == AssistantMode.OFF -> "Off"
                                                timerActive -> "${uiState.assistantMode.label} • ${com.callpilot.phone.ai.ModeScheduleManager.formatRemainingShort(effectiveExpiresAtMs, nowModeMs)}"
                                                else -> "${uiState.assistantMode.label} • Until off"
                                            },
                                            style = RelayTextTokens.labelSm,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .selectableGroup(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ASSISTANT_MODE_CHIPS.chunked(2).forEach { pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            pair.forEach { (mode, label, icon) ->
                                                val selected = uiState.assistantMode == mode
                                                Surface(
                                                    shape = RoundedCornerShape(16.dp),
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        RelayTheme.colors.surfaceContainerLow
                                                    },
                                                    border = if (selected) {
                                                        null
                                                    } else {
                                                        BorderStroke(
                                                            1.dp,
                                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                                        )
                                                    },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .selectable(
                                                            selected = selected,
                                                            role = Role.RadioButton,
                                                            onClick = { onSelectMode(mode) },
                                                        ),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = icon,
                                                            contentDescription = null,
                                                            tint = if (selected) {
                                                                MaterialTheme.colorScheme.onPrimary
                                                            } else {
                                                                MaterialTheme.colorScheme.primary
                                                            },
                                                            modifier = Modifier.size(19.dp),
                                                        )
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = label,
                                                                style = RelayTextTokens.labelLg,
                                                                color = if (selected) {
                                                                    MaterialTheme.colorScheme.onPrimary
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurface
                                                                },
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                text = modeSubtitles[mode].orEmpty(),
                                                                style = RelayTextTokens.labelSm,
                                                                color = if (selected) {
                                                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                                },
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Non-blocking single-row 1-tap Duration Bar ("Until off" or timed auto-revert)
                                if (uiState.assistantMode != AssistantMode.OFF) {
                                    val approxRemainingMins = if (timerActive) {
                                        ((effectiveExpiresAtMs - nowModeMs + 30_000L) / 60_000L).toInt()
                                    } else {
                                        0
                                    }
                                    val quickDurations = remember {
                                        listOf(
                                            Triple("Until off", null, 1.38f),
                                            Triple("30m", 30, 0.92f),
                                            Triple("1h", 60, 0.85f),
                                            Triple("2h", 120, 0.85f),
                                            Triple("Custom", -1, 1.15f),
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = if (timerActive) {
                                                    "For how long? • Ends ${com.callpilot.phone.ai.ModeScheduleManager.formatClockIst(effectiveExpiresAtMs, nowModeMs)} -> ${effectiveRevertTo.label}"
                                                } else {
                                                    "For how long?"
                                                },
                                                style = RelayTextTokens.labelSm,
                                                color = if (timerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (timerActive) {
                                                Text(
                                                    text = "Clear timer",
                                                    style = RelayTextTokens.labelSm,
                                                    color = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier
                                                        .clickable {
                                                            onClearModeTimer?.invoke()
                                                                ?: com.callpilot.phone.ai.ModeScheduleManager.clearActiveTimer(context)
                                                        }
                                                        .padding(start = 8.dp),
                                                )
                                            }
                                        }
                                        RelayAdaptiveButtonRow(
                                            horizontalSpacing = 5.dp,
                                            verticalSpacing = 6.dp,
                                            equalizeWhenSingleRow = false,
                                        ) {
                                            quickDurations.forEach { (dLabel, dMins, _) ->
                                                val isCustom = dMins == -1
                                                val picked = when {
                                                    dMins == null -> !timerActive
                                                    isCustom -> timerActive && approxRemainingMins !in listOf(29, 30, 31, 59, 60, 61, 119, 120, 121)
                                                    else -> timerActive && kotlin.math.abs(approxRemainingMins - dMins) <= 2
                                                }
                                                Surface(
                                                    onClick = {
                                                        when {
                                                            dMins == null -> {
                                                                onClearModeTimer?.invoke()
                                                                    ?: com.callpilot.phone.ai.ModeScheduleManager.clearActiveTimer(context)
                                                            }
                                                            isCustom -> {
                                                                modeScheduleSeed = uiState.assistantMode
                                                                showModeScheduleSheet = true
                                                            }
                                                            else -> {
                                                                onSelectModeWithTimer?.invoke(
                                                                    uiState.assistantMode,
                                                                    dMins,
                                                                    effectiveRevertTo,
                                                                ) ?: com.callpilot.phone.ai.ModeScheduleManager.activateMode(
                                                                    context = context,
                                                                    mode = uiState.assistantMode,
                                                                    durationMinutes = dMins,
                                                                    revertTo = effectiveRevertTo,
                                                                )
                                                            }
                                                        }
                                                    },
                                                    shape = CircleShape,
                                                    color = if (picked) {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    } else {
                                                        RelayTheme.colors.surfaceContainerLow
                                                    },
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (picked) {
                                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                        } else {
                                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                        },
                                                    ),
                                                    modifier = Modifier.defaultMinSize(minHeight = 32.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            text = dLabel,
                                                            style = RelayTextTokens.labelSm,
                                                            color = if (picked) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurface
                                                            },
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = if (modePolicy.autoAnswerAfter3s) {
                                        "${modePolicy.shortSummary} Auto-answers after 3s."
                                    } else {
                                        modePolicy.shortSummary
                                    },
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Zone 2: Spacious 2-Column Action Capsules (zero horizontal scroll)
                item(key = "quick_pills_strip") {
                    val capsules = listOf(
                        Triple(
                            Icons.Outlined.AutoAwesome,
                            "Ask AI to call" to "Direct AI call",
                            true,
                        ) to { showAskAiSheet = true },
                        Triple(
                            Icons.Outlined.Psychology,
                            "Train Jarvis" to "${trainingRules.size} rule${if (trainingRules.size == 1) "" else "s"} • Aliases",
                            true,
                        ) to { showTrainingStudioSheet = true },
                        Triple(
                            Icons.Outlined.RecordVoiceOver,
                            "Personas (${personas.size})" to AiVaultStore.effectiveVoiceName(context, activePersona),
                            false,
                        ) to { showPersonasSheet = true },
                        Triple(
                            Icons.Outlined.GroupAdd,
                            "Groups (${callerGroups.size})" to "Rules & VIPs",
                            false,
                        ) to { showGroupsQuickSheet = true },
                        Triple(
                            Icons.Outlined.AutoAwesome,
                            "Memory (${memories.size})" to "Encrypted facts",
                            false,
                        ) to { showMemorySheet = true },
                        Triple(
                            Icons.Outlined.Schedule,
                            "Schedules ($pendingSchedulesCount)" to "Planned AI calls",
                            false,
                        ) to { showSchedulesSheet = true },
                    )
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val capsuleCols = if (maxWidth < 310.dp) 1 else 2
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            capsules.chunked(capsuleCols).forEach { rowCapsules ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowCapsules.forEach { (meta, onClickAction) ->
                                        val (icon, labels, filled) = meta
                                        val (titleText, subText) = labels
                                        Surface(
                                            onClick = onClickAction,
                                            shape = RoundedCornerShape(18.dp),
                                            color = if (filled) {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            } else {
                                                RelayTheme.colors.surfaceContainerLowest
                                            },
                                            border = BorderStroke(
                                                1.dp,
                                                if (filled) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                                },
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 56.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = if (filled) {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                    } else {
                                                        RelayTheme.colors.surfaceContainerLow
                                                    },
                                                    modifier = Modifier.size(34.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = icon,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = titleText,
                                                        style = RelayTextTokens.labelLg,
                                                        color = if (filled) {
                                                            MaterialTheme.colorScheme.onSecondaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        },
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = subText,
                                                        style = RelayTextTokens.labelSm,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (capsuleCols == 2 && rowCapsules.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (showBottomHeroDock) {
                val effectiveExpiresAtMsForDock = maxOf(
                    uiState.activeModeExpiresAtMs,
                    modeSchedState.activeExpiresAtMs,
                )
                JarvisFloatingDock(
                    assistantName = aiSettings.assistantName,
                    activeMode = uiState.assistantMode,
                    isOnJarvisTab = true,
                    voiceName = AiVaultStore.effectiveVoiceName(context, activePersona),
                    attentionCount = attentionCount,
                    pendingSchedulesCount = pendingSchedulesCount,
                    isCallActive = aiState.isSelfCall,
                    activeExpiresAtMs = effectiveExpiresAtMsForDock,
                    onSelfCallClick = onStartSelfCall,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showSchedulesSheet) {
        val pendingSchedules = scheduledCalls
            .filter { it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.FAILED }
            .sortedBy { it.scheduledAtMs }
        val exactAllowed = ScheduledAiCallScheduler.canScheduleExactAlarms(context)
        RelayModalBottomSheet(
            onDismissRequest = { showSchedulesSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Scheduled AI Calls (${pendingSchedules.size})",
                        style = RelayTextTokens.titleLg,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        onClick = {
                            showSchedulesSheet = false
                            showScheduleCallSheet = true
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = "+ Schedule",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                if (!exactAllowed && pendingSchedules.isNotEmpty()) {
                    Surface(
                        onClick = { ScheduledAiCallScheduler.openExactAlarmSettings(context) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Tap to allow exact alarms so scheduled calls trigger at the exact minute.",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                if (pendingSchedules.isEmpty()) {
                    Text(
                        text = "No pending scheduled AI calls. Ask Jarvis in chat or tap + Schedule above.",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    pendingSchedules.forEach { sched ->
                        Surface(
                            onClick = {
                                showSchedulesSheet = false
                                reviewingSchedule = sched
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (sched.status == ScheduledCallStatus.FAILED) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                RelayTheme.colors.surfaceContainerLow
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${sched.recipientName} • ${ScheduledAiCallScheduler.formatScheduleTimeIst(sched.scheduledAtMs)}",
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = sched.objective,
                                        style = RelayTextTokens.bodySm,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "Review",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMemorySheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showMemorySheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Persistent Memory (${memories.size})",
                            style = RelayTextTokens.titleLg,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (encryptedWithKeystore) {
                                "AES-256 Encrypted • Caller-verified privacy"
                            } else {
                                "Caller-verified privacy vault"
                            },
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        onClick = {
                            showMemorySheet = false
                            showAddMemorySheet = true
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = "+ Add rule",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                if (memories.isEmpty()) {
                    Text(
                        text = "Contact-specific rules (\"If Ayush calls in evening...\") stay isolated to verified saved contacts and never leak to strangers.",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val nowMemHeader = System.currentTimeMillis()
                    val expiredRules = memories.filter { it.expiresAtMs != null && it.expiresAtMs <= nowMemHeader }
                    if (expiredRules.isNotEmpty()) {
                        Surface(
                            onClick = {
                                expiredRules.forEach { expired ->
                                    AiVaultStore.deleteMemory(context, expired.id)
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "Clear ${expiredRules.size} expired rule${if (expiredRules.size == 1) "" else "s"}",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    memories.forEach { rule ->
                        val scopeBadge = when (rule.scope) {
                            MemoryScope.CONTACT_SPECIFIC -> "Contact: ${rule.targetContactName ?: "Verified"}"
                            MemoryScope.GENERAL_CALLERS -> "All callers"
                            MemoryScope.OWNER_PRIVATE -> "Private (Self only)"
                        }
                        val nowMem = System.currentTimeMillis()
                        val isExpired = rule.expiresAtMs != null && rule.expiresAtMs <= nowMem
                        val expText = when {
                            rule.expiresAtMs == null -> ""
                            isExpired -> " • Expired"
                            else -> " • Until ${com.callpilot.phone.ai.ModeScheduleManager.formatClockIst(rule.expiresAtMs, nowMem)}"
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (isExpired) 0.65f else 1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "$scopeBadge • ${rule.timeWindow.shortLabel}$expText",
                                        style = RelayTextTokens.labelSm,
                                        color = if (isExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = rule.instruction,
                                        style = RelayTextTokens.bodySm,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { checked ->
                                        AiVaultStore.toggleMemoryEnabled(context, rule.id, checked)
                                    },
                                )
                                IconButton(
                                    onClick = { AiVaultStore.deleteMemory(context, rule.id) },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete memory rule",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPersonasSheet) {
        val studioSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showPersonasSheet = false },
            sheetState = studioSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PersonaStudioSheetContent(
                settings = aiSettings,
                personas = personas,
                activePersonaId = activePersonaId,
                onSwitchPersona = { pid -> AiVaultStore.switchActivePersona(context, pid) },
                onTryLiveSelfCall = {
                    showPersonasSheet = false
                    onStartSelfCall()
                },
                onDismiss = { showPersonasSheet = false },
            )
        }
    }

    if (showGroupsQuickSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showGroupsQuickSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Caller Groups (${callerGroups.size})",
                        style = RelayTextTokens.titleLg,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        onClick = {
                            showGroupsQuickSheet = false
                            showSetupWizardSheet = true
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "Import",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                if (callerGroups.isEmpty()) {
                    Text(
                        text = "No caller groups configured yet. Open Contacts to organize Family, College, Faculties & Friends, or tap Import.",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    callerGroups.forEach { grp ->
                        val ringTag = if (grp.modePolicies.values.any { it == com.callpilot.phone.ai.GroupCallAction.RING_DIRECTLY }) " • Ring" else ""
                        Surface(
                            onClick = {
                                showGroupsQuickSheet = false
                                onOpenContactsTab()
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "${grp.name} (${grp.memberNames.size}) • ${grp.defaultLanguage.label}$ringTag",
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (grp.tonePrompt.isNotBlank()) {
                                    Text(
                                        text = grp.tonePrompt,
                                        style = RelayTextTokens.bodySm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        showGroupsQuickSheet = false
                        onOpenContactsTab()
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Open Contacts & Groups", style = RelayTextTokens.labelLg)
                }
            }
        }
    }

    if (showAskAiSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAskAiSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AskAiToCallSheetContent(
                recipientName = "Select or type number",
                recipientNumber = "",
                recipientPhoto = null,
                allowEditingNumber = true,
                contacts = uiState.contacts,
                onPlaceAiCall = { targetNumber, name, objective ->
                    showAskAiSheet = false
                    onPlaceAiCall(targetNumber, name, objective)
                },
                onDismiss = { showAskAiSheet = false },
            )
        }
    }

    if (showTestBenchSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showTestBenchSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiMicWavTestBenchSheetContent(
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                onToggleIndicHindi = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                onStartMicTest = onStartMicTest,
                onPickWavFile = onPickWavForTest,
                onStopTest = { AiCallSessionManager.stopTestBench(context) },
                onOpenSetup = {
                    showTestBenchSheet = false
                    showAiSetupSheet = true
                },
                onDismiss = { showTestBenchSheet = false },
            )
        }
    }

    if (showAiSetupSheet) {
        val aiSetupSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showAiSetupSheet = false },
            sheetState = aiSetupSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AiSetupAndPersonaSheetContent(
                settings = aiSettings,
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                onToggleIndicHindi = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                onDownloadIndic = { IndicConformerManager.startDownload(context) },
                onCancelIndicDownload = { IndicConformerManager.cancelDownload(context) },
                onDeleteIndic = { IndicConformerManager.deleteModel(context) },
                onSaveKeys = { gemKey, groqKey -> AiSettingsStore.updateApiKeys(context, gemKey, groqKey) },
                onSavePersona = { name, owner, voice, inst ->
                    AiSettingsStore.updatePersona(context, name, owner, voice, inst)
                    AiVaultStore.updateActivePersonaVoice(context, voice)
                },
                onDismiss = { showAiSetupSheet = false },
            )
        }
    }

    if (showAddMemorySheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAddMemorySheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AddMemoryRuleSheetContent(
                contacts = uiState.contacts,
                onSave = { instruction, scopeArg, contactName, contactNumber, timeWindow, expiresAtMs ->
                    AiVaultStore.addMemory(
                        context = context,
                        instruction = instruction,
                        scope = scopeArg,
                        targetContactName = contactName,
                        targetPhoneNumber = contactNumber,
                        timeWindow = timeWindow,
                        expiresAtMs = expiresAtMs,
                    )
                    AiVaultStore.appendChatMessage(
                        context = context,
                        isUser = false,
                        text = "Noted, Sir. I have saved that caller rule to my encrypted memory.",
                        actionBadges = listOf("Saved memory • ${contactName ?: scopeArg.label} (${timeWindow.shortLabel})"),
                    )
                    showAddMemorySheet = false
                },
                onDismiss = { showAddMemorySheet = false },
            )
        }
    }

    if (showScheduleCallSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showScheduleCallSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ManualScheduleCallSheetContent(
                contacts = uiState.contacts,
                onSchedule = { recipientName, phoneNumber, objective, scheduledAtMs ->
                    val created = AiVaultStore.addScheduledCall(
                        context = context,
                        recipientName = recipientName,
                        phoneNumber = phoneNumber,
                        objective = objective,
                        scheduledAtMs = scheduledAtMs,
                        preset = uiState.assistantMode.takeIf { it != AssistantMode.OFF } ?: AssistantMode.BUSY,
                    )
                    ScheduledAiCallScheduler.schedule(context, created)
                    AiVaultStore.appendChatMessage(
                        context = context,
                        isUser = false,
                        text = "Right away, Sir. I've scheduled an AI call to ${created.recipientName} for ${ScheduledAiCallScheduler.formatScheduleTimeIst(created.scheduledAtMs)}.",
                        actionBadges = listOf("Scheduled • ${created.recipientName} (${ScheduledAiCallScheduler.formatScheduleTimeIst(created.scheduledAtMs)})"),
                    )
                    showScheduleCallSheet = false
                },
                onDismiss = { showScheduleCallSheet = false },
            )
        }
    }

    if (showFullJarvisChat) {
        val chatSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showFullJarvisChat = false },
            sheetState = chatSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            JarvisFullChatSheetContent(
                assistantName = aiSettings.assistantName,
                ownerName = aiSettings.ownerName,
                activeMode = uiState.assistantMode,
                messages = chatMessages,
                inputText = commandInput,
                isBusy = isCommandBusy,
                isListening = isListeningForCommand,
                voiceNotice = voiceNotice,
                onInputChange = { commandInput = it },
                onSend = { text -> submitJarvisCommand(text) },
                onMicClick = { toggleMicCapture() },
                onClearChat = { AiVaultStore.clearChatMessages(context) },
                onDismiss = { showFullJarvisChat = false },
                addressOwnerAs = activePersona.addressOwnerAs,
                personas = personas,
                activePersonaId = activePersonaId,
                callerGroups = callerGroups,
                pendingSchedulesCount = pendingSchedulesCount,
                attentionCount = attentionCount,
                memoriesCount = memories.size,
                voiceRepliesEnabled = voiceRepliesEnabled,
                onToggleVoiceReplies = {
                    voiceRepliesEnabled = !voiceRepliesEnabled
                    if (!voiceRepliesEnabled) {
                        com.callpilot.phone.ai.GeminiTtsPreviewClient.stop()
                    }
                },
                onSwitchPersona = { pid -> AiVaultStore.switchActivePersona(context, pid) },
                onQuickAction = { qa -> handleJarvisQuickAction(qa) },
                onAssignSelectedContacts = { gName, picks -> handleAssignSelectedContacts(gName, picks) },
                trainingRulesCount = trainingRules.size,
                aliasesCount = contactAliases.size,
                onOpenTraining = { showTrainingStudioSheet = true },
                onFeedbackVote = { msgId, vote ->
                    AiVaultStore.setChatMessageFeedback(context, msgId, vote)
                },
                onTeachMessage = { msg -> teachingFeedbackMessage = msg },
                onCopyMessage = { text -> copyJarvisText(text) },
            )
        }
    }

    if (showTrainingStudioSheet) {
        val trainingSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showTrainingStudioSheet = false },
            sheetState = trainingSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            com.callpilot.phone.ui.ai.JarvisTrainingStudioSheetContent(
                rules = trainingRules,
                aliases = contactAliases,
                contacts = uiState.contacts,
                onAddRule = { cat, instr, live ->
                    AiVaultStore.addTrainingRule(
                        context = context,
                        category = cat,
                        instruction = instr,
                        appliesToLiveCalls = live,
                    )
                },
                onToggleRule = { id, enabled -> AiVaultStore.toggleTrainingRule(context, id, enabled) },
                onToggleRuleLiveCalls = { id, live -> AiVaultStore.toggleTrainingRuleLiveCalls(context, id, live) },
                onDeleteRule = { id -> AiVaultStore.deleteTrainingRule(context, id) },
                onUpsertAlias = { alias, cName, num ->
                    AiVaultStore.upsertContactAlias(
                        context = context,
                        alias = alias,
                        contactName = cName,
                        phoneNumber = num,
                    )
                },
                onDeleteAlias = { id -> AiVaultStore.deleteContactAlias(context, id) },
                onTestPrompt = { promptText -> submitJarvisCommand(promptText) },
                onDismiss = { showTrainingStudioSheet = false },
            )
        }
    }

    if (showModeScheduleSheet) {
        val modeSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showModeScheduleSheet = false },
            sheetState = modeSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ModeScheduleSheetContent(
                initialMode = modeScheduleSeed,
                activeRevertTo = modeSchedState.activeRevertTo,
                scheduledModes = (uiState.scheduledModes + modeSchedState.scheduledModes).distinctBy { it.id },
                onActivateNow = { m, mins, revertTo ->
                    val currentSetter = onSelectModeWithTimer
                    if (currentSetter != null) {
                        currentSetter(m, mins, revertTo)
                    } else {
                        com.callpilot.phone.ai.ModeScheduleManager.activateMode(
                            context = context,
                            mode = m,
                            durationMinutes = mins,
                            revertTo = revertTo,
                        )
                        onSelectMode(m)
                    }
                },
                onScheduleLater = { m, startsAtMs, mins, revertTo ->
                    val schedSetter = onScheduleFutureMode
                    if (schedSetter != null) {
                        schedSetter(m, startsAtMs, mins, revertTo)
                    } else {
                        com.callpilot.phone.ai.ModeScheduleManager.scheduleFutureMode(
                            context = context,
                            mode = m,
                            startsAtMs = startsAtMs,
                            durationMinutes = mins,
                            revertTo = revertTo,
                        )
                    }
                },
                onCancelScheduled = { schedId ->
                    onCancelScheduledMode?.invoke(schedId)
                        ?: com.callpilot.phone.ai.ModeScheduleManager.cancelScheduledMode(context, schedId)
                },
                onDismiss = { showModeScheduleSheet = false },
            )
        }
    }

    teachingFeedbackMessage?.let { targetMsg ->
        com.callpilot.phone.ui.ai.JarvisTeachFeedbackDialog(
            message = targetMsg,
            onDismiss = { teachingFeedbackMessage = null },
            onSaveCorrection = { correction, applyLive ->
                val created = AiVaultStore.setChatMessageFeedback(
                    context = context,
                    messageId = targetMsg.id,
                    vote = com.callpilot.phone.ai.FeedbackVote.DOWN,
                    correctionNote = correction,
                )
                if (applyLive && created != null) {
                    AiVaultStore.toggleTrainingRuleLiveCalls(context, created.id, true)
                }
                teachingFeedbackMessage = null
                android.widget.Toast.makeText(context, "Saved training correction", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showSetupWizardSheet) {
        val wizardSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = {
                AiVaultStore.markSetupWizardCompleted(context, true)
                showSetupWizardSheet = false
            },
            sheetState = wizardSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PhonexaSetupWizardSheetContent(
                settings = aiSettings,
                bridgeState = bridgeState,
                contacts = uiState.contacts,
                onRequestDefaultDialer = onRequestDefaultDialer,
                onRequestPermissions = onRequestPermissions,
                onOpenExactAlarmSettings = { ScheduledAiCallScheduler.openExactAlarmSettings(context) },
                onOpenAdbSetup = {
                    showSetupWizardSheet = false
                    showAiSetupSheet = true
                },
                onFinishAndOpenChat = {
                    showSetupWizardSheet = false
                    showFullJarvisChat = true
                },
                onSkip = { showSetupWizardSheet = false },
            )
        }
    }

    reviewingSchedule?.let { sched ->
        val exactAllowed = remember(sched.id) {
            ScheduledAiCallScheduler.canScheduleExactAlarms(context)
        }
        RelayModalBottomSheet(
            onDismissRequest = { reviewingSchedule = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ScheduledCallReviewSheetContent(
                scheduled = sched,
                exactAlarmsAllowed = exactAllowed,
                onOpenExactAlarmSettings = { ScheduledAiCallScheduler.openExactAlarmSettings(context) },
                onTriggerNow = {
                    reviewingSchedule = null
                    onTriggerScheduledCallNow(sched.id)
                },
                onCancelSchedule = {
                    ScheduledAiCallScheduler.cancel(context, sched.id)
                    AiVaultStore.deleteScheduledCall(context, sched.id)
                    reviewingSchedule = null
                },
                onDismiss = { reviewingSchedule = null },
            )
        }
    }
}

@Composable
private fun JarvisQuickPillButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    outlined: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        border = if (outlined) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (outlined) MaterialTheme.colorScheme.primary else contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = RelayTextTokens.labelMd,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun AskAiToCallSheetContent(
    recipientName: String,
    recipientNumber: String,
    recipientPhoto: String?,
    allowEditingNumber: Boolean = false,
    initialPrompt: String? = null,
    contacts: List<Contact> = emptyList(),
    onPlaceAiCall: (targetNumber: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    onDismiss: () -> Unit,
) {
    var targetNumberInput by remember(recipientNumber) { mutableStateOf(recipientNumber) }
    var selectedContactName by remember(recipientName) {
        mutableStateOf(recipientName.takeUnless { it.startsWith("Select") || it.startsWith("Any contact") }.orEmpty())
    }
    var selectedContactNumber by remember(recipientNumber, recipientName) {
        val validInitial = recipientName.isNotBlank() &&
            !recipientName.startsWith("Select") &&
            !recipientName.startsWith("Any contact")
        mutableStateOf(if (validInitial) recipientNumber else "")
    }
    var selectedContactPhoto by remember(recipientPhoto) { mutableStateOf(recipientPhoto) }
    var promptText by remember(recipientNumber, initialPrompt) {
        mutableStateOf(
            initialPrompt
                ?: "Confirm the appointment time and ask if any details are needed."
        )
    }
    var isFocused by remember { mutableStateOf(false) }

    val matchingContacts = remember(targetNumberInput, contacts, allowEditingNumber) {
        val q = targetNumberInput.trim().lowercase()
        if (!allowEditingNumber || contacts.isEmpty()) {
            emptyList()
        } else if (q.isEmpty()) {
            contacts.sortedByDescending { it.starred }
                .mapNotNull { contact ->
                    val primaryNum = contact.phoneNumbers.firstOrNull()?.normalizedNumber
                        ?: contact.phoneNumbers.firstOrNull()?.value
                        ?: return@mapNotNull null
                    Triple(contact, contact.name.ifBlank { primaryNum }, primaryNum)
                }.take(3)
        } else {
            val qDigits = q.filter { it.isDigit() }
            contacts.mapNotNull { contact ->
                val primaryNum = contact.phoneNumbers.firstOrNull()?.normalizedNumber
                    ?: contact.phoneNumbers.firstOrNull()?.value
                    ?: return@mapNotNull null
                val name = contact.name.ifBlank { primaryNum }
                val numDigits = primaryNum.filter { it.isDigit() }
                val matchesName = name.lowercase().contains(q)
                val matchesNum = qDigits.length >= 2 && numDigits.contains(qDigits)
                if ((matchesName || matchesNum) && primaryNum != targetNumberInput.trim()) {
                    Triple(contact, name, primaryNum)
                } else {
                    null
                }
            }.take(4)
        }
    }

    val cleanTarget = targetNumberInput.trim()
    val hasDialableNumber = cleanTarget.count { it.isDigit() } >= 3 ||
        (cleanTarget.startsWith("*") && cleanTarget.length >= 2)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin)
                .padding(top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                text = "Ask AI to call",
                style = RelayTextTokens.headlineMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Recipient Card (with live contact search when opened from Assistant tab)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val headerLabel = selectedContactName.ifBlank {
                        if (allowEditingNumber) "Pick contact or enter number" else recipientName
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RelayAvatar(photoUri = selectedContactPhoto, name = headerLabel, size = 48.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(headerLabel, style = RelayTextTokens.titleLg, color = MaterialTheme.colorScheme.onSurface)
                            if (allowEditingNumber) {
                                Box(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                                    if (targetNumberInput.isEmpty()) {
                                        Text(
                                            text = "Search contact name or type number (+91...)",
                                            style = RelayTextTokens.monoSm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    BasicTextField(
                                        value = targetNumberInput,
                                        onValueChange = { updated ->
                                            targetNumberInput = updated
                                            if (selectedContactName.isNotEmpty() && updated.trim() != selectedContactNumber.trim()) {
                                                selectedContactName = ""
                                                selectedContactPhoto = null
                                                selectedContactNumber = ""
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = RelayTextTokens.monoMd.copy(color = MaterialTheme.colorScheme.onSurface),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("ask_ai_number_input"),
                                    )
                                }
                            } else {
                                Text(recipientNumber, style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    if (matchingContacts.isNotEmpty()) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        if (targetNumberInput.isBlank()) {
                            Text(
                                text = "Quick pick from contacts",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            matchingContacts.forEach { (contact, name, primaryNum) ->
                                Surface(
                                    onClick = {
                                        targetNumberInput = primaryNum
                                        selectedContactName = name
                                        selectedContactNumber = primaryNum
                                        selectedContactPhoto = contact.photoUri.takeIf { it.isNotBlank() }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = RelayTheme.colors.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        RelayAvatar(
                                            photoUri = contact.photoUri.takeIf { it.isNotBlank() },
                                            name = name,
                                            size = 32.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = name,
                                                style = RelayTextTokens.labelLg,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = primaryNum,
                                                style = RelayTextTokens.monoSm,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (allowEditingNumber && targetNumberInput.isNotBlank() && !hasDialableNumber) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Text(
                            text = "No saved contact matched — enter a phone number (3+ digits)",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Context Input Box
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "What should your assistant handle on this call?",
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 96.dp)
                            .padding(14.dp),
                    ) {
                        if (promptText.isEmpty()) {
                            Text(
                                text = "Describe what to say, ask, or confirm...",
                                style = RelayTextTokens.bodyLg,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            textStyle = RelayTextTokens.bodyLg.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isFocused = it.isFocused },
                        )
                    }
                }

                Text(
                    text = "Your assistant will speak on this call and let you whisper hints or tap Take Over at any time.",
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Quick Context Suggestions
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Quick suggestions",
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SuggestionChip("Reschedule", Icons.Outlined.Event) {
                        promptText = "Politely reschedule my appointment to tomorrow afternoon."
                    }
                    SuggestionChip("Wait on hold", Icons.Outlined.HourglassTop) {
                        promptText = "Wait on hold if needed and ask for a direct callback time."
                    }
                    SuggestionChip("Check status", Icons.AutoMirrored.Outlined.FactCheck) {
                        promptText = "Check if my order or paperwork is ready for pickup."
                    }
                }
            }
        }

        // Footer Bar
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Surface(
            color = RelayTheme.colors.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
            ) {
                val canPlace = hasDialableNumber && promptText.isNotBlank()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!canPlace) {
                        Text(
                            text = if (!hasDialableNumber) {
                                "Choose a contact or enter at least 3 digits above"
                            } else {
                                "Tell Jarvis what to handle on this call above"
                            },
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        onClick = {
                            if (canPlace) {
                                onPlaceAiCall(
                                    cleanTarget,
                                    selectedContactName.takeIf { it.isNotBlank() },
                                    promptText.trim(),
                                )
                            }
                        },
                        enabled = canPlace,
                        shape = CircleShape,
                        color = if (canPlace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = if (canPlace) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (!hasDialableNumber) "Pick contact or enter number" else "Place AI call",
                                style = RelayTextTokens.labelLg,
                                color = if (canPlace) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.defaultMinSize(minHeight = 32.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(label, style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun LiveAiCallPreviewSheetContent(onDismiss: () -> Unit) {
    var needsInputState by remember { mutableStateOf(false) }
    var guideMode by remember { mutableStateOf("private") }
    var guideText by remember { mutableStateOf("") }
    var underDevAction by remember { mutableStateOf<String?>(null) }

    val pulseAlpha by rememberInfiniteTransition(label = "live_ai_timer_dot").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "live_ai_dot_alpha",
    )

    val dockBg = if (needsInputState) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.50f)
    } else {
        RelayTheme.colors.successContainer.copy(alpha = 0.45f)
    }
    val dockBorder = if (needsInputState) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f)
    } else {
        RelayTheme.colors.success.copy(alpha = 0.20f)
    }
    val controlAccent = if (needsInputState) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val onControlAccent = if (needsInputState) {
        MaterialTheme.colorScheme.onTertiary
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val dotColor = if (needsInputState) {
        MaterialTheme.colorScheme.tertiary
    } else {
        RelayTheme.colors.success
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        // Top Live Call Header (1-to-1 with live_ai_call & live_ai_call_needs_input)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin)
                .padding(top = 4.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(
                            if (needsInputState) MaterialTheme.colorScheme.tertiaryContainer else RelayTheme.colors.successContainer,
                        )
                        .border(
                            1.dp,
                            if (needsInputState) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f)
                            } else {
                                RelayTheme.colors.success.copy(alpha = 0.25f)
                            },
                            CircleShape,
                        ),
                )
                Surface(
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest,
                    shadowElevation = 1.dp,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RelayAvatar(
                            photoUri = null,
                            name = "Dr. Elena Vance",
                            size = 56.dp,
                            borderColor = null,
                        )
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("Dr. Elena Vance", style = RelayTextTokens.headlineMd, color = MaterialTheme.colorScheme.onSurface)
                Text("(415) 890-3412 • Office", style = RelayTextTokens.monoSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RelayUnderDevelopmentBadge(text = "Preview")
                Surface(
                    onClick = {
                        needsInputState = !needsInputState
                        guideMode = if (needsInputState) "inform" else "private"
                    },
                    shape = CircleShape,
                    color = if (needsInputState) MaterialTheme.colorScheme.tertiaryContainer else RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (needsInputState) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Text(
                        text = if (needsInputState) "State: Needs input" else "State: Active",
                        style = RelayTextTokens.labelSm,
                        color = if (needsInputState) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Live Transcript Feed (3 bubbles matching live_ai_call/code.html lines 168-206)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(0.88f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "00:18",
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = "Hi, calling from Dr. Vance's office to confirm Thursday's 10:30 AM dental cleaning.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.End)
                    .fillMaxWidth(0.88f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "00:45",
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.70f),
                ) {
                    Text(
                        text = "Thanks for calling. Alex is still planning on 10:30 AM — is any paperwork needed?",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(0.88f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "01:12",
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (needsInputState) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f) else RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (needsInputState) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                ) {
                    Text(
                        text = if (needsInputState) {
                            "We also have a 2:15 PM slot open if that works better — would Alex prefer morning or afternoon?"
                        } else {
                            "Just bring an updated insurance card if anything changed this year."
                        },
                        style = RelayTextTokens.bodyMd,
                        color = if (needsInputState) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        // Fixed Bottom Dock with Top-Only Border (live_ai_call/code.html:211)
        HorizontalDivider(thickness = 1.dp, color = dockBorder)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(dockBg)
                .navigationBarsPadding()
                .padding(horizontal = RelayDimens.pageMargin)
                .padding(top = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Mode Toggle
                Surface(
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, dockBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val privateSelected = guideMode == "private"
                        Surface(
                            onClick = { guideMode = "private" },
                            shape = CircleShape,
                            color = if (privateSelected) controlAccent else Color.Transparent,
                            shadowElevation = if (privateSelected) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = if (privateSelected) onControlAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (needsInputState) "Send privately" else "Private guide",
                                    style = RelayTextTokens.labelSm,
                                    color = if (privateSelected) onControlAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        val informSelected = guideMode == "inform"
                        Surface(
                            onClick = { guideMode = "inform" },
                            shape = CircleShape,
                            color = if (informSelected) controlAccent else Color.Transparent,
                            shadowElevation = if (informSelected) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (needsInputState) Icons.Outlined.RecordVoiceOver else Icons.Outlined.Campaign,
                                    contentDescription = null,
                                    tint = if (informSelected) onControlAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (needsInputState) "Send via AI" else "Inform",
                                    style = RelayTextTokens.labelSm,
                                    color = if (informSelected) onControlAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Composer Pill + 36dp mic + 36dp send
                Surface(
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (needsInputState) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f) else RelayTheme.colors.success.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (guideText.isEmpty()) {
                                Text(
                                    text = if (guideMode == "inform") "Tell AI what to say to caller..." else "Steer the conversation privately...",
                                    style = RelayTextTokens.bodyMd,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = guideText,
                                onValueChange = { guideText = it },
                                singleLine = true,
                                textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(controlAccent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Surface(
                            onClick = { underDevAction = "Voice instruct" },
                            shape = CircleShape,
                            color = if (needsInputState) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = "Instruct AI with voice",
                                    tint = if (needsInputState) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Surface(
                            onClick = { underDevAction = "Guide AI" },
                            shape = CircleShape,
                            color = controlAccent,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "Send instruction to AI",
                                    tint = onControlAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // 3 Quick Steer Chips
                val quickChips = if (needsInputState) {
                    listOf(
                        "Keep 10:30 AM" to "Tell the office to keep Thursday at 10:30 AM.",
                        "Ask for Friday" to "Ask if they have anything available on Friday.",
                        "Call back later" to "Ask if Alex can call back shortly to confirm.",
                    )
                } else {
                    listOf(
                        "Ask duration" to "Ask how long the appointment will take.",
                        "Wrap up politely" to "Wrap up politely and thank them.",
                        "Hold a moment" to "Ask them to hold for a moment.",
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    quickChips.forEach { (chipLabel, draft) ->
                        Surface(
                            onClick = { guideText = draft },
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(
                                1.dp,
                                if (needsInputState) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f) else RelayTheme.colors.success.copy(alpha = 0.25f),
                            ),
                        ) {
                            Text(
                                text = chipLabel,
                                style = RelayTextTokens.labelSm,
                                color = controlAccent,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            // Centered Timer Below Suggestions (No Capsule, No Label — live_ai_call/code.html lines 253-257)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .drawBehind {
                            drawCircle(color = dotColor, alpha = pulseAlpha)
                        },
                )
                Spacer(Modifier.width(8.dp))
                Text("01:42", style = RelayTextTokens.monoMd, color = MaterialTheme.colorScheme.onSurface)
            }

            // 3-Button Action Row: Listen in, Take over, End call (live_ai_call/code.html lines 260-277)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                listOf(
                    Triple("Listen in", Icons.Outlined.Hearing, MaterialTheme.colorScheme.secondaryContainer),
                    Triple("Take over", Icons.Outlined.PhoneInTalk, MaterialTheme.colorScheme.primary),
                    Triple("End call", Icons.Outlined.CallEnd, MaterialTheme.colorScheme.error),
                ).forEach { (label, icon, bg) ->
                    val fg = when (bg) {
                        MaterialTheme.colorScheme.primary -> MaterialTheme.colorScheme.onPrimary
                        MaterialTheme.colorScheme.error -> MaterialTheme.colorScheme.onError
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    Surface(
                        onClick = { underDevAction = label },
                        shape = CircleShape,
                        color = bg,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = RelayTextTokens.labelMd,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    underDevAction?.let { action ->
        RelayUnderDevelopmentDialog(
            featureName = "Live AI Call • $action",
            description = "Live AI voice interception and steering will activate in Phase 2 (Shizuku audio bridge).",
            onDismiss = {
                underDevAction = null
            },
        )
    }
}
