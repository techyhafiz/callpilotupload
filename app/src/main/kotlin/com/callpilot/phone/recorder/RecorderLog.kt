package com.callpilot.phone.recorder

import android.util.Log

/**
 * Minimal logger for the recorder package, matching the call shape of ShizuCallRecorder's AppLogger
 * (used by the code adapted from it). Writes to logcat only; works in both the app process and the
 * Shizuku shell process. Never logs phone numbers.
 */
object RecorderLog {
    private const val TAG = "PhonexaRecorder"

    fun v(message: String, t: Throwable? = null) { runCatching { Log.v(TAG, message, t) } }
    fun d(message: String, t: Throwable? = null) { runCatching { Log.d(TAG, message, t) } }
    fun i(message: String, t: Throwable? = null) { runCatching { Log.i(TAG, message, t) } }
    fun w(message: String, t: Throwable? = null) { runCatching { Log.w(TAG, message, t) } }
    fun e(message: String, t: Throwable? = null) { runCatching { Log.e(TAG, message, t) } }
}
