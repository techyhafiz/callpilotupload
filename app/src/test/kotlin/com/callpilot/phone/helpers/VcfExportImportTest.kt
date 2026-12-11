package com.callpilot.phone.helpers

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds
import androidx.test.core.app.ApplicationProvider
import ezvcard.Ezvcard
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Address
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Email
import org.fossify.commons.models.contacts.Event
import org.fossify.commons.models.contacts.Organization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VcfExportImportTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun buildTestContact(): Contact = Contact(
        id = 1,
        prefix = "",
        firstName = "Ada",
        middleName = "Augusta",
        surname = "Lovelace",
        suffix = "",
        nickname = "Countess",
        photoUri = "",
        phoneNumbers = arrayListOf(
            PhoneNumber("+44 20 7946 0958", CommonDataKinds.Phone.TYPE_MOBILE, "", "+442079460958", true)
        ),
        emails = arrayListOf(
            Email("ada@analytical.org", CommonDataKinds.Email.TYPE_WORK, "")
        ),
        addresses = arrayListOf(
            Address(
                value = "Bengaluru, India",
                type = CommonDataKinds.StructuredPostal.TYPE_HOME,
                label = "",
                country = "India",
                region = "KA",
                city = "Bengaluru",
                postcode = "",
                pobox = "",
                street = "",
                neighborhood = ""
            )
        ),
        events = arrayListOf(
            Event("1815-12-10", CommonDataKinds.Event.TYPE_BIRTHDAY),
            Event("--07-08", CommonDataKinds.Event.TYPE_ANNIVERSARY)
        ),
        source = "",
        starred = 1,
        contactId = 1,
        thumbnailUri = "",
        photo = null,
        notes = "First programmer",
        groups = ArrayList(),
        organization = Organization("Analytical Engine", ""),
        websites = arrayListOf("https://example.org"),
        IMs = ArrayList(),
        mimetype = "",
        ringtone = null
    )

    @Test
    fun exportContactsReturnsFailWhenStreamIsNull() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var actualResult: VcfExporter.ExportResult? = null
        VcfExporter().exportContacts(context, null, arrayListOf(buildTestContact()), false) {
            actualResult = it
        }
        assertEquals(VcfExporter.ExportResult.EXPORT_FAIL, actualResult)
    }

    @Test
    fun exportContactsWritesStructuredAddressEvenWhenStreetEmpty() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val out = ByteArrayOutputStream()
        var actualResult: VcfExporter.ExportResult? = null

        VcfExporter().exportContacts(context, out, arrayListOf(buildTestContact()), false) {
            actualResult = it
        }

        assertEquals(VcfExporter.ExportResult.EXPORT_OK, actualResult)
        val cards = Ezvcard.parse(ByteArrayInputStream(out.toByteArray())).all()
        assertEquals(1, cards.size)

        val card = cards.single()
        assertEquals("Ada Augusta Lovelace", card.formattedName.value)
        assertEquals("Ada", card.structuredName.given)
        assertEquals("Lovelace", card.structuredName.family)
        assertEquals("Countess", card.nickname.values.first())
        assertEquals("+44 20 7946 0958", card.telephoneNumbers.single().text)
        assertEquals("ada@analytical.org", card.emails.single().value)
        assertEquals("First programmer", card.notes.single().value)
        assertEquals("Analytical Engine", card.organization.values.single())
        assertTrue("Blank jobPosition must not emit an empty TITLE property", card.titles.isEmpty())
        assertEquals("https://example.org", card.urls.single().value)
        assertEquals(1, card.birthdays.size)
        assertEquals(1, card.anniversaries.size)

        val addr = card.addresses.singleOrNull()
        assertNotNull(addr)
        assertEquals("Bengaluru", addr!!.locality)
        assertEquals("KA", addr.region)
        assertEquals("India", addr.country)
    }

    @Test
    fun vcfImporterReturnsFailGracefullyOnMissingOrEmptyFile() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val missing = File(tmp.root, "does_not_exist.vcf").absolutePath
        assertEquals(VcfImporter.ImportResult.IMPORT_FAIL, VcfImporter(context).importContacts(missing, ""))

        val emptyFile = tmp.newFile("empty.vcf")
        assertEquals(VcfImporter.ImportResult.IMPORT_FAIL, VcfImporter(context).importContacts(emptyFile.absolutePath, ""))
    }
}
