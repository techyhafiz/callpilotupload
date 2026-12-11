package com.callpilot.phone.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.widget.Toast
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.PERMISSION_CALL_PHONE
import org.fossify.commons.helpers.REQUEST_CODE_SET_DEFAULT_DIALER
import com.callpilot.phone.R
import com.callpilot.phone.extensions.getHandleToUse
import com.callpilot.phone.extensions.isEmergencyPhoneNumber
import com.callpilot.phone.extensions.launchEmergencyDialerFallback
import com.callpilot.phone.extensions.safeExtractTelNumber
import com.callpilot.phone.helpers.SpecialCodeDispatcher

class DialerActivity : SimpleActivity() {
    private var callNumber: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent.action == Intent.ACTION_CALL && intent.data != null) {
            callNumber = intent.data
            val decoded = safeExtractTelNumber(callNumber?.schemeSpecificPart.orEmpty())
            val isEmergency = isEmergencyPhoneNumber(this, decoded)

            // Never gate emergency numbers behind the default-dialer prompt
            if (!isPhonexaDefaultDialer() && !isEmergency) {
                launchSetDefaultDialerIntentSafe()
            } else {
                initOutgoingCall()
            }
        } else {
            toast(R.string.unknown_error_occurred)
            finish()
        }
    }

    @SuppressLint("MissingPermission")
    private fun initOutgoingCall() {
        val targetUri = callNumber ?: run {
            finish()
            return
        }
        val decodedNumber = safeExtractTelNumber(targetUri.schemeSpecificPart.orEmpty())
        val normalizedTelUri = Uri.fromParts("tel", decodedNumber, null)
        val isEmergency = isEmergencyPhoneNumber(this, decodedNumber)
        try {
            if (!isEmergency && decodedNumber.isNotBlank() && isNumberBlocked(decodedNumber, getBlockedNumbers())) {
                toast(R.string.calling_blocked_number)
                finish()
                return
            }

            handlePermission(PERMISSION_CALL_PHONE) { granted ->
                if (!granted) {
                    if (isEmergency) {
                        launchEmergencyDialerFallback(normalizedTelUri)
                    } else {
                        toast(org.fossify.commons.R.string.no_phone_call_permission)
                    }
                    finish()
                    return@handlePermission
                }

                if (isEmergency) {
                    try {
                        val extras = Bundle().apply {
                            putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                        }
                        telecomManager.placeCall(normalizedTelUri, extras)
                    } catch (e: Exception) {
                        if (!launchEmergencyDialerFallback(normalizedTelUri)) {
                            showErrorToast(e)
                        }
                    }
                    finish()
                    return@handlePermission
                }

                getHandleToUse(intent, decodedNumber) { handle ->
                    if (SpecialCodeDispatcher.dispatch(this, decodedNumber, handle, onComplete = { finish() })) {
                        return@getHandleToUse
                    }
                    try {
                        val extras = Bundle().apply {
                            if (handle != null) {
                                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                            }
                            putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                            putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, false)
                        }
                        telecomManager.placeCall(normalizedTelUri, extras)
                    } catch (sec: SecurityException) {
                        showErrorToast(sec)
                    } catch (e: Exception) {
                        showErrorToast(e)
                    }
                    finish()
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == REQUEST_CODE_SET_DEFAULT_DIALER) {
            if (!isPhonexaDefaultDialer()) {
                try {
                    hideKeyboard()
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                        startActivity(this)
                    }
                    toast(R.string.default_phone_app_prompt, Toast.LENGTH_LONG)
                } catch (ignored: Exception) {
                }
                finish()
            } else {
                initOutgoingCall()
            }
        }
    }
}
