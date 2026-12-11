package com.callpilot.phone.ai.bridge

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.callpilot.phone.R
import com.callpilot.phone.recorder.PhonexaShellDaemon
import io.github.muntashirakon.adb.LocalServices
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class BridgeHealth {
    ON,
    OFF,
    BROKEN,
}

enum class BridgeStatus {
    NOT_READY,
    SEARCHING_PAIRING,
    PAIRING_PORT_FOUND,
    PAIRING_IN_PROGRESS,
    STARTING_BRIDGE,
    ACTIVE,
    ERROR,
}

data class BridgeUiState(
    val status: BridgeStatus = BridgeStatus.NOT_READY,
    val isPaired: Boolean = false,
    val daemonRunning: Boolean = false,
    val isInterceptable: Boolean = false,
    val daemonUid: Int? = null,
    val pairingHost: String? = null,
    val pairingPort: Int? = null,
    val connectPort: Int? = null,
    val statusDetail: String = "Call Bridge is OFF — 1-time Wireless Debugging setup needed for SIM call audio",
    val errorMessage: String? = null,
)

val BridgeUiState.health: BridgeHealth
    get() = when {
        status == BridgeStatus.ERROR || !errorMessage.isNullOrBlank() -> BridgeHealth.BROKEN
        daemonRunning && !isInterceptable -> BridgeHealth.BROKEN
        daemonRunning -> BridgeHealth.ON
        else -> BridgeHealth.OFF
    }

/**
 * Coordinates Phonexa's lightweight self-contained Call Bridge (`PhonexaShellDaemon` @ `uid=2000`):
 * - Discovers Wireless Debugging pairing & connect ports via mDNS
 * - Posts an interactive Direct-Reply notification so users can type the 6-digit pairing code right on top of Settings
 * - Pairs & launches `PhonexaShellDaemon` directly out of Phonexa's own APK without any external Shizuku app.
 */
object PhonexaAdbBridgeManager {
    private const val PREFS_NAME = "phonexa_bridge_prefs"
    private const val KEY_SECRET_TOKEN = "daemon_secret_token"
    private const val KEY_IS_PAIRED = "wireless_adb_paired"
    private const val KEY_EXPECTED_ACTIVE = "bridge_expected_active"
    private const val KEY_EXPECTED_BOOT_COUNT = "bridge_expected_boot_count"

    private const val CHANNEL_ID = "phonexa_bridge_pairing"
    private const val PAIRING_NOTIF_ID = 42092
    const val EXTRA_PAIRING_HOST = "extra_pairing_host"
    const val EXTRA_PAIRING_PORT = "extra_pairing_port"
    const val REMOTE_INPUT_CODE_KEY = "pairing_code"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(BridgeUiState())
    val state: StateFlow<BridgeUiState> = _state.asStateFlow()

    // AdbMdns is constructed strictly with applicationContext in startDiscovery().
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var pairingMdns: AdbMdns? = null

    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var connectMdns: AdbMdns? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateSecretToken(context: Context): String {
        val p = prefs(context)
        val existing = p.getString(KEY_SECRET_TOKEN, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "")
        p.edit().putString(KEY_SECRET_TOKEN, generated).apply()
        return generated
    }

    fun isDevicePaired(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_PAIRED, false)

    fun markPaired(context: Context, paired: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_PAIRED, paired).apply()
        _state.update { it.copy(isPaired = paired) }
    }

    private fun currentBootCount(context: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(
            context.applicationContext.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
            -1,
        )
    }.getOrDefault(-1)

    suspend fun refreshStatus(context: Context): BridgeUiState = withContext(Dispatchers.IO) {
        val paired = isDevicePaired(context)
        val p = prefs(context)
        val ping = pingDaemon(context)
        if (ping != null) {
            val uid = ping.substringAfter("uid=", "").toIntOrNull()
            val intercept = sendDaemonCommand(context, "CHECK_INTERCEPT") == "OK 1"
            if (intercept) {
                p.edit()
                    .putBoolean(KEY_EXPECTED_ACTIVE, true)
                    .putInt(KEY_EXPECTED_BOOT_COUNT, currentBootCount(context))
                    .apply()
            }
            val updated = BridgeUiState(
                status = if (intercept) BridgeStatus.ACTIVE else BridgeStatus.ERROR,
                isPaired = true,
                daemonRunning = true,
                isInterceptable = intercept,
                daemonUid = uid ?: 2000,
                statusDetail = if (intercept) {
                    "Call Bridge ON (uid=${uid ?: 2000}) — Cellular AI audio ready. You can turn Wireless Debugging off."
                } else {
                    "Call Bridge Broken (uid=${uid ?: 2000}) — PSTN call audio capture is blocked."
                },
                errorMessage = if (intercept) {
                    null
                } else {
                    "Call Bridge daemon lacks call-audio permission (uid=${uid ?: 2000}). Re-activate via Wireless Debugging to fix."
                },
            )
            _state.value = updated
            updated
        } else {
            val cur = _state.value
            val expectedActive = p.getBoolean(KEY_EXPECTED_ACTIVE, false)
            val savedBoot = p.getInt(KEY_EXPECTED_BOOT_COUNT, -1)
            val nowBoot = currentBootCount(context)
            val rebooted = expectedActive && savedBoot > 0 && nowBoot > 0 && savedBoot != nowBoot
            if (rebooted) {
                p.edit().putBoolean(KEY_EXPECTED_ACTIVE, false).apply()
            }
            val inTransientSetup = cur.status == BridgeStatus.SEARCHING_PAIRING ||
                cur.status == BridgeStatus.PAIRING_PORT_FOUND ||
                cur.status == BridgeStatus.PAIRING_IN_PROGRESS ||
                cur.status == BridgeStatus.STARTING_BRIDGE
            val droppedMidSession = !inTransientSetup && ((expectedActive && !rebooted) || cur.status == BridgeStatus.ACTIVE)
            val hasExplicitError = cur.status == BridgeStatus.ERROR || !cur.errorMessage.isNullOrBlank()
            val updated = when {
                inTransientSetup -> cur.copy(
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                )
                droppedMidSession || hasExplicitError -> cur.copy(
                    status = BridgeStatus.ERROR,
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                    statusDetail = "Call Bridge Broken — daemon offline. Cellular AI voice won't work until fixed.",
                    errorMessage = cur.errorMessage
                        ?: "Call Bridge stopped unexpectedly while active. Enable Wireless Debugging briefly and tap Fix Bridge.",
                )
                else -> cur.copy(
                    status = BridgeStatus.NOT_READY,
                    isPaired = paired,
                    daemonRunning = false,
                    isInterceptable = false,
                    daemonUid = null,
                    statusDetail = when {
                        rebooted -> "Call Bridge is OFF after phone restart. Turn Wireless Debugging ON briefly and tap Turn On."
                        paired -> "Call Bridge is OFF. Turn Wireless Debugging ON briefly and tap Turn On for AI voice."
                        else -> "Call Bridge is OFF. Complete 1-time Wireless Debugging setup for SIM call audio."
                    },
                    errorMessage = null,
                )
            }
            _state.value = updated
            updated
        }
    }

    fun startPairingWatcher(context: Context) {
        val appCtx = context.applicationContext
        stopWatchers()

        _state.update {
            it.copy(
                status = BridgeStatus.SEARCHING_PAIRING,
                isPaired = isDevicePaired(appCtx),
                statusDetail = "Searching for Wireless Debugging pairing service... Open 'Pair device with pairing code' in Settings.",
                errorMessage = null,
            )
        }
        postPairingNotification(
            context = appCtx,
            title = "Waiting for Pairing Code screen...",
            body = "Open Settings → Wireless Debugging → Pair device with pairing code.",
            host = null,
            port = null,
            allowReply = false,
        )

        val mdns = AdbMdns(appCtx, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { hostAddress, port ->
            if (port > 0) {
                val host = hostAddress?.hostAddress ?: "127.0.0.1"
                _state.update {
                    it.copy(
                        status = BridgeStatus.PAIRING_PORT_FOUND,
                        pairingHost = host,
                        pairingPort = port,
                        statusDetail = "Pairing port found ($port) — enter the 6-digit code in the notification or below.",
                        errorMessage = null,
                    )
                }
                postPairingNotification(
                    context = appCtx,
                    title = "Pairing Port Found ($port)",
                    body = "Tap Reply below and enter the 6-digit pairing code.",
                    host = host,
                    port = port,
                    allowReply = true,
                )
            }
        }
        pairingMdns = mdns
        runCatching { mdns.start() }

        // Also listen for normal TLS connect port simultaneously
        val connMdns = AdbMdns(appCtx, AdbMdns.SERVICE_TYPE_TLS_CONNECT) { _, port ->
            if (port > 0) {
                _state.update { it.copy(connectPort = port) }
            }
        }
        connectMdns = connMdns
        runCatching { connMdns.start() }
    }

    fun stopWatchers() {
        runCatching { pairingMdns?.stop() }
        runCatching { connectMdns?.stop() }
        pairingMdns = null
        connectMdns = null
    }

    suspend fun pairAndStartBridge(
        context: Context,
        pairingCode: String,
        explicitHost: String? = null,
        explicitPort: Int? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val cleanCode = pairingCode.filter { it.isDigit() }
        if (cleanCode.length != 6) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Enter a valid 6-digit Wireless Debugging pairing code.",
                )
            }
            return@withContext false
        }

        val host = explicitHost?.takeIf { it.isNotBlank() }
            ?: _state.value.pairingHost
            ?: "127.0.0.1"
        val port = explicitPort ?: _state.value.pairingPort
        if (port == null || port <= 0) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing port not found yet. Open 'Pair device with pairing code' in Settings (or enter port manually).",
                )
            }
            return@withContext false
        }

        _state.update {
            it.copy(
                status = BridgeStatus.PAIRING_IN_PROGRESS,
                statusDetail = "Pairing with Wireless Debugging ($host:$port)...",
                errorMessage = null,
            )
        }

        val adb = PhonexaAdbConnectionManager.getInstance(appCtx)
        val paired = try {
            adb.pair(host, port, cleanCode)
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing failed: ${t.message ?: t.javaClass.simpleName}",
                )
            }
            postPairingNotification(
                context = appCtx,
                title = "Pairing Failed",
                body = t.message ?: "Check code and try again.",
                host = host,
                port = port,
                allowReply = true,
            )
            return@withContext false
        }

        if (!paired) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Pairing rejected — double-check the 6-digit code and port.",
                )
            }
            return@withContext false
        }

        markPaired(appCtx, true)
        stopPairingWatchOnly()
        return@withContext startBridgeViaWirelessAdb(appCtx)
    }

    suspend fun startBridgeViaWirelessAdb(
        context: Context,
        explicitConnectHost: String? = null,
        explicitConnectPort: Int? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (pingDaemon(appCtx) != null) {
            refreshStatus(appCtx)
            cancelPairingNotification(appCtx)
            return@withContext true
        }

        _state.update {
            it.copy(
                status = BridgeStatus.STARTING_BRIDGE,
                statusDetail = "Connecting via Wireless Debugging to start Call Bridge...",
                errorMessage = null,
            )
        }

        val adb = PhonexaAdbConnectionManager.getInstance(appCtx)
        val connected = try {
            val portHint = explicitConnectPort?.takeIf { it > 0 } ?: _state.value.connectPort
            val hostHint = explicitConnectHost?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
            if (adb.isConnected) {
                true
            } else {
                var ok = if (explicitConnectPort != null && explicitConnectPort > 0) {
                    runCatching { adb.connect(hostHint, explicitConnectPort) }.getOrDefault(false)
                } else {
                    false
                }
                if (!ok) {
                    ok = runCatching { adb.autoConnect(appCtx, 6_000) }.getOrDefault(false)
                }
                if (!ok && portHint != null && portHint > 0) {
                    ok = runCatching { adb.connect(hostHint, portHint) }.getOrDefault(false)
                }
                ok
            }
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Connect failed: ${t.message ?: "Ensure Wireless Debugging is ON"}",
                )
            }
            return@withContext false
        }

        if (!connected) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Could not connect to Wireless Debugging. Turn Wireless Debugging ON briefly, then tap Fix / Turn On.",
                )
            }
            return@withContext false
        }

        markPaired(appCtx, true)
        val secret = getOrCreateSecretToken(appCtx)
        val pkg = appCtx.packageName
        val apkPath = appCtx.applicationInfo?.sourceDir?.takeIf { it.isNotBlank() }

        try {
            val stream = adb.openStream(LocalServices.SHELL, "")
            val apkExpr = if (apkPath != null) "'$apkPath'" else "\$(pm path $pkg | head -n 1 | cut -d: -f2 | tr -d '\\r')"
            val launchCmd = "pkill -f PhonexaShellDaemon 2>/dev/null || true; " +
                "sleep 0.1; " +
                "CLASSPATH=$apkExpr setsid app_process /system/bin " +
                "com.callpilot.phone.recorder.PhonexaShellDaemon '$secret' '${PhonexaShellDaemon.DEFAULT_CONTROL_PORT}' " +
                ">/data/local/tmp/phonexa_bridge.log 2>&1 </dev/null & " +
                "sleep 0.4; echo PHONEXA_LAUNCH_DONE\n" +
                "exit\n"
            val writer = BufferedWriter(OutputStreamWriter(stream.openOutputStream(), StandardCharsets.UTF_8))
            writer.write(launchCmd)
            writer.flush()
            // Drain shell output briefly so adbd completes setsid spawn before stream teardown.
            runCatching {
                stream.openInputStream().use { inStream ->
                    val buf = ByteArray(1024)
                    val deadline = System.currentTimeMillis() + 2_000L
                    while (System.currentTimeMillis() < deadline) {
                        val avail = inStream.available()
                        if (avail > 0) {
                            val n = inStream.read(buf, 0, minOf(avail, buf.size))
                            if (n <= 0) break
                            if (String(buf, 0, n, StandardCharsets.UTF_8).contains("PHONEXA_LAUNCH_DONE")) break
                        } else {
                            Thread.sleep(50)
                        }
                    }
                }
            }
            runCatching { stream.close() }
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Failed starting daemon over ADB shell: ${t.message}",
                )
            }
            return@withContext false
        }

        // Wait briefly for PhonexaShellDaemon to bind 127.0.0.1:47291
        var alive = false
        for (i in 0 until 25) {
            if (pingDaemon(appCtx) != null) {
                alive = true
                break
            }
            delay(150)
        }

        runCatching { adb.disconnect() }
        stopWatchers()

        if (!alive) {
            _state.update {
                it.copy(
                    status = BridgeStatus.ERROR,
                    errorMessage = "Daemon did not respond after launch. Check Wireless Debugging and retry.",
                )
            }
            return@withContext false
        }

        refreshStatus(appCtx)
        postSuccessNotification(appCtx)
        return@withContext true
    }

    fun pingDaemon(context: Context): String? {
        val resp = sendDaemonCommand(context, "PING") ?: return null
        return if (resp.startsWith("OK PONG")) resp else null
    }

    fun sendDaemonCommand(context: Context, command: String): String? {
        val token = getOrCreateSecretToken(context)
        val socket = Socket()
        return try {
            socket.connect(
                InetSocketAddress(
                    InetAddress.getByName("127.0.0.1"),
                    PhonexaShellDaemon.DEFAULT_CONTROL_PORT,
                ),
                400,
            )
            socket.soTimeout = 1_800
            socket.tcpNoDelay = true
            BufferedWriter(OutputStreamWriter(socket.outputStream, StandardCharsets.UTF_8)).use { w ->
                BufferedReader(InputStreamReader(socket.inputStream, StandardCharsets.UTF_8)).use { r ->
                    w.write("$token $command")
                    w.newLine()
                    w.flush()
                    r.readLine()
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    fun openWirelessDebuggingSettings(context: Context): Boolean {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(devIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                false
            }.getOrDefault(false)
        }
    }

    private fun stopPairingWatchOnly() {
        runCatching { pairingMdns?.stop() }
        pairingMdns = null
    }

    private fun postPairingNotification(
        context: Context,
        title: String,
        body: String,
        host: String?,
        port: Int?,
        allowReply: Boolean,
    ) {
        ensureNotificationChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_vector)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(false)
            .setOngoing(true)

        if (allowReply && port != null) {
            val remoteInput = RemoteInput.Builder(REMOTE_INPUT_CODE_KEY)
                .setLabel("Enter 6-digit pairing code")
                .build()
            val replyIntent = Intent(context, AdbPairingReplyReceiver::class.java).apply {
                putExtra(EXTRA_PAIRING_HOST, host ?: "127.0.0.1")
                putExtra(EXTRA_PAIRING_PORT, port)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingReply = PendingIntent.getBroadcast(context, PAIRING_NOTIF_ID, replyIntent, flags)
            val action = NotificationCompat.Action.Builder(
                R.drawable.ic_phone_vector,
                "Enter Code",
                pendingReply,
            ).addRemoteInput(remoteInput).build()
            builder.addAction(action)
        }

        nm.notify(PAIRING_NOTIF_ID, builder.build())
    }

    private fun postSuccessNotification(context: Context) {
        ensureNotificationChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_phone_vector)
            .setContentTitle("CallPilot Call Bridge Active!")
            .setContentText("Ready for AI calls. You can turn Wireless Debugging OFF now.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOngoing(false)
        nm.notify(PAIRING_NOTIF_ID, builder.build())
    }

    fun cancelPairingNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(PAIRING_NOTIF_ID)
    }

    private fun ensureNotificationChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "CallPilot Call Bridge Pairing",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        }
    }
}
