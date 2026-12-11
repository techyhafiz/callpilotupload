package com.callpilot.phone.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Widgets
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.ui.ai.AiMicWavTestBenchSheetContent
import com.callpilot.phone.ui.ai.AiSetupAndPersonaSheetContent
import com.callpilot.phone.ui.ai.GeminiVoicePickerSheetContent
import com.callpilot.phone.ui.ai.PersonaStudioSheetContent
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

data class SettingsUiSnapshot(
    val isDefaultDialer: Boolean = false,
    val hasCallScreeningRole: Boolean = false,
    val block140Telemarketers: Boolean = false,
    val blockUnknownNumbers: Boolean = false,
    val blockHiddenNumbers: Boolean = false,
    val showHomeActionInbox: Boolean = true,
    val showHomeFavorites: Boolean = true,
    val showJarvisModeBar: Boolean = true,
    val openDialPadAtLaunch: Boolean = false,
    val groupSubsequentCalls: Boolean = true,
    val showCallConfirmation: Boolean = false,
    val disableSwipeToAnswer: Boolean = false,
    val alwaysShowFullscreen: Boolean = false,
    val maxRingtoneVolumeIncoming: Boolean = false,
    val vibrateOnConnect: Boolean = false,
    val vibrateOnDisconnect: Boolean = false,
    val dialpadVibration: Boolean = true,
    val dialpadBeeps: Boolean = true,
    val disableProximitySensor: Boolean = false,
    val callVolumeHeartbeat: Boolean = false,
    val formatPhoneNumbers: Boolean = true,
    val startNameWithSurname: Boolean = false,
    val showFrequentContactsShortcuts: Boolean = true,
    val onContactClickLabel: String = "Call contact",
    val contactNameFormatLabel: String = "Default",
    val defaultContactAccountLabel: String = "Device",
    val googleSyncSummary: String = "Tap to link Google account",
    val aiDictionaryCount: Int = 0,
    val languageLabel: String = "English",
    val showAppLanguageRow: Boolean = false,
    val showUseEnglishToggle: Boolean = false,
    val useEnglish: Boolean = false,
    val canLaunchCallingAccounts: Boolean = false,
)

enum class SettingsGroupPage(
    val pageTitle: String,
    val pageSubtitle: String,
) {
    ROOT(
        pageTitle = "Settings",
        pageSubtitle = "Choose a group to manage CallPilot",
    ),
    JARVIS_PERSONAS(
        pageTitle = "Jarvis & Personas",
        pageSubtitle = "Active persona, voice, dictionary, home cards & widgets",
    ),
    AI_ENGINES(
        pageTitle = "AI Engines & Call Bridge",
        pageSubtitle = "API keys, Wireless Call Bridge, offline Hindi STT & tests",
    ),
    SPAM_BLOCKING(
        pageTitle = "Spam & Call Blocking",
        pageSubtitle = "Caller ID shield, auto-reject filters & blocklist",
    ),
    CALLING_DIALER(
        pageTitle = "Calling, Dialer & Recordings",
        pageSubtitle = "Default phone app, call recording, speed dial & audio",
    ),
    CONTACTS_BACKUP(
        pageTitle = "Contacts, Sync & Backups",
        pageSubtitle = "Contact display, Google sync, language & VCF/JSON backups",
    ),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhonexaSettingsScreen(
    snapshot: SettingsUiSnapshot,
    onBack: () -> Unit,
    onSetDefaultDialer: () -> Unit,
    onEnableCallScreening: () -> Unit,
    onOpenCallingAccounts: () -> Unit,
    onToggleBlock140: (Boolean) -> Unit,
    onToggleBlockUnknown: (Boolean) -> Unit,
    onToggleBlockHidden: (Boolean) -> Unit,
    onOpenManageBlocked: () -> Unit,
    onToggleShowHomeActionInbox: (Boolean) -> Unit,
    onToggleShowHomeFavorites: (Boolean) -> Unit,
    onToggleShowJarvisModeBar: (Boolean) -> Unit,
    onToggleOpenDialpadAtLaunch: (Boolean) -> Unit,
    onToggleGroupSubsequentCalls: (Boolean) -> Unit,
    onToggleShowCallConfirmation: (Boolean) -> Unit,
    onToggleDisableSwipeToAnswer: (Boolean) -> Unit,
    onToggleAlwaysShowFullscreen: (Boolean) -> Unit,
    onToggleMaxVolumeIncoming: (Boolean) -> Unit,
    onToggleVibrateOnConnect: (Boolean) -> Unit,
    onToggleVibrateOnDisconnect: (Boolean) -> Unit,
    onToggleDialpadVibration: (Boolean) -> Unit,
    onToggleDialpadBeeps: (Boolean) -> Unit,
    onToggleDisableProximity: (Boolean) -> Unit,
    onToggleCallVolumeHeartbeat: (Boolean) -> Unit,
    onToggleFormatPhoneNumbers: (Boolean) -> Unit,
    onToggleStartNameWithSurname: (Boolean) -> Unit,
    onToggleFrequentShortcuts: (Boolean) -> Unit,
    onPickOnContactClick: () -> Unit,
    onPickContactNameFormat: () -> Unit,
    onPickDefaultContactAccount: () -> Unit,
    onSyncGoogleContacts: () -> Unit,
    onOpenSpeedDial: () -> Unit,
    onOpenCallRecordingSetup: () -> Unit,
    onOpenSavedRecordings: () -> Unit,
    onOpenAiDictionary: () -> Unit,
    onExportContacts: () -> Unit,
    onImportContacts: () -> Unit,
    onExportCallHistory: () -> Unit,
    onImportCallHistory: () -> Unit,
    onOpenDateTimeFormat: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onToggleUseEnglish: (Boolean) -> Unit,
    onPinJarvisWidget: () -> Unit,
    onPinInboxWidget: () -> Unit,
    onRerunSetupWizard: () -> Unit,
    onStartMicTest: (withVoiceReply: Boolean) -> Unit,
    onPickWavForTest: (withVoiceReply: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onTryLiveSelfCall: () -> Unit = {},
    initialGroup: SettingsGroupPage = SettingsGroupPage.ROOT,
) {
    val context = LocalContext.current
    val aiSettings by AiSettingsStore.settings.collectAsStateWithLifecycle()
    val aiState by AiCallSessionManager.state.collectAsStateWithLifecycle()
    val indicState by IndicConformerManager.state.collectAsStateWithLifecycle()
    val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val activePersonaId by AiVaultStore.activePersonaId.collectAsStateWithLifecycle()
    val personas by AiVaultStore.personas.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        AiSettingsStore.ensureLoaded(context)
        AiVaultStore.ensureLoaded(context)
        PhonexaAdbBridgeManager.refreshStatus(context)
    }

    var activePage by rememberSaveable(initialGroup) { mutableStateOf(initialGroup) }
    var showAiSetupSheet by remember { mutableStateOf(false) }
    var focusPersonaSectionOnSetup by remember { mutableStateOf(false) }
    var showPersonaStudioSheet by remember { mutableStateOf(false) }
    var showVoicePickerSheet by remember { mutableStateOf(false) }
    var showTestBenchSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = activePage != SettingsGroupPage.ROOT) {
        activePage = SettingsGroupPage.ROOT
    }

    val activePersonaName = personas.firstOrNull { it.id == activePersonaId }?.name ?: aiSettings.assistantName.ifBlank { "Jarvis" }
    val resolvedVoiceLabel = AiSettingsStore.voiceDisplayLabel(AiVaultStore.effectiveVoiceName(context))
    val bridgeBroken = bridgeState.status == com.callpilot.phone.ai.bridge.BridgeStatus.ERROR ||
        !bridgeState.errorMessage.isNullOrBlank() ||
        (bridgeState.daemonRunning && !bridgeState.isInterceptable)
    val bridgeOn = bridgeState.daemonRunning && bridgeState.isInterceptable
    val bridgeBadge = when {
        bridgeBroken -> "Broken"
        bridgeOn -> "ON"
        else -> "OFF"
    }
    val activeBlockCount = listOf(
        snapshot.block140Telemarketers,
        snapshot.blockUnknownNumbers,
        snapshot.blockHiddenNumbers,
    ).count { it }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Light Top App Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .relayTopBarInsets()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            if (activePage != SettingsGroupPage.ROOT) {
                                activePage = SettingsGroupPage.ROOT
                            } else {
                                onBack()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePage.pageTitle,
                            style = RelayTextTokens.headlineMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = activePage.pageSubtitle,
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (snapshot.canLaunchCallingAccounts &&
                        (activePage == SettingsGroupPage.ROOT || activePage == SettingsGroupPage.CALLING_DIALER)
                    ) {
                        Surface(
                            onClick = onOpenCallingAccounts,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLow,
                        ) {
                            Text(
                                text = "SIM / SIP",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }
        }

        AnimatedContent(
            targetState = activePage,
            transitionSpec = {
                if (targetState != SettingsGroupPage.ROOT && initialState == SettingsGroupPage.ROOT) {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            label = "settings_group_page",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { targetPage ->
            val listState = remember(targetPage) { LazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("settings_list")
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = RelayDimens.pageMargin, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (targetPage) {
                    SettingsGroupPage.ROOT -> {
                        item(key = "group_jarvis_personas") {
                            SettingsGroupCard(
                                icon = Icons.Outlined.AutoAwesome,
                                title = "Jarvis & Personas",
                                subtitle = "Active: $activePersonaName • $resolvedVoiceLabel • Home cards & widgets",
                                badgeText = activePersonaName,
                                onClick = { activePage = SettingsGroupPage.JARVIS_PERSONAS },
                            )
                        }
                        item(key = "group_ai_engines") {
                            SettingsGroupCard(
                                icon = Icons.Outlined.SettingsEthernet,
                                title = "AI Engines & Call Bridge",
                                subtitle = when {
                                    bridgeBroken -> bridgeState.errorMessage ?: bridgeState.statusDetail
                                    aiSettings.geminiApiKey.isNotBlank() ->
                                        "Gemini ready • Call Bridge $bridgeBadge • Hinglish/Hindi STT & tests"
                                    else ->
                                        "Gemini API key needed • Call Bridge $bridgeBadge & diagnostics"
                                },
                                badgeText = bridgeBadge,
                                badgeSuccess = bridgeOn,
                                badgeError = bridgeBroken,
                                badgeWarning = !bridgeOn && !bridgeBroken,
                                onClick = { activePage = SettingsGroupPage.AI_ENGINES },
                            )
                        }
                        item(key = "group_spam_blocking") {
                            SettingsGroupCard(
                                icon = Icons.Outlined.Shield,
                                title = "Spam & Call Blocking",
                                subtitle = "${if (snapshot.hasCallScreeningRole) "Caller ID Shield on" else "Shield permission needed"} • 140 telemarketers, unknown & blocklist",
                                badgeText = if (snapshot.hasCallScreeningRole) "$activeBlockCount/3 on" else "Setup",
                                badgeSuccess = snapshot.hasCallScreeningRole && activeBlockCount > 0,
                                onClick = { activePage = SettingsGroupPage.SPAM_BLOCKING },
                            )
                        }
                        item(key = "group_calling_dialer") {
                            SettingsGroupCard(
                                icon = Icons.Outlined.Call,
                                title = "Calling, Dialer & Recordings",
                                subtitle = "${if (snapshot.isDefaultDialer) "CallPilot Default" else "Set Default Dialer"} • Recordings, speed dial & call behavior",
                                badgeText = if (snapshot.isDefaultDialer) "Default" else "Set",
                                badgeSuccess = snapshot.isDefaultDialer,
                                onClick = { activePage = SettingsGroupPage.CALLING_DIALER },
                            )
                        }
                        item(key = "group_contacts_backup") {
                            SettingsGroupCard(
                                icon = Icons.Outlined.People,
                                title = "Contacts, Sync & Backups",
                                subtitle = "Name format, click action, Google Sync, language & VCF/JSON backups",
                                onClick = { activePage = SettingsGroupPage.CONTACTS_BACKUP },
                            )
                        }
                    }

                    SettingsGroupPage.JARVIS_PERSONAS -> {
                        item(key = "jarvis_persona_voice") {
                            SettingsSectionGroup(title = "Persona & Voice") {
                                val currentVoiceOption = AiSettingsStore.voiceOptionFor(
                                    AiVaultStore.effectiveVoiceName(context),
                                )
                                SettingsNavRow(
                                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                                    title = "Choose Jarvis Voice & Hear Samples",
                                    subtitle = "${currentVoiceOption.id} (${currentVoiceOption.tagline}) • Listen to sample dialogs & pick voice",
                                    badgeText = currentVoiceOption.id,
                                    onClick = { showVoicePickerSheet = true },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Persona Studio",
                                    subtitle = "Switch active persona, create with AI, customize tone & preview (${personas.size})",
                                    badgeText = activePersonaName,
                                    onClick = { showPersonaStudioSheet = true },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Persona, Owner Name & Voice",
                                    subtitle = "Voice: $resolvedVoiceLabel • Owner: ${aiSettings.ownerName}",
                                    onClick = {
                                        focusPersonaSectionOnSetup = true
                                        showAiSetupSheet = true
                                    },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Psychology,
                                    title = "AI Dictionary",
                                    subtitle = if (snapshot.aiDictionaryCount > 0) {
                                        "${snapshot.aiDictionaryCount} saved words & contact spellings"
                                    } else {
                                        "Add names & custom spellings for accurate STT"
                                    },
                                    onClick = onOpenAiDictionary,
                                )
                            }
                        }
                        item(key = "jarvis_cards_widgets") {
                            SettingsSectionGroup(title = "Home & Jarvis Cards") {
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Show Action Inbox on Home",
                                    subtitle = "Pin upcoming scheduled AI calls & urgent caller notes on Home",
                                    checked = snapshot.showHomeActionInbox,
                                    onCheckedChange = onToggleShowHomeActionInbox,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Call,
                                    title = "Show Favorites on Home",
                                    subtitle = "Show 1-tap Favorites strip at top of Home",
                                    checked = snapshot.showHomeFavorites,
                                    onCheckedChange = onToggleShowHomeFavorites,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Show Mode bar on Jarvis",
                                    subtitle = "Show quick mode switcher & timer bar in the Jarvis tab",
                                    checked = snapshot.showJarvisModeBar,
                                    onCheckedChange = onToggleShowJarvisModeBar,
                                )
                            }
                        }
                        item(key = "jarvis_widgets") {
                            SettingsSectionGroup(title = "Home Screen Widgets") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.Widgets,
                                    title = "Pin Jarvis Control Home Widget",
                                    subtitle = "Switch modes & open Ask Jarvis / Self Call from your home screen",
                                    onClick = onPinJarvisWidget,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Widgets,
                                    title = "Pin Action Inbox Home Widget",
                                    subtitle = "View scheduled AI calls & urgent summaries on your home screen",
                                    onClick = onPinInboxWidget,
                                )
                            }
                        }
                    }

                    SettingsGroupPage.AI_ENGINES -> {
                        item(key = "ai_engines_bridge") {
                            SettingsSectionGroup(title = "Keys & Call Bridge") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.SettingsEthernet,
                                    title = "Gemini / Groq Keys & Call Bridge",
                                    subtitle = when {
                                        bridgeBroken -> bridgeState.errorMessage ?: bridgeState.statusDetail
                                        aiSettings.geminiApiKey.isNotBlank() ->
                                            "Gemini key configured • Call Bridge $bridgeBadge"
                                        else ->
                                            "Add Gemini API key & configure cellular Call Bridge"
                                    },
                                    badgeText = bridgeBadge,
                                    badgeSuccess = bridgeOn,
                                    badgeError = bridgeBroken,
                                    badgeWarning = !bridgeOn && !bridgeBroken,
                                    onClick = {
                                        focusPersonaSectionOnSetup = false
                                        showAiSetupSheet = true
                                    },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.RestartAlt,
                                    title = "Re-run CallPilot Setup Wizard",
                                    subtitle = "Walk through permissions, AI keys, personas & caller groups again",
                                    onClick = onRerunSetupWizard,
                                )
                            }
                        }
                        item(key = "ai_speech_diagnostics") {
                            SettingsSectionGroup(title = "Speech & Diagnostics") {
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Groq Whisper Hinglish Rescue",
                                    subtitle = "Refines mixed Hindi/English & digits during live calls",
                                    checked = aiState.useGroqRescue,
                                    onCheckedChange = { enabled -> AiCallSessionManager.setGroqRescueEnabled(context, enabled) },
                                )
                                SettingsDivider()
                                val curIndic = indicState
                                val indicReady = curIndic is IndicModelState.Ready
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "IndicConformer-HI (Offline Hindi STT)",
                                    subtitle = when (curIndic) {
                                        is IndicModelState.Ready -> "Installed (${curIndic.sizeMb} MB)"
                                        is IndicModelState.Downloading -> "Downloading..."
                                        else -> "Tap Keys & Call Bridge above to download optional 188 MB pack"
                                    },
                                    checked = aiState.useIndicHindi && indicReady,
                                    enabled = indicReady,
                                    onCheckedChange = { enabled -> AiCallSessionManager.setIndicHindiEnabled(context, enabled) },
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Mic,
                                    title = "Mic & WAV Audio Test Bench",
                                    subtitle = "Test Jarvis STT & voice latency safely without placing a call",
                                    onClick = { showTestBenchSheet = true },
                                )
                            }
                        }
                    }

                    SettingsGroupPage.SPAM_BLOCKING -> {
                        item(key = "spam_blocking_card") {
                            SettingsSectionGroup(title = "Caller ID & Blocking") {
                                if (!snapshot.hasCallScreeningRole) {
                                    Surface(
                                        onClick = onEnableCallScreening,
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Shield,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Caller ID & Spam Shield needed",
                                                    style = RelayTextTokens.labelMd,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = "Tap to allow silent pre-ring screening without delay.",
                                                    style = RelayTextTokens.bodySm,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = "Enable",
                                                style = RelayTextTokens.labelMd,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    SettingsDivider()
                                }
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Block,
                                    title = "Block all 140 telemarketers",
                                    subtitle = "Silently reject 140-series promotional calls before a single ring",
                                    checked = snapshot.block140Telemarketers,
                                    onCheckedChange = onToggleBlock140,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Shield,
                                    title = "Block unknown numbers",
                                    subtitle = "Screen or block calls from numbers not in Contacts",
                                    checked = snapshot.blockUnknownNumbers,
                                    onCheckedChange = onToggleBlockUnknown,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Shield,
                                    title = "Block hidden / private numbers",
                                    subtitle = "Reject restricted or suppressed caller IDs automatically",
                                    checked = snapshot.blockHiddenNumbers,
                                    onCheckedChange = onToggleBlockHidden,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Block,
                                    title = "Manage blocked numbers",
                                    subtitle = "Add or remove blocked phone numbers",
                                    onClick = onOpenManageBlocked,
                                )
                            }
                        }
                    }

                    SettingsGroupPage.CALLING_DIALER -> {
                        item(key = "calling_core") {
                            SettingsSectionGroup(title = "Dialer & Recordings") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.PhoneAndroid,
                                    title = "Default Phone App",
                                    subtitle = if (snapshot.isDefaultDialer) "CallPilot (Default)" else "System Default (Tap to set CallPilot)",
                                    badgeText = if (snapshot.isDefaultDialer) "Default" else "Set",
                                    badgeSuccess = snapshot.isDefaultDialer,
                                    onClick = onSetDefaultDialer,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Outlined.Dialpad,
                                    title = "Open keypad at launch",
                                    subtitle = "Slide up the T9 keypad automatically when opening CallPilot",
                                    checked = snapshot.openDialPadAtLaunch,
                                    onCheckedChange = onToggleOpenDialpadAtLaunch,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Call,
                                    title = "Call Recording Setup",
                                    subtitle = "Configure Shizuku & scrcpy native call recording",
                                    onClick = onOpenCallRecordingSetup,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Saved Call Recordings",
                                    subtitle = "Listen, share, or manage saved call recordings",
                                    onClick = onOpenSavedRecordings,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    icon = Icons.Outlined.Dialpad,
                                    title = "Manage Speed Dial",
                                    subtitle = "Assign quick-call contacts to keys 2–9",
                                    onClick = onOpenSpeedDial,
                                )
                                if (snapshot.canLaunchCallingAccounts) {
                                    SettingsDivider()
                                    SettingsNavRow(
                                        icon = Icons.Outlined.PhoneAndroid,
                                        title = "SIM & Calling Accounts",
                                        subtitle = "Choose default SIM cards and carrier preferences",
                                        onClick = onOpenCallingAccounts,
                                    )
                                }
                            }
                        }
                        item(key = "calling_behavior_audio") {
                            SettingsSectionGroup(title = "Call Handling & Audio") {
                                SettingsSwitchRow(
                                    title = "Group subsequent calls",
                                    subtitle = "Combine repeated calls from the same contact in History",
                                    checked = snapshot.groupSubsequentCalls,
                                    onCheckedChange = onToggleGroupSubsequentCalls,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Show call confirmation dialog",
                                    subtitle = "Confirm before dialing a contact or number",
                                    checked = snapshot.showCallConfirmation,
                                    onCheckedChange = onToggleShowCallConfirmation,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Disable swipe to answer",
                                    subtitle = "Replace swipe gesture with single Answer / Decline buttons",
                                    checked = snapshot.disableSwipeToAnswer,
                                    onCheckedChange = onToggleDisableSwipeToAnswer,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Always display incoming calls full-screen",
                                    checked = snapshot.alwaysShowFullscreen,
                                    onCheckedChange = onToggleAlwaysShowFullscreen,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Max ringtone volume on incoming calls",
                                    checked = snapshot.maxRingtoneVolumeIncoming,
                                    onCheckedChange = onToggleMaxVolumeIncoming,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Vibrate on call connect",
                                    checked = snapshot.vibrateOnConnect,
                                    onCheckedChange = onToggleVibrateOnConnect,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Vibrate on call disconnect",
                                    checked = snapshot.vibrateOnDisconnect,
                                    onCheckedChange = onToggleVibrateOnDisconnect,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Dialpad vibrations",
                                    checked = snapshot.dialpadVibration,
                                    onCheckedChange = onToggleDialpadVibration,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Dialpad beeps",
                                    checked = snapshot.dialpadBeeps,
                                    onCheckedChange = onToggleDialpadBeeps,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Disable proximity sensor",
                                    checked = snapshot.disableProximitySensor,
                                    onCheckedChange = onToggleDisableProximity,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Call volume heartbeat animation",
                                    checked = snapshot.callVolumeHeartbeat,
                                    onCheckedChange = onToggleCallVolumeHeartbeat,
                                )
                            }
                        }
                    }

                    SettingsGroupPage.CONTACTS_BACKUP -> {
                        item(key = "contacts_display_sync") {
                            SettingsSectionGroup(title = "Contacts & Google Sync") {
                                SettingsNavRow(
                                    title = "On contact click",
                                    subtitle = snapshot.onContactClickLabel,
                                    onClick = onPickOnContactClick,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Start name with surname",
                                    checked = snapshot.startNameWithSurname,
                                    onCheckedChange = onToggleStartNameWithSurname,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Contact name format",
                                    subtitle = snapshot.contactNameFormatLabel,
                                    onClick = onPickContactNameFormat,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Format phone numbers",
                                    checked = snapshot.formatPhoneNumbers,
                                    onCheckedChange = onToggleFormatPhoneNumbers,
                                )
                                SettingsDivider()
                                SettingsSwitchRow(
                                    title = "Frequent contacts launcher shortcuts",
                                    checked = snapshot.showFrequentContactsShortcuts,
                                    onCheckedChange = onToggleFrequentShortcuts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Default account for new contacts",
                                    subtitle = snapshot.defaultContactAccountLabel,
                                    onClick = onPickDefaultContactAccount,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Sync Google contacts",
                                    subtitle = snapshot.googleSyncSummary,
                                    onClick = onSyncGoogleContacts,
                                )
                            }
                        }
                        item(key = "formats_backup") {
                            SettingsSectionGroup(title = "Formats & Backups") {
                                SettingsNavRow(
                                    title = "Date & time format",
                                    subtitle = "Customize timestamps across call history",
                                    onClick = onOpenDateTimeFormat,
                                )
                                if (snapshot.showAppLanguageRow) {
                                    SettingsDivider()
                                    SettingsNavRow(
                                        title = "App language",
                                        subtitle = snapshot.languageLabel,
                                        onClick = onOpenLanguageSettings,
                                    )
                                }
                                if (snapshot.showUseEnglishToggle) {
                                    SettingsDivider()
                                    SettingsSwitchRow(
                                        title = "Use English",
                                        checked = snapshot.useEnglish,
                                        onCheckedChange = onToggleUseEnglish,
                                    )
                                }
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Export contacts (.vcf)",
                                    onClick = onExportContacts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Import contacts (.vcf)",
                                    onClick = onImportContacts,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Export call history (.json)",
                                    onClick = onExportCallHistory,
                                )
                                SettingsDivider()
                                SettingsNavRow(
                                    title = "Import call history (.json)",
                                    onClick = onImportCallHistory,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAiSetupSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAiSetupSheet = false },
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
                initialFocusPersona = focusPersonaSectionOnSetup,
            )
        }
    }

    if (showPersonaStudioSheet) {
        val studioSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showPersonaStudioSheet = false },
            sheetState = studioSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PersonaStudioSheetContent(
                settings = aiSettings,
                personas = personas,
                activePersonaId = activePersonaId,
                onSwitchPersona = { pid -> AiVaultStore.switchActivePersona(context, pid) },
                onTryLiveSelfCall = {
                    showPersonaStudioSheet = false
                    onTryLiveSelfCall()
                },
                onDismiss = { showPersonaStudioSheet = false },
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

    if (showVoicePickerSheet) {
        val voiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showVoicePickerSheet = false },
            sheetState = voiceSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            GeminiVoicePickerSheetContent(
                initialVoiceId = AiVaultStore.effectiveVoiceName(context),
                ownerName = aiSettings.ownerName,
                activePersonaLabel = activePersonaName,
                onSelectVoice = { chosenVoice ->
                    AiVaultStore.updateActivePersonaVoice(context, chosenVoice)
                },
                onDismiss = { showVoicePickerSheet = false },
            )
        }
    }
}

@Composable
private fun SettingsGroupCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    badgeSuccess: Boolean = false,
    badgeError: Boolean = false,
    badgeWarning: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!badgeText.isNullOrBlank()) {
                val badgeBg = when {
                    badgeError -> MaterialTheme.colorScheme.errorContainer
                    badgeSuccess -> RelayTheme.colors.successContainer
                    badgeWarning -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when {
                    badgeError -> MaterialTheme.colorScheme.onErrorContainer
                    badgeSuccess -> RelayTheme.colors.onSuccessContainer
                    badgeWarning -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = CircleShape,
                    color = badgeBg,
                ) {
                    Text(
                        text = badgeText,
                        style = RelayTextTokens.labelSm,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = RelayTextTokens.titleMd,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        onClick = { if (enabled) onCheckedChange(!checked) },
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = RelayTextTokens.bodyLg,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    badgeText: String? = null,
    badgeSuccess: Boolean = false,
    badgeError: Boolean = false,
    badgeWarning: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = RelayTextTokens.bodyLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!badgeText.isNullOrBlank()) {
                val badgeBg = when {
                    badgeError -> MaterialTheme.colorScheme.errorContainer
                    badgeSuccess -> RelayTheme.colors.successContainer
                    badgeWarning -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when {
                    badgeError -> MaterialTheme.colorScheme.onErrorContainer
                    badgeSuccess -> RelayTheme.colors.onSuccessContainer
                    badgeWarning -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = CircleShape,
                    color = badgeBg,
                ) {
                    Text(
                        text = badgeText,
                        style = RelayTextTokens.labelSm,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
