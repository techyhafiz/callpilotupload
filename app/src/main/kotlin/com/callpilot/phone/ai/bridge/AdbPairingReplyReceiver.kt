package com.callpilot.phone.ai.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles Direct-Reply 6-digit Wireless Debugging pairing code entered from the
 * notification shade on top of Android Settings, then launches [PhonexaShellDaemon].
 */
class AdbPairingReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val rawCode = results.getCharSequence(PhonexaAdbBridgeManager.REMOTE_INPUT_CODE_KEY)
            ?.toString()
            .orEmpty()
        val host = intent.getStringExtra(PhonexaAdbBridgeManager.EXTRA_PAIRING_HOST)
        val port = intent.getIntExtra(PhonexaAdbBridgeManager.EXTRA_PAIRING_PORT, -1)
            .takeIf { it > 0 }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                PhonexaAdbBridgeManager.pairAndStartBridge(
                    context = context.applicationContext,
                    pairingCode = rawCode,
                    explicitHost = host,
                    explicitPort = port,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
