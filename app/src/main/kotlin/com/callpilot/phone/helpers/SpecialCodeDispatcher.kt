package com.callpilot.phone.helpers

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Telephony.Sms.Intents.SECRET_CODE_ACTION
import android.telecom.PhoneAccountHandle
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.net.toUri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.fossify.commons.extensions.telecomManager
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.isOreoPlus
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.R
import com.callpilot.phone.activities.SimpleActivity
import java.lang.ref.WeakReference

enum class SpecialCodeType {
    SECRET_CODE,
    USSD,
    MMI,
    NORMAL
}

object SpecialCodeDispatcher {
    private const val TAG = "PHONEXA_DISPATCH"
    private val MMI_REGEX = Regex("""^(\*#|\*|#|##|\*\*)\d{2,3}(\*\S+)?#$""")
    private val TEL_PREFIX_REGEX = Regex("^tel:", RegexOption.IGNORE_CASE)

    /**
     * Classifies a dial input string according to 3GPP GSM/UMTS/LTE and Android Telephony semantics.
     */
    fun classify(input: String): SpecialCodeType {
        val decoded = runCatching { Uri.decode(input) }.getOrDefault(input)
        val clean = decoded.replaceFirst(TEL_PREFIX_REGEX, "").trim()
        if (clean.isEmpty()) return SpecialCodeType.NORMAL

        // 1. Android secret code: *#*#<code>#*#*
        if (clean.startsWith("*#*#") && clean.endsWith("#*#*") && clean.length > 8) {
            return SpecialCodeType.SECRET_CODE
        }

        // 2. Standard 3GPP MMI codes:
        // - IMEI query: *#06#
        // - Call forwarding: *21*..., **21*..., *#21#, #21#, ##21#, ##002#, ##004#, etc.
        // - Call waiting: *43#, #43#, *#43#
        // - CLIR/CLIP: *31#, #31#, *#31#, *30#, #30#, *#30#
        // - PIN/PUK: **04*..., **042*..., **05*...
        if (isStandardMmi(clean)) {
            return SpecialCodeType.MMI
        }

        // 3. Carrier USSD code: starts with * or # and ends with #
        if ((clean.startsWith("*") || clean.startsWith("#")) && clean.endsWith("#")) {
            return SpecialCodeType.USSD
        }

        return SpecialCodeType.NORMAL
    }

    private fun isStandardMmi(code: String): Boolean {
        if (code == "*#06#") return true
        // Call forwarding / waiting / CLIR / PIN change patterns
        return MMI_REGEX.matches(code)
    }

    /**
     * Dispatches special dial strings (Secret Codes, USSD, MMI).
     *
     * @return true if the input was handled as a special code (and MUST NOT proceed to placeCall()).
     *         false if the input is a normal phone number (and should proceed to normal placeCall()).
     */
    fun dispatch(
        activity: SimpleActivity,
        recipient: String,
        handle: PhoneAccountHandle?,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        val decoded = runCatching { Uri.decode(recipient) }.getOrDefault(recipient)
        val cleanNumber = decoded.replaceFirst(TEL_PREFIX_REGEX, "").trim()
        val codeType = classify(cleanNumber)

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Dispatching classifiedType=$codeType, hasHandle=${handle != null}")
        }

        return when (codeType) {
            SpecialCodeType.SECRET_CODE -> {
                if (handleSecretCode(activity, cleanNumber)) {
                    onComplete?.invoke()
                }
                true
            }
            SpecialCodeType.MMI -> handleMmiCode(activity, cleanNumber, handle, onComplete)
            SpecialCodeType.USSD -> handleUssdCode(activity, cleanNumber, handle, onComplete)
            SpecialCodeType.NORMAL -> false
        }
    }

    private fun handleSecretCode(activity: SimpleActivity, cleanNumber: String): Boolean {
        val secretCode = cleanNumber.substring(4, cleanNumber.length - 4)
        try {
            if (isOreoPlus()) {
                if (activity.isPhonexaDefaultDialer()) {
                    activity.getSystemService(TelephonyManager::class.java)
                        ?.sendDialerSpecialCode(secretCode)
                    return true
                } else {
                    activity.launchSetDefaultDialerIntentSafe()
                    return false
                }
            } else {
                val intent = Intent(SECRET_CODE_ACTION, "android_secret_code://$secretCode".toUri())
                activity.sendBroadcast(intent)
                return true
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.e(TAG, "Failed to send secret code: ${e.message}")
            }
            activity.toast(R.string.mmi_failed)
            return true
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun handleMmiCode(
        activity: SimpleActivity,
        cleanNumber: String,
        handle: PhoneAccountHandle?,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        val handled = try {
            if (handle != null) {
                activity.telecomManager.handleMmi(cleanNumber, handle)
            } else {
                activity.telecomManager.handleMmi(cleanNumber)
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.e(TAG, "telecomManager.handleMmi exception: ${e.message}")
            }
            false
        }

        if (handled) {
            onComplete?.invoke()
            return true
        }

        // Fallback for MMI codes ending with # (except *#06# IMEI which requires dialer/platform handling):
        if (cleanNumber == "*#06#") {
            return false
        }
        if (cleanNumber.endsWith("#")) {
            return executeUssdRequest(activity, cleanNumber, handle, onComplete)
        }

        return false
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun handleUssdCode(
        activity: SimpleActivity,
        cleanNumber: String,
        handle: PhoneAccountHandle?,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        // First attempt TelecomManager.handleMmi
        val handled = try {
            if (handle != null) {
                activity.telecomManager.handleMmi(cleanNumber, handle)
            } else {
                activity.telecomManager.handleMmi(cleanNumber)
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.e(TAG, "telecomManager.handleMmi exception for USSD: ${e.message}")
            }
            false
        }

        if (handled) {
            onComplete?.invoke()
            return true
        }

        // Second attempt: TelephonyManager.sendUssdRequest
        return executeUssdRequest(activity, cleanNumber, handle, onComplete)
    }

    private fun executeUssdRequest(
        activity: SimpleActivity,
        cleanNumber: String,
        handle: PhoneAccountHandle?,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activityRef = WeakReference(activity)
            val appContext = activity.applicationContext
            val telephonyManager = activity.getSystemService(TelephonyManager::class.java)
            val targetedTelephony = if (handle != null) {
                telephonyManager?.createForPhoneAccountHandle(handle) ?: telephonyManager
            } else {
                telephonyManager
            }

            if (targetedTelephony != null) {
                try {
                    targetedTelephony.sendUssdRequest(
                        cleanNumber,
                        object : TelephonyManager.UssdResponseCallback() {
                            override fun onReceiveUssdResponse(
                                telephonyManager: TelephonyManager?,
                                request: String?,
                                response: CharSequence?
                            ) {
                                val act = activityRef.get()
                                val message = response?.toString()
                                    ?: appContext.getString(R.string.mmi_completed)
                                if (act != null && !act.isFinishing && !act.isDestroyed) {
                                    showUssdResponseDialog(act, message, onComplete)
                                } else {
                                    onComplete?.invoke()
                                }
                            }

                            override fun onReceiveUssdResponseFailed(
                                telephonyManager: TelephonyManager?,
                                request: String?,
                                failureCode: Int
                            ) {
                                val act = activityRef.get()
                                val errorRes = when (failureCode) {
                                    TelephonyManager.USSD_RETURN_FAILURE -> R.string.ussd_failed
                                    TelephonyManager.USSD_ERROR_SERVICE_UNAVAIL -> R.string.ussd_service_unavailable
                                    else -> R.string.mmi_failed
                                }
                                if (act != null && !act.isFinishing && !act.isDestroyed) {
                                    act.toast(errorRes)
                                } else {
                                    appContext.toast(errorRes)
                                }
                                onComplete?.invoke()
                            }
                        },
                        Handler(Looper.getMainLooper())
                    )
                    return true
                } catch (e: SecurityException) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "sendUssdRequest SecurityException: ${e.message}")
                    }
                    activity.toast(R.string.mmi_failed)
                    onComplete?.invoke()
                    return true
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "sendUssdRequest Exception: ${e.message}")
                    }
                    activity.toast(R.string.mmi_failed)
                    onComplete?.invoke()
                    return true
                }
            }
        }

        activity.toast(R.string.mmi_failed)
        onComplete?.invoke()
        return true
    }

    fun showUssdResponseDialog(activity: SimpleActivity, message: String, onDismiss: (() -> Unit)? = null) {
        if (activity.isFinishing || activity.isDestroyed) {
            activity.applicationContext.toast(message)
            onDismiss?.invoke()
            return
        }
        try {
            MaterialAlertDialogBuilder(activity)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { dialog, _ ->
                    dialog.dismiss()
                }
                .setOnDismissListener {
                    onDismiss?.invoke()
                }
                .show()
        } catch (e: Exception) {
            activity.toast(message)
            onDismiss?.invoke()
        }
    }
}
