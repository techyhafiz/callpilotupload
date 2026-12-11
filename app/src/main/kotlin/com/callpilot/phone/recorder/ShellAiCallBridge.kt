package com.callpilot.phone.recorder

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.IBinder
import android.os.Looper
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import com.callpilot.phone.recorder.RecorderLog as AppLogger

/**
 * Full-duplex SIM call audio bridge running inside Shizuku's [ShellService] (`uid=2000`).
 *
 * Implements the hardware-verified Realme P1 / Android 16 audio interception design:
 *  - RX downlink (`16 kHz` mono PCM-16) via `AudioManager.getCallDownlinkExtractionAudioRecord()`.
 *  - TX uplink (`24 kHz` mono PCM-16) via `AudioTrack` + `USAGE_CALL_ASSISTANT(17)` +
 *    `setPreferredDevice(TYPE_TELEPHONY=18)` (avoids Android 16's broken
 *    `getCallUplinkInjectionAudioTrack()` device-sync invalidation).
 *  - Instant barge-in flush (`pause` + `flush` + `play`, ~3 ms).
 *  - Physical microphone mute via `IAudioService.setMicrophoneMute`, always restored on stop/destroy.
 */
class ShellAiCallBridge {

    companion object {
        const val MSG_RX_PCM: Byte = 0x01
        const val MSG_TX_PCM: Byte = 0x02
        const val MSG_BARGE_IN_FLUSH: Byte = 0x03
        const val MSG_CALL_STATE: Byte = 0x04
        const val MSG_SET_MIC_MUTE: Byte = 0x05

        private const val RX_RATE = 16_000
        private const val TX_RATE = 24_000
        private const val RX_FRAME_SAMPLES = RX_RATE / 25 // 40 ms = 640 samples = 1280 bytes
        private const val TELEPHONY_DEVICE_TYPE = 18 // AudioDeviceInfo.TYPE_TELEPHONY
        private const val USAGE_CALL_ASSISTANT = 17 // AudioAttributes.USAGE_CALL_ASSISTANT (@SystemApi)
        private const val CONTENT_TYPE_SPEECH = 1
        private const val GET_DEVICES_OUTPUTS = 2
        private const val MAX_FRAME_BYTES = 1_048_576
    }

    private val running = AtomicBoolean(false)
    private val inCall = AtomicBoolean(false)
    private val callAudioActive = AtomicBoolean(false)
    private val micMutedByUs = AtomicBoolean(false)
    private val txNeedsRebuild = AtomicBoolean(false)
    private val rxNeedsRebuild = AtomicBoolean(false)
    private val txTelephonyBound = AtomicBoolean(false)

    private val rxPacketCount = AtomicLong(0L)
    private val txPacketCount = AtomicLong(0L)
    private val txRebuildCount = AtomicLong(0L)
    private val rxRebuildCount = AtomicLong(0L)

    @Volatile
    private var pendingTxRetryChunk: ByteArray? = null

    fun diagnosticSummary(): String =
        "inCall=${inCall.get()} active=${callAudioActive.get()} " +
            "rx=${rxPacketCount.get()} tx=${txPacketCount.get()} " +
            "txRebuilds=${txRebuildCount.get()} rxRebuilds=${rxRebuildCount.get()} " +
            "telephonyBound=${txTelephonyBound.get()}"

    @Volatile
    private var audioManagerObj: Any? = null

    @Volatile
    private var originalMicMute = false

    @Volatile
    private var serverSocket: LocalServerSocket? = null

    @Volatile
    private var clientSocket: LocalSocket? = null

    @Volatile
    private var tcpServerSocket: ServerSocket? = null

    @Volatile
    private var tcpClientSocket: Socket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    private var activeLifecycleThread: Thread? = null

    @Volatile
    private var txTrack: AudioTrack? = null

    internal fun isMicMutedByUs(): Boolean = micMutedByUs.get()

    private val txLock = Any()
    private val txGeneration = AtomicLong(0L)
    private val txQueue = LinkedBlockingQueue<ByteArray>(300)
    private val rxSendQueue = LinkedBlockingQueue<ByteArray>(200)

    fun isCallAudioInterceptable(): Boolean {
        return try {
            val am = ensureAudioManager()
            val method = am.javaClass.methods.firstOrNull {
                it.name == "isPstnCallAudioInterceptable" && it.parameterCount == 0
            }
            if (method != null) {
                (method.invoke(am) as? Boolean) ?: false
            } else {
                true
            }
        } catch (t: Throwable) {
            AppLogger.w("isCallAudioInterceptable check failed: ${t.message}")
            false
        }
    }

    @Synchronized
    fun startBridge(socketName: String): Boolean {
        if (socketName.isBlank()) return false
        if (running.get()) {
            stopBridge()
        }
        return try {
            ensureLooper()
            val am = ensureAudioManager()
            originalMicMute = runCatching {
                callNoArg(am, "isMicrophoneMute") as? Boolean ?: false
            }.getOrDefault(false)

            val server = LocalServerSocket(socketName)
            serverSocket = server
            running.set(true)

            val t = Thread({
                acceptLoop(server)
            }, "phonexa-ai-bridge-accept")
            acceptThread = t
            t.start()
            AppLogger.i("ShellAiCallBridge listening on @$socketName")
            true
        } catch (t: Throwable) {
            AppLogger.e("ShellAiCallBridge startBridge failed: ${t.message}", t)
            stopBridge()
            false
        }
    }

    /**
     * Binds an authenticated loopback TCP socket (`127.0.0.1:0`) for the built-in daemon,
     * bypassing Android 16 SELinux restrictions on cross-domain `untrusted_app -> shell` UNIX sockets.
     */
    @Synchronized
    fun startTcpBridge(authToken: String): Int {
        if (authToken.isBlank()) return -1
        if (running.get()) {
            stopBridge()
        }
        return try {
            ensureLooper()
            val am = ensureAudioManager()
            originalMicMute = runCatching {
                callNoArg(am, "isMicrophoneMute") as? Boolean ?: false
            }.getOrDefault(false)

            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
            }
            tcpServerSocket = server
            running.set(true)

            val port = server.localPort
            val t = Thread({
                acceptTcpLoop(server, authToken)
            }, "phonexa-ai-bridge-tcp-accept")
            acceptThread = t
            t.start()
            AppLogger.i("ShellAiCallBridge listening on 127.0.0.1:$port")
            port
        } catch (t: Throwable) {
            AppLogger.e("ShellAiCallBridge startTcpBridge failed: ${t.message}", t)
            stopBridge()
            -1
        }
    }

    @Synchronized
    fun stopBridge() {
        running.set(false)
        callAudioActive.set(false)
        inCall.set(false)
        txNeedsRebuild.set(false)
        rxNeedsRebuild.set(false)
        txTelephonyBound.set(false)
        pendingTxRetryChunk = null
        txQueue.clear()
        rxSendQueue.clear()

        runCatching { clientSocket?.close() }
        runCatching { serverSocket?.close() }
        runCatching { tcpClientSocket?.close() }
        runCatching { tcpServerSocket?.close() }
        clientSocket = null
        serverSocket = null
        tcpClientSocket = null
        tcpServerSocket = null

        val lifecycle = activeLifecycleThread
        activeLifecycleThread = null
        joinQuietly(lifecycle)

        val t = acceptThread
        acceptThread = null
        joinQuietly(t)

        if (micMutedByUs.compareAndSet(true, false)) {
            setMicMuteInternal(originalMicMute)
        }
        AppLogger.i("ShellAiCallBridge stopped")
    }

    fun flushTxAudio() {
        txGeneration.incrementAndGet()
        txQueue.clear()
        pendingTxRetryChunk = null
        synchronized(txLock) {
            val tx = txTrack ?: return
            runCatching {
                tx.pause()
                tx.flush()
                tx.play()
            }.onFailure {
                AppLogger.w("flushTxAudio warning: ${it.message}")
            }
        }
    }

    fun setPhysicalMicMuted(muted: Boolean) {
        if (!muted) {
            // Explicit unmute: always force-unmute hardware and clear tracking so teardown never re-mutes.
            micMutedByUs.set(false)
            originalMicMute = false
            setMicMuteInternal(false)
            return
        }
        if (!micMutedByUs.get()) {
            runCatching {
                val am = ensureAudioManager()
                originalMicMute = callNoArg(am, "isMicrophoneMute") as? Boolean ?: false
            }
        }
        if (setMicMuteInternal(true)) {
            micMutedByUs.set(true)
        }
    }

    private fun acceptLoop(server: LocalServerSocket) {
        try {
            while (running.get()) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                clientSocket = socket
                AppLogger.i("ShellAiCallBridge client connected")
                try {
                    handleClient(socket)
                } catch (t: Throwable) {
                    if (running.get()) {
                        AppLogger.w("ShellAiCallBridge client error: ${t.message}")
                    }
                } finally {
                    if (micMutedByUs.compareAndSet(true, false)) {
                        setMicMuteInternal(originalMicMute)
                    }
                    runCatching { socket.close() }
                    if (clientSocket === socket) clientSocket = null
                }
            }
        } finally {
            if (micMutedByUs.compareAndSet(true, false)) {
                setMicMuteInternal(originalMicMute)
            }
        }
    }

    private fun acceptTcpLoop(server: ServerSocket, expectedToken: String) {
        val expectedBytes = expectedToken.toByteArray(StandardCharsets.UTF_8)
        try {
            while (running.get()) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                try {
                    socket.tcpNoDelay = true
                    socket.soTimeout = 3_000
                    val rawIn = socket.inputStream
                    val authLine = readRawAuthLine(rawIn)
                    val ok = authLine != null && MessageDigest.isEqual(
                        authLine.toByteArray(StandardCharsets.UTF_8),
                        expectedBytes,
                    )
                    if (!ok) {
                        AppLogger.w("ShellAiCallBridge rejected unauthenticated TCP client")
                        runCatching { socket.close() }
                        continue
                    }
                    socket.soTimeout = 0
                    tcpClientSocket = socket
                    AppLogger.i("ShellAiCallBridge TCP client authenticated")
                    handleStreams(rawIn, socket.outputStream)
                } catch (t: Throwable) {
                    if (running.get()) {
                        AppLogger.w("ShellAiCallBridge TCP client error: ${t.message}")
                    }
                } finally {
                    if (micMutedByUs.compareAndSet(true, false)) {
                        setMicMuteInternal(originalMicMute)
                    }
                    runCatching { socket.close() }
                    if (tcpClientSocket === socket) tcpClientSocket = null
                }
            }
        } finally {
            if (micMutedByUs.compareAndSet(true, false)) {
                setMicMuteInternal(originalMicMute)
            }
        }
    }

    private fun readRawAuthLine(input: InputStream): String? {
        val buf = ByteArray(128)
        var count = 0
        while (count < buf.size) {
            val b = input.read()
            if (b == -1) return null
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                buf[count++] = b.toByte()
            }
        }
        return String(buf, 0, count, StandardCharsets.UTF_8)
    }

    private fun handleClient(socket: LocalSocket) {
        handleStreams(socket.inputStream, socket.outputStream)
    }

    private fun handleStreams(rawInput: InputStream, rawOutput: OutputStream) {
        val input = DataInputStream(BufferedInputStream(rawInput, 32 * 1024))
        val output = DataOutputStream(BufferedOutputStream(rawOutput, 32 * 1024))
        val writeLock = Any()
        val sessionRunning = AtomicBoolean(true)

        val lifecycleThread = Thread({
            var rx: AudioRecord? = null
            var tx: AudioTrack? = null
            var rxReader: Thread? = null
            var rxSender: Thread? = null
            var txWriter: Thread? = null
            var lastActive = false
            var inactivePolls = 0

            fun tearDownStreams() {
                callAudioActive.set(false)
                txNeedsRebuild.set(false)
                rxNeedsRebuild.set(false)
                txTelephonyBound.set(false)
                pendingTxRetryChunk = null
                txQueue.clear()
                rxSendQueue.clear()
                synchronized(txLock) {
                    txTrack = null
                }
                joinQuietly(rxReader)
                joinQuietly(rxSender)
                joinQuietly(txWriter)
                rxReader = null
                rxSender = null
                txWriter = null
                runCatching { rx?.stop() }
                runCatching { rx?.release() }
                runCatching { tx?.pause() }
                runCatching { tx?.flush() }
                runCatching { tx?.release() }
                rx = null
                tx = null
            }

            fun startAudioStreams(): Boolean {
                var newRx: AudioRecord? = null
                var newTx: AudioTrack? = null
                return try {
                    rxSendQueue.clear()
                    rxNeedsRebuild.set(false)
                    txNeedsRebuild.set(false)
                    newRx = createRxRecord()
                    newTx = createTxTrack()
                    newRx.startRecording()
                    newTx.play()
                    primeTxTrackSilence(newTx)

                    rx = newRx
                    tx = newTx
                    synchronized(txLock) { txTrack = newTx }
                    callAudioActive.set(true)

                    val rxRef = newRx
                    val txRef = newTx
                    rxReader = Thread({ runRxReadLoop(rxRef) }, "phonexa-rx-read").apply {
                        priority = Thread.MAX_PRIORITY
                        start()
                    }
                    rxSender = Thread({ runRxSendLoop(output, writeLock) }, "phonexa-rx-net").apply {
                        start()
                    }
                    txWriter = Thread({ runTxLoop(txRef) }, "phonexa-tx-loop").apply {
                        priority = Thread.MAX_PRIORITY
                        start()
                    }
                    true
                } catch (t: Throwable) {
                    AppLogger.w("ShellAiCallBridge startAudioStreams failed (will retry): ${t.message}")
                    runCatching { newRx?.stop() }
                    runCatching { newRx?.release() }
                    runCatching { newTx?.pause() }
                    runCatching { newTx?.flush() }
                    runCatching { newTx?.release() }
                    tearDownStreams()
                    false
                }
            }

            fun rebuildTxOnly() {
                val oldWriter = txWriter
                val oldTx = synchronized(txLock) {
                    val prev = txTrack
                    txTrack = null
                    prev
                }
                txWriter = null
                tx = null
                joinQuietly(oldWriter)
                runCatching { oldTx?.pause() }
                runCatching { oldTx?.flush() }
                runCatching { oldTx?.release() }

                try {
                    val newTx = createTxTrack()
                    newTx.play()
                    primeTxTrackSilence(newTx)
                    synchronized(txLock) { txTrack = newTx }
                    tx = newTx
                    txRebuildCount.incrementAndGet()
                    txWriter = Thread({ runTxLoop(newTx) }, "phonexa-tx-loop").apply {
                        priority = Thread.MAX_PRIORITY
                        start()
                    }
                    AppLogger.i("ShellAiCallBridge rebuilt TX AudioTrack (#${txRebuildCount.get()})")
                } catch (t: Throwable) {
                    AppLogger.w("ShellAiCallBridge rebuildTxOnly failed: ${t.message}")
                    txNeedsRebuild.set(true)
                }
            }

            fun rebuildRxOnly() {
                val oldReader = rxReader
                val oldRx = rx
                rxReader = null
                rx = null
                runCatching { oldRx?.stop() }
                joinQuietly(oldReader)
                runCatching { oldRx?.release() }

                try {
                    val newRx = createRxRecord()
                    newRx.startRecording()
                    rx = newRx
                    rxRebuildCount.incrementAndGet()
                    rxReader = Thread({ runRxReadLoop(newRx) }, "phonexa-rx-read").apply {
                        priority = Thread.MAX_PRIORITY
                        start()
                    }
                    AppLogger.i("ShellAiCallBridge rebuilt RX AudioRecord (#${rxRebuildCount.get()})")
                } catch (t: Throwable) {
                    AppLogger.w("ShellAiCallBridge rebuildRxOnly failed: ${t.message}")
                    rxNeedsRebuild.set(true)
                }
            }

            try {
                // Always emit initial call-mode status so client syncs cleanly.
                val initialModeActive = getAudioMode() == AudioManager.MODE_IN_CALL
                if (initialModeActive && startAudioStreams()) {
                    lastActive = true
                    inCall.set(true)
                    sendFrame(output, writeLock, MSG_CALL_STATE, byteArrayOf(1))
                } else {
                    lastActive = false
                    inCall.set(false)
                    sendFrame(output, writeLock, MSG_CALL_STATE, byteArrayOf(0))
                }

                while (running.get() && sessionRunning.get()) {
                    var cycleSleepMs = 150L
                    try {
                        val active = getAudioMode() == AudioManager.MODE_IN_CALL
                        if (active) {
                            inactivePolls = 0
                            if (!lastActive) {
                                if (startAudioStreams()) {
                                    lastActive = true
                                    inCall.set(true)
                                    sendFrame(output, writeLock, MSG_CALL_STATE, byteArrayOf(1))
                                } else {
                                    cycleSleepMs = 250L
                                }
                            } else {
                                if (!txTelephonyBound.get()) {
                                    findOutputDevice(TELEPHONY_DEVICE_TYPE)?.let { dev ->
                                        synchronized(txLock) {
                                            runCatching {
                                                txTrack?.setPreferredDevice(dev)
                                                txTelephonyBound.set(true)
                                            }
                                        }
                                    }
                                }
                                if (txNeedsRebuild.compareAndSet(true, false)) {
                                    rebuildTxOnly()
                                }
                                if (rxNeedsRebuild.compareAndSet(true, false)) {
                                    rebuildRxOnly()
                                }
                            }
                        } else if (lastActive) {
                            inactivePolls++
                            if (inactivePolls >= 3) {
                                AppLogger.i("ShellAiCallBridge MODE_IN_CALL ended, releasing RX+TX")
                                lastActive = false
                                inCall.set(false)
                                inactivePolls = 0
                                sendFrame(output, writeLock, MSG_CALL_STATE, byteArrayOf(0))
                                tearDownStreams()
                            }
                        }
                    } catch (t: Throwable) {
                        if (running.get() && sessionRunning.get()) {
                            AppLogger.w("ShellAiCallBridge lifecycle cycle warning: ${t.message}")
                            cycleSleepMs = 250L
                        }
                    }
                    Thread.sleep(cycleSleepMs)
                }
            } catch (t: Throwable) {
                if (running.get() && sessionRunning.get()) {
                    AppLogger.w("ShellAiCallBridge audio loop error: ${t.message}")
                }
            } finally {
                tearDownStreams()
            }
        }, "phonexa-call-lifecycle")
        activeLifecycleThread = lifecycleThread
        lifecycleThread.start()

        try {
            while (running.get()) {
                val type = input.readByte()
                val len = input.readInt()
                if (len < 0 || len > MAX_FRAME_BYTES) {
                    throw IOException("Invalid bridge frame length: $len")
                }
                val payload = ByteArray(len)
                if (len > 0) {
                    input.readFully(payload)
                }
                when (type) {
                    MSG_TX_PCM -> {
                        if (payload.isNotEmpty()) {
                            if (!txQueue.offer(payload)) {
                                txQueue.poll()
                                txQueue.offer(payload)
                            }
                        }
                    }
                    MSG_BARGE_IN_FLUSH -> flushTxAudio()
                    MSG_SET_MIC_MUTE -> {
                        if (payload.isNotEmpty()) {
                            setPhysicalMicMuted(payload[0].toInt() != 0)
                        }
                    }
                }
            }
        } catch (_: EOFException) {
            // Normal client disconnect.
        } finally {
            sessionRunning.set(false)
            joinQuietly(lifecycleThread)
            if (activeLifecycleThread === lifecycleThread) {
                activeLifecycleThread = null
            }
        }
    }

    private fun runRxReadLoop(rx: AudioRecord) {
        val subBuf = ShortArray(RX_RATE / 50) // 20 ms = 320 samples
        var frame = ByteArray(RX_FRAME_SAMPLES * 2) // 100 ms = 3200 bytes
        var filledSamples = 0
        try {
            while (running.get() && callAudioActive.get()) {
                val want = minOf(subBuf.size, RX_FRAME_SAMPLES - filledSamples)
                val count = rx.read(subBuf, 0, want, AudioRecord.READ_BLOCKING)
                if (count < 0) {
                    AppLogger.w("RX_READ_ERROR=$count (marking RX for rebuild)")
                    if (running.get() && callAudioActive.get()) {
                        rxNeedsRebuild.set(true)
                    }
                    break
                }
                for (i in 0 until count) {
                    val s = subBuf[i].toInt()
                    val bi = (filledSamples + i) * 2
                    frame[bi] = (s and 0xFF).toByte()
                    frame[bi + 1] = ((s shr 8) and 0xFF).toByte()
                }
                filledSamples += count
                if (filledSamples >= RX_FRAME_SAMPLES) {
                    val packet = frame
                    frame = ByteArray(RX_FRAME_SAMPLES * 2)
                    filledSamples = 0
                    rxPacketCount.incrementAndGet()
                    if (!rxSendQueue.offer(packet)) {
                        rxSendQueue.poll()
                        rxSendQueue.offer(packet)
                    }
                }
            }
        } catch (t: Throwable) {
            if (running.get() && callAudioActive.get()) {
                AppLogger.w("runRxReadLoop error (marking RX for rebuild): ${t.message}")
                rxNeedsRebuild.set(true)
            }
        }
    }

    private fun runRxSendLoop(output: DataOutputStream, writeLock: Any) {
        try {
            while (running.get() && callAudioActive.get()) {
                val packet = rxSendQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                sendFrame(output, writeLock, MSG_RX_PCM, packet)
            }
        } catch (t: Throwable) {
            if (running.get() && callAudioActive.get()) {
                AppLogger.w("runRxSendLoop error: ${t.message}")
            }
        }
    }

    private fun runTxLoop(tx: AudioTrack) {
        try {
            while (running.get() && callAudioActive.get()) {
                val retry = pendingTxRetryChunk
                val chunk = if (retry != null) {
                    pendingTxRetryChunk = null
                    retry
                } else {
                    txQueue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                }
                val sampleCount = chunk.size / 2
                if (sampleCount == 0) continue
                if (tx.state != AudioTrack.STATE_INITIALIZED) {
                    pendingTxRetryChunk = chunk
                    txNeedsRebuild.set(true)
                    return
                }
                if (tx.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    runCatching { tx.play() }
                }
                val pcm = ShortArray(sampleCount)
                for (i in 0 until sampleCount) {
                    val lo = chunk[i * 2].toInt() and 0xFF
                    val hi = chunk[i * 2 + 1].toInt() shl 8
                    pcm[i] = (lo or hi).toShort()
                }
                val chunkGen = txGeneration.get()
                var offset = 0
                while (offset < sampleCount && running.get() && callAudioActive.get()) {
                    if (txGeneration.get() != chunkGen) break
                    val n = minOf(TX_RATE / 50, sampleCount - offset) // 20 ms = 480 samples
                    val written = synchronized(txLock) {
                        if (txGeneration.get() != chunkGen || txTrack !== tx) {
                            0
                        } else {
                            tx.write(pcm, offset, n, AudioTrack.WRITE_NON_BLOCKING)
                        }
                    }
                    if (txGeneration.get() != chunkGen || txTrack !== tx) break
                    if (written < 0) {
                        AppLogger.w("TX_WRITE_ERROR=$written (marking TX for rebuild)")
                        pendingTxRetryChunk = chunk
                        txNeedsRebuild.set(true)
                        return
                    }
                    if (written == 0) {
                        Thread.sleep(4L)
                        continue
                    }
                    offset += written
                }
                txPacketCount.incrementAndGet()
            }
        } catch (t: Throwable) {
            if (running.get() && callAudioActive.get()) {
                AppLogger.w("runTxLoop error (marking TX for rebuild): ${t.message}")
                txNeedsRebuild.set(true)
            }
        }
    }

    private fun sendFrame(output: DataOutputStream, lock: Any, type: Byte, data: ByteArray) {
        synchronized(lock) {
            output.writeByte(type.toInt())
            output.writeInt(data.size)
            if (data.isNotEmpty()) {
                output.write(data)
            }
            output.flush()
        }
    }

    private fun createRxRecord(): AudioRecord {
        val am = ensureAudioManager()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RX_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val method = am.javaClass.getMethod("getCallDownlinkExtractionAudioRecord", AudioFormat::class.java)
        return invoke(method, am, format) as AudioRecord
    }

    private fun createTxTrack(): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(TX_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val aab = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        val setSysUsage = aab.javaClass.getMethod("setSystemUsage", Int::class.javaPrimitiveType)
        invoke(setSysUsage, aab, USAGE_CALL_ASSISTANT)
        val attrs = aab.build()

        val minBuf = AudioTrack.getMinBufferSize(
            TX_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3840)
        val bufBytes = maxOf(minBuf, TX_RATE * 2 * 3 / 25) // ~120 ms = 5760 B headroom for telephony HAL
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            throw IllegalStateException("TX AudioTrack failed to initialize")
        }

        var telephonyDev: AudioDeviceInfo? = null
        for (attempt in 0 until 4) {
            telephonyDev = findOutputDevice(TELEPHONY_DEVICE_TYPE)
            if (telephonyDev != null) break
            if (attempt < 3) {
                runCatching { Thread.sleep(60) }
            }
        }
        txTelephonyBound.set(telephonyDev != null)
        if (telephonyDev != null) {
            track.setPreferredDevice(telephonyDev)
        } else {
            AppLogger.w("TYPE_TELEPHONY output device not listed yet during createTxTrack")
        }
        return track
    }

    private fun primeTxTrackSilence(track: AudioTrack) {
        val silence = ShortArray(TX_RATE / 25) // 40 ms silence to wake telephony uplink DSP
        synchronized(txLock) {
            runCatching {
                track.write(silence, 0, silence.size, AudioTrack.WRITE_BLOCKING)
            }
        }
    }

    private fun findOutputDevice(targetType: Int): AudioDeviceInfo? {
        val am = ensureAudioManager()
        val getDevices = am.javaClass.getMethod("getDevices", Int::class.javaPrimitiveType)
        val devices = invoke(getDevices, am, GET_DEVICES_OUTPUTS) as? Array<*> ?: return null
        for (item in devices) {
            val info = item as? AudioDeviceInfo ?: continue
            if (info.type == targetType) return info
        }
        return null
    }

    private fun getAudioMode(): Int {
        return try {
            val am = ensureAudioManager()
            callNoArg(am, "getMode") as? Int ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun setMicMuteInternal(mute: Boolean): Boolean {
        val serviceOk = try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = invoke(sm.getMethod("getService", String::class.java), null, "audio") as? IBinder
            if (binder != null) {
                val stub = Class.forName("android.media.IAudioService\$Stub")
                val svc = invoke(stub.getMethod("asInterface", IBinder::class.java), null, binder)
                val target = svc?.javaClass?.methods?.firstOrNull {
                    it.name == "setMicrophoneMute" && (it.parameterCount == 4 || it.parameterCount == 3)
                }
                if (svc != null && target != null) {
                    if (target.parameterCount == 4) {
                        invoke(target, svc, mute, "com.android.shell", 0, null)
                    } else {
                        invoke(target, svc, mute, "com.android.shell", 0)
                    }
                    true
                } else {
                    false
                }
            } else {
                false
            }
        } catch (t: Throwable) {
            AppLogger.w("setMicMuteInternal IAudioService error: ${t.message}")
            false
        }
        if (serviceOk) return true
        return try {
            val am = ensureAudioManager()
            val m = am.javaClass.getMethod("setMicrophoneMute", Boolean::class.javaPrimitiveType)
            invoke(m, am, mute)
            true
        } catch (t: Throwable) {
            AppLogger.w("setMicMuteInternal fallback error: ${t.message}")
            false
        }
    }

    private fun ensureLooper() {
        if (Looper.myLooper() == null) {
            runCatching { Looper.prepare() }
        }
    }

    private fun ensureAudioManager(): Any {
        val existing = audioManagerObj
        if (existing != null) return existing
        ensureLooper()
        val instance = Class.forName("android.media.AudioManager").getConstructor().newInstance()
        audioManagerObj = instance
        return instance
    }

    private fun callNoArg(target: Any, name: String): Any? {
        return invoke(target.javaClass.getMethod(name), target)
    }

    private fun invoke(m: Method, target: Any?, vararg args: Any?): Any? {
        return try {
            m.invoke(target, *args)
        } catch (e: InvocationTargetException) {
            throw (e.cause ?: e)
        }
    }

    private fun joinQuietly(t: Thread?) {
        if (t != null && Thread.currentThread() !== t) {
            runCatching { t.join(1000) }
        }
    }
}
