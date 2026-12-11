package com.callpilot.phone.activities

import android.content.Intent
import android.os.Bundle
import com.callpilot.phone.extensions.safeExtractTelNumber

/**
 * Trampoline activity for ACTION_DIAL / ACTION_VIEW (`tel:`) intents and launcher dialpad shortcuts.
 * Forwards directly into [MainActivity] on the Keypad tab with any prefilled number.
 */
class DialpadActivity : SimpleActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val number = intent?.data
            ?.takeIf { it.scheme.equals("tel", ignoreCase = true) }
            ?.schemeSpecificPart
            ?.let { safeExtractTelNumber(it) }

        Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_KEYPAD, true)
            if (!number.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_DIAL_NUMBER, number)
            }
            startActivity(this)
        }
        finish()
    }
}
