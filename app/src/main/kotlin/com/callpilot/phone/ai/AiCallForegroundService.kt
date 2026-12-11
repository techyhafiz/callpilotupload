package com.callpilot.phone.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.CallActivity
import com.callpilot.phone.activities.MainActivity
import com.callpilot.phone.activities.SelfCallActivity

/**
 * Keeps Phonexa's AI audio pipeline and WebSocket sessions alive cleanly on Android 14–16
 * using `FOREGROUND_SERVICE_TYPE_PHONE_CALL` during active calls or
 * `FOREGROUND_SERVICE_TYPE_MICROPHONE` during active foreground Mic test / Self Call sessions.
 */
class AiCallForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "phonexa_ai_call_channel"
        private const val NOTIF_ID = 42081
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_BODY = "extra_body"
        private const val EXTRA_MIC_MODE = "extra_mic_mode"
        private const val EXTRA_SELF_CALL = "extra_self_call"
        private const val ACTION_END_SELF_CALL = "com.callpilot.phone.action.END_SELF_CALL"

        fun startForCall(context: Context, title: String, body: String) {
            val intent = Intent(context, AiCallForegroundService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_BODY, body)
                .putExtra(EXTRA_MIC_MODE, false)
                .putExtra(EXTRA_SELF_CALL, false)
            runCatching { context.startForegroundService(intent) }
        }

        fun startForMicTest(context: Context, title: String, body: String) {
            val intent = Intent(context, AiCallForegroundService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_BODY, body)
                .putExtra(EXTRA_MIC_MODE, true)
                .putExtra(EXTRA_SELF_CALL, false)
            runCatching { context.startForegroundService(intent) }
        }

        fun startForSelfCall(context: Context, title: String, body: String) {
            val intent = Intent(context, AiCallForegroundService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_BODY, body)
                .putExtra(EXTRA_MIC_MODE, true)
                .putExtra(EXTRA_SELF_CALL, true)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, AiCallForegroundService::class.java)) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_SELF_CALL) {
            AiCallSessionManager.stopSelfCall(applicationContext)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "CallPilot AI Active"
        val body = intent?.getStringExtra(EXTRA_BODY) ?: "Handling call audio"
        val isMic = intent?.getBooleanExtra(EXTRA_MIC_MODE, false) ?: false
        val isSelfCall = intent?.getBooleanExtra(EXTRA_SELF_CALL, false) ?: false

        val targetActivity = when {
            isSelfCall -> SelfCallActivity::class.java
            isMic -> MainActivity::class.java
            else -> CallActivity::class.java
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, targetActivity).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_vector)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setContentIntent(pi)

        if (isSelfCall) {
            val endPi = PendingIntent.getService(
                this,
                1,
                Intent(this, AiCallForegroundService::class.java).setAction(ACTION_END_SELF_CALL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(R.drawable.ic_phone_vector, "End Call", endPi)
        }

        val notification: Notification = builder.build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgsType = if (isMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            }
            startForeground(NOTIF_ID, notification, fgsType)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (AiCallSessionManager.state.value.isSelfCall) {
            AiCallSessionManager.stopSelfCall(applicationContext)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "CallPilot AI Call Assistant",
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(ch)
        }
    }
}
