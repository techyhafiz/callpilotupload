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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallSessionState
import com.callpilot.phone.ai.AiSettingsSnapshot
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.bridge.AutoSetupPhase
import com.callpilot.phone.ai.bridge.BridgeAutoSetupController
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ai.stt.IndicConformerManager
import com.callpilot.phone.ai.stt.IndicModelState
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSetupAndPersonaSheetContent(
    settings: AiSettingsSnapshot,
    aiState: AiCallSessionState,
    indicState: IndicModelState,
    onToggleGroqRescue: (Boolean) -> Unit,
    onToggleIndicHindi: (Boolean) -> Unit,
    onDownloadIndic: () -> Unit,
    onCancelIndicDownload: () -> Unit,
    onDeleteIndic: () -> Unit,
    onSaveKeys: (geminiKey: String, groqKey: String) -> Unit,
    onSavePersona: (assistantName: String, ownerName: String, voiceName: String, instructions: String) -> Unit,
    onDismiss: () -> Unit,
    initialFocusPersona: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val bridgeState by PhonexaAdbBridgeManager.state.collectAsStateWithLifecycle()
    val autoSetupState by BridgeAutoSetupController.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        PhonexaAdbBridgeManager.refreshStatus(context)
        BridgeAutoSetupController.refreshPermissions(context)
        if (initialFocusPersona) {
            kotlinx.coroutines.delay(120)
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                BridgeAutoSetupController.resumeAfterPermissionReturn(context)
                scope.launch { PhonexaAdbBridgeManager.refreshStatus(context) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var geminiInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var groqInput by remember(settings.groqApiKey) { mutableStateOf(settings.groqApiKey) }
    var showKeys by remember { mutableStateOf(false) }
    var keysSavedBanner by remember { mutableStateOf(false) }

    var assistantName by remember(settings.assistantName) { mutableStateOf(settings.assistantName) }
    var ownerName by remember(settings.ownerName) { mutableStateOf(settings.ownerName) }
    var selectedVoice by remember(settings.voiceName) { mutableStateOf(AiVaultStore.effectiveVoiceName(context)) }
    var instructions by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var personaSavedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(scrollState),
    ) {
        // Header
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
                text = "AI Setup & Persona",
                style = RelayTextTokens.headlineMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Card 1: Self-Contained 3-Step Built-In Call Bridge Setup Wizard (Zero External Shizuku!)
            val bridgeHealth = bridgeState.health
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    when (bridgeHealth) {
                        BridgeHealth.ON -> RelayTheme.colors.success.copy(alpha = 0.45f)
                        BridgeHealth.BROKEN -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        BridgeHealth.OFF -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.40f)
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (bridgeHealth == BridgeHealth.ON) Icons.Outlined.CheckCircle else Icons.Outlined.Security,
                                contentDescription = null,
                                tint = when (bridgeHealth) {
                                    BridgeHealth.ON -> RelayTheme.colors.success
                                    BridgeHealth.BROKEN -> MaterialTheme.colorScheme.error
                                    BridgeHealth.OFF -> MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "CallPilot Call Bridge",
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = when (bridgeHealth) {
                                BridgeHealth.ON -> RelayTheme.colors.successContainer
                                BridgeHealth.BROKEN -> MaterialTheme.colorScheme.errorContainer
                                BridgeHealth.OFF -> MaterialTheme.colorScheme.tertiaryContainer
                            },
                        ) {
                            Text(
                                text = when (bridgeHealth) {
                                    BridgeHealth.ON -> "Bridge ON"
                                    BridgeHealth.BROKEN -> "Bridge Broken"
                                    BridgeHealth.OFF -> "Bridge OFF"
                                },
                                style = RelayTextTokens.labelSm,
                                color = when (bridgeHealth) {
                                    BridgeHealth.ON -> RelayTheme.colors.onSuccessContainer
                                    BridgeHealth.BROKEN -> MaterialTheme.colorScheme.onErrorContainer
                                    BridgeHealth.OFF -> MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Text(
                        text = bridgeState.statusDetail,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    bridgeState.errorMessage?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    if (bridgeHealth == BridgeHealth.ON) {
                        OutlinedButton(
                            onClick = { scope.launch { PhonexaAdbBridgeManager.refreshStatus(context) } },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Re-check Bridge Status", maxLines = 1, softWrap = false)
                        }
                    } else {
                        val autoBusy = BridgeAutoSetupController.isSessionActive ||
                            autoSetupState.phase == AutoSetupPhase.NEEDS_OVERLAY ||
                            autoSetupState.phase == AutoSetupPhase.NEEDS_ACCESSIBILITY

                        if (autoSetupState.statusText.isNotBlank()) {
                            Text(
                                text = autoSetupState.statusText,
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        autoSetupState.errorText?.let { autoErr ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = autoErr,
                                    style = RelayTextTokens.bodySm,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        if (autoBusy) {
                            OutlinedButton(
                                onClick = { BridgeAutoSetupController.cancelAutoSetup(context) },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Cancel Guided Auto-Setup")
                            }
                        } else {
                            Button(
                                onClick = { BridgeAutoSetupController.startAutoSetup(context) },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (bridgeHealth == BridgeHealth.BROKEN) {
                                        "Fix & Auto-Setup Call Bridge"
                                    } else {
                                        "Auto-Setup Call Bridge (Guided)"
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        RelayAdaptiveButtonRow(
                            horizontalSpacing = 8.dp,
                            verticalSpacing = 8.dp,
                        ) {
                            Surface(
                                onClick = { BridgeAutoSetupController.openOverlayPermissionSettings(context) },
                                shape = CircleShape,
                                color = if (autoSetupState.hasOverlay) {
                                    RelayTheme.colors.successContainer
                                } else {
                                    RelayTheme.colors.surfaceContainerLow
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (autoSetupState.hasOverlay) "Overlay: Granted" else "Overlay: Grant",
                                        style = RelayTextTokens.labelSm,
                                        color = if (autoSetupState.hasOverlay) {
                                            RelayTheme.colors.onSuccessContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Surface(
                                onClick = { BridgeAutoSetupController.openAccessibilitySettings(context) },
                                shape = CircleShape,
                                color = if (autoSetupState.hasAccessibility) {
                                    RelayTheme.colors.successContainer
                                } else {
                                    RelayTheme.colors.surfaceContainerLow
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (autoSetupState.hasAccessibility) "Accessibility: On" else "Accessibility: Grant",
                                        style = RelayTextTokens.labelSm,
                                        color = if (autoSetupState.hasAccessibility) {
                                            RelayTheme.colors.onSuccessContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { scope.launch { PhonexaAdbBridgeManager.refreshStatus(context) } },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Re-check Bridge Status", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // Card 2: STT Engines (Groq ON/OFF + IndicConformer-HI 188 MB Download & ON/OFF)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Speech Recognition (Phase 1 STT)",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Groq Whisper Rescue", style = RelayTextTokens.labelLg, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                "Fixes mixed Hinglish, echoes, & verifies bank PIN/IFSC/OTP digits",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = aiState.useGroqRescue,
                            onCheckedChange = onToggleGroqRescue,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Optional IndicConformer-HI (188 MB)",
                                style = RelayTextTokens.labelLg,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                when (indicState) {
                                    IndicModelState.NotInstalled -> "Not downloaded (optional on-device Hindi boost)"
                                    is IndicModelState.Downloading -> {
                                        val readMb = indicState.bytesRead / (1024 * 1024)
                                        val totMb = if (indicState.totalBytes > 0) "${indicState.totalBytes / (1024 * 1024)} MB" else "..."
                                        "Downloading ${indicState.fileLabel}: $readMb / $totMb"
                                    }
                                    is IndicModelState.Ready -> "Installed (${indicState.sizeMb} MB) — toggle ON/OFF anytime"
                                    is IndicModelState.Error -> "Download error: ${indicState.message}"
                                },
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = aiState.useIndicHindi && indicState is IndicModelState.Ready,
                            enabled = indicState is IndicModelState.Ready,
                            onCheckedChange = onToggleIndicHindi,
                        )
                    }

                    when (indicState) {
                        is IndicModelState.Downloading -> {
                            val progress = if (indicState.totalBytes > 0) {
                                (indicState.bytesRead.toFloat() / indicState.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(
                                onClick = onCancelIndicDownload,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Cancel Download")
                            }
                        }

                        is IndicModelState.Ready -> {
                            OutlinedButton(
                                onClick = onDeleteIndic,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Remove 188 MB Hindi Pack")
                            }
                        }

                        else -> {
                            Button(
                                onClick = onDownloadIndic,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download IndicConformer-HI (188 MB)")
                            }
                        }
                    }
                }
            }

            // Card 2B: AI Dictionary (Custom Words + Chosen Contacts)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Dictionary",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "${settings.dictionaryEntries.size} saved",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = if (settings.dictionaryEntries.isEmpty()) {
                            "Add custom words and selected contact names so Gemini Live and STT recognize spellings reliably."
                        } else {
                            val preview = settings.dictionaryEntries.take(4).joinToString(", ") { it.word }
                            val extra = if (settings.dictionaryEntries.size > 4) " (+${settings.dictionaryEntries.size - 4} more)" else ""
                            "Active vocabulary: $preview$extra"
                        },
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                android.content.Intent(
                                    context,
                                    com.callpilot.phone.activities.AiDictionaryActivity::class.java,
                                ),
                            )
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Manage Dictionary (Words & Contacts)")
                    }
                }
            }

            // Card 3: API Keys (Pre-seeded from debug local.properties/.env)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "API Keys",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(onClick = { showKeys = !showKeys }) {
                            Icon(
                                imageVector = if (showKeys) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle key visibility",
                            )
                        }
                    }
                    OutlinedTextField(
                        value = geminiInput,
                        onValueChange = {
                            geminiInput = it
                            keysSavedBanner = false
                        },
                        label = { Text("Gemini API Key${if (settings.geminiFromDebugEnv) " (Loaded from debug .env)" else ""}") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = groqInput,
                        onValueChange = {
                            groqInput = it
                            keysSavedBanner = false
                        },
                        label = { Text("Groq API Key${if (settings.groqFromDebugEnv) " (Loaded from debug .env)" else ""}") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onSaveKeys(geminiInput, groqInput)
                            keysSavedBanner = true
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (keysSavedBanner) "Keys Saved" else "Save API Keys")
                    }
                }
            }

            // Card 4: Customizable AI Persona & Voice
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "AI Persona & Voice",
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = assistantName,
                        onValueChange = {
                            assistantName = it
                            personaSavedBanner = false
                        },
                        label = { Text("Assistant Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = ownerName,
                        onValueChange = {
                            ownerName = it
                            personaSavedBanner = false
                        },
                        label = { Text("Your Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    var showVoicePickerSheet by remember { mutableStateOf(false) }
                    GeminiVoicePickerCard(
                        title = "Gemini Live Voice",
                        selectedVoiceId = selectedVoice,
                        ownerName = ownerName,
                        onOpenPicker = { showVoicePickerSheet = true },
                    )
                    if (showVoicePickerSheet) {
                        val voiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        RelayModalBottomSheet(
                            onDismissRequest = { showVoicePickerSheet = false },
                            sheetState = voiceSheetState,
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            GeminiVoicePickerSheetContent(
                                initialVoiceId = selectedVoice,
                                ownerName = ownerName,
                                onSelectVoice = { picked ->
                                    selectedVoice = AiVaultStore.updateActivePersonaVoice(context, picked)
                                    personaSavedBanner = true
                                },
                                onDismiss = { showVoicePickerSheet = false },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = instructions,
                        onValueChange = {
                            instructions = it
                            personaSavedBanner = false
                        },
                        label = { Text("Custom Instructions (optional override)") },
                        placeholder = { Text("Leave blank to use default Jarvis + Hinglish rules") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    RelayAdaptiveButtonRow(
                        horizontalSpacing = 10.dp,
                        verticalSpacing = 8.dp,
                    ) {
                        OutlinedButton(
                            onClick = {
                                assistantName = "Jarvis"
                                ownerName = "Owner"
                                AiVaultStore.resetToDefaultPersona(context)
                                selectedVoice = AiSettingsStore.IN_CALL_DEFAULT_VOICE
                                instructions = ""
                                personaSavedBanner = false
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text("Reset Default", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = {
                                onSavePersona(assistantName, ownerName, selectedVoice, instructions)
                                AiVaultStore.updateActivePersonaVoice(context, selectedVoice)
                                personaSavedBanner = true
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(if (personaSavedBanner) "Saved" else "Save Persona", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiMicWavTestBenchSheetContent(
    aiState: AiCallSessionState,
    indicState: IndicModelState,
    onToggleGroqRescue: (Boolean) -> Unit,
    onToggleIndicHindi: (Boolean) -> Unit,
    onStartMicTest: (withVoiceReply: Boolean) -> Unit,
    onPickWavFile: (withVoiceReply: Boolean) -> Unit,
    onStopTest: () -> Unit,
    onOpenSetup: () -> Unit,
    onDismiss: () -> Unit,
) {
    var withVoiceReply by remember { mutableStateOf(aiState.testBenchVoiceReply) }
    val listState = rememberLazyListState()

    LaunchedEffect(aiState.transcript.size) {
        if (aiState.transcript.isNotEmpty()) {
            listState.animateScrollToItem(aiState.transcript.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI & STT Test Bench",
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = aiState.statusText,
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Live Toggles: Groq ON/OFF, Indic-HI ON/OFF, Two-Way Voice ON/OFF
        RelayFlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            LiveEngineToggleChip(
                label = "Groq",
                enabled = aiState.useGroqRescue,
                onClick = { onToggleGroqRescue(!aiState.useGroqRescue) },
            )
            val indicReady = indicState is IndicModelState.Ready
            LiveEngineToggleChip(
                label = if (indicReady) "Indic-HI" else "Indic-HI (Get)",
                enabled = aiState.useIndicHindi && indicReady,
                onClick = {
                    if (!indicReady) onOpenSetup() else onToggleIndicHindi(!aiState.useIndicHindi)
                },
            )
            LiveEngineToggleChip(
                label = "AI Voice Reply",
                enabled = withVoiceReply,
                onClick = { withVoiceReply = !withVoiceReply },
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

        // Action Buttons: Start/Stop Mic Test + Pick WAV File
        RelayAdaptiveButtonRow(
            horizontalSpacing = 10.dp,
            verticalSpacing = 8.dp,
        ) {
            if (aiState.testBenchMicRunning) {
                Button(
                    onClick = onStopTest,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Mic", maxLines = 1, softWrap = false)
                }
            } else {
                Button(
                    onClick = { onStartMicTest(withVoiceReply) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mic Test", maxLines = 1, softWrap = false)
                }
            }
            OutlinedButton(
                onClick = { onPickWavFile(withVoiceReply) },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minHeight = 46.dp),
            ) {
                Icon(Icons.Outlined.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Test WAV", maxLines = 1, softWrap = false)
            }
        }

        // Transcript Output Box
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (aiState.transcript.isEmpty()) {
                    item(key = "hint") {
                        Text(
                            text = "Tap Mic Test to speak English/Hindi or pick a 16 kHz WAV clip to inspect Phase 1 STT route, latency, SNR, and slot warnings.",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(aiState.transcript, key = { it.id }) { entry ->
                    TranscriptBubble(entry)
                }
            }
        }
    }
}
