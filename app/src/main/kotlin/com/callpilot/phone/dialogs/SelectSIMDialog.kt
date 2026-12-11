package com.callpilot.phone.dialogs

import android.annotation.SuppressLint
import android.telecom.PhoneAccountHandle
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.viewBinding
import com.callpilot.phone.R
import com.callpilot.phone.databinding.DialogSelectSimBinding
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getAvailableSIMCardLabels

@SuppressLint("MissingPermission")
class SelectSIMDialog(
    val activity: BaseSimpleActivity,
    val phoneNumber: String,
    onDismiss: () -> Unit = {},
    val callback: (handle: PhoneAccountHandle?) -> Unit
) {
    private var dialog: AlertDialog? = null
    private var isSelected = false
    private val binding by activity.viewBinding(DialogSelectSimBinding::inflate)

    init {
        if (activity.isFinishing || activity.isDestroyed) {
            onDismiss()
        } else {
            binding.selectSimRememberHolder.setOnClickListener {
                binding.selectSimRemember.toggle()
            }

            val sims = activity.getAvailableSIMCardLabels()
            if (sims.isEmpty()) {
                callback(null)
            } else if (sims.size == 1) {
                callback(sims.first().handle)
            } else {
                sims.forEachIndexed { index, simAccount ->
                    val radioButton = (activity.layoutInflater.inflate(
                        R.layout.radio_button,
                        binding.selectSimRadioGroup,
                        false
                    ) as RadioButton).apply {
                        text = "${index + 1} - ${simAccount.label}"
                        id = View.generateViewId()
                        setOnClickListener { selectedSIM(simAccount.handle) }
                    }
                    binding.selectSimRadioGroup.addView(
                        radioButton,
                        RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    )
                }

                activity.getAlertDialogBuilder()
                    .setNegativeButton(org.fossify.commons.R.string.cancel) { d, _ ->
                        d.dismiss()
                    }
                    .apply {
                        activity.setupDialogStuff(binding.root, this) { alertDialog ->
                            dialog = alertDialog
                            alertDialog.setOnDismissListener {
                                if (!isSelected) {
                                    onDismiss()
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun selectedSIM(handle: PhoneAccountHandle) {
        isSelected = true
        if (binding.selectSimRemember.isChecked) {
            activity.config.saveCustomSIM(phoneNumber, handle)
        }

        callback(handle)
        dialog?.dismiss()
    }
}
