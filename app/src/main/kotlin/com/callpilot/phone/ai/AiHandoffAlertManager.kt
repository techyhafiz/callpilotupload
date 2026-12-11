package com.callpilot.phone.ai

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.CallActivity
import com.callpilot.phone.activities.SelfCallActivity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rings and vibrates the owner's handset when Jarvis triggers an urgent `handoff_to_user`
 * (when allowed by the active mode), and posts a high-priority full-screen takeover alert.
 */
@SuppressLint("StaticFieldLeak")
object AiHandoffAlertManager {

    private const val CHANNEL_ID = "phonexa_ai_handoff_alert"
    private const val NOTIF_ID = 42082

    private val alerting = AtomicBoolean(false)

    @Volatile
    private var ringtonePlayer: MediaPlayer? = null

    @Volatile
    private var fallbackRingtone: Ringtone? = null

    @Volatile
    private var activeVibrator: Vibrator? = null

    fun startAlert(
        context: Context,
        callerDisplay: String,
        reason: String,
        isSelfCall: Boolean,
    ) {
        val appCtx = context.applicationContext
        stopAlert(appCtx)
        alerting.set(true)

        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            startRingtoneAudio(appCtx)
        }
        if (ringerMode != AudioManager.RINGER_MODE_SILENT) {
            startVibration(appCtx)
        }
        postTakeoverNotificationAndLaunch(
            appCtx = appCtx,
            callerDisplay = callerDisplay,
            reason = reason,
            isSelfCall = isSelfCall,
        )
    }

    fun stopAlert(context: Context) {
        alerting.set(false)
        val appCtx = context.applicationContext

        runCatching {
            ringtonePlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        ringtonePlayer = null

        runCatching { fallbackRingtone?.stop() }
        fallbackRingtone = null

        runCatching { activeVibrator?.cancel() }
        activeVibrator = null

        runCatching {
            appCtx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        }
    }

    private fun startRingtoneAudio(appCtx: Context) {
        val ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return

        val mpOk = runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            mp.setDataSource(appCtx, ringUri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            ringtonePlayer = mp
            true
        }.getOrDefault(false)

        if (!mpOk) {
            runCatching {
                val rt = RingtoneManager.getRingtone(appCtx, ringUri)
                rt?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                rt?.play()
                fallbackRingtone = rt
            }
        }
    }

    private fun startVibration(appCtx: Context) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appCtx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vib.hasVibrator()) return
            activeVibrator = vib
            val pattern = longArrayOf(0L, 650L, 450L)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_RINGTONE)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(
                    effect,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
            }
        }
    }

    private fun postTakeoverNotificationAndLaunch(
        appCtx: Context,
        callerDisplay: String,
        reason: String,
        isSelfCall: Boolean,
    ) {
        val targetCls = if (isSelfCall) SelfCallActivity::class.java else CallActivity::class.java
        val launchIntent = Intent(appCtx, targetCls).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
            )
        }

        val nm = appCtx.getSystemService(NotificationManager::class.java)
        if (nm != null) {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Urgent AI Handoff Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Rings when your AI assistant needs you to take over an urgent call"
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(ch)
            }
            val pi = PendingIntent.getActivity(
                appCtx,
                NOTIF_ID,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_phone_vector)
                .setContentTitle("Urgent Call Handoff • $callerDisplay")
                .setContentText(reason.ifBlank { "Caller urgently requested to speak with you" })
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .build()
            runCatching { nm.notify(NOTIF_ID, notif) }
        }

        runCatching { appCtx.startActivity(launchIntent) }
    }
}
