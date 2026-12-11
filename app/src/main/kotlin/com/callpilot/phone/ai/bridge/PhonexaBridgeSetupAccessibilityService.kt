package com.callpilot.phone.ai.bridge

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Automated Settings navigator for Phonexa's guided Call Bridge Auto-Setup.
 * Immediately returns without scanning or inspecting any screen whenever
 * [BridgeAutoSetupController.isSessionActive] is `false`.
 */
class PhonexaBridgeSetupAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var lastActionAtMs: Long = 0L

        @Volatile
        private var lastToggleAtMs: Long = 0L

        @Volatile
        private var tappedVersionSubmenu: Boolean = false

        @Volatile
        private var devOptionsScrollAttempts: Int = 0

        @Volatile
        private var wirelessDetailScrollAttempts: Int = 0

        @Volatile
        private var instance: PhonexaBridgeSetupAccessibilityService? = null

        @Volatile
        private var pairingClickSent: Boolean = false

        fun resetStepState() {
            tappedVersionSubmenu = false
            devOptionsScrollAttempts = 0
            wirelessDetailScrollAttempts = 0
            pairingClickSent = false
            lastActionAtMs = 0L
            lastToggleAtMs = 0L
        }

        fun requestRescan(resetPairingClick: Boolean = true) {
            if (!BridgeAutoSetupController.isSessionActive) return
            if (resetPairingClick) {
                pairingClickSent = false
                wirelessDetailScrollAttempts = 0
            }
            lastActionAtMs = 0L
            Handler(Looper.getMainLooper()).post {
                val svc = instance ?: return@post
                if (!BridgeAutoSetupController.isSessionActive) return@post
                val root = runCatching { svc.rootInActiveWindow }.getOrNull() ?: return@post
                svc.inspectAndAct(root, System.currentTimeMillis())
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isConnected = true
        BridgeAutoSetupController.onAccessibilityServiceConnected(applicationContext)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        isConnected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        isConnected = false
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!BridgeAutoSetupController.isSessionActive) return

        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty() && !pkg.contains("settings", ignoreCase = true)) return

        val root = rootInActiveWindow ?: return
        val now = System.currentTimeMillis()
        if (now - lastActionAtMs < 550L) return

        inspectAndAct(root, now)
    }

    private fun inspectAndAct(root: AccessibilityNodeInfo, now: Long) {
        val allNodes = collectNodes(root)
        val allTexts = allNodes.mapNotNull { n ->
            n.text?.toString()?.takeIf { it.isNotBlank() }
                ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        }

        when (BridgeAutoSetupController.state.value.phase) {
            AutoSetupPhase.WAITING_DEV_OPTIONS -> handleWaitingDevOptions(allNodes, allTexts, now)
            AutoSetupPhase.NAVIGATING_WIRELESS_DEBUG -> handleWirelessDebugNavigation(root, allNodes, allTexts, now)
            else -> Unit
        }
    }

    private fun handleWaitingDevOptions(
        nodes: List<AccessibilityNodeInfo>,
        texts: List<String>,
        now: Long,
    ) {
        if (BridgeAutoSetupController.isDeveloperOptionsEnabled(applicationContext)) {
            BridgeAutoSetupController.startWirelessDebugPhase(applicationContext)
            return
        }

        val buildNodeVisible = texts.any { BridgeAutoSetupParser.isBuildNumberLabel(it) }
        if (buildNodeVisible) {
            BridgeAutoSetupController.updateOverlayMessage(
                context = applicationContext,
                title = "Tap 7 Times Now",
                message = "Tap 'Build number' / 'Version number' 7 times right below, and enter your PIN if prompted.",
            )
            return
        }

        if (!tappedVersionSubmenu) {
            val submenuLabel = nodes.firstOrNull { node ->
                val txt = node.text?.toString().orEmpty()
                BridgeAutoSetupParser.isVersionSubmenuLabel(txt)
            }
            if (submenuLabel != null && clickRow(submenuLabel)) {
                tappedVersionSubmenu = true
                lastActionAtMs = now
            }
        }
    }

    private fun handleWirelessDebugNavigation(
        root: AccessibilityNodeInfo,
        nodes: List<AccessibilityNodeInfo>,
        texts: List<String>,
        now: Long,
    ) {
        // Priority 1: Handle "Allow wireless debugging on this network?" dialog.
        if (BridgeAutoSetupParser.isAllowWirelessDialog(texts)) {
            val alwaysAllowNode = nodes.firstOrNull { n ->
                val txt = n.text?.toString().orEmpty()
                BridgeAutoSetupParser.isAlwaysAllowCheckboxLabel(txt)
            }
            if (alwaysAllowNode != null) {
                val checkable = findCheckable(alwaysAllowNode)
                if (checkable != null && !checkable.isChecked) {
                    if (checkable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        lastActionAtMs = now
                        return
                    }
                }
            }
            val allowBtn = nodes.firstOrNull { n ->
                val txt = n.text?.toString().orEmpty()
                n.isClickable && BridgeAutoSetupParser.isAllowButtonLabel(txt)
            }
            if (allowBtn != null && allowBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastActionAtMs = now
                lastToggleAtMs = now
                return
            }
        }

        // Priority 2: Capture 6-digit pairing code + IP:port if the pairing dialog is visible.
        val pairingInfo = BridgeAutoSetupParser.extractPairingInfo(texts)
        if (pairingInfo != null) {
            BridgeAutoSetupController.onPairingCaptured(applicationContext, pairingInfo)
            return
        }

        // Priority 3: Check if we are inside the Wireless debugging detail screen.
        val onWirelessDetailScreen = texts.any { raw ->
            val t = raw.lowercase()
            t.contains("pair device with pairing code") ||
                t.contains("pair using qr code") ||
                t.contains("use wireless debugging") ||
                t.contains("ip address & port") ||
                t.contains("paired devices")
        }

        if (onWirelessDetailScreen) {
            val wirelessEnabled = BridgeAutoSetupController.isWirelessDebuggingEnabled(applicationContext)
            if (!wirelessEnabled) {
                if (now - lastToggleAtMs > 1_200L) {
                    val switchNode = findMainSwitch(nodes)
                    if (switchNode != null && clickRowOrSwitch(switchNode)) {
                        lastActionAtMs = now
                        lastToggleAtMs = now
                    }
                }
                return
            }

            // Wireless Debugging is ON!
            val shouldTrySavedConnect = PhonexaAdbBridgeManager.isDevicePaired(applicationContext) &&
                !BridgeAutoSetupController.forcePairingFallback

            if (shouldTrySavedConnect) {
                val endpoint = BridgeAutoSetupParser.extractEndpoint(texts)
                if (endpoint != null) {
                    BridgeAutoSetupController.onConnectEndpointCaptured(applicationContext, endpoint)
                    return
                }
            }

            // Need 6-digit pairing dialog: click "Pair device with pairing code".
            if (!pairingClickSent) {
                val pairNode = nodes.firstOrNull { n ->
                    val txt = n.text?.toString().orEmpty()
                    BridgeAutoSetupParser.isPairWithCodeLabel(txt)
                }
                if (pairNode != null && clickRow(pairNode)) {
                    pairingClickSent = true
                    lastActionAtMs = now
                    return
                }
                if (wirelessDetailScrollAttempts < 5) {
                    val scrollable = nodes.firstOrNull { it.isScrollable }
                    if (scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) {
                        wirelessDetailScrollAttempts++
                        lastActionAtMs = now
                    }
                }
            }
            return
        }

        // Priority 4: Still on Developer options list -> find "Wireless debugging" row & open it.
        val wirelessRowText = nodes.firstOrNull { n ->
            val txt = n.text?.toString().orEmpty()
            BridgeAutoSetupParser.isWirelessDebuggingLabel(txt)
        }
        if (wirelessRowText != null) {
            if (clickRowContainerAvoidingSwitch(wirelessRowText)) {
                lastActionAtMs = now
                return
            }
        }

        if (devOptionsScrollAttempts < 18) {
            val scrollable = nodes.firstOrNull { it.isScrollable }
                ?: if (root.isScrollable) root else null
            if (scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) {
                devOptionsScrollAttempts++
                lastActionAtMs = now
            }
        }
    }

    private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>(96)
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && result.size < 450) {
            val curr = stack.removeLast()
            result.add(curr)
            for (i in curr.childCount - 1 downTo 0) {
                curr.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return result
    }

    private fun findMainSwitch(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        return nodes.firstOrNull { n ->
            val cls = n.className?.toString().orEmpty()
            n.isCheckable && (cls.contains("Switch", ignoreCase = true) || n.isClickable)
        }
    }

    private fun findCheckable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isCheckable) return cur
            for (i in 0 until cur.childCount) {
                val child = cur.getChild(i) ?: continue
                if (child.isCheckable) return child
            }
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun clickRow(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.isEnabled) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun clickRowContainerAvoidingSwitch(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            val cls = cur.className?.toString().orEmpty()
            val isSwitchWidget = cur.isCheckable && cls.contains("Switch", ignoreCase = true)
            if (cur.isClickable && cur.isEnabled && !isSwitchWidget) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        return clickRow(node)
    }

    private fun clickRowOrSwitch(switchNode: AccessibilityNodeInfo): Boolean {
        if (switchNode.isClickable && switchNode.isEnabled) {
            return switchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return clickRow(switchNode)
    }
}
