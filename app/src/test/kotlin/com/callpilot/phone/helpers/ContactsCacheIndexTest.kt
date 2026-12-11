package com.callpilot.phone.helpers

import android.provider.ContactsContract.CommonDataKinds.Phone
import com.callpilot.phone.extensions.getCanonicalPhoneNumber
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactsCacheIndexTest {

    private fun testContact(id: Int, firstName: String, vararg phones: PhoneNumber): Contact {
        return Contact(
            id = id,
            prefix = "",
            firstName = firstName,
            middleName = "",
            surname = "",
            suffix = "",
            nickname = "",
            photoUri = "",
            phoneNumbers = ArrayList(phones.toList()),
            emails = ArrayList(),
            addresses = ArrayList(),
            events = ArrayList(),
            source = "",
            starred = 0,
            contactId = id,
            thumbnailUri = "",
            photo = null,
            notes = "",
            groups = ArrayList(),
            organization = Organization("", ""),
            websites = ArrayList(),
            IMs = ArrayList(),
            mimetype = "",
            ringtone = null,
        )
    }

    @Test
    fun canonicalPhoneNumberStripsFormattingAndIndiaPrefix() {
        assertEquals("9876543210", getCanonicalPhoneNumber("+91 98765 43210"))
        assertEquals("9876543210", getCanonicalPhoneNumber("09876543210"))
        assertEquals("+15552345678", getCanonicalPhoneNumber("+1 (555) 234-5678"))
        assertEquals("5552345678", getCanonicalPhoneNumber("555-234-5678"))
    }

    @Test
    fun buildCanonicalIndexMapsPrimaryAndNormalizedNumbers() {
        val alice = testContact(
            id = 10,
            firstName = "Alice",
            PhoneNumber(
                value = "+1 (555) 234-5678",
                type = Phone.TYPE_MOBILE,
                label = "",
                normalizedNumber = "+15552345678",
                isPrimary = true,
            ),
        )
        val bob = testContact(
            id = 20,
            firstName = "Bob",
            PhoneNumber(
                value = "9876543210",
                type = Phone.TYPE_HOME,
                label = "",
                normalizedNumber = "+919876543210",
                isPrimary = false,
            ),
        )
        val emptyContact = testContact(id = 30, firstName = "NoPhone")

        val index = ContactsCache.buildCanonicalIndex(listOf(alice, bob, emptyContact))

        assertEquals(alice, index[getCanonicalPhoneNumber("+1-555-234-5678")])
        assertEquals(bob, index[getCanonicalPhoneNumber("+91 98765 43210")])
        assertNull(index[getCanonicalPhoneNumber("0000000000")])
    }

    @Test
    fun mergePrioritizesGoogleOverWhatsAppAndKeepsStructuredNameAtomic() {
        val whatsappRaw = Contact(
            id = 101,
            prefix = "",
            firstName = "Mom",
            middleName = "",
            surname = "(WA)",
            suffix = "",
            nickname = "",
            photoUri = "",
            phoneNumbers = arrayListOf(PhoneNumber("+919876543210", Phone.TYPE_MOBILE, "", "+919876543210", true)),
            emails = ArrayList(),
            addresses = ArrayList(),
            events = ArrayList(),
            source = "com.whatsapp",
            starred = 0,
            contactId = 500,
            thumbnailUri = "",
            photo = null,
            notes = "",
            groups = ArrayList(),
            organization = Organization("", ""),
            websites = ArrayList(),
            IMs = ArrayList(),
            mimetype = "",
            ringtone = null,
        )
        val googleRaw = Contact(
            id = 102,
            prefix = "",
            firstName = "Amina",
            middleName = "",
            surname = "",
            suffix = "",
            nickname = "",
            photoUri = "content://photo/102",
            phoneNumbers = arrayListOf(PhoneNumber("9876543210", Phone.TYPE_MOBILE, "", "", false)),
            emails = ArrayList(),
            addresses = ArrayList(),
            events = ArrayList(),
            source = "com.google",
            starred = 1,
            contactId = 500,
            thumbnailUri = "",
            photo = null,
            notes = "",
            groups = ArrayList(),
            organization = Organization("", ""),
            websites = ArrayList(),
            IMs = ArrayList(),
            mimetype = "",
            ringtone = null,
        )

        val merged = ContactsCache.mergeAndDeduplicateContacts(
            rawList = listOf(whatsappRaw, googleRaw),
            rawAccountTypes = mapOf(101 to "com.whatsapp", 102 to "com.google"),
            writableAccountTypes = setOf("com.google"),
        )
        assertEquals(1, merged.size)
        val c = merged.single()
        assertEquals("Amina", c.firstName)
        assertEquals("", c.surname) // Must NOT splice "(WA)" from WhatsApp onto Google's firstName
        assertEquals(1, c.starred)
        assertEquals(1, c.phoneNumbers.size)
    }
}
