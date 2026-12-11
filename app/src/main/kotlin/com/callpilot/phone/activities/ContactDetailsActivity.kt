package com.callpilot.phone.activities

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.MediaStore
import android.telecom.VideoProfile
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.bumptech.glide.Glide
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.io.File
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.adjustForContrast
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import com.callpilot.phone.R
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.ResolvedCallProfile
import com.callpilot.phone.databinding.ActivityContactDetailsBinding
import com.callpilot.phone.databinding.ItemContactPhoneNumberBinding
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getFormattedContactName
import com.callpilot.phone.extensions.startCallWithConfirmationCheck
import com.callpilot.phone.helpers.AccountUtils
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.models.Events
import com.callpilot.phone.ui.ai.ContactPersonaOverrideSheetContent
import com.callpilot.phone.ui.contacts.ContactEditorPhone
import com.callpilot.phone.ui.contacts.ContactEditorScreen
import com.callpilot.phone.ui.contacts.ContactEditorState
import com.callpilot.phone.ui.contacts.ContactEditorSubmitData
import com.callpilot.phone.ui.main.AssistantMode
import com.callpilot.phone.ui.theme.RelayTheme
import org.greenrobot.eventbus.EventBus
import java.io.ByteArrayOutputStream

class ContactDetailsActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityContactDetailsBinding::inflate)
    private var contactId: Long = -1L
    private var rawContactId: Long = -1L
    // Account of the raw contact that edits are written to; empty means device storage.
    private var rawContactAccountName: String = ""
    private var rawContactAccountType: String = ""
    private var contactName: String = ""
    private var isFavorite = false
    private var selectedPhotoUri: Uri? = null

    private var firstName: String = ""
    private var middleName: String = ""
    private var surname: String = ""
    private var contactNickname: String = ""
    private var contactNicknameDataId: Long = -1L
    private var contactEmail: String = ""
    private var contactEmailDataId: Long = -1L
    private var contactAddress: String = ""
    private var contactAddressDataId: Long = -1L
    private var contactNotes: String = ""
    private var contactNotesDataId: Long = -1L
    private var contactCompany: String = ""
    private var contactCompanyDataId: Long = -1L
    private var contactAvailableCategories: List<String> = ContactCategoryHelper.DEFAULT_CATEGORIES
    private var contactSelectedCategories: List<String> = emptyList()
    private var currentPhotoUriString: String = ""

    private var editorState by mutableStateOf<ContactEditorState?>(null)
    private var aiPersonaProfileState by mutableStateOf<ResolvedCallProfile?>(null)
    private var editorInitialAccountIndex: Int = 0

    private var isNewContact = false
    private var autoEditPending = false
    private var isContactLoaded = false
    private var loadGeneration = 0
    private var isSavingContact = false
    private var prefillName = ""
    private var prefillPhone = ""

    private data class RawContactEntry(
        val id: Long,
        val accountName: String,
        val accountType: String,
    )

    private var pendingGoogleAccountPick: ((String, String) -> Unit)? = null
    private val chooseGoogleAccountLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingGoogleAccountPick
        pendingGoogleAccountPick = null
        val pickedName = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        val pickedType = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE)
            ?.ifBlank { com.callpilot.phone.helpers.AccountUtils.GOOGLE_ACCOUNT_TYPE }
            ?: com.callpilot.phone.helpers.AccountUtils.GOOGLE_ACCOUNT_TYPE
        if (!pickedName.isNullOrBlank()) {
            if (pickedType == com.callpilot.phone.helpers.AccountUtils.GOOGLE_ACCOUNT_TYPE) {
                com.callpilot.phone.helpers.AccountUtils.rememberGoogleAccount(this, pickedName)
            }
            callback?.invoke(pickedName, pickedType)
        } else {
            callback?.invoke("", "")
        }
    }

    private val phoneNumbersList = ArrayList<PhoneNumberData>()

    data class PhoneNumberData(
        val dataId: Long = -1L,
        var number: String,
        var type: Int = ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
        var label: String = ""
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        isNewContact = intent.getBooleanExtra(EXTRA_IS_NEW_CONTACT, false)
        autoEditPending = intent.getBooleanExtra(EXTRA_AUTO_EDIT, false)
        prefillName = intent.getStringExtra(EXTRA_PREFILL_NAME)
            ?: intent.getStringExtra(ContactsContract.Intents.Insert.NAME)
            ?: intent.getStringExtra("name")
            ?: ""
        prefillPhone = intent.getStringExtra(EXTRA_PREFILL_PHONE)
            ?: intent.getStringExtra(EXTRA_PHONE_NUMBER)
            ?: intent.getStringExtra(ContactsContract.Intents.Insert.PHONE)
            ?: intent.getStringExtra("phone")
            ?: intent.getStringExtra("phone_number")
            ?: ""

        contactId = intent.getLongExtra(EXTRA_CONTACT_ID, -1L)
        val rawIdExtra = intent.getIntExtra(EXTRA_RAW_ID, -1)
        val lookupKeyExtra = intent.getStringExtra(EXTRA_LOOKUP_KEY)
        val phoneExtra = intent.getStringExtra(EXTRA_PHONE_NUMBER) ?: prefillPhone
        val needsAsyncResolution = contactId == -1L && (
            rawIdExtra != -1 ||
                !lookupKeyExtra.isNullOrEmpty() ||
                (intent.data != null && (intent.data?.scheme == "content" || intent.data?.authority == ContactsContract.AUTHORITY)) ||
                !phoneExtra.isNullOrEmpty()
            )

        if (contactId == -1L && !needsAsyncResolution && !isNewContact && prefillName.isEmpty() && prefillPhone.isEmpty()) {
            toast("Contact not found")
            finish()
            return
        }

        if (contactId == -1L && !needsAsyncResolution) {
            isNewContact = true
            val trimmedPrefill = prefillName.trim()
            firstName = trimmedPrefill.substringBefore(' ', trimmedPrefill)
            surname = if (' ' in trimmedPrefill) trimmedPrefill.substringAfter(' ').trim() else ""
            contactName = trimmedPrefill
            if (prefillPhone.isNotEmpty()) {
                phoneNumbersList.clear()
                phoneNumbersList.add(PhoneNumberData(number = prefillPhone))
            }
        }

        binding.apply {
            setupEdgeToEdge(padBottomSystem = listOf(contactDetailsScrollView))
            setupMaterialScrollListener(contactDetailsScrollView, contactDetailsAppbar)
        }

        val bgColor = getNovaBackgroundColor()
        binding.contactDetailsCoordinator.setBackgroundColor(bgColor)
        binding.contactDetailsAppbar.setBackgroundColor(bgColor)
        binding.contactDetailsToolbar.setBackgroundColor(bgColor)
        binding.contactDetailsScrollView.setBackgroundColor(Color.TRANSPARENT)

        val accentColor = getNovaAccentColor()
        val callBtnBgColor = accentColor.adjustForContrast(bgColor)
        binding.callActionIcon.backgroundTintList = ColorStateList.valueOf(callBtnBgColor)
        binding.callActionIcon.applyColorFilter(callBtnBgColor.getContrastColor())

        setupActions()
        setupContactEditorComposeView()
        updateTextColors(binding.contactDetailsCoordinator)

        val headerTextColor = bgColor.getContrastColor()
        val headerSecondaryTextColor = headerTextColor.adjustAlpha(0.7f)
        binding.contactName.setTextColor(headerTextColor)
        binding.contactNumber.setTextColor(headerSecondaryTextColor)
        binding.callActionText.setTextColor(headerTextColor)
        binding.messageActionText.setTextColor(headerTextColor)
        binding.videoCallActionText.setTextColor(headerTextColor)

        val cardBgColor = resources.getColor(R.color.nova_card, theme)
        binding.phoneNumbersCard.backgroundTintList = ColorStateList.valueOf(cardBgColor)
        binding.socialAppsCard.backgroundTintList = ColorStateList.valueOf(cardBgColor)
        binding.contactSettingsCard.backgroundTintList = ColorStateList.valueOf(cardBgColor)

        val cardTextColor = cardBgColor.getContrastColor()
        val cardSecondaryTextColor = cardTextColor.adjustAlpha(0.7f)
        val cardHeaderColor = accentColor.adjustForContrast(cardBgColor)

        binding.phoneNumbersTitle.setTextColor(cardHeaderColor)
        binding.socialAppsIcon.applyColorFilter(cardHeaderColor)
        binding.socialAppsTitle.setTextColor(cardHeaderColor)
        binding.contactSettingsIcon.applyColorFilter(cardHeaderColor)
        binding.contactSettingsTitle.setTextColor(cardHeaderColor)

        binding.whatsappText.setTextColor(cardTextColor)
        binding.telegramText.setTextColor(cardTextColor)

        binding.editContactTitle.setTextColor(cardTextColor)
        binding.editContactSubtitle.setTextColor(cardSecondaryTextColor)
        binding.editContactIcon.applyColorFilter(cardTextColor)

        binding.customRingtoneTitle.setTextColor(cardTextColor)
        binding.customRingtoneSubtitle.setTextColor(cardSecondaryTextColor)
        binding.customRingtoneIcon.applyColorFilter(cardTextColor)

        binding.callScreenBgTitle.setTextColor(cardTextColor)
        binding.callScreenBgSubtitle.setTextColor(cardSecondaryTextColor)
        binding.callScreenBgIcon.applyColorFilter(cardTextColor)

        binding.shareContactTitle.setTextColor(cardTextColor)
        binding.shareContactSubtitle.setTextColor(cardSecondaryTextColor)
        binding.shareContactIcon.applyColorFilter(cardTextColor)

        binding.qrCodeTitle.setTextColor(cardTextColor)
        binding.qrCodeSubtitle.setTextColor(cardSecondaryTextColor)
        binding.qrCodeIcon.applyColorFilter(cardTextColor)

        binding.aiPersonaTitle.setTextColor(cardTextColor)
        binding.aiPersonaSubtitle.setTextColor(cardSecondaryTextColor)
        binding.aiPersonaIcon.applyColorFilter(cardHeaderColor)

        binding.deleteContactTitle.setTextColor(cardTextColor)
        binding.deleteContactSubtitle.setTextColor(cardSecondaryTextColor)
        binding.deleteContactIcon.applyColorFilter(Color.parseColor("#FF453A"))

        val dividerColor = cardTextColor.adjustAlpha(0.15f)
        binding.divider1.setBackgroundColor(dividerColor)
        binding.divider2.setBackgroundColor(dividerColor)
        binding.dividerBg.setBackgroundColor(dividerColor)
        binding.divider3.setBackgroundColor(dividerColor)
        binding.divider4.setBackgroundColor(dividerColor)
        binding.dividerAiPersona.setBackgroundColor(dividerColor)

        binding.messageActionIcon.backgroundTintList = ColorStateList.valueOf(cardBgColor)
        binding.messageActionIcon.applyColorFilter(cardTextColor)
        binding.videoCallActionIcon.backgroundTintList = ColorStateList.valueOf(cardBgColor)
        binding.videoCallActionIcon.applyColorFilter(cardTextColor)

        if (needsAsyncResolution) {
            binding.progressIndicator.beVisible()
            resolveContactIdAsync(rawIdExtra, lookupKeyExtra, intent.data, phoneExtra)
        } else if (isNewContact || autoEditPending || contactId == -1L) {
            binding.progressIndicator.beGone()
            autoEditPending = false
            showEditContactDialog()
        }
    }

    private fun resolveContactIdAsync(
        rawIdExtra: Int,
        lookupKeyExtra: String?,
        intentData: Uri?,
        phoneExtra: String?,
    ) {
        ensureBackgroundThread {
            var foundId = -1L
            if (rawIdExtra != -1) {
                try {
                    contentResolver.query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                        "${ContactsContract.RawContacts._ID} = ?",
                        arrayOf(rawIdExtra.toString()),
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) {
                            foundId = cursor.getLong(0)
                        }
                    }
                } catch (_: Exception) {
                }
            }
            if (foundId == -1L && !lookupKeyExtra.isNullOrEmpty()) {
                try {
                    val lookupUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKeyExtra)
                    contentResolver.query(lookupUri, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) foundId = cursor.getLong(0)
                    }
                } catch (_: Exception) {
                }
            }
            if (foundId == -1L && intentData != null && intentData.scheme == "content" && intentData.authority == ContactsContract.AUTHORITY) {
                try {
                    contentResolver.query(intentData, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) foundId = cursor.getLong(0)
                    }
                } catch (_: Exception) {
                }
            }
            if (foundId == -1L && !phoneExtra.isNullOrEmpty()) {
                try {
                    val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneExtra))
                    contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup._ID)
                            if (idIdx >= 0) foundId = cursor.getLong(idIdx)
                        }
                    }
                } catch (_: Exception) {
                }
            }

            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                contactId = foundId
                if (contactId == -1L) {
                    if (!isNewContact && prefillName.isEmpty() && prefillPhone.isEmpty()) {
                        toast("Contact not found")
                        finish()
                        return@runOnUiThread
                    }
                    isNewContact = true
                    val trimmedPrefill = prefillName.trim()
                    firstName = trimmedPrefill.substringBefore(' ', trimmedPrefill)
                    surname = if (' ' in trimmedPrefill) trimmedPrefill.substringAfter(' ').trim() else ""
                    contactName = trimmedPrefill
                    if (prefillPhone.isNotEmpty()) {
                        phoneNumbersList.clear()
                        phoneNumbersList.add(PhoneNumberData(number = prefillPhone))
                    }
                    binding.progressIndicator.beGone()
                    autoEditPending = false
                    showEditContactDialog()
                } else {
                    loadContactData()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.contactDetailsAppbar, NavigationIcon.Arrow)
        setupToolbarMenu()
        if (editorState == null && aiPersonaProfileState == null) {
            loadContactData()
        }
    }

    private fun setupToolbarMenu() {
        binding.contactDetailsToolbar.menu.clear()
        binding.contactDetailsToolbar.inflateMenu(R.menu.menu_contact_details)
        val favoriteItem = binding.contactDetailsToolbar.menu.findItem(R.id.action_favorite)
        favoriteItem?.setIcon(if (isFavorite) R.drawable.ic_star_vector else R.drawable.ic_star_outline)
        favoriteItem?.icon?.applyColorFilter(getProperTextColor())
        binding.contactDetailsToolbar.menu.findItem(R.id.action_edit)?.icon?.applyColorFilter(getProperTextColor())

        binding.contactDetailsToolbar.setOnMenuItemClickListener { menuItem ->
            onOptionsItemSelected(menuItem)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_contact_details, menu)
        val favoriteItem = menu.findItem(R.id.action_favorite)
        favoriteItem?.setIcon(if (isFavorite) R.drawable.ic_star_vector else R.drawable.ic_star_outline)
        favoriteItem?.icon?.applyColorFilter(getProperTextColor())
        menu.findItem(R.id.action_edit)?.icon?.applyColorFilter(getProperTextColor())
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_favorite -> {
                toggleFavorite()
                return true
            }
            R.id.action_edit -> {
                showEditContactDialog()
                return true
            }
            R.id.action_delete -> {
                askConfirmDeleteContact()
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private fun setupActions() {
        binding.apply {
            callAction.setOnClickListener {
                val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
                if (primaryNumber.isNotEmpty()) {
                    startCallWithConfirmationCheck(primaryNumber, this@ContactDetailsActivity.contactName)
                } else {
                    toast(R.string.no_phone_number_found)
                }
            }

            messageAction.setOnClickListener {
                val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
                if (primaryNumber.isNotEmpty()) {
                    launchSendSMSIntent(primaryNumber)
                } else {
                    toast(R.string.no_phone_number_found)
                }
            }

            videoCallAction.setOnClickListener {
                val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
                if (primaryNumber.isNotEmpty()) {
                    launchVideoCall(primaryNumber)
                } else {
                    toast(R.string.no_phone_number_found)
                }
            }

            whatsappButton.setOnClickListener {
                val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
                if (primaryNumber.isNotEmpty()) {
                    launchWhatsApp(primaryNumber)
                } else {
                    toast(R.string.no_phone_number_found)
                }
            }

            telegramButton.setOnClickListener {
                val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
                if (primaryNumber.isNotEmpty()) {
                    launchTelegram(primaryNumber)
                } else {
                    toast(R.string.no_phone_number_found)
                }
            }

            editContactRow.setOnClickListener {
                showEditContactDialog()
            }

            customRingtoneRow.setOnClickListener {
                pickCustomRingtone()
            }

            callScreenBgRow.setOnClickListener {
                showCallScreenBgOptions()
            }

            shareContactRow.setOnClickListener {
                shareContact()
            }

            qrCodeRow.setOnClickListener {
                showContactQRCode()
            }

            aiPersonaRow.setOnClickListener {
                openAiPersonaEditorSheet()
            }

            deleteContactRow.setOnClickListener {
                askConfirmDeleteContact()
            }
        }
    }

    private fun askConfirmDeleteContact() {
        if (contactId == -1L) return
        val question = String.format(getString(R.string.deletion_confirmation), "\"$contactName\"")
        ConfirmationDialog(this, question) {
            handlePermission(PERMISSION_WRITE_CONTACTS) { hasPerm ->
                if (hasPerm) {
                    deleteCurrentContact()
                }
            }
        }
    }

    private fun deleteCurrentContact() {
        binding.progressIndicator.beVisible()
        ensureBackgroundThread {
            try {
                val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                contentResolver.delete(contactUri, null, null)

                ContactsCache.invalidate()
                com.callpilot.phone.helpers.RecentsHelper(this).invalidateCache()
                EventBus.getDefault().post(Events.ContactsUpdated(contactId))

                runOnUiThread {
                    toast("Contact deleted")
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.progressIndicator.beGone()
                    toast("Failed to delete contact: ${e.message}")
                }
            }
        }
    }

    private fun loadContactData() {
        isContactLoaded = false
        val generation = ++loadGeneration
        if (contactId == -1L) {
            binding.progressIndicator.beGone()
            return
        }
        val targetContactId = contactId
        ensureBackgroundThread {
            try {
                var loadedName = ""
                var loadedFavorite = false
                var loadedPhotoUri = ""
                var loadedRawId = -1L
                var loadedAccName = ""
                var loadedAccType = ""
                var loadedFirst = ""
                var loadedMiddle = ""
                var loadedSurname = ""
                var loadedNickname = ""
                var loadedNicknameId = -1L
                var loadedEmail = ""
                var loadedEmailId = -1L
                var loadedAddress = ""
                var loadedAddressId = -1L
                var loadedNotes = ""
                var loadedNotesId = -1L
                var loadedCompany = ""
                var loadedCompanyId = -1L
                var loadedAvailCategories = ContactCategoryHelper.DEFAULT_CATEGORIES
                var loadedSelCategories = emptyList<String>()
                val dedupPhones = ArrayList<PhoneNumberData>()

                // 1. Contact main record
                var loadedDisplayPrimary = ""
                var loadedDisplayAlternative = ""
                val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, targetContactId)
                val contactProjection = arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.DISPLAY_NAME_ALTERNATIVE,
                    ContactsContract.Contacts.STARRED,
                    ContactsContract.Contacts.PHOTO_URI,
                    ContactsContract.Contacts.CUSTOM_RINGTONE
                )
                contentResolver.query(contactUri, contactProjection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                        val priIndex = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                        val altIndex = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_ALTERNATIVE)
                        val starredIndex = cursor.getColumnIndex(ContactsContract.Contacts.STARRED)
                        val photoUriIndex = cursor.getColumnIndex(ContactsContract.Contacts.PHOTO_URI)
                        loadedName = if (nameIndex >= 0) cursor.getString(nameIndex) ?: "" else ""
                        loadedDisplayPrimary = if (priIndex >= 0) cursor.getString(priIndex) ?: loadedName else loadedName
                        loadedDisplayAlternative = if (altIndex >= 0) cursor.getString(altIndex) ?: loadedDisplayPrimary else loadedDisplayPrimary
                        loadedFavorite = if (starredIndex >= 0) cursor.getInt(starredIndex) == 1 else false
                        loadedPhotoUri = if (photoUriIndex >= 0) cursor.getString(photoUriIndex) ?: "" else ""
                    }
                }

                // 2. Raw Contact ID lookup (prefer Google > writable cloud > local > SIM > read-only)
                val writableTypes = com.callpilot.phone.helpers.AccountUtils.getWritableAccountTypes(this@ContactDetailsActivity)
                val rawEntries = ArrayList<RawContactEntry>()
                val rawUri = ContactsContract.RawContacts.CONTENT_URI
                val rawProjection = arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                )
                contentResolver.query(
                    rawUri,
                    rawProjection,
                    "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(targetContactId.toString()),
                    RAW_CONTACTS_ORDER,
                )?.use { cursor ->
                    val rawIdIdx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
                    val accountNameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                    val accountTypeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                    while (cursor.moveToNext()) {
                        val rId = if (rawIdIdx >= 0) cursor.getLong(rawIdIdx) else -1L
                        if (rId != -1L) {
                            val accName = if (accountNameIdx >= 0) cursor.getString(accountNameIdx) ?: "" else ""
                            val accType = if (accountTypeIdx >= 0) cursor.getString(accountTypeIdx) ?: "" else ""
                            rawEntries.add(RawContactEntry(rId, accName, accType))
                        }
                    }
                }
                val primaryRawEntry = rawEntries.minWithOrNull(
                    compareBy<RawContactEntry>(
                        { com.callpilot.phone.helpers.AccountUtils.rawContactPriority(it.accountType, writableTypes) },
                        { it.id }
                    )
                )
                if (primaryRawEntry != null) {
                    loadedRawId = primaryRawEntry.id
                    loadedAccName = primaryRawEntry.accountName
                    loadedAccType = primaryRawEntry.accountType
                    if (com.callpilot.phone.helpers.AccountUtils.isDeviceStorage(loadedAccType)) {
                        loadedAccName = ""
                        loadedAccType = ""
                    }
                }

                // 3. Structured Name (prefer primary raw contact so 3rd-party raw contacts never splice names)
                val nameDataUri = ContactsContract.Data.CONTENT_URI
                val nameProjection = arrayOf(
                    ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                    ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME,
                    ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME,
                    ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME
                )
                fun readStructuredName(selection: String, args: Array<String>): Boolean {
                    var found = false
                    contentResolver.query(nameDataUri, nameProjection, selection, args, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            found = true
                            val givenIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME)
                            val middleIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME)
                            val familyIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME)
                            val displayIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME)

                            loadedFirst = if (givenIdx >= 0) cursor.getString(givenIdx) ?: "" else ""
                            loadedMiddle = if (middleIdx >= 0) cursor.getString(middleIdx) ?: "" else ""
                            loadedSurname = if (familyIdx >= 0) cursor.getString(familyIdx) ?: "" else ""

                            val authoritative = if (config.startNameWithSurname) loadedDisplayAlternative else loadedDisplayPrimary
                            val rawFallback = authoritative.ifBlank {
                                if (displayIdx >= 0) cursor.getString(displayIdx) ?: loadedName else loadedName
                            }
                            loadedName = if (!config.useCustomContactNameFormat && authoritative.isNotBlank()) {
                                com.callpilot.phone.extensions.cleanNameString(authoritative)
                            } else {
                                getFormattedContactName(loadedFirst, loadedMiddle, loadedSurname, rawFallback, this@ContactDetailsActivity)
                            }
                        }
                    }
                    return found
                }
                val loadedFromPrimary = if (loadedRawId != -1L) {
                    readStructuredName(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(loadedRawId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
                    )
                } else false
                if (!loadedFromPrimary) {
                    readStructuredName(
                        "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(targetContactId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
                    )
                }

                // 3b. Nickname, Email, Address, Notes (prefer writable raw contact IDs; read-only fallback returns -1L row id)
                val writableRawEntryIds = rawEntries
                    .filter { it.accountType.isBlank() || it.accountType in writableTypes }
                    .map { it.id }

                fun querySingleDataField(mimeType: String, valueCol: String): Pair<Long, String> {
                    if (loadedRawId != -1L && loadedRawId in writableRawEntryIds) {
                        contentResolver.query(
                            ContactsContract.Data.CONTENT_URI,
                            arrayOf(ContactsContract.Data._ID, valueCol),
                            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                            arrayOf(loadedRawId.toString(), mimeType),
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                return cursor.getLong(0) to (cursor.getString(1) ?: "")
                            }
                        }
                    }
                    val otherWritableIds = writableRawEntryIds.filter { it != loadedRawId }
                    if (otherWritableIds.isNotEmpty()) {
                        val placeholders = otherWritableIds.joinToString(",") { "?" }
                        val args = (otherWritableIds.map { it.toString() } + mimeType).toTypedArray()
                        contentResolver.query(
                            ContactsContract.Data.CONTENT_URI,
                            arrayOf(ContactsContract.Data._ID, valueCol),
                            "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders) AND ${ContactsContract.Data.MIMETYPE} = ?",
                            args,
                            RAW_CONTACTS_ORDER,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                return cursor.getLong(0) to (cursor.getString(1) ?: "")
                            }
                        }
                    }
                    contentResolver.query(
                        ContactsContract.Data.CONTENT_URI,
                        arrayOf(ContactsContract.Data._ID, valueCol),
                        "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(targetContactId.toString(), mimeType),
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            return -1L to (cursor.getString(1) ?: "")
                        }
                    }
                    return -1L to ""
                }
                querySingleDataField(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Nickname.NAME).also {
                    loadedNicknameId = it.first; loadedNickname = it.second
                }
                querySingleDataField(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Email.ADDRESS).also {
                    loadedEmailId = it.first; loadedEmail = it.second
                }
                querySingleDataField(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS).also {
                    loadedAddressId = it.first; loadedAddress = it.second
                }
                querySingleDataField(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Note.NOTE).also {
                    loadedNotesId = it.first; loadedNotes = it.second
                }
                querySingleDataField(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Organization.COMPANY).also {
                    loadedCompanyId = it.first; loadedCompany = it.second
                }
                ContactCategoryHelper.loadAvailableAndSelectedCategories(
                    context = this@ContactDetailsActivity,
                    contactId = targetContactId,
                    accountName = loadedAccName,
                    accountType = loadedAccType,
                    customSaved = config.customContactCategories,
                ).also { (avail, sel) ->
                    loadedAvailCategories = avail
                    loadedSelCategories = sel
                }

                // 4. Phone Numbers & Types
                val rawPhoneNumbers = ArrayList<PhoneNumberData>()
                contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Data._ID,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL
                    ),
                    "${ContactsContract.Data.CONTACT_ID} = ?",
                    arrayOf(targetContactId.toString()),
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Data._ID)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                    val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                    while (cursor.moveToNext()) {
                        val dId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                        val num = if (numIdx >= 0) cursor.getString(numIdx) ?: "" else ""
                        val pType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                        val pLabel = if (labelIdx >= 0) cursor.getString(labelIdx) ?: "" else ""

                        if (num.isNotEmpty()) {
                            rawPhoneNumbers.add(PhoneNumberData(dId, num, pType, pLabel))
                        }
                    }
                }

                for (pData in rawPhoneNumbers) {
                    val existingIndex = dedupPhones.indexOfFirst { existing ->
                        com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(pData.number, existing.number)
                    }
                    if (existingIndex == -1) {
                        dedupPhones.add(pData)
                    } else if (pData.number.contains("+") && !dedupPhones[existingIndex].number.contains("+")) {
                        dedupPhones[existingIndex] = pData
                    }
                }

                runOnUiThread {
                    if (generation == loadGeneration && !isDestroyed && !isFinishing) {
                        contactName = loadedName
                        isFavorite = loadedFavorite
                        currentPhotoUriString = loadedPhotoUri
                        rawContactId = loadedRawId
                        rawContactAccountName = loadedAccName
                        rawContactAccountType = loadedAccType
                        firstName = loadedFirst
                        middleName = loadedMiddle
                        surname = loadedSurname
                        contactNicknameDataId = loadedNicknameId
                        contactNickname = loadedNickname
                        contactEmailDataId = loadedEmailId
                        contactEmail = loadedEmail
                        contactAddressDataId = loadedAddressId
                        contactAddress = loadedAddress
                        contactNotesDataId = loadedNotesId
                        contactNotes = loadedNotes
                        contactCompanyDataId = loadedCompanyId
                        contactCompany = loadedCompany
                        contactAvailableCategories = loadedAvailCategories
                        contactSelectedCategories = loadedSelCategories
                        phoneNumbersList.clear()
                        phoneNumbersList.addAll(dedupPhones)
                        bindUI()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.progressIndicator.beGone()
                    if (generation == loadGeneration) toast("Failed to load contact")
                }
            }
        }
    }

    private fun bindUI() {
        isContactLoaded = true
        binding.progressIndicator.beGone()
        setupToolbarMenu()

        binding.contactName.text = if (contactName.isNotEmpty()) contactName else getString(R.string.unknown_caller)
        val primaryNum = phoneNumbersList.firstOrNull()?.number ?: ""
        val formattedPrimary = if (config.formatPhoneNumbers) primaryNum.formatPhoneNumber() else primaryNum
        binding.contactNumber.text = formattedPrimary

        SimpleContactsHelper(this).loadContactImage(currentPhotoUriString, binding.contactImage, contactName)

        // Bind phone numbers list
        binding.phoneNumbersContainer.removeAllViews()
        if (phoneNumbersList.isEmpty()) {
            binding.phoneNumbersCard.beGone()
        } else {
            binding.phoneNumbersCard.beVisible()
            val cardBgColor = resources.getColor(R.color.nova_card, theme)
            val cardTextColor = cardBgColor.getContrastColor()
            val cardSecondaryTextColor = cardTextColor.adjustAlpha(0.7f)
            val accentColor = getNovaAccentColor()

            for (pData in phoneNumbersList) {
                val itemBinding = ItemContactPhoneNumberBinding.inflate(layoutInflater, binding.phoneNumbersContainer, false)
                val displayNumber = if (config.formatPhoneNumbers) pData.number.formatPhoneNumber() else pData.number
                itemBinding.phoneNumberText.text = displayNumber
                itemBinding.phoneNumberText.setTextColor(cardTextColor)
                itemBinding.phoneTypeText.text = getPhoneTypeName(pData.type, pData.label)
                itemBinding.phoneTypeText.setTextColor(cardSecondaryTextColor)
                itemBinding.phoneCallIcon.applyColorFilter(accentColor.adjustForContrast(cardBgColor))
                itemBinding.phoneSmsIcon.applyColorFilter(cardSecondaryTextColor)

                itemBinding.phoneCallIcon.setOnClickListener {
                    startCallWithConfirmationCheck(pData.number, contactName)
                }

                itemBinding.phoneSmsIcon.setOnClickListener {
                    launchSendSMSIntent(pData.number)
                }

                binding.phoneNumbersContainer.addView(itemBinding.root)
            }
        }

        updateRingtoneSubtitle()
        updateCallScreenBgSubtitle()
        updateAiPersonaSubtitle()

        if (autoEditPending || (isNewContact && contactId == -1L)) {
            autoEditPending = false
            showEditContactDialog()
        }
    }

    private fun getPhoneTypeName(type: Int, label: String): String {
        return when (type) {
            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
            ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
            ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
            ContactsContract.CommonDataKinds.Phone.TYPE_OTHER -> "Other"
            ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> label.ifEmpty { "Custom" }
            else -> "Mobile"
        }
    }

    private fun updateRingtoneSubtitle() {
        ensureBackgroundThread {
            val ringtoneUriString = getContactRingtoneUri()
            val ringtoneTitle = if (ringtoneUriString.isNullOrEmpty()) {
                "Default"
            } else {
                try {
                    RingtoneManager.getRingtone(this, Uri.parse(ringtoneUriString))?.getTitle(this) ?: "Default"
                } catch (e: Exception) {
                    "Default"
                }
            }
            runOnUiThread {
                binding.customRingtoneSubtitle.text = ringtoneTitle
            }
        }
    }

    private fun getContactRingtoneUri(): String? {
        val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
        val projection = arrayOf(ContactsContract.Contacts.CUSTOM_RINGTONE)
        return try {
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun toggleFavorite() {
        if (contactId == -1L) return
        handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
            if (!granted) {
                toast(org.fossify.commons.R.string.no_contacts_permission)
                return@handlePermission
            }
            ensureBackgroundThread {
                try {
                    val values = ContentValues().apply {
                        put(ContactsContract.Contacts.STARRED, if (isFavorite) 0 else 1)
                    }
                    val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                    contentResolver.update(contactUri, values, null, null)
                    isFavorite = !isFavorite
                    ContactsCache.invalidate()
                    EventBus.getDefault().post(Events.ContactsUpdated(contactId))
                    runOnUiThread {
                        setupToolbarMenu()
                        toast(if (isFavorite) "Added to favorites" else "Removed from favorites")
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private var selectedCallerBgUri: Uri? = null
    private var isPhotoRemoved = false

    private fun decodeSampledBitmap(uri: Uri, maxDimension: Int = 720): Bitmap? {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
            contentResolver.openInputStream(uri)?.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun encodePhotoBytes(uri: Uri): ByteArray? {
        val bitmap = decodeSampledBitmap(uri, maxDimension = 720) ?: return null
        return try {
            var quality = 90
            var bytes: ByteArray
            do {
                val stream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
                bytes = stream.toByteArray()
                quality -= 15
            } while (bytes.size > 200_000 && quality >= 45)
            bytes
        } finally {
            bitmap.recycle()
        }
    }

    private fun updateAiPersonaSubtitle() {
        val primaryNumber = phoneNumbersList.firstOrNull()?.number.orEmpty()
        ensureBackgroundThread {
            AiVaultStore.ensureLoaded(applicationContext)
            val androidGroups = primaryNumber.takeIf { it.isNotBlank() }?.let {
                ContactCategoryHelper.queryGroupTitlesForPhoneNumber(applicationContext, it)
            }.orEmpty()
            val resolved = AiVaultStore.resolveEffectiveCallProfile(
                context = applicationContext,
                callerName = contactName,
                callerNumber = primaryNumber,
                isSavedContact = contactName.isNotBlank(),
                androidGroupTitles = androidGroups,
            )
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    binding.aiPersonaSubtitle.text = resolved.sourceLabel
                }
            }
        }
    }

    private fun openAiPersonaEditorSheet() {
        val primaryNumber = phoneNumbersList.firstOrNull()?.number.orEmpty()
        ensureBackgroundThread {
            AiVaultStore.ensureLoaded(applicationContext)
            val androidGroups = primaryNumber.takeIf { it.isNotBlank() }?.let {
                ContactCategoryHelper.queryGroupTitlesForPhoneNumber(applicationContext, it)
            }.orEmpty()
            val resolved = AiVaultStore.resolveEffectiveCallProfile(
                context = applicationContext,
                callerName = contactName,
                callerNumber = primaryNumber,
                isSavedContact = true,
                androidGroupTitles = androidGroups,
            )
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    aiPersonaProfileState = resolved
                    binding.contactDetailsAppbar.beGone()
                    binding.contactDetailsScrollView.beGone()
                    binding.contactEditorComposeView.beVisible()
                }
            }
        }
    }

    private fun closeAiPersonaSheet() {
        hideKeyboard()
        aiPersonaProfileState = null
        if (editorState == null) {
            binding.contactEditorComposeView.beGone()
            binding.contactDetailsAppbar.beVisible()
            binding.contactDetailsScrollView.beVisible()
        }
        updateAiPersonaSubtitle()
    }

    private fun setupContactEditorComposeView() {
        binding.contactEditorComposeView.setContent {
            RelayTheme {
                val state = editorState
                val personaProfile = aiPersonaProfileState
                if (state != null) {
                    ContactEditorScreen(
                        state = state,
                        onStateChange = { editorState = it },
                        onClose = { closeContactEditor(finishIfNew = true) },
                        onSave = { submit -> handleEditorSave(state, submit) },
                        onPickGoogleAccount = { launchGoogleAccountPickerForEditor() },
                        onPickCallerBg = { startPickCallerBgIntent() },
                        onAddCustomCategory = { categoryName ->
                            val updated = config.customContactCategories.toMutableSet().apply { add(categoryName) }
                            config.customContactCategories = updated
                        },
                        onPickPhoto = { startPickContactPhotoIntent() },
                        onRemovePhoto = {
                            selectedPhotoUri = null
                            isPhotoRemoved = true
                            editorState = editorState?.copy(photoUri = null, isPhotoRemoved = true)
                        },
                    )
                } else if (personaProfile != null) {
                    BackHandler(enabled = true) {
                        closeAiPersonaSheet()
                    }
                    val primaryNumber = phoneNumbersList.firstOrNull()?.number.orEmpty()
                    var latestModePolicies by remember(personaProfile) {
                        mutableStateOf(personaProfile.contactOverride?.modePolicies.orEmpty())
                    }
                    ContactPersonaOverrideSheetContent(
                        contactName = contactName.ifBlank { primaryNumber },
                        phoneNumber = primaryNumber,
                        resolvedProfile = personaProfile,
                        personas = AiVaultStore.personas.collectAsState().value,
                        onSave = { assignedPersonaId, defaultLanguage, tonePrompt, toneTags, replyLength, aiDisclosure, customGreeting, avoidRules, busyAction ->
                            val nextPolicies = latestModePolicies.ifEmpty {
                                if (busyAction != null) mapOf(AssistantMode.BUSY to busyAction) else emptyMap()
                            }
                            AiVaultStore.upsertContactOverride(
                                context = applicationContext,
                                contactName = contactName.ifBlank { primaryNumber },
                                phoneNumber = primaryNumber,
                                assignedPersonaId = assignedPersonaId,
                                clearAssignedPersona = assignedPersonaId == null,
                                defaultLanguage = defaultLanguage,
                                clearDefaultLanguage = defaultLanguage == null,
                                tonePrompt = tonePrompt,
                                toneTags = toneTags,
                                replyLength = replyLength,
                                clearReplyLength = replyLength == null,
                                aiDisclosure = aiDisclosure,
                                clearAiDisclosure = aiDisclosure == null,
                                customGreeting = customGreeting,
                                avoidRules = avoidRules,
                                modePolicies = nextPolicies,
                            )
                            closeAiPersonaSheet()
                        },
                        onResetToInherited = {
                            AiVaultStore.clearContactOverride(applicationContext, contactName, primaryNumber)
                            closeAiPersonaSheet()
                        },
                        onDismiss = { closeAiPersonaSheet() },
                        onSaveModePolicies = { latestModePolicies = it },
                    )
                }
            }
        }
    }

    private fun closeContactEditor(finishIfNew: Boolean) {
        hideKeyboard()
        editorState = null
        binding.contactEditorComposeView.beGone()
        if (finishIfNew && contactId == -1L) {
            finish()
        } else {
            binding.contactDetailsAppbar.beVisible()
            binding.contactDetailsScrollView.beVisible()
        }
    }

    private fun launchGoogleAccountPickerForEditor() {
        pendingGoogleAccountPick = { pickedName, pickedType ->
            if (pickedName.isNotBlank()) {
                val updatedAccounts = AccountUtils.withAccount(
                    AccountUtils.getAvailableAccounts(this@ContactDetailsActivity),
                    pickedName,
                    pickedType,
                )
                val newIdx = AccountUtils.indexOfAccount(updatedAccounts, pickedName, pickedType)
                editorState = editorState?.copy(
                    availableAccounts = updatedAccounts,
                    selectedAccountIndex = newIdx,
                )
            }
        }
        try {
            val chooserIntent = android.accounts.AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(AccountUtils.GOOGLE_ACCOUNT_TYPE),
                null,
                null,
                null,
                null,
            )
            chooseGoogleAccountLauncher.launch(chooserIntent)
        } catch (_: Exception) {
            pendingGoogleAccountPick = null
            toast(R.string.sync_google_contacts_none)
        }
    }

    private fun handleEditorSave(currentState: ContactEditorState, submit: ContactEditorSubmitData) {
        if (isSavingContact) return
        val canChangeAccount = contactId == -1L || AccountUtils.isDeviceStorage(rawContactAccountType)
        val accountChanged = contactId == -1L ||
            (canChangeAccount && submit.selectedAccountIndex != editorInitialAccountIndex)
        val selectedAccount = if (accountChanged && submit.selectedAccountIndex in currentState.availableAccounts.indices) {
            currentState.availableAccounts[submit.selectedAccountIndex]
        } else {
            null
        }

        val cloudDefault = AccountUtils.getSystemCloudDefaultAccount(this)
        if (selectedAccount != null && cloudDefault != null && AccountUtils.isLocalOrSim(selectedAccount)) {
            showLocalSaveBlockedDialog(cloudDefault.name)
            return
        }

        isSavingContact = true
        isPhotoRemoved = isPhotoRemoved || submit.isPhotoRemoved
        editorState = currentState.copy(isSaving = true, validationError = null)

        val accountName = selectedAccount?.name?.ifEmpty { null }
        val accountType = selectedAccount?.type?.ifEmpty { null }
        val updatedPhones = submit.phones.map {
            PhoneNumberData(
                dataId = it.dataId,
                number = it.number,
                type = it.type,
                label = it.label,
            )
        }

        if (contactId == -1L) {
            saveNewContact(
                newGivenName = submit.firstName,
                newMiddleName = "",
                newFamilyName = submit.lastName,
                newPhoneNumbers = updatedPhones,
                newPhotoUri = selectedPhotoUri,
                accountName = accountName,
                accountType = accountType,
                nickname = "",
                email = submit.email,
                address = "",
                notes = submit.notes,
                company = submit.company,
                categories = submit.selectedCategories,
                removeCallerBg = submit.isCallerBgRemoved,
            )
        } else {
            saveContactEdits(
                newGivenName = submit.firstName,
                newMiddleName = middleName,
                newFamilyName = submit.lastName,
                newPhoneNumbers = updatedPhones,
                newPhotoUri = selectedPhotoUri,
                accountName = accountName,
                accountType = accountType,
                nickname = contactNickname,
                email = submit.email,
                address = contactAddress,
                notes = submit.notes,
                company = submit.company,
                categories = submit.selectedCategories,
                removeCallerBg = submit.isCallerBgRemoved,
            )
        }
    }

    private fun showEditContactDialog() {
        if (contactId != -1L && !isContactLoaded) {
            autoEditPending = true
            return
        }
        handlePermission(PERMISSION_WRITE_CONTACTS) { hasPerm ->
            if (!hasPerm) {
                toast(R.string.no_contacts_permission)
                if (contactId == -1L && !isFinishing) finish()
                return@handlePermission
            }

            selectedPhotoUri = null
            selectedCallerBgUri = null
            isPhotoRemoved = false
            if (contactId == -1L) {
                binding.contactDetailsAppbar.beGone()
                binding.contactDetailsScrollView.beGone()
            }

            ensureBackgroundThread {
                val initialAccountName = if (contactId == -1L) config.defaultContactAccountName else rawContactAccountName
                val initialAccountType = if (contactId == -1L) config.defaultContactAccountType else rawContactAccountType
                val availableAccounts = AccountUtils.getAvailableAccounts(this).let {
                    if (contactId == -1L) it else AccountUtils.withAccount(it, initialAccountName, initialAccountType)
                }
                val initialAccountIndex = if (contactId == -1L) {
                    val preferredCloud = AccountUtils.getPreferredCloudAccount(this, availableAccounts)
                    AccountUtils.indexForNewContact(
                        availableAccounts,
                        initialAccountName,
                        initialAccountType,
                        config.hasDefaultContactAccount,
                        preferredCloud?.name,
                        preferredCloud?.type,
                    )
                } else {
                    AccountUtils.indexOfAccount(availableAccounts, initialAccountName, initialAccountType)
                }
                val resolvedAcc = availableAccounts.getOrNull(initialAccountIndex)
                val (availCats, selCats) = if (contactId == -1L) {
                    ContactCategoryHelper.loadAvailableAndSelectedCategories(
                        context = this,
                        contactId = -1L,
                        accountName = resolvedAcc?.name,
                        accountType = resolvedAcc?.type,
                        customSaved = config.customContactCategories,
                    ).first to emptyList()
                } else {
                    contactAvailableCategories to contactSelectedCategories
                }

                val initialPhones = phoneNumbersList.mapIndexed { idx, p ->
                    ContactEditorPhone(
                        id = (idx + 1).toLong(),
                        dataId = p.dataId,
                        number = p.number,
                        type = p.type,
                        label = p.label,
                    )
                }.ifEmpty {
                    listOf(ContactEditorPhone(id = 1L))
                }
                val existingBg = if (contactId != -1L) config.getContactCustomBackground(contactId) else null

                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    editorInitialAccountIndex = initialAccountIndex
                    editorState = ContactEditorState(
                        isNewContact = contactId == -1L || isNewContact,
                        firstName = firstName,
                        lastName = surname,
                        phones = initialPhones,
                        nextPhoneRowId = (initialPhones.size + 1).toLong(),
                        availableAccounts = availableAccounts,
                        selectedAccountIndex = initialAccountIndex,
                        canSelectAccount = contactId == -1L || AccountUtils.isDeviceStorage(rawContactAccountType),
                        availableCategories = availCats,
                        selectedCategories = selCats,
                        email = contactEmail,
                        company = contactCompany,
                        notes = contactNotes,
                        photoUri = currentPhotoUriString.ifBlank { null },
                        isPhotoRemoved = false,
                        callerBgUri = existingBg,
                        isCallerBgRemoved = false,
                        isSaving = false,
                    )
                    binding.contactEditorComposeView.beVisible()
                }
            }
        }
    }

    private fun showLocalSaveBlockedDialog(cloudAccountName: String) {
        ConfirmationDialog(
            activity = this,
            message = getString(R.string.local_save_blocked_by_cloud_default, cloudAccountName),
            positive = R.string.change_default_account,
            negative = org.fossify.commons.R.string.cancel
        ) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                try {
                    startActivity(Intent(ContactsContract.Settings.ACTION_SET_DEFAULT_ACCOUNT))
                } catch (e: Exception) {
                    toast(R.string.default_account_settings_unavailable)
                }
            } else {
                toast(R.string.default_account_settings_unavailable)
            }
        }
    }

    private fun saveContactEdits(
        newGivenName: String,
        newMiddleName: String,
        newFamilyName: String,
        newPhoneNumbers: List<PhoneNumberData>,
        newPhotoUri: Uri?,
        accountName: String? = null,
        accountType: String? = null,
        nickname: String? = null,
        email: String? = null,
        address: String? = null,
        notes: String? = null,
        company: String? = null,
        categories: List<String> = emptyList(),
        removeCallerBg: Boolean = false,
    ) {
        binding.progressIndicator.beVisible()
        ensureBackgroundThread {
            try {
                val ops = ArrayList<ContentProviderOperation>()
                val writableTypes = com.callpilot.phone.helpers.AccountUtils.getWritableAccountTypes(this)

                // Retrieve all non-deleted RawContact entries associated with this aggregate contactId
                val rawContactEntries = ArrayList<RawContactEntry>()
                val rawUri = ContactsContract.RawContacts.CONTENT_URI
                val rawProjection = arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                )
                val rawSelection = "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0"
                val rawArgs = arrayOf(contactId.toString())
                contentResolver.query(rawUri, rawProjection, rawSelection, rawArgs, RAW_CONTACTS_ORDER)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
                    val accNameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                    val accTypeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                    while (cursor.moveToNext()) {
                        if (idIdx >= 0) {
                            rawContactEntries.add(
                                RawContactEntry(
                                    id = cursor.getLong(idIdx),
                                    accountName = if (accNameIdx >= 0) cursor.getString(accNameIdx) ?: "" else "",
                                    accountType = if (accTypeIdx >= 0) cursor.getString(accTypeIdx) ?: "" else "",
                                )
                            )
                        }
                    }
                }
                val sortedRawEntries = rawContactEntries.sortedWith(
                    compareBy<RawContactEntry>(
                        { com.callpilot.phone.helpers.AccountUtils.rawContactPriority(it.accountType, writableTypes) },
                        { it.id }
                    )
                )

                // Migrate Local contact to Google / chosen cloud account when requested
                if (!accountName.isNullOrBlank() &&
                    !accountType.isNullOrBlank() &&
                    com.callpilot.phone.helpers.AccountUtils.isDeviceStorage(rawContactAccountType)
                ) {
                    val migrateOps = ArrayList<ContentProviderOperation>()
                    val rawIdx = 0
                    migrateOps.add(
                        ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                            .withValue(ContactsContract.RawContacts.STARRED, if (isFavorite) 1 else 0)
                            .build()
                    )
                    val fullName = listOf(newGivenName, newMiddleName, newFamilyName).filter { it.isNotBlank() }.joinToString(" ")
                    if (fullName.isNotBlank()) {
                        val nameBuilder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        if (newGivenName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newGivenName)
                        if (newMiddleName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, newMiddleName)
                        if (newFamilyName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, newFamilyName)
                        nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, fullName)
                        migrateOps.add(nameBuilder.build())
                    }

                    if (!nickname.isNullOrBlank()) {
                        migrateOps.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Nickname.NAME, nickname.trim())
                                .build()
                        )
                    }
                    if (!email.isNullOrBlank()) {
                        migrateOps.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.trim())
                                .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                                .build()
                        )
                    }
                    if (!address.isNullOrBlank()) {
                        migrateOps.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, address.trim())
                                .withValue(ContactsContract.CommonDataKinds.StructuredPostal.TYPE, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME)
                                .build()
                        )
                    }
                    if (!notes.isNullOrBlank()) {
                        migrateOps.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Note.NOTE, notes.trim())
                                .build()
                        )
                    }
                    if (!company.isNullOrBlank()) {
                        migrateOps.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, company.trim())
                                .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
                                .build()
                        )
                    }
                    for (pData in newPhoneNumbers) {
                        if (pData.number.isNotBlank()) {
                            val pb = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, pData.number)
                                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, pData.type)
                            if (pData.label.isNotBlank()) pb.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, pData.label)
                            migrateOps.add(pb.build())
                        }
                    }
                    var myContactsGroupId: Long? = null
                    if (accountType == com.callpilot.phone.helpers.AccountUtils.GOOGLE_ACCOUNT_TYPE) {
                        myContactsGroupId = com.callpilot.phone.helpers.AccountUtils.findGoogleMyContactsGroupId(this, accountName, accountType)
                        if (myContactsGroupId != null) {
                            migrateOps.add(
                                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, myContactsGroupId)
                                    .build()
                            )
                        }
                    }
                    val migAddedGroupIds = HashSet<Long>()
                    if (myContactsGroupId != null) migAddedGroupIds.add(myContactsGroupId)
                    for (catTitle in categories) {
                        val gid = ContactCategoryHelper.findOrCreateGroupId(contentResolver, catTitle, accountName, accountType)
                        if (gid != null && migAddedGroupIds.add(gid)) {
                            migrateOps.add(
                                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, gid)
                                    .build()
                            )
                        }
                    }
                    if (!isPhotoRemoved) {
                        val photoSourceUri = newPhotoUri ?: currentPhotoUriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                        if (photoSourceUri != null) {
                            try {
                                val photoBytes = encodePhotoBytes(photoSourceUri)
                                if (photoBytes != null && photoBytes.isNotEmpty()) {
                                    migrateOps.add(
                                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                                            .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                                            .build()
                                    )
                                }
                            } catch (_: Exception) {}
                        }
                    }
                    val handledMimeTypes = setOf(
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
                    )
                    val localRawIds = sortedRawEntries
                        .filter { com.callpilot.phone.helpers.AccountUtils.isDeviceStorage(it.accountType) }
                        .map { it.id }
                    if (localRawIds.isNotEmpty()) {
                        val placeholders = localRawIds.joinToString(",") { "?" }
                        val extraCols = arrayOf(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3,
                            ContactsContract.Data.DATA4, ContactsContract.Data.DATA5, ContactsContract.Data.DATA6,
                            ContactsContract.Data.DATA7, ContactsContract.Data.DATA8, ContactsContract.Data.DATA9,
                            ContactsContract.Data.DATA10, ContactsContract.Data.DATA11, ContactsContract.Data.DATA12,
                            ContactsContract.Data.DATA13, ContactsContract.Data.DATA14
                        )
                        contentResolver.query(
                            ContactsContract.Data.CONTENT_URI,
                            extraCols,
                            "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders)",
                            localRawIds.map { it.toString() }.toTypedArray(),
                            null
                        )?.use { c ->
                            while (c.moveToNext()) {
                                val mime = c.getString(0) ?: continue
                                if (mime in handledMimeTypes) continue
                                val cloneBuilder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIdx)
                                    .withValue(ContactsContract.Data.MIMETYPE, mime)
                                for (colIdx in 1 until extraCols.size) {
                                    if (!c.isNull(colIdx)) {
                                        when (c.getType(colIdx)) {
                                            android.database.Cursor.FIELD_TYPE_INTEGER -> cloneBuilder.withValue(extraCols[colIdx], c.getLong(colIdx))
                                            android.database.Cursor.FIELD_TYPE_FLOAT -> cloneBuilder.withValue(extraCols[colIdx], c.getDouble(colIdx))
                                            android.database.Cursor.FIELD_TYPE_STRING -> cloneBuilder.withValue(extraCols[colIdx], c.getString(colIdx))
                                            android.database.Cursor.FIELD_TYPE_BLOB -> cloneBuilder.withValue(extraCols[colIdx], c.getBlob(colIdx))
                                            android.database.Cursor.FIELD_TYPE_NULL -> Unit
                                            else -> Unit
                                        }
                                    }
                                }
                                migrateOps.add(cloneBuilder.build())
                            }
                        }
                    }

                    for (entry in sortedRawEntries) {
                        if (com.callpilot.phone.helpers.AccountUtils.isDeviceStorage(entry.accountType)) {
                            migrateOps.add(
                                ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, entry.id))
                                    .build()
                            )
                        }
                    }

                    val migResults = contentResolver.applyBatch(ContactsContract.AUTHORITY, migrateOps)
                    var migratedContactId = contactId
                    migResults.firstOrNull()?.uri?.let { newRawUri ->
                        val newRawId = ContentUris.parseId(newRawUri)
                        repeat(10) {
                            contentResolver.query(
                                ContactsContract.RawContacts.CONTENT_URI,
                                arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                                "${ContactsContract.RawContacts._ID} = ?",
                                arrayOf(newRawId.toString()),
                                null
                            )?.use { c ->
                                if (c.moveToFirst() && !c.isNull(0)) {
                                    migratedContactId = c.getLong(0)
                                }
                            }
                            if (migratedContactId > 0L && migratedContactId != contactId) return@repeat
                            Thread.sleep(50)
                        }
                    }

                    com.callpilot.phone.helpers.AccountUtils.requestContactsSync(this, accountName, accountType)
                    if (migratedContactId > 0L) {
                        if (selectedCallerBgUri != null) {
                            saveCallScreenBgToInternalStorage(migratedContactId, selectedCallerBgUri)
                        } else if (removeCallerBg) {
                            saveCallScreenBgToInternalStorage(migratedContactId, null)
                        }
                    }
                    ContactsCache.invalidate()
                    com.callpilot.phone.helpers.RecentsHelper(this).invalidateCache()
                    EventBus.getDefault().post(Events.ContactsUpdated(migratedContactId))
                    EventBus.getDefault().post(Events.RefreshCallLog)

                    runOnUiThread {
                        isSavingContact = false
                        contactId = migratedContactId
                        closeContactEditor(finishIfNew = false)
                        setResult(
                            Activity.RESULT_OK,
                            Intent().apply {
                                if (migratedContactId != -1L) {
                                    data = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, migratedContactId)
                                }
                            }
                        )
                        toast("Contact moved to Google & sync requested")
                        loadContactData()
                    }
                    return@ensureBackgroundThread
                }

                val targetRawId = if (rawContactId != -1L) rawContactId else getRawContactIdForContact(contactId)
                val writableRawIds = sortedRawEntries
                    .filter { com.callpilot.phone.helpers.AccountUtils.rawContactPriority(it.accountType, writableTypes) <= 2 }
                    .map { it.id }
                    .ifEmpty {
                        sortedRawEntries.map { it.id }.ifEmpty { listOfNotNull(targetRawId.takeIf { it != -1L }) }
                    }
                val primaryRawId = writableRawIds.firstOrNull() ?: targetRawId

                // 1. Update/Insert StructuredName ONLY for writable RawContacts (never touch read-only 3rd-party rows)
                var hasAnyNameRow = false
                for (rId in writableRawIds) {
                    val nameDataUri = ContactsContract.Data.CONTENT_URI
                    val nameSelection = "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
                    val nameArgs = arrayOf(rId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)

                    contentResolver.query(nameDataUri, arrayOf(ContactsContract.Data._ID), nameSelection, nameArgs, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            hasAnyNameRow = true
                            val dataId = cursor.getLong(0)
                            val builder = ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId))
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newGivenName)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, newMiddleName)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, newFamilyName)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, listOf(newGivenName, newMiddleName, newFamilyName).filter { it.isNotBlank() }.joinToString(" "))
                            ops.add(builder.build())
                        }
                    }
                }

                if (!hasAnyNameRow && primaryRawId != -1L) {
                    val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, primaryRawId)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newGivenName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, newMiddleName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, newFamilyName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, listOf(newGivenName, newMiddleName, newFamilyName).filter { it.isNotBlank() }.joinToString(" "))
                    ops.add(builder.build())
                }

                fun applySingleFieldEdit(
                    existingDataId: Long,
                    newValue: String?,
                    mimeType: String,
                    valueColumn: String,
                    extraTypeCol: String? = null,
                    extraTypeVal: Int = 0,
                ) {
                    if (primaryRawId == -1L) return
                    val cleanVal = newValue?.trim().orEmpty()
                    if (existingDataId != -1L) {
                        if (cleanVal.isNotEmpty()) {
                            ops.add(
                                ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, existingDataId))
                                    .withValue(valueColumn, cleanVal)
                                    .build()
                            )
                        } else {
                            ops.add(
                                ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, existingDataId))
                                    .build()
                            )
                        }
                    } else if (cleanVal.isNotEmpty()) {
                        val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, primaryRawId)
                            .withValue(ContactsContract.Data.MIMETYPE, mimeType)
                            .withValue(valueColumn, cleanVal)
                        if (extraTypeCol != null) {
                            builder.withValue(extraTypeCol, extraTypeVal)
                        }
                        ops.add(builder.build())
                    }
                }

                applySingleFieldEdit(
                    contactNicknameDataId,
                    nickname,
                    ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Nickname.NAME,
                )
                applySingleFieldEdit(
                    contactEmailDataId,
                    email,
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Email.ADDRESS,
                    ContactsContract.CommonDataKinds.Email.TYPE,
                    ContactsContract.CommonDataKinds.Email.TYPE_HOME,
                )
                applySingleFieldEdit(
                    contactAddressDataId,
                    address,
                    ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME,
                )
                applySingleFieldEdit(
                    contactNotesDataId,
                    notes,
                    ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Note.NOTE,
                )
                applySingleFieldEdit(
                    contactCompanyDataId,
                    company,
                    ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Organization.COMPANY,
                    ContactsContract.CommonDataKinds.Organization.TYPE,
                    ContactsContract.CommonDataKinds.Organization.TYPE_WORK,
                )

                // Sync user-visible Contact Categories (Groups) without disturbing system groups
                val existingUserGroups = ContactCategoryHelper.queryUserGroupIdsForRawIds(contentResolver, writableRawIds)
                val targetGroupIds = LinkedHashSet<Long>()
                val groupAccName = rawContactAccountName.ifBlank { null }
                val groupAccType = rawContactAccountType.ifBlank { null }
                for (catTitle in categories) {
                    val gid = ContactCategoryHelper.findOrCreateGroupId(contentResolver, catTitle, groupAccName, groupAccType)
                    if (gid != null) {
                        targetGroupIds.add(gid)
                    }
                }
                for ((gid, dataRowId) in existingUserGroups) {
                    if (gid !in targetGroupIds) {
                        ops.add(
                            ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataRowId))
                                .build()
                        )
                    }
                }
                if (primaryRawId != -1L) {
                    for (gid in targetGroupIds) {
                        if (!existingUserGroups.containsKey(gid)) {
                            ops.add(
                                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, primaryRawId)
                                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, gid)
                                    .build()
                            )
                        }
                    }
                }

                // 2. Manage Phone Numbers ONLY across writable raw contacts (Update existing, Insert new, Delete removed)
                val existingPhoneRows = ArrayList<PhoneNumberData>()
                val existingPhoneUri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                val existingPhoneProjection = arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.LABEL
                )
                val existingPhoneSelection: String
                val existingPhoneArgs: Array<String>?
                if (writableRawIds.isNotEmpty()) {
                    val placeholders = writableRawIds.joinToString(",") { "?" }
                    existingPhoneSelection = "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders)"
                    existingPhoneArgs = writableRawIds.map { it.toString() }.toTypedArray()
                } else {
                    existingPhoneSelection = "${ContactsContract.Data.CONTACT_ID} = ?"
                    existingPhoneArgs = arrayOf(contactId.toString())
                }
                contentResolver.query(existingPhoneUri, existingPhoneProjection, existingPhoneSelection, existingPhoneArgs, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Data._ID)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                    val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                    while (cursor.moveToNext()) {
                        val dId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                        val num = if (numIdx >= 0) cursor.getString(numIdx) ?: "" else ""
                        val pType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                        val pLabel = if (labelIdx >= 0) cursor.getString(labelIdx) ?: "" else ""

                        if (num.isNotEmpty() && dId != -1L) {
                            existingPhoneRows.add(PhoneNumberData(dId, num, pType, pLabel))
                        }
                    }
                }

                val newNumbersNonEmpty = newPhoneNumbers.filter { it.number.isNotEmpty() }
                val matchedExistingDataIds = HashSet<Long>()

                for (edited in newNumbersNonEmpty) {
                    val editedCanonical = com.callpilot.phone.extensions.getCanonicalPhoneNumber(edited.number)

                    val matchingRow = existingPhoneRows.firstOrNull { existing ->
                        existing.dataId !in matchedExistingDataIds &&
                                (edited.dataId == existing.dataId || (editedCanonical.isNotEmpty() && com.callpilot.phone.extensions.getCanonicalPhoneNumber(existing.number) == editedCanonical))
                    }

                    if (matchingRow != null) {
                        matchedExistingDataIds.add(matchingRow.dataId)
                        if (edited.number != matchingRow.number || edited.type != matchingRow.type || edited.label != matchingRow.label) {
                            val updateOp = ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, matchingRow.dataId))
                                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, edited.number)
                                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, edited.type)
                                .withValue(ContactsContract.CommonDataKinds.Phone.LABEL, if (edited.type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) edited.label else null)
                            ops.add(updateOp.build())
                        }
                    } else if (primaryRawId != -1L) {
                        val insertOp = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValue(ContactsContract.Data.RAW_CONTACT_ID, primaryRawId)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, edited.number)
                            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, edited.type)
                        if (edited.type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM && edited.label.isNotBlank()) {
                            insertOp.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, edited.label)
                        }
                        ops.add(insertOp.build())
                    }
                }

                // Delete any existing writable phone row that was not matched
                for (existing in existingPhoneRows) {
                    if (existing.dataId !in matchedExistingDataIds) {
                        val deleteOp = ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, existing.dataId))
                        ops.add(deleteOp.build())
                    }
                }

                // 3. Update Contact Photo ONLY for writable raw contacts
                if (isPhotoRemoved) {
                    for (rId in writableRawIds) {
                        val photoSelection = "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
                        val photoArgs = arrayOf(rId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                        ops.add(ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI).withSelection(photoSelection, photoArgs).build())
                    }
                } else if (newPhotoUri != null && primaryRawId != -1L) {
                    try {
                        val photoBytes = encodePhotoBytes(newPhotoUri)
                        if (photoBytes != null && photoBytes.isNotEmpty()) {

                        var hasAnyPhotoRow = false
                        for (rId in writableRawIds) {
                            val photoSelection = "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
                            val photoArgs = arrayOf(rId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)

                            contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID), photoSelection, photoArgs, null)?.use { cursor ->
                                while (cursor.moveToNext()) {
                                    hasAnyPhotoRow = true
                                    val photoDataId = cursor.getLong(0)
                                    val photoOp = ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, photoDataId))
                                        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                                    ops.add(photoOp.build())
                                }
                            }
                        }

                        if (!hasAnyPhotoRow) {
                            val photoOp = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValue(ContactsContract.Data.RAW_CONTACT_ID, primaryRawId)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                            ops.add(photoOp.build())
                        }
                        }
                    } catch (e: Exception) {
                        // Ignore photo load errors
                    }
                }

                if (ops.isNotEmpty()) {
                    contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                }

                sortedRawEntries
                    .filter { com.callpilot.phone.helpers.AccountUtils.rawContactPriority(it.accountType, writableTypes) <= 1 }
                    .distinctBy { it.accountName to it.accountType }
                    .forEach { entry ->
                        com.callpilot.phone.helpers.AccountUtils.requestContactsSync(this, entry.accountName, entry.accountType)
                    }

                if (contactId != -1L) {
                    if (selectedCallerBgUri != null) {
                        saveCallScreenBgToInternalStorage(contactId, selectedCallerBgUri)
                    } else if (removeCallerBg) {
                        saveCallScreenBgToInternalStorage(contactId, null)
                    }
                }

                ContactsCache.invalidate()
                com.callpilot.phone.helpers.RecentsHelper(this).invalidateCache()
                EventBus.getDefault().post(Events.ContactsUpdated(contactId))
                EventBus.getDefault().post(Events.RefreshCallLog)

                runOnUiThread {
                    isSavingContact = false
                    closeContactEditor(finishIfNew = false)
                    try {
                        Glide.with(applicationContext).clear(binding.contactImage)
                    } catch (e: Exception) {
                        // Ignore
                    }
                    setResult(
                        Activity.RESULT_OK,
                        Intent().apply {
                            if (contactId != -1L) {
                                data = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                            }
                        }
                    )
                    toast("Contact saved")
                    loadContactData()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isSavingContact = false
                    editorState = editorState?.copy(isSaving = false)
                    binding.progressIndicator.beGone()
                    toast("Failed to save contact: ${e.message}")
                }
            }
        }
    }

    private fun saveNewContact(
        newGivenName: String,
        newMiddleName: String,
        newFamilyName: String,
        newPhoneNumbers: List<PhoneNumberData>,
        newPhotoUri: Uri?,
        accountName: String? = null,
        accountType: String? = null,
        nickname: String? = null,
        email: String? = null,
        address: String? = null,
        notes: String? = null,
        company: String? = null,
        categories: List<String> = emptyList(),
        removeCallerBg: Boolean = false,
    ) {
        binding.progressIndicator.beVisible()
        ensureBackgroundThread {
            try {
                val ops = ArrayList<ContentProviderOperation>()
                val rawContactInsertIndex = ops.size

                val rawContactBuilder = ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                if (!accountType.isNullOrBlank()) {
                    rawContactBuilder.withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                } else {
                    rawContactBuilder.withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null as String?)
                }
                if (!accountName.isNullOrBlank()) {
                    rawContactBuilder.withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                } else {
                    rawContactBuilder.withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null as String?)
                }
                ops.add(rawContactBuilder.build())

                val fullName = listOf(newGivenName, newMiddleName, newFamilyName).filter { it.isNotBlank() }.joinToString(" ")
                if (fullName.isNotBlank()) {
                    val nameBuilder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)

                    if (newGivenName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newGivenName)
                    if (newMiddleName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, newMiddleName)
                    if (newFamilyName.isNotBlank()) nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, newFamilyName)

                    nameBuilder.withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, fullName)
                    ops.add(nameBuilder.build())
                }

                if (!nickname.isNullOrBlank()) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Nickname.NAME, nickname)
                            .build()
                    )
                }

                if (!email.isNullOrBlank()) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                            .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                            .build()
                    )
                }

                if (!address.isNullOrBlank()) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, address)
                            .withValue(ContactsContract.CommonDataKinds.StructuredPostal.TYPE, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME)
                            .build()
                    )
                }

                if (!notes.isNullOrBlank()) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Note.NOTE, notes)
                            .build()
                    )
                }

                if (!company.isNullOrBlank()) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, company.trim())
                            .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
                            .build()
                    )
                }

                for (pData in newPhoneNumbers) {
                    if (pData.number.isNotBlank()) {
                        val phoneBuilder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, pData.number)
                            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, pData.type)

                        if (pData.label.isNotBlank()) {
                            phoneBuilder.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, pData.label)
                        }
                        ops.add(phoneBuilder.build())
                    }
                }

                var myContactsGroupId: Long? = null
                if (accountType == com.callpilot.phone.helpers.AccountUtils.GOOGLE_ACCOUNT_TYPE && !accountName.isNullOrBlank()) {
                    myContactsGroupId = com.callpilot.phone.helpers.AccountUtils.findGoogleMyContactsGroupId(
                        this,
                        accountName,
                        accountType,
                    )
                    if (myContactsGroupId != null) {
                        ops.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, myContactsGroupId)
                                .build()
                        )
                    }
                }

                val addedGroupIds = HashSet<Long>()
                if (myContactsGroupId != null) addedGroupIds.add(myContactsGroupId)
                for (catTitle in categories) {
                    val gid = ContactCategoryHelper.findOrCreateGroupId(contentResolver, catTitle, accountName, accountType)
                    if (gid != null && addedGroupIds.add(gid)) {
                        ops.add(
                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, gid)
                                .build()
                        )
                    }
                }

                if (!isPhotoRemoved && newPhotoUri != null) {
                    try {
                        val photoBytes = encodePhotoBytes(newPhotoUri)
                        if (photoBytes != null && photoBytes.isNotEmpty()) {
                            ops.add(
                                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactInsertIndex)
                                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                                    .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, photoBytes)
                                    .build()
                            )
                        }
                    } catch (e: Exception) {
                        // Ignore photo load errors
                    }
                }

                val results = contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                if (!accountName.isNullOrBlank() && !accountType.isNullOrBlank()) {
                    com.callpilot.phone.helpers.AccountUtils.requestContactsSync(this, accountName, accountType)
                }
                var newId: Long = -1L
                val rawUri = results.firstOrNull()?.uri
                if (rawUri != null) {
                    try {
                        val rId = ContentUris.parseId(rawUri)
                        val rawProjection = arrayOf(ContactsContract.RawContacts.CONTACT_ID)
                        var attempts = 0
                        while (newId <= 0L && attempts < 10) {
                            contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, rawProjection, "${ContactsContract.RawContacts._ID} = ?", arrayOf(rId.toString()), null)?.use { cursor ->
                                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                                    newId = cursor.getLong(0)
                                }
                            }
                            if (newId <= 0L) {
                                Thread.sleep(50)
                                attempts++
                            }
                        }
                    } catch (e: Exception) {
                        // Ignore
                    }
                }

                if (newId <= 0L) {
                    val firstNumber = newPhoneNumbers.firstOrNull { it.number.isNotBlank() }?.number
                    if (!firstNumber.isNullOrEmpty()) {
                        try {
                            val lookupUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(firstNumber))
                            contentResolver.query(lookupUri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { cursor ->
                                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                                    newId = cursor.getLong(0)
                                }
                            }
                        } catch (e: Exception) {
                            // Ignore
                        }
                    }
                }

                if (newId > 0L) {
                    if (selectedCallerBgUri != null) {
                        saveCallScreenBgToInternalStorage(newId, selectedCallerBgUri)
                    } else if (removeCallerBg) {
                        saveCallScreenBgToInternalStorage(newId, null)
                    }
                }

                ContactsCache.invalidate()
                com.callpilot.phone.helpers.RecentsHelper(this).invalidateCache()
                EventBus.getDefault().post(Events.ContactsUpdated(if (newId > 0L) newId else -1L))
                EventBus.getDefault().post(Events.RefreshCallLog)

                runOnUiThread {
                    isSavingContact = false
                    setResult(
                        Activity.RESULT_OK,
                        Intent().apply {
                            if (newId > 0L) {
                                data = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, newId)
                            }
                        }
                    )
                    toast("Contact created")
                    if (newId > 0L) {
                        contactId = newId
                        isNewContact = false
                        closeContactEditor(finishIfNew = false)
                        loadContactData()
                    } else {
                        closeContactEditor(finishIfNew = true)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isSavingContact = false
                    editorState = editorState?.copy(isSaving = false)
                    binding.progressIndicator.beGone()
                    toast("Failed to create contact: ${e.message}")
                }
            }
        }
    }

    private fun getRawContactIdForContact(cId: Long): Long {
        val rawUri = ContactsContract.RawContacts.CONTENT_URI
        val rawProjection = arrayOf(ContactsContract.RawContacts._ID)
        val rawSelection = "${ContactsContract.RawContacts.CONTACT_ID} = ?"
        val rawArgs = arrayOf(cId.toString())
        return contentResolver.query(rawUri, rawProjection, rawSelection, rawArgs, RAW_CONTACTS_ORDER)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        } ?: -1L
    }

    private fun pickCustomRingtone() {
        ensureBackgroundThread {
            val currentRingtone = getContactRingtoneUri()
            runOnUiThread {
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    if (currentRingtone != null) {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(currentRingtone))
                    }
                }
                try {
                    startActivityForResult(intent, REQUEST_CODE_PICK_RINGTONE)
                } catch (_: Exception) {
                    toast("No app found to pick ringtone")
                }
            }
        }
    }

    private fun launchWhatsApp(phoneNumber: String) {
        val number = phoneNumber.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$number"))
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("WhatsApp is not installed")
        }
    }

    private fun launchTelegram(phoneNumber: String) {
        val number = phoneNumber.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$number"))
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Telegram is not installed")
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun launchVideoCall(phoneNumber: String) {
        if (phoneNumber.isBlank()) return
        handlePermission(org.fossify.commons.helpers.PERMISSION_CALL_PHONE) { granted ->
            if (!granted) {
                toast(org.fossify.commons.R.string.no_phone_call_permission)
                return@handlePermission
            }
            try {
                val tm = getSystemService(android.telecom.TelecomManager::class.java)
                val extras = Bundle().apply {
                    putInt(android.telecom.TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
                }
                tm?.placeCall(Uri.fromParts("tel", phoneNumber, null), extras)
            } catch (_: Exception) {
                toast(R.string.no_video_call_app)
            }
        }
    }

    private fun buildShareVCardText(): String {
        val vcard = ezvcard.VCard()
        val display = contactName.ifBlank { phoneNumbersList.firstOrNull()?.number.orEmpty() }
        vcard.formattedName = ezvcard.property.FormattedName(display)
        phoneNumbersList.forEach { phone ->
            if (phone.number.isNotBlank()) {
                vcard.addTelephoneNumber(phone.number)
            }
        }
        return ezvcard.Ezvcard.write(vcard).version(ezvcard.VCardVersion.V3_0).go()
    }

    private fun shareContact() {
        ensureBackgroundThread {
            try {
                val safeFileName = contactName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "contact" }
                val vCardText = buildShareVCardText()

                val vCardDir = File(cacheDir, "vcards").apply { mkdirs() }
                val vCardFile = File(vCardDir, "$safeFileName.vcf")
                vCardFile.writeText(vCardText)

                val shareUri = FileProvider.getUriForFile(this, "$packageName.provider", vCardFile)

                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/x-vcard"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_SUBJECT, contactName)
                    clipData = ClipData.newRawUri("Contact vCard", shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runOnUiThread {
                    startActivity(Intent.createChooser(intent, "Share Contact"))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    toast("Failed to share contact")
                }
            }
        }
    }

    private fun showContactQRCode() {
        ensureBackgroundThread {
            val primaryNumber = phoneNumbersList.firstOrNull()?.number ?: ""
            val vCardText = buildShareVCardText()

            val qrBitmap = generateQRCode(vCardText, 500, 500)
            runOnUiThread {
                if (qrBitmap != null) {
                    displayQRCodeDialog(qrBitmap, primaryNumber)
                } else {
                    toast("Failed to generate contact QR Code")
                }
            }
        }
    }

    private fun generateQRCode(text: String, width: Int, height: Int): Bitmap? {
        return try {
            val bitMatrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, width, height)
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun displayQRCodeDialog(qrBitmap: Bitmap, phoneNumber: String) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_qr_code, null)
        val qrImageView = dialogView.findViewById<ImageView>(R.id.qr_image_view)
        val nameTextView = dialogView.findViewById<org.fossify.commons.views.MyTextView>(R.id.qr_contact_name)
        val phoneTextView = dialogView.findViewById<org.fossify.commons.views.MyTextView>(R.id.qr_contact_phone)
        val closeButton = dialogView.findViewById<androidx.appcompat.widget.AppCompatButton>(R.id.qr_close_button)

        qrImageView.setImageBitmap(qrBitmap)
        nameTextView.text = contactName
        phoneTextView.text = phoneNumber

        val dialogBgColor = getProperBackgroundColor()
        val dialogTextColor = dialogBgColor.getContrastColor()
        val dialogSecondaryTextColor = dialogTextColor.adjustAlpha(0.7f)
        val dialogAccentColor = getNovaAccentColor().adjustForContrast(dialogBgColor)

        dialogView.setBackgroundColor(dialogBgColor)

        val topIconContainer = dialogView.findViewById<android.widget.FrameLayout>(R.id.qr_dialog_top_icon_container)
        val topIcon = dialogView.findViewById<ImageView>(R.id.qr_dialog_top_icon)
        val titleView = dialogView.findViewById<org.fossify.commons.views.MyTextView>(R.id.qr_dialog_title)

        topIconContainer?.backgroundTintList = ColorStateList.valueOf(dialogAccentColor)
        topIcon?.applyColorFilter(dialogAccentColor.getContrastColor())
        titleView?.setTextColor(dialogTextColor)

        nameTextView.setTextColor(dialogTextColor)
        phoneTextView.setTextColor(dialogSecondaryTextColor)

        closeButton.backgroundTintList = ColorStateList.valueOf(dialogAccentColor)
        closeButton.setTextColor(dialogAccentColor.getContrastColor())

        getAlertDialogBuilder().apply {
            setupDialogStuff(dialogView, this) { alertDialog ->
                closeButton.setOnClickListener {
                    alertDialog.dismiss()
                }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == Activity.RESULT_OK) {
            when (requestCode) {
                REQUEST_CODE_PICK_CALL_SCREEN_BG -> {
                    val bgUri = data?.data
                    if (bgUri != null && contactId != -1L) {
                        saveCallScreenBgToInternalStorage(contactId, bgUri)
                        toast("Call screen background updated")
                    }
                    return
                }
                REQUEST_CODE_PICK_CALLER_BG -> {
                    val bgUri = data?.data
                    if (bgUri != null) {
                        selectedCallerBgUri = bgUri
                        editorState = editorState?.copy(
                            callerBgUri = bgUri.toString(),
                            isCallerBgRemoved = false,
                        )
                    }
                    return
                }
                REQUEST_CODE_PICK_CONTACT_PHOTO -> {
                    val photoUri = data?.data
                    if (photoUri != null) {
                        selectedPhotoUri = photoUri
                        isPhotoRemoved = false
                        editorState = editorState?.copy(
                            photoUri = photoUri.toString(),
                            isPhotoRemoved = false,
                        )
                    }
                    return
                }
            }
        }

        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == Activity.RESULT_OK) {
            when (requestCode) {
                REQUEST_CODE_PICK_RINGTONE -> {
                    val ringtoneUri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                    ensureBackgroundThread {
                        try {
                            val values = ContentValues().apply {
                                put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUri?.toString())
                            }
                            val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                            contentResolver.update(contactUri, values, null, null)
                            runOnUiThread {
                                toast("Custom ringtone updated")
                                updateRingtoneSubtitle()
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                toast("Failed to update ringtone")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateCallScreenBgSubtitle() {
        val bgUri = if (contactId != -1L) config.getContactCustomBackground(contactId) else null
        val subtitleText = if (!bgUri.isNullOrEmpty()) {
            getString(R.string.custom_background_set)
        } else {
            getString(R.string.use_default_background)
        }
        binding.callScreenBgSubtitle.text = subtitleText
    }

    private fun showCallScreenBgOptions() {
        if (contactId == -1L) return
        val items = ArrayList<String>()
        items.add(getString(R.string.choose_from_gallery))
        val existingBg = config.getContactCustomBackground(contactId)
        if (!existingBg.isNullOrEmpty()) {
            items.add(getString(R.string.remove_background))
        }

        getAlertDialogBuilder()
            .setTitle(R.string.call_screen_background)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    getString(R.string.choose_from_gallery) -> startPickCallScreenBgIntent()
                    getString(R.string.remove_background) -> removeCallScreenBg()
                }
            }
            .show()
    }

    private fun launchImagePickerIntent(requestCode: Int) {
        hideKeyboard()
        val openDocIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(openDocIntent, requestCode)
        } catch (e: Exception) {
            val getContentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            try {
                startActivityForResult(getContentIntent, requestCode)
            } catch (e2: Exception) {
                toast("No photo picker available")
            }
        }
    }

    private fun startPickCallScreenBgIntent() {
        launchImagePickerIntent(REQUEST_CODE_PICK_CALL_SCREEN_BG)
    }

    private fun startPickCallerBgIntent() {
        launchImagePickerIntent(REQUEST_CODE_PICK_CALLER_BG)
    }

    private fun startPickContactPhotoIntent() {
        launchImagePickerIntent(REQUEST_CODE_PICK_CONTACT_PHOTO)
    }

    private fun removeCallScreenBg() {
        if (contactId != -1L) {
            saveCallScreenBgToInternalStorage(contactId, null)
            toast("Call screen background removed")
        }
    }

    private fun saveCallScreenBgToInternalStorage(contactId: Long, sourceUri: Uri?) {
        ensureBackgroundThread {
            val bgDir = File(filesDir, "call_backgrounds")
            if (!bgDir.exists()) {
                bgDir.mkdirs()
            }
            val bgFile = File(bgDir, "call_bg_$contactId.jpg")

            if (sourceUri == null) {
                if (bgFile.exists()) {
                    bgFile.delete()
                }
                config.setContactCustomBackground(contactId, null)
            } else {
                try {
                    try {
                        contentResolver.takePersistableUriPermission(sourceUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {}

                    contentResolver.openInputStream(sourceUri)?.use { input ->
                        bgFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    val savedUriStr = Uri.fromFile(bgFile).toString()
                    config.setContactCustomBackground(contactId, savedUriStr)
                } catch (e: Exception) {
                    config.setContactCustomBackground(contactId, sourceUri.toString())
                }
            }
            runOnUiThread {
                updateCallScreenBgSubtitle()
            }
        }
    }

    companion object {
        // Load and save must agree on which raw contact is "first" (the one edits are written to).
        private const val RAW_CONTACTS_ORDER = "${ContactsContract.RawContacts._ID} ASC"
        const val EXTRA_CONTACT_ID = "contact_id"
        const val EXTRA_RAW_ID = "raw_id"
        const val EXTRA_LOOKUP_KEY = "lookup_key"
        const val EXTRA_PHONE_NUMBER = "extra_phone_number"
        const val EXTRA_AUTO_EDIT = "extra_auto_edit"
        const val EXTRA_IS_NEW_CONTACT = "extra_is_new_contact"
        const val EXTRA_PREFILL_NAME = "extra_prefill_name"
        const val EXTRA_PREFILL_PHONE = "extra_prefill_phone"
        private const val REQUEST_CODE_PICK_RINGTONE = 1001
        private const val REQUEST_CODE_PICK_CALLER_BG = 1003
        private const val REQUEST_CODE_PICK_CALL_SCREEN_BG = 1006
        private const val REQUEST_CODE_PICK_CONTACT_PHOTO = 1007
    }
}
