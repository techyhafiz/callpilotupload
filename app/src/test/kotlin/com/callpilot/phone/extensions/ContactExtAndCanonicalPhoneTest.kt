package com.callpilot.phone.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactExtAndCanonicalPhoneTest {

    @Test
    fun containsWordHandlesAsciiUnicodePunctuationAndPartialWords() {
        assertTrue(containsWord("John Doe", "Doe"))
        assertTrue(containsWord("John Doe", "doe"))
        assertTrue(containsWord("José García", "garcía"))
        assertTrue(containsWord("Hans Müller, Jr.", "müller"))
        assertFalse(containsWord("Anna Smith", "Ann"))
        assertFalse(containsWord("", "John"))
        assertFalse(containsWord("John", ""))
        assertFalse(containsWord("   ", "   "))
    }

    @Test
    fun cleanNameStringCollapsesWhitespaceAndTrims() {
        assertEquals("Johnathan Q. Public", cleanNameString("  Johnathan\t\tQ.   Public \n "))
        assertEquals("", cleanNameString("   \t\n  "))
    }

    @Test
    fun formatContactNameAppliesAllFiveFormatsAndDeduplicatesSurname() {
        assertEquals(
            "Ada Lovelace",
            formatContactName("Ada", "Augusta", "Lovelace", "Fallback", FORMAT_FIRST_SURNAME)
        )
        assertEquals(
            "Lovelace, Ada",
            formatContactName("Ada", "Augusta", "Lovelace", "Fallback", FORMAT_SURNAME_COMMA_FIRST)
        )
        assertEquals(
            "Lovelace Ada",
            formatContactName("Ada", "Augusta", "Lovelace", "Fallback", FORMAT_SURNAME_FIRST)
        )
        assertEquals(
            "Lovelace Ada Augusta",
            formatContactName("Ada", "Augusta", "Lovelace", "Fallback", FORMAT_SURNAME_FIRST_MIDDLE)
        )
        assertEquals(
            "Ada Augusta Lovelace",
            formatContactName("Ada", "Augusta", "Lovelace", "Fallback", FORMAT_FIRST_MIDDLE_SURNAME)
        )
        // Does not append surname if first name already contains it as a whole word
        assertEquals(
            "John Doe",
            formatContactName("John Doe", "", "Doe", "Fallback", FORMAT_FIRST_SURNAME)
        )
        // Falls back cleanly when name parts are blank
        assertEquals(
            "+1 555 0100",
            formatContactName(" ", "", "", "  +1 555   0100 ", FORMAT_FIRST_SURNAME)
        )
    }

    @Test
    fun getCanonicalPhoneNumberHandlesCountryPrefixesShortCodesAndMmiCodes() {
        assertEquals("", getCanonicalPhoneNumber("   "))
        assertEquals("9876543210", getCanonicalPhoneNumber("+91 98765 43210"))
        assertEquals("9876543210", getCanonicalPhoneNumber("919876543210"))
        assertEquals("9876543210", getCanonicalPhoneNumber("09876543210"))
        assertEquals("5552345678", getCanonicalPhoneNumber("555-234-5678"))
        assertEquals("+15552345678", getCanonicalPhoneNumber("+1 (555) 234-5678"))
        // Preserves MMI/USSD/service codes
        assertEquals("*#06#", getCanonicalPhoneNumber("*#06#"))
        assertEquals("*121*4#", getCanonicalPhoneNumber(" *121*4# "))
        assertEquals("911", getCanonicalPhoneNumber("911"))
    }

    @Test
    fun arePhoneNumbersCanonicalEqualRespectsExplicitCountryCodesAndShortCodes() {
        assertTrue(arePhoneNumbersCanonicalEqual("+91 98765-43210", "09876543210"))
        assertTrue(arePhoneNumbersCanonicalEqual("9876543210", "+919876543210"))
        assertFalse(arePhoneNumbersCanonicalEqual("+15552345678", "+445552345678"))
        assertTrue(arePhoneNumbersCanonicalEqual("100", "100"))
        assertFalse(arePhoneNumbersCanonicalEqual("100", "911"))
        assertFalse(arePhoneNumbersCanonicalEqual("", "9876543210"))
        assertFalse(arePhoneNumbersCanonicalEqual("9876543210", "   "))
    }
}
