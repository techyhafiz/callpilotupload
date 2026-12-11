package com.callpilot.phone.activities

import android.content.Intent
import android.os.Bundle
import com.callpilot.phone.extensions.ensureRelayLightThemeDefaults
import org.fossify.commons.activities.BaseSplashActivity

class SplashActivity : BaseSplashActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        ensureRelayLightThemeDefaults()
        super.onCreate(savedInstanceState)
    }

    override fun initActivity() {
        val targetIntent = Intent(this, MainActivity::class.java).apply {
            if (intent != null) {
                action = intent.action
                setDataAndType(intent.data, intent.type)
                intent.extras?.let { putExtras(it) }
            }
        }
        startActivity(targetIntent)
        finish()
    }
}
