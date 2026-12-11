package com.callpilot.phone.helpers

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract

object ContactCategoryHelper {
    val DEFAULT_CATEGORIES = listOf("Family", "Relatives", "College", "Faculties", "Friends", "Work")

    private val INTERNAL_TITLES = setOf("My Contacts", "Starred in Android", "ICE")
    private val INTERNAL_SYSTEM_IDS = setOf("Contacts", "Starred in Android")

    fun isSystemInternalGroup(
        title: String?,
        systemId: String?,
        autoAdd: Int,
        favorites: Int,
    ): Boolean {
        val trimmed = title?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (autoAdd == 1 || favorites == 1) return true
        val sys = systemId?.trim().orEmpty()
        if (sys.isNotEmpty() && INTERNAL_SYSTEM_IDS.any { it.equals(sys, ignoreCase = true) }) return true
        return INTERNAL_TITLES.any { it.equals(trimmed, ignoreCase = true) }
    }

    fun mergeCategoryOptions(
        existingAccountGroupTitles: List<String>,
        customSavedCategories: Set<String>,
        selectedCategories: List<String> = emptyList(),
    ): List<String> {
        val seenLower = HashSet<String>()
        val result = ArrayList<String>()

        fun addIfUnique(raw: String) {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return
            val key = cleaned.lowercase()
            if (seenLower.add(key)) {
                result.add(cleaned)
            }
        }

        DEFAULT_CATEGORIES.forEach(::addIfUnique)
        existingAccountGroupTitles.sortedBy { it.lowercase() }.forEach(::addIfUnique)
        customSavedCategories.sortedBy { it.lowercase() }.forEach(::addIfUnique)
        selectedCategories.forEach(::addIfUnique)
        return result
    }

    fun loadAvailableAndSelectedCategories(
        context: Context,
        contactId: Long,
        accountName: String?,
        accountType: String?,
        customSaved: Set<String>,
    ): Pair<List<String>, List<String>> {
        val resolver = context.contentResolver
        val groupTitlesById = HashMap<Long, String>()
        val accountGroupTitles = ArrayList<String>()

        try {
            val projection = arrayOf(
                ContactsContract.Groups._ID,
                ContactsContract.Groups.TITLE,
                ContactsContract.Groups.SYSTEM_ID,
                ContactsContract.Groups.AUTO_ADD,
                ContactsContract.Groups.FAVORITES,
                ContactsContract.Groups.ACCOUNT_NAME,
                ContactsContract.Groups.ACCOUNT_TYPE,
            )
            resolver.query(
                ContactsContract.Groups.CONTENT_URI,
                projection,
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Groups._ID)
                val titleIdx = cursor.getColumnIndex(ContactsContract.Groups.TITLE)
                val sysIdx = cursor.getColumnIndex(ContactsContract.Groups.SYSTEM_ID)
                val autoIdx = cursor.getColumnIndex(ContactsContract.Groups.AUTO_ADD)
                val favIdx = cursor.getColumnIndex(ContactsContract.Groups.FAVORITES)
                val accNameIdx = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_NAME)
                val accTypeIdx = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_TYPE)

                while (cursor.moveToNext()) {
                    val gid = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx)?.trim().orEmpty() else ""
                    val sysId = if (sysIdx >= 0) cursor.getString(sysIdx) else null
                    val autoAdd = if (autoIdx >= 0) cursor.getInt(autoIdx) else 0
                    val favorites = if (favIdx >= 0) cursor.getInt(favIdx) else 0
                    if (gid <= 0L || isSystemInternalGroup(title, sysId, autoAdd, favorites)) continue

                    groupTitlesById[gid] = title

                    val gAccName = if (accNameIdx >= 0) cursor.getString(accNameIdx).orEmpty() else ""
                    val gAccType = if (accTypeIdx >= 0) cursor.getString(accTypeIdx).orEmpty() else ""
                    val matchesAccount = when {
                        !accountName.isNullOrBlank() && !accountType.isNullOrBlank() ->
                            gAccName == accountName && gAccType == accountType
                        else -> gAccName.isBlank() && gAccType.isBlank()
                    }
                    if (matchesAccount) {
                        accountGroupTitles.add(title)
                    }
                }
            }
        } catch (_: Exception) {
        }

        val selectedTitles = ArrayList<String>()
        val selectedLower = HashSet<String>()
        if (contactId != -1L && groupTitlesById.isNotEmpty()) {
            try {
                resolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID),
                    "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(contactId.toString(), ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE),
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val gid = cursor.getLong(0)
                        val title = groupTitlesById[gid] ?: continue
                        if (selectedLower.add(title.lowercase())) {
                            selectedTitles.add(title)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val merged = mergeCategoryOptions(accountGroupTitles, customSaved, selectedTitles)
        return merged to selectedTitles
    }

    fun findOrCreateGroupId(
        contentResolver: ContentResolver,
        title: String,
        accountName: String?,
        accountType: String?,
    ): Long? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null

        try {
            val (selection, args) = if (!accountName.isNullOrBlank() && !accountType.isNullOrBlank()) {
                "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND ${ContactsContract.Groups.DELETED} = 0" to
                    arrayOf(accountName, accountType)
            } else {
                "(${ContactsContract.Groups.ACCOUNT_NAME} IS NULL OR ${ContactsContract.Groups.ACCOUNT_NAME} = '') AND (${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL OR ${ContactsContract.Groups.ACCOUNT_TYPE} = '') AND ${ContactsContract.Groups.DELETED} = 0" to
                    null
            }

            contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(
                    ContactsContract.Groups._ID,
                    ContactsContract.Groups.TITLE,
                    ContactsContract.Groups.SYSTEM_ID,
                    ContactsContract.Groups.AUTO_ADD,
                    ContactsContract.Groups.FAVORITES,
                ),
                selection,
                args,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val gid = cursor.getLong(0)
                    val gTitle = cursor.getString(1)?.trim().orEmpty()
                    val sysId = cursor.getString(2)
                    val autoAdd = cursor.getInt(3)
                    val fav = cursor.getInt(4)
                    if (!isSystemInternalGroup(gTitle, sysId, autoAdd, fav) &&
                        gTitle.equals(cleanTitle, ignoreCase = true)
                    ) {
                        return gid
                    }
                }
            }

            val values = ContentValues().apply {
                put(ContactsContract.Groups.TITLE, cleanTitle)
                put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                if (!accountName.isNullOrBlank() && !accountType.isNullOrBlank()) {
                    put(ContactsContract.Groups.ACCOUNT_NAME, accountName)
                    put(ContactsContract.Groups.ACCOUNT_TYPE, accountType)
                }
            }
            val insertedUri = contentResolver.insert(ContactsContract.Groups.CONTENT_URI, values)
            return insertedUri?.let { ContentUris.parseId(it) }?.takeIf { it > 0L }
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * Returns a map of user-visible (non-system-internal) groupId -> Data._ID
     * currently assigned to [rawContactIds]. System groups such as "My Contacts" are excluded.
     */
    fun queryUserGroupIdsForRawIds(
        contentResolver: ContentResolver,
        rawContactIds: List<Long>,
    ): Map<Long, Long> {
        if (rawContactIds.isEmpty()) return emptyMap()
        val nonSystemGroupIds = HashSet<Long>()
        try {
            contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(
                    ContactsContract.Groups._ID,
                    ContactsContract.Groups.TITLE,
                    ContactsContract.Groups.SYSTEM_ID,
                    ContactsContract.Groups.AUTO_ADD,
                    ContactsContract.Groups.FAVORITES,
                ),
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val gid = cursor.getLong(0)
                    val title = cursor.getString(1)
                    val sysId = cursor.getString(2)
                    val autoAdd = cursor.getInt(3)
                    val fav = cursor.getInt(4)
                    if (gid > 0L && !isSystemInternalGroup(title, sysId, autoAdd, fav)) {
                        nonSystemGroupIds.add(gid)
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (nonSystemGroupIds.isEmpty()) return emptyMap()

        val result = LinkedHashMap<Long, Long>()
        try {
            val placeholders = rawContactIds.joinToString(",") { "?" }
            val selection = "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders) AND ${ContactsContract.Data.MIMETYPE} = ?"
            val args = (rawContactIds.map { it.toString() } + ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE).toTypedArray()
            contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID,
                ),
                selection,
                args,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val dataId = cursor.getLong(0)
                    val gid = cursor.getLong(1)
                    if (gid in nonSystemGroupIds && !result.containsKey(gid)) {
                        result[gid] = dataId
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    /**
     * Assigns all given Android [contactIds] into the Android Contacts group named [groupTitle],
     * creating the group if needed. Safely returns 0 if permissions or ContactsProvider are missing.
     */
    fun assignContactsToGroup(
        context: Context,
        contactIds: List<Long>,
        groupTitle: String,
    ): Int {
        val cleanTitle = groupTitle.trim()
        if (cleanTitle.isEmpty() || contactIds.isEmpty()) return 0
        val hasRead = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hasWrite = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasRead || !hasWrite) return 0

        var addedCount = 0
        val resolver = context.contentResolver
        for (contactId in contactIds.distinct()) {
            if (contactId <= 0L) continue
            runCatching {
                val rawInfos = ArrayList<Triple<Long, String?, String?>>()
                resolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(
                        ContactsContract.RawContacts._ID,
                        ContactsContract.RawContacts.ACCOUNT_NAME,
                        ContactsContract.RawContacts.ACCOUNT_TYPE,
                    ),
                    "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(contactId.toString()),
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        rawInfos.add(Triple(c.getLong(0), c.getString(1), c.getString(2)))
                    }
                }
                if (rawInfos.isEmpty()) return@runCatching
                val rawIds = rawInfos.map { it.first }
                val existingGroups = queryUserGroupIdsForRawIds(resolver, rawIds)
                val firstInfo = rawInfos.first()
                val targetGroupId = findOrCreateGroupId(resolver, cleanTitle, firstInfo.second, firstInfo.third)
                    ?: return@runCatching
                if (!existingGroups.containsKey(targetGroupId)) {
                    val values = ContentValues().apply {
                        put(ContactsContract.Data.RAW_CONTACT_ID, firstInfo.first)
                        put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                        put(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, targetGroupId)
                    }
                    if (resolver.insert(ContactsContract.Data.CONTENT_URI, values) != null) {
                        addedCount++
                    }
                }
            }
        }
        if (addedCount > 0) {
            runCatching { ContactsCache.invalidate() }
        }
        return addedCount
    }

    /**
     * Removes all given Android [contactIds] from any Android Contacts group matching [groupTitle].
     * Safely returns the number of deleted membership rows (0 if permissions or rows are missing).
     */
    fun removeContactsFromGroup(
        context: Context,
        contactIds: List<Long>,
        groupTitle: String,
    ): Int {
        val cleanTitle = groupTitle.trim()
        if (cleanTitle.isEmpty() || contactIds.isEmpty()) return 0
        val hasRead = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hasWrite = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasRead || !hasWrite) return 0

        var removedCount = 0
        val resolver = context.contentResolver
        runCatching {
            val matchingGroupIds = HashSet<Long>()
            resolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(
                    ContactsContract.Groups._ID,
                    ContactsContract.Groups.TITLE,
                    ContactsContract.Groups.SYSTEM_ID,
                    ContactsContract.Groups.AUTO_ADD,
                    ContactsContract.Groups.FAVORITES,
                ),
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val gid = cursor.getLong(0)
                    val gTitle = cursor.getString(1)?.trim().orEmpty()
                    val sysId = cursor.getString(2)
                    val autoAdd = cursor.getInt(3)
                    val fav = cursor.getInt(4)
                    if (gid > 0L &&
                        !isSystemInternalGroup(gTitle, sysId, autoAdd, fav) &&
                        gTitle.equals(cleanTitle, ignoreCase = true)
                    ) {
                        matchingGroupIds.add(gid)
                    }
                }
            }
            if (matchingGroupIds.isEmpty()) return 0

            val rawIds = ArrayList<Long>()
            val cPlaceholders = contactIds.distinct().filter { it > 0L }.also { if (it.isEmpty()) return 0 }
                .joinToString(",") { "?" }
            val cArgs = contactIds.distinct().filter { it > 0L }.map { it.toString() }.toTypedArray()
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} IN ($cPlaceholders) AND ${ContactsContract.RawContacts.DELETED} = 0",
                cArgs,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val rid = cursor.getLong(0)
                    if (rid > 0L) rawIds.add(rid)
                }
            }
            if (rawIds.isEmpty()) return 0

            val rPlaceholders = rawIds.joinToString(",") { "?" }
            val gPlaceholders = matchingGroupIds.joinToString(",") { "?" }
            val deleteWhere =
                "${ContactsContract.Data.RAW_CONTACT_ID} IN ($rPlaceholders) AND " +
                    "${ContactsContract.Data.MIMETYPE} = ? AND " +
                    "${ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID} IN ($gPlaceholders)"
            val deleteArgs = (
                rawIds.map { it.toString() } +
                    ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE +
                    matchingGroupIds.map { it.toString() }
                ).toTypedArray()
            removedCount = resolver.delete(ContactsContract.Data.CONTENT_URI, deleteWhere, deleteArgs)
        }
        if (removedCount > 0) {
            runCatching { ContactsCache.invalidate() }
        }
        return removedCount
    }

    /**
     * Resolves Android Contact category/group titles assigned to [phoneNumber].
     */
    fun queryGroupTitlesForPhoneNumber(
        context: Context,
        phoneNumber: String,
    ): List<String> {
        val trimmed = phoneNumber.trim()
        if (trimmed.isEmpty()) return emptyList()
        val hasRead = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasRead) return emptyList()

        return runCatching {
            val lookupUri = android.net.Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(trimmed),
            )
            var contactId = -1L
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.CONTACT_ID),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    contactId = c.getLong(0)
                }
            }
            if (contactId <= 0L) return@runCatching emptyList()
            loadAvailableAndSelectedCategories(context, contactId, null, null, emptySet()).second
        }.getOrDefault(emptyList())
    }
}
