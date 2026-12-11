package com.callpilot.phone.helpers

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class CallAudioLevelState(
    val amplitude: Float = 0f,
    val streamVolumeFraction: Float = 0.6f,
    val hasLiveAcousticSignal: Boolean = false,
)

/**
 * Monitors live in-call volume and output mix waveform for the ongoing-call heartbeat rings.
 *
 * Uses read-only `Visualizer(0)` (when `RECORD_AUDIO` is granted) and `STREAM_VOICE_CALL` volume
 * changes without opening an `AudioRecord`, so cellular Telecom audio is never disrupted.
 */
class CallAudioLevelMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(CallAudioLevelState())
    val state: StateFlow<CallAudioLevelState> = _state.asStateFlow()

    private val running = AtomicBoolean(false)

    @Volatile
    private var visualizer: Visualizer? = null

    @Volatile
    private var volumeReceiver: BroadcastReceiver? = null

    @Volatile
    private var lastNonZeroAcousticMs = 0L

    fun start() {
        refreshStreamVolume()
        if (!running.compareAndSet(false, true)) return

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refreshStreamVolume()
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                ContextCompat.RECEIVER_EXPORTED,
            )
            volumeReceiver = receiver
        }

        val hasRecordAudio = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasRecordAudio) return

        runCatching {
            val vis = Visualizer(0)
            val captureRange = Visualizer.getCaptureSizeRange()
            val captureSize = captureRange.getOrElse(0) { 128 }.coerceAtLeast(128)
            vis.captureSize = captureSize
            val rate = (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1000)
            vis.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int,
                    ) {
                        if (!running.get() || waveform == null || waveform.isEmpty()) return
                        val level = computeNormalizedWaveformRms(waveform)
                        val now = SystemClock.elapsedRealtime()
                        if (level > 0.015f) {
                            lastNonZeroAcousticMs = now
                        }
                        val live = (now - lastNonZeroAcousticMs) <= 2500L
                        _state.update { cur ->
                            val smoothed = if (level >= cur.amplitude) {
                                cur.amplitude * 0.35f + level * 0.65f
                            } else {
                                cur.amplitude * 0.72f + level * 0.28f
                            }
                            cur.copy(
                                amplitude = smoothed.coerceIn(0f, 1f),
                                hasLiveAcousticSignal = live,
                            )
                        }
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int,
                    ) = Unit
                },
                rate,
                true,
                false,
            )
            vis.enabled = true
            visualizer = vis
        }.onFailure {
            runCatching { visualizer?.release() }
            visualizer = null
        }
    }

    fun refreshStreamVolume() {
        runCatching {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL).coerceIn(0, max)
            val fraction = (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
            _state.update { it.copy(streamVolumeFraction = fraction) }
        }
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        volumeReceiver?.let { rec ->
            runCatching { appContext.unregisterReceiver(rec) }
        }
        volumeReceiver = null

        visualizer?.let { vis ->
            runCatching { vis.enabled = false }
            runCatching { vis.release() }
        }
        visualizer = null
        lastNonZeroAcousticMs = 0L

        if (wasRunning || _state.value.amplitude != 0f || _state.value.hasLiveAcousticSignal) {
            _state.update { it.copy(amplitude = 0f, hasLiveAcousticSignal = false) }
        }
    }

    companion object {
        fun computeNormalizedWaveformRms(unsignedPcm8: ByteArray): Float {
            if (unsignedPcm8.isEmpty()) return 0f
            var sumSq = 0.0
            for (b in unsignedPcm8) {
                val centered = ((b.toInt() and 0xFF) - 128) / 128.0
                sumSq += centered * centered
            }
            val rms = sqrt(sumSq / unsignedPcm8.size).toFloat()
            if (rms < 0.015f) return 0f
            return (rms * 3.2f).coerceIn(0f, 1f)
        }

        fun computeNormalizedPcm16Rms(pcm16Le: ByteArray): Float {
            val sampleCount = pcm16Le.size / 2
            if (sampleCount <= 0) return 0f
            var sumSq = 0.0
            var i = 0
            while (i + 1 < pcm16Le.size) {
                val lo = pcm16Le[i].toInt() and 0xFF
                val hi = pcm16Le[i + 1].toInt() shl 8
                val sample = (lo or hi).toShort().toDouble() / 32768.0
                sumSq += sample * sample
                i += 2
            }
            val rms = sqrt(sumSq / sampleCount).toFloat()
            if (rms < 0.008f) return 0f
            return (rms * 3.5f).coerceIn(0f, 1f)
        }
    }
}
