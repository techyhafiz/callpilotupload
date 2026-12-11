package com.callpilot.phone.extensions

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact
import com.callpilot.phone.activities.ContactDetailsActivity
import com.callpilot.phone.activities.SimpleActivity

fun SimpleActivity.launchCreateNewContactIntent() {
    Intent(this, ContactDetailsActivity::class.java).apply {
        putExtra(ContactDetailsActivity.EXTRA_IS_NEW_CONTACT, true)
        launchActivityIntent(this)
    }
}

fun Activity.startNovaContactDetailsIntent(contact: Contact) {
    Intent(this, ContactDetailsActivity::class.java).apply {
        putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, contact.contactId.toLong())
        putExtra(ContactDetailsActivity.EXTRA_RAW_ID, contact.rawId)
        launchActivityIntent(this)
    }
}

fun Activity.startNovaContactDetailsIntent(contactId: Long) {
    Intent(this, ContactDetailsActivity::class.java).apply {
        putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, contactId)
        launchActivityIntent(this)
    }
}

fun Activity.startNovaContactDetailsIntent(phoneNumber: String, name: String? = null) {
    ensureBackgroundThread {
        var resolvedContactId: Long? = null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
            val projection = arrayOf(ContactsContract.PhoneLookup._ID)
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup._ID)
                    if (idIdx >= 0) {
                        resolvedContactId = cursor.getLong(idIdx)
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore
        }

        runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread
            Intent(this@startNovaContactDetailsIntent, ContactDetailsActivity::class.java).apply {
                if (resolvedContactId != null) {
                    putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, resolvedContactId!!)
                }
                putExtra(ContactDetailsActivity.EXTRA_PHONE_NUMBER, phoneNumber)
                if (!name.isNullOrBlank()) {
                    putExtra(ContactDetailsActivity.EXTRA_PREFILL_NAME, name)
                }
                launchActivityIntent(this)
            }
        }
    }
}

fun getCanonicalPhoneNumber(number: String): String {
    if (number.isBlank()) return ""

    val trimmed = number.trim()
    // Preserve MMI/USSD/service codes containing * or # distinctly
    if (trimmed.contains('*') || trimmed.contains('#')) {
        return trimmed.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
    }

    val digitsAndPlus = trimmed.filter { it.isDigit() || it == '+' }
    val digitsOnly = trimmed.filter { it.isDigit() }

    if (digitsAndPlus.startsWith("+91") && digitsOnly.length == 12 && digitsOnly.startsWith("91")) {
        val subscriberNumber = digitsOnly.substring(2)
        if (subscriberNumber.length == 10) {
            return subscriberNumber
        }
    }

    if (!digitsAndPlus.startsWith("+") && digitsOnly.length == 12 && digitsOnly.startsWith("91")) {
        val subscriberNumber = digitsOnly.substring(2)
        if (subscriberNumber.length == 10) {
            return subscriberNumber
        }
    }

    if (digitsOnly.length == 11 && digitsOnly.startsWith("0")) {
        val subscriberNumber = digitsOnly.substring(1)
        if (subscriberNumber.length == 10) {
            return subscriberNumber
        }
    }

    if (digitsOnly.length == 10) {
        return digitsOnly
    }

    return if (digitsAndPlus.startsWith("+")) "+$digitsOnly" else digitsOnly
}

fun arePhoneNumbersCanonicalEqual(numberA: String, numberB: String): Boolean {
    if (numberA.isBlank() || numberB.isBlank()) return false
    val canonA = getCanonicalPhoneNumber(numberA)
    val canonB = getCanonicalPhoneNumber(numberB)
    if (canonA.isNotEmpty() && canonA == canonB) return true

    val trimmedA = numberA.trim()
    val trimmedB = numberB.trim()
    val digitsA = trimmedA.filter { it.isDigit() }
    val digitsB = trimmedB.filter { it.isDigit() }
    if (digitsA.isEmpty() || digitsB.isEmpty()) return false

    if (digitsA.length < 7 || digitsB.length < 7) {
        return digitsA == digitsB
    }

    val hasExplicitCountryA = trimmedA.startsWith("+")
    val hasExplicitCountryB = trimmedB.startsWith("+")
    if (hasExplicitCountryA && hasExplicitCountryB && digitsA != digitsB) {
        return false
    }

    if (digitsA.length >= 10 && digitsB.length >= 10) {
        return digitsA.takeLast(10) == digitsB.takeLast(10)
    }
    return digitsA == digitsB
}
