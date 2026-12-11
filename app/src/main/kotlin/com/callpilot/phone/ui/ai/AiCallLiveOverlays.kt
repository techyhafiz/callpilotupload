package com.callpilot.phone.ui.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiCallMode
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.AiCallerGroup
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiTranscriptEntry
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.FeedbackVote
import com.callpilot.phone.ai.JarvisChatMessage
import com.callpilot.phone.ai.JarvisQuickAction
import com.callpilot.phone.ai.ListedContactCandidate
import com.callpilot.phone.ai.TranscriptSpeaker
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.ui.call.CallParticipantSummary
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private sealed interface SelfCallStreamEntry {
    val sortKeyMs: Long
    val itemKey: String

    data class VoiceTranscript(val entry: AiTranscriptEntry) : SelfCallStreamEntry {
        override val sortKeyMs: Long get() = entry.createdAtMs
        override val itemKey: String get() = "voice_${entry.id}"
    }

    data class ChatTurn(val message: JarvisChatMessage) : SelfCallStreamEntry {
        override val sortKeyMs: Long get() = message.timestampMs
        override val itemKey: String get() = "chat_${message.id}"
    }
}

@Composable
fun AiHandlingCallView(
    participant: CallParticipantSummary,
    durationText: String,
    aiState: AiCallSessionState,
    indicState: IndicModelState,
    onToggleGroqRescue: (Boolean) -> Unit,
    onToggleIndicHindi: (Boolean) -> Unit,
    onSendWhisper: (String) -> Unit,
    onTakeOverCall: () -> Unit,
    onEndCall: () -> Unit,
    isSelfCall: Boolean = false,
    isSpeakerOn: Boolean = true,
    isMicMuted: Boolean = false,
    onToggleSpeaker: () -> Unit = {},
    onToggleMicMute: () -> Unit = {},
    onAcceptHandoff: () -> Unit = onTakeOverCall,
    onDeclineHandoff: () -> Unit = {},
    selfCallMessages: List<JarvisChatMessage> = aiState.selfCallMessages,
    selfCallChatBusy: Boolean = aiState.selfCallChatBusy,
    selfCallMissingPermissionsCount: Int = 0,
    callerGroups: List<AiCallerGroup> = emptyList(),
    assistantName: String = "Jarvis",
    voiceDisplayName: String = "Charon (In-Call Default)",
    onSendSelfCallChat: (String) -> Unit = {},
    onRequestAllPermissions: () -> Unit = {},
    onOpenTraining: () -> Unit = {},
    onQuickAction: (JarvisQuickAction) -> Unit = {},
    onAssignSelectedContacts: (groupName: String, selected: List<ListedContactCandidate>) -> Unit = { _, _ -> },
    onFeedbackVote: (messageId: Long, vote: FeedbackVote) -> Unit = { _, _ -> },
    onTeachMessage: (JarvisChatMessage) -> Unit = {},
    onCopyMessage: (String) -> Unit = {},
    onExitSelfCall: (() -> Unit)? = null,
) {
    var whisperDraft by remember { mutableStateOf("") }
    var chatDraft by remember { mutableStateOf("") }
    var slashMenuOpen by remember { mutableStateOf(false) }
    var showEngineToggles by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val ownerFirst = remember(ctx) {
        AiSettingsStore.extractFirstName(AiSettingsStore.ensureLoaded(ctx).ownerName) ?: "the owner"
    }
    val listState = rememberLazyListState()
    val timeFormatter = remember {
        SimpleDateFormat("h:mm a", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
    }
    val mergedSelfCallFeed = remember(aiState.transcript, selfCallMessages, isSelfCall) {
        if (!isSelfCall) {
            emptyList()
        } else {
            val voiceItems = aiState.transcript
                .filter { it.speaker != TranscriptSpeaker.WHISPER }
                .map { SelfCallStreamEntry.VoiceTranscript(it) }
            val chatItems = selfCallMessages.map { SelfCallStreamEntry.ChatTurn(it) }
            (voiceItems + chatItems).sortedBy { it.sortKeyMs }
        }
    }

    LaunchedEffect(
        aiState.transcript.size,
        aiState.transcript.lastOrNull()?.text,
        selfCallMessages.size,
        selfCallChatBusy,
    ) {
        val count = if (isSelfCall) mergedSelfCallFeed.size else aiState.transcript.size
        if (count > 0) {
            listState.animateScrollToItem(count - 1)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (aiState.handoffPending) {
            AiHandoffTakeoverOverlay(
                participant = participant,
                durationText = durationText,
                aiState = aiState,
                onAcceptHandoff = onAcceptHandoff,
                onDeclineHandoff = onDeclineHandoff,
                onEndCall = onEndCall,
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .relayTopBarInsets()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
        // Header: Caller identity, status pill, live timer, and mic-mute status
        Surface(
            color = RelayTheme.colors.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (isSelfCall && onExitSelfCall != null) {
                        Surface(
                            onClick = onExitSelfCall,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "End Self Call",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    RelayAvatar(
                        photoUri = participant.photoUri,
                        name = participant.displayName,
                        size = 46.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = participant.displayName,
                            style = RelayTextTokens.titleLg,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${participant.phoneNumber} • $durationText",
                            style = RelayTextTokens.monoSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (aiState.isMicMutedByAi || (isSelfCall && isMicMuted)) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MicOff,
                                    contentDescription = if (isSelfCall) "Your microphone is muted" else "Your mic muted while AI talks",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Mic muted",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }

                // Live status + Permissions / Training (Self Call) + collapsible Engines toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = RelayTheme.colors.successContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(RelayTheme.colors.success),
                            )
                            Text(
                                text = aiState.statusText,
                                style = RelayTextTokens.labelSm,
                                color = RelayTheme.colors.onSuccessContainer,
                                maxLines = 1,
                            )
                        }
                    }
                    if (isSelfCall) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = voiceDisplayName,
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Surface(
                            onClick = onRequestAllPermissions,
                            shape = CircleShape,
                            color = if (selfCallMissingPermissionsCount > 0) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                RelayTheme.colors.successContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selfCallMissingPermissionsCount > 0) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                } else {
                                    RelayTheme.colors.success.copy(alpha = 0.35f)
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (selfCallMissingPermissionsCount > 0) {
                                        Icons.Outlined.Shield
                                    } else {
                                        Icons.Outlined.CheckCircleOutline
                                    },
                                    contentDescription = null,
                                    tint = if (selfCallMissingPermissionsCount > 0) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        RelayTheme.colors.onSuccessContainer
                                    },
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (selfCallMissingPermissionsCount > 0) {
                                        "Grant All Permissions ($selfCallMissingPermissionsCount)"
                                    } else {
                                        "All Permissions Ready"
                                    },
                                    style = RelayTextTokens.labelSm,
                                    color = if (selfCallMissingPermissionsCount > 0) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        RelayTheme.colors.onSuccessContainer
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                        Surface(
                            onClick = onOpenTraining,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Psychology,
                                    contentDescription = "Train Jarvis",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Train",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    val indicReady = indicState is IndicModelState.Ready
                    val anyEngineActive = aiState.useGroqRescue || (aiState.useIndicHindi && indicReady)
                    LiveEngineToggleChip(
                        label = "Engines",
                        enabled = showEngineToggles || anyEngineActive,
                        onClick = { showEngineToggles = !showEngineToggles },
                    )
                }

                if (showEngineToggles) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LiveEngineToggleChip(
                            label = "Groq",
                            enabled = aiState.useGroqRescue,
                            onClick = { onToggleGroqRescue(!aiState.useGroqRescue) },
                        )
                        IndicEngineChip(
                            indicState = indicState,
                            useIndicHindi = aiState.useIndicHindi,
                            readyLabel = "Indic-HI",
                            installLabel = "Get Indic-HI",
                            onToggleIndicHindi = onToggleIndicHindi,
                            onStartDownload = { IndicConformerManager.startDownload(ctx) },
                        )
                    }
                }

                aiState.errorBanner?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Unified Live Feed (Voice + Agent Chat & Rich Cards in Self Call; Caller Transcript in Screening)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isSelfCall) {
                if (mergedSelfCallFeed.isEmpty()) {
                    item(key = "self_call_welcome") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Talk naturally with $assistantName OR type commands below — live voice, call logs, contacts, messaging & training all work together.",
                                    style = RelayTextTokens.bodyMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val starterChunks = remember {
                                    listOf(
                                        "Daily briefing",
                                        "Show missed calls",
                                        "Check my rules",
                                        "Schedule AI call",
                                    ).chunked(2)
                                }
                                starterChunks.forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        pair.forEach { prompt ->
                                            Surface(
                                                onClick = { onSendSelfCallChat(prompt) },
                                                shape = RoundedCornerShape(14.dp),
                                                color = RelayTheme.colors.surfaceContainerLowest,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 44.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.CenterStart,
                                                ) {
                                                    Text(
                                                        text = prompt,
                                                        style = RelayTextTokens.labelMd,
                                                        color = MaterialTheme.colorScheme.primary,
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
                    }
                } else {
                    items(mergedSelfCallFeed, key = { it.itemKey }) { item ->
                        when (item) {
                            is SelfCallStreamEntry.VoiceTranscript -> {
                                SelfCallVoiceTranscriptBubble(
                                    entry = item.entry,
                                    assistantName = assistantName,
                                    voiceLabel = voiceDisplayName,
                                )
                            }
                            is SelfCallStreamEntry.ChatTurn -> {
                                val msg = item.message
                                val tLabel = remember(msg.timestampMs) {
                                    timeFormatter.format(Date(msg.timestampMs))
                                }
                                JarvisChatBubbleRow(
                                    messageId = msg.id,
                                    isUser = msg.isUser,
                                    assistantName = assistantName,
                                    text = msg.text,
                                    actionBadges = msg.actionBadges,
                                    listedContacts = msg.listedContacts,
                                    quickActions = msg.quickActions,
                                    richCards = msg.richCards,
                                    toolTrace = msg.toolTrace,
                                    feedbackVote = msg.feedbackVote,
                                    replyToPrompt = msg.replyToPrompt,
                                    isError = msg.isError,
                                    timestampLabel = tLabel,
                                    showAvatar = true,
                                    callerGroups = callerGroups,
                                    onQuickAction = onQuickAction,
                                    onAssignSelectedContacts = onAssignSelectedContacts,
                                    onFeedbackVote = onFeedbackVote,
                                    onTeachMessage = { onTeachMessage(msg) },
                                    onCopyMessage = onCopyMessage,
                                    onRetryPrompt = onSendSelfCallChat,
                                )
                            }
                        }
                    }
                }
                if (selfCallChatBusy) {
                    item(key = "self_call_typing") {
                        JarvisTypingBubble(assistantName = assistantName)
                    }
                }
            } else {
                if (aiState.transcript.isEmpty()) {
                    item(key = "empty") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (aiState.isOutboundDialing) {
                                    "Dialing ${participant.displayName} — AI will speak as soon as they answer..."
                                } else {
                                    "Listening to caller & preparing AI greeting..."
                                },
                                style = RelayTextTokens.bodyMd,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                items(aiState.transcript, key = { it.id }) { entry ->
                    TranscriptBubble(entry)
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (isSelfCall && (slashMenuOpen || chatDraft.startsWith("/"))) {
            JarvisSlashCommandPalette(
                inputText = chatDraft,
                onSelectCommand = { cmd ->
                    slashMenuOpen = false
                    if (cmd.sendImmediately) {
                        chatDraft = ""
                        onSendSelfCallChat(cmd.prefill)
                    } else {
                        chatDraft = cmd.prefill
                    }
                },
            )
        }

        // Bottom Area: Self Call = Live Chat + Voice Controls (NO Whisper); Screening = Private Whisper + Take Over
        Surface(
            color = RelayTheme.colors.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isSelfCall) {
                    JarvisComposerBar(
                        assistantName = assistantName,
                        inputText = chatDraft,
                        isBusy = selfCallChatBusy,
                        isListening = false,
                        showMicButton = false,
                        onInputChange = {
                            chatDraft = it
                            if (!it.startsWith("/")) slashMenuOpen = false
                        },
                        onSend = {
                            val prompt = chatDraft.trim()
                            if (prompt.isNotEmpty() && !selfCallChatBusy) {
                                slashMenuOpen = false
                                chatDraft = ""
                                onSendSelfCallChat(prompt)
                            }
                        },
                        onMicClick = {},
                        showSlashButton = true,
                        onToggleSlashMenu = { slashMenuOpen = !slashMenuOpen },
                    )
                } else {
                    // Quick whisper chips (External PSTN Call Screening Only)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "More formal" to "Switch to a more polite, respectful formal tone using Aap/Ji or respectful English right now.",
                            "Switch to Hindi" to "Reply naturally in polite conversational Hindi / Hinglish from this turn onward.",
                            "Switch to English" to "Reply in crisp, natural English from this turn onward.",
                            "Wrap up now" to "Politely wrap up the conversation now and hang up cleanly.",
                            "Ask to repeat digits" to "Ask them to slowly repeat the code or digits clearly.",
                            "Take a message" to "Take their name and key details politely and save a message for $ownerFirst.",
                            "Call back later" to "Tell them $ownerFirst will call them back shortly.",
                        ).forEach { (chipLabel, prompt) ->
                            Surface(
                                onClick = { onSendWhisper(prompt) },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text(
                                    text = chipLabel,
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    // Private Whisper Input Pill (External PSTN Call Screening Only)
                    Surface(
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (whisperDraft.isEmpty()) {
                                    Text(
                                        text = "Whisper instruction to AI...",
                                        style = RelayTextTokens.bodyMd,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = whisperDraft,
                                    onValueChange = { whisperDraft = it },
                                    singleLine = true,
                                    textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Surface(
                                onClick = {
                                    if (whisperDraft.isNotBlank()) {
                                        onSendWhisper(whisperDraft)
                                        whisperDraft = ""
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowUpward,
                                        contentDescription = "Send whisper",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Take Over Call / Self-Call Controls + End Call
                if (isSelfCall) {
                    com.callpilot.phone.ui.components.RelayAdaptiveButtonRow(
                        horizontalSpacing = 8.dp,
                        verticalSpacing = 8.dp,
                        equalizeWhenSingleRow = false,
                    ) {
                        Button(
                            onClick = onToggleMicMute,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isMicMuted) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                                contentColor = if (isMicMuted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (isMicMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isMicMuted) "Muted" else "Mute",
                                style = RelayTextTokens.labelLg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Button(
                            onClick = onToggleSpeaker,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSpeakerOn) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                                contentColor = if (isSpeakerOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (isSpeakerOn) Icons.AutoMirrored.Outlined.VolumeUp else Icons.Outlined.Hearing,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isSpeakerOn) "Speaker" else "Earpiece",
                                style = RelayTextTokens.labelLg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Button(
                            onClick = onEndCall,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CallEnd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "End Call",
                                style = RelayTextTokens.labelLg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onTakeOverCall,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1.3f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhoneInTalk,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Take Over Call",
                                style = RelayTextTokens.labelLg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = onEndCall,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CallEnd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "End Call",
                                style = RelayTextTokens.labelLg,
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
}
}

@Composable
private fun AiHandoffTakeoverOverlay(
    participant: CallParticipantSummary,
    durationText: String,
    aiState: AiCallSessionState,
    onAcceptHandoff: () -> Unit,
    onDeclineHandoff: () -> Unit,
    onEndCall: () -> Unit,
) {
    val pulse by rememberInfiniteTransition(label = "handoff_ring").animateFloat(
        initialValue = 1f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "handoff_scale",
    )
    val lastCallerLine = remember(aiState.transcript) {
        aiState.transcript.lastOrNull { it.speaker == TranscriptSpeaker.CALLER }?.text
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .relayTopBarInsets()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin, vertical = 24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Urgent Handoff • ${aiState.activePreset.label} mode",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier.size(164.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(144.dp)
                            .graphicsLayer {
                                scaleX = pulse
                                scaleY = pulse
                            }
                            .clip(CircleShape)
                            .background(RelayTheme.colors.successContainer.copy(alpha = 0.7f))
                            .border(2.dp, RelayTheme.colors.success.copy(alpha = 0.45f), CircleShape),
                    )
                    Surface(
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                        shadowElevation = 6.dp,
                        modifier = Modifier.size(112.dp),
                    ) {
                        Box(
                            modifier = Modifier.padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            RelayAvatar(
                                photoUri = participant.photoUri,
                                name = participant.displayName,
                                size = 104.dp,
                                borderColor = null,
                            )
                        }
                    }
                }

                Text(
                    text = aiState.handoffCallerLabel?.takeIf { it.isNotBlank() } ?: participant.displayName,
                    style = RelayTextTokens.displayLgMobile,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${participant.phoneNumber} • $durationText",
                    style = RelayTextTokens.monoMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Why AI is ringing you:",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = aiState.handoffReason ?: "Caller requested to speak with you urgently.",
                            style = RelayTextTokens.bodyLg,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!lastCallerLine.isNullOrBlank()) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            Text(
                                text = "Caller: \"$lastCallerLine\"",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onAcceptHandoff,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RelayTheme.colors.success,
                        contentColor = RelayTheme.colors.onSuccess,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhoneInTalk,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Take Over Call",
                        style = RelayTextTokens.titleMd,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDeclineHandoff,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1.2f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = "Keep AI Handling",
                            style = RelayTextTokens.labelLg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = onEndCall,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CallEnd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "End Call",
                            style = RelayTextTokens.labelLg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PhonexaAiInCallSheetContent(
    aiState: AiCallSessionState,
    indicState: IndicModelState,
    onToggleCaptions: (Boolean) -> Unit,
    onToggleGroqRescue: (Boolean) -> Unit,
    onToggleIndicHindi: (Boolean) -> Unit,
    onHandOverToAi: () -> Unit,
    onDismiss: () -> Unit,
) {
    val captionsOn = aiState.mode == AiCallMode.CAPTIONS_ONLY
    val ctx = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(38.dp),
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
                text = "CallPilot AI",
                style = RelayTextTokens.headlineMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        // Live Captions toggle card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Subtitles,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live Captions & Slot Warnings",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Live phone captions via CallPilot Call Bridge (flags OTP/IFSC/PIN)",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = captionsOn,
                    onCheckedChange = onToggleCaptions,
                )
            }
        }

        // Live Groq & Indic-HI toggles
        com.callpilot.phone.ui.components.RelayFlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            LiveEngineToggleChip(
                label = "Groq Rescue",
                enabled = aiState.useGroqRescue,
                onClick = { onToggleGroqRescue(!aiState.useGroqRescue) },
            )
            IndicEngineChip(
                indicState = indicState,
                useIndicHindi = aiState.useIndicHindi,
                readyLabel = "IndicConformer-HI",
                installLabel = "Download IndicConformer-HI",
                onToggleIndicHindi = onToggleIndicHindi,
                onStartDownload = { IndicConformerManager.startDownload(ctx) },
            )
        }

        aiState.errorBanner?.let { err ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (captionsOn || aiState.transcript.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (aiState.transcript.isEmpty()) {
                        item(key = "listening") {
                            Text(
                                text = "Listening for caller speech...",
                                style = RelayTextTokens.bodyMd,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                    items(aiState.transcript, key = { it.id }) { entry ->
                        TranscriptBubble(entry)
                    }
                }
            }
        }

        // Hand Over Call to AI mid-call
        Button(
            onClick = {
                onHandOverToAi()
                onDismiss()
            },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Hand Over Call to AI",
                style = RelayTextTokens.labelLg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LiveEngineToggleChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (enabled) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
            Text(
                text = "$label: ${if (enabled) "ON" else "OFF"}",
                style = RelayTextTokens.labelSm,
                color = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun IndicEngineChip(
    indicState: IndicModelState,
    useIndicHindi: Boolean,
    readyLabel: String,
    installLabel: String,
    onToggleIndicHindi: (Boolean) -> Unit,
    onStartDownload: () -> Unit,
) {
    when (indicState) {
        is IndicModelState.Ready -> LiveEngineToggleChip(
            label = readyLabel,
            enabled = useIndicHindi,
            onClick = { onToggleIndicHindi(!useIndicHindi) },
        )
        is IndicModelState.Downloading -> {
            val pctText = if (indicState.totalBytes > 0L) {
                val pct = ((indicState.bytesRead * 100L) / indicState.totalBytes).coerceIn(0L, 100L)
                "Downloading $pct%"
            } else {
                "Downloading..."
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = "$readyLabel ($pctText)",
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        is IndicModelState.Error, IndicModelState.NotInstalled -> {
            Surface(
                onClick = {
                    onStartDownload()
                    if (!useIndicHindi) onToggleIndicHindi(true)
                },
                shape = CircleShape,
                color = if (indicState is IndicModelState.Error) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                } else {
                    RelayTheme.colors.surfaceContainerLowest
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = if (indicState is IndicModelState.Error) "$readyLabel (Retry)" else installLabel,
                    style = RelayTextTokens.labelSm,
                    color = if (indicState is IndicModelState.Error) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
fun TranscriptBubble(entry: AiTranscriptEntry) {
    when (entry.speaker) {
        TranscriptSpeaker.SYSTEM -> {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = entry.text,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        TranscriptSpeaker.WHISPER -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(0.86f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = entry.text,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        TranscriptSpeaker.AI -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = entry.routeBadge ?: "AI",
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth(0.88f),
                ) {
                    Text(
                        text = entry.text,
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        TranscriptSpeaker.CALLER -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = buildString {
                            append("Caller")
                            entry.routeBadge?.let { append(" • $it") }
                            entry.latencyMs?.let { append(" • ${it}ms") }
                            entry.snrDb?.let { append(" • SNR ${it}dB") }
                        },
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (entry.slotFlags.isNotEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(0.90f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = entry.text,
                            style = RelayTextTokens.bodyMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (entry.slotFlags.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Verify unconfirmed code/digits: ${entry.slotFlags.joinToString(", ")}",
                                        style = RelayTextTokens.labelSm.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelfCallVoiceTranscriptBubble(
    entry: AiTranscriptEntry,
    assistantName: String,
    voiceLabel: String,
) {
    when (entry.speaker) {
        TranscriptSpeaker.WHISPER -> Unit
        TranscriptSpeaker.SYSTEM -> {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = entry.text,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        TranscriptSpeaker.AI -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "$assistantName • $voiceLabel",
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(0.88f),
                ) {
                    Text(
                        text = entry.text,
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
        TranscriptSpeaker.CALLER -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = buildString {
                        append("You (Voice)")
                        entry.latencyMs?.let { append(" • ${it}ms") }
                    },
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(0.84f),
                ) {
                    Text(
                        text = entry.text,
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}
