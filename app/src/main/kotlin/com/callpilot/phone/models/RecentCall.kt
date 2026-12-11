package com.callpilot.phone.models

import com.callpilot.phone.extensions.arePhoneNumbersCanonicalEqual
import org.fossify.commons.extensions.normalizePhoneNumber
import com.callpilot.phone.extensions.getDayCode

/**
 * Used at displaying recent calls.
 * For contacts with multiple numbers specify the number and type
 */
@kotlinx.serialization.Serializable
data class RecentCall(
    val id: Int,
    val phoneNumber: String,
    val name: String,
    val photoUri: String,
    val startTS: Long,
    val duration: Int,
    val type: Int,
    val simID: Int,
    val simColor: Int,
    val specificNumber: String,
    val specificType: String,
    val isUnknownNumber: Boolean,
    val groupedCalls: MutableList<RecentCall>? = null,
) : CallLogItem() {
    val dayCode = startTS.getDayCode()

    fun doesContainPhoneNumber(text: String): Boolean {
        val normalizedText = text.normalizePhoneNumber()
        return if (normalizedText.isNotEmpty()) {
            arePhoneNumbersCanonicalEqual(phoneNumber, text) ||
                phoneNumber.contains(text) ||
                phoneNumber.normalizePhoneNumber().contains(normalizedText) ||
                phoneNumber.contains(normalizedText)
        } else {
            false
        }
    }

    fun getTotalCallCount(): Int {
        return (groupedCalls?.size ?: 1)
    }
}
