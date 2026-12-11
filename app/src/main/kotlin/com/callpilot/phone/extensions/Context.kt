package com.callpilot.phone.extensions

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Context.KEYGUARD_SERVICE
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.PowerManager
import android.telecom.TelecomManager
import android.provider.ContactsContract
import com.callpilot.phone.R
import com.callpilot.phone.activities.ContactDetailsActivity
import com.callpilot.phone.helpers.ContactsCache
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.checkAppIconColor
import org.fossify.commons.extensions.getAppIconColors
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.telecomManager
import org.fossify.commons.helpers.KEY_PHONE
import org.fossify.commons.helpers.ensureBackgroundThread
import com.callpilot.phone.helpers.Config
import com.callpilot.phone.helpers.DEFAULT_FILE_NAME
import com.callpilot.phone.helpers.MissedCallNotifier
import com.callpilot.phone.dialogs.ImportContactsDialog
import com.callpilot.phone.models.SIMAccount
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getTempFile
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import java.io.File

val Context.config: Config get() = Config.newInstance(applicationContext)

val Context.audioManager: AudioManager
    get() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

val Context.powerManager: PowerManager
    get() = getSystemService(Context.POWER_SERVICE) as PowerManager

val Context.keyguardManager: KeyguardManager
    get() = getSystemService(KEYGUARD_SERVICE) as KeyguardManager

@SuppressLint("MissingPermission")
fun Context.getAvailableSIMCardLabels(): List<SIMAccount> {
    val simAccounts = mutableListOf<SIMAccount>()
    try {
        telecomManager.callCapablePhoneAccounts.forEachIndexed { index, account ->
            val phoneAccount = telecomManager.getPhoneAccount(account) ?: return@forEachIndexed
            var label = phoneAccount.label?.toString().orEmpty().ifBlank { "SIM ${index + 1}" }
            val rawAddress = phoneAccount.address
            val phoneNumber = if (rawAddress?.scheme == "tel") {
                Uri.decode(rawAddress.schemeSpecificPart.orEmpty())
            } else {
                ""
            }
            if (phoneNumber.isNotEmpty()) {
                label += " ($phoneNumber)"
            }

            simAccounts.add(
                SIMAccount(
                    id = index + 1,
                    handle = phoneAccount.accountHandle,
                    label = label,
                    phoneNumber = phoneNumber,
                    color = phoneAccount.highlightColor
                )
            )
        }
    } catch (ignored: Exception) {
    }

    return simAccounts
}

@SuppressLint("MissingPermission")
fun Context.areMultipleSIMsAvailable(): Boolean {
    return try {
        telecomManager.callCapablePhoneAccounts.size > 1
    } catch (ignored: Exception) {
        false
    }
}

@SuppressLint("MissingPermission")
fun Context.clearMissedCalls() {
    ensureBackgroundThread {
        try {
            // notification cancellation triggers MissedCallNotifier.clearMissedCalls() which, in turn,
            // should update the database and reset the cached missed call count in MissedCallNotifier.java
            // https://android.googlesource.com/platform/packages/services/Telecomm/+/master/src/com/android/server/telecom/ui/MissedCallNotifierImpl.java#170
            telecomManager.cancelMissedCallsNotification()
            MissedCallNotifier.cancelMissedCallNotification(this)
        } catch (_: SecurityException) {
            MissedCallNotifier.cancelMissedCallNotification(this)
        } catch (_: Exception) {
        }
    }
}

fun Context.canLaunchAccountsConfiguration(): Boolean {
    return Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
        .resolveActivity(packageManager) != null
}

fun Context.launchAccountsConfiguration() {
    startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS))
}

fun Activity.startAddContactIntent(phoneNumber: String) {
    ensureBackgroundThread {
        var resolvedContactId: Long? = null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
            val projection = arrayOf(ContactsContract.PhoneLookup._ID)
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup._ID)
                    if (idIdx >= 0) {
                        resolvedContactId = cursor.getLong(idIdx)
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore
        }

        if (resolvedContactId == null || resolvedContactId!! <= 0L) {
            val cacheMatch = ContactsCache.getContactByNumber(phoneNumber)
            if (cacheMatch != null && cacheMatch.contactId > 0) {
                resolvedContactId = cacheMatch.contactId.toLong()
            }
        }

        runOnUiThread {
            Intent(this@startAddContactIntent, ContactDetailsActivity::class.java).apply {
                if (resolvedContactId != null && resolvedContactId!! > 0L) {
                    putExtra(ContactDetailsActivity.EXTRA_CONTACT_ID, resolvedContactId!!)
                    putExtra(ContactDetailsActivity.EXTRA_AUTO_EDIT, true)
                } else {
                    putExtra(ContactDetailsActivity.EXTRA_IS_NEW_CONTACT, true)
                    putExtra(ContactDetailsActivity.EXTRA_PREFILL_PHONE, phoneNumber)
                }
                launchActivityIntent(this)
            }
        }
    }
}

fun BaseSimpleActivity.tryImportContactsFromFile(uri: Uri, callback: (Boolean) -> Unit) {
    when (uri.scheme) {
        "file" -> {
            val path = uri.path
            if (path.isNullOrBlank()) {
                toast(org.fossify.commons.R.string.invalid_file_format)
            } else {
                showImportContactsDialog(path, callback)
            }
        }
        "content" -> {
            ensureBackgroundThread {
                try {
                    val tempFile = copyUriToTempFile(uri, "import-${System.currentTimeMillis()}-$DEFAULT_FILE_NAME")
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        if (tempFile == null) {
                            toast(org.fossify.commons.R.string.unknown_error_occurred)
                        } else {
                            showImportContactsDialog(tempFile.absolutePath, callback)
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing) showErrorToast(e)
                    }
                }
            }
        }

        else -> toast(org.fossify.commons.R.string.invalid_file_format)
    }
}

fun BaseSimpleActivity.showImportContactsDialog(path: String, callback: (Boolean) -> Unit) {
    ImportContactsDialog(this, path, callback)
}

fun Context.copyUriToTempFile(uri: Uri, name: String): File? {
    val tempFile = getTempFile(name) ?: return null
    val input = contentResolver.openInputStream(uri) ?: return null
    return input.use { stream ->
        java.io.FileOutputStream(tempFile).use { output ->
            stream.copyTo(output)
        }
        tempFile
    }
}


/**
 * The library's Light/Dark presets store color_primary (#010101) as the app icon color. That value
 * matches no launcher alias, so checkAppIconColor() disables all of them and the launcher icon
 * disappears (issue #80). Fall back to the default icon color and re-enable its alias.
 */
fun Context.ensureValidAppIconColor() {
    if (baseConfig.appIconColor !in getAppIconColors()) {
        baseConfig.appIconColor = getColor(R.color.default_app_icon_color)
        baseConfig.lastIconColor = 0
        checkAppIconColor()
    }
}

/**
 * Keeps Fossify utility screens (Settings, ContactDetails, CallHistory, SpeedDial, BlockedNumbers)
 * locked into Relay's strict Light Theme palette regardless of system dark mode.
 */
fun Context.ensureRelayLightThemeDefaults() {
    if (androidx.appcompat.app.AppCompatDelegate.getDefaultNightMode() != androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO) {
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        )
    }
    baseConfig.apply {
        if (backgroundColor != 0xFFF8FAFA.toInt()) backgroundColor = 0xFFF8FAFA.toInt()
        if (textColor != 0xFF191C1D.toInt()) textColor = 0xFF191C1D.toInt()
        if (primaryColor != 0xFF004349.toInt()) primaryColor = 0xFF004349.toInt()
        if (accentColor != 0xFF004349.toInt()) accentColor = 0xFF004349.toInt()
    }
    config.apply {
        if (isSystemThemeEnabled) isSystemThemeEnabled = false
        if (novaAmoledBlack) novaAmoledBlack = false
        if (novaDynamicColors) novaDynamicColors = false
    }
}
