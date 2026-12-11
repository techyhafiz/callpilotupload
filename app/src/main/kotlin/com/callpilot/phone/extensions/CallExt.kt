package com.callpilot.phone.extensions

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.util.Log
import com.callpilot.phone.BuildConfig
import com.callpilot.phone.R as AppR
import com.callpilot.phone.activities.DialerActivity
import com.callpilot.phone.activities.SimpleActivity
import com.callpilot.phone.dialogs.SelectSIMDialog
import com.callpilot.phone.helpers.SpecialCodeDispatcher
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.CallConfirmationDialog
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.canUseFullScreenIntent
import org.fossify.commons.extensions.initiateCall
import org.fossify.commons.extensions.openFullScreenIntentSettings
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.telecomManager
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.PERMISSION_CALL_PHONE
import org.fossify.commons.helpers.PERMISSION_READ_PHONE_STATE
import org.fossify.commons.models.contacts.Contact

private val TEL_PREFIX_REGEX = Regex("^tel:", RegexOption.IGNORE_CASE)

fun safeExtractTelNumber(rawOrUri: String): String {
    val trimmed = rawOrUri.trim()
    val decoded = runCatching { Uri.decode(trimmed) }.getOrDefault(trimmed)
    return decoded.replaceFirst(TEL_PREFIX_REGEX, "").trim()
}

private fun buildTelUri(recipient: String): Uri {
    val clean = safeExtractTelNumber(recipient)
    return Uri.fromParts("tel", clean, null)
}

fun isEmergencyPhoneNumber(context: Context, rawNumber: String?): Boolean {
    val clean = safeExtractTelNumber(rawNumber.orEmpty())
    if (clean.isBlank()) return false
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val tm = context.getSystemService(TelephonyManager::class.java)
            tm?.isEmergencyNumber(clean) == true
        } else {
            @Suppress("DEPRECATION")
            PhoneNumberUtils.isEmergencyNumber(clean)
        }
    }.getOrDefault(false)
}

@SuppressLint("QueryPermissionsNeeded")
fun Context.launchEmergencyDialerFallback(telUri: Uri): Boolean {
    val dialIntent = Intent(Intent.ACTION_DIAL, telUri)
    val candidates = runCatching { packageManager.queryIntentActivities(dialIntent, 0) }.getOrDefault(emptyList())
    val externalTarget = candidates
        .filter { it.activityInfo?.packageName != packageName }
        .sortedByDescending {
            ((it.activityInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
        }
        .firstOrNull()
        ?.activityInfo
        ?.packageName
    if (!externalTarget.isNullOrBlank()) {
        val explicit = Intent(Intent.ACTION_DIAL, telUri).apply {
            setPackage(externalTarget)
            if (this@launchEmergencyDialerFallback !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (runCatching { startActivity(explicit) }.isSuccess) return true
    }
    val emergIntent = Intent("android.intent.action.DIAL_EMERGENCY", telUri).apply {
        if (this@launchEmergencyDialerFallback !is android.app.Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching { startActivity(emergIntent) }.isSuccess
}

private fun SimpleActivity.launchDialChooser(telUri: android.net.Uri) {
    val dialIntent = Intent(Intent.ACTION_DIAL, telUri)
    val chooser = Intent.createChooser(dialIntent, "Place call using")
    try {
        startActivity(chooser)
    } catch (_: Exception) {
        toast(R.string.no_app_found)
    }
}

@SuppressLint("MissingPermission")
fun SimpleActivity.startCallIntent(
    recipient: String,
    forceSimSelector: Boolean = false
) {
    val cleanRecipient = safeExtractTelNumber(recipient)
    val telUri = buildTelUri(cleanRecipient)
    val isEmergency = isEmergencyPhoneNumber(this, cleanRecipient)
    if (BuildConfig.DEBUG) {
        Log.d("PHONEXA_CALL", "startCallIntent: isEmergency=$isEmergency, isDefaultDialer=${isPhonexaDefaultDialer()}")
    }
    if (isPhonexaDefaultDialer() || isEmergency) {
        handlePermission(PERMISSION_CALL_PHONE) { hasCallPerm ->
            if (!hasCallPerm) {
                if (isEmergency) {
                    launchEmergencyDialerFallback(telUri)
                } else {
                    toast(AppR.string.phone_call_permission_required)
                }
                return@handlePermission
            }
            if (isEmergency) {
                runCatching {
                    val extras = Bundle().apply {
                        putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                    }
                    telecomManager.placeCall(telUri, extras)
                }.onFailure {
                    launchEmergencyDialerFallback(telUri)
                }
                return@handlePermission
            }
            getHandleToUse(
                intent = null,
                phoneNumber = cleanRecipient,
                forceSimSelector = forceSimSelector
            ) { handle ->
                if (SpecialCodeDispatcher.dispatch(this, cleanRecipient, handle)) {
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
                    telecomManager.placeCall(telUri, extras)
                } catch (_: SecurityException) {
                    toast(AppR.string.default_phone_permission_required)
                } catch (_: Exception) {
                    toast(R.string.no_app_found)
                }
            }
        }
    } else {
        showDirectCallDefaultDialerReminder {
            launchDialChooser(telUri)
        }
    }
}

fun SimpleActivity.startCallWithConfirmationCheck(
    recipient: String,
    name: String,
    forceSimSelector: Boolean = false
) {
    if (config.showCallConfirmation && !isEmergencyPhoneNumber(this, recipient)) {
        CallConfirmationDialog(this, name) {
            startCallIntent(recipient, forceSimSelector)
        }
    } else {
        startCallIntent(recipient, forceSimSelector)
    }
}

fun SimpleActivity.startCallWithConfirmationCheck(contact: Contact) {
    val firstNumber = contact.phoneNumbers.firstOrNull()?.normalizedNumber ?: contact.phoneNumbers.firstOrNull()?.value.orEmpty()
    if (config.showCallConfirmation && !isEmergencyPhoneNumber(this, firstNumber)) {
        CallConfirmationDialog(
            activity = this,
            callee = contact.getNameToDisplay(this)
        ) {
            initiateCall(contact) { startCallIntent(it) }
        }
    } else {
        initiateCall(contact) { startCallIntent(it) }
    }
}

@SuppressLint("MissingPermission")
fun BaseSimpleActivity.callContactWithSim(
    recipient: String,
    useMainSIM: Boolean
) {
    val cleanNumber = safeExtractTelNumber(recipient)
    val isEmergency = isEmergencyPhoneNumber(this, cleanNumber)
    if (!isEmergency && this is SimpleActivity && !isPhonexaDefaultDialer()) {
        showDirectCallDefaultDialerReminder {
            launchDialChooser(buildTelUri(cleanNumber))
        }
        return
    }
    handlePermission(PERMISSION_CALL_PHONE) { hasCallPerm ->
        if (!hasCallPerm) {
            if (isEmergency) {
                launchEmergencyDialerFallback(buildTelUri(cleanNumber))
            } else {
                toast(AppR.string.phone_call_permission_required)
            }
            return@handlePermission
        }
        if (isEmergency) {
            runCatching {
                val extras = Bundle().apply {
                    putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                }
                telecomManager.placeCall(buildTelUri(cleanNumber), extras)
            }.onFailure {
                launchEmergencyDialerFallback(buildTelUri(cleanNumber))
            }
            return@handlePermission
        }
        handlePermission(PERMISSION_READ_PHONE_STATE) { hasPhoneState ->
            val handle = if (hasPhoneState) {
                val wantedSimIndex = if (useMainSIM) 0 else 1
                getAvailableSIMCardLabels()
                    .sortedBy { it.id }
                    .getOrNull(wantedSimIndex)?.handle
            } else {
                null
            }
            if (this is SimpleActivity && SpecialCodeDispatcher.dispatch(this, cleanNumber, handle)) {
                return@handlePermission
            }
            try {
                val telUri = buildTelUri(cleanNumber)
                val extras = Bundle().apply {
                    if (handle != null) {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    }
                    putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                    putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, false)
                }
                telecomManager.placeCall(telUri, extras)
            } catch (_: SecurityException) {
                toast(AppR.string.default_phone_permission_required)
            } catch (_: Exception) {
                toast(R.string.no_app_found)
            }
        }
    }
}

fun BaseSimpleActivity.callContactWithSimWithConfirmationCheck(
    recipient: String,
    name: String,
    useMainSIM: Boolean
) {
    if (config.showCallConfirmation && !isEmergencyPhoneNumber(this, recipient)) {
        CallConfirmationDialog(this, name) {
            callContactWithSim(recipient, useMainSIM)
        }
    } else {
        callContactWithSim(recipient, useMainSIM)
    }
}

// used at devices with multiple SIM cards
@SuppressLint("MissingPermission")
fun SimpleActivity.getHandleToUse(
    intent: Intent?,
    phoneNumber: String,
    forceSimSelector: Boolean = false,
    callback: (handle: PhoneAccountHandle?) -> Unit
) {
    if (isEmergencyPhoneNumber(this, phoneNumber)) {
        callback(null)
        return
    }
    handlePermission(PERMISSION_READ_PHONE_STATE) { granted ->
        if (!granted) {
            callback(null)
            return@handlePermission
        }
        val capableAccounts = try {
            telecomManager.callCapablePhoneAccounts
        } catch (_: Exception) {
            emptyList()
        }
        if (capableAccounts.size <= 1) {
            callback(capableAccounts.firstOrNull())
            return@handlePermission
        }
        val defaultHandle = try {
            telecomManager.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
        } catch (_: Exception) {
            null
        }
        val extraHandle: PhoneAccountHandle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE)
        }?.takeIf { it in capableAccounts }
        val customHandle = config.getCustomSIM(phoneNumber)?.takeIf { it in capableAccounts }
        when {
            forceSimSelector -> showSelectSimDialog(phoneNumber, callback)
            extraHandle != null -> callback(extraHandle)
            customHandle != null -> callback(customHandle)
            defaultHandle != null && defaultHandle in capableAccounts -> callback(defaultHandle)
            else -> showSelectSimDialog(phoneNumber, callback)
        }
    }
}

fun SimpleActivity.showSelectSimDialog(
    phoneNumber: String,
    callback: (handle: PhoneAccountHandle?) -> Unit
) = SelectSIMDialog(
    activity = this,
    phoneNumber = phoneNumber,
    onDismiss = {
        if (this is DialerActivity) {
            finish()
        }
    }
) { handle ->
    callback(handle)
}

fun SimpleActivity.handleFullScreenNotificationsPermission(callback: (granted: Boolean) -> Unit) {
    handleNotificationPermission { granted ->
        if (granted) {
            if (canUseFullScreenIntent()) {
                callback(true)
            } else {
                PermissionRequiredDialog(
                    activity = this,
                    textId = R.string.allow_full_screen_notifications_incoming_calls,
                    positiveActionCallback = {
                        @SuppressLint("NewApi")
                        openFullScreenIntentSettings(BuildConfig.APPLICATION_ID)
                    },
                    negativeActionCallback = {
                        callback(false)
                    }
                )
            }
        } else {
            PermissionRequiredDialog(
                activity = this,
                textId = R.string.allow_notifications_incoming_calls,
                positiveActionCallback = {
                    try {
                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, com.callpilot.phone.BuildConfig.APPLICATION_ID)
                        }
                        startActivity(intent)
                    } catch (_: Exception) {
                        openNotificationSettings()
                    }
                },
                negativeActionCallback = {
                    callback(false)
                }
            )
        }
    }
}
