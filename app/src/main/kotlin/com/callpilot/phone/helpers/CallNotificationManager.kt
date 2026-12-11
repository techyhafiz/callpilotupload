package com.callpilot.phone.helpers

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.IconCompat
import com.callpilot.phone.R
import com.callpilot.phone.activities.CallActivity
import com.callpilot.phone.extensions.getStateCompat
import com.callpilot.phone.extensions.isOutgoing
import com.callpilot.phone.models.AudioRoute
import com.callpilot.phone.models.CallContact
import com.callpilot.phone.receivers.CallActionReceiver
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.setText
import org.fossify.commons.extensions.setVisibleIf
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class CallNotificationManager(private val context: Context) {
    companion object {
        private const val CALL_NOTIFICATION_ID = 42
        private const val OPEN_APP_CODE = 100
        private const val ACCEPT_CALL_CODE = 1
        private const val DECLINE_CALL_CODE = 2
        private const val MUTE_CALL_CODE = 3
        private const val SPEAKER_CALL_CODE = 4
        private const val DISMISS_CALL_CODE = 5
        private const val END_CALL_CODE = 6
        @Volatile
        private var postedFullScreenIntentCallKey: String? = null

        const val EXTRA_CALL_KEY = "com.callpilot.phone.extra.CALL_KEY"
        private const val MIN_POST_INTERVAL_MS = 300L

        private data class CachedContactSnapshot(
            val handle: String,
            val contact: CallContact,
            val avatar: Bitmap?,
        )

        fun getCallKey(call: Call): String {
            val handle = call.details?.handle?.toString().orEmpty()
            return "$handle#${System.identityHashCode(call)}"
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastPostUptime = 0L
    private var lastPostedSignature: String? = null
    private var pendingPost: Runnable? = null

    private val notificationManager = context.notificationManager
    private val callContactAvatarHelper = CallContactAvatarHelper(context)
    private val currentSessionToken = AtomicLong(0L)
    @Volatile
    private var cachedContactSnapshot: CachedContactSnapshot? = null
    private val createdChannels = ConcurrentHashMap.newKeySet<String>()

    @SuppressLint("NewApi")
    fun setupNotification(lowPriority: Boolean = false) {
        val activeOrHeldCall = CallManager.getActiveCall() ?: CallManager.getHeldCall()
        val ringingCall = CallManager.getRingingCall()
        // Prioritize ringing call so call-waiting exposes Accept/Decline actions in the shade
        val targetCall = ringingCall ?: activeOrHeldCall ?: CallManager.getPrimaryCall()
        if (targetCall == null) {
            cancelNotification()
            return
        }

        val callState = targetCall.getStateCompat()
        if (callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING || CallManager.getPhoneState() == NoCall) {
            cancelNotification()
            return
        }

        val token = currentSessionToken.incrementAndGet()
        val currentHandle = targetCall.details?.handle?.toString().orEmpty()
        val snapshot = cachedContactSnapshot
        val initialContact = if (
            snapshot != null &&
            snapshot.handle == currentHandle &&
            snapshot.contact.name != snapshot.contact.number
        ) {
            snapshot.contact
        } else {
            getFastCallContact(context, targetCall)
        }
        val initialAvatar = if (snapshot?.handle == currentHandle) snapshot.avatar else null

        postNotificationInternal(targetCall, initialContact, initialAvatar, lowPriority, token)

        getCallContact(context.applicationContext, targetCall) { callContact ->
            val callContactAvatar = callContactAvatarHelper.getCallContactAvatar(callContact)
            if (token == currentSessionToken.get()) {
                cachedContactSnapshot = CachedContactSnapshot(currentHandle, callContact, callContactAvatar)
            }
            postNotificationInternal(targetCall, callContact, callContactAvatar, lowPriority, token)
        }
    }

    @SuppressLint("NewApi")
    private fun postNotificationInternal(
        targetCall: Call,
        callContact: CallContact,
        callContactAvatar: Bitmap?,
        lowPriority: Boolean,
        token: Long
    ) {
        if (token != currentSessionToken.get()) return
        if (CallManager.getPhoneState() == NoCall) return

        val activeOrHeldCall = CallManager.getActiveCall() ?: CallManager.getHeldCall()
        val callState = targetCall.getStateCompat()
        if (callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING) return

        val callKey = getCallKey(targetCall)
        if (callState != Call.STATE_RINGING && postedFullScreenIntentCallKey == callKey) {
            postedFullScreenIntentCallKey = null
        }

        val isHighPriority = callState == Call.STATE_RINGING && activeOrHeldCall == null && !lowPriority
        val canFsi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager.canUseFullScreenIntent()
        } else {
            true
        }
        val shouldAttachFsi = isHighPriority && canFsi && postedFullScreenIntentCallKey != callKey && !CallActivity.isInForeground
        val channelId = if (isHighPriority) "simple_dialer_call_high_priority" else "simple_dialer_call"
        createNotificationChannel(isHighPriority, channelId)

        val openAppIntent = CallActivity.getStartIntent(context)
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            OPEN_APP_CODE,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionIntent(action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, CallActionReceiver::class.java).apply {
                this.action = action
                setPackage(context.packageName)
                putExtra(EXTRA_CALL_KEY, callKey)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val isRinging = callState == Call.STATE_RINGING
        // Use direct Activity PendingIntent for Answer to comply with Android 12+ notification trampoline ban
        val acceptActivityIntent = CallActivity.getStartIntent(context).apply {
            putExtra(CallActivity.EXTRA_ACCEPT_CALL, true)
            putExtra(EXTRA_CALL_KEY, callKey)
        }
        val acceptPendingIntent = PendingIntent.getActivity(
            context,
            ACCEPT_CALL_CODE,
            acceptActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declineOrEndPendingIntent = if (isRinging) actionIntent(DECLINE_CALL, DECLINE_CALL_CODE) else actionIntent(END_CALL, END_CALL_CODE)
        val mutePendingIntent = actionIntent(TOGGLE_MUTE, MUTE_CALL_CODE)
        val speakerPendingIntent = actionIntent(TOGGLE_SPEAKER, SPEAKER_CALL_CODE)
        val deletePendingIntent = actionIntent(DISMISS_CALL_NOTIFICATION, DISMISS_CALL_CODE)

        var callerName = callContact.name.ifEmpty { context.getString(R.string.unknown_caller) }
        if (callContact.numberLabel.isNotEmpty()) {
            callerName += " • ${callContact.numberLabel}"
        }

        val contentTextId = when (callState) {
            Call.STATE_RINGING -> R.string.is_calling
            Call.STATE_DIALING, Call.STATE_CONNECTING -> R.string.dialing
            Call.STATE_DISCONNECTED -> R.string.call_ended
            Call.STATE_DISCONNECTING -> R.string.call_ending
            Call.STATE_HOLDING -> R.string.call_on_hold
            else -> R.string.ongoing_call
        }

        val isMuted = CallManager.isMicMuted()
        val currentRoute = CallManager.getCallAudioRoute()
        val isSpeakerOn = currentRoute == AudioRoute.SPEAKER

        val isOutgoing = targetCall.isOutgoing()
        val iconId = if (isOutgoing) {
            R.drawable.ic_call_made_notification
        } else {
            R.drawable.ic_call_received_notification
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val personBuilder = Person.Builder()
                .setName(callerName)
                .setImportant(true)
            if (callContactAvatar != null) {
                personBuilder.setIcon(IconCompat.createWithBitmap(callContactAvatar))
            }
            val person = personBuilder.build()

            val callStyle = if (isRinging) {
                NotificationCompat.CallStyle.forIncomingCall(person, declineOrEndPendingIntent, acceptPendingIntent)
            } else {
                NotificationCompat.CallStyle.forOngoingCall(person, declineOrEndPendingIntent)
            }

            val compatBuilder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(iconId)
                .setContentTitle(callerName)
                .setContentText(context.getString(contentTextId))
                .setContentIntent(openAppPendingIntent)
                .setDeleteIntent(deletePendingIntent)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(if (isHighPriority) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
                .setStyle(callStyle)
                .addPerson(person)
                .setUsesChronometer(callState == Call.STATE_ACTIVE)
                .setShowWhen(callState == Call.STATE_ACTIVE)

            val connectTime = targetCall.details?.connectTimeMillis ?: 0L
            if (callState == Call.STATE_ACTIVE && connectTime > 0L) {
                compatBuilder.setWhen(connectTime)
            }

            if (!isRinging && (callState == Call.STATE_ACTIVE || callState == Call.STATE_DIALING || callState == Call.STATE_CONNECTING || callState == Call.STATE_HOLDING)) {
                val muteLabel = context.getString(if (isMuted) R.string.unmute else R.string.mute)
                val supportedRoutes = CallManager.getSupportedAudioRoutes()
                val speakerLabel = if (isSpeakerOn) {
                    when {
                        supportedRoutes.contains(AudioRoute.BLUETOOTH) -> AudioRoute.BLUETOOTH.stringRes.let { context.getString(it) }
                        supportedRoutes.contains(AudioRoute.WIRED_HEADSET) -> context.getString(AudioRoute.WIRED_HEADSET.stringRes)
                        else -> context.getString(R.string.audio_route_earpiece)
                    }
                } else {
                    context.getString(R.string.audio_route_speaker)
                }
                compatBuilder.addAction(
                    if (isMuted) R.drawable.ic_microphone_off_vector else R.drawable.ic_microphone_vector,
                    muteLabel,
                    mutePendingIntent
                )
                compatBuilder.addAction(
                    if (currentRoute == AudioRoute.BLUETOOTH) R.drawable.ic_bluetooth_audio_vector else R.drawable.ic_volume_up_vector,
                    speakerLabel,
                    speakerPendingIntent
                )
            }

            if (shouldAttachFsi) {
                compatBuilder.setFullScreenIntent(openAppPendingIntent, true)
            }
            compatBuilder.build()
        } else {
            val collapsedView = RemoteViews(context.packageName, R.layout.call_notification).apply {
                setText(R.id.notification_caller_name, callerName)
                setText(R.id.notification_call_status, context.getString(contentTextId))
                setVisibleIf(R.id.notification_accept_call, isRinging)

                val isCallActiveOrDialing = callState == Call.STATE_ACTIVE ||
                    callState == Call.STATE_DIALING ||
                    callState == Call.STATE_CONNECTING ||
                    callState == Call.STATE_HOLDING
                setVisibleIf(R.id.notification_toggle_mute, isCallActiveOrDialing)
                setVisibleIf(R.id.notification_toggle_speaker, isCallActiveOrDialing)

                val speakerIcon = when (currentRoute) {
                    AudioRoute.WIRED_HEADSET -> R.drawable.ic_volume_down_vector
                    AudioRoute.BLUETOOTH -> R.drawable.ic_bluetooth_audio_vector
                    AudioRoute.EARPIECE -> R.drawable.ic_volume_down_vector
                    else -> R.drawable.ic_volume_up_vector
                }
                setImageViewResource(R.id.notification_toggle_speaker, speakerIcon)

                val activeColor = 0xFF004349.toInt()
                val inactiveColor = 0xFF6F797A.toInt()
                setInt(R.id.notification_toggle_mute, "setColorFilter", if (isMuted) activeColor else inactiveColor)
                setInt(R.id.notification_toggle_speaker, "setColorFilter", if (isSpeakerOn) activeColor else inactiveColor)

                setOnClickPendingIntent(R.id.notification_decline_call, declineOrEndPendingIntent)
                if (isRinging) {
                    setOnClickPendingIntent(R.id.notification_accept_call, acceptPendingIntent)
                }
                setOnClickPendingIntent(R.id.notification_toggle_mute, mutePendingIntent)
                setOnClickPendingIntent(R.id.notification_toggle_speaker, speakerPendingIntent)

                if (callContactAvatar != null) {
                    setImageViewBitmap(
                        R.id.notification_thumbnail,
                        callContactAvatar
                    )
                }
            }

            @Suppress("DEPRECATION")
            val builder = Notification.Builder(context, channelId)
                .setSmallIcon(iconId)
                .setContentIntent(openAppPendingIntent)
                .setDeleteIntent(deletePendingIntent)
                .setCategory(Notification.CATEGORY_CALL)
                .setCustomContentView(collapsedView)
                .setOngoing(true)
                .setUsesChronometer(callState == Call.STATE_ACTIVE)
                .setShowWhen(callState == Call.STATE_ACTIVE)
                .apply {
                    val connectTime = targetCall.details?.connectTimeMillis ?: 0L
                    if (callState == Call.STATE_ACTIVE && connectTime > 0L) setWhen(connectTime)
                }
                .setStyle(Notification.DecoratedCustomViewStyle())
                .setVisibility(Notification.VISIBILITY_PUBLIC)

            if (shouldAttachFsi) {
                builder.setFullScreenIntent(openAppPendingIntent, true)
            }
            builder.build()
        }

        if (token != currentSessionToken.get()) return
        if (targetCall.getStateCompat() != callState && CallManager.getState() != callState) return

        val signature = listOf(
            callKey, callState, channelId, callerName, contentTextId, isMuted, currentRoute,
            callContactAvatar?.let { System.identityHashCode(it) }, shouldAttachFsi,
            targetCall.details?.connectTimeMillis
        ).joinToString("|")
        schedulePost(notification, signature, token, fullScreenCallKey = if (shouldAttachFsi) callKey else null)
    }

    private fun schedulePost(notification: Notification, signature: String, token: Long, fullScreenCallKey: String?) {
        mainHandler.post {
            if (token != currentSessionToken.get() || signature == lastPostedSignature) return@post
            pendingPost?.let { mainHandler.removeCallbacks(it) }
            val post = Runnable {
                pendingPost = null
                if (token != currentSessionToken.get() || CallManager.getPhoneState() == NoCall) return@Runnable
                if (fullScreenCallKey != null) {
                    if (postedFullScreenIntentCallKey == fullScreenCallKey) {
                        notification.fullScreenIntent = null
                    } else {
                        postedFullScreenIntentCallKey = fullScreenCallKey
                    }
                }
                lastPostUptime = SystemClock.uptimeMillis()
                lastPostedSignature = signature
                publish(notification)
            }
            val wait = MIN_POST_INTERVAL_MS - (SystemClock.uptimeMillis() - lastPostUptime)
            if (wait <= 0L || (fullScreenCallKey != null && postedFullScreenIntentCallKey != fullScreenCallKey)) {
                post.run()
            } else {
                pendingPost = post
                mainHandler.postDelayed(post, wait)
            }
        }
    }

    private fun publish(notification: Notification) {
        val service = context as? Service
        if (service != null) {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            } else {
                0
            }
            try {
                ServiceCompat.startForeground(service, CALL_NOTIFICATION_ID, notification, fgsType)
            } catch (_: Exception) {
                try {
                    notificationManager.notify(CALL_NOTIFICATION_ID, notification)
                } catch (_: Exception) {
                }
            }
        } else {
            try {
                notificationManager.notify(CALL_NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
    }

    fun repostNotification() {
        mainHandler.post { lastPostedSignature = null }
        setupNotification()
    }

    fun createNotificationChannel(isHighPriority: Boolean, channelId: String) {
        if (createdChannels.contains(channelId)) return
        val name = if (isHighPriority) {
            context.getString(R.string.call_notification_channel_high_priority)
        } else {
            context.getString(R.string.call_notification_channel)
        }

        val importance = if (isHighPriority) IMPORTANCE_HIGH else IMPORTANCE_DEFAULT
        try {
            NotificationChannel(channelId, name, importance).apply {
                setSound(null, null)
                notificationManager.createNotificationChannel(this)
            }
            createdChannels.add(channelId)
        } catch (_: Exception) {
        }
    }

    fun cancelNotification() {
        currentSessionToken.incrementAndGet()
        mainHandler.post {
            pendingPost?.let { mainHandler.removeCallbacks(it) }
            pendingPost = null
            lastPostedSignature = null
        }
        cachedContactSnapshot = null
        postedFullScreenIntentCallKey = null
        val service = context as? Service
        if (service != null) {
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        try {
            notificationManager.cancel(CALL_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
