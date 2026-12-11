package com.callpilot.phone.ai.bridge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.callpilot.phone.activities.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class AutoSetupPhase {
    IDLE,
    NEEDS_OVERLAY,
    NEEDS_ACCESSIBILITY,
    WAITING_DEV_OPTIONS,
    NAVIGATING_WIRELESS_DEBUG,
    PAIRING_AND_STARTING,
    DONE,
    ERROR,
}

data class AutoSetupUiState(
    val phase: AutoSetupPhase = AutoSetupPhase.IDLE,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false,
    val devOptionsEnabled: Boolean = false,
    val statusText: String = "",
    val errorText: String? = null,
)

/**
 * Coordinates the user-requested Overlay + Accessibility guided Auto-Setup flow:
 * 1. Requests Overlay (`SYSTEM_ALERT_WINDOW`) + Accessibility permissions.
 * 2. If Developer Options is OFF, opens About Phone / Version and shows a Light-Theme overlay
 *    guiding the user to tap Build/Version number 7 times (and enter PIN if asked).
 * 3. As soon as Developer Options is ON, launches Developer Options and lets
 *    [PhonexaBridgeSetupAccessibilityService] toggle Wireless Debugging, extract the pairing/connect
 *    details, pair + launch [com.callpilot.phone.recorder.PhonexaShellDaemon], and return to Phonexa.
 */
object BridgeAutoSetupController {
    private const val WATCHDOG_TIMEOUT_MS = 120_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AutoSetupUiState())
    val state: StateFlow<AutoSetupUiState> = _state.asStateFlow()

    private val actionInFlight = AtomicBoolean(false)

    @Volatile
    var forcePairingFallback: Boolean = false
        private set

    @Volatile
    private var watchdogJob: Job? = null

    @Volatile
    private var devOptionsPollJob: Job? = null

    val isSessionActive: Boolean
        get() = when (_state.value.phase) {
            AutoSetupPhase.WAITING_DEV_OPTIONS,
            AutoSetupPhase.NAVIGATING_WIRELESS_DEBUG,
            AutoSetupPhase.PAIRING_AND_STARTING,
            -> true
            else -> false
        }

    fun hasOverlayPermission(context: Context): Boolean =
        Settings.canDrawOverlays(context.applicationContext)

    fun isDeveloperOptionsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(
            context.applicationContext.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            0,
        ) == 1
    }.getOrDefault(false)

    fun isWirelessDebuggingEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(
            context.applicationContext.contentResolver,
            "adb_wifi_enabled",
            0,
        ) == 1
    }.getOrDefault(false)

    fun isAccessibilityEnabled(context: Context): Boolean {
        if (PhonexaBridgeSetupAccessibilityService.isConnected) return true
        val appCtx = context.applicationContext
        val enabled = runCatching {
            Settings.Secure.getString(
                appCtx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
        }.getOrNull().orEmpty()
        val pkg = appCtx.packageName
        val fullName = "$pkg/${PhonexaBridgeSetupAccessibilityService::class.java.name}"
        val shortName = "$pkg/.ai.bridge.PhonexaBridgeSetupAccessibilityService"
        return enabled.split(':').any { entry ->
            entry.equals(fullName, ignoreCase = true) ||
                entry.equals(shortName, ignoreCase = true)
        }
    }

    fun refreshPermissions(context: Context) {
        val appCtx = context.applicationContext
        val overlay = hasOverlayPermission(appCtx)
        val a11y = isAccessibilityEnabled(appCtx)
        val dev = isDeveloperOptionsEnabled(appCtx)
        _state.update {
            it.copy(
                hasOverlay = overlay,
                hasAccessibility = a11y,
                devOptionsEnabled = dev,
            )
        }
    }

    fun startAutoSetup(context: Context) {
        val appCtx = context.applicationContext
        refreshPermissions(appCtx)
        forcePairingFallback = false
        actionInFlight.set(false)

        if (!hasOverlayPermission(appCtx)) {
            _state.update {
                it.copy(
                    phase = AutoSetupPhase.NEEDS_OVERLAY,
                    statusText = "Allow 'Display over other apps' for CallPilot, then return.",
                    errorText = null,
                )
            }
            openOverlayPermissionSettings(appCtx)
            return
        }

        if (!isAccessibilityEnabled(appCtx)) {
            _state.update {
                it.copy(
                    phase = AutoSetupPhase.NEEDS_ACCESSIBILITY,
                    statusText = "Enable 'CallPilot Call Bridge Setup' in Accessibility.",
                    errorText = null,
                )
            }
            openAccessibilitySettings(appCtx)
            return
        }

        continueAfterPermissions(appCtx)
    }

    fun resumeAfterPermissionReturn(context: Context) {
        val appCtx = context.applicationContext
        refreshPermissions(appCtx)
        val phase = _state.value.phase
        if (phase == AutoSetupPhase.NEEDS_OVERLAY && hasOverlayPermission(appCtx)) {
            startAutoSetup(appCtx)
        } else if (phase == AutoSetupPhase.NEEDS_ACCESSIBILITY && isAccessibilityEnabled(appCtx)) {
            continueAfterPermissions(appCtx)
        }
    }

    fun onAccessibilityServiceConnected(context: Context) {
        val appCtx = context.applicationContext
        refreshPermissions(appCtx)
        if (_state.value.phase == AutoSetupPhase.NEEDS_ACCESSIBILITY) {
            continueAfterPermissions(appCtx)
        }
    }

    fun openOverlayPermissionSettings(context: Context): Boolean {
        val appCtx = context.applicationContext
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${appCtx.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appCtx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (hasOverlayPermission(appCtx)) {
            BridgeGuideOverlay.showOrUpdate(
                context = appCtx,
                title = "Step 1: Enable Accessibility",
                message = "Open Downloaded apps → CallPilot Call Bridge Setup → Turn ON. (If Android shows 'Restricted setting', allow it in App Info ⋮ first.)",
                onCancel = { cancelAutoSetup(appCtx) },
            )
            startWatchdog(appCtx)
        }
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appCtx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun continueAfterPermissions(context: Context) {
        val appCtx = context.applicationContext
        refreshPermissions(appCtx)
        actionInFlight.set(false)
        startWatchdog(appCtx)

        if (!isDeveloperOptionsEnabled(appCtx)) {
            _state.update {
                it.copy(
                    phase = AutoSetupPhase.WAITING_DEV_OPTIONS,
                    statusText = "Waiting for Developer options (tap Build/Version number 7 times)...",
                    errorText = null,
                )
            }
            BridgeGuideOverlay.showOrUpdate(
                context = appCtx,
                title = "Enable Developer Options",
                message = "Tap 'Build number' (or 'Version number') 7 times and enter your screen PIN if prompted. CallPilot will automate everything next!",
                onCancel = { cancelAutoSetup(appCtx) },
            )
            openAboutDeviceSettings(appCtx)
            startDeveloperOptionsPolling(appCtx)
        } else {
            startWirelessDebugPhase(appCtx)
        }
    }

    fun startWirelessDebugPhase(context: Context) {
        val appCtx = context.applicationContext
        devOptionsPollJob?.cancel()
        devOptionsPollJob = null
        PhonexaBridgeSetupAccessibilityService.resetStepState()
        _state.update {
            it.copy(
                phase = AutoSetupPhase.NAVIGATING_WIRELESS_DEBUG,
                devOptionsEnabled = true,
                statusText = "Automating Wireless Debugging setup...",
                errorText = null,
            )
        }
        BridgeGuideOverlay.showOrUpdate(
            context = appCtx,
            title = "Automating Wireless Debugging",
            message = "CallPilot is opening Developer options and configuring Wireless Debugging automatically...",
            onCancel = { cancelAutoSetup(appCtx) },
        )
        openDeveloperOptions(appCtx)
    }

    fun onConnectEndpointCaptured(context: Context, endpoint: ExtractedEndpoint) {
        val appCtx = context.applicationContext
        if (!actionInFlight.compareAndSet(false, true)) return

        _state.update {
            it.copy(
                phase = AutoSetupPhase.PAIRING_AND_STARTING,
                statusText = "Connecting to ${endpoint.host}:${endpoint.port}...",
                errorText = null,
            )
        }
        BridgeGuideOverlay.showOrUpdate(
            context = appCtx,
            title = "Starting Call Bridge...",
            message = "Connecting over Wireless Debugging (${endpoint.host}:${endpoint.port})...",
            onCancel = { cancelAutoSetup(appCtx) },
        )

        scope.launch {
            val ok = PhonexaAdbBridgeManager.startBridgeViaWirelessAdb(
                context = appCtx,
                explicitConnectHost = endpoint.host,
                explicitConnectPort = endpoint.port,
            )
            if (ok) {
                finishSuccess(appCtx)
            } else {
                // Saved key may no longer be trusted on device; fall back to 6-digit pairing.
                PhonexaAdbBridgeManager.markPaired(appCtx, false)
                forcePairingFallback = true
                actionInFlight.set(false)
                _state.update {
                    it.copy(
                        phase = AutoSetupPhase.NAVIGATING_WIRELESS_DEBUG,
                        statusText = "Quick connect failed — switching to 6-digit pairing...",
                    )
                }
                BridgeGuideOverlay.showOrUpdate(
                    context = appCtx,
                    title = "Pairing Device...",
                    message = "Opening 'Pair device with pairing code' automatically...",
                    onCancel = { cancelAutoSetup(appCtx) },
                )
                PhonexaBridgeSetupAccessibilityService.requestRescan(resetPairingClick = true)
            }
        }
    }

    fun onPairingCaptured(context: Context, info: ExtractedPairingInfo) {
        val appCtx = context.applicationContext
        if (!actionInFlight.compareAndSet(false, true)) return

        _state.update {
            it.copy(
                phase = AutoSetupPhase.PAIRING_AND_STARTING,
                statusText = "Pairing code ${info.code} on ${info.host}:${info.port}...",
                errorText = null,
            )
        }
        BridgeGuideOverlay.showOrUpdate(
            context = appCtx,
            title = "Pairing & Starting Bridge...",
            message = "Using captured code ${info.code} (${info.host}:${info.port})...",
            onCancel = { cancelAutoSetup(appCtx) },
        )

        scope.launch {
            val ok = PhonexaAdbBridgeManager.pairAndStartBridge(
                context = appCtx,
                pairingCode = info.code,
                explicitHost = info.host,
                explicitPort = info.port,
            )
            if (ok) {
                finishSuccess(appCtx)
            } else {
                val msg = PhonexaAdbBridgeManager.state.value.errorMessage
                    ?: "Auto-pairing failed. Check code/port and try again."
                cancelAutoSetup(appCtx, msg)
            }
        }
    }

    fun updateOverlayMessage(context: Context, title: String, message: String) {
        BridgeGuideOverlay.showOrUpdate(
            context = context.applicationContext,
            title = title,
            message = message,
            onCancel = { cancelAutoSetup(context.applicationContext) },
        )
    }

    fun cancelAutoSetup(context: Context, error: String? = null) {
        val appCtx = context.applicationContext
        watchdogJob?.cancel()
        watchdogJob = null
        devOptionsPollJob?.cancel()
        devOptionsPollJob = null
        actionInFlight.set(false)
        forcePairingFallback = false
        BridgeGuideOverlay.dismiss(appCtx)
        _state.update {
            it.copy(
                phase = if (error != null) AutoSetupPhase.ERROR else AutoSetupPhase.IDLE,
                statusText = if (error != null) "" else "Auto-Setup cancelled.",
                errorText = error,
            )
        }
    }

    private suspend fun finishSuccess(appCtx: Context) {
        watchdogJob?.cancel()
        watchdogJob = null
        devOptionsPollJob?.cancel()
        devOptionsPollJob = null
        forcePairingFallback = false
        BridgeGuideOverlay.showOrUpdate(
            context = appCtx,
            title = "Call Bridge Active!",
            message = "CallPilot Call Bridge is running. Returning to CallPilot...",
            onCancel = { cancelAutoSetup(appCtx) },
        )
        delay(1_100)
        BridgeGuideOverlay.dismiss(appCtx)
        actionInFlight.set(false)
        _state.update {
            it.copy(
                phase = AutoSetupPhase.DONE,
                statusText = "Call Bridge is Active!",
                errorText = null,
            )
        }
        returnToPhonexa(appCtx)
    }

    private fun startDeveloperOptionsPolling(appCtx: Context) {
        devOptionsPollJob?.cancel()
        devOptionsPollJob = scope.launch {
            while (_state.value.phase == AutoSetupPhase.WAITING_DEV_OPTIONS) {
                if (isDeveloperOptionsEnabled(appCtx)) {
                    startWirelessDebugPhase(appCtx)
                    return@launch
                }
                delay(500)
            }
        }
    }

    private fun startWatchdog(appCtx: Context) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            delay(WATCHDOG_TIMEOUT_MS)
            if (isSessionActive || _state.value.phase == AutoSetupPhase.NEEDS_ACCESSIBILITY) {
                cancelAutoSetup(appCtx, "Auto-Setup timed out after 2 minutes. Please try again.")
            }
        }
    }

    private fun openAboutDeviceSettings(context: Context) {
        val intent = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun openDeveloperOptions(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun returnToPhonexa(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        runCatching { context.startActivity(intent) }
    }
}
