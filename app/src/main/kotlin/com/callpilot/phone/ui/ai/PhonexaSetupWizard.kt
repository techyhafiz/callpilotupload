package com.callpilot.phone.ui.ai

import android.Manifest
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiSettingsSnapshot
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GroupLanguage
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.models.contacts.Contact

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhonexaSetupWizardSheetContent(
    settings: AiSettingsSnapshot,
    bridgeState: BridgeUiState,
    contacts: List<Contact>,
    onRequestDefaultDialer: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenAdbSetup: () -> Unit,
    onFinishAndOpenChat: () -> Unit,
    onSkip: () -> Unit,
    fullScreen: Boolean = false,
    isDefaultDialerOverride: Boolean? = null,
    hasCorePermissionsOverride: Boolean? = null,
    hasCallScreeningRole: Boolean = false,
    onRequestCallScreeningRole: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentStep by remember { mutableIntStateOf(0) }
    var ownerNameInput by remember(settings.ownerName) { mutableStateOf(settings.ownerName.ifBlank { "Owner" }) }
    var voiceInput by remember(settings.voiceName) { mutableStateOf(AiVaultStore.effectiveVoiceName(context)) }
    var geminiKeyInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var groqKeyInput by remember(settings.groqApiKey) { mutableStateOf(settings.groqApiKey) }

    // Common persona templates to import (all pre-selected option or toggleable)
    var selectedPersonaTemplates by remember {
        mutableStateOf(setOf("friday_common", "executive_common", "buddy_common"))
    }
    var createCustomPersona by remember { mutableStateOf(false) }
    var customPersonaName by remember { mutableStateOf("") }
    var customPersonaPrompt by remember { mutableStateOf("") }
    var customPersonaLang by remember { mutableStateOf(GroupLanguage.HINDI) }

    // Common caller groups to import + group behavior options + per-group contact assignment
    var selectedGroupNames by remember {
        mutableStateOf(AiVaultStore.COMMON_GROUP_TEMPLATES.map { it.name }.toSet())
    }
    var familyRingInBusy by remember { mutableStateOf(true) }
    var facultiesFormalEnglish by remember { mutableStateOf(true) }
    var activeAssignGroupName by remember { mutableStateOf("College") }
    var contactSearchQuery by remember { mutableStateOf("") }
    val groupAssignments = remember { mutableStateMapOf<String, MutableList<Contact>>() }
    var isSavingWizard by remember { mutableStateOf(false) }
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isDefaultDialer = isDefaultDialerOverride ?: remember(resumeTick) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName
            }
        }.getOrDefault(false)
    }
    val hasCorePermissions = hasCorePermissionsOverride ?: remember(resumeTick) {
        listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.RECORD_AUDIO,
        ).all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }
    val effectiveScreeningRole = hasCallScreeningRole || remember(resumeTick, isDefaultDialer) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
            } else {
                isDefaultDialer
            }
        }.getOrDefault(false)
    }
    val exactAlarmsAllowed = remember(resumeTick) {
        ScheduledAiCallScheduler.canScheduleExactAlarms(context)
    }

    val stepTitles = listOf(
        "App & Permissions",
        "AI Keys & ADB Audio",
        "Jarvis & Personas",
        "Groups & Contacts",
    )

    Column(
        modifier = Modifier
            .then(
                if (fullScreen) {
                    Modifier.fillMaxSize().relayTopBarInsets()
                } else {
                    Modifier.fillMaxWidth().fillMaxHeight(0.90f)
                },
            )
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Header + progress bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                            Image(
                                painter = painterResource(R.drawable.callpilot_logo),
                                contentDescription = "CallPilot",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Jarvis Setup Wizard",
                            style = RelayTextTokens.titleLg,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Step ${currentStep + 1} of 4 • ${stepTitles[currentStep]}",
                            style = RelayTextTokens.labelSm,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                TextButton(onClick = {
                    AiVaultStore.markSetupWizardCompleted(context, true)
                    onSkip()
                }) {
                    Text("Skip", style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0..3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .background(
                                color = if (i <= currentStep) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    RelayTheme.colors.surfaceContainerLow
                                },
                                shape = CircleShape,
                            ),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // Scrollable Step Content
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RelayDimens.pageMargin, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (currentStep) {
                0 -> {
                    Text(
                        text = "Make CallPilot ready for AI screening, zero-ring spam protection, scheduled calls, and group contact sync.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    WizardCheckCard(
                        icon = Icons.Outlined.PhoneAndroid,
                        title = "Default Phone App",
                        subtitle = if (isDefaultDialer) "CallPilot is active as your default dialer." else "Required to screen incoming calls & place AI calls.",
                        ready = isDefaultDialer,
                        actionLabel = if (isDefaultDialer) "Ready" else "Enable",
                        onAction = onRequestDefaultDialer,
                    )
                    WizardCheckCard(
                        icon = Icons.Outlined.Shield,
                        title = "Caller ID & Spam Shield",
                        subtitle = if (effectiveScreeningRole) {
                            "Ready for silent pre-ring screening & 140 telemarketer blocking."
                        } else {
                            "Blocks 140 telemarketers & spam silently before a single ring."
                        },
                        ready = effectiveScreeningRole,
                        actionLabel = if (effectiveScreeningRole) "Ready" else "Enable",
                        onAction = onRequestCallScreeningRole,
                    )
                    WizardCheckCard(
                        icon = Icons.Outlined.Security,
                        title = "Calls, Contacts & Microphone",
                        subtitle = if (hasCorePermissions) "All core permissions granted." else "Needed for voice commands, Self Call, and group sync.",
                        ready = hasCorePermissions,
                        actionLabel = if (hasCorePermissions) "Granted" else "Grant",
                        onAction = onRequestPermissions,
                    )
                    WizardCheckCard(
                        icon = Icons.Outlined.NotificationsActive,
                        title = "Exact Alarms for Scheduled Calls",
                        subtitle = if (exactAlarmsAllowed) "Scheduled AI calls will trigger on the exact minute." else "Allow Alarms & Reminders so scheduled calls fire on time.",
                        ready = exactAlarmsAllowed,
                        actionLabel = if (exactAlarmsAllowed) "Allowed" else "Allow",
                        onAction = onOpenExactAlarmSettings,
                    )
                }

                1 -> {
                    Text(
                        text = "Configure your Gemini & Groq keys plus the Wireless ADB Audio Bridge for cellular AI calls.",
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WizardField(
                                label = "Gemini API Key",
                                placeholder = "AIza...",
                                value = geminiKeyInput,
                                onValueChange = { geminiKeyInput = it },
                            )
                            WizardField(
                                label = "Groq API Key (Optional Hinglish Rescue)",
                                placeholder = "gsk_...",
                                value = groqKeyInput,
                                onValueChange = { groqKeyInput = it },
                            )
                        }
                    }

                    val bridgeHealth = bridgeState.health
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = when (bridgeHealth) {
                            BridgeHealth.ON -> RelayTheme.colors.successContainer
                            BridgeHealth.BROKEN -> MaterialTheme.colorScheme.errorContainer
                            BridgeHealth.OFF -> MaterialTheme.colorScheme.tertiaryContainer
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SettingsEthernet,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ADB Wireless Audio Bridge",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = when (bridgeHealth) {
                                        BridgeHealth.ON -> "Call Bridge ON — cellular AI uplink ready."
                                        BridgeHealth.BROKEN -> bridgeState.errorMessage ?: "Call Bridge Broken — tap Fix Bridge."
                                        BridgeHealth.OFF -> if (bridgeState.isPaired) {
                                            "Call Bridge OFF — tap ADB Setup to turn it ON."
                                        } else {
                                            "Call Bridge OFF — 1-time wireless setup lets Jarvis speak inside real GSM calls."
                                        }
                                    },
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                onClick = onOpenAdbSetup,
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLowest,
                            ) {
                                Text(
                                    text = when (bridgeHealth) {
                                        BridgeHealth.ON -> "Open"
                                        BridgeHealth.BROKEN -> "Fix Bridge"
                                        BridgeHealth.OFF -> if (bridgeState.isPaired) "Turn On" else "ADB Setup"
                                    },
                                    style = RelayTextTokens.labelMd,
                                    color = if (bridgeHealth == BridgeHealth.BROKEN) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }

                2 -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Default Persona: Jarvis (Locked Fallback)",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Surface(shape = CircleShape, color = RelayTheme.colors.surfaceContainerLowest) {
                                    Text(
                                        text = "Active Default",
                                        style = RelayTextTokens.labelSm,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            Text(
                                text = "• With you (Chat & Self Call): Iron Man Jarvis butler poise, dry wit, addresses you as Sir.\n• With callers: Friendly & casual smart friend.\n• Language: Hindi/Hinglish default, adapts to English automatically or per group.",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WizardField(
                                label = "Your Name (spoken by AI to callers)",
                                placeholder = "Your name",
                                value = ownerNameInput,
                                onValueChange = { ownerNameInput = it },
                            )
                            var showWizardVoicePicker by remember { mutableStateOf(false) }
                            GeminiVoicePickerCard(
                                title = "Jarvis Voice",
                                selectedVoiceId = voiceInput,
                                ownerName = ownerNameInput,
                                onOpenPicker = { showWizardVoicePicker = true },
                            )
                            if (showWizardVoicePicker) {
                                val wizardVoiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                                RelayModalBottomSheet(
                                    onDismissRequest = { showWizardVoicePicker = false },
                                    sheetState = wizardVoiceSheetState,
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ) {
                                    GeminiVoicePickerSheetContent(
                                        initialVoiceId = voiceInput,
                                        ownerName = ownerNameInput,
                                        onSelectVoice = { picked ->
                                            voiceInput = AiVaultStore.updateActivePersonaVoice(context, picked)
                                        },
                                        onDismiss = { showWizardVoicePicker = false },
                                    )
                                }
                            }
                        }
                    }

                    // Import Common Personas
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Import Common Personas",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Select extra personas to import into your library (you can also create or switch anytime inside Jarvis Chat).",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AiVaultStore.COMMON_PERSONA_TEMPLATES.forEach { tpl ->
                            val selected = tpl.id in selectedPersonaTemplates
                            Surface(
                                onClick = {
                                    selectedPersonaTemplates = if (selected) {
                                        selectedPersonaTemplates - tpl.id
                                    } else {
                                        selectedPersonaTemplates + tpl.id
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    RelayTheme.colors.surfaceContainerLow
                                },
                                border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${tpl.name} • Calls you ${tpl.addressOwnerAs} • ${tpl.defaultLanguage.label}",
                                            style = RelayTextTokens.labelMd,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = tpl.ownerStylePrompt,
                                            style = RelayTextTokens.bodySm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Optional custom persona right in the wizard
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Create custom persona now", style = RelayTextTokens.titleMd, color = MaterialTheme.colorScheme.onSurface)
                            Text("Or say it directly in the Jarvis chatbox later.", style = RelayTextTokens.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = createCustomPersona, onCheckedChange = { createCustomPersona = it })
                    }
                    if (createCustomPersona) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WizardField(
                                    label = "Persona Name",
                                    placeholder = "e.g. Alfred, Nova, Campus Buddy",
                                    value = customPersonaName,
                                    onValueChange = { customPersonaName = it },
                                )
                                WizardField(
                                    label = "Persona Prompt",
                                    placeholder = "How should this persona speak to you & callers?",
                                    value = customPersonaPrompt,
                                    onValueChange = { customPersonaPrompt = it },
                                )
                                RelayFlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalSpacing = 6.dp,
                                    verticalSpacing = 6.dp,
                                ) {
                                    GroupLanguage.entries.forEach { lang ->
                                        val sel = customPersonaLang == lang
                                        Surface(
                                            onClick = { customPersonaLang = lang },
                                            shape = CircleShape,
                                            color = if (sel) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                                        ) {
                                            Text(
                                                text = lang.label,
                                                style = RelayTextTokens.labelSm,
                                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Import Common Caller Groups",
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Groups customize tone, language & ring vs AI screening — and sync with Android Contacts.",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            onClick = {
                                val allNames = AiVaultStore.COMMON_GROUP_TEMPLATES.map { it.name }.toSet()
                                selectedGroupNames = if (selectedGroupNames.size == allNames.size) emptySet() else allNames
                            },
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLow,
                        ) {
                            Text(
                                text = if (selectedGroupNames.size == AiVaultStore.COMMON_GROUP_TEMPLATES.size) "Clear" else "Import All",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    RelayFlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalSpacing = 8.dp,
                        verticalSpacing = 8.dp,
                    ) {
                        AiVaultStore.COMMON_GROUP_TEMPLATES.forEach { tpl ->
                            val sel = tpl.name in selectedGroupNames
                            val assignedCount = groupAssignments[tpl.name]?.size ?: 0
                            Surface(
                                onClick = {
                                    val updated = if (sel) selectedGroupNames - tpl.name else selectedGroupNames + tpl.name
                                    selectedGroupNames = updated
                                    if (!sel) {
                                        activeAssignGroupName = tpl.name
                                    } else if (activeAssignGroupName == tpl.name) {
                                        activeAssignGroupName = updated.firstOrNull().orEmpty()
                                    }
                                },
                                shape = CircleShape,
                                color = if (sel) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                                border = if (sel) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = if (sel) Icons.Outlined.Check else Icons.Outlined.GroupAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (assignedCount > 0) "${tpl.name} ($assignedCount)" else tpl.name,
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RelayTheme.colors.surfaceContainerLow,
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
                                    text = "Let Family ring directly in Busy mode",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(checked = familyRingInBusy, onCheckedChange = { familyRingInBusy = it })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Faculties default to formal English",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(checked = facultiesFormalEnglish, onCheckedChange = { facultiesFormalEnglish = it })
                            }
                        }
                    }

                    // Add contacts into imported groups
                    if (selectedGroupNames.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PersonAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = "Add Contacts to Group ($activeAssignGroupName)",
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            RelayFlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalSpacing = 6.dp,
                                verticalSpacing = 6.dp,
                            ) {
                                selectedGroupNames.forEach { gName ->
                                    val active = activeAssignGroupName == gName
                                    val count = groupAssignments[gName]?.size ?: 0
                                    Surface(
                                        onClick = { activeAssignGroupName = gName },
                                        shape = CircleShape,
                                        color = if (active) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                                    ) {
                                        Text(
                                            text = if (count > 0) "$gName ($count)" else gName,
                                            style = RelayTextTokens.labelSm,
                                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }

                            WizardField(
                                label = "Search contacts to add to $activeAssignGroupName",
                                placeholder = "Type name, last name (e.g. College), or number...",
                                value = contactSearchQuery,
                                onValueChange = { contactSearchQuery = it },
                            )

                            val q = contactSearchQuery.trim().lowercase()
                            val currentMembers = groupAssignments[activeAssignGroupName] ?: emptyList()
                            val matchingContacts = remember(q, contacts) {
                                val src = if (q.isEmpty()) contacts else contacts.filter { c ->
                                    c.name.lowercase().contains(q) ||
                                        c.phoneNumbers.any { it.normalizedNumber.contains(q) || it.value.contains(q) }
                                }
                                src.filter { it.phoneNumbers.isNotEmpty() }.take(12)
                            }
                            if (matchingContacts.isEmpty()) {
                                Text(
                                    text = "No matching saved contacts — you can also tell Jarvis in chat (\"List all contacts having College as last name\").",
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                matchingContacts.forEach { contact ->
                                    val phone = contact.phoneNumbers.firstOrNull()?.normalizedNumber
                                        ?.takeIf { it.isNotBlank() }
                                        ?: contact.phoneNumbers.firstOrNull()?.value.orEmpty()
                                    val added = currentMembers.any { it.contactId == contact.contactId && it.rawId == contact.rawId }
                                    Surface(
                                        onClick = {
                                            val list = groupAssignments.getOrPut(activeAssignGroupName) { mutableListOf() }.toMutableList()
                                            if (added) {
                                                list.removeAll { it.contactId == contact.contactId && it.rawId == contact.rawId }
                                            } else {
                                                list.add(contact)
                                            }
                                            groupAssignments[activeAssignGroupName] = list
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (added) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            RelayAvatar(
                                                photoUri = contact.photoUri.takeIf { it.isNotBlank() },
                                                name = contact.name.ifBlank { phone },
                                                size = 32.dp,
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = contact.name.ifBlank { phone },
                                                    style = RelayTextTokens.labelMd,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = phone,
                                                    style = RelayTextTokens.monoSm,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Icon(
                                                imageVector = if (added) Icons.Outlined.CheckCircleOutline else Icons.Outlined.PersonAdd,
                                                contentDescription = if (added) "Added" else "Add",
                                                tint = MaterialTheme.colorScheme.primary,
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
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        // Footer navigation
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(RelayTheme.colors.surfaceContainerLowest)
                .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
        ) {
            RelayAdaptiveButtonRow(
                horizontalSpacing = 8.dp,
                verticalSpacing = 8.dp,
                equalizeWhenSingleRow = false,
            ) {
                if (currentStep > 0) {
                    OutlinedButton(
                        onClick = { currentStep-- },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                    ) {
                        Text("Back", style = RelayTextTokens.labelLg, maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = {
                            if (currentStep < 3) {
                                currentStep++
                            } else {
                                AiVaultStore.markSetupWizardCompleted(context, true)
                                onSkip()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "Skip for now",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Button(
                    enabled = !isSavingWizard,
                    onClick = {
                        if (currentStep < 3) {
                            if (currentStep == 1) {
                                AiSettingsStore.updateApiKeys(context, geminiKeyInput, groqKeyInput)
                            } else if (currentStep == 2) {
                                val active = AiVaultStore.getActivePersona(context)
                                AiSettingsStore.updatePersona(
                                    context = context,
                                    assistantName = active.name,
                                    ownerName = ownerNameInput,
                                    voiceName = voiceInput,
                                    customInstructions = active.ownerStylePrompt,
                                )
                                AiVaultStore.updateActivePersonaVoice(context, voiceInput)
                            }
                            currentStep++
                        } else {
                            isSavingWizard = true
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    AiSettingsStore.updateApiKeys(context, geminiKeyInput, groqKeyInput)
                                    val activeNow = AiVaultStore.getActivePersona(context)
                                    AiSettingsStore.updatePersona(
                                        context = context,
                                        assistantName = activeNow.name,
                                        ownerName = ownerNameInput,
                                        voiceName = voiceInput,
                                        customInstructions = activeNow.ownerStylePrompt,
                                    )
                                    AiVaultStore.updateActivePersonaVoice(context, voiceInput)
                                    val importedPersonas = AiVaultStore.importPersonaTemplates(context, selectedPersonaTemplates)
                                    if (createCustomPersona && customPersonaName.isNotBlank() && customPersonaPrompt.isNotBlank()) {
                                        AiVaultStore.createOrUpdatePersona(
                                            context = context,
                                            name = customPersonaName,
                                            ownerStylePrompt = customPersonaPrompt,
                                            defaultLanguage = customPersonaLang,
                                            activateNow = true,
                                        )
                                    }
                                    val importedGroups = AiVaultStore.importGroupTemplates(
                                        context = context,
                                        groupNames = selectedGroupNames,
                                        familyRingInBusy = familyRingInBusy,
                                        facultiesFormalEnglish = facultiesFormalEnglish,
                                    )
                                    var syncedContactsTotal = 0
                                    groupAssignments.forEach { (gName, cList) ->
                                        if (gName in selectedGroupNames && cList.isNotEmpty()) {
                                            val pairs = cList.mapNotNull { c ->
                                                val ph = c.phoneNumbers.firstOrNull()?.normalizedNumber
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: c.phoneNumbers.firstOrNull()?.value
                                                    ?: return@mapNotNull null
                                                c.name.ifBlank { ph } to ph
                                            }
                                            AiVaultStore.addMembersToGroup(context, gName, pairs)
                                            syncedContactsTotal += ContactCategoryHelper.assignContactsToGroup(
                                                context = context,
                                                contactIds = cList.map { it.contactId.toLong() },
                                                groupTitle = gName,
                                            )
                                        }
                                    }
                                    AiVaultStore.markSetupWizardCompleted(context, true)
                                    AiVaultStore.appendChatMessage(
                                        context = context,
                                        isUser = false,
                                        text = buildString {
                                            append("All systems ready, Sir. ")
                                            if (importedPersonas.isNotEmpty()) {
                                                append("Imported ${importedPersonas.size} personas. ")
                                            }
                                            if (importedGroups.isNotEmpty()) {
                                                append("Configured ${importedGroups.size} caller groups")
                                                if (syncedContactsTotal > 0) append(" ($syncedContactsTotal synced to Contacts)")
                                                append(". ")
                                            }
                                            append("You can ask me anytime to find contacts (e.g. \"List contacts with College as last name\"), select numbered contacts into a group (\"Select 1-5 and 7,8 as College group\"), create custom personas, or schedule calls.")
                                        },
                                        actionBadges = listOfNotNull(
                                            importedPersonas.takeIf { it.isNotEmpty() }?.let { "${it.size} personas imported" },
                                            importedGroups.takeIf { it.isNotEmpty() }?.let { "${it.size} groups ready" },
                                        ),
                                    )
                                }
                                isSavingWizard = false
                                onFinishAndOpenChat()
                            }
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Text(
                        text = if (currentStep < 3) "Next" else "Finish & Open Jarvis Chat",
                        style = RelayTextTokens.labelLg,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun WizardCheckCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    ready: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (ready) RelayTheme.colors.successContainer else RelayTheme.colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (ready) RelayTheme.colors.onSuccessContainer else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                onClick = onAction,
                shape = CircleShape,
                color = if (ready) RelayTheme.colors.surfaceContainerLowest else MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    text = actionLabel,
                    style = RelayTextTokens.labelMd,
                    color = if (ready) RelayTheme.colors.onSuccessContainer else MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun WizardField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = RelayTextTokens.labelSm, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = RelayTheme.colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = RelayTextTokens.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
