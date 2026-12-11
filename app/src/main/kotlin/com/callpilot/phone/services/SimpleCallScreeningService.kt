package com.callpilot.phone.services

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.isEmergencyPhoneNumber
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread

class SimpleCallScreeningService : CallScreeningService() {

    companion object {
        fun is140TelemarketerNumber(rawNumber: String?): Boolean {
            if (rawNumber.isNullOrBlank()) return false
            val decoded = android.net.Uri.decode(rawNumber).removePrefix("tel:").trim()
            val cleaned = decoded.filter { it.isDigit() || it == '+' }
            if (cleaned.startsWith("+") && !cleaned.startsWith("+91")) return false
            val digitsOnly = cleaned.filter { it.isDigit() }
            if (digitsOnly.length < 7) return false
            if (!cleaned.startsWith("+") && digitsOnly.startsWith("00") && !digitsOnly.startsWith("0091")) {
                return false
            }
            val national = when {
                cleaned.startsWith("+91") -> digitsOnly.substring(2)
                digitsOnly.startsWith("0091") && digitsOnly.length >= 11 -> digitsOnly.substring(4)
                digitsOnly.startsWith("91") && digitsOnly.length >= 12 -> digitsOnly.substring(2)
                digitsOnly.startsWith("0") && digitsOnly.length >= 8 -> digitsOnly.substring(1)
                else -> digitsOnly
            }
            return national.startsWith("140") && national.length in 7..11
        }
    }

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        // Never screen emergency callbacks or emergency numbers
        if (callDetails.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE)) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        val number = callDetails.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }
        if (number != null && isEmergencyPhoneNumber(this, number)) {
            respondToCall(callDetails, isBlocked = false)
            return
        }

        val isRestrictedOrHidden = number == null ||
            callDetails.handlePresentation != TelecomManager.PRESENTATION_ALLOWED

        if (number != null &&
            !isRestrictedOrHidden &&
            config.block140Telemarketers &&
            is140TelemarketerNumber(number)
        ) {
            respondToCall(callDetails, isBlocked = true)
            return
        }

        when {
            number != null && !isRestrictedOrHidden && baseConfig.blockUnknownNumbers -> {
                ensureBackgroundThread {
                    val isBlocked = try {
                        if (isNumberBlocked(number)) {
                            true
                        } else {
                            val privateCursor = try {
                                getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
                            } catch (_: Exception) {
                                null
                            }
                            val result = privateCursor?.use { cursor ->
                                SimpleContactsHelper(this).existsSync(number, cursor)
                            } ?: SimpleContactsHelper(this).existsSync(number, null)
                            result == ContactLookupResult.NotFound
                        }
                    } catch (_: Exception) {
                        false
                    }
                    respondToCall(callDetails, isBlocked = isBlocked)
                }
            }

            number != null && !isRestrictedOrHidden -> {
                ensureBackgroundThread {
                    val blocked = try {
                        isNumberBlocked(number)
                    } catch (_: Exception) {
                        false
                    }
                    respondToCall(callDetails, isBlocked = blocked)
                }
            }

            isRestrictedOrHidden && baseConfig.blockHiddenNumbers -> {
                respondToCall(callDetails, isBlocked = true)
            }

            else -> {
                respondToCall(callDetails, isBlocked = false)
            }
        }
    }

    internal fun buildCallResponse(isBlocked: Boolean): CallResponse {
        val builder = CallResponse.Builder()
            .setDisallowCall(isBlocked)
            .setRejectCall(isBlocked)
            .setSkipCallLog(false)
            .setSkipNotification(isBlocked)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isBlocked) {
            builder.setSilenceCall(true)
        }
        return builder.build()
    }

    private fun respondToCall(callDetails: Call.Details, isBlocked: Boolean) {
        val response = buildCallResponse(isBlocked)

        try {
            respondToCall(callDetails, response)
        } catch (_: Exception) {
        }
    }
}
