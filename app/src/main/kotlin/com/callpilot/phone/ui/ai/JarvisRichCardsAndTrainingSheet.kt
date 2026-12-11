package com.callpilot.phone.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.JarvisCardRow
import com.callpilot.phone.ai.JarvisChatMessage
import com.callpilot.phone.ai.JarvisContactAlias
import com.callpilot.phone.ai.JarvisQuickAction
import com.callpilot.phone.ai.JarvisRichCard
import com.callpilot.phone.ai.JarvisRichCardKind
import com.callpilot.phone.ai.JarvisTrainingRule
import com.callpilot.phone.ai.TrainingCategory
import com.callpilot.phone.ui.components.RelayAdaptiveButtonRow
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.models.contacts.Contact

private data class StarterPresetItem(
    val category: TrainingCategory,
    val instruction: String,
    val appliesToLiveCalls: Boolean,
)

private val STARTER_TRAINING_PRESETS = listOf(
    StarterPresetItem(
        category = TrainingCategory.STYLE_PREFERENCE,
        instruction = "Keep chat replies sharp and under 2 sentences unless detailed analysis is requested.",
        appliesToLiveCalls = true,
    ),
    StarterPresetItem(
        category = TrainingCategory.BEHAVIOR_RULE,
        instruction = "Always screen unknown numbers politely and never share personal schedule, OTPs, or home address.",
        appliesToLiveCalls = true,
    ),
    StarterPresetItem(
        category = TrainingCategory.CALLER_FAQ,
        instruction = "Ask delivery agents to leave parcels at reception or main security gate if unanswered.",
        appliesToLiveCalls = true,
    ),
)

/**
 * Renders structured interactive cards (call log, transcript, executive briefing,
 * draft SMS/WhatsApp, or safety confirmation gate) inside a Jarvis reply bubble.
 * Strictly Light Theme.
 */
@Composable
fun JarvisRichCardView(
    card: JarvisRichCard,
    messageId: Long,
    onQuickAction: (JarvisQuickAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConfirm = card.kind == JarvisRichCardKind.CONFIRMATION_GATE
    val isDraft = card.kind == JarvisRichCardKind.DRAFT_MESSAGE
    val isBriefing = card.kind == JarvisRichCardKind.BRIEFING_SUMMARY || card.kind == JarvisRichCardKind.ANALYTICS_SUMMARY

    val containerBg = when {
        isConfirm && card.resolvedState == null -> Color(0xFFFEF2F2)
        isConfirm && card.resolvedState == "CONFIRMED" -> Color(0xFFF0FDF4)
        isDraft -> Color(0xFFFFFBEB)
        isBriefing -> RelayTheme.colors.surfaceContainerLow
        else -> RelayTheme.colors.surfaceContainerLowest
    }
    val borderColor = when {
        isConfirm && card.resolvedState == null -> Color(0xFFFECACA)
        isDraft -> Color(0xFFFDE68A)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    }
    val badgeBg = when {
        isConfirm -> Color(0xFFFEE2E2)
        isDraft -> Color(0xFFFEF3C7)
        else -> Color(0xFFE0F2F1)
    }
    val badgeText = when {
        isConfirm -> Color(0xFF991B1B)
        isDraft -> Color(0xFF92400E)
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerBg,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = when (card.kind) {
                            JarvisRichCardKind.CONFIRMATION_GATE -> Icons.Outlined.WarningAmber
                            JarvisRichCardKind.DRAFT_MESSAGE -> Icons.Outlined.Sms
                            JarvisRichCardKind.BRIEFING_SUMMARY,
                            JarvisRichCardKind.ANALYTICS_SUMMARY,
                            -> Icons.Outlined.AutoAwesome
                            else -> Icons.Outlined.Call
                        },
                        contentDescription = null,
                        tint = badgeText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (card.badge.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeBg,
                    ) {
                        Text(
                            text = card.badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (card.subtitle.isNotBlank()) {
                Text(
                    text = card.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (card.rows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    card.rows.forEach { row ->
                        JarvisCardRowItem(
                            row = row,
                            messageId = messageId,
                            onQuickAction = onQuickAction,
                        )
                    }
                }
            }

            if (card.resolvedState != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF1F5F9),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (card.resolvedState == "CONFIRMED") Icons.Outlined.Check else Icons.Outlined.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (card.resolvedState == "CONFIRMED") "Action confirmed" else "Cancelled",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (card.primaryAction != null || card.secondaryAction != null) {
                RelayFlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalSpacing = 8.dp,
                    verticalSpacing = 6.dp,
                ) {
                    card.primaryAction?.let { primary ->
                        val isDanger = primary.style.equals("danger", ignoreCase = true)
                        Button(
                            onClick = { onQuickAction(primary.copy(targetId = primary.targetId ?: messageId)) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDanger) Color(0xFFB91C1C) else MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Text(
                                text = primary.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    card.secondaryAction?.let { secondary ->
                        OutlinedButton(
                            onClick = { onQuickAction(secondary.copy(targetId = secondary.targetId ?: messageId)) },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Text(
                                text = secondary.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JarvisCardRowItem(
    row: JarvisCardRow,
    messageId: Long,
    onQuickAction: (JarvisQuickAction) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = RelayTheme.colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.subtitle.isNotBlank()) {
                    Text(
                        text = row.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (row.primaryActionType != null && row.primaryActionLabel != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFE0F2F1),
                    modifier = Modifier.clickable {
                        onQuickAction(
                            JarvisQuickAction(
                                label = row.primaryActionLabel,
                                actionType = row.primaryActionType,
                                targetId = row.primaryActionTargetId ?: messageId,
                                payload = row.primaryActionPayload,
                                extra = row.primaryActionExtra,
                            ),
                        )
                    },
                ) {
                    Text(
                        text = row.primaryActionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            if (row.secondaryActionType != null && row.secondaryActionLabel != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF1F5F9),
                    modifier = Modifier.clickable {
                        onQuickAction(
                            JarvisQuickAction(
                                label = row.secondaryActionLabel,
                                actionType = row.secondaryActionType,
                                targetId = messageId,
                                payload = row.secondaryActionPayload,
                            ),
                        )
                    },
                ) {
                    Text(
                        text = row.secondaryActionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * Interactive "Train Jarvis" Studio Sheet where the user teaches persistent behavioral rules,
 * reply preferences, caller FAQ facts, and contact nicknames/aliases across Chat & Live Calls.
 */
@Composable
fun JarvisTrainingStudioSheetContent(
    rules: List<JarvisTrainingRule>,
    aliases: List<JarvisContactAlias>,
    contacts: List<Contact>,
    onAddRule: (TrainingCategory, String, Boolean) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
    onToggleRuleLiveCalls: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onUpsertAlias: (String, String, String) -> Unit,
    onDeleteAlias: (Long) -> Unit,
    onTestPrompt: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Rules & Knowledge, 1 = Contact Aliases
    var selectedCategory by remember { mutableStateOf(TrainingCategory.STYLE_PREFERENCE) }
    var ruleDraft by remember { mutableStateOf("") }
    var applyToLiveCalls by remember { mutableStateOf(true) }

    var aliasDraft by remember { mutableStateOf("") }
    var contactSearchDraft by remember { mutableStateOf("") }
    var selectedPhoneDraft by remember { mutableStateOf("") }
    var sandboxDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFE0F2F1),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp),
                    )
                }
                Column {
                    Text(
                        text = "Train Jarvis",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Teach preferences, caller FAQs & contact nicknames",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close training studio",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                0 to "Rules & Facts (${rules.size})",
                1 to "Nicknames (${aliases.size})",
            ).forEach { (idx, title) ->
                val active = selectedTab == idx
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                    border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { selectedTab = idx },
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (selectedTab == 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Teach New Rule",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        RelayFlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalSpacing = 6.dp,
                            verticalSpacing = 6.dp,
                        ) {
                            TrainingCategory.entries.forEach { cat ->
                                val picked = selectedCategory == cat
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (picked) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                    modifier = Modifier.clickable {
                                        selectedCategory = cat
                                        applyToLiveCalls = cat.appliesToLiveCallsByDefault
                                    },
                                ) {
                                    Text(
                                        text = cat.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (picked) Color.White else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = ruleDraft,
                            onValueChange = { ruleDraft = it },
                            placeholder = {
                                Text(
                                    text = "e.g. Keep chat replies brief, or Gate closes at 10 PM",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            singleLine = false,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Apply to live AI calls too",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Switch(
                                checked = applyToLiveCalls,
                                onCheckedChange = { applyToLiveCalls = it },
                            )
                        }

                        RelayAdaptiveButtonRow(
                            horizontalSpacing = 8.dp,
                            verticalSpacing = 8.dp,
                            equalizeWhenSingleRow = false,
                        ) {
                            Button(
                                onClick = {
                                    val clean = ruleDraft.trim()
                                    if (clean.isNotEmpty()) {
                                        onAddRule(selectedCategory, clean, applyToLiveCalls)
                                        ruleDraft = ""
                                    }
                                },
                                enabled = ruleDraft.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text("Save Training Rule", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = {
                                    STARTER_TRAINING_PRESETS.forEach { preset ->
                                        onAddRule(preset.category, preset.instruction, preset.appliesToLiveCalls)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text("Add Starter Pack", color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                if (rules.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No trained rules yet. Add your first rule or tap 'Add Starter Pack' above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    rules.forEach { rule ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    RelayFlowRow(
                                        horizontalSpacing = 6.dp,
                                        verticalSpacing = 4.dp,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0xFFE0F2F1),
                                        ) {
                                            Text(
                                                text = rule.category.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                        if (rule.appliesToLiveCalls) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color(0xFFECFDF5),
                                            ) {
                                                Text(
                                                    text = "Live Calls",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF047857),
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier
                                                        .clickable { onToggleRuleLiveCalls(rule.id, false) }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = rule.instruction,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { onToggleRule(rule.id, it) },
                                )
                                IconButton(onClick = { onDeleteRule(rule.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete training rule",
                                        tint = Color(0xFFB91C1C),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val filteredContacts = remember(contactSearchDraft, contacts) {
                val q = contactSearchDraft.trim().lowercase()
                if (q.isEmpty()) contacts.take(8)
                else contacts.filter { c ->
                    c.name.lowercase().contains(q) || c.phoneNumbers.any { it.value.contains(q) }
                }.take(8)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RelayTheme.colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Map Nickname to Saved Contact",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = aliasDraft,
                            onValueChange = { aliasDraft = it },
                            label = { Text("Nickname (e.g. Papa, Boss)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = contactSearchDraft,
                            onValueChange = { contactSearchDraft = it },
                            label = { Text("Contact Name or Search") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (filteredContacts.isNotEmpty()) {
                            RelayFlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalSpacing = 6.dp,
                                verticalSpacing = 6.dp,
                            ) {
                                filteredContacts.forEach { contact ->
                                    val phone = contact.phoneNumbers.firstOrNull()?.value.orEmpty()
                                    if (phone.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = RelayTheme.colors.surfaceContainerLowest,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                            modifier = Modifier.clickable {
                                                contactSearchDraft = contact.name
                                                selectedPhoneDraft = phone
                                            },
                                        ) {
                                            Text(
                                                text = contact.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = selectedPhoneDraft,
                            onValueChange = { selectedPhoneDraft = it },
                            label = { Text("Phone Number") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                val a = aliasDraft.trim()
                                val cName = contactSearchDraft.trim()
                                val ph = selectedPhoneDraft.trim()
                                if (a.isNotEmpty() && ph.isNotEmpty()) {
                                    onUpsertAlias(a, cName.ifBlank { ph }, ph)
                                    aliasDraft = ""
                                    contactSearchDraft = ""
                                    selectedPhoneDraft = ""
                                }
                            },
                            enabled = aliasDraft.isNotBlank() && selectedPhoneDraft.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save Nickname Mapping")
                        }
                    }
                }

                if (aliases.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No nicknames saved yet. Example: say 'Papa is Ramesh' or add above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    aliases.forEach { alias ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "'${alias.alias}' -> ${alias.contactName}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = alias.phoneNumber,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onDeleteAlias(alias.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete alias",
                                        tint = Color(0xFFB91C1C),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sandbox mini-test bar inside Training Studio
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = sandboxDraft,
                    onValueChange = { sandboxDraft = it },
                    placeholder = { Text("Test Jarvis with current training...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        val p = sandboxDraft.trim()
                        if (p.isNotEmpty()) {
                            sandboxDraft = ""
                            onTestPrompt(p)
                            onDismiss()
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = "Test prompt",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/**
 * Dialog triggered when tapping "Teach" on any Jarvis reply bubble so the user
 * can save a specific correction rule right from conversation context.
 */
@Composable
fun JarvisTeachFeedbackDialog(
    message: JarvisChatMessage,
    onDismiss: () -> Unit,
    onSaveCorrection: (instruction: String, appliesToLiveCalls: Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Teach Jarvis From This Reply",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            JarvisTeachFeedbackContent(
                message = message,
                onDismiss = onDismiss,
                onSaveCorrection = onSaveCorrection,
                showButtonsInsideContent = false,
            )
        },
        confirmButton = {},
    )
}

@Composable
fun JarvisTeachFeedbackContent(
    message: JarvisChatMessage,
    onDismiss: () -> Unit,
    onSaveCorrection: (instruction: String, appliesToLiveCalls: Boolean) -> Unit,
    showButtonsInsideContent: Boolean = true,
) {
    var correction by remember(message.id) { mutableStateOf("") }
    var applyLive by remember(message.id) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showButtonsInsideContent) {
            Text(
                text = "Teach Jarvis From This Reply",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = RelayTheme.colors.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Text(
                text = message.text.take(180),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp),
            )
        }
        OutlinedTextField(
            value = correction,
            onValueChange = { correction = it },
            label = { Text("How should Jarvis handle this?") },
            placeholder = { Text("e.g. Be shorter next time, or ask before calling") },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Also apply to live AI calls",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Switch(
                checked = applyLive,
                onCheckedChange = { applyLive = it },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.padding(horizontal = 4.dp))
            Button(
                onClick = {
                    val clean = correction.trim()
                    if (clean.isNotEmpty()) {
                        onSaveCorrection(clean, applyLive)
                    }
                },
                enabled = correction.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Save Correction")
            }
        }
    }
}
