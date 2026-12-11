package com.callpilot.phone.activities

import android.annotation.SuppressLint
import android.os.Bundle
import android.telecom.Call
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.isOreoMr1Plus
import com.callpilot.phone.adapters.ConferenceCallsAdapter
import com.callpilot.phone.databinding.ActivityConferenceBinding
import com.callpilot.phone.helpers.CallManager
import com.callpilot.phone.helpers.CallManagerListener
import com.callpilot.phone.models.AudioRoute

class ConferenceActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityConferenceBinding::inflate)
    private var callsAdapter: ConferenceCallsAdapter? = null

    private val callListener = object : CallManagerListener {
        override fun onStateChanged() {
            runOnUiThread { refreshConferenceCalls() }
        }

        override fun onAudioStateChanged(audioState: AudioRoute) = Unit

        override fun onPrimaryCallChanged(call: Call) {
            runOnUiThread { refreshConferenceCalls() }
        }
    }

    @SuppressLint("NewApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isOreoMr1Plus()) {
            setShowWhenLocked(true)
        }
        setContentView(binding.root)
        binding.apply {
            setupEdgeToEdge(padBottomSystem = listOf(conferenceList))
            setupMaterialScrollListener(binding.conferenceList, binding.conferenceAppbar)
            val initialCalls = ArrayList(CallManager.getConferenceCalls())
            callsAdapter = ConferenceCallsAdapter(this@ConferenceActivity, conferenceList, initialCalls) {}
            conferenceList.adapter = callsAdapter
            if (initialCalls.size <= 1) {
                finish()
                return
            }
        }
        CallManager.addListener(callListener)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.conferenceAppbar, NavigationIcon.Arrow)
        refreshConferenceCalls()
    }

    override fun onDestroy() {
        CallManager.removeListener(callListener)
        super.onDestroy()
    }

    private fun refreshConferenceCalls() {
        val current = CallManager.getConferenceCalls()
        if (current.size <= 1) {
            finish()
        } else {
            callsAdapter?.updateCalls(current)
        }
    }
}
