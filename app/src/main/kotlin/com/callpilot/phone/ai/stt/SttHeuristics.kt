package com.callpilot.phone.ai.stt

/**
 * Heuristic triggers, script checks, language hint, Whisper hallucination filter,
 * and sensitive bank/OTP slot verification ported from `ultra_stt_v4.py`, `v5.py`,
 * `v6_whisper.py`, and `v6_fusion.py`.
 */
object SttHeuristics {

    private val HI_FUNCTION = setOf(
        "का", "की", "के", "है", "हैं", "में", "पर", "से", "और", "भी", "नहीं", "ने", "को",
        "मेरे", "मेरा", "आप", "हम", "जो", "था", "थी", "यह", "एक", "कि", "लिए", "करें",
        "करके", "रहा", "रही", "गया", "यहाँ", "इस", "तो", "तक", "या", "सकते", "साथ",
        "रुपये", "अब", "मुझे", "क्या", "कितना",
    )

    private val EN_FUNCTION = setOf(
        "is", "am", "are", "the", "it", "its", "they", "you", "your", "for", "from",
        "have", "to", "this", "my", "of", "on", "we", "i", "that", "me", "would",
        "he", "her", "their", "do", "does", "will", "was", "with", "what", "how",
    )

    private val HINDI_ROMAN_MARKERS = setOf(
        "hai", "hain", "nahi", "nahin", "kya", "mein", "aap", "tum",
        "raha", "rahi", "rahe", "karo", "karna", "aur", "liye", "wala", "wali",
        "hota", "hoti", "kaise", "kahan", "kyun", "abhi", "bahut", "bhi",
        "kehta", "kehti", "mera", "apna", "apne", "yahan", "wahan",
        "sakta", "sakti", "chahiye", "kyunki", "lekin", "phir",
    )

    private val WHISPER_HALLUCINATIONS = setOf(
        "shalom", "thanks for watching", "thank you for watching", "thank you",
        "please subscribe", "subscribe", "amara", "amaraorg", "amara.org",
        "mbc", "you", "bye", "subtitles by", "...",
    )

    private val FOREIGN_STOPWORDS = setOf(
        "tidak", "tetapi", "saya", "untuk", "dengan", "yang", "dari", "bisa", "kita", "anda",
        "como", "para", "pero", "esta", "este", "muito", "mais", "voce",
        "oui", "avec", "dans", "pour", "nicht", "aber", "oder",
    )

    val SLOT_KEYWORDS = setOf(
        "pin", "ifsc", "otp", "cvv", "upi", "pan", "aadhaar", "aadhar", "code", "account",
        "routing", "swift", "micr", "password", "passcode", "zip",
    )

    private val WORD_REGEX = Regex("""[\p{L}\p{N}_']+""")
    private val EN_WORD_REGEX = Regex("""[a-z]+""")
    private val UPPER_CODE_REGEX = Regex("""\b[A-Z]{3,}\b""")
    private val DIGIT_RUN_REGEX = Regex("""\b\d{3,}\b""")
    private val DIGIT_WORD_REGEX = Regex("""\b(pin|ifsc|otp|cvv|upi|account|code|password|passcode)\b""", RegexOption.IGNORE_CASE)

    fun cleanHypV5(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val stripped = raw
            .replace(Regex("""[\u200b-\u200d\ufeff]"""), "")
            .replace("\u0964", " ")
            .replace("\u0965", " ")
            .replace("\u0970", " ")
            .replace("’", "'")
        return stripped.trim().replace(Regex("""\s+"""), " ")
    }

    fun devanagariRatio(s: String): Double {
        val alphas = s.filter { it.isLetter() }
        if (alphas.isEmpty()) return 0.0
        val dev = alphas.count { it in '\u0900'..'\u097F' }
        return dev.toDouble() / alphas.length
    }

    fun hasUrduOrArabic(s: String): Boolean = s.any { it in '\u0600'..'\u06FF' }

    fun hasLatinExt(s: String): Boolean = s.any { it.code in 0x00C0..0x024F }

    fun hasForeignScript(s: String): Boolean {
        for (c in s) {
            if (!c.isLetter()) continue
            val isAsciiLetter = c in 'a'..'z' || c in 'A'..'Z'
            val isDevanagari = c in '\u0900'..'\u097F'
            if (!isAsciiLetter && !isDevanagari) return true
        }
        return false
    }

    fun hasHindiRomanMarkers(s: String): Boolean {
        val toks = EN_WORD_REGEX.findAll(s.lowercase()).map { it.value }.toList()
        return toks.count { it in HINDI_ROMAN_MARKERS } >= 2
    }

    fun has3xRepeat(s: String): Boolean {
        val words = s.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.size >= 3) {
            for (i in 0..words.size - 3) {
                if (words[i] == words[i + 1] && words[i + 1] == words[i + 2]) return true
            }
        }
        return Regex("""(.)\1{4,}""").containsMatchIn(s)
    }

    fun isBadWhisperV5(s: String): Boolean {
        val cleaned = cleanHypV5(s)
        if (cleaned.isEmpty()) return true
        val lowNoPunct = cleaned.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), "").trim()
        if (lowNoPunct.isEmpty()) return true
        if (lowNoPunct in WHISPER_HALLUCINATIONS) return true
        val enToks = EN_WORD_REGEX.findAll(lowNoPunct).map { it.value }.toList()
        if (enToks.count { it in FOREIGN_STOPWORDS } >= 2) return true
        if (hasUrduOrArabic(cleaned) || hasForeignScript(cleaned) || hasLatinExt(cleaned) || has3xRepeat(cleaned)) {
            return true
        }
        return false
    }

    fun isPureDevanagariHindi(s: String, minRatio: Double = 0.85): Boolean {
        val cleaned = cleanHypV5(s)
        if (cleaned.isEmpty() || hasUrduOrArabic(cleaned) || has3xRepeat(cleaned)) return false
        return devanagariRatio(cleaned) >= minRatio
    }

    fun isHindiSuspected(s: String): Boolean {
        val cleaned = cleanHypV5(s)
        if (cleaned.isEmpty()) return false
        return devanagariRatio(cleaned) > 0.13 || hasUrduOrArabic(cleaned) || hasHindiRomanMarkers(cleaned)
    }

    fun languageHint(liveText: String, durSec: Double, indicText: String = ""): String {
        val live = cleanHypV5(liveText).lowercase()
        val dev = devanagariRatio(live)
        val hiCount = cleanHypV5(indicText).split(' ').count { it in HI_FUNCTION }
        val enCount = EN_WORD_REGEX.findAll(live).count { it.value in EN_FUNCTION }
        if (dev > 0.13 || hasUrduOrArabic(live) || hasHindiRomanMarkers(live)) {
            return if (durSec >= 1.4 || hiCount > 0) "hi" else "en"
        }
        if (enCount > 0 && enCount >= hiCount / 2 || (live.isNotEmpty() && durSec <= 2.0)) {
            return "en"
        }
        if (hiCount >= 2 || hiCount > 0) return "hi"
        return "en"
    }

    /**
     * Implements the 4 Phase 1 Groq rescue triggers from `android_phase1_stt_spec.md`:
     * 1. Empty / 3x repeat / Urdu or foreign script.
     * 2. Lone contact-name echo or tiny fragment (<=2 chars).
     * 3. Mixed Hinglish (3%..85% Devanagari) or truncated (<0.9 wps on >=4s audio).
     * 4. Sensitive slot token (PIN, IFSC, OTP, CVV, account, 3+ digits).
     */
    fun shouldTriggerGroqRescue(
        liveText: String,
        durSec: Double,
        contactNamesLower: Set<String> = emptySet(),
    ): Boolean {
        val cleaned = cleanHypV5(liveText)
        if (cleaned.isEmpty() || has3xRepeat(cleaned) || hasUrduOrArabic(cleaned) || hasForeignScript(cleaned)) {
            return true
        }
        val words = WORD_REGEX.findAll(cleaned.lowercase()).map { it.value }.toList()
        if (cleaned.length <= 2) return true
        if (words.isNotEmpty() && words.size <= 2 && contactNamesLower.isNotEmpty() &&
            words.all { it in contactNamesLower }
        ) {
            return true
        }
        val dev = devanagariRatio(cleaned)
        if (dev > 0.03 && dev < 0.85) return true
        if (durSec >= 4.0 && (words.size / durSec) < 0.9) return true
        if (DIGIT_WORD_REGEX.containsMatchIn(cleaned) ||
            DIGIT_RUN_REGEX.containsMatchIn(cleaned) ||
            UPPER_CODE_REGEX.containsMatchIn(cleaned)
        ) {
            return true
        }
        return false
    }

    /**
     * Checks sensitive bank/code/digit tokens against independent witnesses.
     * Any sensitive token not confirmed by an independent witness is flagged in `slot_flags`.
     */
    fun computeSlotFlags(
        hypothesis: String,
        witnesses: List<String>,
        contactNamesLower: Set<String> = emptySet(),
    ): List<String> {
        val hyp = cleanHypV5(hypothesis)
        if (hyp.isEmpty()) return emptyList()
        val risky = linkedSetOf<String>()
        UPPER_CODE_REGEX.findAll(hyp).forEach { risky.add(it.value) }
        DIGIT_RUN_REGEX.findAll(hyp).forEach { risky.add(it.value) }
        val hypWords = WORD_REGEX.findAll(hyp.lowercase()).map { it.value }.toSet()
        if (hypWords.any { it in setOf("bank", "account", "routing", "pin", "otp", "ifsc", "cvv") }) {
            (hypWords intersect SLOT_KEYWORDS).sorted().forEach { risky.add(it) }
        }
        if (risky.isEmpty()) return emptyList()

        val witnessWords = witnesses
            .filter { it.isNotBlank() }
            .flatMap { w -> WORD_REGEX.findAll(cleanHypV5(w).lowercase()).map { it.value } }
            .toSet()

        return risky.filter { token ->
            val low = token.lowercase()
            low !in witnessWords && low !in contactNamesLower
        }
    }
}
