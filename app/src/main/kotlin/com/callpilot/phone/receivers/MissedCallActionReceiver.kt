package com.callpilot.phone.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import com.callpilot.phone.extensions.clearMissedCalls
import com.callpilot.phone.helpers.MissedCallNotifier
import org.fossify.commons.helpers.ensureBackgroundThread

class MissedCallActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_CALL_BACK = "com.callpilot.phone.ACTION_CALL_BACK"
        const val EXTRA_PHONE_NUMBER = "extra_phone_number"
        const val ACTION_DISMISS = "com.callpilot.phone.ACTION_DISMISS_MISSED_CALLS"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_DISMISS) {
            val pendingResult = goAsync()
            ensureBackgroundThread {
                try {
                    context.clearMissedCalls()
                } finally {
                    pendingResult?.finish()
                }
            }
            return
        }

        val number = intent.getStringExtra(EXTRA_PHONE_NUMBER)?.takeIf { it.isNotBlank() } ?: return

        if (intent.action == ACTION_CALL_BACK) {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val telUri = Uri.fromParts("tel", number, null)
            var placed = false
            try {
                if (telecomManager != null) {
                    telecomManager.placeCall(telUri, android.os.Bundle())
                    placed = true
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
            if (!placed) {
                runCatching {
                    val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(dialIntent)
                }
            }
            MissedCallNotifier.cancelMissedCallNotification(context)
            val pendingResult = goAsync()
            ensureBackgroundThread {
                try {
                    context.clearMissedCalls()
                } finally {
                    pendingResult?.finish()
                }
            }
        }
    }
}
