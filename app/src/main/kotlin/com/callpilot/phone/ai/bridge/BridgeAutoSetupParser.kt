package com.callpilot.phone.ai.bridge

data class ExtractedPairingInfo(
    val code: String,
    val host: String,
    val port: Int,
)

data class ExtractedEndpoint(
    val host: String,
    val port: Int,
)

/**
 * Pure text/label parser used by [PhonexaBridgeSetupAccessibilityService] to extract Wireless
 * Debugging IP/port/pairing code and recognize OEM Settings labels reliably across Android skins.
 */
object BridgeAutoSetupParser {
    private val endpointRegex = Regex("""\b((?:\d{1,3}\.){3}\d{1,3}):(\d{4,5})\b""")
    private val sixDigitRegex = Regex("""(?<!\d)(\d{6})(?!\d)""")
    private val spacedSixDigitRegex = Regex("""^\s*(\d{3})\s+(\d{3})\s*$""")

    fun extractEndpoint(texts: List<String>): ExtractedEndpoint? {
        for (raw in texts) {
            val matches = endpointRegex.findAll(raw)
            for (m in matches) {
                val host = m.groupValues[1]
                val port = m.groupValues[2].toIntOrNull() ?: continue
                if (port in 1024..65535 && isValidIpv4(host)) {
                    return ExtractedEndpoint(host = host, port = port)
                }
            }
        }
        return null
    }

    fun extractPairingInfo(texts: List<String>): ExtractedPairingInfo? {
        val endpoint = extractEndpoint(texts) ?: return null
        for (raw in texts) {
            val cleaned = endpointRegex.replace(raw, " ").trim()
            if (cleaned.isEmpty()) continue

            val spaced = spacedSixDigitRegex.matchEntire(cleaned)
            if (spaced != null) {
                val code = spaced.groupValues[1] + spaced.groupValues[2]
                return ExtractedPairingInfo(code = code, host = endpoint.host, port = endpoint.port)
            }

            val direct = sixDigitRegex.find(cleaned)
            if (direct != null) {
                return ExtractedPairingInfo(
                    code = direct.groupValues[1],
                    host = endpoint.host,
                    port = endpoint.port,
                )
            }
        }
        return null
    }

    fun isBuildNumberLabel(text: String): Boolean {
        val norm = normalize(text)
        return norm == "build number" ||
            norm == "version number" ||
            norm == "miui version" ||
            norm == "os version" ||
            norm == "hyperos version" ||
            norm.startsWith("build number") ||
            norm.startsWith("version number")
    }

    fun isVersionSubmenuLabel(text: String): Boolean {
        val norm = normalize(text)
        if (norm.contains("android version") || norm.contains("version number")) return false
        return norm == "version" ||
            norm == "software information" ||
            norm == "software info" ||
            norm == "version & baseband" ||
            norm == "baseband & kernel"
    }

    fun isWirelessDebuggingLabel(text: String): Boolean {
        return normalize(text) == "wireless debugging"
    }

    fun isPairWithCodeLabel(text: String): Boolean {
        val norm = normalize(text)
        return norm.contains("pair device with pairing code") ||
            (norm.contains("pair") && norm.contains("pairing code"))
    }

    fun isAllowWirelessDialog(texts: List<String>): Boolean {
        return texts.any { raw ->
            val norm = normalize(raw)
            norm.contains("allow wireless debugging") ||
                norm.contains("always allow on this network")
        }
    }

    fun isAllowButtonLabel(text: String): Boolean {
        val norm = normalize(text)
        return norm == "allow" || norm == "ok"
    }

    fun isAlwaysAllowCheckboxLabel(text: String): Boolean {
        return normalize(text).contains("always allow")
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("""\s+"""), " ")

    private fun isValidIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val v = part.toIntOrNull() ?: return@all false
            v in 0..255
        }
    }
}
