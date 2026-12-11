package com.callpilot.phone.ui.call

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BluetoothAudio
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapCalls
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import java.util.Locale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.models.AudioEndpointOption
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallAudioUiState
import com.callpilot.phone.models.SIMAccount
import com.callpilot.phone.recorder.CallRecordingManager
import com.callpilot.phone.ui.ai.AiHandlingCallView
import com.callpilot.phone.ui.ai.PhonexaAiInCallSheetContent
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelayUnderDevelopmentDialog
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class CallParticipantSummary(
    val displayName: String,
    val phoneNumber: String,
    val numberLabel: String,
    val photoUri: String?,
    val isFavorite: Boolean = false,
)

data class RelayCallUiModel(
    val isIncoming: Boolean,
    val isEnded: Boolean,
    val statusText: String,
    val durationText: String = "00:00",
    val primaryParticipant: CallParticipantSummary,
    val isOnHold: Boolean,
    val heldParticipant: CallParticipantSummary?,
    val waitingParticipant: CallParticipantSummary?,
    val isConference: Boolean,
    val canManageConference: Boolean,
    val canHold: Boolean,
    val canAddCall: Boolean,
    val canSwap: Boolean,
    val canMerge: Boolean,
    val activeSimLabel: String?,
    val availableSimsForSelection: List<SIMAccount>,
    val audioState: CallAudioUiState,
    val showRecordButton: Boolean,
    val recordingState: CallRecordingManager.State,
    val disableSwipeToAnswer: Boolean = false,
    val showCallHeartbeat: Boolean = true,
    val callAudioLevel: Float = 0f,
    val callVolumeFraction: Float = 0.6f,
    val hasLiveAudioLevel: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayCallRootScreen(
    model: RelayCallUiModel,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onDeclineWithMessage: (String) -> Unit,
    onScheduleRemindMe: (minutes: Int) -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeakerOrOpenAudio: () -> Unit,
    onSelectAudioEndpoint: (AudioEndpointOption) -> Unit,
    onToggleHold: () -> Unit,
    onSwapCalls: () -> Unit,
    onMergeCalls: () -> Unit,
    onEndHeldCall: () -> Unit,
    onAddCall: () -> Unit,
    onManageConference: () -> Unit,
    onAcceptWaitingCall: () -> Unit,
    onDeclineWaitingCall: () -> Unit,
    onSendDtmf: (Char) -> Unit,
    onToggleRecording: () -> Unit,
    onSelectSimForPendingCall: (SIMAccount) -> Unit,
    onCancelSimSelection: () -> Unit,
    aiState: AiCallSessionState = AiCallSessionState(),
    indicState: IndicModelState = IndicModelState.NotInstalled,
    onAcceptForAi: () -> Unit = {},
    onTakeOverCall: () -> Unit = {},
    onSendWhisper: (String) -> Unit = {},
    onToggleLiveCaptions: (Boolean) -> Unit = {},
    onHandOverToAiMidCall: () -> Unit = {},
    onToggleGroqRescue: (Boolean) -> Unit = {},
    onToggleIndicHindi: (Boolean) -> Unit = {},
    onCancelAutoAnswer: () -> Unit = {},
    onAcceptHandoff: () -> Unit = onTakeOverCall,
    onDeclineHandoff: () -> Unit = {},
) {
    var underDevFeature by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showQuickReplySheet by remember { mutableStateOf(false) }
    var showRemindMeSheet by remember { mutableStateOf(false) }
    var showDtmfSheet by remember { mutableStateOf(false) }
    var showAudioEndpointSheet by remember { mutableStateOf(false) }
    var showPhonexaAiSheet by remember { mutableStateOf(false) }
    var customReplyText by remember { mutableStateOf("") }
    var dtmfDigits by remember { mutableStateOf("") }

    LaunchedEffect(model.isIncoming, model.isEnded) {
        if (!model.isIncoming || model.isEnded) {
            showQuickReplySheet = false
            showRemindMeSheet = false
        }
        if (model.isEnded) {
            showDtmfSheet = false
            showAudioEndpointSheet = false
            showPhonexaAiSheet = false
            dtmfDigits = ""
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        if (model.isIncoming) {
            IncomingCallContent(
                model = model,
                autoAnswerSeconds = aiState.autoAnswerSecondsRemaining,
                activeModeLabel = aiState.activePreset.label,
                onAcceptCall = onAcceptCall,
                onDeclineCall = onDeclineCall,
                onOpenMessageSheet = { showQuickReplySheet = true },
                onOpenRemindMeSheet = { showRemindMeSheet = true },
                onAcceptForAiClick = onAcceptForAi,
                onCancelAutoAnswer = onCancelAutoAnswer,
            )
        } else if (aiState.mode == AiCallMode.AI_HANDLING && !model.isEnded) {
            AiHandlingCallView(
                participant = model.primaryParticipant,
                durationText = model.durationText,
                aiState = aiState,
                indicState = indicState,
                onToggleGroqRescue = onToggleGroqRescue,
                onToggleIndicHindi = onToggleIndicHindi,
                onSendWhisper = onSendWhisper,
                onTakeOverCall = onTakeOverCall,
                onEndCall = onEndCall,
                onAcceptHandoff = onAcceptHandoff,
                onDeclineHandoff = onDeclineHandoff,
            )
        } else {
            val hasMultiAudioChoices = model.audioState.availableEndpoints.size > 2 ||
                model.audioState.availableEndpoints.any { it.route == AudioRoute.BLUETOOTH }

            OngoingCallContent(
                model = model,
                captionsActive = aiState.mode == AiCallMode.CAPTIONS_ONLY,
                onToggleMute = onToggleMute,
                onOpenKeypad = { showDtmfSheet = true },
                onAudioTileClick = {
                    if (hasMultiAudioChoices) {
                        showAudioEndpointSheet = true
                    } else {
                        onToggleSpeakerOrOpenAudio()
                    }
                },
                onAddCall = onAddCall,
                onToggleHold = onToggleHold,
                onRelayAiClick = { showPhonexaAiSheet = true },
                onSwapCalls = onSwapCalls,
                onMergeCalls = onMergeCalls,
                onEndHeldCall = onEndHeldCall,
                onManageConference = onManageConference,
                onAcceptWaitingCall = onAcceptWaitingCall,
                onDeclineWaitingCall = onDeclineWaitingCall,
                onToggleRecording = onToggleRecording,
                onEndCall = onEndCall,
            )
        }
    }

    // ── Quick Decline SMS Bottom Sheet ──
    if (showQuickReplySheet) {
        val quickReplies = listOf(
            stringResource(R.string.relay_quick_reply_1),
            stringResource(R.string.relay_quick_reply_2),
            stringResource(R.string.relay_quick_reply_3),
            stringResource(R.string.relay_quick_reply_4),
        )
        RelayModalBottomSheet(
            onDismissRequest = { showQuickReplySheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Decline with message",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                quickReplies.forEach { reply ->
                    Surface(
                        onClick = {
                            showQuickReplySheet = false
                            onDeclineWithMessage(reply)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = reply,
                            style = RelayTextTokens.bodyLg,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = customReplyText,
                        onValueChange = { customReplyText = it },
                        placeholder = { Text("Write custom message...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Button(
                        onClick = {
                            val msg = customReplyText.trim()
                            if (msg.isNotEmpty()) {
                                showQuickReplySheet = false
                                customReplyText = ""
                                onDeclineWithMessage(msg)
                            }
                        },
                        enabled = customReplyText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text("Send")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── Remind Me Sheet ──
    if (showRemindMeSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showRemindMeSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.relay_remind_me_title),
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Set a callback reminder for ${model.primaryParticipant.displayName}",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(15 to "In 15 minutes", 30 to "In 30 minutes", 60 to "In 1 hour").forEach { (mins, label) ->
                    Surface(
                        onClick = {
                            showRemindMeSheet = false
                            onScheduleRemindMe(mins)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = label,
                                style = RelayTextTokens.bodyLg,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── In-Call DTMF Keypad Sheet ──
    if (showDtmfSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            val dtmfScroll = rememberScrollState()
            LaunchedEffect(dtmfDigits) {
                dtmfScroll.scrollTo(dtmfScroll.maxValue)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = dtmfDigits.ifEmpty { "Keypad" },
                        style = RelayTextTokens.monoDisplay.copy(fontSize = 24.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(dtmfScroll),
                    )
                    if (dtmfDigits.isNotEmpty()) {
                        IconButton(onClick = { dtmfDigits = "" }) {
                            Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Clear display")
                        }
                    }
                }

                val rows = listOf(
                    listOf('1' to " ", '2' to "ABC", '3' to "DEF"),
                    listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
                    listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
                    listOf('*' to null, '0' to "+", '#' to null),
                )
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { (ch, sub) ->
                            Surface(
                                onClick = {
                                    if (dtmfDigits.length < 32) {
                                        dtmfDigits += ch
                                    }
                                    onSendDtmf(ch)
                                },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = ch.toString(),
                                        style = RelayTextTokens.keypadDigit,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (sub != null) {
                                        Text(
                                            text = sub,
                                            style = RelayTextTokens.labelSm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // ── Audio Route / Bluetooth CallEndpoint Picker Sheet ──
    if (showAudioEndpointSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAudioEndpointSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.choose_audio_route),
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                model.audioState.availableEndpoints.forEach { endpoint ->
                    val icon = when (endpoint.route) {
                        AudioRoute.SPEAKER -> Icons.AutoMirrored.Outlined.VolumeUp
                        AudioRoute.BLUETOOTH -> Icons.Outlined.BluetoothAudio
                        AudioRoute.WIRED_HEADSET -> Icons.Outlined.Headset
                        AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> Icons.Outlined.PhoneInTalk
                    }
                    Surface(
                        onClick = {
                            showAudioEndpointSheet = false
                            onSelectAudioEndpoint(endpoint)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (endpoint.isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            RelayTheme.colors.surfaceContainerLow
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { selected = endpoint.isSelected },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = endpoint.label,
                                style = RelayTextTokens.bodyLg,
                                fontWeight = if (endpoint.isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (endpoint.isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ── Dual-SIM Call-Time Picker Modal (STATE_SELECT_PHONE_ACCOUNT / Fossify #473 #476) ──
    if (model.availableSimsForSelection.isNotEmpty()) {
        RelayModalBottomSheet(
            onDismissRequest = onCancelSimSelection,
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            var simTapped by remember(model.availableSimsForSelection) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Choose SIM card",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Select which SIM to place this call on",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                model.availableSimsForSelection.forEach { sim ->
                    Surface(
                        onClick = {
                            if (!simTapped) {
                                simTapped = true
                                onSelectSimForPendingCall(sim)
                            }
                        },
                        enabled = !simTapped,
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = sim.id.toString(),
                                        style = RelayTextTokens.titleMd,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sim.label,
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (sim.phoneNumber.isNotBlank()) {
                                    Text(
                                        text = sim.phoneNumber,
                                        style = RelayTextTokens.monoSm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Outlined.Call,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onCancelSimSelection,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Cancel call")
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showPhonexaAiSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showPhonexaAiSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PhonexaAiInCallSheetContent(
                aiState = aiState,
                indicState = indicState,
                onToggleCaptions = onToggleLiveCaptions,
                onToggleGroqRescue = onToggleGroqRescue,
                onToggleIndicHindi = onToggleIndicHindi,
                onHandOverToAi = onHandOverToAiMidCall,
                onDismiss = { showPhonexaAiSheet = false },
            )
        }
    }

    underDevFeature?.let { (title, detail) ->
        RelayUnderDevelopmentDialog(
            featureName = title,
            description = detail,
            onDismiss = { underDevFeature = null },
        )
    }
}

@Composable
private fun IncomingCallContent(
    model: RelayCallUiModel,
    autoAnswerSeconds: Int? = null,
    activeModeLabel: String = "",
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onOpenMessageSheet: () -> Unit,
    onOpenRemindMeSheet: () -> Unit,
    onAcceptForAiClick: () -> Unit,
    onCancelAutoAnswer: () -> Unit = {},
) {
    val dotAlpha by rememberInfiniteTransition(label = "incoming_dot").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "dot_alpha",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .relayTopBarInsets()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(top = 32.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top Status Pill (incoming_call/code.html lines 156-163)
        Surface(
            shape = CircleShape,
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = 1.dp,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val successColor = RelayTheme.colors.success
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .drawBehind {
                            drawCircle(color = successColor, alpha = dotAlpha)
                        },
                )
                Text(
                    text = "Incoming call",
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                model.activeSimLabel?.let { simLabel ->
                    Text("•", color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = simLabel,
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Centered Caller Stage with 4-Ring Acoustic Halo + 15-bar waveform
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            RelayAvatar(
                photoUri = model.primaryParticipant.photoUri,
                name = model.primaryParticipant.displayName,
                size = 128.dp,
                borderColor = null,
            )

            Spacer(Modifier.height(20.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = model.primaryParticipant.displayName,
                    style = RelayTextTokens.displayLgMobile,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.primaryParticipant.phoneNumber.isNotBlank() &&
                    model.primaryParticipant.phoneNumber != model.primaryParticipant.displayName
                ) {
                    val subtitle = if (model.primaryParticipant.numberLabel.isNotBlank()) {
                        "${model.primaryParticipant.phoneNumber} • ${model.primaryParticipant.numberLabel}"
                    } else {
                        model.primaryParticipant.phoneNumber
                    }
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.monoMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                if (model.primaryParticipant.isFavorite) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Favorite contact",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            // 15-bar Incoming Ringtone Waveform (incoming_call/code.html lines 185-201)
            RelayWaveformBars(
                barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                barHeightsDp = listOf(6f, 12f, 18f, 10f, 22f, 14f, 24f, 16f, 24f, 14f, 22f, 10f, 18f, 12f, 6f),
                barOpacities = listOf(0.45f, 0.6f, 0.8f, 0.65f, 0.95f, 0.75f, 1f, 0.85f, 1f, 0.75f, 0.95f, 0.65f, 0.8f, 0.6f, 0.45f),
                heightDp = 28,
            )
        }

        // Bottom Call Decision Controls (incoming_call/code.html lines 206-256)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Row 1: Message & Remind me
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    onClick = onOpenMessageSheet,
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Message",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Surface(
                    onClick = onOpenRemindMeSheet,
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Alarm,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Remind me",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (autoAnswerSeconds != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "$activeModeLabel mode • AI picking up in ${autoAnswerSeconds}s",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onCancelAutoAnswer,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLowest,
                        ) {
                            Text(
                                text = "Cancel",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // Row 2: Secondary Phase 2 preview action (demoted below real Answer/Decline controls)
            Surface(
                onClick = onAcceptForAiClick,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Accept for AI",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Row 3: Tap Buttons (when disableSwipeToAnswer) or Horizontal 2-Way Slider + caption
            if (model.disableSwipeToAnswer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Button(
                        onClick = onDeclineCall,
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CallEnd,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = "Decline", style = RelayTextTokens.titleMd)
                    }
                    Button(
                        onClick = onAcceptCall,
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RelayTheme.colors.success,
                            contentColor = RelayTheme.colors.onSuccess,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = "Answer", style = RelayTextTokens.titleMd)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    key(model.primaryParticipant.phoneNumber, model.primaryParticipant.displayName) {
                        IncomingSwipeTrack(
                            onAcceptCall = onAcceptCall,
                            onDeclineCall = onDeclineCall,
                        )
                    }
                    Text(
                        text = "Slide left to decline • Slide right to accept",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingSwipeTrack(
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }
    var triggered by remember { mutableStateOf(false) }

    LaunchedEffect(triggered) {
        if (triggered) {
            delay(1500L)
            triggered = false
            dragOffset.snapTo(0f)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(RelayTheme.colors.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), CircleShape)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val handleSizePx = with(density) { 64.dp.toPx() }
        val maxOffsetPx = ((constraints.maxWidth - handleSizePx) / 2f).coerceAtLeast(40f)
        val thresholdPx = maxOffsetPx * 0.6f
        val progress = (dragOffset.value / maxOffsetPx).coerceIn(-1f, 1f)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !triggered, role = Role.Button) {
                            triggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDeclineCall()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Icon(
                        imageVector = Icons.Outlined.CallEnd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Decline",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !triggered, role = Role.Button) {
                            triggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAcceptCall()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "Accept",
                        style = RelayTextTokens.labelMd,
                        color = RelayTheme.colors.success,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Call,
                        contentDescription = null,
                        tint = RelayTheme.colors.success,
                        modifier = Modifier.size(18.dp),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = RelayTheme.colors.success,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        val knobColor = when {
            progress > 0.4f -> RelayTheme.colors.success
            progress < -0.4f -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(dragOffset.value.roundToInt(), 0) }
                .size(64.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(RelayTheme.colors.surfaceContainerLowest)
                .padding(4.dp)
                .clip(CircleShape)
                .background(knobColor)
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !triggered,
                    state = rememberDraggableState { delta ->
                        scope.launch {
                            val next = (dragOffset.value + delta).coerceIn(-maxOffsetPx, maxOffsetPx)
                            dragOffset.snapTo(next)
                        }
                    },
                    onDragStopped = {
                        when {
                            dragOffset.value >= thresholdPx -> {
                                triggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onAcceptCall()
                            }
                            dragOffset.value <= -thresholdPx -> {
                                triggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDeclineCall()
                            }
                            else -> {
                                scope.launch {
                                    dragOffset.animateTo(0f, spring(dampingRatio = 0.7f))
                                }
                            }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.SwapHoriz,
                contentDescription = "Slide left to decline or right to accept",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun OngoingCallContent(
    model: RelayCallUiModel,
    captionsActive: Boolean = false,
    onToggleMute: () -> Unit,
    onOpenKeypad: () -> Unit,
    onAudioTileClick: () -> Unit,
    onAddCall: () -> Unit,
    onToggleHold: () -> Unit,
    onRelayAiClick: () -> Unit,
    onSwapCalls: () -> Unit,
    onMergeCalls: () -> Unit,
    onEndHeldCall: () -> Unit,
    onManageConference: () -> Unit,
    onAcceptWaitingCall: () -> Unit,
    onDeclineWaitingCall: () -> Unit,
    onToggleRecording: () -> Unit,
    onEndCall: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .relayTopBarInsets()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(top = 32.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top Live Call Status Pill + Optional Multi-Call / Recording Banners
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                shadowElevation = 1.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val dotColor = when {
                        model.isEnded -> MaterialTheme.colorScheme.error
                        model.isOnHold -> MaterialTheme.colorScheme.tertiary
                        else -> RelayTheme.colors.success
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = model.statusText,
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text("•", color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = model.durationText,
                        style = RelayTextTokens.monoMd,
                        color = dotColor,
                    )
                }
            }

            if (model.recordingState is CallRecordingManager.State.Recording) {
                var ticker by remember { mutableLongStateOf(0L) }
                LaunchedEffect(model.recordingState) {
                    while (true) {
                        delay(1000L)
                        ticker++
                    }
                }
                val total = remember(ticker, model.recordingState.startedAtElapsed) {
                    ((android.os.SystemClock.elapsedRealtime() - model.recordingState.startedAtElapsed) / 1000L).coerceAtLeast(0L)
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FiberManualRecord,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(10.dp),
                        )
                        Text(
                            text = "REC " + String.format(Locale.US, "%02d:%02d", total / 60, total % 60),
                            style = RelayTextTokens.monoSm,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Call-waiting banner
            AnimatedVisibility(visible = model.waitingParticipant != null) {
                model.waitingParticipant?.let { waiting ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RelayAvatar(photoUri = waiting.photoUri, name = waiting.displayName, size = 38.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Incoming call · ${waiting.displayName}",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (waiting.phoneNumber.isNotBlank() && waiting.phoneNumber != waiting.displayName) {
                                    Text(
                                        text = waiting.phoneNumber,
                                        style = RelayTextTokens.monoSm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Surface(
                                onClick = onDeclineWaitingCall,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.CallEnd, contentDescription = "Decline waiting call", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(18.dp))
                                }
                            }
                            Surface(
                                onClick = onAcceptWaitingCall,
                                shape = CircleShape,
                                color = RelayTheme.colors.success,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Call, contentDescription = "Hold & answer", tint = RelayTheme.colors.onSuccess, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Held-call bar
            AnimatedVisibility(visible = model.heldParticipant != null) {
                model.heldParticipant?.let { held ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Pause,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "On hold: ${held.displayName}",
                                style = RelayTextTokens.bodyMd,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (model.canSwap) {
                                Text(
                                    text = "Swap",
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button, onClick = onSwapCalls)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                            if (model.canMerge) {
                                Text(
                                    text = "Merge",
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button, onClick = onMergeCalls)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                            Text(
                                text = "End",
                                style = RelayTextTokens.labelMd,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button, onClick = onEndHeldCall)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            if (model.isConference && model.canManageConference) {
                Surface(
                    onClick = onManageConference,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Group,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Manage conference",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // Centered Caller Stage (3-ring volume-reactive heartbeat halo + 112dp avatar + HD Voice pill)
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            OngoingCallHeartbeatAvatar(
                photoUri = model.primaryParticipant.photoUri,
                displayName = model.primaryParticipant.displayName,
                heartbeatEnabled = model.showCallHeartbeat,
                isCallActive = !model.isEnded && !model.isOnHold,
                isMuted = model.audioState.isMuted,
                liveAudioLevel = model.callAudioLevel,
                volumeFraction = model.callVolumeFraction,
                hasLiveAudioLevel = model.hasLiveAudioLevel,
            )

            Spacer(Modifier.height(20.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = model.primaryParticipant.displayName,
                    style = RelayTextTokens.displayLgMobile,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.primaryParticipant.phoneNumber.isNotBlank() &&
                    model.primaryParticipant.phoneNumber != model.primaryParticipant.displayName
                ) {
                    val subtitle = if (model.primaryParticipant.numberLabel.isNotBlank()) {
                        "${model.primaryParticipant.phoneNumber} • ${model.primaryParticipant.numberLabel}"
                    } else {
                        model.primaryParticipant.phoneNumber
                    }
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.monoMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                // Voice quality pill (subtle dot indicator, no green wave icon)
                Surface(
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (model.isEnded || model.isOnHold) {
                                        MaterialTheme.colorScheme.outline
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                ),
                        )
                        val voiceLabel = buildString {
                            append("HD Voice")
                            if (!model.activeSimLabel.isNullOrBlank()) {
                                append(" • ${model.activeSimLabel}")
                            } else if (model.isOnHold) {
                                append(" • On hold")
                            } else {
                                append(" • Active")
                            }
                        }
                        Text(
                            text = voiceLabel,
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Manual Call Controls (3x2 Grid) + Full-Width End Call Button (ongoing_call/code.html lines 205-263)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            val audioLabel = when (model.audioState.activeRoute) {
                AudioRoute.SPEAKER -> "Speaker"
                AudioRoute.BLUETOOTH -> "Bluetooth"
                AudioRoute.WIRED_HEADSET -> "Headset"
                AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> "Speaker"
            }
            val audioIcon = when (model.audioState.activeRoute) {
                AudioRoute.SPEAKER -> Icons.AutoMirrored.Outlined.VolumeUp
                AudioRoute.BLUETOOTH -> Icons.Outlined.BluetoothAudio
                AudioRoute.WIRED_HEADSET -> Icons.Outlined.Headset
                AudioRoute.EARPIECE, AudioRoute.WIRED_OR_EARPIECE -> Icons.AutoMirrored.Outlined.VolumeUp
            }
            val audioActive = model.audioState.activeRoute == AudioRoute.SPEAKER ||
                model.audioState.activeRoute == AudioRoute.BLUETOOTH

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OngoingControlTile(
                        icon = if (model.audioState.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        label = if (model.audioState.isMuted) "Unmute" else "Mute",
                        selected = model.audioState.isMuted,
                        enabled = !model.isEnded,
                        onClick = onToggleMute,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    OngoingControlTile(
                        icon = Icons.Outlined.Dialpad,
                        label = "Keypad",
                        selected = false,
                        enabled = !model.isEnded,
                        onClick = onOpenKeypad,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    OngoingControlTile(
                        icon = audioIcon,
                        label = audioLabel,
                        selected = audioActive,
                        enabled = !model.isEnded,
                        onClick = onAudioTileClick,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OngoingControlTile(
                        icon = Icons.Outlined.PersonAdd,
                        label = "Add call",
                        selected = false,
                        enabled = !model.isEnded && model.canAddCall,
                        onClick = onAddCall,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    if (model.heldParticipant != null && model.canMerge) {
                        OngoingControlTile(
                            icon = Icons.AutoMirrored.Outlined.CallMerge,
                            label = "Merge",
                            selected = false,
                            enabled = !model.isEnded,
                            onClick = onMergeCalls,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    } else if (model.heldParticipant != null && model.canSwap) {
                        OngoingControlTile(
                            icon = Icons.Outlined.SwapCalls,
                            label = "Swap",
                            selected = false,
                            enabled = !model.isEnded,
                            onClick = onSwapCalls,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    } else {
                        OngoingControlTile(
                            icon = if (model.isOnHold) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            label = if (model.isOnHold) "Resume" else "Hold",
                            selected = model.isOnHold,
                            enabled = !model.isEnded && model.canHold,
                            onClick = onToggleHold,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }

                    // 6th Tile: AI (single crisp label matching the other grid buttons)
                    Surface(
                        onClick = onRelayAiClick,
                        enabled = !model.isEnded,
                        shape = RoundedCornerShape(22.dp),
                        color = if (captionsActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .alpha(if (model.isEnded) 0.45f else 1f)
                            .semantics { selected = captionsActive },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = if (captionsActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(26.dp),
                            )
                            Text(
                                text = "Jarvis",
                                style = RelayTextTokens.labelMd,
                                color = if (captionsActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (model.showRecordButton && !model.isEnded) {
                val isRecording = model.recordingState is CallRecordingManager.State.Recording
                val isBusy = model.recordingState is CallRecordingManager.State.Starting ||
                    model.recordingState is CallRecordingManager.State.Stopping
                Surface(
                    onClick = onToggleRecording,
                    enabled = !isBusy,
                    shape = CircleShape,
                    color = if (isRecording) MaterialTheme.colorScheme.error else RelayTheme.colors.surfaceContainerLow,
                    modifier = Modifier.alpha(if (isBusy) 0.6f else 1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isRecording) Icons.Outlined.Stop else Icons.Outlined.RadioButtonChecked,
                            contentDescription = null,
                            tint = if (isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = when (model.recordingState) {
                                CallRecordingManager.State.Idle -> "Record call"
                                CallRecordingManager.State.Starting -> "Starting recorder..."
                                CallRecordingManager.State.Stopping -> "Stopping..."
                                is CallRecordingManager.State.Recording -> "Stop recording"
                            },
                            style = RelayTextTokens.labelMd,
                            color = if (isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Full-Width Red Pill End Call Button (ongoing_call/code.html lines 258-261)
            Surface(
                onClick = onEndCall,
                enabled = !model.isEnded,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.error,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .alpha(if (model.isEnded) 0.5f else 1f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CallEnd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "End call",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.onError,
                    )
                }
            }
        }
    }
}

@Composable
private fun OngoingControlTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics { this.selected = selected },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = label,
                style = RelayTextTokens.labelMd,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun OngoingCallHeartbeatAvatar(
    photoUri: String?,
    displayName: String,
    @Suppress("UNUSED_PARAMETER") heartbeatEnabled: Boolean,
    @Suppress("UNUSED_PARAMETER") isCallActive: Boolean,
    @Suppress("UNUSED_PARAMETER") isMuted: Boolean,
    @Suppress("UNUSED_PARAMETER") liveAudioLevel: Float,
    @Suppress("UNUSED_PARAMETER") volumeFraction: Float,
    @Suppress("UNUSED_PARAMETER") hasLiveAudioLevel: Boolean,
) {
    Box(
        modifier = Modifier
            .size(128.dp)
            .semantics { contentDescription = "Caller avatar" },
        contentAlignment = Alignment.Center,
    ) {
        RelayAvatar(
            photoUri = photoUri,
            name = displayName,
            size = 128.dp,
            borderColor = null,
        )
    }
}

@Composable
private fun RelayWaveformBars(
    barColor: Color,
    barHeightsDp: List<Float>,
    barOpacities: List<Float>,
    heightDp: Int,
) {
    Canvas(
        modifier = Modifier
            .width(160.dp)
            .height(heightDp.dp),
    ) {
        val barWidthPx = 3.dp.toPx()
        val cornerPx = 1.5.dp.toPx()
        val stepPx = 10.dp.toPx()
        val totalSpanPx = ((barHeightsDp.size - 1).coerceAtLeast(0) * stepPx) + barWidthPx
        val startOffsetPx = ((size.width - totalSpanPx) / 2f).coerceAtLeast(0f)
        val totalHeightPx = size.height

        barHeightsDp.forEachIndexed { index, hDp ->
            val hPx = hDp.dp.toPx()
            val x = startOffsetPx + index * stepPx
            val y = (totalHeightPx - hPx) / 2f
            val alpha = barOpacities.getOrElse(index) { 1f }
            drawRoundRect(
                color = barColor.copy(alpha = barColor.alpha * alpha),
                topLeft = Offset(x, y),
                size = Size(barWidthPx, hPx),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
            )
        }
    }
}
