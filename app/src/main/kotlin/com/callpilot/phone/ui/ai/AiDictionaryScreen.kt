package com.callpilot.phone.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ai.AiDictionaryEntry
import com.callpilot.phone.ui.components.relayTopBarInsets
import com.callpilot.phone.ui.theme.RelayDimens
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

data class DictionaryContactOption(
    val name: String,
    val phoneSummary: String,
)

@Composable
fun AiDictionaryContent(
    entries: List<AiDictionaryEntry>,
    contacts: List<DictionaryContactOption>,
    isLoadingContacts: Boolean,
    hasContactsPermission: Boolean,
    onRequestContactsPermission: () -> Unit,
    onRefreshContacts: () -> Unit,
    onAddWord: (String) -> Unit,
    onAddContacts: (List<String>) -> Unit,
    onRemoveWord: (String) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit,
) {
    var showContactPicker by remember { mutableStateOf(false) }
    var wordDraft by remember { mutableStateOf("") }
    var entryQuery by remember { mutableStateOf("") }
    var contactQuery by remember { mutableStateOf("") }
    var selectedContactNames by remember { mutableStateOf(setOf<String>()) }
    var showClearDialog by remember { mutableStateOf(false) }

    val existingLower = remember(entries) {
        entries.map { it.word.lowercase() }.toSet()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .relayTopBarInsets()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RelayDimens.pageMargin, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = {
                    if (showContactPicker) {
                        showContactPicker = false
                        selectedContactNames = emptySet()
                    } else {
                        onBack()
                    }
                },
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
                text = if (showContactPicker) "Add from Contacts" else "Dictionary",
                style = RelayTextTokens.headlineMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (showContactPicker) {
                Button(
                    onClick = {
                        if (selectedContactNames.isNotEmpty()) {
                            onAddContacts(selectedContactNames.toList())
                        }
                        selectedContactNames = emptySet()
                        contactQuery = ""
                        showContactPicker = false
                    },
                    enabled = selectedContactNames.isNotEmpty(),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("Add (${selectedContactNames.size})")
                }
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "${entries.size} saved",
                        style = RelayTextTokens.labelSm,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        if (!showContactPicker) {
            val filteredEntries = remember(entries, entryQuery) {
                val q = entryQuery.trim().lowercase()
                if (q.isEmpty()) entries else entries.filter { it.word.lowercase().contains(q) }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = RelayDimens.pageMargin, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "add_card") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = RelayTheme.colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Add word or contact name",
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Saved names and custom words help the AI and speech engine recognize exact spellings and pronunciations on calls.",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = wordDraft,
                                    onValueChange = { wordDraft = it },
                                    label = { Text("Add new word") },
                                    placeholder = { Text("e.g., Mujawar, NIT, Hinglish term") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            if (wordDraft.isNotBlank()) {
                                                onAddWord(wordDraft)
                                                wordDraft = ""
                                            }
                                        },
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        if (wordDraft.isNotBlank()) {
                                            onAddWord(wordDraft)
                                            wordDraft = ""
                                        }
                                    },
                                    enabled = wordDraft.isNotBlank(),
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    selectedContactNames = emptySet()
                                    contactQuery = ""
                                    showContactPicker = true
                                    if (hasContactsPermission) {
                                        onRefreshContacts()
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add from Contacts")
                            }
                        }
                    }
                }

                item(key = "section_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Saved words & contacts",
                            style = RelayTextTokens.titleMd,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (entries.isNotEmpty()) {
                            Surface(
                                onClick = { showClearDialog = true },
                                shape = CircleShape,
                                color = RelayTheme.colors.surfaceContainerLow,
                            ) {
                                Text(
                                    text = "Clear all",
                                    style = RelayTextTokens.labelSm,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }

                if (entries.size >= 6) {
                    item(key = "entry_search") {
                        OutlinedTextField(
                            value = entryQuery,
                            onValueChange = { entryQuery = it },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            placeholder = { Text("Search saved words...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (entries.isEmpty()) {
                    item(key = "empty") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Your Dictionary is empty. Add custom words above or select contacts to boost caller & name recognition.",
                                style = RelayTextTokens.bodyMd,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else if (filteredEntries.isEmpty()) {
                    item(key = "no_match") {
                        Text(
                            text = "No saved entries match \"$entryQuery\".",
                            style = RelayTextTokens.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                } else {
                    items(filteredEntries, key = { it.word.lowercase() }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RelayTheme.colors.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.word,
                                        style = RelayTextTokens.bodyLg,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = if (entry.source == "contact") {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        RelayTheme.colors.surfaceContainerLow
                                    },
                                ) {
                                    Text(
                                        text = if (entry.source == "contact") "Contact" else "Word",
                                        style = RelayTextTokens.labelSm,
                                        color = if (entry.source == "contact") {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                IconButton(onClick = { onRemoveWord(entry.word) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Remove ${entry.word}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Contact Picker View
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = RelayDimens.pageMargin, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!hasContactsPermission) {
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
                                text = "Contacts permission required",
                                style = RelayTextTokens.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Allow Contacts access to pick which saved contact names you want in your AI Dictionary.",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onRequestContactsPermission,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Grant Contacts permission")
                            }
                        }
                    }
                } else if (isLoadingContacts) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Loading contacts...",
                                style = RelayTextTokens.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = contactQuery,
                        onValueChange = { contactQuery = it },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        placeholder = { Text("Search contacts...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val filteredContacts = remember(contacts, contactQuery) {
                        val q = contactQuery.trim().lowercase()
                        if (q.isEmpty()) contacts else {
                            contacts.filter {
                                it.name.lowercase().contains(q) || it.phoneSummary.lowercase().contains(q)
                            }
                        }
                    }

                    val selectableVisible = remember(filteredContacts, existingLower) {
                        filteredContacts.filter { it.name.lowercase() !in existingLower }.map { it.name }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${filteredContacts.size} contacts",
                            style = RelayTextTokens.labelMd,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (selectableVisible.isNotEmpty()) {
                            val allSelected = selectableVisible.all { it in selectedContactNames }
                            TextButton(
                                onClick = {
                                    selectedContactNames = if (allSelected) {
                                        selectedContactNames - selectableVisible.toSet()
                                    } else {
                                        selectedContactNames + selectableVisible
                                    }
                                },
                            ) {
                                Text(if (allSelected) "Clear selection" else "Select visible")
                            }
                        }
                    }

                    if (filteredContacts.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = RelayTheme.colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (contacts.isEmpty()) "No saved contacts with names found." else "No contacts match \"$contactQuery\".",
                                style = RelayTextTokens.bodyMd,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filteredContacts, key = { it.name.lowercase() + "|" + it.phoneSummary }) { contact ->
                                val alreadyAdded = contact.name.lowercase() in existingLower
                                val checked = alreadyAdded || contact.name in selectedContactNames
                                Surface(
                                    onClick = {
                                        if (!alreadyAdded) {
                                            selectedContactNames = if (contact.name in selectedContactNames) {
                                                selectedContactNames - contact.name
                                            } else {
                                                selectedContactNames + contact.name
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = RelayTheme.colors.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = !alreadyAdded,
                                            onCheckedChange = { isChecked ->
                                                if (!alreadyAdded) {
                                                    selectedContactNames = if (isChecked) {
                                                        selectedContactNames + contact.name
                                                    } else {
                                                        selectedContactNames - contact.name
                                                    }
                                                }
                                            },
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = contact.name,
                                                style = RelayTextTokens.bodyLg,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (contact.phoneSummary.isNotBlank()) {
                                                Text(
                                                    text = contact.phoneSummary,
                                                    style = RelayTextTokens.monoSm,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (alreadyAdded) {
                                            Surface(
                                                shape = CircleShape,
                                                color = RelayTheme.colors.successContainer,
                                            ) {
                                                Text(
                                                    text = "Added",
                                                    style = RelayTextTokens.labelSm,
                                                    color = RelayTheme.colors.onSuccessContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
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
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Clear dictionary?", style = RelayTextTokens.titleLg) },
            text = { Text("Remove all saved custom words and contact names from the AI Dictionary?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearAll()
                    },
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
