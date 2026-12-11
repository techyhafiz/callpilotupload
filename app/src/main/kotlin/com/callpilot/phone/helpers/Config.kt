package com.callpilot.phone.helpers

import android.graphics.Color
import android.content.Context
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.fossify.commons.helpers.BaseConfig
import com.callpilot.phone.extensions.getPhoneAccountHandleModel
import com.callpilot.phone.extensions.putPhoneAccountHandle
import com.callpilot.phone.models.SpeedDial
import androidx.core.content.edit
import java.util.Locale

class Config(context: Context) : BaseConfig(context) {
    companion object {
        private val gson = Gson()

        fun newInstance(context: Context) = Config(context)
    }

    init {
        if (!prefs.contains(NOVA_AMOLED_BLACK)) {
            prefs.edit().putBoolean(NOVA_AMOLED_BLACK, false).apply()
        }
    }

    private val regionHint: String by lazy {
        val telephonyManager = context.getSystemService(TelephonyManager::class.java)
        listOf(
            telephonyManager?.simCountryIso,
            telephonyManager?.networkCountryIso,
            Locale.getDefault().country
        )
            .firstOrNull { !it.isNullOrBlank() }
            ?.uppercase(Locale.US)
            .orEmpty()
    }

    fun getSpeedDialValues(): ArrayList<SpeedDial> {
        val speedDialType = object : TypeToken<List<SpeedDial>>() {}.type
        val speedDialValues = try {
            gson.fromJson<ArrayList<SpeedDial>>(speedDial, speedDialType) ?: ArrayList(9)
        } catch (_: Exception) {
            ArrayList(9)
        }

        for (i in 1..9) {
            val speedDial = SpeedDial(i, "", "")
            if (speedDialValues.firstOrNull { it.id == i } == null) {
                speedDialValues.add(speedDial)
            }
        }

        return speedDialValues
    }

    fun saveCustomSIM(number: String, handle: PhoneAccountHandle) {
        prefs.edit().putPhoneAccountHandle(
            key = getKeyForCustomSIM(number),
            parcelable = handle
        ).apply()
    }

    fun getCustomSIM(number: String): PhoneAccountHandle? {
        val key = getKeyForCustomSIM(number)
        prefs.getPhoneAccountHandleModel(key, null)?.toPhoneAccountHandleOrNull()?.let {
            return it
        }

        // Fast direct normalized fallback key (avoids scanning prefs.all on every call)
        val digits = PhoneNumberUtils.normalizeNumber(Uri.decode(number).removePrefix("tel:"))
        if (digits.isNotBlank()) {
            val altKey = REMEMBER_SIM_PREFIX + digits
            if (altKey != key) {
                prefs.getPhoneAccountHandleModel(altKey, null)?.toPhoneAccountHandleOrNull()?.let { handle ->
                    prefs.edit {
                        remove(altKey)
                        putPhoneAccountHandle(key, handle)
                    }
                    return handle
                }
            }
        }
        return null
    }

    fun removeCustomSIM(number: String) {
        val primaryKey = getKeyForCustomSIM(number)
        val normalized = PhoneNumberUtils.normalizeNumber(Uri.decode(number).removePrefix("tel:"))
        val altKey = if (normalized.isNotBlank()) REMEMBER_SIM_PREFIX + normalized else null
        prefs.edit {
            remove(primaryKey)
            if (altKey != null && altKey != primaryKey) {
                remove(altKey)
            }
        }
    }

    private fun getKeyForCustomSIM(number: String): String {
        return REMEMBER_SIM_PREFIX + normalizeCustomSIMNumber(number)
    }

    private fun normalizeCustomSIMNumber(number: String): String {
        val decoded = Uri.decode(number).removePrefix("tel:")
        val formatted = PhoneNumberUtils.formatNumberToE164(decoded, regionHint)
        return formatted ?: PhoneNumberUtils.normalizeNumber(decoded)
    }

    var showTabs: Int
        get() = prefs.getInt(SHOW_TABS, ALL_TABS_MASK)
        set(showTabs) = prefs.edit().putInt(SHOW_TABS, showTabs).apply()

    var groupSubsequentCalls: Boolean
        get() = prefs.getBoolean(GROUP_SUBSEQUENT_CALLS, true)
        set(groupSubsequentCalls) = prefs.edit().putBoolean(GROUP_SUBSEQUENT_CALLS, groupSubsequentCalls).apply()

    var showFrequentContactsShortcuts: Boolean
        get() = prefs.getBoolean(SHOW_FREQUENT_CONTACTS_SHORTCUTS, true)
        set(showFrequentContactsShortcuts) = prefs.edit().putBoolean(SHOW_FREQUENT_CONTACTS_SHORTCUTS, showFrequentContactsShortcuts).apply()

    var lastFrequentShortcutsSignature: String
        get() = prefs.getString(LAST_FREQUENT_SHORTCUTS_SIGNATURE, "") ?: ""
        set(lastFrequentShortcutsSignature) = prefs.edit().putString(LAST_FREQUENT_SHORTCUTS_SIGNATURE, lastFrequentShortcutsSignature).apply()

    var openDialPadAtLaunch: Boolean
        get() = prefs.getBoolean(OPEN_DIAL_PAD_AT_LAUNCH, false)
        set(openDialPad) = prefs.edit().putBoolean(OPEN_DIAL_PAD_AT_LAUNCH, openDialPad).apply()

    var disableProximitySensor: Boolean
        get() = prefs.getBoolean(DISABLE_PROXIMITY_SENSOR, false)
        set(disableProximitySensor) = prefs.edit().putBoolean(DISABLE_PROXIMITY_SENSOR, disableProximitySensor).apply()

    var disableSwipeToAnswer: Boolean
        get() = prefs.getBoolean(DISABLE_SWIPE_TO_ANSWER, false)
        set(disableSwipeToAnswer) = prefs.edit().putBoolean(DISABLE_SWIPE_TO_ANSWER, disableSwipeToAnswer).apply()

    var showAudioRouteButtons: Boolean
        get() = prefs.getBoolean(SHOW_AUDIO_ROUTE_BUTTONS, false)
        set(showAudioRouteButtons) = prefs.edit().putBoolean(SHOW_AUDIO_ROUTE_BUTTONS, showAudioRouteButtons).apply()

    var wasOverlaySnackbarConfirmed: Boolean
        get() = prefs.getBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, false)
        set(wasOverlaySnackbarConfirmed) = prefs.edit().putBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, wasOverlaySnackbarConfirmed).apply()

    var dialpadVibration: Boolean
        get() = prefs.getBoolean(DIALPAD_VIBRATION, true)
        set(dialpadVibration) = prefs.edit().putBoolean(DIALPAD_VIBRATION, dialpadVibration).apply()

    var hideDialpadNumbers: Boolean
        get() = prefs.getBoolean(HIDE_DIALPAD_NUMBERS, false)
        set(hideDialpadNumbers) = prefs.edit().putBoolean(HIDE_DIALPAD_NUMBERS, hideDialpadNumbers).apply()

    var dialpadBeeps: Boolean
        get() = prefs.getBoolean(DIALPAD_BEEPS, true)
        set(dialpadBeeps) = prefs.edit().putBoolean(DIALPAD_BEEPS, dialpadBeeps).apply()

    var novaDynamicColors: Boolean
        get() = prefs.getBoolean(NOVA_DYNAMIC_COLORS, true)
        set(novaDynamicColors) = prefs.edit().putBoolean(NOVA_DYNAMIC_COLORS, novaDynamicColors).apply()

    var novaAmoledBlack: Boolean
        get() = false
        set(novaAmoledBlack) = prefs.edit().putBoolean(NOVA_AMOLED_BLACK, false).apply()

    var alwaysShowFullscreen: Boolean
        get() = prefs.getBoolean(ALWAYS_SHOW_FULLSCREEN, false)
        set(alwaysShowFullscreen) = prefs.edit().putBoolean(ALWAYS_SHOW_FULLSCREEN, alwaysShowFullscreen).apply()

    var cachedRecentCalls: String
        get() = prefs.getString("cached_recent_calls", "") ?: ""
        set(value) = prefs.edit().putString("cached_recent_calls", value).apply()

    var defaultDialerPromptDismissed: Boolean
        get() = prefs.getBoolean(DEFAULT_DIALER_PROMPT_DISMISSED, false)
        set(value) = prefs.edit().putBoolean(DEFAULT_DIALER_PROMPT_DISMISSED, value).apply()

    var runtimePermissionsRequestedOnce: Boolean
        get() = prefs.getBoolean("phonexa_perms_requested_once", false)
        set(value) = prefs.edit().putBoolean("phonexa_perms_requested_once", value).apply()

    var assistantModeName: String
        get() = prefs.getString("phonexa_assistant_mode", "BUSY") ?: "BUSY"
        set(value) = prefs.edit().putString("phonexa_assistant_mode", value).apply()

    var activeModeExpiresAtMs: Long
        get() = prefs.getLong("callpilot_active_mode_expires_at_ms", 0L)
        set(value) = prefs.edit().putLong("callpilot_active_mode_expires_at_ms", value).apply()

    var activeModeRevertToName: String
        get() = prefs.getString("callpilot_active_mode_revert_to", "OFF") ?: "OFF"
        set(value) = prefs.edit().putString("callpilot_active_mode_revert_to", value).apply()

    var scheduledModesJson: String
        get() = prefs.getString("callpilot_scheduled_modes_json", "") ?: ""
        set(value) = prefs.edit().putString("callpilot_scheduled_modes_json", value).apply()

    var maxRingtoneVolumeIncoming: Boolean
        get() = prefs.getBoolean(MAX_RINGTONE_VOLUME_INCOMING, false)
        set(maxRingtoneVolumeIncoming) = prefs.edit().putBoolean(MAX_RINGTONE_VOLUME_INCOMING, maxRingtoneVolumeIncoming).apply()

    var previousRingtoneVolume: Int
        get() = prefs.getInt(PREVIOUS_RINGTONE_VOLUME, -1)
        set(previousRingtoneVolume) = prefs.edit().putInt(PREVIOUS_RINGTONE_VOLUME, previousRingtoneVolume).apply()

    var isRingtoneVolumeBoosted: Boolean
        get() = prefs.getBoolean(IS_RINGTONE_VOLUME_BOOSTED, false)
        set(isRingtoneVolumeBoosted) = prefs.edit().putBoolean(IS_RINGTONE_VOLUME_BOOSTED, isRingtoneVolumeBoosted).apply()

    var useCustomContactNameFormat: Boolean
        get() = prefs.getBoolean(com.callpilot.phone.extensions.USE_CUSTOM_CONTACT_NAME_FORMAT, false)
        set(useCustomContactNameFormat) = prefs.edit().putBoolean(com.callpilot.phone.extensions.USE_CUSTOM_CONTACT_NAME_FORMAT, useCustomContactNameFormat).apply()

    var customContactNameFormat: Int
        get() = prefs.getInt(com.callpilot.phone.extensions.CUSTOM_CONTACT_NAME_FORMAT, com.callpilot.phone.extensions.FORMAT_FIRST_SURNAME)
        set(customContactNameFormat) = prefs.edit().putInt(com.callpilot.phone.extensions.CUSTOM_CONTACT_NAME_FORMAT, customContactNameFormat).apply()

    var vibrateOnConnect: Boolean
        get() = prefs.getBoolean("vibrate_on_connect", true)
        set(value) = prefs.edit().putBoolean("vibrate_on_connect", value).apply()

    var vibrateOnDisconnect: Boolean
        get() = prefs.getBoolean("vibrate_on_disconnect", true)
        set(value) = prefs.edit().putBoolean("vibrate_on_disconnect", value).apply()

    var callVolumeHeartbeat: Boolean
        get() = prefs.getBoolean("call_volume_heartbeat", true)
        set(value) = prefs.edit().putBoolean("call_volume_heartbeat", value).apply()

    var avatarShape: Int
        get() = prefs.getInt("avatar_shape", 0)
        set(value) = prefs.edit().putInt("avatar_shape", value).apply()

    var colorfulAvatars: Boolean
        get() = prefs.getBoolean("colorful_avatars", true)
        set(value) = prefs.edit().putBoolean("colorful_avatars", value).apply()

    var gradientAvatars: Boolean
        get() = prefs.getBoolean("gradient_avatars", false)
        set(value) = prefs.edit().putBoolean("gradient_avatars", value).apply()

    var showPictures: Boolean
        get() = prefs.getBoolean("show_pictures", true)
        set(value) = prefs.edit().putBoolean("show_pictures", value).apply()

    // Empty name and type mean device-local storage.
    var defaultContactAccountName: String
        get() = prefs.getString(DEFAULT_CONTACT_ACCOUNT_NAME, "") ?: ""
        set(value) = prefs.edit().putString(DEFAULT_CONTACT_ACCOUNT_NAME, value).apply()

    var defaultContactAccountType: String
        get() = prefs.getString(DEFAULT_CONTACT_ACCOUNT_TYPE, "") ?: ""
        set(value) = prefs.edit().putString(DEFAULT_CONTACT_ACCOUNT_TYPE, value).apply()

    // False until the user picks an account in Settings; the empty default alone cannot tell
    // "chose device storage" apart from "never chose".
    val hasDefaultContactAccount: Boolean
        get() = prefs.contains(DEFAULT_CONTACT_ACCOUNT_TYPE)

    var rememberedGoogleAccounts: Set<String>
        get() = prefs.getStringSet(REMEMBERED_GOOGLE_ACCOUNTS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(REMEMBERED_GOOGLE_ACCOUNTS, value.toSet()).apply()

    var customContactCategories: Set<String>
        get() = prefs.getStringSet("phonexa_custom_contact_categories", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("phonexa_custom_contact_categories", value.toSet()).apply()

    var block140Telemarketers: Boolean
        get() = prefs.getBoolean(BLOCK_140_TELEMARKETERS, false)
        set(value) = prefs.edit().putBoolean(BLOCK_140_TELEMARKETERS, value).apply()

    var showHomeActionInbox: Boolean
        get() = prefs.getBoolean(SHOW_HOME_ACTION_INBOX, true)
        set(value) = prefs.edit().putBoolean(SHOW_HOME_ACTION_INBOX, value).apply()

    var showHomeFavorites: Boolean
        get() = prefs.getBoolean(SHOW_HOME_FAVORITES, true)
        set(value) = prefs.edit().putBoolean(SHOW_HOME_FAVORITES, value).apply()

    var showJarvisModeBar: Boolean
        get() = prefs.getBoolean(SHOW_JARVIS_MODE_BAR, true)
        set(value) = prefs.edit().putBoolean(SHOW_JARVIS_MODE_BAR, value).apply()

    fun getContactCustomBackground(contactId: Long): String? {
        return prefs.getString("contact_custom_bg_$contactId", null)
    }

    fun setContactCustomBackground(contactId: Long, uriString: String?) {
        if (uriString.isNullOrEmpty()) {
            prefs.edit().remove("contact_custom_bg_$contactId").apply()
        } else {
            prefs.edit().putString("contact_custom_bg_$contactId", uriString).apply()
        }
    }
}
