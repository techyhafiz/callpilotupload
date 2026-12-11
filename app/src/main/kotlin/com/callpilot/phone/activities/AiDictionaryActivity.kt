package com.callpilot.phone.activities

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiDictionaryEntry
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.extensions.ensureRelayLightThemeDefaults
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.ui.ai.AiDictionaryContent
import com.callpilot.phone.ui.ai.DictionaryContactOption
import com.callpilot.phone.ui.theme.RelayTheme

class AiDictionaryActivity : SimpleActivity() {

    private var contactsState by mutableStateOf<List<DictionaryContactOption>>(emptyList())
    private var loadingContacts by mutableStateOf(false)
    private var hasContactsPerm by mutableStateOf(false)

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasContactsPerm = granted
        if (granted) {
            loadContacts(forceRefresh = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ensureRelayLightThemeDefaults()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        AiSettingsStore.ensureLoaded(applicationContext)
        refreshPermissionAndContacts()

        setContent {
            RelayTheme {
                val settings by AiSettingsStore.settings.collectAsStateWithLifecycle()
                AiDictionaryContent(
                    entries = settings.dictionaryEntries,
                    contacts = contactsState,
                    isLoadingContacts = loadingContacts,
                    hasContactsPermission = hasContactsPerm,
                    onRequestContactsPermission = {
                        contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                    },
                    onRefreshContacts = { loadContacts(forceRefresh = false) },
                    onAddWord = { word ->
                        AiSettingsStore.addDictionaryWord(applicationContext, word, source = "word")
                        AiCallSessionManager.refreshVocabularyFromSettings(applicationContext)
                    },
                    onAddContacts = { names ->
                        val entries = names.map { AiDictionaryEntry(word = it, source = "contact") }
                        AiSettingsStore.addDictionaryWords(applicationContext, entries)
                        AiCallSessionManager.refreshVocabularyFromSettings(applicationContext)
                    },
                    onRemoveWord = { word ->
                        AiSettingsStore.removeDictionaryWord(applicationContext, word)
                        AiCallSessionManager.refreshVocabularyFromSettings(applicationContext)
                    },
                    onClearAll = {
                        AiSettingsStore.clearDictionary(applicationContext)
                        AiCallSessionManager.refreshVocabularyFromSettings(applicationContext)
                    },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ensureRelayLightThemeDefaults()
        refreshPermissionAndContacts()
    }

    private fun refreshPermissionAndContacts() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        hasContactsPerm = granted
        if (granted && contactsState.isEmpty() && !loadingContacts) {
            loadContacts(forceRefresh = false)
        }
    }

    private fun loadContacts(forceRefresh: Boolean) {
        if (!hasContactsPerm) return
        loadingContacts = true
        ContactsCache.getContacts(this, forceRefresh = forceRefresh) { rawContacts ->
            val seen = HashSet<String>()
            val options = rawContacts
                .mapNotNull { contact ->
                    val name = contact.getNameToDisplay(this).trim()
                    if (AiSettingsStore.isLikelyPhoneOrUnknown(name)) return@mapNotNull null
                    if (!seen.add(name.lowercase())) return@mapNotNull null
                    val phoneSummary = contact.phoneNumbers.firstOrNull()?.value.orEmpty()
                    DictionaryContactOption(name = name, phoneSummary = phoneSummary)
                }
                .sortedBy { it.name.lowercase() }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    contactsState = options
                    loadingContacts = false
                }
            }
        }
    }
}
