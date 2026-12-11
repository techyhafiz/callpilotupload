package com.callpilot.phone.ai

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.extensions.safeExtractTelNumber

/**
 * Fires exact-scheduled outbound AI calls when the alarm triggers.
 */
class ScheduledAiCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ScheduledAiCallScheduler.ACTION_TRIGGER_SCHEDULED_AI_CALL) return
        val callId = intent.getLongExtra(ScheduledAiCallScheduler.EXTRA_SCHEDULED_CALL_ID, -1L)
        if (callId <= 0L) return

        val appCtx = context.applicationContext
        val pm = appCtx.getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phonexa:scheduled_ai_call")?.apply {
                setReferenceCounted(false)
                acquire(12_000L)
            }
        }.getOrNull()

        try {
            triggerScheduledCall(appCtx, callId)
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "phonexa_scheduled_calls"

        @SuppressLint("MissingPermission")
        fun triggerScheduledCall(context: Context, callId: Long): Boolean {
            val appCtx = context.applicationContext
            AiVaultStore.ensureLoaded(appCtx)
            val scheduled = AiVaultStore.getScheduledCall(appCtx, callId) ?: return false
            if (scheduled.status != ScheduledCallStatus.PENDING &&
                scheduled.status != ScheduledCallStatus.FAILED
            ) {
                return false
            }

            val cleanNum = safeExtractTelNumber(scheduled.phoneNumber)
            if (cleanNum.isBlank()) {
                AiVaultStore.updateScheduledCallStatus(
                    appCtx,
                    callId,
                    ScheduledCallStatus.FAILED,
                    "Missing valid phone number",
                )
                return false
            }

            val hasCallPerm = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.CALL_PHONE,
            ) == PackageManager.PERMISSION_GRANTED
            val isDefaultDialer = isAppDefaultDialer(appCtx)
            if (!hasCallPerm || !isDefaultDialer) {
                AiVaultStore.updateScheduledCallStatus(
                    appCtx,
                    callId,
                    ScheduledCallStatus.FAILED,
                    "Tap notification to place call (permission/default dialer needed)",
                )
                postFallbackNotification(appCtx, scheduled)
                return false
            }

            val armed = AiCallSessionManager.armOutboundAiCall(
                context = appCtx,
                phoneNumber = cleanNum,
                recipientName = scheduled.recipientName,
                objective = scheduled.objective,
                preset = scheduled.preset,
                scheduledCallId = scheduled.id,
            )
            if (!armed) {
                AiVaultStore.updateScheduledCallStatus(
                    appCtx,
                    callId,
                    ScheduledCallStatus.FAILED,
                    "Add GEMINI_API_KEY in Settings → AI Engines first",
                )
                postFallbackNotification(appCtx, scheduled)
                return false
            }

            AiVaultStore.updateScheduledCallStatus(
                appCtx,
                callId,
                ScheduledCallStatus.TRIGGERED,
                "Placing scheduled AI call...",
            )

            return try {
                AiCallForegroundService.startForCall(
                    appCtx,
                    "Scheduled AI Call",
                    "${scheduled.recipientName}: ${scheduled.objective}",
                )
                val tm = appCtx.getSystemService(TelecomManager::class.java)
                    ?: throw IllegalStateException("TelecomManager unavailable")
                val extras = Bundle().apply {
                    if (ContextCompat.checkSelfPermission(
                            appCtx,
                            Manifest.permission.READ_PHONE_STATE,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        val handle = runCatching {
                            tm.getDefaultOutgoingPhoneAccount("tel")
                                ?: tm.callCapablePhoneAccounts.firstOrNull()
                        }.getOrNull()
                        if (handle != null) {
                            putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                        }
                    }
                    putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_AUDIO_ONLY)
                    putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, false)
                }
                tm.placeCall(Uri.fromParts("tel", cleanNum, null), extras)
                true
            } catch (t: Throwable) {
                AiCallSessionManager.stopCallSession(appCtx)
                AiVaultStore.updateScheduledCallStatus(
                    appCtx,
                    callId,
                    ScheduledCallStatus.FAILED,
                    t.message ?: "Tap notification to place call",
                )
                postFallbackNotification(appCtx, scheduled)
                false
            }
        }

        private fun isAppDefaultDialer(context: Context): Boolean {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rm = context.getSystemService(RoleManager::class.java)
                    rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER)
                } else {
                    context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName
                }
            }.getOrDefault(false)
        }

        private fun postFallbackNotification(context: Context, call: ScheduledAiCall) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Scheduled AI Calls",
                        NotificationManager.IMPORTANCE_HIGH,
                    ),
                )
            }
            val tapIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(ScheduledAiCallScheduler.EXTRA_TRIGGER_SCHEDULED_CALL_ID, call.id)
            }
            val pi = PendingIntent.getActivity(
                context,
                ((call.id and 0x0FFFFFFF).toInt()) + 900_000,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_phone_vector)
                .setContentTitle("Scheduled AI Call Ready: ${call.recipientName}")
                .setContentText("Tap to place AI call: ${call.objective}")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .addAction(R.drawable.ic_phone_vector, "Place AI Call Now", pi)
                .build()
            nm.notify(((call.id and 0x0FFFFFFF).toInt()) + 50_000, notif)
        }
    }
}
