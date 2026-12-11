package com.callpilot.phone.ai.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Full-duplex local communication audio engine for Self Call (AI).
 *
 * Uses `AudioManager.MODE_IN_COMMUNICATION`, `VOICE_COMMUNICATION` mic capture with
 * hardware `AcousticEchoCanceler` + `NoiseSuppressor`, and a shared-session `AudioTrack`
 * (`USAGE_VOICE_COMMUNICATION`, low-latency stream) so two-way speaker/earpiece
 * conversation works without cellular Telecom or speaker-to-mic self-interruption.
 */
class SelfCallAudioEngine(context: Context) {

    companion object {
        private const val TAG = "SelfCallAudioEngine"
        const val RX_SAMPLE_RATE = 16_000
        const val TX_SAMPLE_RATE = 24_000
        const val READ_CHUNK_BYTES = 1280 // 640 samples = 40 ms @ 16 kHz mono PCM-16
        const val MAX_TX_QUEUE = 300
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val running = AtomicBoolean(false)
    private val micMuted = AtomicBoolean(false)
    private val speakerOn = AtomicBoolean(true)

    private val txQueue = LinkedBlockingQueue<ByteArray>(MAX_TX_QUEUE)
    private val trackLock = Any()
    private val txGeneration = AtomicLong(0L)

    @Volatile
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL

    @Volatile
    private var previousSpeakerphoneOn: Boolean = false

    @Volatile
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var aec: AcousticEchoCanceler? = null

    @Volatile
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile
    private var agc: AutomaticGainControl? = null

    @Volatile
    private var rxThread: Thread? = null

    @Volatile
    private var txThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(
        startOnSpeaker: Boolean = true,
        onMicPcm16k: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        stop()

        runCatching {
            previousAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            previousSpeakerphoneOn = audioManager.isSpeakerphoneOn
        }

        val focusAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        runCatching {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(focusAttrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req)
        }

        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
        setSpeakerphone(startOnSpeaker)

        val minRecBuf = AudioRecord.getMinBufferSize(
            RX_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val recBufSize = maxOf(minRecBuf.coerceAtLeast(READ_CHUNK_BYTES * 2), READ_CHUNK_BYTES * 3)
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                RX_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recBufSize,
            )
        }.getOrNull()

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record?.release() }
            onError("Microphone initialization failed — check microphone permission.")
            stop()
            return false
        }
        audioRecord = record

        val sessionId = record.audioSessionId
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
        }

        val minTrackBuf = AudioTrack.getMinBufferSize(
            TX_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val trackBufSize = maxOf(minTrackBuf.coerceAtLeast(3840), 3840)
        val trackFormat = AudioFormat.Builder()
            .setSampleRate(TX_SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = createAudioTrackWithFallback(
            attrs = focusAttrs,
            format = trackFormat,
            bufSize = trackBufSize,
            sessionId = sessionId,
        )
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track?.release() }
            onError("Call audio playback initialization failed.")
            stop()
            return false
        }
        audioTrack = track

        micMuted.set(false)
        running.set(true)

        val startedRec = runCatching {
            record.startRecording()
            true
        }.getOrElse { t ->
            runCatching { Log.e(TAG, "Failed to start AudioRecord", t) }
            onError("Unable to start Self-Call microphone capture: ${t.message}")
            false
        }
        if (!startedRec) {
            stop()
            return false
        }

        runCatching { track.play() }

        txThread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (running.get()) {
                val chunk = txQueue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                val chunkGen = txGeneration.get()
                var offset = 0
                while (offset < chunk.size && running.get() && txGeneration.get() == chunkGen) {
                    val written = synchronized(trackLock) {
                        if (!running.get() || txGeneration.get() != chunkGen) {
                            0
                        } else {
                            val activeTrack = audioTrack
                            val w = runCatching {
                                activeTrack?.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING) ?: -1
                            }.getOrDefault(-1)
                            if (w < 0 && running.get()) {
                                runCatching { Log.w(TAG, "AudioTrack.write failed ($w), rebuilding TX track") }
                                val old = audioTrack
                                audioTrack = null
                                runCatching {
                                    old?.pause()
                                    old?.flush()
                                    old?.release()
                                }
                                val rebuilt = createAudioTrackWithFallback(
                                    attrs = focusAttrs,
                                    format = trackFormat,
                                    bufSize = trackBufSize,
                                    sessionId = sessionId,
                                )
                                if (rebuilt != null) {
                                    audioTrack = rebuilt
                                    runCatching { rebuilt.play() }
                                    runCatching {
                                        rebuilt.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                                    }.getOrDefault(-1)
                                } else {
                                    -1
                                }
                            } else {
                                w
                            }
                        }
                    }
                    if (written < 0) break
                    if (written == 0) {
                        runCatching { Thread.sleep(4L) }
                        continue
                    }
                    offset += written
                }
            }
        }, "phonexa-selfcall-tx").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }

        rxThread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val buf = ByteArray(READ_CHUNK_BYTES)
            while (running.get()) {
                val read = runCatching {
                    record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                }.getOrDefault(-1)
                if (read > 0 && running.get() && !micMuted.get()) {
                    onMicPcm16k(buf.copyOf(read))
                } else if (read < 0 && running.get()) {
                    runCatching { Log.w(TAG, "AudioRecord.read returned $read") }
                    break
                }
            }
        }, "phonexa-selfcall-rx").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }

        runCatching {
            Log.i(
                TAG,
                "Started SelfCallAudioEngine speaker=${speakerOn.get()} aec=${aec?.enabled} ns=${noiseSuppressor?.enabled} session=$sessionId",
            )
        }
        return true
    }

    private fun createAudioTrackWithFallback(
        attrs: AudioAttributes,
        format: AudioFormat,
        bufSize: Int,
        sessionId: Int,
    ): AudioTrack? {
        fun tryBuild(useSessionId: Int, lowLatency: Boolean): AudioTrack? {
            return runCatching {
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setSessionId(useSessionId)
                if (lowLatency) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                builder.build().takeIf { it.state == AudioTrack.STATE_INITIALIZED }
            }.getOrNull()
        }

        return tryBuild(sessionId, lowLatency = true)
            ?: tryBuild(sessionId, lowLatency = false)
            ?: tryBuild(AudioManager.AUDIO_SESSION_ID_GENERATE, lowLatency = false)
    }

    fun enqueueTx24k(pcm24k: ByteArray) {
        if (!running.get() || pcm24k.isEmpty()) return
        if (!txQueue.offer(pcm24k)) {
            txQueue.poll()
            txQueue.offer(pcm24k)
        }
    }

    fun flushTx() {
        txGeneration.incrementAndGet()
        txQueue.clear()
        synchronized(trackLock) {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                if (running.get()) {
                    audioTrack?.play()
                }
            }
        }
    }

    fun setMicMuted(muted: Boolean) {
        micMuted.set(muted)
    }

    fun setSpeakerphone(enabled: Boolean): Boolean {
        speakerOn.set(enabled)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val devices = audioManager.availableCommunicationDevices
                val target = if (enabled) {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                } else {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else {
                    audioManager.clearCommunicationDevice()
                }
            }
        } else {
            runCatching {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enabled
            }
        }
        return enabled
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        txQueue.clear()

        rxThread?.join(500)
        rxThread = null
        txThread?.join(500)
        txThread = null

        runCatching { aec?.release() }
        aec = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { agc?.release() }
        agc = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        synchronized(trackLock) {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.release()
            }
            audioTrack = null
        }

        if (wasRunning || audioFocusRequest != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { audioManager.clearCommunicationDevice() }
            } else {
                runCatching {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = previousSpeakerphoneOn
                }
            }
            runCatching { audioManager.mode = previousAudioMode }
            runCatching {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            }
            audioFocusRequest = null
        }
    }
}
