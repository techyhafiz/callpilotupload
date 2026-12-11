package com.callpilot.phone.ui.main

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.RelaySettingsIconButton
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.PhonexaBodyFont
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

private data class DialKeySpec(
    val digit: Char,
    val letters: String?,
    val supportsLongPress: Boolean,
)

private val DIAL_KEY_ROWS = listOf(
    listOf(
        DialKeySpec('1', " ", supportsLongPress = true),
        DialKeySpec('2', "ABC", supportsLongPress = true),
        DialKeySpec('3', "DEF", supportsLongPress = true),
    ),
    listOf(
        DialKeySpec('4', "GHI", supportsLongPress = true),
        DialKeySpec('5', "JKL", supportsLongPress = true),
        DialKeySpec('6', "MNO", supportsLongPress = true),
    ),
    listOf(
        DialKeySpec('7', "PQRS", supportsLongPress = true),
        DialKeySpec('8', "TUV", supportsLongPress = true),
        DialKeySpec('9', "WXYZ", supportsLongPress = true),
    ),
    listOf(
        DialKeySpec('*', null, supportsLongPress = false),
        DialKeySpec('0', "+", supportsLongPress = true),
        DialKeySpec('#', null, supportsLongPress = false),
    ),
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun KeypadScreen(
    uiState: DialerMainUiState,
    onOpenSettings: () -> Unit,
    onDigitPress: (Char) -> Unit,
    onDigitLongPress: (Char) -> Unit,
    onBackspaceClick: () -> Unit,
    onBackspaceLongClick: () -> Unit,
    onSelectSuggestion: (KeypadSuggestion) -> Unit,
    onCallSuggestion: (KeypadSuggestion) -> Unit,
    onSaveNumber: (String) -> Unit,
    onCallClick: () -> Unit,
    onCallLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPasteNumber: (String) -> Unit = { pasted -> pasted.forEach(onDigitPress) },
    onOpenMatchedContact: (org.fossify.commons.models.contacts.Contact) -> Unit = {},
    onPlaceAiCall: (number: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
    isSheetMode: Boolean = false,
    onDismissSheet: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboardManager = LocalClipboardManager.current
    var showAskAiSheet by remember { mutableStateOf(false) }

    val triggerHaptic: (HapticFeedbackType) -> Unit = { type ->
        if (uiState.dialpadVibration) {
            haptic.performHapticFeedback(type)
        }
    }

    val hasSuggestions = uiState.exactContactMatch == null && uiState.keypadSuggestions.isNotEmpty()

    Column(
        modifier = modifier
            .then(
                if (isSheetMode) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 640.dp)
                        .navigationBarsPadding()
                } else {
                    Modifier.fillMaxSize()
                },
            )
            .background(MaterialTheme.colorScheme.surface),
    ) {
        if (!isSheetMode) {
            // Sticky Header (1-to-1 shell parity with Recent)
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .relayTopBarInsets()
                        .padding(horizontal = RelayDimens.pageMargin)
                        .padding(top = 14.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RelaySettingsIconButton(onClick = onOpenSettings)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RelayDimens.pageMargin)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Keypad",
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RelaySettingsIconButton(onClick = onOpenSettings)
                    if (onDismissSheet != null) {
                        IconButton(onClick = onDismissSheet) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close keypad",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Bottom-anchored container on normal/tall heights, scrollable fallback on compact/landscape screens
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isCompactHeight = maxHeight < 500.dp
            val containerModifier = if (isCompactHeight) {
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RelayDimens.pageMargin)
            } else {
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = RelayDimens.pageMargin)
            }
            Column(
                modifier = containerModifier,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top flexible zone: Number Readout + Contact Match Pill / T9 Suggestions / Save Number
                val topZoneModifier = if (isCompactHeight) {
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp)
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 12.dp)
                }
                Column(
                    modifier = topZoneModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val numberScrollState = rememberScrollState()
                    LaunchedEffect(uiState.formattedDialedNumber) {
                        numberScrollState.scrollTo(numberScrollState.maxValue)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Spacer(Modifier.size(48.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClickLabel = if (uiState.dialedNumber.isEmpty()) "Paste hint" else null,
                                    onLongClickLabel = if (uiState.dialedNumber.isNotEmpty()) "Copy number" else "Paste number",
                                    onClick = {
                                        if (uiState.dialedNumber.isEmpty()) {
                                            Toast.makeText(context, "Long-press here to paste a number", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onLongClick = {
                                        if (uiState.dialedNumber.isNotEmpty()) {
                                            clipboardManager.setText(AnnotatedString(uiState.dialedNumber))
                                            triggerHaptic(HapticFeedbackType.LongPress)
                                            Toast.makeText(context, "Number copied", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val pasted = clipboardManager.getText()?.text
                                                ?.filter { it.isDigit() || it in "+#*,;" }
                                                ?.take(24)
                                                .orEmpty()
                                            if (pasted.isNotEmpty()) {
                                                onPasteNumber(pasted)
                                                triggerHaptic(HapticFeedbackType.LongPress)
                                                Toast.makeText(context, "Number pasted", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "No phone number in clipboard", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = uiState.formattedDialedNumber.ifEmpty { "Enter number" },
                                style = if (uiState.dialedNumber.isEmpty()) {
                                    RelayTextTokens.titleLg.copy(fontFamily = PhonexaBodyFont)
                                } else {
                                    RelayTextTokens.monoDisplay
                                },
                                color = if (uiState.dialedNumber.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.horizontalScroll(numberScrollState),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    enabled = uiState.dialedNumber.isNotEmpty(),
                                    role = Role.Button,
                                    onClickLabel = "Delete digit",
                                    onLongClickLabel = "Clear number",
                                    onClick = onBackspaceClick,
                                    onLongClick = {
                                        triggerHaptic(HapticFeedbackType.LongPress)
                                        onBackspaceLongClick()
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                contentDescription = "Delete last digit",
                                tint = if (uiState.dialedNumber.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                // State 1: Exact Contact Match Pill (keypad_1: px-3 py-1, 20dp avatar)
                val matchedContact = uiState.exactContactMatch
                if (matchedContact != null) {
                    Surface(
                        onClick = { onOpenMatchedContact(matchedContact) },
                        shape = CircleShape,
                        color = RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RelayAvatar(
                                photoUri = uiState.exactContactPhotoUri,
                                name = uiState.exactContactName,
                                size = 20.dp,
                            )
                            val matchLabel = if (uiState.exactContactTypeLabel.isNotBlank()) {
                                "${uiState.exactContactName} • ${uiState.exactContactTypeLabel}"
                            } else {
                                uiState.exactContactName
                            }
                            Text(
                                text = matchLabel,
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else if (hasSuggestions) {
                    // State 3: Live T9 Matching Suggestions Card (scrolls inside top flexible zone)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { if (isCompactHeight) it else it.weight(1f, fill = false) }
                            .heightIn(max = 176.dp),
                    ) {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(
                                items = uiState.keypadSuggestions,
                                key = { idx, s -> "${s.contact.rawId}_${s.phoneNumber}_$idx" },
                            ) { idx, suggestion ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    )
                                }
                                SuggestionRow(
                                    suggestion = suggestion,
                                    onRowClick = { onCallSuggestion(suggestion) },
                                    onFillClick = { onSelectSuggestion(suggestion) },
                                )
                            }
                        }
                    }
                }

                // State 2 / 3: Save Number Secondary Pill (consistent height so layout stays steady)
                if (uiState.dialedNumber.isNotEmpty() && uiState.exactContactMatch == null) {
                    Surface(
                        onClick = { onSaveNumber(uiState.dialedNumber) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = "Save number",
                                style = RelayTextTokens.labelMd,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            // 3x4 Numeric Keypad with constant keyHeight and keyGap so keys never move
            val keyHeight = 58.dp
            val keyGap = 10.dp

            Column(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(keyGap),
            ) {
                DIAL_KEY_ROWS.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(keyGap),
                    ) {
                        row.forEach { key ->
                            val longPressLabel = when (key.digit) {
                                '0' -> "Insert plus"
                                '1' -> "Call voicemail"
                                in '2'..'9' -> "Speed dial ${key.digit}"
                                else -> null
                            }
                            val keyClickModifier = if (key.supportsLongPress) {
                                Modifier.combinedClickable(
                                    role = Role.Button,
                                    onLongClickLabel = longPressLabel,
                                    onClick = {
                                        triggerHaptic(HapticFeedbackType.TextHandleMove)
                                        onDigitPress(key.digit)
                                    },
                                    onLongClick = {
                                        triggerHaptic(HapticFeedbackType.LongPress)
                                        onDigitLongPress(key.digit)
                                    },
                                )
                            } else {
                                Modifier.clickable(role = Role.Button) {
                                    triggerHaptic(HapticFeedbackType.TextHandleMove)
                                    onDigitPress(key.digit)
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLowest,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(keyHeight)
                                    .clip(CircleShape)
                                    .then(keyClickModifier),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = key.digit.toString(),
                                        style = RelayTextTokens.keypadDigit,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (key.digit == '1') {
                                        Spacer(Modifier.height(3.dp))
                                        Icon(
                                            imageVector = Icons.Outlined.Voicemail,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    } else if (key.letters != null) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = key.letters,
                                            style = RelayTextTokens.labelSm.copy(lineHeight = 11.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Bottom Call Actions: Ask AI + Call (grid-cols-2 gap-3, min-h-12)
            Row(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = { showAskAiSheet = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = "Ask AI",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            role = Role.Button,
                            onLongClickLabel = "Call with SIM picker",
                            onClick = onCallClick,
                            onLongClick = {
                                triggerHaptic(HapticFeedbackType.LongPress)
                                onCallLongClick()
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "Call",
                            style = RelayTextTokens.labelLg,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showAskAiSheet) {
        val targetName = uiState.exactContactName.ifBlank {
            uiState.formattedDialedNumber.ifBlank { "Any contact or number" }
        }
        val targetPhoto = uiState.exactContactPhotoUri
        RelayModalBottomSheet(
            onDismissRequest = { showAskAiSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AskAiToCallSheetContent(
                recipientName = targetName,
                recipientNumber = uiState.dialedNumber,
                recipientPhoto = targetPhoto,
                allowEditingNumber = uiState.dialedNumber.isBlank(),
                initialPrompt = if (uiState.dialedNumber.isNotBlank()) "" else null,
                contacts = uiState.contacts,
                onPlaceAiCall = { targetNumber, name, objective ->
                    showAskAiSheet = false
                    onPlaceAiCall(targetNumber, name, objective)
                },
                onDismiss = { showAskAiSheet = false },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionRow(
    suggestion: KeypadSuggestion,
    onRowClick: () -> Unit,
    onFillClick: () -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val annotatedNumber = remember(suggestion.formattedNumber, suggestion.match.matchedDigitRange, primaryColor) {
        buildAnnotatedString {
            append(suggestion.formattedNumber)
            val range = suggestion.match.matchedDigitRange
            if (range != null && range.first >= 0 && range.last < suggestion.formattedNumber.length) {
                addStyle(
                    style = SpanStyle(color = primaryColor, fontWeight = FontWeight.SemiBold),
                    start = range.first,
                    end = range.last + 1,
                )
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Call ${suggestion.displayName}",
                onLongClickLabel = "Fill number",
                onClick = onRowClick,
                onLongClick = onFillClick,
            )
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RelayAvatar(
                photoUri = suggestion.contact.photoUri,
                name = suggestion.displayName,
                size = 32.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = suggestion.displayName,
                    style = RelayTextTokens.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = annotatedNumber,
                    style = RelayTextTokens.monoSm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onFillClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.NorthWest,
                contentDescription = "Fill number",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
