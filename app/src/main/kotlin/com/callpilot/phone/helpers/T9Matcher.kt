package com.callpilot.phone.helpers

import android.telephony.PhoneNumberUtils
import java.text.Normalizer
import java.util.Locale

data class T9SuggestionMatch(
    val matchedDigitRange: IntRange?,
    val matchedByName: Boolean,
    val score: Int,
)

object T9Matcher {

    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return combiningMarksRegex.replace(decomposed, "")
    }

    fun charToT9Digit(ch: Char): Char? {
        val base = when {
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' -> ch.lowercaseChar()
            else -> stripAccents(ch.toString()).firstOrNull()?.lowercaseChar() ?: return null
        }
        return when (base) {
            'a', 'b', 'c' -> '2'
            'd', 'e', 'f' -> '3'
            'g', 'h', 'i' -> '4'
            'j', 'k', 'l' -> '5'
            'm', 'n', 'o' -> '6'
            'p', 'q', 'r', 's' -> '7'
            't', 'u', 'v' -> '8'
            'w', 'x', 'y', 'z' -> '9'
            in '0'..'9' -> base
            else -> null
        }
    }

    fun nameToT9Digits(name: String): String {
        val clean = stripAccents(name)
        val sb = StringBuilder(clean.length)
        for (ch in clean) {
            charToT9Digit(ch)?.let { sb.append(it) }
        }
        return sb.toString()
    }

    /**
     * Checks whether [digitsQuery] matches either [name] via T9 word-prefix/substring
     * or [phoneNumber] via digit substring, returning highlight indices in [formattedNumber].
     */
    fun match(
        name: String,
        phoneNumber: String,
        formattedNumber: String,
        digitsQuery: String,
    ): T9SuggestionMatch? {
        val cleanQuery = digitsQuery.filter { it.isDigit() }
        if (cleanQuery.isEmpty()) return null

        val formattedDigits = formattedNumber.filter { it.isDigit() }
        val rawDigits = phoneNumber.filter { it.isDigit() }
        val digitMatchRange = findFormattedDigitRange(formattedNumber, cleanQuery)
            ?: if (rawDigits.contains(cleanQuery)) IntRange.EMPTY else null
        val isDigitPrefix = formattedDigits.startsWith(cleanQuery) || rawDigits.startsWith(cleanQuery)

        val cleanName = stripAccents(name)
        val t9Full = nameToT9Digits(cleanName)
        val wordStartsMatch = cleanName.split(' ', '-', '.')
            .filter { it.isNotBlank() }
            .any { word -> nameToT9Digits(word).startsWith(cleanQuery) }
        val nameMatches = wordStartsMatch || t9Full.contains(cleanQuery)

        if (digitMatchRange == null && !nameMatches) return null

        val score = when {
            isDigitPrefix -> 100
            wordStartsMatch -> 90
            digitMatchRange != null -> 80
            else -> 60
        }
        return T9SuggestionMatch(
            matchedDigitRange = digitMatchRange?.takeIf { !it.isEmpty() },
            matchedByName = nameMatches,
            score = score,
        )
    }

    /**
     * Finds the character range in [formattedNumber] corresponding to [cleanDigits]
     * (ignoring punctuation like spaces, parentheses, dashes, and leading `+`).
     */
    fun findFormattedDigitRange(formattedNumber: String, cleanDigits: String): IntRange? {
        if (cleanDigits.isEmpty()) return null
        val digitIndices = ArrayList<Int>(formattedNumber.length)
        val rawDigits = StringBuilder(formattedNumber.length)
        formattedNumber.forEachIndexed { index, ch ->
            if (ch.isDigit()) {
                digitIndices.add(index)
                rawDigits.append(ch)
            }
        }
        val startDigitIdx = rawDigits.toString().indexOf(cleanDigits)
        if (startDigitIdx < 0) return null
        val endDigitIdx = startDigitIdx + cleanDigits.length - 1
        return digitIndices[startDigitIdx]..digitIndices[endDigitIdx]
    }

    fun formatDialedNumber(raw: String, regionIso: String = Locale.getDefault().country): String {
        if (raw.isBlank()) return ""
        if (raw.contains('*') || raw.contains('#') || raw.length > 15) return raw
        val country = regionIso.ifBlank { "US" }.uppercase(Locale.US)
        return PhoneNumberUtils.formatNumber(raw, country) ?: raw
    }
}
