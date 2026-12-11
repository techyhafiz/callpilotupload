package com.callpilot.phone.recorder

import android.os.Process
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.system.exitProcess

/**
 * Self-contained ADB-shell daemon (`uid=2000`) launched directly from Phonexa's own APK via
 * `app_process` over Wireless Debugging — zero external Shizuku app required.
 *
 * Listens on loopback TCP (`127.0.0.1:47291`, avoiding Android 16 SELinux blocks on
 * cross-domain `untrusted_app -> shell` UNIX domain sockets), authenticates every command
 * with a per-installation constant-time secret token, and delegates full-duplex SIM audio
 * capture/injection + physical mic muting to [ShellAiCallBridge].
 */
@Keep
object PhonexaShellDaemon {
    const val DEFAULT_CONTROL_PORT = 47291
    const val DEFAULT_CONTROL_SOCKET = "phonexa_call_bridge_ctl"

    private val callBridge = ShellAiCallBridge()

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty() || args[0].isBlank()) {
            System.err.println("PhonexaShellDaemon: missing secret token argument")
            exitProcess(2)
        }
        val secretToken = args[0].trim()
        val controlPort = args.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in 1024..65535 }
            ?: DEFAULT_CONTROL_PORT

        Runtime.getRuntime().addShutdownHook(Thread {
            runCatching { callBridge.stopBridge() }
        })

        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), controlPort))
            }
        } catch (t: Throwable) {
            System.err.println("PhonexaShellDaemon: unable to bind 127.0.0.1:$controlPort: ${t.message}")
            exitProcess(1)
        }

        println("PHONEXA_DAEMON_READY uid=${Process.myUid()} port=${server.localPort}")
        System.out.flush()

        var keepRunning = true
        while (keepRunning) {
            val client: Socket = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            try {
                client.soTimeout = 4_000
                client.tcpNoDelay = true
                BufferedReader(InputStreamReader(client.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    BufferedWriter(OutputStreamWriter(client.outputStream, StandardCharsets.UTF_8)).use { writer ->
                        val line = reader.readLine()?.trim().orEmpty()
                        val outcome = handleCommandLine(
                            line = line,
                            expectedToken = secretToken,
                            bridge = callBridge,
                            uidProvider = { Process.myUid() },
                        )
                        writer.write(outcome.responseLine)
                        writer.newLine()
                        writer.flush()
                        if (outcome.shouldShutdown) {
                            keepRunning = false
                        }
                    }
                }
            } catch (_: Throwable) {
                // Ignore transient client socket failures.
            } finally {
                runCatching { client.close() }
            }
        }

        runCatching { callBridge.stopBridge() }
        runCatching { server.close() }
        exitProcess(0)
    }

    internal data class CommandOutcome(
        val responseLine: String,
        val shouldShutdown: Boolean = false,
    )

    internal fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8),
        )
    }

    internal fun handleCommandLine(
        line: String,
        expectedToken: String,
        bridge: ShellAiCallBridge,
        uidProvider: () -> Int = { 2000 },
    ): CommandOutcome {
        val parts = line.split(' ', limit = 3)
        if (parts.size < 2 || !constantTimeEquals(parts[0], expectedToken)) {
            return CommandOutcome("ERR UNAUTHORIZED")
        }
        val cmd = parts[1].uppercase()
        val arg = parts.getOrNull(2)?.trim().orEmpty()

        return when (cmd) {
            "PING" -> CommandOutcome("OK PONG uid=${uidProvider()}")
            "CHECK_INTERCEPT" -> {
                val ok = bridge.isCallAudioInterceptable()
                CommandOutcome(if (ok) "OK 1" else "OK 0")
            }
            "START_AUDIO" -> {
                if (arg.isBlank()) {
                    CommandOutcome("ERR MISSING_SOCKET")
                } else {
                    val started = bridge.startBridge(arg)
                    CommandOutcome(if (started) "OK 1" else "ERR BRIDGE_START_FAILED")
                }
            }
            "START_AUDIO_TCP" -> {
                if (arg.isBlank()) {
                    CommandOutcome("ERR MISSING_TOKEN")
                } else {
                    val port = bridge.startTcpBridge(arg)
                    if (port > 0) CommandOutcome("OK $port") else CommandOutcome("ERR BRIDGE_START_FAILED")
                }
            }
            "STOP_AUDIO" -> {
                bridge.stopBridge()
                CommandOutcome("OK")
            }
            "FLUSH_TX" -> {
                bridge.flushTxAudio()
                CommandOutcome("OK")
            }
            "SET_MIC_MUTE" -> {
                val mute = arg == "1" || arg.equals("true", ignoreCase = true)
                bridge.setPhysicalMicMuted(mute)
                CommandOutcome("OK")
            }
            "DIAG_STATS" -> CommandOutcome("OK ${bridge.diagnosticSummary()}")
            "SHUTDOWN" -> {
                bridge.stopBridge()
                CommandOutcome("OK BYE", shouldShutdown = true)
            }
            else -> CommandOutcome("ERR UNKNOWN_CMD")
        }
    }
}
