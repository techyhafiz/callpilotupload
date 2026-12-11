package com.callpilot.phone.helpers

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpecialCodeDispatcherTest {

    @Test
    fun classifyRecognizesSecretCodes() {
        assertEquals(SpecialCodeType.SECRET_CODE, SpecialCodeDispatcher.classify("*#*#4636#*#*"))
        assertEquals(SpecialCodeType.SECRET_CODE, SpecialCodeDispatcher.classify("tel:*#*#4636#*#*"))
        assertEquals(SpecialCodeType.SECRET_CODE, SpecialCodeDispatcher.classify("%2A%23%2A%234636%23%2A%23%2A"))
    }

    @Test
    fun classifyRecognizesMmiCodes() {
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("*#06#"))
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("*#21#"))
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("*43#"))
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("##002#"))
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("**21*9876543210#"))
        assertEquals(SpecialCodeType.MMI, SpecialCodeDispatcher.classify("*121#"))
    }

    @Test
    fun classifyRecognizesCarrierUssdCodes() {
        assertEquals(SpecialCodeType.USSD, SpecialCodeDispatcher.classify("*1234#"))
        assertEquals(SpecialCodeType.USSD, SpecialCodeDispatcher.classify("#1234#"))
        assertEquals(SpecialCodeType.USSD, SpecialCodeDispatcher.classify("*1234*1*2#"))
    }

    @Test
    fun classifyTreatsRegularNumbersAndMalformedInputsAsNormal() {
        assertEquals(SpecialCodeType.NORMAL, SpecialCodeDispatcher.classify("+15551234567"))
        assertEquals(SpecialCodeType.NORMAL, SpecialCodeDispatcher.classify("911"))
        assertEquals(SpecialCodeType.NORMAL, SpecialCodeDispatcher.classify(""))
        assertEquals(SpecialCodeType.NORMAL, SpecialCodeDispatcher.classify("   "))
        assertEquals(SpecialCodeType.NORMAL, SpecialCodeDispatcher.classify("*#*##*#*"))
    }
}
