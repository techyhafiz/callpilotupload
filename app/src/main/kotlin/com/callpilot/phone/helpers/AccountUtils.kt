package com.callpilot.phone.helpers

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import com.callpilot.phone.extensions.config

object AccountUtils {

    const val GOOGLE_ACCOUNT_TYPE = "com.google"

    data class ContactAccount(
        val name: String,
        val type: String,
        val label: String
    )

    private val READ_ONLY_THIRD_PARTY_PREFIXES = listOf(
        "com.whatsapp",
        "org.telegram",
        "com.viber",
        "com.truecaller",
        "org.thoughtcrime.securesms",
        "com.facebook",
        "com.snapchat",
        "com.skype",
        "com.google.android.apps.tachyon",
        "com.google.android.apps.meetings",
        "com.imo",
        "jp.naver.line"
    )

    fun isReadOnlyThirdPartyAccountType(accountType: String): Boolean {
        val lower = accountType.lowercase()
        return READ_ONLY_THIRD_PARTY_PREFIXES.any { lower.startsWith(it) || lower.contains(it) }
    }

    fun getWritableAccountTypes(context: Context): Set<String> {
        return try {
            ContentResolver.getSyncAdapterTypes()
                .filter { it.authority == ContactsContract.AUTHORITY && it.supportsUploading() }
                .map { it.accountType }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    /**
     * Preference ranking for resolving raw contacts & structured names of an aggregated contact.
     * Lower values win: Google > writable cloud/sync > Device local > SIM > read-only 3rd-party.
     */
    fun rawContactPriority(accountType: String?, writableTypes: Set<String> = emptySet()): Int {
        val type = accountType?.trim().orEmpty()
        return when {
            type == GOOGLE_ACCOUNT_TYPE -> 0
            type.isNotEmpty() &&
                !isDeviceStorage(type) &&
                !type.contains("sim", ignoreCase = true) &&
                !isReadOnlyThirdPartyAccountType(type) &&
                (type in writableTypes || writableTypes.isEmpty()) -> 1
            isDeviceStorage(type) -> 2
            type.contains("sim", ignoreCase = true) -> 3
            else -> 4
        }
    }

    fun getAvailableAccounts(context: Context): List<ContactAccount> {
        val discovered = LinkedHashMap<Pair<String, String>, ContactAccount>()
        val writableTypes = getWritableAccountTypes(context)

        fun maybeAddAccount(rawName: String?, rawType: String?) {
            val name = rawName?.trim().orEmpty()
            val type = rawType?.trim().orEmpty()
            if (name.isEmpty() || type.isEmpty()) return
            if (isDeviceStorage(type)) return
            val isSelectable = type == GOOGLE_ACCOUNT_TYPE ||
                (type in writableTypes && !isReadOnlyThirdPartyAccountType(type)) ||
                type.contains("sim", ignoreCase = true)
            if (isSelectable) {
                discovered.putIfAbsent(name to type, ContactAccount(name, type, getFriendlyAccountLabel(name, type)))
            }
        }

        // Source 1: AccountManager
        try {
            AccountManager.get(context).accounts.forEach { maybeAddAccount(it.name, it.type) }
        } catch (_: Exception) {
        }

        // Source 2: ContactsContract.Settings
        try {
            context.contentResolver.query(
                ContactsContract.Settings.CONTENT_URI,
                arrayOf(ContactsContract.Settings.ACCOUNT_NAME, ContactsContract.Settings.ACCOUNT_TYPE),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.Settings.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndex(ContactsContract.Settings.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    maybeAddAccount(
                        if (nameIdx >= 0) cursor.getString(nameIdx) else null,
                        if (typeIdx >= 0) cursor.getString(typeIdx) else null
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Source 3: ContactsContract.RawContacts (non-deleted)
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE),
                "${ContactsContract.RawContacts.DELETED} = 0",
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    maybeAddAccount(
                        if (nameIdx >= 0) cursor.getString(nameIdx) else null,
                        if (typeIdx >= 0) cursor.getString(typeIdx) else null
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Source 4: ContactsContract.Groups (non-deleted)
        try {
            context.contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(ContactsContract.Groups.ACCOUNT_NAME, ContactsContract.Groups.ACCOUNT_TYPE),
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    maybeAddAccount(
                        if (nameIdx >= 0) cursor.getString(nameIdx) else null,
                        if (typeIdx >= 0) cursor.getString(typeIdx) else null
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Source 5: Android 16+ system cloud default account
        getSystemCloudDefaultAccount(context)?.let { cloud ->
            maybeAddAccount(cloud.name, cloud.type)
        }

        // Source 6: User-remembered Google accounts picked via system account chooser
        try {
            context.config.rememberedGoogleAccounts.forEach { email ->
                maybeAddAccount(email, GOOGLE_ACCOUNT_TYPE)
            }
        } catch (_: Exception) {
        }

        val sortedExtras = discovered.values.sortedWith(
            compareBy<ContactAccount>(
                { rawContactPriority(it.type, writableTypes) },
                { it.label.lowercase() }
            )
        )
        return buildList {
            add(ContactAccount("", "", "Device storage (Local)"))
            addAll(sortedExtras)
        }
    }

    fun getPreferredCloudAccount(context: Context, accounts: List<ContactAccount>): ContactAccount? {
        val sysCloud = getSystemCloudDefaultAccount(context)
        if (sysCloud != null) {
            accounts.firstOrNull { it.name == sysCloud.name && it.type == sysCloud.type }?.let { return it }
        }
        return accounts.firstOrNull { it.type == GOOGLE_ACCOUNT_TYPE }
    }

    fun rememberGoogleAccount(context: Context, email: String) {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) return
        val updated = context.config.rememberedGoogleAccounts.toMutableSet().apply { add(trimmed) }
        context.config.rememberedGoogleAccounts = updated
    }

    fun findGoogleMyContactsGroupId(context: Context, accountName: String, accountType: String): Long? {
        if (accountName.isBlank() || accountType != GOOGLE_ACCOUNT_TYPE) return null
        return try {
            context.contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(
                    ContactsContract.Groups._ID,
                    ContactsContract.Groups.SYSTEM_ID,
                    ContactsContract.Groups.AUTO_ADD
                ),
                "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND ${ContactsContract.Groups.DELETED} = 0 AND (${ContactsContract.Groups.SYSTEM_ID} = ? OR ${ContactsContract.Groups.AUTO_ADD} = 1)",
                arrayOf(accountName, accountType, "Contacts"),
                "${ContactsContract.Groups.SYSTEM_ID} DESC, ${ContactsContract.Groups._ID} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isContactsSyncEnabled(accountName: String, accountType: String): Boolean {
        if (accountName.isBlank() || accountType.isBlank()) return false
        return try {
            val account = Account(accountName, accountType)
            ContentResolver.getMasterSyncAutomatically() &&
                ContentResolver.getSyncAutomatically(account, ContactsContract.AUTHORITY)
        } catch (_: Exception) {
            false
        }
    }

    fun requestContactsSync(context: Context, accountName: String, accountType: String): Boolean {
        if (accountName.isBlank() || accountType.isBlank()) return false
        return try {
            val account = Account(accountName, accountType)
            if (ContentResolver.getIsSyncable(account, ContactsContract.AUTHORITY) <= 0) {
                ContentResolver.setIsSyncable(account, ContactsContract.AUTHORITY, 1)
            }
            val extras = Bundle().apply {
                putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
            }
            ContentResolver.requestSync(account, ContactsContract.AUTHORITY, extras)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Android 16+ has a system "default account for new contacts". While it is a cloud account, the
     * provider rejects saving to device storage or SIM for apps targeting SDK 36 ("Cannot add contacts
     * to local or SIM accounts when default account is set to cloud"). Returns that cloud account, or
     * null when saving locally is allowed.
     */
    fun getSystemCloudDefaultAccount(context: Context): Account? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
        return try {
            val state = ContactsContract.RawContacts.DefaultAccount.getDefaultAccountForNewContacts(context.contentResolver)
            if (state.state == ContactsContract.RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_CLOUD) {
                state.account
            } else {
                null
            }
        } catch (e: Throwable) {
            null
        }
    }

    /** True for the accounts the system cloud default blocks: device storage and SIM. */
    fun isLocalOrSim(account: ContactAccount): Boolean =
        isDeviceStorage(account.type) || account.type.contains("sim", ignoreCase = true)

    /**
     * Account a new contact starts on. A choice the user made in Settings always wins, so people who
     * picked device storage keep it. Otherwise follow the system cloud default when there is one, so
     * users who never touched the setting are not sent to a blocked account.
     */
    fun indexForNewContact(
        accounts: List<ContactAccount>,
        savedName: String,
        savedType: String,
        hasSavedChoice: Boolean,
        cloudDefaultName: String?,
        cloudDefaultType: String?
    ): Int {
        if (!hasSavedChoice && cloudDefaultName != null) {
            val cloudIndex = accounts.indexOfFirst { it.name == cloudDefaultName && it.type == cloudDefaultType }
            if (cloudIndex >= 0) return cloudIndex
        }
        return indexOfAccount(accounts, savedName, savedType)
    }

    private val DEVICE_STORAGE_ACCOUNT_TYPES = setOf(
        "vnd.sec.contact.phone",
        "com.android.localphone",
        "com.google.android.contacts.local",
        "com.motorola.android.buacontactadapter",
        "com.oneplus.account",
        "com.miui.cloudservice.local"
    )

    /** True for raw contacts stored on the phone, whether the account is null or an OEM phone-local type. */
    fun isDeviceStorage(accountType: String): Boolean =
        accountType.isEmpty() || accountType in DEVICE_STORAGE_ACCOUNT_TYPES

    /** Index of the matching account, or 0 (device storage) if it is no longer on the device. */
    fun indexOfAccount(accounts: List<ContactAccount>, name: String, type: String): Int {
        val index = accounts.indexOfFirst { it.name == name && it.type == type }
        return if (index >= 0) index else 0
    }

    /** Appends the given account if it is missing, so a contact's real account can always be shown. */
    fun withAccount(accounts: List<ContactAccount>, name: String, type: String): List<ContactAccount> {
        if (accounts.any { it.name == name && it.type == type }) return accounts
        return accounts + ContactAccount(name, type, getFriendlyAccountLabel(name, type))
    }

    fun getFriendlyAccountLabel(accountName: String?, accountType: String?): String {
        if (accountName.isNullOrEmpty() || accountType.isNullOrEmpty()) {
            return "Device storage (Local)"
        }
        return when {
            accountType == "com.google" -> "Google ($accountName)"
            accountType.contains("sim", ignoreCase = true) -> "SIM Card ($accountName)"
            else -> "$accountName ($accountType)"
        }
    }
}
