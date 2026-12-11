package com.callpilot.phone.helpers

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.Log
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object ContactsCache {
    @Volatile
    private var cachedContacts: List<Contact>? = null
    @Volatile
    private var canonicalIndex: Map<String, Contact> = emptyMap()
    @Volatile
    private var authoritativeDisplayNames: Map<Int, Pair<String, String>> = emptyMap()
    private var cacheLoadTimeMs: Long = 0L
    private val observerRegistered = AtomicBoolean(false)
    private val loadGeneration = AtomicInteger(0)
    private val loadLock = Any()
    private var isLoading = false
    private val pendingCallbacks = mutableListOf<(MutableList<Contact>) -> Unit>()
    private const val OBSERVER_DEBOUNCE_MS = 250L
    private const val TAG = "ContactsCache"

    fun getAuthoritativeDisplayName(contactId: Int, startWithSurname: Boolean = false): String? {
        if (contactId <= 0) return null
        val pair = authoritativeDisplayNames[contactId] ?: return null
        val preferred = if (startWithSurname) pair.second else pair.first
        return preferred.ifBlank { pair.first }.takeIf { it.isNotBlank() }
    }

    fun buildCanonicalIndex(contacts: List<Contact>): Map<String, Contact> {
        val index = HashMap<String, Contact>(contacts.size * 2)
        for (contact in contacts) {
            for (p in contact.phoneNumbers) {
                val cVal = com.callpilot.phone.extensions.getCanonicalPhoneNumber(p.value)
                if (cVal.isNotEmpty() && !index.containsKey(cVal)) {
                    index[cVal] = contact
                }
                if (p.normalizedNumber.isNotBlank()) {
                    val cNorm = com.callpilot.phone.extensions.getCanonicalPhoneNumber(p.normalizedNumber)
                    if (cNorm.isNotEmpty() && !index.containsKey(cNorm)) {
                        index[cNorm] = contact
                    }
                }
            }
        }
        return index
    }

    fun getCachedContacts(): List<Contact> = cachedContacts.orEmpty()

    fun getContactByNumber(number: String): Contact? {
        val list = cachedContacts ?: return null
        val targetCanonical = com.callpilot.phone.extensions.getCanonicalPhoneNumber(number)
        if (targetCanonical.isEmpty()) return null
        val index = canonicalIndex
        index[targetCanonical]?.let { return it }
        return list.firstOrNull { contact ->
            contact.phoneNumbers.any { p ->
                com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(p.value, number) ||
                    (p.normalizedNumber.isNotBlank() && com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(p.normalizedNumber, number))
            }
        }
    }

    fun getContacts(context: Context, forceRefresh: Boolean = false, callback: (MutableList<Contact>) -> Unit) {
        val currentCached = cachedContacts
        if (!forceRefresh && currentCached != null) {
            Log.d(TAG, "[CONTACT_CACHE_HIT] Returning ${currentCached.size} cached contacts")
            callback(currentCached.toMutableList())
            return
        }

        val shouldStartLoad = synchronized(loadLock) {
            pendingCallbacks.add(callback)
            if (isLoading && !forceRefresh) {
                false
            } else {
                isLoading = true
                true
            }
        }
        if (!shouldStartLoad) return

        val generation = loadGeneration.get()
        Log.d(TAG, "[CONTACT_CACHE_MISS] Loading contacts from provider")
        ensureBackgroundThread {
            val start = System.currentTimeMillis()
            val canReadContacts = context.hasPermission(PERMISSION_READ_CONTACTS)
            val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            val displayNamesMap = if (canReadContacts) queryAuthoritativeDisplayNames(context) else emptyMap()
            val rawAccountTypes = if (canReadContacts) queryRawAccountTypes(context) else emptyMap()
            val writableTypes = AccountUtils.getWritableAccountTypes(context)

            try {
                ContactsHelper(context).getContacts(getAll = true, showOnlyContactsWithNumbers = true) { deviceContacts ->
                    val deduplicated = try {
                        val allRaw = ArrayList(deviceContacts)
                        if (SMT_PRIVATE !in context.baseConfig.ignoredContactSources) {
                            val privateContacts = MyContactsContentProvider.getContacts(context, privateCursor)
                            if (privateContacts.isNotEmpty()) {
                                allRaw.addAll(privateContacts)
                            }
                        }
                        mergeAndDeduplicateContacts(allRaw, rawAccountTypes, writableTypes)
                    } finally {
                        try {
                            privateCursor?.close()
                        } catch (_: Exception) {
                        }
                    }

                    if (canReadContacts && loadGeneration.get() == generation) {
                        authoritativeDisplayNames = displayNamesMap
                        canonicalIndex = buildCanonicalIndex(deduplicated)
                        cachedContacts = deduplicated
                    }
                    cacheLoadTimeMs = System.currentTimeMillis() - start
                    Log.d(TAG, "[CONTACT_CACHE_LOADED] Cached ${deduplicated.size} contacts in ${cacheLoadTimeMs}ms")
                    ensureObserverRegistered(context)
                    val callbacksToNotify = synchronized(loadLock) {
                        isLoading = false
                        val copy = ArrayList(pendingCallbacks)
                        pendingCallbacks.clear()
                        copy
                    }
                    callbacksToNotify.forEach { cb ->
                        cb(deduplicated.toMutableList())
                    }
                }
            } catch (e: Exception) {
                try {
                    privateCursor?.close()
                } catch (_: Exception) {
                }
                val callbacksToNotify = synchronized(loadLock) {
                    isLoading = false
                    val copy = ArrayList(pendingCallbacks)
                    pendingCallbacks.clear()
                    copy
                }
                callbacksToNotify.forEach { cb ->
                    cb(mutableListOf())
                }
            }
        }
    }

    private fun queryAuthoritativeDisplayNames(context: Context): Map<Int, Pair<String, String>> {
        val map = HashMap<Int, Pair<String, String>>()
        try {
            val projection = arrayOf(
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ContactsContract.Contacts.DISPLAY_NAME_ALTERNATIVE,
            )
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val priIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                val altIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_ALTERNATIVE)
                while (cursor.moveToNext()) {
                    val id = if (idIdx >= 0) cursor.getInt(idIdx) else -1
                    if (id <= 0) continue
                    val pri = if (priIdx >= 0) cursor.getString(priIdx).orEmpty() else ""
                    val alt = if (altIdx >= 0) cursor.getString(altIdx).orEmpty() else ""
                    if (pri.isNotBlank() || alt.isNotBlank()) {
                        map[id] = pri to alt.ifBlank { pri }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query authoritative display names: ${e.message}")
        }
        return map
    }

    private fun queryRawAccountTypes(context: Context): Map<Int, String> {
        val map = HashMap<Int, String>()
        try {
            val projection = arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.ACCOUNT_TYPE,
            )
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                projection,
                "${ContactsContract.RawContacts.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
                val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    val rawId = if (idIdx >= 0) cursor.getInt(idIdx) else -1
                    if (rawId <= 0) continue
                    val accType = if (typeIdx >= 0) cursor.getString(typeIdx).orEmpty() else ""
                    map[rawId] = accType
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query raw account types: ${e.message}")
        }
        return map
    }

    fun mergeAndDeduplicateContacts(
        rawList: List<Contact>,
        rawAccountTypes: Map<Int, String> = emptyMap(),
        writableAccountTypes: Set<String> = emptySet(),
    ): ArrayList<Contact> {
        val contactMap = LinkedHashMap<String, Contact>()

        for (c in rawList) {
            val key = if (c.contactId > 0) "c_${c.contactId}" else "r_${c.rawId}"
            val existing = contactMap[key]

            if (existing == null) {
                val deduplicatedPhoneNumbers = deduplicatePhoneNumbers(c.phoneNumbers)
                val updated = c.copy(
                    id = c.id,
                    prefix = c.prefix,
                    firstName = c.firstName,
                    middleName = c.middleName,
                    surname = c.surname,
                    suffix = c.suffix,
                    nickname = c.nickname,
                    photoUri = c.photoUri,
                    phoneNumbers = ArrayList(deduplicatedPhoneNumbers),
                    emails = c.emails,
                    addresses = c.addresses,
                    events = c.events,
                    source = c.source,
                    starred = c.starred,
                    contactId = c.contactId,
                    thumbnailUri = c.thumbnailUri,
                    photo = c.photo,
                    notes = c.notes,
                    groups = c.groups,
                    organization = c.organization,
                    websites = c.websites,
                    IMs = c.IMs,
                    mimetype = c.mimetype,
                    ringtone = c.ringtone
                )
                contactMap[key] = updated
            } else {
                contactMap[key] = mergeTwoContacts(existing, c, rawAccountTypes, writableAccountTypes)
            }
        }

        val resultList = ArrayList(contactMap.values)
        resultList.sort()
        return resultList
    }

    private fun priorityForContact(
        c: Contact,
        rawAccountTypes: Map<Int, String>,
        writableAccountTypes: Set<String>,
    ): Int {
        val accountType = rawAccountTypes[c.rawId] ?: c.source.takeIf { it.isNotBlank() }
        return if (accountType != null) {
            AccountUtils.rawContactPriority(accountType, writableAccountTypes)
        } else {
            2
        }
    }

    private fun hasAnyStructuredName(c: Contact): Boolean {
        return c.prefix.isNotBlank() ||
            c.firstName.isNotBlank() ||
            c.middleName.isNotBlank() ||
            c.surname.isNotBlank() ||
            c.suffix.isNotBlank()
    }

    private fun mergeTwoContacts(
        c1: Contact,
        c2: Contact,
        rawAccountTypes: Map<Int, String> = emptyMap(),
        writableAccountTypes: Set<String> = emptySet(),
    ): Contact {
        val p1 = priorityForContact(c1, rawAccountTypes, writableAccountTypes)
        val p2 = priorityForContact(c2, rawAccountTypes, writableAccountTypes)
        val (primary, secondary) = when {
            p1 < p2 -> c1 to c2
            p2 < p1 -> c2 to c1
            hasAnyStructuredName(c1) && !hasAnyStructuredName(c2) -> c1 to c2
            !hasAnyStructuredName(c1) && hasAnyStructuredName(c2) -> c2 to c1
            c2.name.length > c1.name.length && c2.name.isNotBlank() -> c2 to c1
            else -> c1 to c2
        }

        // Keep structured name tuple atomic from primary raw contact (never splice fields across accounts)
        val nameSource = if (hasAnyStructuredName(primary)) primary else secondary
        val mergedPrefix = nameSource.prefix
        var mergedFirstName = nameSource.firstName
        val mergedMiddleName = nameSource.middleName
        val mergedSurname = nameSource.surname
        val mergedSuffix = nameSource.suffix

        if (!hasAnyStructuredName(nameSource)) {
            val fallbackName = primary.name.ifBlank { secondary.name }
            if (fallbackName.isNotBlank()) {
                mergedFirstName = fallbackName
            }
        }

        val mergedPhotoUri = primary.photoUri.ifBlank { secondary.photoUri }
        val mergedThumbnailUri = primary.thumbnailUri.ifBlank { secondary.thumbnailUri }
        val mergedPhoto = primary.photo ?: secondary.photo

        val mergedStarred = if (primary.starred > 0 || secondary.starred > 0) 1 else 0
        val mergedRingtone = (primary.ringtone ?: "").ifBlank { secondary.ringtone ?: "" }

        val combinedPhoneNumbers = ArrayList<PhoneNumber>()
        combinedPhoneNumbers.addAll(primary.phoneNumbers)
        combinedPhoneNumbers.addAll(secondary.phoneNumbers)
        val mergedPhoneNumbers = deduplicatePhoneNumbers(combinedPhoneNumbers)

        val combinedEmails = ArrayList(primary.emails)
        for (email in secondary.emails) {
            if (combinedEmails.none { it.value.equals(email.value, ignoreCase = true) }) {
                combinedEmails.add(email)
            }
        }

        val combinedAddresses = ArrayList(primary.addresses)
        for (addr in secondary.addresses) {
            if (combinedAddresses.none { it.value.equals(addr.value, ignoreCase = true) }) {
                combinedAddresses.add(addr)
            }
        }

        val combinedEvents = ArrayList(primary.events)
        for (evt in secondary.events) {
            if (combinedEvents.none { it.value == evt.value && it.type == evt.type }) {
                combinedEvents.add(evt)
            }
        }

        val combinedGroups = ArrayList(primary.groups)
        for (grp in secondary.groups) {
            if (combinedGroups.none { it.id == grp.id }) {
                combinedGroups.add(grp)
            }
        }

        val combinedIMs = ArrayList(primary.IMs)
        for (im in secondary.IMs) {
            if (combinedIMs.none { it.value == im.value }) {
                combinedIMs.add(im)
            }
        }

        val combinedWebsites = ArrayList(primary.websites)
        for (web in secondary.websites) {
            if (combinedWebsites.none { it.equals(web, ignoreCase = true) }) {
                combinedWebsites.add(web)
            }
        }

        val mergedOrganization = if (primary.organization.company.isNotBlank() || primary.organization.jobPosition.isNotBlank()) {
            primary.organization
        } else {
            secondary.organization
        }
        val mergedNotes = primary.notes.ifBlank { secondary.notes }

        return primary.copy(
            id = primary.id,
            prefix = mergedPrefix,
            firstName = mergedFirstName,
            middleName = mergedMiddleName,
            surname = mergedSurname,
            suffix = mergedSuffix,
            nickname = primary.nickname.ifBlank { secondary.nickname },
            photoUri = mergedPhotoUri,
            phoneNumbers = ArrayList(mergedPhoneNumbers),
            emails = combinedEmails,
            addresses = combinedAddresses,
            events = combinedEvents,
            source = primary.source.ifBlank { secondary.source },
            starred = mergedStarred,
            contactId = if (primary.contactId > 0) primary.contactId else secondary.contactId,
            thumbnailUri = mergedThumbnailUri,
            photo = mergedPhoto,
            notes = mergedNotes,
            groups = combinedGroups,
            organization = mergedOrganization,
            websites = combinedWebsites,
            IMs = combinedIMs,
            mimetype = primary.mimetype.ifBlank { secondary.mimetype },
            ringtone = mergedRingtone
        )
    }

    private fun deduplicatePhoneNumbers(numbers: List<PhoneNumber>): List<PhoneNumber> {
        val result = ArrayList<PhoneNumber>()
        for (p in numbers) {
            val rawNum = p.value.trim()
            if (rawNum.isEmpty()) continue

            val canonical = com.callpilot.phone.extensions.getCanonicalPhoneNumber(rawNum)
            val existingIndex = result.indexOfFirst { existing ->
                val existingRaw = existing.value.trim()
                val existingCanonical = com.callpilot.phone.extensions.getCanonicalPhoneNumber(existingRaw)
                if (canonical.isNotEmpty() && existingCanonical.isNotEmpty()) {
                    canonical == existingCanonical
                } else {
                    existingRaw == rawNum
                }
            }

            if (existingIndex == -1) {
                result.add(p)
            } else {
                if (p.value.contains("+") && !result[existingIndex].value.contains("+")) {
                    result[existingIndex] = p
                }
            }
        }
        return result
    }

    fun invalidate() {
        Log.d(TAG, "[CONTACT_CACHE_INVALIDATED]")
        loadGeneration.incrementAndGet()
        cachedContacts = null
        canonicalIndex = emptyMap()
        authoritativeDisplayNames = emptyMap()
        cacheLoadTimeMs = 0L
    }

    fun isCached(): Boolean = cachedContacts != null

    private fun ensureObserverRegistered(context: Context) {
        if (!observerRegistered.compareAndSet(false, true)) return
        try {
            val resolver = context.applicationContext.contentResolver
            val handler = Handler(Looper.getMainLooper())
            val notifyChangeRunnable = Runnable {
                invalidate()
                org.greenrobot.eventbus.EventBus.getDefault().post(com.callpilot.phone.models.Events.ContactsUpdated())
            }
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
                    handler.removeCallbacks(notifyChangeRunnable)
                    handler.postDelayed(notifyChangeRunnable, OBSERVER_DEBOUNCE_MS)
                }
            }

            resolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
            Log.d(TAG, "[CONTACTS_OBSERVER_REGISTERED]")
        } catch (e: Exception) {
            observerRegistered.set(false)
            Log.w(TAG, "[CONTACTS_OBSERVER_FAILED] Could not register observer: ${e.message}")
        }
    }
}
