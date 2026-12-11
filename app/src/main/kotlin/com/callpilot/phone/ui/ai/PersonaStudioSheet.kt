package com.callpilot.phone.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.callpilot.phone.ai.GeminiTtsPreviewClient
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiCommandAndSummaryClient
import com.callpilot.phone.ai.AiContactPersonaOverride
import com.callpilot.phone.ai.AiDisclosureMode
import com.callpilot.phone.ai.AiPersonaProfile
import com.callpilot.phone.ai.AiSettingsSnapshot
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.GroupCallAction
import com.callpilot.phone.ai.GroupLanguage
import com.callpilot.phone.ai.ReplyLength
import com.callpilot.phone.ai.ResolvedCallProfile
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import kotlinx.coroutines.launch
import java.util.Locale

internal val STUDIO_TONE_TAGS_ROW1 = listOf("Warm", "Formal", "Casual", "Witty")
internal val STUDIO_TONE_TAGS_ROW2 = listOf("Crisp", "Respectful", "Gatekeeper", "Empathetic")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaStudioSheetContent(
    settings: AiSettingsSnapshot,
    personas: List<AiPersonaProfile>,
    activePersonaId: String,
    onSwitchPersona: (String) -> Unit,
    onTryLiveSelfCall: () -> Unit,
    onDismiss: () -> Unit,
    onGenerateMagic: (suspend (String) -> AiCommandAndSummaryClient.GeneratedPersonaDraft)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var editingPersona by remember { mutableStateOf<AiPersonaProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var showImportBox by remember { mutableStateOf(false) }
    var importJsonDraft by remember { mutableStateOf("") }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var showStudioVoicePicker by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            GeminiTtsPreviewClient.stop()
        }
    }

    fun speakPreview(
        personaName: String,
        customGreeting: String,
        lang: GroupLanguage,
        addressOwnerAs: String,
        previewVoice: String? = null,
    ) {
        val ownerFirst = AiSettingsStore.extractFirstName(settings.ownerName) ?: settings.ownerName.ifBlank { "there" }
        val resolvedAddr = addressOwnerAs.replace("{owner}", ownerFirst).ifBlank { "Sir" }
        val sampleText = customGreeting.replace("{owner}", ownerFirst).trim().ifEmpty {
            when (lang) {
                GroupLanguage.HINDI -> "Namaste, main ${personaName.ifBlank { "Jarvis" }} hoon, $ownerFirst ki taraf se baat kar raha hoon. Haan ji, bataiye?"
                else -> "Hi, this is ${personaName.ifBlank { "Jarvis" }} picking up for $ownerFirst — $resolvedAddr stepped away for a moment, how can I help?"
            }
        }
        val locale = if (lang == GroupLanguage.HINDI) Locale.forLanguageTag("en-IN") else Locale.UK
        val resolvedVoice = previewVoice?.trim()?.ifBlank { null } ?: AiVaultStore.effectiveVoiceName(context)
        GeminiTtsPreviewClient.speakPreview(
            context = context,
            text = sampleText,
            voiceName = resolvedVoice,
            fallbackLocale = locale,
            onStatus = { status -> feedbackBanner = status },
        )
    }

    if (editingPersona != null || isCreatingNew) {
        val seed = editingPersona
        PersonaEditorView(
            initial = seed,
            ownerName = settings.ownerName,
            onBack = {
                editingPersona = null
                isCreatingNew = false
            },
            onSpeakPreview = { pName, greeting, lang, addr, pVoice ->
                speakPreview(pName, greeting, lang, addr, pVoice)
            },
            onSave = { draft, launchSelfCall ->
                val saved = AiVaultStore.createOrUpdatePersona(
                    context = context,
                    name = draft.name,
                    ownerStylePrompt = draft.ownerStylePrompt,
                    callerStylePrompt = draft.callerStylePrompt,
                    defaultLanguage = draft.defaultLanguage,
                    addressOwnerAs = draft.addressOwnerAs,
                    voiceName = draft.voiceName,
                    activateNow = true,
                    toneTags = draft.toneTags,
                    replyLength = draft.replyLength,
                    aiDisclosure = draft.aiDisclosure,
                    customCallerPersonaEnabled = draft.customCallerPersonaEnabled,
                    customGreeting = draft.customGreeting,
                    catchphrases = draft.catchphrases,
                    avoidRules = draft.avoidRules,
                    explicitId = if (seed != null && !seed.isLockedDefault) seed.id else null,
                )
                feedbackBanner = "Saved & activated ${saved.name}"
                editingPersona = null
                isCreatingNew = false
                if (launchSelfCall) {
                    onTryLiveSelfCall()
                }
            },
            onGenerateMagic = { desc ->
                onGenerateMagic?.invoke(desc)
                    ?: AiCommandAndSummaryClient.generatePersonaFromDescription(context, desc)
            },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Persona Studio",
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Switch voice vibe, clone Jarvis, or generate your own persona",
                    style = RelayTextTokens.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        feedbackBanner?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = RelayTextTokens.labelMd,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        val studioActivePersona = personas.firstOrNull { it.id == activePersonaId } ?: AiVaultStore.DEFAULT_JARVIS_PERSONA
        val studioCurrentVoice = AiVaultStore.effectiveVoiceName(context, studioActivePersona)
        GeminiVoicePickerCard(
            title = "Active Gemini Voice (${studioActivePersona.name})",
            selectedVoiceId = studioCurrentVoice,
            ownerName = settings.ownerName,
            onOpenPicker = { showStudioVoicePicker = true },
        )

        personas.forEach { persona ->
            val selected = persona.id == activePersonaId
            Surface(
                onClick = {
                    onSwitchPersona(persona.id)
                    feedbackBanner = "Switched active persona to ${persona.name}"
                },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                } else {
                    RelayTheme.colors.surfaceContainerLow
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = persona.name,
                                    style = RelayTextTokens.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (persona.isLockedDefault) {
                                    SmallStudioTag("Default")
                                }
                                if (selected) {
                                    SmallStudioTag("Active", primary = true)
                                }
                            }
                            val shownVoice = AiSettingsStore.voiceDisplayLabel(
                                if (persona.isLockedDefault) AiVaultStore.effectiveVoiceName(context, persona) else persona.voiceName,
                            )
                            Text(
                                text = "${persona.defaultLanguage.label} • Voice $shownVoice • ${persona.replyLength.label}",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Active persona",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Text(
                        text = persona.ownerStylePrompt.replace("{owner}", settings.ownerName.ifBlank { "Owner" }),
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (persona.toneTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            persona.toneTags.take(4).forEach { tag -> SmallStudioTag(tag) }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioActionChip(
                            icon = Icons.AutoMirrored.Outlined.VolumeUp,
                            label = "Hear Greeting",
                            onClick = {
                                val resolvedVoice = if (persona.isLockedDefault) {
                                    AiVaultStore.effectiveVoiceName(context, persona)
                                } else {
                                    persona.voiceName
                                }
                                speakPreview(
                                    persona.name,
                                    persona.customGreeting,
                                    persona.defaultLanguage,
                                    persona.addressOwnerAs,
                                    resolvedVoice,
                                )
                            },
                        )
                        StudioActionChip(
                            icon = Icons.Outlined.Edit,
                            label = if (persona.isLockedDefault) "Clone & Customize" else "Edit",
                            onClick = {
                                editingPersona = if (persona.isLockedDefault) {
                                    persona.copy(
                                        id = "",
                                        name = "${persona.name} Custom",
                                        isLockedDefault = false,
                                    )
                                } else {
                                    persona
                                }
                            },
                        )
                        StudioActionChip(
                            icon = Icons.Outlined.ContentCopy,
                            label = "Share JSON",
                            onClick = {
                                val json = AiVaultStore.exportPersonaPresetJson(persona, settings.ownerName)
                                copyToClipboard(context, "CallPilot Persona ${persona.name}", json)
                                feedbackBanner = "Copied sanitized '${persona.name}' preset JSON"
                            },
                        )
                        if (!persona.isLockedDefault) {
                            StudioActionChip(
                                icon = Icons.Outlined.DeleteOutline,
                                label = "Delete",
                                onClick = {
                                    if (AiVaultStore.deletePersona(context, persona.id)) {
                                        feedbackBanner = "Deleted '${persona.name}'"
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showImportBox) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Paste Persona Preset JSON",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    StudioTextField(
                        value = importJsonDraft,
                        onValueChange = { importJsonDraft = it },
                        placeholder = """{"type":"callpilot_persona_v1",...}""",
                        minHeight = 84,
                    )
                    RelayAdaptiveButtonRow(
                        horizontalSpacing = 8.dp,
                        verticalSpacing = 8.dp,
                    ) {
                        TextButton(
                            onClick = { showImportBox = false },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text("Cancel", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = {
                                val imported = AiVaultStore.importPersonaPresetJson(context, importJsonDraft, activateNow = true)
                                if (imported != null) {
                                    importJsonDraft = ""
                                    showImportBox = false
                                    feedbackBanner = "Imported & activated '${imported.name}'"
                                } else {
                                    feedbackBanner = "Invalid persona JSON preset"
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text("Import", maxLines = 1, softWrap = false)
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
                    val clipText = readClipboardText(context)
                    if (!clipText.isNullOrBlank() && clipText.contains("callpilot_persona")) {
                        importJsonDraft = clipText
                    }
                    showImportBox = !showImportBox
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import JSON", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    editingPersona = null
                    isCreatingNew = true
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("+ Create Persona", style = RelayTextTokens.labelLg, maxLines = 1, softWrap = false)
            }
        }
    }

    if (showStudioVoicePicker) {
        val studioVoiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showStudioVoicePicker = false },
            sheetState = studioVoiceSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            GeminiVoicePickerSheetContent(
                initialVoiceId = AiVaultStore.effectiveVoiceName(context),
                ownerName = settings.ownerName,
                activePersonaLabel = personas.firstOrNull { it.id == activePersonaId }?.name,
                onSelectVoice = { chosenVoice ->
                    val updated = AiVaultStore.updateActivePersonaVoice(context, chosenVoice)
                    feedbackBanner = "Switched Jarvis voice to $updated"
                },
                onDismiss = { showStudioVoicePicker = false },
            )
        }
    }
}

private data class PersonaDraftState(
    val name: String,
    val addressOwnerAs: String,
    val ownerStylePrompt: String,
    val callerStylePrompt: String,
    val defaultLanguage: GroupLanguage,
    val voiceName: String,
    val toneTags: List<String>,
    val replyLength: ReplyLength,
    val aiDisclosure: AiDisclosureMode,
    val customCallerPersonaEnabled: Boolean,
    val customGreeting: String,
    val catchphrases: List<String>,
    val avoidRules: List<String>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PersonaEditorView(
    initial: AiPersonaProfile?,
    ownerName: String,
    onBack: () -> Unit,
    onSpeakPreview: (name: String, greeting: String, lang: GroupLanguage, addressAs: String, voiceName: String) -> Unit,
    onSave: (PersonaDraftState, launchSelfCall: Boolean) -> Unit,
    onGenerateMagic: suspend (String) -> AiCommandAndSummaryClient.GeneratedPersonaDraft,
) {
    val scope = rememberCoroutineScope()
    var magicPrompt by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var magicNotice by remember { mutableStateOf<String?>(null) }

    var nameInput by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var addressAsInput by remember(initial) { mutableStateOf(initial?.addressOwnerAs ?: "Sir") }
    var ownerPromptInput by remember(initial) {
        mutableStateOf(
            initial?.ownerStylePrompt ?: "Natural, poised personal assistant for {owner}. Converse warmly without interrogating callers on Turn 1.",
        )
    }
    var callerPromptInput by remember(initial) {
        mutableStateOf(initial?.callerStylePrompt ?: "Warm, helpful friend tone matching the caller's language naturally.")
    }
    var customCallerEnabled by remember(initial) { mutableStateOf(initial?.customCallerPersonaEnabled ?: false) }
    var defaultLang by remember(initial) { mutableStateOf(initial?.defaultLanguage ?: GroupLanguage.ADAPTIVE) }
    var voiceName by remember(initial) { mutableStateOf(initial?.voiceName ?: "Charon") }
    var toneTags by remember(initial) { mutableStateOf(initial?.toneTags ?: listOf("Warm", "Crisp")) }
    var replyLength by remember(initial) { mutableStateOf(initial?.replyLength ?: ReplyLength.BALANCED) }
    var aiDisclosure by remember(initial) { mutableStateOf(initial?.aiDisclosure ?: AiDisclosureMode.ADAPTIVE) }
    var customGreetingInput by remember(initial) { mutableStateOf(initial?.customGreeting ?: "") }
    var catchphrasesInput by remember(initial) { mutableStateOf(initial?.catchphrases?.joinToString(", ") ?: "") }
    var avoidRulesInput by remember(initial) { mutableStateOf(initial?.avoidRules?.joinToString(", ") ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showEditorVoicePicker by remember { mutableStateOf(false) }

    fun collectDraft(): PersonaDraftState = PersonaDraftState(
        name = nameInput.trim(),
        addressOwnerAs = addressAsInput.trim().ifEmpty { "Sir" },
        ownerStylePrompt = ownerPromptInput.trim().ifEmpty { "Helpful, natural assistant for {owner}." },
        callerStylePrompt = callerPromptInput.trim().ifEmpty { ownerPromptInput.trim() },
        defaultLanguage = defaultLang,
        voiceName = voiceName,
        toneTags = toneTags,
        replyLength = replyLength,
        aiDisclosure = aiDisclosure,
        customCallerPersonaEnabled = customCallerEnabled,
        customGreeting = customGreetingInput.trim(),
        catchphrases = parseCommaList(catchphrasesInput),
        avoidRules = parseCommaList(avoidRulesInput),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin)
            .padding(bottom = 24.dp)
            .imePadding()
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to personas")
            }
            Text(
                text = if (initial != null && initial.id.isNotBlank()) "Edit ${initial.name}" else "Create Custom Persona",
                style = RelayTextTokens.titleLg,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        // 1-Line Magic AI Generator
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "1-Line Magic AI Generator",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                StudioTextField(
                    value = magicPrompt,
                    onValueChange = { magicPrompt = it },
                    placeholder = "e.g. Strict executive secretary for clients in crisp English",
                    minHeight = 46,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = magicNotice ?: "Auto-fills style, voice, tags & boundaries",
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (magicPrompt.isBlank() || isGenerating) return@Button
                            isGenerating = true
                            magicNotice = null
                            scope.launch {
                                val draft = onGenerateMagic(magicPrompt)
                                nameInput = draft.name
                                ownerPromptInput = draft.ownerStylePrompt
                                callerPromptInput = draft.callerStylePrompt
                                defaultLang = draft.defaultLanguage
                                addressAsInput = draft.addressOwnerAs
                                voiceName = draft.voiceName
                                toneTags = draft.toneTags
                                replyLength = draft.replyLength
                                aiDisclosure = draft.aiDisclosure
                                customGreetingInput = draft.customGreeting
                                catchphrasesInput = draft.catchphrases.joinToString(", ")
                                avoidRulesInput = draft.avoidRules.joinToString(", ")
                                isGenerating = false
                                magicNotice = if (draft.usedAi) "Drafted with Gemini AI" else "Drafted offline preset"
                            }
                        },
                        shape = CircleShape,
                        enabled = !isGenerating && magicPrompt.isNotBlank(),
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Generate with AI", style = RelayTextTokens.labelMd)
                    }
                }
            }
        }

        validationError?.let { err ->
            Text(err, style = RelayTextTokens.labelMd, color = MaterialTheme.colorScheme.error)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StudioFieldLabel("Persona Name")
                StudioTextField(value = nameInput, onValueChange = { nameInput = it }, placeholder = "e.g. Executive", minHeight = 44)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StudioFieldLabel("Call ${ownerName.ifBlank { "Owner" }} As")
                StudioTextField(value = addressAsInput, onValueChange = { addressAsInput = it }, placeholder = "Sir / Boss", minHeight = 44)
            }
        }

        GeminiVoicePickerCard(
            title = "Gemini Live Voice",
            selectedVoiceId = voiceName,
            ownerName = ownerName,
            onOpenPicker = { showEditorVoicePicker = true },
        )

        StudioFieldLabel("Language Style")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GroupLanguage.entries.forEach { lang ->
                StudioSelectableChip(
                    label = lang.label,
                    selected = defaultLang == lang,
                    onClick = { defaultLang = lang },
                )
            }
        }

        StudioFieldLabel("Tone Vibe Tags")
        StudioToneTagRows(
            selectedTags = toneTags,
            onToggleTag = { tag ->
                toneTags = if (tag in toneTags) toneTags - tag else toneTags + tag
            },
        )

        StudioFieldLabel("Reply Length")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReplyLength.entries.forEach { len ->
                StudioSelectableChip(
                    label = len.label,
                    selected = replyLength == len,
                    onClick = { replyLength = len },
                )
            }
        }

        StudioFieldLabel("AI Identity Disclosure")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AiDisclosureMode.entries.forEach { mode ->
                StudioSelectableChip(
                    label = mode.label,
                    selected = aiDisclosure == mode,
                    onClick = { aiDisclosure = mode },
                )
            }
        }

        StudioFieldLabel("Behavior & Speaking Instructions (use {owner} for owner name)")
        StudioTextField(
            value = ownerPromptInput,
            onValueChange = { ownerPromptInput = it },
            placeholder = "Speak warmly and naturally...",
            minHeight = 76,
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Customize caller tone separately",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Keep your chat vibe with Jarvis distinct from how he greets callers",
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = customCallerEnabled,
                    onCheckedChange = { customCallerEnabled = it },
                )
            }
        }

        if (customCallerEnabled) {
            StudioFieldLabel("Caller-Facing Style Override")
            StudioTextField(
                value = callerPromptInput,
                onValueChange = { callerPromptInput = it },
                placeholder = "How the AI sounds on external phone calls...",
                minHeight = 68,
            )
        }

        StudioFieldLabel("Custom Opening Greeting (Optional)")
        StudioTextField(
            value = customGreetingInput,
            onValueChange = { customGreetingInput = it },
            placeholder = "Leave blank for smart adaptive greeting",
            minHeight = 46,
        )

        StudioFieldLabel("Catchphrases (comma-separated, optional)")
        StudioTextField(
            value = catchphrasesInput,
            onValueChange = { catchphrasesInput = it },
            placeholder = "Right away, Noted cleanly",
            minHeight = 44,
        )

        StudioFieldLabel("Never-Say / Avoid Rules (comma-separated)")
        StudioTextField(
            value = avoidRulesInput,
            onValueChange = { avoidRulesInput = it },
            placeholder = "Never use yaar or bro, Never rush",
            minHeight = 44,
        )

        // Voice Preview & Live Test Bar
        RelayAdaptiveButtonRow(
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            OutlinedButton(
                onClick = {
                    onSpeakPreview(
                        nameInput.ifBlank { "Jarvis" },
                        customGreetingInput,
                        defaultLang,
                        addressAsInput,
                        voiceName,
                    )
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Hear Greeting", maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = {
                    if (nameInput.trim().isEmpty()) {
                        validationError = "Enter a persona name first."
                        return@OutlinedButton
                    }
                    onSave(collectDraft(), true)
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Try Live", maxLines = 1, softWrap = false)
            }
        }

        RelayAdaptiveButtonRow(
            horizontalSpacing = 10.dp,
            verticalSpacing = 8.dp,
            equalizeWhenSingleRow = false,
        ) {
            TextButton(
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    if (nameInput.trim().isEmpty()) {
                        validationError = "Please enter a persona name."
                        return@Button
                    }
                    validationError = null
                    onSave(collectDraft(), false)
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Save Persona", style = RelayTextTokens.labelLg, maxLines = 1, softWrap = false)
            }
        }
    }

    if (showEditorVoicePicker) {
        val voiceSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        RelayModalBottomSheet(
            onDismissRequest = { showEditorVoicePicker = false },
            sheetState = voiceSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            GeminiVoicePickerSheetContent(
                initialVoiceId = voiceName,
                ownerName = ownerName,
                activePersonaLabel = nameInput.ifBlank { "this persona" },
                onSelectVoice = { picked -> voiceName = picked },
                onDismiss = { showEditorVoicePicker = false },
            )
        }
    }
}

@Composable
fun ContactPersonaOverrideSheetContent(
    contactName: String,
    phoneNumber: String,
    resolvedProfile: ResolvedCallProfile,
    personas: List<AiPersonaProfile>,
    onSave: (
        assignedPersonaId: String?,
        defaultLanguage: GroupLanguage?,
        tonePrompt: String,
        toneTags: List<String>,
        replyLength: ReplyLength?,
        aiDisclosure: AiDisclosureMode?,
        customGreeting: String,
        avoidRules: List<String>,
        busyAction: GroupCallAction?,
    ) -> Unit,
    onResetToInherited: () -> Unit,
    onDismiss: () -> Unit,
    onSaveModePolicies: (Map<AssistantMode, GroupCallAction>) -> Unit = {},
    applyTopBarInsets: Boolean = true,
) {
    val existing = resolvedProfile.contactOverride
    var selectedPersonaId by remember(existing) { mutableStateOf(existing?.assignedPersonaId) }
    var selectedLang by remember(existing) { mutableStateOf(existing?.defaultLanguage) }
    var selectedPolicyMode by remember(existing) { mutableStateOf(AssistantMode.BUSY) }
    var modePolicies by remember(existing) { mutableStateOf(existing?.modePolicies.orEmpty()) }
    var toneTags by remember(existing) { mutableStateOf(existing?.toneTags.orEmpty()) }
    var selectedReplyLen by remember(existing) { mutableStateOf(existing?.replyLength) }
    var selectedDisclosure by remember(existing) { mutableStateOf(existing?.aiDisclosure) }
    var tonePromptInput by remember(existing) { mutableStateOf(existing?.tonePrompt.orEmpty()) }
    var greetingInput by remember(existing) { mutableStateOf(existing?.customGreeting.orEmpty()) }
    var avoidRulesInput by remember(existing) { mutableStateOf(existing?.avoidRules?.joinToString(", ").orEmpty()) }

    val labelName = contactName.ifBlank { phoneNumber.ifBlank { "Contact" } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (applyTopBarInsets) {
                    Modifier.relayTopBarInsets()
                } else {
                    Modifier
                },
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RelayDimens.pageMargin, vertical = 16.dp)
            .imePadding()
            .navigationBarsPadding(),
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
                Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        text = "$labelName • AI Persona",
                        style = RelayTextTokens.titleLg,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = resolvedProfile.sourceLabel,
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Priority: This Contact -> Caller Group -> Global Active Persona. Any fields left on 'Inherit' follow ${resolvedProfile.callerGroup?.name ?: "Global"} automatically.",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }

        StudioFieldLabel("Assigned Persona")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioSelectableChip(
                label = "Inherit",
                selected = selectedPersonaId == null,
                onClick = { selectedPersonaId = null },
            )
            personas.forEach { persona ->
                StudioSelectableChip(
                    label = persona.name,
                    selected = selectedPersonaId == persona.id,
                    onClick = { selectedPersonaId = persona.id },
                )
            }
        }

        StudioFieldLabel("Language Override")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioSelectableChip(
                label = "Inherit",
                selected = selectedLang == null,
                onClick = { selectedLang = null },
            )
            GroupLanguage.entries.forEach { lang ->
                StudioSelectableChip(
                    label = lang.label,
                    selected = selectedLang == lang,
                    onClick = { selectedLang = lang },
                )
            }
        }

        StudioFieldLabel("Call Action by Assistant Mode")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AssistantMode.entries.filter { it != AssistantMode.OFF }.forEach { mode ->
                val hasOverride = modePolicies.containsKey(mode)
                StudioSelectableChip(
                    label = if (hasOverride) "${mode.label} •" else mode.label,
                    selected = selectedPolicyMode == mode,
                    onClick = { selectedPolicyMode = mode },
                )
            }
        }
        val activeModeAction = modePolicies[selectedPolicyMode]
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioSelectableChip(
                label = "Inherit",
                selected = activeModeAction == null,
                onClick = { modePolicies = modePolicies - selectedPolicyMode },
            )
            listOf(GroupCallAction.SCREEN_FIRST, GroupCallAction.RING_DIRECTLY).forEach { act ->
                StudioSelectableChip(
                    label = act.label,
                    selected = activeModeAction == act,
                    onClick = { modePolicies = modePolicies + (selectedPolicyMode to act) },
                )
            }
        }

        StudioFieldLabel("Tone Vibe Tags")
        StudioToneTagRows(
            selectedTags = toneTags,
            onToggleTag = { tag ->
                toneTags = if (tag in toneTags) toneTags - tag else toneTags + tag
            },
        )

        StudioFieldLabel("Reply Length")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioSelectableChip(
                label = "Inherit",
                selected = selectedReplyLen == null,
                onClick = { selectedReplyLen = null },
            )
            ReplyLength.entries.forEach { len ->
                StudioSelectableChip(
                    label = len.label,
                    selected = selectedReplyLen == len,
                    onClick = { selectedReplyLen = len },
                )
            }
        }

        StudioFieldLabel("AI Identity Disclosure")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioSelectableChip(
                label = "Inherit",
                selected = selectedDisclosure == null,
                onClick = { selectedDisclosure = null },
            )
            AiDisclosureMode.entries.forEach { mode ->
                StudioSelectableChip(
                    label = mode.label,
                    selected = selectedDisclosure == mode,
                    onClick = { selectedDisclosure = mode },
                )
            }
        }

        StudioFieldLabel("Special Instructions for $labelName")
        StudioTextField(
            value = tonePromptInput,
            onValueChange = { tonePromptInput = it },
            placeholder = "e.g. Address respectfully as Sir; always ask if assignment update needed",
            minHeight = 70,
        )

        StudioFieldLabel("Custom Opening Greeting (Optional)")
        StudioTextField(
            value = greetingInput,
            onValueChange = { greetingInput = it },
            placeholder = "Optional greeting line specifically for $labelName",
            minHeight = 46,
        )

        StudioFieldLabel("Never-Say / Avoid Rules (comma-separated)")
        StudioTextField(
            value = avoidRulesInput,
            onValueChange = { avoidRulesInput = it },
            placeholder = "e.g. Never joke, Never use yaar",
            minHeight = 44,
        )

        RelayAdaptiveButtonRow(
            horizontalSpacing = 10.dp,
            verticalSpacing = 8.dp,
            equalizeWhenSingleRow = false,
        ) {
            if (existing != null) {
                OutlinedButton(
                    onClick = onResetToInherited,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text("Reset to Inherited", maxLines = 1, softWrap = false)
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
            Button(
                onClick = {
                    onSaveModePolicies(modePolicies)
                    onSave(
                        selectedPersonaId,
                        selectedLang,
                        tonePromptInput.trim(),
                        toneTags,
                        selectedReplyLen,
                        selectedDisclosure,
                        greetingInput.trim(),
                        parseCommaList(avoidRulesInput),
                        modePolicies[AssistantMode.BUSY],
                    )
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Save Rule", style = RelayTextTokens.labelLg, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun StudioToneTagRows(
    selectedTags: List<String>,
    onToggleTag: (String) -> Unit,
) {
    RelayFlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 8.dp,
        verticalSpacing = 8.dp,
    ) {
        (STUDIO_TONE_TAGS_ROW1 + STUDIO_TONE_TAGS_ROW2).forEach { tag ->
            StudioSelectableChip(
                label = tag,
                selected = tag in selectedTags,
                onClick = { onToggleTag(tag) },
            )
        }
    }
}

@Composable
internal fun StudioSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = label,
            style = RelayTextTokens.labelMd,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun StudioFieldLabel(text: String) {
    Text(
        text = text,
        style = RelayTextTokens.labelLg,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun StudioTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    minHeight: Int = 46,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = RelayTheme.colors.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = RelayTextTokens.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                inner()
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = minHeight.dp)
                .padding(12.dp),
        )
    }
}

@Composable
private fun SmallStudioTag(
    text: String,
    primary: Boolean = false,
) {
    Surface(
        shape = CircleShape,
        color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = if (primary) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            style = RelayTextTokens.labelSm,
            color = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun StudioActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
            Text(label, style = RelayTextTokens.labelSm, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

internal fun parseCommaList(raw: String): List<String> =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

internal fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

internal fun readClipboardText(context: Context): String? = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching null
    cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
}.getOrNull()
