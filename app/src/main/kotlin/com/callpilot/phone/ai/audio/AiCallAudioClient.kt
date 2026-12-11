package com.callpilot.phone.ai.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Uri
import com.callpilot.phone.recorder.IShellService
import com.callpilot.phone.recorder.ShellAiCallBridge
import com.callpilot.phone.recorder.ShizukuConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Connects Phonexa's app process to [ShellAiCallBridge] (running in Shizuku `uid=2000`)
 * over a random abstract [LocalSocket] for full-duplex 16 kHz RX downlink and 24 kHz TX uplink PCM.
 */
class AiCallAudioClient(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val active = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val controlDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "phonexa-audio-ctl").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val controlScope = CoroutineScope(SupervisorJob() + controlDispatcher)

    @Volatile
    private var usingBuiltInDaemon = false

    @Volatile
    private var connectionManager: ShizukuConnectionManager? = null

    @Volatile
    private var shellService: IShellService? = null

    @Volatile
    private var localSocket: LocalSocket? = null

    @Volatile
    private var tcpSocket: Socket? = null

    @Volatile
    private var dataOutput: DataOutputStream? = null

    private data class OutFrame(val type: Byte, val payload: ByteArray)

    private val writeLock = Any()
    private val outQueue = LinkedBlockingQueue<OutFrame>(400)
    private val desiredMicMuted = AtomicBoolean(false)
    private val socketBroken = AtomicBoolean(false)

    @Volatile
    private var txWriterThread: Thread? = null

    private suspend fun connectDaemonAudioSocket(verifyDaemon: Boolean = true): Socket? {
        if (verifyDaemon) {
            val daemonReady = if (com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.pingDaemon(appContext) != null) {
                true
            } else if (com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.isDevicePaired(appContext)) {
                com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.startBridgeViaWirelessAdb(appContext)
            } else {
                false
            }
            if (!daemonReady) return null
        }
        val audioToken = UUID.randomUUID().toString().replace("-", "")
        val startResp = com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(
            appContext,
            "START_AUDIO_TCP $audioToken",
        )
        val tcpPort = startResp?.removePrefix("OK ")?.trim()?.toIntOrNull()
        if (startResp?.startsWith("OK ") != true || tcpPort == null || tcpPort <= 0) {
            return null
        }

        for (attempt in 0 until 15) {
            val candidate = Socket()
            try {
                candidate.connect(
                    InetSocketAddress(InetAddress.getByName("127.0.0.1"), tcpPort),
                    1_500,
                )
                candidate.tcpNoDelay = true
                val out = candidate.outputStream
                out.write("$audioToken\n".toByteArray(StandardCharsets.UTF_8))
                out.flush()
                return candidate
            } catch (_: IOException) {
                runCatching { candidate.close() }
                delay(40)
            }
        }
        return null
    }

    suspend fun start(
        onRxPcm: (ByteArray) -> Unit,
        onCallAudioActive: (Boolean) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        stopAndUnmute()
        val socketName = "phonexa_ai_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        // Primary path: Zero external Shizuku! Use Phonexa's built-in PhonexaShellDaemon (uid=2000).
        val daemonReady = if (com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.pingDaemon(appContext) != null) {
            true
        } else if (com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.isDevicePaired(appContext)) {
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.startBridgeViaWirelessAdb(appContext)
        } else {
            false
        }

        var rawIn: InputStream? = null
        var rawOut: OutputStream? = null

        if (daemonReady) {
            val interceptResp = com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(
                appContext,
                "CHECK_INTERCEPT",
            )
            if (interceptResp != "OK 1") {
                onError("Device reported PSTN call audio interception is unavailable.")
            }
            val connectedSock = connectDaemonAudioSocket(verifyDaemon = false)
            if (connectedSock == null) {
                onError("Built-in Call Bridge failed to open or connect to audio port.")
                stop()
                return false
            }
            usingBuiltInDaemon = true
            tcpSocket = connectedSock
            rawIn = connectedSock.inputStream
            rawOut = connectedSock.outputStream
        } else if (ShizukuConnectionManager.isAvailable() && ShizukuConnectionManager.hasPermission()) {
            // Silent fallback only if user already has external Shizuku running & authorized.
            val mgr = ShizukuConnectionManager(appContext) {
                if (active.get()) {
                    onError("External Shizuku service disconnected during call.")
                    stop()
                }
            }
            connectionManager = mgr
            val service = try {
                withTimeoutOrNull(15_000) { mgr.getShellService() }
            } catch (t: Throwable) {
                onError("Bridge bind failed: ${t.message ?: "unknown error"}")
                stop()
                return false
            }
            if (service == null) {
                onError("Timed out binding to Shizuku ShellService.")
                stop()
                return false
            }
            shellService = service
            val interceptable = runCatching { service.isCallAudioInterceptable }.getOrDefault(false)
            if (!interceptable) {
                onError("Device reported PSTN call audio interception is unavailable.")
            }
            val started = runCatching { service.startAiCallBridge(socketName) }.getOrDefault(false)
            if (!started) {
                onError("ShellService failed to open AI audio socket.")
                stop()
                return false
            }
            usingBuiltInDaemon = false

            val socket = LocalSocket()
            var connected = false
            for (attempt in 0 until 15) {
                try {
                    socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
                    connected = true
                    break
                } catch (_: IOException) {
                    delay(40)
                }
            }
            if (!connected) {
                runCatching { socket.close() }
                onError("Failed to connect to Call Bridge audio socket.")
                stop()
                return false
            }
            localSocket = socket
            rawIn = socket.inputStream
            rawOut = socket.outputStream
        } else {
            onError("Call Bridge not active — open Assistant → Setup to pair & activate (no external app needed).")
            return false
        }

        val inputStream = rawIn ?: return false
        val outputStream = rawOut ?: return false
        synchronized(writeLock) {
            dataOutput = DataOutputStream(BufferedOutputStream(outputStream, 32 * 1024))
        }
        outQueue.clear()
        socketBroken.set(false)
        active.set(true)

        txWriterThread?.interrupt()
        txWriterThread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (active.get() && !Thread.currentThread().isInterrupted) {
                val frame = try {
                    outQueue.poll(50, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue
                val ok = sendFrameBlocking(frame.type, frame.payload)
                if (!ok && active.get()) {
                    socketBroken.set(true)
                    runCatching { tcpSocket?.close() }
                    Thread.sleep(30)
                }
            }
        }, "phonexa-audio-client-tx").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }

        scope.launch {
            var currentInputStream: InputStream = inputStream
            var reconnectAttempts = 0
            val reconnectDelaysMs = longArrayOf(300L, 800L, 1_500L)
            while (active.get() && isActive) {
                val input = DataInputStream(BufferedInputStream(currentInputStream, 32 * 1024))
                var lastFailure: String? = null
                try {
                    while (active.get() && isActive) {
                        val type = input.readByte()
                        val len = input.readInt()
                        if (len < 0 || len > 1_048_576) {
                            throw IOException("Invalid bridge frame length: $len")
                        }
                        val payload = ByteArray(len)
                        if (len > 0) input.readFully(payload)
                        reconnectAttempts = 0
                        when (type) {
                            ShellAiCallBridge.MSG_RX_PCM -> if (payload.isNotEmpty()) onRxPcm(payload)
                            ShellAiCallBridge.MSG_CALL_STATE -> {
                                val callActive = payload.isNotEmpty() && payload[0].toInt() != 0
                                onCallAudioActive(callActive)
                            }
                        }
                    }
                    break
                } catch (_: EOFException) {
                    lastFailure = "Call audio bridge closed."
                } catch (t: Throwable) {
                    lastFailure = "Bridge read error: ${t.message}"
                }

                if (!active.get()) break
                if (!usingBuiltInDaemon || reconnectAttempts >= reconnectDelaysMs.size) {
                    onError(lastFailure)
                    break
                }

                var reconnected: Socket? = null
                while (active.get() && isActive && reconnectAttempts < reconnectDelaysMs.size) {
                    val delayMs = reconnectDelaysMs[reconnectAttempts]
                    reconnectAttempts++
                    delay(delayMs)
                    if (!active.get()) break

                    synchronized(writeLock) {
                        runCatching { dataOutput?.close() }
                        dataOutput = null
                    }
                    runCatching { tcpSocket?.close() }
                    tcpSocket = null

                    val candidate = connectDaemonAudioSocket(verifyDaemon = true)
                    if (candidate != null) {
                        reconnected = candidate
                        break
                    }
                }

                if (!active.get()) break
                if (reconnected != null) {
                    tcpSocket = reconnected
                    synchronized(writeLock) {
                        dataOutput = DataOutputStream(BufferedOutputStream(reconnected.outputStream, 32 * 1024))
                    }
                    socketBroken.set(false)
                    currentInputStream = reconnected.inputStream
                    if (desiredMicMuted.get()) {
                        setPhysicalMicMutedBlocking(true)
                    }
                } else {
                    onError(lastFailure)
                    break
                }
            }
        }

        return true
    }

    fun sendTxPcm(pcm24k: ByteArray) {
        if (!active.get() || pcm24k.isEmpty()) return
        val frame = OutFrame(ShellAiCallBridge.MSG_TX_PCM, pcm24k)
        if (!outQueue.offer(frame)) {
            val oldestTx = outQueue.firstOrNull { it.type == ShellAiCallBridge.MSG_TX_PCM }
            if (oldestTx != null) {
                outQueue.remove(oldestTx)
            } else {
                outQueue.poll()
            }
            outQueue.offer(frame)
        }
    }

    fun flushBargeIn() {
        if (!active.get()) return
        val iter = outQueue.iterator()
        while (iter.hasNext()) {
            if (iter.next().type == ShellAiCallBridge.MSG_TX_PCM) {
                iter.remove()
            }
        }
        controlScope.launch {
            flushBargeInBlocking()
        }
    }

    fun setPhysicalMicMuted(muted: Boolean) {
        desiredMicMuted.set(muted)
        controlScope.launch {
            setPhysicalMicMutedBlocking(muted)
        }
    }

    private fun flushBargeInBlocking() {
        if (!active.get()) return
        if (usingBuiltInDaemon) {
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appContext, "FLUSH_TX")
        } else {
            runCatching { shellService?.flushAiTxAudio() }
        }
        sendFrame(ShellAiCallBridge.MSG_BARGE_IN_FLUSH, ByteArray(0))
    }

    private fun setPhysicalMicMutedBlocking(muted: Boolean) {
        if (usingBuiltInDaemon) {
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(
                appContext,
                "SET_MIC_MUTE ${if (muted) 1 else 0}",
            )
        } else {
            runCatching { shellService?.setPhysicalMicMuted(muted) }
        }
        if (active.get()) {
            sendFrame(ShellAiCallBridge.MSG_SET_MIC_MUTE, byteArrayOf(if (muted) 1 else 0))
        }
    }

    private fun sendFrameBlocking(type: Byte, payload: ByteArray): Boolean {
        val out = synchronized(writeLock) { dataOutput } ?: return false
        return synchronized(writeLock) {
            if (dataOutput !== out) return@synchronized false
            try {
                out.writeByte(type.toInt())
                out.writeInt(payload.size)
                if (payload.isNotEmpty()) out.write(payload)
                out.flush()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun sendFrame(type: Byte, payload: ByteArray) {
        sendFrameBlocking(type, payload)
    }

    fun stop() {
        active.set(false)
        outQueue.clear()
        txWriterThread?.interrupt()
        txWriterThread = null
        controlScope.launch {
            stopAndUnmuteInternal()
        }
    }

    suspend fun stopAndUnmute() {
        active.set(false)
        outQueue.clear()
        txWriterThread?.interrupt()
        txWriterThread = null
        withContext(controlDispatcher) {
            stopAndUnmuteInternal()
        }
    }

    private fun stopAndUnmuteInternal() {
        val wasBuiltIn = usingBuiltInDaemon
        desiredMicMuted.set(false)
        outQueue.clear()
        if (wasBuiltIn) {
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appContext, "FLUSH_TX")
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appContext, "SET_MIC_MUTE 0")
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appContext, "STOP_AUDIO")
        } else {
            runCatching { shellService?.flushAiTxAudio() }
            runCatching { shellService?.setPhysicalMicMuted(false) }
            runCatching { shellService?.stopAiCallBridge() }
        }
        usingBuiltInDaemon = false
        synchronized(writeLock) {
            runCatching { dataOutput?.close() }
            dataOutput = null
        }
        runCatching { tcpSocket?.close() }
        runCatching { localSocket?.close() }
        runCatching { connectionManager?.unbind() }
        tcpSocket = null
        localSocket = null
        shellService = null
        connectionManager = null
        if (wasBuiltIn) {
            com.callpilot.phone.ai.bridge.PhonexaAdbBridgeManager.sendDaemonCommand(appContext, "SET_MIC_MUTE 0")
        }
    }
}

/**
 * Live 16 kHz mono PCM-16 microphone source for the in-app Mic Test Bench.
 */
class MicTestAudioSource {
    private val recording = AtomicBoolean(false)
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @SuppressLint("MissingPermission")
    fun start(
        onPcmChunk: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        stop()
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            onError("Device does not support 16 kHz mono AudioRecord.")
            return false
        }
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, 3200),
            )
        } catch (se: SecurityException) {
            onError("Microphone permission is required for Mic Test.")
            return false
        } catch (t: Throwable) {
            onError("Failed to open AudioRecord: ${t.message}")
            return false
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError("AudioRecord initialization failed.")
            return false
        }

        recording.set(true)
        record.startRecording()
        job = scope.launch {
            val shortBuf = ShortArray(640) // 40 ms @ 16 kHz
            try {
                while (recording.get() && isActive) {
                    val count = record.read(shortBuf, 0, shortBuf.size, AudioRecord.READ_BLOCKING)
                    if (count > 0) {
                        val bytes = ByteArray(count * 2)
                        for (i in 0 until count) {
                            val s = shortBuf[i].toInt()
                            bytes[i * 2] = (s and 0xFF).toByte()
                            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                        }
                        onPcmChunk(bytes)
                    } else if (count < 0) {
                        onError("Mic read error=$count")
                        break
                    }
                }
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
            }
        }
        return true
    }

    fun stop() {
        recording.set(false)
        job?.cancel()
        job = null
    }
}

/**
 * Local 24 kHz mono PCM-16 speaker playback for Gemini Live voice testing in the Test Bench.
 */
class LocalSpeakerTxPlayer {
    private val active = AtomicBoolean(false)
    private val queue = LinkedBlockingQueue<ByteArray>(300)
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    private val trackLock = Any()
    private val txGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun start() {
        if (active.get()) return
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(24_000)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(
            24_000,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(1920)
        val buf = maxOf(minBuf, 3840) // ~80 ms @ 24 kHz
        val audioTrack = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrElse {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }
        track = audioTrack
        active.set(true)
        audioTrack.play()

        thread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (active.get()) {
                val chunk = queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                val chunkGen = txGeneration.get()
                var offset = 0
                while (offset < chunk.size && active.get() && txGeneration.get() == chunkGen) {
                    val written = synchronized(trackLock) {
                        val t = track
                        if (!active.get() || txGeneration.get() != chunkGen || t !== audioTrack) {
                            -1
                        } else {
                            t.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING)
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
        }, "phonexa-local-tx").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun enqueue(pcm24k: ByteArray) {
        if (!active.get() || pcm24k.isEmpty()) return
        if (!queue.offer(pcm24k)) {
            queue.poll()
            queue.offer(pcm24k)
        }
    }

    fun flush() {
        txGeneration.incrementAndGet()
        queue.clear()
        synchronized(trackLock) {
            runCatching {
                track?.pause()
                track?.flush()
                track?.play()
            }
        }
    }

    fun stop() {
        active.set(false)
        txGeneration.incrementAndGet()
        queue.clear()
        thread?.join(500)
        thread = null
        synchronized(trackLock) {
            runCatching {
                track?.pause()
                track?.flush()
                track?.release()
            }
            track = null
        }
    }
}

/**
 * Decodes PCM-16 WAV files into normalized 16 kHz mono 16-bit LE PCM bytes for the WAV Test Bench.
 */
object WavFileReader {
    fun readAs16kMonoPcm(context: Context, uri: Uri): ByteArray {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("Unable to open WAV file")
        return parseWavBytesTo16kMonoPcm(raw)
    }

    fun parseWavBytesTo16kMonoPcm(raw: ByteArray): ByteArray {
        if (raw.size < 44 || String(raw, 0, 4) != "RIFF" || String(raw, 8, 4) != "WAVE") {
            throw IOException("Unsupported file: expected RIFF/WAVE PCM WAV")
        }
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var audioFormat = 1
        var channels = 1
        var sampleRate = 16_000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataLen = 0

        while (pos + 8 <= raw.size) {
            val id = String(raw, pos, 4)
            val size = bb.getInt(pos + 4).coerceAtLeast(0)
            val bodyStart = pos + 8
            if (id == "fmt " && size >= 16 && bodyStart + 16 <= raw.size) {
                audioFormat = bb.getShort(bodyStart).toInt() and 0xFFFF
                channels = bb.getShort(bodyStart + 2).toInt() and 0xFFFF
                sampleRate = bb.getInt(bodyStart + 4)
                bitsPerSample = bb.getShort(bodyStart + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = bodyStart
                dataLen = minOf(size, raw.size - bodyStart)
                break
            }
            pos = bodyStart + size + (size and 1)
        }

        if (dataOffset < 0 || dataLen <= 0) throw IOException("WAV missing data chunk")
        if (audioFormat != 1 || bitsPerSample != 16) {
            throw IOException("Only uncompressed 16-bit PCM WAV files are supported")
        }
        if (channels <= 0 || sampleRate <= 0) throw IOException("Invalid WAV parameters")

        val frameCount = dataLen / (channels * 2)
        val mono = ShortArray(frameCount)
        var readIdx = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0
            for (c in 0 until channels) {
                val lo = raw[readIdx].toInt() and 0xFF
                val hi = raw[readIdx + 1].toInt() shl 8
                sum += (lo or hi).toShort().toInt()
                readIdx += 2
            }
            mono[i] = (sum / channels).toShort()
        }

        val resampled = if (sampleRate == 16_000) {
            mono
        } else {
            val outLen = maxOf(1, ((frameCount.toLong() * 16_000L) / sampleRate).toInt())
            ShortArray(outLen) { idx ->
                val srcPos = idx.toDouble() * sampleRate / 16_000.0
                val i0 = srcPos.toInt().coerceIn(0, frameCount - 1)
                val i1 = minOf(frameCount - 1, i0 + 1)
                val frac = srcPos - i0
                ((mono[i0] * (1.0 - frac)) + (mono[i1] * frac)).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        val out = ByteArray(resampled.size * 2)
        for (i in resampled.indices) {
            val v = resampled[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}
