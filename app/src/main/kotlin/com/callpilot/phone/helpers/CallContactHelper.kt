package com.callpilot.phone.helpers

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.ensureBackgroundThread
import com.callpilot.phone.R
import com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.extensions.isConference
import com.callpilot.phone.models.CallContact

private data class FastContactLookup(
    val contact: CallContact,
    val fromSavedContacts: Boolean,
)

fun getFastCallContact(context: Context, call: Call?): CallContact {
    return getFastCallContactInternal(context, call).contact
}

private fun getFastCallContactInternal(context: Context, call: Call?): FastContactLookup {
    if (call == null) return FastContactLookup(CallContact("", "", "", ""), fromSavedContacts = true)
    if (call.isConference()) {
        return FastContactLookup(CallContact(context.getString(R.string.conference), "", "", ""), fromSavedContacts = true)
    }

    val handle = try {
        call.details?.handle?.toString()
    } catch (_: Exception) {
        null
    }
    val cnapName = try {
        call.details?.callerDisplayName?.trim().orEmpty()
    } catch (_: Exception) {
        ""
    }

    if (handle == null) {
        val c = if (cnapName.isNotEmpty()) CallContact(cnapName, "", "", "") else CallContact("", "", "", "")
        return FastContactLookup(c, fromSavedContacts = false)
    }

    val uri = runCatching { Uri.decode(handle) }.getOrDefault(handle)
    if (uri.startsWith("tel:", ignoreCase = true) || uri.startsWith("sip:", ignoreCase = true)) {
        val rawNumber = uri.substringAfter(':')
        val formattedNumber = if (uri.startsWith("tel:", ignoreCase = true) && context.config.formatPhoneNumbers) {
            rawNumber.formatPhoneNumber()
        } else {
            rawNumber
        }

        // Fast in-memory cache lookup
        val cached = ContactsCache.getContactByNumber(rawNumber)
        if (cached != null) {
            val name = cached.getNameToDisplay(context)
            val photoUri = cached.photoUri
            var numberLabel = ""
            if (cached.phoneNumbers.size > 1) {
                val specificPhoneNumber = cached.phoneNumbers.firstOrNull {
                    it.value == rawNumber || arePhoneNumbersCanonicalEqual(it.value, rawNumber)
                }
                if (specificPhoneNumber != null) {
                    numberLabel = context.getPhoneNumberTypeText(specificPhoneNumber.type, specificPhoneNumber.label)
                }
            }
            return FastContactLookup(
                CallContact(name = name, photoUri = photoUri, number = formattedNumber, numberLabel = numberLabel),
                fromSavedContacts = true,
            )
        }

        return FastContactLookup(
            CallContact(
                name = cnapName.ifBlank { formattedNumber },
                photoUri = "",
                number = formattedNumber,
                numberLabel = "",
            ),
            fromSavedContacts = false,
        )
    }

    val c = if (cnapName.isNotEmpty()) CallContact(cnapName, "", "", "") else CallContact("", "", "", "")
    return FastContactLookup(c, fromSavedContacts = false)
}

internal fun lookupContactByNumber(context: Context, number: String): CallContact? {
    try {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val projection = arrayOf(
            ContactsContract.PhoneLookup.DISPLAY_NAME,
            ContactsContract.PhoneLookup.PHOTO_URI,
            ContactsContract.PhoneLookup.TYPE,
            ContactsContract.PhoneLookup.LABEL
        )
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                val photoIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.PHOTO_URI)
                val typeIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.TYPE)
                val labelIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.LABEL)

                val name = if (nameIndex >= 0) cursor.getString(nameIndex) ?: "" else ""
                val photoUri = if (photoIndex >= 0) cursor.getString(photoIndex) ?: "" else ""
                val type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0
                val label = if (labelIndex >= 0) cursor.getString(labelIndex) ?: "" else ""
                val numberLabel = context.getPhoneNumberTypeText(type, label)

                val formattedNumber = if (context.config.formatPhoneNumbers) number.formatPhoneNumber() else number
                if (name.isNotEmpty()) {
                    return CallContact(name = name, photoUri = photoUri, number = formattedNumber, numberLabel = numberLabel)
                }
            }
        }
    } catch (_: Exception) {
    }
    return null
}

fun getCallContact(context: Context, call: Call?, callback: (CallContact) -> Unit) {
    if (call == null) {
        callback(CallContact("", "", "", ""))
        return
    }

    if (call.isConference()) {
        callback(CallContact(context.getString(R.string.conference), "", "", ""))
        return
    }

    // First check fast contact only if resolved from saved contacts cache (so CNAP doesn't skip full lookup)
    val fastResult = getFastCallContactInternal(context, call)
    if (fastResult.fromSavedContacts && fastResult.contact.name.isNotEmpty()) {
        callback(fastResult.contact)
        return
    }

    var lastDelivered: CallContact? = null
    fun deliver(contact: CallContact) {
        if (contact != lastDelivered) {
            lastDelivered = contact
            callback(contact)
        }
    }

    ensureBackgroundThread {
        val handle = try {
            call.details?.handle?.toString()
        } catch (_: Exception) {
            null
        }
        val cnapName = try {
            call.details?.callerDisplayName?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }

        if (handle == null) {
            deliver(if (cnapName.isNotEmpty()) CallContact(cnapName, "", "", "") else CallContact("", "", "", ""))
            return@ensureBackgroundThread
        }

        val uri = runCatching { Uri.decode(handle) }.getOrDefault(handle)
        if (uri.startsWith("tel:", ignoreCase = true)) {
            val number = uri.substringAfter(':')

            // Fast single-number lookup via ContactsContract.PhoneLookup (5ms)
            val fastLookup = lookupContactByNumber(context, number)
            if (fastLookup != null) {
                deliver(fastLookup)
            }

            // Warm full ContactsCache in background for future calls
            ContactsCache.getContacts(context) { contacts ->
                val privateContacts = try {
                    context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)?.use { cursor ->
                        MyContactsContentProvider.getContacts(context, cursor)
                    }.orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }

                val formattedNumber = if (context.config.formatPhoneNumbers) {
                    number.formatPhoneNumber()
                } else {
                    number
                }

                val matchPredicate: (org.fossify.commons.models.contacts.Contact) -> Boolean = { candidate ->
                    candidate.phoneNumbers.any {
                        it.value == number || arePhoneNumbersCanonicalEqual(it.value, number) ||
                            (it.normalizedNumber.isNotBlank() && arePhoneNumbersCanonicalEqual(it.normalizedNumber, number))
                    }
                }
                val contact = ContactsCache.getContactByNumber(number)
                    ?: contacts.firstOrNull(matchPredicate)
                    ?: privateContacts.firstOrNull(matchPredicate)

                val resolvedContact = if (contact != null) {
                    var label = ""
                    if (contact.phoneNumbers.size > 1) {
                        val specificPhoneNumber = contact.phoneNumbers.firstOrNull {
                            it.value == number || arePhoneNumbersCanonicalEqual(it.value, number)
                        }
                        if (specificPhoneNumber != null) {
                            label = context.getPhoneNumberTypeText(specificPhoneNumber.type, specificPhoneNumber.label)
                        }
                    }
                    CallContact(name = contact.getNameToDisplay(context), photoUri = contact.photoUri, number = formattedNumber, numberLabel = label)
                } else {
                    fastLookup ?: CallContact(name = cnapName.ifBlank { formattedNumber }, photoUri = "", number = formattedNumber, numberLabel = "")
                }

                deliver(resolvedContact)
            }
        } else if (uri.startsWith("sip:", ignoreCase = true)) {
            val sipAddress = uri.substringAfter(':')
            deliver(CallContact(name = cnapName.ifBlank { sipAddress }, photoUri = "", number = sipAddress, numberLabel = ""))
        } else {
            deliver(CallContact(cnapName, "", "", ""))
        }
    }
}
