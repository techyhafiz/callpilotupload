package com.callpilot.phone.activities

import android.Manifest
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.dialogs.ExportCallHistoryDialog
import com.callpilot.phone.extensions.*
import com.callpilot.phone.helpers.AccountUtils
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.FrequentContactsShortcutHelper
import com.callpilot.phone.helpers.RecentsHelper
import com.callpilot.phone.helpers.RingtoneVolumeHelper
import com.callpilot.phone.models.Events
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.settings.PhonexaSettingsScreen
import com.callpilot.phone.ui.settings.SettingsUiSnapshot
import com.callpilot.phone.ui.theme.RelayTheme
import com.callpilot.phone.widgets.ActionInboxWidgetProvider
import com.callpilot.phone.widgets.JarvisControlWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.fossify.commons.dialogs.ChangeDateTimeFormatDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.RadioItem
import java.util.Locale
import kotlin.system.exitProcess

class SettingsActivity : SimpleActivity() {
    companion object {
        private const val CALL_HISTORY_FILE_TYPE = "application/json"
        private val IMPORT_CALL_HISTORY_FILE_TYPES = buildList {
            add("application/json")
            if (!isQPlus()) {
                // Workaround for https://github.com/FossifyOrg/Messages/issues/88
                add("application/octet-stream")
            }
        }
        private const val PICK_IMPORT_CONTACTS_INTENT = 3
        private const val PICK_EXPORT_CONTACTS_INTENT = 4
        private const val KEY_IGNORED_EXPORT_SOURCES = "ignored_export_contact_sources"
        private const val MAX_IMPORT_JSON_BYTES = 10 * 1024 * 1024
        private const val MAX_IMPORT_ENTRIES = 25_000
    }

    @kotlinx.serialization.Serializable
    private data class CallHistoryBackupItem(
        val id: Int = 0,
        val phoneNumber: String = "",
        val name: String = "",
        val photoUri: String = "",
        val startTS: Long = 0L,
        val duration: Int = 0,
        val type: Int = 0,
        val simID: Int = -1,
        val simColor: Int = -1,
        val specificNumber: String = "",
        val specificType: String = "",
        val isUnknownNumber: Boolean = false
    )

    private var pendingAssignGoogleAccountAsDefault = false
    private var defaultContactAccountLabel = "Device"
    private var googleSyncSummaryText = "Tap to link Google account"
    private var pendingMicTestVoiceReply = true
    private var pendingWavTestVoiceReply = true

    private val snapshotFlow = MutableStateFlow(SettingsUiSnapshot())

    private val recordAudioLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AiCallSessionManager.startMicTestBench(applicationContext, withVoiceReply = pendingMicTestVoiceReply)
        } else {
            toast("Microphone permission is needed for live Mic Test", Toast.LENGTH_LONG)
        }
    }

    private val wavPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            AiCallSessionManager.runWavTestBench(applicationContext, uri, withVoiceReply = pendingWavTestVoiceReply)
        }
    }

    private val chooseGoogleAccountLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val assignDefault = pendingAssignGoogleAccountAsDefault
        pendingAssignGoogleAccountAsDefault = false
        val accountName = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        val accountType = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE)
        if (!accountName.isNullOrBlank()) {
            val resolvedType = accountType?.ifBlank { AccountUtils.GOOGLE_ACCOUNT_TYPE } ?: AccountUtils.GOOGLE_ACCOUNT_TYPE
            if (resolvedType == AccountUtils.GOOGLE_ACCOUNT_TYPE) {
                AccountUtils.rememberGoogleAccount(this, accountName)
            }
            if (assignDefault) {
                config.defaultContactAccountName = accountName
                config.defaultContactAccountType = resolvedType
            }
            ensureBackgroundThread {
                AccountUtils.requestContactsSync(this, accountName, resolvedType)
                ContactsCache.invalidate()
                org.greenrobot.eventbus.EventBus.getDefault().post(Events.ContactsUpdated())
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        loadAccountSummariesAsync()
                        toast(R.string.sync_google_contacts_started)
                    }
                }
            }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }
    private val getContent =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                toast(R.string.importing)
                importCallHistory(uri)
            }
        }

    private val saveDocument = registerForActivityResult(ActivityResultContracts.CreateDocument(CALL_HISTORY_FILE_TYPE)) { uri ->
        if (uri != null) {
            toast(R.string.exporting)
            RecentsHelper(this).getRecentCalls(queryLimit = Int.MAX_VALUE) { recents ->
                exportCallHistory(recents, uri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ensureRelayLightThemeDefaults()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        savedInstanceState?.getStringArrayList(KEY_IGNORED_EXPORT_SOURCES)?.let { saved ->
            ignoredExportContactSources = HashSet(saved)
        }
        setContent {
            RelayTheme {
                val snapshot by snapshotFlow.collectAsStateWithLifecycle()
                PhonexaSettingsScreen(
                    snapshot = snapshot,
                    onBack = { finish() },
                    onSetDefaultDialer = { launchSetDefaultDialerIntentSafe() },
                    onEnableCallScreening = {
                        requestCallScreeningRole { granted ->
                            rebuildSnapshot()
                            if (!granted && !isPhonexaDefaultDialer()) {
                                toast(org.fossify.commons.R.string.must_make_default_caller_id_app, Toast.LENGTH_LONG)
                            }
                        }
                    },
                    onOpenCallingAccounts = { launchAccountsConfiguration() },
                    onToggleBlock140 = { checked ->
                        config.block140Telemarketers = checked
                        if (isQPlus() && checked && !isCallScreeningRoleHeld()) {
                            requestCallScreeningRole { granted ->
                                rebuildSnapshot()
                                if (!granted && !isPhonexaDefaultDialer()) {
                                    toast(org.fossify.commons.R.string.must_make_default_caller_id_app, Toast.LENGTH_LONG)
                                }
                            }
                        }
                        rebuildSnapshot()
                    },
                    onToggleBlockUnknown = { checked ->
                        if (checked && isQPlus() && !isCallScreeningRoleHeld()) {
                            requestCallScreeningRole { granted ->
                                baseConfig.blockUnknownNumbers = granted
                                rebuildSnapshot()
                                if (!granted && !isPhonexaDefaultDialer()) {
                                    toast(org.fossify.commons.R.string.must_make_default_caller_id_app, Toast.LENGTH_LONG)
                                }
                            }
                        } else {
                            baseConfig.blockUnknownNumbers = checked
                            rebuildSnapshot()
                        }
                    },
                    onToggleBlockHidden = { checked ->
                        if (checked && isQPlus() && !isCallScreeningRoleHeld()) {
                            requestCallScreeningRole { granted ->
                                baseConfig.blockHiddenNumbers = granted
                                rebuildSnapshot()
                                if (!granted && !isPhonexaDefaultDialer()) {
                                    toast(org.fossify.commons.R.string.must_make_default_caller_id_app, Toast.LENGTH_LONG)
                                }
                            }
                        } else {
                            baseConfig.blockHiddenNumbers = checked
                            rebuildSnapshot()
                        }
                    },
                    onOpenManageBlocked = {
                        startActivity(Intent(this@SettingsActivity, ManageBlockedNumbersActivity::class.java))
                    },
                    onToggleShowHomeActionInbox = { checked ->
                        config.showHomeActionInbox = checked
                        rebuildSnapshot()
                    },
                    onToggleShowHomeFavorites = { checked ->
                        config.showHomeFavorites = checked
                        rebuildSnapshot()
                    },
                    onToggleShowJarvisModeBar = { checked ->
                        config.showJarvisModeBar = checked
                        rebuildSnapshot()
                    },
                    onToggleOpenDialpadAtLaunch = { checked ->
                        config.openDialPadAtLaunch = checked
                        rebuildSnapshot()
                    },
                    onToggleGroupSubsequentCalls = { checked ->
                        config.groupSubsequentCalls = checked
                        RecentsHelper(this@SettingsActivity).invalidateCache()
                        org.greenrobot.eventbus.EventBus.getDefault().post(Events.RefreshCallLog)
                        rebuildSnapshot()
                    },
                    onToggleShowCallConfirmation = { checked ->
                        config.showCallConfirmation = checked
                        rebuildSnapshot()
                    },
                    onToggleDisableSwipeToAnswer = { checked ->
                        config.disableSwipeToAnswer = checked
                        rebuildSnapshot()
                    },
                    onToggleAlwaysShowFullscreen = { checked ->
                        config.alwaysShowFullscreen = checked
                        rebuildSnapshot()
                    },
                    onToggleMaxVolumeIncoming = { checked ->
                        config.maxRingtoneVolumeIncoming = checked
                        if (!checked) {
                            RingtoneVolumeHelper.restoreVolume(this@SettingsActivity)
                        }
                        rebuildSnapshot()
                    },
                    onToggleVibrateOnConnect = { checked ->
                        config.vibrateOnConnect = checked
                        rebuildSnapshot()
                    },
                    onToggleVibrateOnDisconnect = { checked ->
                        config.vibrateOnDisconnect = checked
                        rebuildSnapshot()
                    },
                    onToggleDialpadVibration = { checked ->
                        config.dialpadVibration = checked
                        rebuildSnapshot()
                    },
                    onToggleDialpadBeeps = { checked ->
                        config.dialpadBeeps = checked
                        rebuildSnapshot()
                    },
                    onToggleDisableProximity = { checked ->
                        config.disableProximitySensor = checked
                        rebuildSnapshot()
                    },
                    onToggleCallVolumeHeartbeat = { checked ->
                        config.callVolumeHeartbeat = checked
                        rebuildSnapshot()
                    },
                    onToggleFormatPhoneNumbers = { checked ->
                        config.formatPhoneNumbers = checked
                        org.greenrobot.eventbus.EventBus.getDefault().post(Events.ContactsUpdated())
                        rebuildSnapshot()
                    },
                    onToggleStartNameWithSurname = { checked ->
                        config.startNameWithSurname = checked
                        invalidateContactNameCaches()
                        rebuildSnapshot()
                    },
                    onToggleFrequentShortcuts = { checked ->
                        config.showFrequentContactsShortcuts = checked
                        FrequentContactsShortcutHelper.refresh(this@SettingsActivity)
                        rebuildSnapshot()
                    },
                    onPickOnContactClick = { showOnContactClickDialog() },
                    onPickContactNameFormat = { showContactNameFormatDialog() },
                    onPickDefaultContactAccount = { showDefaultContactAccountDialog() },
                    onSyncGoogleContacts = { syncGoogleContactsNow() },
                    onOpenSpeedDial = {
                        startActivity(Intent(this@SettingsActivity, ManageSpeedDialActivity::class.java))
                    },
                    onOpenCallRecordingSetup = {
                        startActivity(Intent(this@SettingsActivity, CallRecordingSettingsActivity::class.java))
                    },
                    onOpenSavedRecordings = {
                        startActivity(Intent(this@SettingsActivity, RecordingsActivity::class.java))
                    },
                    onOpenAiDictionary = {
                        startActivity(Intent(this@SettingsActivity, AiDictionaryActivity::class.java))
                    },
                    onExportContacts = { tryExportContacts() },
                    onImportContacts = { tryImportContacts() },
                    onExportCallHistory = {
                        ExportCallHistoryDialog(this@SettingsActivity) { filename ->
                            saveDocument.launch("$filename.json")
                        }
                    },
                    onImportCallHistory = {
                        getContent.launch(IMPORT_CALL_HISTORY_FILE_TYPES.toTypedArray())
                    },
                    onOpenDateTimeFormat = {
                        ChangeDateTimeFormatDialog(this@SettingsActivity) {}
                    },
                    onOpenLanguageSettings = {
                        if (isTiramisuPlus()) {
                            launchChangeAppLanguageIntent()
                        }
                    },
                    onToggleUseEnglish = { checked ->
                        config.useEnglish = checked
                        exitProcess(0)
                    },
                    onPinJarvisWidget = { pinHomeScreenWidget(JarvisControlWidgetProvider::class.java) },
                    onPinInboxWidget = { pinHomeScreenWidget(ActionInboxWidgetProvider::class.java) },
                    onRerunSetupWizard = {
                        AiVaultStore.markSetupWizardCompleted(this@SettingsActivity, false)
                        startActivity(
                            Intent(this@SettingsActivity, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_OPEN_WIZARD, true)
                                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            },
                        )
                        finish()
                    },
                    onStartMicTest = { withVoiceReply ->
                        pendingMicTestVoiceReply = withVoiceReply
                        val hasMic = ContextCompat.checkSelfPermission(
                            this@SettingsActivity,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            AiCallSessionManager.startMicTestBench(applicationContext, withVoiceReply)
                        } else {
                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onPickWavForTest = { withVoiceReply ->
                        pendingWavTestVoiceReply = withVoiceReply
                        wavPickerLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*"))
                    },
                    onTryLiveSelfCall = {
                        startActivity(
                            Intent(this@SettingsActivity, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_START_SELF_CALL, true)
                                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            },
                        )
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ensureRelayLightThemeDefaults()
        ensureValidAppIconColor()
        rebuildSnapshot()
        loadAccountSummariesAsync()
    }

    private fun rebuildSnapshot() {
        val dictCount = AiSettingsStore.ensureLoaded(this).dictionaryEntries.size
        snapshotFlow.update {
            SettingsUiSnapshot(
                isDefaultDialer = isPhonexaDefaultDialer(),
                hasCallScreeningRole = isCallScreeningRoleHeld(),
                block140Telemarketers = config.block140Telemarketers,
                blockUnknownNumbers = baseConfig.blockUnknownNumbers,
                blockHiddenNumbers = baseConfig.blockHiddenNumbers,
                showHomeActionInbox = config.showHomeActionInbox,
                showHomeFavorites = config.showHomeFavorites,
                showJarvisModeBar = config.showJarvisModeBar,
                openDialPadAtLaunch = config.openDialPadAtLaunch,
                groupSubsequentCalls = config.groupSubsequentCalls,
                showCallConfirmation = config.showCallConfirmation,
                disableSwipeToAnswer = config.disableSwipeToAnswer,
                alwaysShowFullscreen = config.alwaysShowFullscreen,
                maxRingtoneVolumeIncoming = config.maxRingtoneVolumeIncoming,
                vibrateOnConnect = config.vibrateOnConnect,
                vibrateOnDisconnect = config.vibrateOnDisconnect,
                dialpadVibration = config.dialpadVibration,
                dialpadBeeps = config.dialpadBeeps,
                disableProximitySensor = config.disableProximitySensor,
                callVolumeHeartbeat = config.callVolumeHeartbeat,
                formatPhoneNumbers = config.formatPhoneNumbers,
                startNameWithSurname = config.startNameWithSurname,
                showFrequentContactsShortcuts = config.showFrequentContactsShortcuts,
                onContactClickLabel = getOnContactClickText(),
                contactNameFormatLabel = getContactNameFormatText(),
                defaultContactAccountLabel = defaultContactAccountLabel,
                googleSyncSummary = googleSyncSummaryText,
                aiDictionaryCount = dictCount,
                languageLabel = Locale.getDefault().displayLanguage,
                showAppLanguageRow = isTiramisuPlus(),
                showUseEnglishToggle = (config.wasUseEnglishToggled || Locale.getDefault().language != "en") && !isTiramisuPlus(),
                useEnglish = config.useEnglish,
                canLaunchCallingAccounts = canLaunchAccountsConfiguration(),
            )
        }
    }

    private fun loadAccountSummariesAsync() {
        ensureBackgroundThread {
            val currentAccounts = AccountUtils.getAvailableAccounts(this)
            val currentIdx = defaultContactAccountIndex(currentAccounts)
            defaultContactAccountLabel = currentAccounts.getOrNull(currentIdx)?.label.orEmpty().ifBlank { "Device" }

            val googleAccounts = currentAccounts
                .filter { it.type == AccountUtils.GOOGLE_ACCOUNT_TYPE && it.name.isNotBlank() }
            googleSyncSummaryText = when {
                googleAccounts.isEmpty() -> getString(R.string.sync_google_contacts_none)
                googleAccounts.size == 1 -> {
                    val acc = googleAccounts.first()
                    if (AccountUtils.isContactsSyncEnabled(acc.name, acc.type)) {
                        "Google (${acc.name}) • Tap to sync"
                    } else {
                        "Google (${acc.name}) • Auto-sync off • Tap to sync now"
                    }
                }
                else -> {
                    val anyAutoOff = googleAccounts.any { !AccountUtils.isContactsSyncEnabled(it.name, it.type) }
                    if (anyAutoOff) {
                        "${googleAccounts.size} Google accounts • Tap to sync now"
                    } else {
                        "${googleAccounts.size} Google accounts linked • Tap to sync"
                    }
                }
            }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    rebuildSnapshot()
                }
            }
        }
    }

    private fun showOnContactClickDialog() {
        val items = arrayListOf(
            RadioItem(ON_CLICK_CALL_CONTACT, getString(org.fossify.commons.R.string.call_contact)),
            RadioItem(ON_CLICK_VIEW_CONTACT, getString(org.fossify.commons.R.string.view_contact)),
        )
        RadioGroupDialog(this, items, config.onContactClick) {
            config.onContactClick = it as Int
            rebuildSnapshot()
        }
    }

    private fun showContactNameFormatDialog() {
        val items = arrayListOf(
            RadioItem(FORMAT_FIRST_SURNAME, getString(R.string.format_first_surname)),
            RadioItem(FORMAT_SURNAME_COMMA_FIRST, getString(R.string.format_surname_comma_first)),
            RadioItem(FORMAT_SURNAME_FIRST, getString(R.string.format_surname_first)),
            RadioItem(FORMAT_SURNAME_FIRST_MIDDLE, getString(R.string.format_surname_first_middle)),
            RadioItem(FORMAT_FIRST_MIDDLE_SURNAME, getString(R.string.format_first_middle_surname)),
        )
        RadioGroupDialog(this, items, config.customContactNameFormat) {
            config.customContactNameFormat = it as Int
            config.useCustomContactNameFormat = true
            invalidateContactNameCaches()
            rebuildSnapshot()
        }
    }

    private fun showDefaultContactAccountDialog() {
        ensureBackgroundThread {
            val accounts = AccountUtils.getAvailableAccounts(this)
            val selectedIndex = defaultContactAccountIndex(accounts)
            val cloud = AccountUtils.getSystemCloudDefaultAccount(this)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                val addGoogleItemId = accounts.size
                val items = ArrayList(accounts.mapIndexed { index, account -> RadioItem(index, account.label) }).apply {
                    add(RadioItem(addGoogleItemId, getString(R.string.add_google_account)))
                }
                RadioGroupDialog(this@SettingsActivity, items, selectedIndex) { picked ->
                    val pickedIndex = picked as Int
                    if (pickedIndex == addGoogleItemId) {
                        launchGoogleAccountChooser(assignAsDefault = true)
                    } else {
                        val selected = accounts[pickedIndex]
                        config.defaultContactAccountName = selected.name
                        config.defaultContactAccountType = selected.type
                        defaultContactAccountLabel = selected.label
                        rebuildSnapshot()
                        if (selected.type == AccountUtils.GOOGLE_ACCOUNT_TYPE && selected.name.isNotBlank()) {
                            ensureBackgroundThread {
                                AccountUtils.requestContactsSync(this@SettingsActivity, selected.name, selected.type)
                            }
                        } else if (AccountUtils.isLocalOrSim(selected) && cloud != null) {
                            toast(getString(R.string.local_save_blocked_by_cloud_default, cloud.name), Toast.LENGTH_LONG)
                        }
                    }
                }
            }
        }
    }

    private fun syncGoogleContactsNow() {
        ensureBackgroundThread {
            val googleAccounts = AccountUtils.getAvailableAccounts(this)
                .filter { it.type == AccountUtils.GOOGLE_ACCOUNT_TYPE && it.name.isNotBlank() }
            if (googleAccounts.isEmpty()) {
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        launchGoogleAccountChooser(assignAsDefault = !config.hasDefaultContactAccount)
                    }
                }
            } else {
                googleAccounts.forEach { acc ->
                    AccountUtils.requestContactsSync(this@SettingsActivity, acc.name, acc.type)
                }
                ContactsCache.invalidate()
                org.greenrobot.eventbus.EventBus.getDefault().post(Events.ContactsUpdated())
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        toast(R.string.sync_google_contacts_started)
                        loadAccountSummariesAsync()
                    }
                }
            }
        }
    }

    private fun pinHomeScreenWidget(providerClass: Class<out AppWidgetProvider>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = AppWidgetManager.getInstance(this)
            if (manager != null && manager.isRequestPinAppWidgetSupported) {
                val component = ComponentName(this, providerClass)
                val requested = runCatching { manager.requestPinAppWidget(component, null, null) }.getOrDefault(false)
                if (requested) return
            }
        }
        toast("Long-press your home screen → Widgets → CallPilot", Toast.LENGTH_LONG)
    }

    private fun tryImportContacts() {
        if (isQPlus()) {
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/x-vcard"

                try {
                    startActivityForResult(this, PICK_IMPORT_CONTACTS_INTENT)
                } catch (e: android.content.ActivityNotFoundException) {
                    toast(org.fossify.commons.R.string.system_service_disabled, android.widget.Toast.LENGTH_LONG)
                } catch (e: Exception) {
                    showErrorToast(e)
                }
            }
        } else {
            handlePermission(PERMISSION_READ_STORAGE) {
                if (it) {
                    importContacts()
                }
            }
        }
    }

    private fun importContacts() {
        org.fossify.commons.dialogs.FilePickerDialog(this) {
            showImportContactsDialog(it) { refreshNeeded ->
                if (refreshNeeded) {
                    onContactsImportCompleted()
                }
            }
        }
    }

    private fun tryExportContacts() {
        if (isQPlus()) {
            com.callpilot.phone.dialogs.ExportContactsDialog(this, config.lastExportPath, true) { file, ignoredContactSources ->
                this.ignoredExportContactSources = ignoredContactSources

                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type = "text/x-vcard"
                    putExtra(Intent.EXTRA_TITLE, file.name)
                    addCategory(Intent.CATEGORY_OPENABLE)

                    try {
                        startActivityForResult(this, PICK_EXPORT_CONTACTS_INTENT)
                    } catch (e: android.content.ActivityNotFoundException) {
                        toast(org.fossify.commons.R.string.no_app_found, android.widget.Toast.LENGTH_LONG)
                    } catch (e: Exception) {
                        showErrorToast(e)
                    }
                }
            }
        } else {
            handlePermission(PERMISSION_WRITE_STORAGE) {
                if (it) {
                    com.callpilot.phone.dialogs.ExportContactsDialog(this, config.lastExportPath, false) { file, ignoredContactSources ->
                        getFileOutputStream(file.toFileDirItem(this), true) { outputStream ->
                            exportContactsTo(ignoredContactSources, outputStream)
                        }
                    }
                }
            }
        }
    }

    private fun exportContactsTo(ignoredContactSources: HashSet<String>, outputStream: java.io.OutputStream?) {
        org.fossify.commons.helpers.ContactsHelper(this).getContacts(getAll = true, ignoredContactSources = ignoredContactSources) { contacts ->
            if (contacts.isEmpty()) {
                try {
                    outputStream?.close()
                } catch (_: Exception) {
                }
                toast(org.fossify.commons.R.string.no_entries_for_exporting)
            } else {
                com.callpilot.phone.helpers.VcfExporter().exportContacts(
                    context = this,
                    outputStream = outputStream,
                    contacts = contacts,
                    showExportingToast = true
                ) { result ->
                    toast(
                        when (result) {
                            com.callpilot.phone.helpers.VcfExporter.ExportResult.EXPORT_OK -> org.fossify.commons.R.string.exporting_successful
                            com.callpilot.phone.helpers.VcfExporter.ExportResult.EXPORT_PARTIAL -> org.fossify.commons.R.string.exporting_some_entries_failed
                            else -> org.fossify.commons.R.string.exporting_failed
                        }
                    )
                }
            }
        }
    }

    private fun onContactsImportCompleted() {
        ContactsCache.invalidate()
        org.greenrobot.eventbus.EventBus.getDefault().post(Events.ContactsUpdated())
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == PICK_IMPORT_CONTACTS_INTENT && resultCode == RESULT_OK && resultData?.data != null) {
            tryImportContactsFromFile(resultData.data!!) { refreshNeeded ->
                if (refreshNeeded) {
                    onContactsImportCompleted()
                }
            }
        } else if (requestCode == PICK_EXPORT_CONTACTS_INTENT && resultCode == RESULT_OK && resultData?.data != null) {
            try {
                val outputStream = contentResolver.openOutputStream(resultData.data!!)
                exportContactsTo(ignoredExportContactSources, outputStream)
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }

    private var ignoredExportContactSources = HashSet<String>()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_IGNORED_EXPORT_SOURCES, ArrayList(ignoredExportContactSources))
    }

    private fun getContactNameFormatText(): String {
        return getString(
            when (config.customContactNameFormat) {
                FORMAT_FIRST_SURNAME -> R.string.format_first_surname
                FORMAT_SURNAME_COMMA_FIRST -> R.string.format_surname_comma_first
                FORMAT_SURNAME_FIRST -> R.string.format_surname_first
                FORMAT_SURNAME_FIRST_MIDDLE -> R.string.format_surname_first_middle
                FORMAT_FIRST_MIDDLE_SURNAME -> R.string.format_first_middle_surname
                else -> R.string.format_first_surname
            }
        )
    }

    private fun invalidateContactNameCaches() {
        ContactsCache.invalidate()
        RecentsHelper(this).invalidateCache()
        org.greenrobot.eventbus.EventBus.getDefault().post(Events.ContactsUpdated())
    }

    private fun getOnContactClickText() = getString(
        when (config.onContactClick) {
            ON_CLICK_CALL_CONTACT -> org.fossify.commons.R.string.call_contact
            else -> org.fossify.commons.R.string.view_contact
        }
    )

    private fun launchGoogleAccountChooser(assignAsDefault: Boolean) {
        pendingAssignGoogleAccountAsDefault = assignAsDefault
        try {
            val intent = android.accounts.AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(AccountUtils.GOOGLE_ACCOUNT_TYPE),
                null,
                null,
                null,
                null,
            )
            chooseGoogleAccountLauncher.launch(intent)
        } catch (_: Exception) {
            pendingAssignGoogleAccountAsDefault = false
            try {
                startActivity(Intent(android.provider.Settings.ACTION_ADD_ACCOUNT).apply {
                    putExtra(android.provider.Settings.EXTRA_ACCOUNT_TYPES, arrayOf(AccountUtils.GOOGLE_ACCOUNT_TYPE))
                })
            } catch (_: Exception) {
                toast(R.string.sync_google_contacts_none)
            }
        }
    }

    private fun defaultContactAccountIndex(accounts: List<AccountUtils.ContactAccount>): Int {
        val preferredCloud = AccountUtils.getPreferredCloudAccount(this, accounts)
        return AccountUtils.indexForNewContact(
            accounts,
            config.defaultContactAccountName,
            config.defaultContactAccountType,
            config.hasDefaultContactAccount,
            preferredCloud?.name,
            preferredCloud?.type
        )
    }

    private fun importCallHistory(uri: Uri) {
        ensureBackgroundThread {
            try {
                val rawBytes = contentResolver.openInputStream(uri)?.use { inputStream ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = inputStream.read(chunk)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMPORT_JSON_BYTES) {
                            throw IllegalArgumentException("Call history file too large")
                        }
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                } ?: throw IllegalArgumentException("Unable to open file")

                val jsonString = rawBytes.toString(Charsets.UTF_8)
                val backupItems = json.decodeFromString<List<CallHistoryBackupItem>>(jsonString)
                    .take(MAX_IMPORT_ENTRIES)
                val objects = backupItems.mapNotNull { item ->
                    if (item.startTS <= 0L || item.duration < 0 || item.type <= 0) return@mapNotNull null
                    RecentCall(
                        id = item.id,
                        phoneNumber = item.phoneNumber.take(64),
                        name = item.name.take(200),
                        photoUri = item.photoUri.take(512),
                        startTS = item.startTS,
                        duration = item.duration,
                        type = item.type,
                        simID = item.simID,
                        simColor = item.simColor,
                        specificNumber = item.specificNumber.take(64),
                        specificType = item.specificType.take(64),
                        isUnknownNumber = item.isUnknownNumber
                    )
                }

                if (objects.isEmpty()) {
                    runOnUiThread { toast(R.string.no_entries_for_importing) }
                    return@ensureBackgroundThread
                }

                runOnUiThread {
                    val recentsHelper = RecentsHelper(this)
                    recentsHelper.restoreRecentCalls(this, objects) { success ->
                        if (success) {
                            recentsHelper.invalidateCache()
                            org.greenrobot.eventbus.EventBus.getDefault().post(Events.RefreshCallLog)
                            runOnUiThread {
                                toast(R.string.importing_successful)
                            }
                        } else {
                            runOnUiThread {
                                toast("Could not import call history — check call log permission")
                            }
                        }
                    }
                }
            } catch (_: SerializationException) {
                runOnUiThread { toast(R.string.invalid_file_format) }
            } catch (_: IllegalArgumentException) {
                runOnUiThread { toast(R.string.invalid_file_format) }
            } catch (e: Exception) {
                runOnUiThread { showErrorToast(e) }
            }
        }
    }

    private fun exportCallHistory(recents: List<RecentCall>, uri: Uri) {
        if (recents.isEmpty()) {
            ensureBackgroundThread {
                try {
                    android.provider.DocumentsContract.deleteDocument(contentResolver, uri)
                } catch (_: Exception) {
                }
                runOnUiThread {
                    toast(R.string.no_entries_for_exporting)
                }
            }
        } else {
            try {
                val outputStream = contentResolver.openOutputStream(uri)!!

                val jsonString = json.encodeToString(recents)
                outputStream.use {
                    it.write(jsonString.toByteArray())
                }
                runOnUiThread {
                    toast(R.string.exporting_successful)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    showErrorToast(e)
                }
            }
        }
    }
}
