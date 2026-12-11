package com.callpilot.phone.helpers

import android.provider.CallLog.Calls
import com.callpilot.phone.models.RecentCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecentsGroupingTest {

    // Anchored at 2026-11-26 14:00:00 UTC so same-day +/- hours never cross midnight UTC.
    private val baseDayMillis = 1_795_701_600_000L
    private val minuteMs = 60_000L
    private val dayMs = 86_400_000L

    private fun recentCall(
        id: Int,
        number: String,
        type: Int,
        timestampMillis: Long,
        name: String = "",
        isUnknown: Boolean = false,
    ): RecentCall {
        return RecentCall(
            id = id,
            phoneNumber = number,
            name = name.ifEmpty { number },
            photoUri = "",
            startTS = timestampMillis,
            duration = if (type == Calls.MISSED_TYPE || type == Calls.REJECTED_TYPE) 0 else 45,
            type = type,
            simID = 1,
            simColor = 0,
            specificNumber = number,
            specificType = "Mobile",
            isUnknownNumber = isUnknown,
            groupedCalls = null,
        )
    }

    @Test
    fun groupsConsecutiveSameNumberSameDaySameDirection() {
        val c1 = recentCall(1, "+1 555-010-2030", Calls.MISSED_TYPE, baseDayMillis)
        val c2 = recentCall(2, "5550102030", Calls.MISSED_TYPE, baseDayMillis - 2 * minuteMs)
        val c3 = recentCall(3, "+15550102030", Calls.MISSED_TYPE, baseDayMillis - 5 * minuteMs)

        val grouped = RecentsHelper.groupConsecutiveCalls(listOf(c1, c2, c3))

        assertEquals(1, grouped.size)
        assertEquals(3, grouped.single().getTotalCallCount())
        assertEquals(listOf(1, 2, 3), grouped.single().groupedCalls?.map { it.id })
    }

    @Test
    fun doesNotCollapseNonConsecutiveCallsAcrossOtherCallers() {
        val c1 = recentCall(1, "5550102030", Calls.MISSED_TYPE, baseDayMillis)
        val c2 = recentCall(2, "5550109999", Calls.INCOMING_TYPE, baseDayMillis - minuteMs)
        val c3 = recentCall(3, "5550102030", Calls.MISSED_TYPE, baseDayMillis - 2 * minuteMs)
        val c4 = recentCall(4, "5550102030", Calls.MISSED_TYPE, baseDayMillis - 3 * minuteMs)

        val grouped = RecentsHelper.groupConsecutiveCalls(listOf(c1, c2, c3, c4))

        assertEquals(3, grouped.size)
        assertEquals(1, grouped[0].getTotalCallCount())
        assertEquals(1, grouped[1].getTotalCallCount())
        assertEquals(2, grouped[2].getTotalCallCount())
    }

    @Test
    fun separatesCallsOnDifferentDays() {
        val today = recentCall(1, "9876543210", Calls.OUTGOING_TYPE, baseDayMillis)
        val yesterday = recentCall(2, "9876543210", Calls.OUTGOING_TYPE, baseDayMillis - dayMs)

        assertFalse(RecentsHelper.canGroupConsecutively(today, yesterday))
        val grouped = RecentsHelper.groupConsecutiveCalls(listOf(today, yesterday))
        assertEquals(2, grouped.size)
    }

    @Test
    fun separatesIncomingOutgoingAndMissedDirections() {
        val missed = recentCall(1, "9876543210", Calls.MISSED_TYPE, baseDayMillis)
        val outgoing = recentCall(2, "9876543210", Calls.OUTGOING_TYPE, baseDayMillis - minuteMs)
        val incoming = recentCall(3, "9876543210", Calls.INCOMING_TYPE, baseDayMillis - 2 * minuteMs)
        val rejected = recentCall(4, "9876543210", Calls.REJECTED_TYPE, baseDayMillis - 3 * minuteMs)

        val grouped = RecentsHelper.groupConsecutiveCalls(listOf(missed, outgoing, incoming, rejected))
        assertEquals(4, grouped.size)

        // Consecutive missed + rejected share missed direction bucket (0)
        assertEquals(0, RecentsHelper.directionBucket(Calls.MISSED_TYPE))
        assertEquals(0, RecentsHelper.directionBucket(Calls.REJECTED_TYPE))
        assertEquals(0, RecentsHelper.directionBucket(Calls.BLOCKED_TYPE))
        assertEquals(1, RecentsHelper.directionBucket(Calls.OUTGOING_TYPE))
        assertEquals(2, RecentsHelper.directionBucket(Calls.INCOMING_TYPE))

        assertTrue(RecentsHelper.canGroupConsecutively(missed, rejected))
        val groupedMissedPair = RecentsHelper.groupConsecutiveCalls(listOf(missed, rejected))
        assertEquals(1, groupedMissedPair.size)
        assertEquals(2, groupedMissedPair.single().getTotalCallCount())
    }

    @Test
    fun unknownOrBlankNumbersNeverGroupTogether() {
        val u1 = recentCall(1, "", Calls.INCOMING_TYPE, baseDayMillis, name = "Unknown", isUnknown = true)
        val u2 = recentCall(2, "", Calls.INCOMING_TYPE, baseDayMillis - minuteMs, name = "Unknown", isUnknown = true)

        assertFalse(RecentsHelper.canGroupConsecutively(u1, u2))
        assertEquals(2, RecentsHelper.groupConsecutiveCalls(listOf(u1, u2)).size)
    }

    @Test
    fun dedupKeyNormalizesFormattedNumbers() {
        val k1 = RecentsHelper.dedupKeyForNumber("+91 98765-43210")
        val k2 = RecentsHelper.dedupKeyForNumber("09876543210")
        assertEquals(k1, k2)
    }

    @Test
    fun sentinelAndRestrictedNumbersAreMarkedUnknownAndNeverGrouped() {
        assertTrue(RecentsHelper.isUnknownCallerNumber("-1", Calls.PRESENTATION_ALLOWED))
        assertTrue(RecentsHelper.isUnknownCallerNumber("-2", Calls.PRESENTATION_ALLOWED))
        assertTrue(RecentsHelper.isUnknownCallerNumber("-3", Calls.PRESENTATION_ALLOWED))
        assertTrue(RecentsHelper.isUnknownCallerNumber("   ", Calls.PRESENTATION_ALLOWED))
        assertTrue(RecentsHelper.isUnknownCallerNumber(null, Calls.PRESENTATION_ALLOWED))
        assertTrue(RecentsHelper.isUnknownCallerNumber("+15550101", Calls.PRESENTATION_RESTRICTED))
        assertFalse(RecentsHelper.isUnknownCallerNumber("+15550101", Calls.PRESENTATION_ALLOWED))

        val privateCall = recentCall(10, "-2", Calls.INCOMING_TYPE, baseDayMillis, name = "Private", isUnknown = true)
        val payphoneCall = recentCall(11, "-3", Calls.INCOMING_TYPE, baseDayMillis - minuteMs, name = "Payphone", isUnknown = true)
        val secondPrivateCall = recentCall(12, "-2", Calls.INCOMING_TYPE, baseDayMillis - 2 * minuteMs, name = "Private", isUnknown = true)

        assertFalse(RecentsHelper.canGroupConsecutively(privateCall, payphoneCall))
        assertFalse(RecentsHelper.canGroupConsecutively(privateCall, secondPrivateCall))
        assertEquals(3, RecentsHelper.groupConsecutiveCalls(listOf(privateCall, payphoneCall, secondPrivateCall)).size)
    }

    @Test
    fun dedupKeyAndCanonicalComparisonAvoidShortSuffixCollisions() {
        val a = "+91 98765 43210"
        val b = "09876543210"
        val sameLast7 = "9126543210"
        val sameLast9 = "8876543210"

        assertEquals(RecentsHelper.dedupKeyForNumber(a), RecentsHelper.dedupKeyForNumber(b))
        assertFalse(RecentsHelper.dedupKeyForNumber(a) == RecentsHelper.dedupKeyForNumber(sameLast7))
        assertFalse(RecentsHelper.dedupKeyForNumber(a) == RecentsHelper.dedupKeyForNumber(sameLast9))

        assertTrue(com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(a, b))
        assertFalse(com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(a, sameLast7))
        assertFalse(com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual(a, sameLast9))
        assertFalse(com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual("+19876543210", "+919876543210"))
    }
}
