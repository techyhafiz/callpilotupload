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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.GeminiTtsPreviewClient
import com.callpilot.phone.ai.GeminiVoiceOption
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import java.util.Locale

private enum class VoiceSamplePreset(
    val label: String,
    val buildLine: (option: GeminiVoiceOption, ownerFirst: String) -> String,
    val isHindiLocale: Boolean = false,
) {
    INTRO(
        label = "Voice Intro",
        buildLine = { opt, owner -> opt.sampleDialogue.replace("{owner}", owner) },
    ),
    PARTY(
        label = "Busy / Party",
        buildLine = { _, owner ->
            "Hey! $owner is at a party for the next couple of hours and can't answer right now. Tell me if it's urgent or leave a quick message."
        },
    ),
    HINGLISH(
        label = "Hinglish",
        buildLine = { _, owner ->
            "Namaste! Main Jarvis bol raha hoon. $owner abhi thode busy hain—aap apna message bata dijiye, main note kar leta hoon."
        },
        isHindiLocale = true,
    ),
}

/**
 * Clean, uncomplicated inline Voice selector card that displays the current Gemini voice,
 * lets the user play a quick sample right away, or open the full Voice Picker & Sample Dialog sheet.
 */
@Composable
fun GeminiVoicePickerCard(
    selectedVoiceId: String,
    ownerName: String,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Jarvis Voice",
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val voiceOpt = remember(selectedVoiceId) { AiSettingsStore.voiceOptionFor(selectedVoiceId) }
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }
    val isPreviewingThis = previewState.activeVoiceId.equals(voiceOpt.id, ignoreCase = true) &&
        (previewState.isLoading || previewState.isPlaying)

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    Surface(
        onClick = {
            GeminiTtsPreviewClient.stop()
            onOpenPicker()
        },
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = voiceOpt.id,
                        style = RelayTextTokens.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = voiceOpt.tagline,
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = {
                        if (isPreviewingThis) {
                            GeminiTtsPreviewClient.stop()
                        } else {
                            GeminiTtsPreviewClient.speakPreview(
                                context = context,
                                text = voiceOpt.sampleDialogue.replace("{owner}", ownerFirst),
                                voiceName = voiceOpt.id,
                                fallbackLocale = Locale.UK,
                            )
                        }
                    },
                    shape = CircleShape,
                    color = if (isPreviewingThis) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (previewState.isLoading && isPreviewingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        } else {
                            Icon(
                                imageVector = if (isPreviewingThis) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                contentDescription = if (isPreviewingThis) "Stop ${voiceOpt.id} sample" else "Listen to ${voiceOpt.id}",
                                tint = if (isPreviewingThis) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = if (isPreviewingThis) "Stop" else "Listen",
                            style = RelayTextTokens.labelMd,
                            color = if (isPreviewingThis) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = "Choose voice",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "Tap here to compare all ${AiSettingsStore.VOICE_CATALOG.size} Gemini voices & hear sample dialogs",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Simple, uncluttered Light-Theme Voice Picker with 1-tap sample dialog auditioning.
 */
@Composable
fun GeminiVoicePickerSheetContent(
    initialVoiceId: String,
    ownerName: String,
    onSelectVoice: (String) -> Unit,
    onDismiss: () -> Unit,
    activePersonaLabel: String? = null,
) {
    val context = LocalContext.current
    val previewState by GeminiTtsPreviewClient.previewState.collectAsStateWithLifecycle()
    val ownerFirst = remember(ownerName) {
        AiSettingsStore.extractFirstName(ownerName) ?: ownerName.ifBlank { "there" }
    }

    var selectedVoice by remember(initialVoiceId) {
        mutableStateOf(AiSettingsStore.voiceOptionFor(initialVoiceId).id)
    }
    var selectedPreset by remember { mutableStateOf(VoiceSamplePreset.INTRO) }
    var useCustomText by remember { mutableStateOf(false) }
    var customLine by remember {
        mutableStateOf("Hi! $ownerFirst isn't available right now. Tell me how I can help.")
    }

    DisposableEffect(Unit) {
        onDispose { GeminiTtsPreviewClient.stop() }
    }

    fun playVoiceSample(opt: GeminiVoiceOption) {
        val script = if (useCustomText && customLine.isNotBlank()) {
            customLine.trim()
        } else {
            selectedPreset.buildLine(opt, ownerFirst)
        }
        val locale = if (!useCustomText && selectedPreset.isHindiLocale) {
            Locale.forLanguageTag("en-IN")
        } else {
            Locale.UK
        }
        GeminiTtsPreviewClient.speakPreview(
            context = context,
            text = script,
            voiceName = opt.id,
            fallbackLocale = locale,
        )
    }

    val chosenOption = remember(selectedVoice) { AiSettingsStore.voiceOptionFor(selectedVoice) }
    val previewText = if (useCustomText) {
        customLine.ifBlank { "Enter a phrase to hear" }
    } else {
        selectedPreset.buildLine(chosenOption, ownerFirst)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Choose Gemini Voice",
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (!activePersonaLabel.isNullOrBlank()) {
                        "Tap Listen to hear sample dialog • Applies to $activePersonaLabel"
                    } else {
                        "Tap Listen to hear a real sample dialog in each voice"
                    },
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = {
                GeminiTtsPreviewClient.stop()
                onDismiss()
            }) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        // Sample Dialog Preset Bar (non-complicated 1-tap script chooser)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Sample dialog to hear",
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RelayFlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                ) {
                    VoiceSamplePreset.entries.forEach { preset ->
                        val active = !useCustomText && selectedPreset == preset
                        Surface(
                            onClick = {
                                if (!active) {
                                    GeminiTtsPreviewClient.stop()
                                }
                                useCustomText = false
                                selectedPreset = preset
                            },
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Text(
                                text = preset.label,
                                style = RelayTextTokens.labelSm,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            GeminiTtsPreviewClient.stop()
                            useCustomText = !useCustomText
                        },
                        shape = CircleShape,
                        color = if (useCustomText) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            if (useCustomText) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                tint = if (useCustomText) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Custom phrase",
                                style = RelayTextTokens.labelSm,
                                color = if (useCustomText) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                if (useCustomText) {
                    OutlinedTextField(
                        value = customLine,
                        onValueChange = { customLine = it },
                        placeholder = { Text("Type anything to hear in this voice") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "\"$previewText\"",
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val liveStatus = previewState.statusMessage
        if (!liveStatus.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = liveStatus,
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    if (previewState.isLoading || previewState.isPlaying) {
                        TextButton(onClick = { GeminiTtsPreviewClient.stop() }) {
                            Text("Stop")
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 370.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(AiSettingsStore.VOICE_CATALOG, key = { it.id }) { voice ->
                val isSelected = voice.id.equals(selectedVoice, ignoreCase = true)
                val isThisActive = previewState.activeVoiceId.equals(voice.id, ignoreCase = true) &&
                    (previewState.isLoading || previewState.isPlaying)
                Surface(
                    onClick = {
                        if (!selectedVoice.equals(voice.id, ignoreCase = true)) {
                            GeminiTtsPreviewClient.stop()
                            selectedVoice = voice.id
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    } else {
                        RelayTheme.colors.surfaceContainerLowest
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            RelayFlowRow(
                                horizontalSpacing = 6.dp,
                                verticalSpacing = 4.dp,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Text(
                                    text = voice.id,
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = "• ${voice.tagline}",
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                voice.badge?.let { badgeText ->
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = badgeText,
                                            style = RelayTextTokens.labelSm,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = voice.description,
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(
                            onClick = {
                                selectedVoice = voice.id
                                if (isThisActive) {
                                    GeminiTtsPreviewClient.stop()
                                } else {
                                    playVoiceSample(voice)
                                }
                            },
                            shape = CircleShape,
                            color = if (isThisActive) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (previewState.isLoading && isThisActive) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isThisActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                        contentDescription = if (isThisActive) "Stop ${voice.id}" else "Listen to ${voice.id}",
                                        tint = if (isThisActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = if (isThisActive) "Stop" else "Listen",
                                    style = RelayTextTokens.labelMd,
                                    color = if (isThisActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        RelayAdaptiveButtonRow(
            horizontalSpacing = 10.dp,
            verticalSpacing = 8.dp,
            equalizeWhenSingleRow = false,
        ) {
            OutlinedButton(
                onClick = {
                    GeminiTtsPreviewClient.stop()
                    onDismiss()
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    GeminiTtsPreviewClient.stop()
                    onSelectVoice(chosenOption.id)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Use ${chosenOption.id}", maxLines = 1, softWrap = false)
            }
        }
    }
}
