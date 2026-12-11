package com.callpilot.phone.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.callpilot.phone.ai.bridge.BridgeHealth
import com.callpilot.phone.ai.bridge.BridgeUiState
import com.callpilot.phone.ai.bridge.health
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

enum class RelayTab {
    RECENT,
    CONTACTS,
    ASSISTANT,
    KEYPAD,
}

/**
 * Applies top & horizontal safe-drawing insets so sticky screen headers clear the status bar
 * and display cutouts cleanly without overlapping system notification icons.
 */
@Composable
fun Modifier.relayTopBarInsets(): Modifier = windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
)

/**
 * ModalBottomSheet constrained below top system bars & cutouts so sheet surfaces, rounded corners,
 * and handles stay beneath the notification bar while padding bottom navigation & IME cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(containerColor),
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        ),
        sheetState = sheetState,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        dragHandle = dragHandle,
        contentWindowInsets = {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
        },
        content = content,
    )
}

internal fun computeAvatarInitials(name: String, maxLetters: Int): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "#"
    val sb = StringBuilder(maxLetters)
    var index = 0
    var atWordStart = true
    while (index < trimmed.length && sb.length < maxLetters) {
        val cp = trimmed.codePointAt(index)
        val charCount = Character.charCount(cp)
        if (Character.isWhitespace(cp)) {
            atWordStart = true
        } else if (atWordStart) {
            if (Character.isLetterOrDigit(cp)) {
                sb.appendCodePoint(Character.toUpperCase(cp))
                atWordStart = false
            }
        }
        index += charCount
    }
    return sb.toString().ifEmpty { "#" }
}

@Composable
fun RelayAvatar(
    photoUri: String?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    borderColor: Color? = null,
    borderWidth: Dp = 2.dp,
) {
    val maxLetters = if (size <= 24.dp) 1 else 2
    val initials = remember(name, maxLetters) { computeAvatarInitials(name, maxLetters) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .then(
                if (borderColor != null) Modifier.border(borderWidth, borderColor, CircleShape) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            style = when {
                size >= 96.dp -> RelayTextTokens.displayLg
                size >= 56.dp -> RelayTextTokens.headlineMd
                size >= 38.dp -> RelayTextTokens.titleMd
                size >= 28.dp -> RelayTextTokens.labelMd
                else -> RelayTextTokens.labelSm.copy(fontSize = 9.sp, lineHeight = 10.sp)
            },
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
        if (!photoUri.isNullOrBlank()) {
            val context = LocalContext.current
            val sizePx = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
            var photoLoadFailed by remember(photoUri) { mutableStateOf(false) }
            if (!photoLoadFailed) {
                val request = remember(photoUri, sizePx) {
                    ImageRequest.Builder(context)
                        .data(photoUri)
                        .size(sizePx, sizePx)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { photoLoadFailed = true },
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape),
                )
            }
        }
    }
}

@Composable
fun RelaySettingsIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(40.dp),
        shape = CircleShape,
        color = RelayTheme.colors.surfaceContainerLow,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "Open dialer settings",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun RelaySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search name or number",
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Surface(
        onClick = { focusRequester.requestFocus() },
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = if (isFocused) RelayTheme.colors.surfaceContainerLowest else RelayTheme.colors.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = RelayTextTokens.bodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            onQueryChange("")
                            focusManager.clearFocus()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun RelayFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .semantics { this.selected = selected },
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = RelayTextTokens.labelMd,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (badge != null) {
                Text(
                    text = badge,
                    style = RelayTextTokens.labelSm,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun RelayBottomNavBar(
    selectedTab: RelayTab,
    onTabSelected: (RelayTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = RelayTheme.colors.surfaceContainerLowest,
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RelayBottomNavItem(
                    label = "Home",
                    selected = selectedTab == RelayTab.RECENT || selectedTab == RelayTab.KEYPAD,
                    selectedIcon = Icons.Filled.Home,
                    unselectedIcon = Icons.Outlined.Home,
                    onClick = { onTabSelected(RelayTab.RECENT) },
                    modifier = Modifier.weight(1f),
                )
                RelayBottomNavItem(
                    label = "Contacts",
                    selected = selectedTab == RelayTab.CONTACTS,
                    selectedIcon = Icons.Filled.People,
                    unselectedIcon = Icons.Outlined.People,
                    onClick = { onTabSelected(RelayTab.CONTACTS) },
                    modifier = Modifier.weight(1f),
                )
                RelayBottomNavItem(
                    label = "Jarvis",
                    selected = selectedTab == RelayTab.ASSISTANT,
                    selectedIcon = Icons.Filled.AutoAwesome,
                    unselectedIcon = Icons.Outlined.AutoAwesome,
                    onClick = { onTabSelected(RelayTab.ASSISTANT) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RelayBottomNavItem(
    label: String,
    selected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = label }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .padding(horizontal = 20.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else unselectedIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = label,
            style = RelayTextTokens.labelSm.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
fun RelayDefaultDialerBanner(
    onSetDefaultClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Set CallPilot as default Phone app",
                style = RelayTextTokens.titleMd,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Required for incoming call UI, call screening, and full dialer replacement.",
                style = RelayTextTokens.bodySm,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Not now",
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onSetDefaultClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("Set as default", style = RelayTextTokens.labelMd, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
fun RelayBridgeStatusBanner(
    bridgeState: BridgeUiState,
    onActionClick: () -> Unit,
    onDismissOffBanner: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val health = bridgeState.health
    if (health == BridgeHealth.ON) return

    val isBroken = health == BridgeHealth.BROKEN
    val containerColor = if (isBroken) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
    }
    val borderColor = if (isBroken) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.40f)
    } else {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
    }
    val contentColor = if (isBroken) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    val titleText = if (isBroken) "Call Bridge Broken" else "Call Bridge is OFF"
    val bodyText = if (isBroken) {
        bridgeState.errorMessage ?: bridgeState.statusDetail
    } else if (bridgeState.isPaired) {
        "AI calls cannot hear SIM audio while the bridge is OFF. Turn it ON before letting Jarvis handle calls."
    } else {
        "1-time Wireless Debugging setup is required before Jarvis can hear or speak inside real SIM calls."
    }
    val primaryActionText = when {
        isBroken -> "Fix Bridge"
        bridgeState.isPaired -> "Turn On"
        else -> "Setup Bridge"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (isBroken) Icons.Outlined.ErrorOutline else Icons.Outlined.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = titleText,
                    style = RelayTextTokens.titleMd,
                    color = contentColor,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = if (isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                ) {
                    Text(
                        text = if (isBroken) "BROKEN" else "OFF",
                        style = RelayTextTokens.labelSm,
                        color = if (isBroken) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onTertiary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = bodyText,
                style = RelayTextTokens.bodySm,
                color = contentColor.copy(alpha = 0.90f),
            )
            RelayFlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 8.dp,
                verticalSpacing = 6.dp,
                horizontalAlignment = Alignment.End,
            ) {
                if (!isBroken && onDismissOffBanner != null) {
                    TextButton(onClick = onDismissOffBanner) {
                        Text(
                            text = "Not now",
                            style = RelayTextTokens.labelMd,
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Button(
                    onClick = onActionClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (isBroken) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = primaryActionText,
                        style = RelayTextTokens.labelMd,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
fun RelayOngoingCallBanner(
    callerName: String,
    statusText: String,
    onReturnToCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onReturnToCall,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(16.dp),
        color = RelayTheme.colors.successContainer,
        border = BorderStroke(1.dp, RelayTheme.colors.success.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(RelayTheme.colors.success),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhoneInTalk,
                    contentDescription = null,
                    tint = RelayTheme.colors.onSuccess,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = callerName.ifBlank { "Ongoing call" },
                    style = RelayTextTokens.titleMd,
                    color = RelayTheme.colors.onSuccessContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$statusText • Tap to return",
                    style = RelayTextTokens.bodySm,
                    color = RelayTheme.colors.onSuccessContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
fun RelayUnderDevelopmentBadge(
    modifier: Modifier = Modifier,
    text: String = "Under development",
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            text = text,
            style = RelayTextTokens.labelSm.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun RelayUnderDevelopmentDialog(
    featureName: String,
    description: String = "This AI assistant capability is planned for Phase 2 (Shizuku + AI call handling) and is currently under development. All standard dialer features work normally.",
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RelayTheme.colors.surfaceContainerLowest,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = featureName,
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RelayUnderDevelopmentBadge()
                Text(
                    text = description,
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text("Got it", style = RelayTextTokens.labelLg)
            }
        },
    )
}

/**
 * Lays out action buttons horizontally whenever every button fits on a single line without wrapping,
 * and gracefully flows onto additional rows on compact widths or large font scales instead of
 * crushing labels into narrow multi-line vertical columns.
 */
@Composable
fun RelayAdaptiveButtonRow(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 8.dp,
    @Suppress("UNUSED_PARAMETER") equalizeWhenSingleRow: Boolean = true,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable () -> Unit,
) {
    RelayFlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalSpacing = horizontalSpacing,
        verticalSpacing = verticalSpacing,
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}

/**
 * Lightweight, Compose-BOM-safe wrapping row that arranges chips, badges, or compact actions across
 * lines without horizontal overflow clipping or ABI mismatches across Compose dependencies.
 */
@Composable
fun RelayFlowRow(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 8.dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(
        modifier = modifier,
        content = content,
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, 0) {}
        }
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }

        val rows = mutableListOf<MutableList<androidx.compose.ui.layout.Placeable>>()
        val rowWidths = mutableListOf<Int>()
        val rowHeights = mutableListOf<Int>()

        var curRow = mutableListOf<androidx.compose.ui.layout.Placeable>()
        var curW = 0
        var curH = 0

        placeables.forEach { p ->
            val needW = if (curRow.isEmpty()) p.width else curW + hGap + p.width
            if (curRow.isNotEmpty() && needW > maxW) {
                rows += curRow
                rowWidths += curW
                rowHeights += curH
                curRow = mutableListOf(p)
                curW = p.width
                curH = p.height
            } else {
                curRow += p
                curW = needW
                if (p.height > curH) curH = p.height
            }
        }
        if (curRow.isNotEmpty()) {
            rows += curRow
            rowWidths += curW
            rowHeights += curH
        }

        val layoutW = if (constraints.hasBoundedWidth) {
            maxOf(constraints.minWidth, rowWidths.maxOrNull() ?: 0)
        } else {
            (rowWidths.maxOrNull() ?: 0).coerceAtLeast(constraints.minWidth)
        }
        val layoutH = (rowHeights.sum() + vGap * (rows.size - 1).coerceAtLeast(0))
            .coerceAtLeast(constraints.minHeight)

        layout(layoutW, layoutH) {
            var y = 0
            rows.forEachIndexed { rIdx, rowItems ->
                val rowW = rowWidths[rIdx]
                val rowH = rowHeights[rIdx]
                var x = horizontalAlignment.align(rowW, layoutW, LayoutDirection.Ltr)
                rowItems.forEach { p ->
                    p.placeRelative(x, y + (rowH - p.height) / 2)
                    x += p.width + hGap
                }
                y += rowH + vGap
            }
        }
    }
}
