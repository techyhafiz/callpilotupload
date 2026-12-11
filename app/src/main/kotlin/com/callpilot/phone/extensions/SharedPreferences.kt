package com.callpilot.phone.extensions

import android.content.SharedPreferences
import android.telecom.PhoneAccountHandle
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.callpilot.phone.models.PhoneAccountHandleModel

@PublishedApi
internal val sharedPrefsGson = Gson()

fun SharedPreferences.Editor.putPhoneAccountHandle(
    key: String,
    parcelable: PhoneAccountHandle
): SharedPreferences.Editor {
    val componentName = parcelable.componentName
    val myPhoneAccountHandleModel = PhoneAccountHandleModel(
        componentName.packageName, componentName.className, parcelable.id
    )
    val json = sharedPrefsGson.toJson(myPhoneAccountHandleModel)
    return putString(key, json)
}

inline fun <reified T : PhoneAccountHandleModel?> SharedPreferences.getPhoneAccountHandleModel(
    key: String,
    default: T
): T {
    val json = getString(key, null)
    return try {
        if (json != null) {
            val parsed = sharedPrefsGson.fromJson(json, T::class.java)
            if (parsed != null && parsed.isValid()) parsed else default
        } else {
            default
        }
    } catch (_: JsonSyntaxException) {
        default
    }
}
