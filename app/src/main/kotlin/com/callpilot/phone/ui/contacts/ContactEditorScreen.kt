package com.callpilot.phone.ui.contacts

import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.callpilot.phone.helpers.AccountUtils
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.ui.components.RelayModalBottomSheet
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.PhonexaBodyFont
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

data class ContactEditorPhone(
    val id: Long,
    val dataId: Long = -1L,
    val number: String = "",
    val type: Int = ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
    val label: String = "",
)

data class ContactEditorBaseline(
    val firstName: String = "",
    val lastName: String = "",
    val phones: List<Pair<String, Int>> = emptyList(),
    val selectedAccountIndex: Int = 0,
    val selectedCategories: List<String> = emptyList(),
    val email: String = "",
    val company: String = "",
    val notes: String = "",
    val photoUri: String? = null,
    val isPhotoRemoved: Boolean = false,
    val callerBgUri: String? = null,
    val isCallerBgRemoved: Boolean = false,
)

data class ContactEditorState(
    val isNewContact: Boolean = true,
    val firstName: String = "",
    val lastName: String = "",
    val phones: List<ContactEditorPhone> = listOf(ContactEditorPhone(id = 1L)),
    val nextPhoneRowId: Long = 2L,
    val availableAccounts: List<AccountUtils.ContactAccount> = emptyList(),
    val selectedAccountIndex: Int = 0,
    val canSelectAccount: Boolean = true,
    val availableCategories: List<String> = ContactCategoryHelper.DEFAULT_CATEGORIES,
    val selectedCategories: List<String> = emptyList(),
    val email: String = "",
    val company: String = "",
    val notes: String = "",
    val photoUri: String? = null,
    val isPhotoRemoved: Boolean = false,
    val callerBgUri: String? = null,
    val isCallerBgRemoved: Boolean = false,
    val isSaving: Boolean = false,
    val validationError: String? = null,
    val baseline: ContactEditorBaseline = ContactEditorBaseline(
        firstName = firstName.trim(),
        lastName = lastName.trim(),
        phones = phones.map { it.number.trim() to it.type },
        selectedAccountIndex = selectedAccountIndex,
        selectedCategories = selectedCategories.map { it.trim() },
        email = email.trim(),
        company = company.trim(),
        notes = notes.trim(),
        photoUri = photoUri,
        isPhotoRemoved = isPhotoRemoved,
        callerBgUri = callerBgUri,
        isCallerBgRemoved = isCallerBgRemoved,
    ),
) {
    val hasUnsavedChanges: Boolean
        get() = firstName.trim() != baseline.firstName ||
            lastName.trim() != baseline.lastName ||
            phones.map { it.number.trim() to it.type } != baseline.phones ||
            selectedAccountIndex != baseline.selectedAccountIndex ||
            selectedCategories.map { it.trim() } != baseline.selectedCategories ||
            email.trim() != baseline.email ||
            company.trim() != baseline.company ||
            notes.trim() != baseline.notes ||
            photoUri != baseline.photoUri ||
            isPhotoRemoved != baseline.isPhotoRemoved ||
            callerBgUri != baseline.callerBgUri ||
            isCallerBgRemoved != baseline.isCallerBgRemoved

    val secondaryFilledCount: Int
        get() {
            var count = 0
            if (email.isNotBlank()) count++
            if (company.isNotBlank()) count++
            if (notes.isNotBlank()) count++
            if (!callerBgUri.isNullOrBlank() && !isCallerBgRemoved) count++
            return count
        }

    fun hasSaveableContent(): Boolean {
        return firstName.isNotBlank() ||
            lastName.isNotBlank() ||
            email.isNotBlank() ||
            company.isNotBlank() ||
            notes.isNotBlank() ||
            phones.any { it.number.isNotBlank() }
    }
}

data class ContactEditorSubmitData(
    val firstName: String,
    val lastName: String,
    val phones: List<ContactEditorPhone>,
    val selectedAccountIndex: Int,
    val selectedCategories: List<String>,
    val email: String,
    val company: String,
    val notes: String,
    val isCallerBgRemoved: Boolean,
    val isPhotoRemoved: Boolean = false,
)

private val CardShape = RoundedCornerShape(20.dp)
private val CardBorderColor = Color(0xFFDBE4E5)
private val InsetDividerColor = Color(0xFFECEEEE)
private val SyncGreen = Color(0xFF166534)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactEditorScreen(
    state: ContactEditorState,
    onStateChange: (ContactEditorState) -> Unit,
    onClose: () -> Unit,
    onSave: (ContactEditorSubmitData) -> Unit,
    onPickGoogleAccount: () -> Unit,
    onPickCallerBg: () -> Unit,
    modifier: Modifier = Modifier,
    onAddCustomCategory: (String) -> Unit = {},
    onPickPhoto: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
) {
    var showAccountSheet by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showMoreFields by rememberSaveable { mutableStateOf(false) }
    var addingCustomCategory by remember { mutableStateOf(false) }
    var customCategoryDraft by remember { mutableStateOf("") }

    val chevronRotation by animateFloatAsState(
        targetValue = if (showMoreFields) 180f else 0f,
        label = "more_fields_chevron",
    )

    val handleCloseAttempt = {
        if (!state.isSaving) {
            if (state.hasUnsavedChanges) {
                showDiscardDialog = true
            } else {
                onClose()
            }
        }
    }

    BackHandler(enabled = true) {
        handleCloseAttempt()
    }

    val attemptSave = {
        if (!state.isSaving) {
            val pendingCustom = customCategoryDraft.trim()
            val resolvedCategories = if (pendingCustom.isNotEmpty()) {
                val existing = state.availableCategories.firstOrNull { it.equals(pendingCustom, ignoreCase = true) }
                val target = existing ?: pendingCustom
                val updatedAvailable = if (existing == null) state.availableCategories + target else state.availableCategories
                val updatedSelected = if (state.selectedCategories.any { it.equals(target, ignoreCase = true) }) {
                    state.selectedCategories
                } else {
                    state.selectedCategories + target
                }
                onAddCustomCategory(target)
                customCategoryDraft = ""
                addingCustomCategory = false
                onStateChange(
                    state.copy(
                        availableCategories = updatedAvailable,
                        selectedCategories = updatedSelected,
                    )
                )
                updatedSelected
            } else {
                state.selectedCategories
            }

            if (!state.hasSaveableContent()) {
                onStateChange(state.copy(validationError = "Enter a name or phone number"))
            } else {
                onStateChange(state.copy(validationError = null))
                onSave(
                    ContactEditorSubmitData(
                        firstName = state.firstName.trim(),
                        lastName = state.lastName.trim(),
                        phones = state.phones.map { it.copy(number = it.number.trim()) },
                        selectedAccountIndex = state.selectedAccountIndex,
                        selectedCategories = resolvedCategories.map { it.trim() }.filter { it.isNotEmpty() },
                        email = state.email.trim(),
                        company = state.company.trim(),
                        notes = state.notes.trim(),
                        isCallerBgRemoved = state.isCallerBgRemoved,
                        isPhotoRemoved = state.isPhotoRemoved,
                    )
                )
            }
        }
    }

    val commitCustomCategory = {
        val raw = customCategoryDraft.trim()
        if (raw.isNotEmpty()) {
            val existing = state.availableCategories.firstOrNull { it.equals(raw, ignoreCase = true) }
            val target = existing ?: raw
            val updatedAvailable = if (existing == null) state.availableCategories + target else state.availableCategories
            val updatedSelected = if (state.selectedCategories.any { it.equals(target, ignoreCase = true) }) {
                state.selectedCategories
            } else {
                state.selectedCategories + target
            }
            onAddCustomCategory(target)
            onStateChange(
                state.copy(
                    availableCategories = updatedAvailable,
                    selectedCategories = updatedSelected,
                )
            )
        }
        customCategoryDraft = ""
        addingCustomCategory = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Sticky Top Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .relayTopBarInsets()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = handleCloseAttempt,
                    enabled = !state.isSaving,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Text(
                    text = if (state.isNewContact) "New Contact" else "Edit Contact",
                    style = RelayTextTokens.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )

                Surface(
                    onClick = attemptSave,
                    enabled = !state.isSaving,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.defaultMinSize(minWidth = 84.dp, minHeight = 40.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = if (state.isSaving) "Saving" else "Save",
                            style = RelayTextTokens.labelLg,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = CardBorderColor)

        // Scrollable Body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!state.validationError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = state.validationError,
                            style = RelayTextTokens.bodyMd,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Card 1: Hero Initials Monogram + Save to Account Pill
            val selectedAccount = state.availableAccounts.getOrNull(state.selectedAccountIndex)
                ?: AccountUtils.ContactAccount("", "", "Device storage (Local)")
            val isGoogle = selectedAccount.type == AccountUtils.GOOGLE_ACCOUNT_TYPE
            val initials = buildString {
                state.firstName.trim().firstOrNull()?.let { append(it.uppercaseChar()) }
                state.lastName.trim().firstOrNull()?.let { append(it.uppercaseChar()) }
            }

            Surface(
                shape = CardShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val hasActivePhoto = !state.isPhotoRemoved && !state.photoUri.isNullOrBlank()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .clickable(enabled = !state.isSaving, role = Role.Button) { onPickPhoto() }
                            .testTag("contact_editor_avatar_photo"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hasActivePhoto) {
                            AsyncImage(
                                model = state.photoUri,
                                contentDescription = "Change contact photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else if (initials.isNotEmpty()) {
                            Text(
                                text = initials,
                                style = RelayTextTokens.titleLg,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Add contact photo",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (state.canSelectAccount) RelayTheme.colors.surfaceContainerLow else MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, CardBorderColor),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .let { base ->
                                if (state.canSelectAccount && !state.isSaving) {
                                    base.clickable(role = Role.Button) { showAccountSheet = true }
                                } else {
                                    base
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (isGoogle) SyncGreen else MaterialTheme.colorScheme.outline),
                                    )
                                    Text(
                                        text = if (state.canSelectAccount) "SAVE TO ACCOUNT" else "SYNCED GOOGLE ACCOUNT",
                                        style = RelayTextTokens.labelSm.copy(fontSize = 10.sp, letterSpacing = 0.7.sp),
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = selectedAccount.label,
                                    style = RelayTextTokens.labelLg.copy(fontSize = 13.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (state.canSelectAccount) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Choose account",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = { if (!state.isSaving) onPickPhoto() },
                            enabled = !state.isSaving,
                            shape = CircleShape,
                            color = RelayTheme.colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, CardBorderColor),
                            modifier = Modifier.testTag("contact_editor_pick_photo"),
                        ) {
                            Text(
                                text = if (hasActivePhoto) "Change photo" else "Add photo",
                                style = RelayTextTokens.labelSm,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (hasActivePhoto) {
                            Surface(
                                onClick = { if (!state.isSaving) onRemovePhoto() },
                                enabled = !state.isSaving,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                modifier = Modifier.testTag("contact_editor_remove_photo"),
                            ) {
                                Text(
                                    text = "Remove photo",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Card 2: Grouped Name Card (First name + Last name)
            Surface(
                shape = CardShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "NAME",
                        style = RelayTextTokens.labelSm.copy(letterSpacing = 0.8.sp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 13.dp, bottom = 2.dp),
                    )

                    InsetLabeledField(
                        label = "First name",
                        value = state.firstName,
                        placeholder = "Enter first name",
                        enabled = !state.isSaving,
                        onValueChange = { next ->
                            onStateChange(state.copy(firstName = next, validationError = null))
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                    )

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = InsetDividerColor,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    InsetLabeledField(
                        label = "Last name",
                        value = state.lastName,
                        placeholder = "Enter last name",
                        enabled = !state.isSaving,
                        onValueChange = { next ->
                            onStateChange(state.copy(lastName = next, validationError = null))
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                    )
                }
            }

            // Card 3: Grouped Phone Numbers Card
            Surface(
                shape = CardShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "PHONE NUMBERS",
                            style = RelayTextTokens.labelSm.copy(letterSpacing = 0.8.sp),
                            color = MaterialTheme.colorScheme.primary,
                        )

                        Surface(
                            onClick = {
                                if (!state.isSaving) {
                                    val newRow = ContactEditorPhone(id = state.nextPhoneRowId)
                                    onStateChange(
                                        state.copy(
                                            phones = state.phones + newRow,
                                            nextPhoneRowId = state.nextPhoneRowId + 1L,
                                        )
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Add number",
                                    style = RelayTextTokens.labelSm.copy(letterSpacing = 0.2.sp),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    state.phones.forEachIndexed { index, phoneRow ->
                        if (index > 0) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = InsetDividerColor,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        PhoneEditorRow(
                            phoneRow = phoneRow,
                            canDeleteRow = state.phones.size > 1,
                            enabled = !state.isSaving,
                            onNumberChange = { updatedNumber ->
                                val updatedList = state.phones.mapIndexed { idx, row ->
                                    if (idx == index) row.copy(number = updatedNumber) else row
                                }
                                onStateChange(state.copy(phones = updatedList, validationError = null))
                            },
                            onTypeChange = { newType, newLabel ->
                                val updatedList = state.phones.mapIndexed { idx, row ->
                                    if (idx == index) row.copy(type = newType, label = newLabel) else row
                                }
                                onStateChange(state.copy(phones = updatedList))
                            },
                            onRemoveOrClear = {
                                val updatedList = if (state.phones.size > 1) {
                                    state.phones.filterIndexed { idx, _ -> idx != index }
                                } else {
                                    listOf(phoneRow.copy(number = ""))
                                }
                                onStateChange(state.copy(phones = updatedList))
                            },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            // Card 4: Category Card (Presets + User Custom)
            Surface(
                shape = CardShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "CATEGORY",
                            style = RelayTextTokens.labelSm.copy(letterSpacing = 0.8.sp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (state.selectedCategories.isNotEmpty()) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                RelayTheme.colors.surfaceContainerLow
                            },
                        ) {
                            Text(
                                text = if (state.selectedCategories.isNotEmpty()) {
                                    "${state.selectedCategories.size} selected"
                                } else {
                                    "Optional"
                                },
                                style = RelayTextTokens.labelSm.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
                                color = if (state.selectedCategories.isNotEmpty()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    CategoryFlowWrap(
                        horizontalGap = 8.dp,
                        verticalGap = 8.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        state.availableCategories.forEach { category ->
                            val isSelected = state.selectedCategories.any { it.equals(category, ignoreCase = true) }
                            Surface(
                                onClick = {
                                    if (!state.isSaving) {
                                        val nextSelected = if (isSelected) {
                                            state.selectedCategories.filterNot { it.equals(category, ignoreCase = true) }
                                        } else {
                                            state.selectedCategories + category
                                        }
                                        onStateChange(state.copy(selectedCategories = nextSelected))
                                    }
                                },
                                shape = CircleShape,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else RelayTheme.colors.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else CardBorderColor,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        text = category,
                                        style = RelayTextTokens.labelMd,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        if (!addingCustomCategory) {
                            Surface(
                                onClick = {
                                    if (!state.isSaving) {
                                        customCategoryDraft = ""
                                        addingCustomCategory = true
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Custom",
                                        style = RelayTextTokens.labelMd,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = addingCustomCategory) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = RelayTheme.colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                ) {
                                    if (customCategoryDraft.isEmpty()) {
                                        Text(
                                            text = "New category (e.g. Gym, Hostel)...",
                                            style = RelayTextTokens.bodySm,
                                            color = Color(0xFF8A9596),
                                        )
                                    }
                                    BasicTextField(
                                        value = customCategoryDraft,
                                        onValueChange = { customCategoryDraft = it.take(32) },
                                        singleLine = true,
                                        textStyle = RelayTextTokens.bodyMd.copy(color = MaterialTheme.colorScheme.onSurface),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Words,
                                            imeAction = ImeAction.Done,
                                        ),
                                        keyboardActions = KeyboardActions(onDone = { commitCustomCategory() }),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_category_input"),
                                    )
                                }
                            }

                            Surface(
                                onClick = commitCustomCategory,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = "Add",
                                    style = RelayTextTokens.labelMd,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                )
                            }

                            IconButton(
                                onClick = {
                                    addingCustomCategory = false
                                    customCategoryDraft = ""
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel custom category",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Card 5: Collapsed "+ More fields" Card
            Surface(
                shape = CardShape,
                color = RelayTheme.colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .clickable(role = Role.Button) { showMoreFields = !showMoreFields }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(InsetDividerColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (showMoreFields) Icons.Outlined.Remove else Icons.Outlined.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp),
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "More fields",
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (!showMoreFields) {
                                Text(
                                    text = "Email · Company · Notes · Call wallpaper",
                                    style = RelayTextTokens.bodySm.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        val filled = state.secondaryFilledCount
                        if (!showMoreFields && filled > 0) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "$filled filled",
                                    style = RelayTextTokens.labelSm.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Icon(
                            imageVector = Icons.Outlined.ExpandMore,
                            contentDescription = if (showMoreFields) "Collapse more fields" else "Expand more fields",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.rotate(chevronRotation),
                        )
                    }

                    AnimatedVisibility(
                        visible = showMoreFields,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = 1.dp, color = InsetDividerColor)

                            InsetIconLabeledField(
                                icon = Icons.Outlined.Email,
                                label = "Email",
                                value = state.email,
                                placeholder = "name@example.com",
                                enabled = !state.isSaving,
                                onValueChange = { next ->
                                    onStateChange(state.copy(email = next, validationError = null))
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Next,
                                ),
                            )

                            HorizontalDivider(
                                thickness = 1.dp,
                                color = InsetDividerColor,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )

                            InsetIconLabeledField(
                                icon = Icons.Outlined.Business,
                                label = "Company",
                                value = state.company,
                                placeholder = "Company or organization",
                                enabled = !state.isSaving,
                                onValueChange = { next ->
                                    onStateChange(state.copy(company = next, validationError = null))
                                },
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    imeAction = ImeAction.Next,
                                ),
                            )

                            HorizontalDivider(
                                thickness = 1.dp,
                                color = InsetDividerColor,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )

                            InsetIconLabeledField(
                                icon = Icons.AutoMirrored.Outlined.Notes,
                                label = "Notes",
                                value = state.notes,
                                placeholder = "Add context or reminder...",
                                enabled = !state.isSaving,
                                singleLine = false,
                                onValueChange = { next ->
                                    onStateChange(state.copy(notes = next, validationError = null))
                                },
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Default,
                                ),
                            )

                            HorizontalDivider(
                                thickness = 1.dp,
                                color = InsetDividerColor,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )

                            // Call wallpaper row
                            val hasWallpaper = !state.callerBgUri.isNullOrBlank() && !state.isCallerBgRemoved
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = RelayTheme.colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, CardBorderColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (hasWallpaper) {
                                            AsyncImage(
                                                model = state.callerBgUri,
                                                contentDescription = "Call wallpaper",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.Wallpaper,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Call wallpaper",
                                            style = RelayTextTokens.labelLg,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = if (hasWallpaper) "Custom caller background set" else "Default incoming screen",
                                            style = RelayTextTokens.bodySm,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (hasWallpaper) {
                                        TextButton(
                                            onClick = {
                                                onStateChange(state.copy(callerBgUri = null, isCallerBgRemoved = true))
                                            },
                                            enabled = !state.isSaving,
                                        ) {
                                            Text(
                                                text = "Remove",
                                                style = RelayTextTokens.labelMd,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = { if (!state.isSaving) onPickCallerBg() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = if (hasWallpaper) "Change" else "Choose",
                                            style = RelayTextTokens.labelMd,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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

    if (showAccountSheet) {
        RelayModalBottomSheet(
            onDismissRequest = { showAccountSheet = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Save contact to",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )

                state.availableAccounts.forEachIndexed { idx, acc ->
                    val isSelected = idx == state.selectedAccountIndex
                    val isGoogleAcc = acc.type == AccountUtils.GOOGLE_ACCOUNT_TYPE
                    Surface(
                        onClick = {
                            onStateChange(state.copy(selectedAccountIndex = idx))
                            showAccountSheet = false
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else RelayTheme.colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = if (isGoogleAcc) Icons.Outlined.CloudQueue else if (acc.type.isBlank()) Icons.Outlined.PhoneAndroid else Icons.Outlined.AccountCircle,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = acc.label,
                                style = RelayTextTokens.bodyLg.copy(
                                    fontFamily = PhonexaBodyFont,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                Surface(
                    onClick = {
                        showAccountSheet = false
                        onPickGoogleAccount()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = RelayTheme.colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, CardBorderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Add / choose Google account…",
                            style = RelayTextTokens.labelLg,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = RelayTheme.colors.surfaceContainerLowest,
            title = {
                Text(
                    text = "Discard changes?",
                    style = RelayTextTokens.titleLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "Your unsaved edits to this contact will be lost.",
                    style = RelayTextTokens.bodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onClose()
                    }
                ) {
                    Text(
                        text = "Discard",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(
                        text = "Keep editing",
                        style = RelayTextTokens.labelLg,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
        )
    }
}

@Composable
private fun InsetLabeledField(
    label: String,
    value: String,
    placeholder: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = RelayTextTokens.labelSm.copy(fontSize = 11.sp, letterSpacing = 0.2.sp),
            color = MaterialTheme.colorScheme.outline,
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = RelayTextTokens.bodyLg.copy(
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = keyboardOptions,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { innerTextField ->
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = RelayTextTokens.bodyLg,
                            color = Color(0xFF8A9596),
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}

@Composable
private fun InsetIconLabeledField(
    icon: ImageVector,
    label: String,
    value: String,
    placeholder: String,
    enabled: Boolean,
    singleLine: Boolean = true,
    onValueChange: (String) -> Unit,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .padding(top = 12.dp)
                .size(18.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = RelayTextTokens.labelSm.copy(fontSize = 11.sp, letterSpacing = 0.2.sp),
                color = MaterialTheme.colorScheme.outline,
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 2,
                maxLines = if (singleLine) 1 else 5,
                textStyle = RelayTextTokens.bodyLg.copy(
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions,
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = RelayTextTokens.bodyLg,
                                color = Color(0xFF8A9596),
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }
    }
}

@Composable
private fun PhoneEditorRow(
    phoneRow: ContactEditorPhone,
    canDeleteRow: Boolean,
    enabled: Boolean,
    onNumberChange: (String) -> Unit,
    onTypeChange: (Int, String) -> Unit,
    onRemoveOrClear: () -> Unit,
) {
    var showTypeMenu by remember { mutableStateOf(false) }

    val typeLabel = when (phoneRow.type) {
        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
        ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
        ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> phoneRow.label.ifBlank { "Other" }
        else -> "Other"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box {
            Surface(
                onClick = { if (enabled) showTypeMenu = true },
                shape = RoundedCornerShape(12.dp),
                color = RelayTheme.colors.surfaceContainerLow,
                border = BorderStroke(1.dp, CardBorderColor),
                modifier = Modifier.defaultMinSize(minHeight = 36.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = typeLabel,
                        style = RelayTextTokens.labelMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Phone type",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            DropdownMenu(
                expanded = showTypeMenu,
                onDismissRequest = { showTypeMenu = false },
                containerColor = RelayTheme.colors.surfaceContainerLowest,
            ) {
                val options = buildList {
                    add(ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to "Mobile")
                    add(ContactsContract.CommonDataKinds.Phone.TYPE_WORK to "Work")
                    add(ContactsContract.CommonDataKinds.Phone.TYPE_HOME to "Home")
                    add(ContactsContract.CommonDataKinds.Phone.TYPE_OTHER to "Other")
                    if (phoneRow.type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM && phoneRow.label.isNotBlank()) {
                        add(ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM to phoneRow.label)
                    }
                }
                options.forEach { (typeVal, labelText) ->
                    DropdownMenuItem(
                        text = { Text(labelText, style = RelayTextTokens.bodyMd) },
                        onClick = {
                            val customLbl = if (typeVal == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) labelText else ""
                            onTypeChange(typeVal, customLbl)
                            showTypeMenu = false
                        },
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (phoneRow.number.isEmpty()) {
                Text(
                    text = "Phone number",
                    style = RelayTextTokens.bodyLg,
                    color = Color(0xFF8A9596),
                )
            }
            BasicTextField(
                value = phoneRow.number,
                onValueChange = onNumberChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RelayTextTokens.monoDisplay.fontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    letterSpacing = (-0.3).sp,
                    fontFeatureSettings = "tnum",
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phone_input_${phoneRow.id}"),
            )
        }

        IconButton(
            onClick = onRemoveOrClear,
            enabled = enabled && (canDeleteRow || phoneRow.number.isNotEmpty()),
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = if (canDeleteRow) "Remove number" else "Clear number",
                tint = if (canDeleteRow || phoneRow.number.isNotEmpty()) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun CategoryFlowWrap(
    horizontalGap: Dp,
    verticalGap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val hGapPx = horizontalGap.roundToPx()
        val vGapPx = verticalGap.roundToPx()
        val maxWidth = constraints.maxWidth
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = ArrayList<MutableList<Placeable>>()
        val rowWidths = ArrayList<Int>()
        val rowHeights = ArrayList<Int>()

        var currentRow = ArrayList<Placeable>()
        var currentWidth = 0
        var currentHeight = 0

        for (measurable in measurables) {
            val placeable = measurable.measure(childConstraints)
            val needed = if (currentRow.isEmpty()) placeable.width else currentWidth + hGapPx + placeable.width
            if (currentRow.isNotEmpty() && maxWidth != Constraints.Infinity && needed > maxWidth) {
                rows.add(currentRow)
                rowWidths.add(currentWidth)
                rowHeights.add(currentHeight)
                currentRow = ArrayList()
                currentWidth = placeable.width
                currentHeight = placeable.height
            } else {
                currentWidth = needed
                if (placeable.height > currentHeight) currentHeight = placeable.height
            }
            currentRow.add(placeable)
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
            rowWidths.add(currentWidth)
            rowHeights.add(currentHeight)
        }

        val totalWidth = if (constraints.hasFixedWidth) maxWidth else (rowWidths.maxOrNull() ?: 0).coerceIn(constraints.minWidth, maxWidth)
        val totalHeight = if (rows.isEmpty()) {
            constraints.minHeight
        } else {
            (rowHeights.sum() + vGapPx * (rows.size - 1)).coerceIn(constraints.minHeight, constraints.maxHeight)
        }

        layout(totalWidth, totalHeight) {
            var y = 0
            for (rIdx in rows.indices) {
                var x = 0
                for (placeable in rows[rIdx]) {
                    placeable.placeRelative(x, y)
                    x += placeable.width + hGapPx
                }
                y += rowHeights[rIdx] + vGapPx
            }
        }
    }
}
