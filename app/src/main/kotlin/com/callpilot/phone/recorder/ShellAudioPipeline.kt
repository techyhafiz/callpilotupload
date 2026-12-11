/*
 * ShizuCallRecorder: FOSS Call recording powered through ADB/Shizuku!
 *  Copyright (C) 2026-present kitsumed (Med)
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  The full license text is available in the LICENSE file at the root of this project.
 *  Modified for Phonexa (2026-11-11): package name and logger references only.
 *  Taken from ShizuCallRecorder before its scrcpy removal (commit d292812).
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.callpilot.phone.recorder

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.ParcelFileDescriptor
import com.callpilot.phone.recorder.scrcpy.ScrcpyAudioCodec
import com.callpilot.phone.recorder.scrcpy.ScrcpyAudioSource
import com.callpilot.phone.recorder.scrcpy.ScrcpyConfig
import com.callpilot.phone.recorder.scrcpy.ServerExtractor
import com.callpilot.phone.recorder.RecorderLog as AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ShellAudioPipeline manages the audio-capture pipeline in the shell process.
 * AI generated Overview:
 *
 *   ┌─────────────────────────────────────────────────────────────┐
 *   │  Shell Process (UID 2000 or 0)                              │
 *   │                                                             │
 *   │  ShellService --> AudioPipeline (this class)                │
 *   │    │                                                        │
 *   │    ├── launches  scrcpy-server (app_process)                │
 *   │    │     └── connects to  LocalServerSocket                 │
 *   │    │                          │                             │
 *   │    ├── AudioRelayCoroutine ◄──┘  (socket → pipe)            │
 *   │    │         │                                              │
 *   │    │     Pipe[1] write-end (kept in Shell)                  │
 *   │    │     Pipe[0] read-end  ───────────────► App Process     │
 *   │    │                                          ScrcpyClient  │
 *   │    ├── LogConsumerCoroutine   (drain stdout)                │
 *   │    └── ProcessMonitorCoroutine (wait for exit)              │
 *   └─────────────────────────────────────────────────────────────┘
 */
class ShellAudioPipeline {
    private companion object {
        /**
         * Size of the byte buffer used when copying data from the socket to the pipe.
         * 32 KB is a balance between latency (larger = more delay per flush) and syscall
         * overhead (smaller = more read/write pairs per second).  At 16 kbps Opus the server
         * produces ≈ 2 KB/s, so 32 KB means ≈ 16 s of audio per buffer; this is fine since
         * the relay loop flushes on every read().
         */
        const val RELAY_BUFFER_SIZE = 32 * 1024

        /**
         * How long to wait for scrcpy-server to finish writing its final bytes after we call
         * [Process.destroy].  Giving it a short grace period avoids truncating the last audio
         * frame if the server is encoding when the stop request arrives.
         */
        const val PROCESS_STOP_GRACE_PERIOD_SEC = 2L
    }

    /**
     * Atomic flag that controls the relay loop and prevents concurrent sessions.
     *
     * Why [java.util.concurrent.atomic.AtomicBoolean]?  [stopRecording] can be called from any thread (e.g. the AIDL
     * thread pool) while [spawnAudioRelayCoroutine]'s loop runs on a coroutine.  AtomicBoolean
     * provides a lock-free compare-and-set operation that is visible across threads without
     * needing a `synchronized` block.
     */
    private val isRecordingActive = AtomicBoolean(false)

    // -- System resources (all nullable; null = not allocated in current session)

    /** The running scrcpy-server child process. Null when not recording. */
    private var scrcpyProcess: Process? = null

    /**
     * The Unix-domain server socket that waits for scrcpy-server to connect.
     */
    private var serverSocket: LocalServerSocket? = null

    /** The accepted connection from scrcpy-server after it dials our server socket. */
    private var clientConnection: LocalSocket? = null
    private var privateServerCopy: File? = null
    @Volatile
    private var relayThread: Thread? = null

    /**
     * Write end of the kernel pipe.  The relay coroutine copies bytes from the scrcpy-server
     * socket into this end; the app process holds the read end wrapped in a [android.os.ParcelFileDescriptor].
     *
     * **IMPORTANT**: Do NOT close this before the scrcpy-server process exits. The server may be
     * buffering its final audio frame and will write it after receiving SIGTERM. Closing the
     * write end early would cause a broken-pipe error in the relay coroutine and truncate the
     * recording.
     */
    private var audioWriteEnd: ParcelFileDescriptor? = null

    // --- Coroutine infrastructure

    /**
     * Coroutine scope for all background work in this recording session.
     */
    private var shellScope: CoroutineScope? = null

    /**
     * The relay job that copy bytes of the socket to the pipe for downstream app.
     * We keep this [shellScope] job reference so we can wait for late bytes to be relayed when shutting down in [stopRecording].
     */
    private var audioPipeRelayJob: Job? = null

    /**
     * Starts the audio-capture pipeline.
     *
     * Steps performed in this method (all in the shell process):
     *  1. Guard: reject if already recording.
     *  2. Verify scrcpy-server JAR hash
     *  3. Create a kernel pipe; keep the write-end here, return the read-end to the app.
     *  4. Open a [LocalServerSocket] and start an audio-relay coroutine that calls accept().
     *  5. Build the `app_process` launch command with scrcpy arguments.
     *  6. Start the scrcpy-server child process.
     *  7. Start log-consumer and process-monitor coroutines as background helpers.
     *
     * @param audioSource        scrcpy audio_source parameter (e.g. "mic-voice-communication").
     * @param audioCodec         scrcpy audio_codec parameter (e.g. "opus", "aac").
     * @param audioBitRate       scrcpy audio_bit_rate in bps (e.g. 16000 for 16 kbps Opus).
     * @param serverPath      Absolute path to scrcpy-server.jar in shared storage.
     * @param isDebuggingModeEnabled  When true, logs relay throughput every second.
     * @return The read-end [ParcelFileDescriptor] of the audio pipe, or null on failure.
     */
    @Synchronized
    fun startCapture(
        audioSource: String,
        audioCodec: String,
        audioBitRate: Int,
        serverPath: String,
        isDebuggingModeEnabled: Boolean
    ): ParcelFileDescriptor?  {
        if (!isRecordingActive.compareAndSet(false, true)) {
            AppLogger.w("startCapture() rejected: a session is already active")
            return null
        }

        try {
            AppLogger.i("Initialising the ShellService recording pipeline...")

            // 1. Security check: copy shared storage JAR into shell-owned 0600 file in /data/local/tmp
            // while computing SHA-256 so untrusted apps cannot swap the binary after verification (TOCTOU).
            val sourceJarFile = File(serverPath)
            if (!sourceJarFile.isFile) {
                AppLogger.w("Server JAR absent at $serverPath - aborting")
                isRecordingActive.set(false)
                return null
            }
            val tmpDir = File("/data/local/tmp")
            val stagedJar = File(tmpDir, "phonexa_scrcpy_${android.os.Process.myUid()}_${System.nanoTime()}.jar")
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            sourceJarFile.inputStream().use { input ->
                stagedJar.outputStream().use { out ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        totalBytes += r
                        if (totalBytes > 8L * 1024 * 1024) {
                            throw IOException("scrcpy-server exceeds size cap")
                        }
                        digest.update(buf, 0, r)
                        out.write(buf, 0, r)
                    }
                    out.fd.sync()
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(ScrcpyConfig.EXPECTED_SERVER_SHA256, ignoreCase = true)) {
                stagedJar.delete()
                AppLogger.w("Server JAR SHA-256 mismatch - aborting")
                isRecordingActive.set(false)
                return null
            }
            stagedJar.setReadable(false, false)
            stagedJar.setWritable(false, false)
            stagedJar.setReadable(true, true)
            stagedJar.setWritable(true, true)
            privateServerCopy = stagedJar
            val verifiedServerPath = stagedJar.absolutePath

            // 2. Create Kernel pipe for Server ShellService --> App Process communication
            // We send readEnd to the app process and keep writeEnd here.
            val pipe = ParcelFileDescriptor.createPipe()
            val pipeReadEnd  = pipe[0] // --> returned to app process
            val pipeWriteEnd = pipe[1] // --> written by ShellService relay coroutine
            audioWriteEnd = pipeWriteEnd

            // 3. Create Local Unix-domain Socket Server for the Scrcpy-Server binary
            val socketName = ScrcpyConfig.getRandomSocketName()
            // Scrcpy server binary always add ScrcpyConfig.SERVER_SOCKET_NAME_PREFIX prefix to the socket name.
            val serverFullSocketName = ScrcpyConfig.SERVER_SOCKET_NAME_PREFIX + socketName
            serverSocket = LocalServerSocket(serverFullSocketName)
            AppLogger.d("Listening on abstract socket '$serverFullSocketName'")

            // Create the scope for this session's coroutines.
            shellScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

            // Start the relay coroutine BEFORE launching scrcpy-server so the accept() call is
            // already waiting when the server connects.
            spawnAudioRelayCoroutine(isDebuggingModeEnabled)

            // 4. Build and launch scrcpy-server
            val audioSourceEnum = ScrcpyAudioSource.fromKey(audioSource)
            val audioCodecEnum  = ScrcpyAudioCodec.fromKey(audioCodec)
            val serverArgs    = ScrcpyConfig.buildServerArgs(socketName, audioSourceEnum, audioCodecEnum, audioBitRate)
            val launchCommand = mutableListOf("app_process", "/", ScrcpyConfig.SERVER_MAIN_CLASS)
            launchCommand.addAll(serverArgs)

            val scrcpyBuilder = ProcessBuilder(launchCommand).apply {
                environment()["CLASSPATH"] = verifiedServerPath
                redirectErrorStream(true)
            }
            val launchedProcess = scrcpyBuilder.start()
            scrcpyProcess = launchedProcess
            AppLogger.i("scrcpy-server launched successfully")

            // 5. Start Helper coroutines
            spawnLogConsumerCoroutine(launchedProcess)
            spawnProcessMonitorCoroutine(launchedProcess)

            AppLogger.i("Recording pipeline established. Returning pipe read-end to app process.")
            return pipeReadEnd // <- returned to RecordingForegroundService via Binder
        } catch (e: Exception) {
            AppLogger.e("Critical failure during pipeline startup: ${e.message}", e)
            isRecordingActive.set(true)
            stopCapture() // Best-effort cleanup of any partially-allocated resources.
            return null
        }

    }

    /**
     * Stops the recording pipeline and releases all resources.
     *
     * Cleanup order matters:
     *  1. Set the atomic flag to false first so the relay loop exits on its next iteration.
     *  2. Destroy scrcpy-server; give it a grace period to flush its last audio bytes.
     *  3. Cancel the coroutine scope (interrupts blocking I/O calls in relay/log/monitor).
     *  4. Close the client connection so the relay coroutine's read() unblocks.
     *  5. Close the server socket.
     *  6. Close the pipe write-end LAST so scrcpy-server can write its final bytes first.
     */
    fun stopCapture() {
        // compareAndSet(true, false): atomically checks that we ARE recording and clears the flag.
        // Returns false (and skips the body) if we were already stopped, preventing double-free.
        if (!isRecordingActive.compareAndSet(true, false)) {
            AppLogger.w( "stopRecording() called but no active session - skipping redundant cleanup")
            return
        }

        AppLogger.i("Stopping scrcpy-server process...")
        runCatching { scrcpyProcess?.destroy() }

        // Give the server up to PROCESS_STOP_GRACE_PERIOD_SEC to send its final audio bytes to the server socket.
        try {
            val exited = scrcpyProcess?.waitFor(PROCESS_STOP_GRACE_PERIOD_SEC, TimeUnit.SECONDS) ?: true
            if (!exited) {
                runCatching { scrcpyProcess?.destroyForcibly() }
            }
        } catch (e: InterruptedException) {
            runCatching { scrcpyProcess?.destroyForcibly() }
            AppLogger.w( "Interrupted while waiting for scrcpy-server exit: ${e.message}")
        }

        // Wait for the relay job unless stopCapture was invoked from the relay thread itself.
        if (Thread.currentThread() !== relayThread) {
            AppLogger.d("Waiting for relay coroutine to finish copying late bytes...")
            runCatching {
                runBlocking {
                    withTimeoutOrNull(2000L) {
                        audioPipeRelayJob?.join()
                    }
                }
            }
        }

        AppLogger.d("Cancelling all jobs running from the shell coroutine scope...")
        runCatching { shellScope?.cancel() }

        AppLogger.d("Ensuring client socket connection is closed...")
        runCatching { clientConnection?.close() }

        AppLogger.d("Closing server socket...")
        runCatching { serverSocket?.close() }

        AppLogger.d("Closing audio pipe write-end...")
        runCatching { audioWriteEnd?.close() }

        runCatching { privateServerCopy?.delete() }

        // Null out references to help GC.
        scrcpyProcess = null
        clientConnection  = null
        serverSocket      = null
        audioWriteEnd     = null
        privateServerCopy = null
        shellScope        = null
        audioPipeRelayJob = null
        relayThread       = null

        AppLogger.i("Recording pipeline stopped and all ShellService resources were released")

    }

    // Private couroutine helpers

    /**
     * Launches a coroutine that:
     *  1. Calls [LocalServerSocket.accept] to wait for scrcpy-server to connect.
     *  2. Copies all bytes from the socket input stream into the pipe write-end.
     *  3. Calls [stopRecording] when the loop exits so the app-side muxer is notified.
     *
     * @param verbose When true, logs relay throughput roughly every second.
     */
    private fun spawnAudioRelayCoroutine(verbose: Boolean) {
        audioPipeRelayJob = shellScope?.launch(Dispatchers.IO) {
            relayThread = Thread.currentThread()
            try {
                AppLogger.d("AudioRelayCoroutine: waiting for scrcpy-server connection...")
                val connection = serverSocket?.accept() ?: run {
                    AppLogger.w( "AudioRelayCoroutine: server socket was null or closed")
                    return@launch
                }
                val peerUid = runCatching { connection.peerCredentials?.uid }.getOrNull()
                if (peerUid != null && peerUid != android.os.Process.myUid()) {
                    AppLogger.w("Rejected unauthorized socket peer UID=$peerUid")
                    runCatching { connection.close() }
                    return@launch
                }
                clientConnection = connection
                AppLogger.i("AudioRelayCoroutine: scrcpy-server connected to our socket server")

                val sourceStream = connection.inputStream
                val pfd = audioWriteEnd ?: return@launch
                // Wrap FileDescriptor without owning/closing pfd here to avoid fdsan double-close;
                // stopCapture() owns and closes audioWriteEnd after scrcpy-server exits.
                val destinationStream = object : java.io.FileOutputStream(pfd.fileDescriptor) {
                    override fun close() = Unit
                }

                val buffer = ByteArray(RELAY_BUFFER_SIZE)
                var lastLogTimeMs = System.currentTimeMillis()

                // We read while isActive. We don't want to check isRecordingActive here since
                // we want keep reading late bytes from scrcpy until EOF is reached or scope is cancelled.
                while (isActive) {
                    val bytesRead = sourceStream.read(buffer)
                    if (bytesRead == -1) {
                        AppLogger.d("AudioRelayCoroutine: socket EOF - scrcpy-server disconnected")
                        break
                    }
                    destinationStream.write(buffer, 0, bytesRead)

                    // Verbose throughput logging (≈ once per second) to aid debugging.
                    if (verbose && bytesRead > 0) {
                        val now = System.currentTimeMillis()
                        if (now - lastLogTimeMs >= 1000) {
                            lastLogTimeMs = now
                            AppLogger.v( "AudioRelayCoroutine: relayed $bytesRead bytes. (Wrote to pipe).")
                        }
                    }
                }
            } catch (e: IOException) {
                // IOException here is expected when:
                //  a) stopRecording() closes the socket mid-read (produces a "Socket closed" error)
                //  b) scrcpy-server crashes and the socket is reset by peer
                if (isRecordingActive.get()) {
                    AppLogger.e("AudioRelayCoroutine: unexpected I/O error: ${e.message}", e)
                } else {
                    AppLogger.d("AudioRelayCoroutine: I/O error during shutdown (expected): ${e.message}")
                }
            } finally {
                // If we exit the relay (e.g. server crash), trigger a full stop so the app-side
                // muxer finalises the file.
                AppLogger.d("AudioRelayCoroutine finished")
                stopCapture()
            }
        }
    }

    /**
     * Launches a daemon coroutine that drains scrcpy-server's stdout/stderr.
     *
     * @param process The running scrcpy-server [Process] whose output stream to consume.
     */
    private fun spawnLogConsumerCoroutine(process: Process) {
        shellScope?.launch(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader().use { reader ->
                    // Read one line at a time until EOF or the coroutine is cancelled.
                    var line = reader.readLine()
                    while (isActive && line != null) {
                        AppLogger.i("[scrcpy-server] $line")
                        line = reader.readLine()
                    }
                }
            } catch (_: InterruptedIOException) {
                // Normal shutdown path: the scope was cancelled and the stream was closed.
                AppLogger.d("LogConsumerCoroutine: interrupted (expected during shutdown)")
            } catch (e: IOException) {
                AppLogger.e("LogConsumerCoroutine: I/O error: ${e.message}", e)
            } finally {
                AppLogger.d("LogConsumerCoroutine finished")
            }
        }
    }

    /**
     * Launches a daemon coroutine that waits for scrcpy-server to exit.
     *
     * If scrcpy-server exits with a non-zero code while recording is still active, it crashed
     * unexpectedly.  We trigger [stopRecording] so the muxer can still finalise the file with
     * whatever audio was already captured.
     *
     * @param process The running scrcpy-server [Process] to monitor.
     */
    private fun spawnProcessMonitorCoroutine(process: Process) {
        shellScope?.launch(Dispatchers.IO) {
            try {
                // waitFor() blocks until the child process exits.
                val exitCode = process.waitFor()
                if (exitCode != 0 && isRecordingActive.get()) {
                    AppLogger.e("ProcessMonitorCoroutine: scrcpy-server crashed (exit code $exitCode)")
                    stopCapture() // Trigger cleanup and file finalisation.
                } else {
                    AppLogger.i("ProcessMonitorCoroutine: scrcpy-server exited normally (code $exitCode)")
                }
            } catch (_: InterruptedException) {
                // Normal: the scope was cancelled (service stopped) before the process exited.
                AppLogger.d("ProcessMonitorCoroutine: interrupted (expected during shutdown)")
            } finally {
                AppLogger.d("ProcessMonitorCoroutine finished")
            }
        }
    }

}