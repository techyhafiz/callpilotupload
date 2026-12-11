package com.callpilot.phone.helpers

import android.content.Context
import android.media.AudioManager
import android.media.AudioManager.STREAM_DTMF
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class ToneGeneratorHelper(context: Context, private val minToneLengthMs: Long) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var toneGenerator: ToneGenerator? = try {
        ToneGenerator(DIAL_TONE_STREAM_TYPE, TONE_RELATIVE_VOLUME)
    } catch (_: Exception) {
        null
    }

    private var toneStartTimeMs = 0L
    private var stopToneRunnable: Runnable? = null

    private fun isSilent(): Boolean {
        return audioManager.ringerMode in arrayOf(
            AudioManager.RINGER_MODE_SILENT,
            AudioManager.RINGER_MODE_VIBRATE,
        )
    }

    /**
     * Plays a brief fixed-duration DTMF tone on tap so native audio stops cleanly
     * after [durationMs] without leaving a continuous beep playing.
     */
    fun playShortTone(char: Char, durationMs: Int = minToneLengthMs.toInt().coerceIn(70, 140)) {
        val tone = charToTone[char] ?: -1
        if (tone == -1 || isSilent()) return
        cancelPendingStop()
        toneStartTimeMs = SystemClock.elapsedRealtime()
        try {
            toneGenerator?.stopTone()
            toneGenerator?.startTone(tone, durationMs)
        } catch (_: Exception) {
        }
    }

    fun startTone(char: Char) {
        cancelPendingStop()
        toneStartTimeMs = SystemClock.elapsedRealtime()
        startTone(charToTone[char] ?: -1)
    }

    private fun startTone(tone: Int) {
        if (tone != -1 && !isSilent()) {
            try {
                toneGenerator?.stopTone()
                toneGenerator?.startTone(tone)
            } catch (_: Exception) {
            }
        }
    }

    private fun cancelPendingStop() {
        stopToneRunnable?.let { mainHandler.removeCallbacks(it) }
        stopToneRunnable = null
    }

    fun stopTone() {
        cancelPendingStop()
        val timeSinceStartMs = SystemClock.elapsedRealtime() - toneStartTimeMs
        if (timeSinceStartMs < minToneLengthMs) {
            val stopTask = Runnable {
                stopToneRunnable = null
                try {
                    toneGenerator?.stopTone()
                } catch (_: Exception) {
                }
            }
            stopToneRunnable = stopTask
            mainHandler.postDelayed(stopTask, minToneLengthMs - timeSinceStartMs)
        } else {
            try {
                toneGenerator?.stopTone()
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        cancelPendingStop()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: Exception) {
        } finally {
            toneGenerator = null
        }
    }

    companion object {
        const val TONE_RELATIVE_VOLUME = 80 // The DTMF tone volume relative to other sounds in the stream
        const val DIAL_TONE_STREAM_TYPE = STREAM_DTMF

        private val charToTone = HashMap<Char, Int>().apply {
            put('0', ToneGenerator.TONE_DTMF_0)
            put('1', ToneGenerator.TONE_DTMF_1)
            put('2', ToneGenerator.TONE_DTMF_2)
            put('3', ToneGenerator.TONE_DTMF_3)
            put('4', ToneGenerator.TONE_DTMF_4)
            put('5', ToneGenerator.TONE_DTMF_5)
            put('6', ToneGenerator.TONE_DTMF_6)
            put('7', ToneGenerator.TONE_DTMF_7)
            put('8', ToneGenerator.TONE_DTMF_8)
            put('9', ToneGenerator.TONE_DTMF_9)
            put('#', ToneGenerator.TONE_DTMF_P)
            put('*', ToneGenerator.TONE_DTMF_S)
        }
    }
}
