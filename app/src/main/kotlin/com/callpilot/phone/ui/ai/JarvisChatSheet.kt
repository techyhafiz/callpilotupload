package com.callpilot.phone.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiCallerGroup
import com.callpilot.phone.ai.AiCommandAndSummaryClient
import com.callpilot.phone.ai.AiPersonaProfile
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.FeedbackVote
import com.callpilot.phone.ai.JarvisChatMessage
import com.callpilot.phone.ai.JarvisQuickAction
import com.callpilot.phone.ai.JarvisRichCard
import com.callpilot.phone.ai.ListedContactCandidate
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal val QUICK_STARTER_PROMPTS = listOf(
    "Daily briefing",
    "Show missed calls",
    "List all contacts having College as last name",
    "If Ayush calls in evening tell him I'm at football",
    "Schedule AI call to Mom at 8 PM to check dinner",
)

internal data class JarvisSlashCommand(
    val command: String,
    val description: String,
    val prefill: String,
    val sendImmediately: Boolean = false,
)

internal val SLASH_COMMANDS = listOf(
    JarvisSlashCommand("/group", "List contacts or manage caller groups", "List all contacts having "),
    JarvisSlashCommand("/persona", "Create, edit, or switch AI persona", "Create a new persona called "),
    JarvisSlashCommand("/brief", "Daily CallPilot briefing & stats", "/brief", sendImmediately = true),
    JarvisSlashCommand("/missed", "Recent missed calls with 1-tap Call Back", "/missed", sendImmediately = true),
    JarvisSlashCommand("/train", "Teach Jarvis a permanent rule or preference", "/train "),
    JarvisSlashCommand("/alias", "Map nickname (e.g. Papa = Ramesh)", "/alias "),
    JarvisSlashCommand("/call", "Place a direct phone call", "/call "),
    JarvisSlashCommand("/aicall", "Send Jarvis on an outbound AI call", "/aicall "),
    JarvisSlashCommand("/sms", "Draft an SMS for any contact", "/sms "),
    JarvisSlashCommand("/wa", "Draft a WhatsApp message", "/wa "),
    JarvisSlashCommand("/schedule", "Schedule a future outbound AI call", "Schedule AI call to "),
    JarvisSlashCommand("/calls", "Search AI call logs & summaries", "/calls "),
    JarvisSlashCommand("/transcript", "Read full AI call transcript", "/transcript "),
    JarvisSlashCommand("/shield", "Toggle Unknown / Hidden / 140 spam shield", "/shield 140 on"),
    JarvisSlashCommand("/block", "Block a contact or spam number", "/block "),
    JarvisSlashCommand("/rules", "Inspect active rules, training & schedules", "/rules", sendImmediately = true),
    JarvisSlashCommand("/mode", "Switch phone screening mode", "/mode "),
)

@Composable
fun JarvisInlineChatCard(
    assistantName: String,
    activeMode: AssistantMode,
    messages: List<JarvisChatMessage>,
    inputText: String,
    isBusy: Boolean,
    isListening: Boolean,
    voiceNotice: String?,
    onInputChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onMicClick: () -> Unit,
    onExpandChat: () -> Unit,
    modifier: Modifier = Modifier,
    addressOwnerAs: String = "Sir",
    pendingSchedulesCount: Int = 0,
    attentionCount: Int = 0,
    groupsCount: Int = 0,
    memoriesCount: Int = 0,
    callerGroups: List<AiCallerGroup> = emptyList(),
    onQuickAction: (JarvisQuickAction) -> Unit = {},
    onAssignSelectedContacts: (groupName: String, selected: List<ListedContactCandidate>) -> Unit = { _, _ -> },
    trainingRulesCount: Int = 0,
    aliasesCount: Int = 0,
    onOpenTraining: () -> Unit = {},
    onFeedbackVote: (messageId: Long, vote: FeedbackVote) -> Unit = { _, _ -> },
    onTeachMessage: (JarvisChatMessage) -> Unit = {},
    onCopyMessage: (String) -> Unit = {},
) {
    val cleanAssistant = assistantName.ifBlank { "Jarvis" }
    val statusLine = when {
        isListening -> "Listening..."
        isBusy -> "Thinking..."
        !voiceNotice.isNullOrBlank() -> voiceNotice
        else -> buildString {
            append("${activeMode.label} • $pendingSchedulesCount sched • $groupsCount groups")
            val trainedTotal = trainingRulesCount + aliasesCount
            if (trainedTotal > 0) append(" • $trainedTotal trained")
        }
    }
    val greeting = remember(addressOwnerAs) {
        AiCommandAndSummaryClient.timeOfDayGreetingIst(addressOwnerAs)
    }
    val recentMessages = remember(messages) { messages.takeLast(3) }
    val previewScrollState = rememberScrollState()
    var slashMenuOpen by remember { mutableStateOf(false) }
    val showSlashPalette = slashMenuOpen || inputText.startsWith("/")

    LaunchedEffect(recentMessages.size, isBusy) {
        if (previewScrollState.maxValue > 0) {
            previewScrollState.scrollTo(previewScrollState.maxValue)
        }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 1.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cleanAssistant,
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = statusLine,
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        onClick = onOpenTraining,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Psychology,
                                contentDescription = "Train Jarvis",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Train",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Surface(
                        onClick = onExpandChat,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OpenInFull,
                                contentDescription = "Open full Jarvis chat",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Chat",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            // Compact live preview window (max height avoids infinity constraint inside LazyColumn)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 185.dp)
                    .verticalScroll(previewScrollState)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (recentMessages.isEmpty()) {
                    JarvisChatBubbleRow(
                        messageId = 0L,
                        isUser = false,
                        assistantName = cleanAssistant,
                        text = "$greeting. All systems ready — ${if (attentionCount > 0) "$attentionCount calls need attention, " else ""}$memoriesCount rules & $pendingSchedulesCount scheduled.",
                        actionBadges = emptyList(),
                        listedContacts = emptyList(),
                        quickActions = emptyList(),
                        richCards = emptyList(),
                        toolTrace = emptyList(),
                        feedbackVote = FeedbackVote.NONE,
                        replyToPrompt = null,
                        isError = false,
                        timestampLabel = null,
                        showAvatar = false,
                        callerGroups = callerGroups,
                        onQuickAction = onQuickAction,
                        onAssignSelectedContacts = onAssignSelectedContacts,
                        onFeedbackVote = onFeedbackVote,
                        onTeachMessage = {},
                        onCopyMessage = onCopyMessage,
                        onRetryPrompt = onSend,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_STARTER_PROMPTS.forEach { chipPrompt ->
                            Surface(
                                onClick = { onSend(chipPrompt) },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                            ) {
                                Text(
                                    text = chipPrompt,
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                } else {
                    recentMessages.forEach { msg ->
                        JarvisChatBubbleRow(
                            messageId = msg.id,
                            isUser = msg.isUser,
                            assistantName = cleanAssistant,
                            text = msg.text,
                            actionBadges = msg.actionBadges,
                            listedContacts = if (msg.listedContacts.isEmpty()) emptyList() else msg.listedContacts.take(4),
                            quickActions = msg.quickActions,
                            richCards = msg.richCards,
                            toolTrace = msg.toolTrace,
                            feedbackVote = msg.feedbackVote,
                            replyToPrompt = msg.replyToPrompt,
                            isError = msg.isError,
                            timestampLabel = null,
                            showAvatar = false,
                            callerGroups = callerGroups,
                            onQuickAction = onQuickAction,
                            onAssignSelectedContacts = onAssignSelectedContacts,
                            onFeedbackVote = onFeedbackVote,
                            onTeachMessage = { onTeachMessage(msg) },
                            onCopyMessage = onCopyMessage,
                            onRetryPrompt = onSend,
                        )
                    }
                    if (isBusy) {
                        JarvisTypingBubble(assistantName = cleanAssistant)
                    }
                }
            }

            if (showSlashPalette) {
                JarvisSlashCommandPalette(
                    inputText = inputText,
                    onSelectCommand = { cmd ->
                        slashMenuOpen = false
                        if (cmd.sendImmediately) {
                            onInputChange("")
                            onSend(cmd.prefill)
                        } else {
                            onInputChange(cmd.prefill)
                        }
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            JarvisComposerBar(
                assistantName = cleanAssistant,
                inputText = inputText,
                isBusy = isBusy,
                isListening = isListening,
                onInputChange = {
                    onInputChange(it)
                    if (!it.startsWith("/")) slashMenuOpen = false
                },
                onSend = {
                    slashMenuOpen = false
                    onSend(inputText)
                },
                onMicClick = onMicClick,
                showSlashButton = true,
                onToggleSlashMenu = { slashMenuOpen = !slashMenuOpen },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun JarvisFullChatSheetContent(
    assistantName: String,
    ownerName: String,
    activeMode: AssistantMode,
    messages: List<JarvisChatMessage>,
    inputText: String,
    isBusy: Boolean,
    isListening: Boolean,
    voiceNotice: String?,
    onInputChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onMicClick: () -> Unit,
    onClearChat: () -> Unit,
    onDismiss: () -> Unit,
    addressOwnerAs: String = "Sir",
    personas: List<AiPersonaProfile> = listOf(AiVaultStore.DEFAULT_JARVIS_PERSONA),
    activePersonaId: String = AiVaultStore.DEFAULT_JARVIS_PERSONA_ID,
    callerGroups: List<AiCallerGroup> = emptyList(),
    pendingSchedulesCount: Int = 0,
    attentionCount: Int = 0,
    memoriesCount: Int = 0,
    voiceRepliesEnabled: Boolean = false,
    onToggleVoiceReplies: () -> Unit = {},
    onSwitchPersona: (String) -> Unit = {},
    onQuickAction: (JarvisQuickAction) -> Unit = {},
    onAssignSelectedContacts: (groupName: String, selected: List<ListedContactCandidate>) -> Unit = { _, _ -> },
    trainingRulesCount: Int = 0,
    aliasesCount: Int = 0,
    onOpenTraining: () -> Unit = {},
    onFeedbackVote: (messageId: Long, vote: FeedbackVote) -> Unit = { _, _ -> },
    onTeachMessage: (JarvisChatMessage) -> Unit = {},
    onCopyMessage: (String) -> Unit = {},
) {
    val cleanAssistant = assistantName.ifBlank { "Jarvis" }
    val cleanOwner = ownerName.ifBlank { "Owner" }
    val listState = rememberLazyListState()
    var showPersonaBar by remember { mutableStateOf(false) }
    var slashMenuOpen by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val showSlashPalette = slashMenuOpen || inputText.startsWith("/")
    val briefingGreeting = remember(addressOwnerAs) {
        AiCommandAndSummaryClient.timeOfDayGreetingIst(addressOwnerAs)
    }

    LaunchedEffect(messages.size, isBusy) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size) // +1 for briefing item at index 0
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.94f)
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Curated Light Header with Persona Switcher + Train Studio + Voice Read-back + New Chat
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Surface(
                    onClick = { showPersonaBar = !showPersonaBar },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = cleanAssistant,
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Icon(
                            imageVector = Icons.Outlined.ExpandMore,
                            contentDescription = "Switch persona",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = when {
                        isListening -> "Listening to $cleanOwner..."
                        isBusy -> "$cleanAssistant is thinking..."
                        !voiceNotice.isNullOrBlank() -> voiceNotice
                        else -> "${activeMode.label} mode • Spoken to $cleanOwner as $addressOwnerAs"
                    },
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                )
            }
            Surface(
                onClick = onOpenTraining,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Psychology,
                        contentDescription = "Train Jarvis",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (trainingRulesCount + aliasesCount > 0) "Train (${trainingRulesCount + aliasesCount})" else "Train",
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(
                onClick = onToggleVoiceReplies,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = if (voiceRepliesEnabled) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                    contentDescription = "Toggle voice replies",
                    tint = if (voiceRepliesEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (messages.isNotEmpty()) {
                Surface(
                    onClick = { showClearConfirm = true },
                    shape = CircleShape,
                    color = RelayTheme.colors.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "New chat",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "New chat",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                containerColor = MaterialTheme.colorScheme.surface,
                title = {
                    Text(
                        text = "Start a new chat?",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                text = {
                    Text(
                        text = "This clears the current conversation with $cleanAssistant. Saved Memory rules and Training instructions will stay intact.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showClearConfirm = false
                            onClearChat()
                        },
                    ) {
                        Text("Clear chat", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirm = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        // Expandable Persona Switcher Bar
        if (showPersonaBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RelayTheme.colors.surfaceContainerLow)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                personas.forEach { p ->
                    val sel = p.id == activePersonaId
                    Surface(
                        onClick = {
                            onSwitchPersona(p.id)
                            showPersonaBar = false
                        },
                        shape = CircleShape,
                        color = if (sel) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                    ) {
                        Text(
                            text = if (p.isLockedDefault) "${p.name} • Default" else p.name,
                            style = RelayTextTokens.labelSm,
                            color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
                Surface(
                    onClick = {
                        onInputChange("Create a new persona called ")
                        showPersonaBar = false
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "+ New Persona",
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surface),
            contentPadding = PaddingValues(horizontal = RelayDimens.pageMargin, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live Smart Briefing Card
            item(key = "live_smart_briefing") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = briefingGreeting,
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                onClick = { onSend("/brief") },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLowest,
                            ) {
                                Text(
                                    text = "Brief me",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BriefingPill("${activeMode.label} mode")
                            BriefingPill("$pendingSchedulesCount scheduled")
                            if (attentionCount > 0) {
                                BriefingPill("$attentionCount urgent", urgent = true)
                            }
                            BriefingPill("${callerGroups.size} groups • $memoriesCount rules")
                            if (trainingRulesCount + aliasesCount > 0) {
                                BriefingPill("$trainingRulesCount trained • $aliasesCount aliases")
                            }
                        }
                    }
                }
            }

            if (messages.isEmpty()) {
                item(key = "welcome_bubble") {
                    JarvisChatBubbleRow(
                        messageId = 0L,
                        isUser = false,
                        assistantName = cleanAssistant,
                        text = "At your service, $addressOwnerAs. Ask me about missed calls or AI transcripts, place/schedule calls, draft SMS or WhatsApp messages, manage caller shields & groups, or tap Train to teach me your preferences.",
                        actionBadges = emptyList(),
                        listedContacts = emptyList(),
                        quickActions = listOf(
                            JarvisQuickAction("Daily Briefing", "SEND_PROMPT", payload = "/brief"),
                            JarvisQuickAction("Missed Calls", "SEND_PROMPT", payload = "/missed"),
                            JarvisQuickAction("Open Training", "OPEN_TRAINING"),
                        ),
                        richCards = emptyList(),
                        toolTrace = emptyList(),
                        feedbackVote = FeedbackVote.NONE,
                        replyToPrompt = null,
                        isError = false,
                        timestampLabel = null,
                        showAvatar = true,
                        callerGroups = callerGroups,
                        onQuickAction = onQuickAction,
                        onAssignSelectedContacts = onAssignSelectedContacts,
                        onFeedbackVote = onFeedbackVote,
                        onTeachMessage = {},
                        onCopyMessage = onCopyMessage,
                        onRetryPrompt = onSend,
                    )
                }
                item(key = "welcome_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QUICK_STARTER_PROMPTS.forEach { chipPrompt ->
                            Surface(
                                onClick = { onSend(chipPrompt) },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            ) {
                                Text(
                                    text = chipPrompt,
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val timeLabel = remember(msg.timestampMs) {
                        SimpleDateFormat("h:mm a", Locale.ENGLISH).apply {
                            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                        }.format(Date(msg.timestampMs))
                    }
                    JarvisChatBubbleRow(
                        messageId = msg.id,
                        isUser = msg.isUser,
                        assistantName = cleanAssistant,
                        text = msg.text,
                        actionBadges = msg.actionBadges,
                        listedContacts = msg.listedContacts,
                        quickActions = msg.quickActions,
                        richCards = msg.richCards,
                        toolTrace = msg.toolTrace,
                        feedbackVote = msg.feedbackVote,
                        replyToPrompt = msg.replyToPrompt,
                        isError = msg.isError,
                        timestampLabel = timeLabel,
                        showAvatar = true,
                        callerGroups = callerGroups,
                        onQuickAction = onQuickAction,
                        onAssignSelectedContacts = onAssignSelectedContacts,
                        onFeedbackVote = onFeedbackVote,
                        onTeachMessage = { onTeachMessage(msg) },
                        onCopyMessage = onCopyMessage,
                        onRetryPrompt = onSend,
                    )
                }
            }
            if (isBusy) {
                item(key = "typing_indicator") {
                    JarvisTypingBubble(assistantName = cleanAssistant)
                }
            }
        }

        // Quick Command Palette (`/`)
        if (showSlashPalette) {
            JarvisSlashCommandPalette(
                inputText = inputText,
                onSelectCommand = { cmd ->
                    slashMenuOpen = false
                    if (cmd.sendImmediately) {
                        onInputChange("")
                        onSend(cmd.prefill)
                    } else {
                        onInputChange(cmd.prefill)
                    }
                },
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        JarvisComposerBar(
            assistantName = cleanAssistant,
            inputText = inputText,
            isBusy = isBusy,
            isListening = isListening,
            onInputChange = {
                onInputChange(it)
                if (!it.startsWith("/")) slashMenuOpen = false
            },
            onSend = {
                slashMenuOpen = false
                onSend(inputText)
            },
            onMicClick = onMicClick,
            showSlashButton = true,
            onToggleSlashMenu = { slashMenuOpen = !slashMenuOpen },
            modifier = Modifier
                .fillMaxWidth()
                .background(RelayTheme.colors.surfaceContainerLowest)
                .padding(horizontal = RelayDimens.pageMargin, vertical = 10.dp),
        )
    }
}

@Composable
internal fun JarvisSlashCommandPalette(
    inputText: String,
    onSelectCommand: (JarvisSlashCommand) -> Unit,
) {
    val filterTerm = inputText.trim().lowercase()
    val filtered = remember(filterTerm) {
        if (!filterTerm.startsWith("/") || filterTerm == "/") {
            SLASH_COMMANDS
        } else {
            val hits = SLASH_COMMANDS.filter {
                it.command.startsWith(filterTerm) ||
                    it.command.contains(filterTerm.removePrefix("/")) ||
                    it.description.lowercase().contains(filterTerm.removePrefix("/"))
            }
            if (hits.isNotEmpty()) hits else SLASH_COMMANDS
        }
    }
    Surface(
        color = RelayTheme.colors.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = RelayDimens.pageMargin, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filtered.forEach { cmd ->
                Surface(
                    onClick = { onSelectCommand(cmd) },
                    shape = RoundedCornerShape(12.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(
                            text = cmd.command,
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = cmd.description,
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BriefingPill(text: String, urgent: Boolean = false) {
    Surface(
        shape = CircleShape,
        color = if (urgent) MaterialTheme.colorScheme.errorContainer else RelayTheme.colors.surfaceContainerLowest,
    ) {
        Text(
            text = text,
            style = RelayTextTokens.labelSm,
            color = if (urgent) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun JarvisChatBubbleRow(
    messageId: Long,
    isUser: Boolean,
    assistantName: String,
    text: String,
    actionBadges: List<String>,
    listedContacts: List<ListedContactCandidate>,
    quickActions: List<JarvisQuickAction>,
    richCards: List<JarvisRichCard>,
    toolTrace: List<String>,
    feedbackVote: FeedbackVote,
    replyToPrompt: String?,
    isError: Boolean,
    timestampLabel: String?,
    showAvatar: Boolean,
    callerGroups: List<AiCallerGroup>,
    onQuickAction: (JarvisQuickAction) -> Unit,
    onAssignSelectedContacts: (groupName: String, selected: List<ListedContactCandidate>) -> Unit,
    onFeedbackVote: (messageId: Long, vote: FeedbackVote) -> Unit,
    onTeachMessage: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onRetryPrompt: (String) -> Unit,
) {
    val selectedIndices = remember(listedContacts) { mutableStateListOf<Int>() }
    val targetGroupOptions = remember(callerGroups) {
        (callerGroups.map { it.name } + listOf("College", "Family", "Faculties", "Friends"))
            .distinctBy { it.lowercase() }
    }
    var chosenGroup by remember(targetGroupOptions) { mutableStateOf(targetGroupOptions.firstOrNull() ?: "College") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isUser && showAvatar) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(26.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = assistantName,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }

        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 325.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (!isUser && toolTrace.isNotEmpty()) {
                Text(
                    text = "Tools: ${toolTrace.joinToString(" • ")}",
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                shape = if (isUser) {
                    RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                } else {
                    RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                },
                color = when {
                    isUser -> MaterialTheme.colorScheme.primary
                    isError -> MaterialTheme.colorScheme.errorContainer
                    else -> RelayTheme.colors.surfaceContainerLow
                },
            ) {
                Text(
                    text = text,
                    style = RelayTextTokens.bodyMd,
                    color = when {
                        isUser -> MaterialTheme.colorScheme.onPrimary
                        isError -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }

            // Structured Agentic Rich Cards (Call Log, Briefing, Transcript, Draft Message, Confirmation Gate)
            if (richCards.isNotEmpty()) {
                richCards.forEach { card ->
                    JarvisRichCardView(
                        card = card,
                        messageId = messageId,
                        onQuickAction = onQuickAction,
                    )
                }
            }

            // Tappable Numbered Contact Cards inside Jarvis reply
            if (listedContacts.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Tap contacts to select, or type numbers (e.g. 1-5, 7):",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        listedContacts.forEach { c ->
                            val picked = c.index in selectedIndices
                            Surface(
                                onClick = {
                                    if (picked) selectedIndices.remove(c.index) else selectedIndices.add(c.index)
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (picked) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (picked) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                                        modifier = Modifier.size(22.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (picked) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            } else {
                                                Text(
                                                    text = "${c.index}",
                                                    style = RelayTextTokens.labelSm,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = c.name,
                                            style = RelayTextTokens.labelMd,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = c.phoneNumber,
                                            style = RelayTextTokens.monoSm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedIndices.isNotEmpty()) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                targetGroupOptions.forEach { gName ->
                                    val activeG = chosenGroup.equals(gName, ignoreCase = true)
                                    Surface(
                                        onClick = { chosenGroup = gName },
                                        shape = CircleShape,
                                        color = if (activeG) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                                    ) {
                                        Text(
                                            text = gName,
                                            style = RelayTextTokens.labelSm,
                                            color = if (activeG) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                            Surface(
                                onClick = {
                                    val picks = listedContacts.filter { it.index in selectedIndices }
                                    if (picks.isNotEmpty()) {
                                        onAssignSelectedContacts(chosenGroup, picks)
                                        selectedIndices.clear()
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.GroupAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Add ${selectedIndices.size} to $chosenGroup",
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (actionBadges.isNotEmpty()) {
                com.callpilot.phone.ui.components.RelayFlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                ) {
                    actionBadges.forEach { badge ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = badge,
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            if (quickActions.isNotEmpty()) {
                com.callpilot.phone.ui.components.RelayFlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                ) {
                    quickActions.forEach { qa ->
                        Surface(
                            onClick = { onQuickAction(qa) },
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = qa.label,
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            if (!isUser && messageId > 0L) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            onFeedbackVote(
                                messageId,
                                if (feedbackVote == FeedbackVote.UP) FeedbackVote.NONE else FeedbackVote.UP,
                            )
                        },
                        shape = CircleShape,
                        color = if (feedbackVote == FeedbackVote.UP) Color(0xFFE0F2F1) else RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ThumbUp,
                                contentDescription = "Helpful",
                                tint = if (feedbackVote == FeedbackVote.UP) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            onFeedbackVote(
                                messageId,
                                if (feedbackVote == FeedbackVote.DOWN) FeedbackVote.NONE else FeedbackVote.DOWN,
                            )
                        },
                        shape = CircleShape,
                        color = if (feedbackVote == FeedbackVote.DOWN) Color(0xFFFEE2E2) else RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ThumbDown,
                                contentDescription = "Needs improvement",
                                tint = if (feedbackVote == FeedbackVote.DOWN) Color(0xFFB91C1C) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Surface(
                        onClick = onTeachMessage,
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Psychology,
                                contentDescription = "Teach Jarvis",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Teach",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Surface(
                        onClick = { onCopyMessage(text) },
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy reply",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (!replyToPrompt.isNullOrBlank()) {
                        Surface(
                            onClick = { onRetryPrompt(replyToPrompt) },
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "Re-run prompt",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (!timestampLabel.isNullOrBlank()) {
                Text(
                    text = if (isUser) "You • $timestampLabel" else "$assistantName • $timestampLabel",
                    style = RelayTextTokens.labelSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun JarvisTypingBubble(assistantName: String) {
    Surface(
        shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
        color = RelayTheme.colors.surfaceContainerLow,
    ) {
        Text(
            text = "$assistantName is thinking...",
            style = RelayTextTokens.bodySm,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun JarvisComposerBar(
    assistantName: String,
    inputText: String,
    isBusy: Boolean,
    isListening: Boolean,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onMicClick: () -> Unit,
    showSlashButton: Boolean,
    onToggleSlashMenu: () -> Unit,
    modifier: Modifier = Modifier,
    showMicButton: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSlashButton) {
            Surface(
                onClick = onToggleSlashMenu,
                shape = CircleShape,
                color = RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "/",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (inputText.isEmpty()) {
                    Text(
                        text = "Message $assistantName or tap / for commands...",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = inputText,
                    onValueChange = onInputChange,
                    maxLines = 3,
                    textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank() && !isBusy) onSend()
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (showMicButton) {
            Surface(
                onClick = onMicClick,
                shape = CircleShape,
                color = if (isListening) MaterialTheme.colorScheme.error else RelayTheme.colors.surfaceContainerLow,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Speak command",
                        tint = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Surface(
            onClick = onSend,
            enabled = inputText.isNotBlank() && !isBusy,
            shape = CircleShape,
            color = if (inputText.isNotBlank() && !isBusy) {
                MaterialTheme.colorScheme.primary
            } else {
                RelayTheme.colors.surfaceContainerLow
            },
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "Send to Jarvis",
                    tint = if (inputText.isNotBlank() && !isBusy) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
