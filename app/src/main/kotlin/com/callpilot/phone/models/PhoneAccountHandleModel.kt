package com.callpilot.phone.models

import android.content.ComponentName
import android.telecom.PhoneAccountHandle

data class PhoneAccountHandleModel(
    val packageName: String,
    val className: String,
    val id: String
) {
    fun isValid(): Boolean = packageName.isNotBlank() && className.isNotBlank() && id.isNotBlank()

    fun toPhoneAccountHandleOrNull(): PhoneAccountHandle? {
        if (!isValid()) return null
        return PhoneAccountHandle(ComponentName(packageName, className), id)
    }

    fun toPhoneAccountHandle(): PhoneAccountHandle {
        require(isValid()) { "Invalid PhoneAccountHandleModel: blank packageName/className/id" }
        return PhoneAccountHandle(
            ComponentName(packageName, className), id
        )
    }
}
