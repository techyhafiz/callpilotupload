package com.callpilot.phone.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T9MatcherTest {

    @Test
    fun mapsLettersToStandardT9Digits() {
        assertEquals("254", T9Matcher.nameToT9Digits("Ali"))
        assertEquals("72724", T9Matcher.nameToT9Digits("Sarah"))
        assertEquals("666", T9Matcher.nameToT9Digits("Mom"))
    }

    @Test
    fun matchesNameByT9PrefixAndWordBoundary() {
        val johnMatch = T9Matcher.match(
            name = "John Appleseed",
            phoneNumber = "+15550199",
            formattedNumber = "+1 555-0199",
            digitsQuery = "564", // J-O-H
        )
        assertNotNull(johnMatch)
        assertTrue(johnMatch!!.matchedByName)
        assertEquals(90, johnMatch.score)

        val lastNameMatch = T9Matcher.match(
            name = "John Appleseed",
            phoneNumber = "+15550199",
            formattedNumber = "+1 555-0199",
            digitsQuery = "277", // A-P-P
        )
        assertNotNull(lastNameMatch)
        assertTrue(lastNameMatch!!.matchedByName)
        assertEquals(90, lastNameMatch.score)
    }

    @Test
    fun matchesFormattedNumberRangeSkippingSeparators() {
        val numberMatch = T9Matcher.match(
            name = "Support",
            phoneNumber = "+15550199",
            formattedNumber = "+1 555-0199",
            digitsQuery = "5501",
        )
        assertNotNull(numberMatch)
        assertEquals(4..8, numberMatch!!.matchedDigitRange)
    }

    @Test
    fun returnsNullWhenNeitherNameNorNumberMatches() {
        val miss = T9Matcher.match(
            name = "Alice",
            phoneNumber = "12345",
            formattedNumber = "123-45",
            digitsQuery = "999",
        )
        assertNull(miss)
    }

    @Test
    fun formattedNumberPrefixScores100() {
        val usMatch = T9Matcher.match(
            name = "Support",
            phoneNumber = "(415) 890-3412",
            formattedNumber = "(415) 890-3412",
            digitsQuery = "4158",
        )
        assertNotNull(usMatch)
        assertFalse(usMatch!!.matchedByName)
        assertEquals(100, usMatch.score)

        val intlMatch = T9Matcher.match(
            name = "Support",
            phoneNumber = "+91 98765 43210",
            formattedNumber = "+91 98765 43210",
            digitsQuery = "9198",
        )
        assertNotNull(intlMatch)
        assertFalse(intlMatch!!.matchedByName)
        assertEquals(100, intlMatch.score)
    }

    @Test
    fun accentedNamesMatchT9Digits() {
        val match = T9Matcher.match(
            name = "José García",
            phoneNumber = "+15550101",
            formattedNumber = "+1 555-0101",
            digitsQuery = "5673",
        )
        assertNotNull(match)
        assertTrue(match!!.matchedByName)
    }
}
