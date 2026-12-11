package com.callpilot.phone.activities

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.BlockedNumber
import com.callpilot.phone.R
import com.callpilot.phone.databinding.ActivityManageBlockedNumbersBinding
import com.callpilot.phone.databinding.ItemBlockedNumberBinding
import com.callpilot.phone.extensions.config

class ManageBlockedNumbersActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityManageBlockedNumbersBinding::inflate)
    private var blockedNumbers = ArrayList<BlockedNumber>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        binding.apply {
            setupEdgeToEdge(padBottomSystem = listOf(manageBlockedNumbersScrollView))
            setupMaterialScrollListener(manageBlockedNumbersScrollView, manageBlockedNumbersAppbar)
        }

        val bgColor = getNovaBackgroundColor()
        binding.manageBlockedNumbersCoordinator.setBackgroundColor(bgColor)
        binding.manageBlockedNumbersAppbar.setBackgroundColor(bgColor)
        binding.manageBlockedNumbersToolbar.setBackgroundColor(bgColor)

        updateTextColors(binding.manageBlockedNumbersHolder)
        binding.addBlockedNumberButton.applyColorFilter(getProperTextColor())

        setupTopAppBar(binding.manageBlockedNumbersAppbar, NavigationIcon.Arrow)

        setupSwitches()
        setupActions()
        updateBlockedNumbers()
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.manageBlockedNumbersAppbar, NavigationIcon.Arrow)
        binding.blockUnknownCalls.isChecked = config.blockUnknownNumbers
        binding.blockHiddenCalls.isChecked = config.blockHiddenNumbers
        binding.block140Telemarketers.isChecked = config.block140Telemarketers
        updateBlockedNumbers()
    }

    private fun setupSwitches() {
        binding.apply {
            blockUnknownCalls.isChecked = config.blockUnknownNumbers
            blockUnknownCallsHolder.setOnClickListener {
                blockUnknownCalls.toggle()
                val checked = blockUnknownCalls.isChecked
                config.blockUnknownNumbers = checked
                if (isQPlus() && checked && !isCallScreeningRoleHeld()) {
                    requestCallScreeningRole { granted ->
                        if (!granted) {
                            toast(org.fossify.commons.R.string.must_make_default_caller_id_app, length = android.widget.Toast.LENGTH_LONG)
                            config.blockUnknownNumbers = false
                            blockUnknownCalls.isChecked = false
                        }
                    }
                }
            }

            blockHiddenCalls.isChecked = config.blockHiddenNumbers
            blockHiddenCallsHolder.setOnClickListener {
                blockHiddenCalls.toggle()
                val checked = blockHiddenCalls.isChecked
                config.blockHiddenNumbers = checked
                if (isQPlus() && checked && !isCallScreeningRoleHeld()) {
                    requestCallScreeningRole { granted ->
                        if (!granted) {
                            toast(org.fossify.commons.R.string.must_make_default_caller_id_app, length = android.widget.Toast.LENGTH_LONG)
                            config.blockHiddenNumbers = false
                            blockHiddenCalls.isChecked = false
                        }
                    }
                }
            }

            block140Telemarketers.isChecked = config.block140Telemarketers
            block140TelemarketersHolder.setOnClickListener {
                block140Telemarketers.toggle()
                val checked = block140Telemarketers.isChecked
                config.block140Telemarketers = checked
                if (isQPlus() && checked && !isCallScreeningRoleHeld()) {
                    requestCallScreeningRole { granted ->
                        if (!granted && !isPhonexaDefaultDialer()) {
                            toast(org.fossify.commons.R.string.must_make_default_caller_id_app, length = android.widget.Toast.LENGTH_LONG)
                        }
                    }
                }
            }
        }
    }

    private fun setupActions() {
        binding.addBlockedNumberButton.setOnClickListener {
            if (!isPhonexaDefaultDialer()) {
                showDefaultDialerDialog()
            } else {
                showAddBlockedNumberDialog()
            }
        }
    }

    private fun updateBlockedNumbers() {
        ensureBackgroundThread {
            getBlockedNumbersWithContact { numbers ->
                blockedNumbers = numbers
                runOnUiThread {
                    bindBlockedNumbers()
                }
            }
        }
    }

    private fun bindBlockedNumbers() {
        binding.blockedNumbersContainer.removeAllViews()
        if (blockedNumbers.isEmpty()) {
            binding.manageBlockedNumbersEmpty.beVisible()
        } else {
            binding.manageBlockedNumbersEmpty.beGone()
            val textColor = getProperTextColor()
            val secondaryTextColor = textColor.adjustAlpha(0.7f)

            for (blockedNumber in blockedNumbers) {
                val itemBinding = ItemBlockedNumberBinding.inflate(layoutInflater, binding.blockedNumbersContainer, false)
                val numberToDisplay = if (config.formatPhoneNumbers) blockedNumber.number.formatPhoneNumber() else blockedNumber.number
                itemBinding.blockedNumberText.text = numberToDisplay
                itemBinding.blockedNumberText.setTextColor(textColor)

                val name = blockedNumber.contactName
                if (!name.isNullOrEmpty() && name != blockedNumber.number) {
                    itemBinding.blockedNumberContactName.text = name
                    itemBinding.blockedNumberContactName.setTextColor(secondaryTextColor)
                    itemBinding.blockedNumberContactName.beVisible()
                } else {
                    itemBinding.blockedNumberContactName.beGone()
                }

                itemBinding.deleteBlockedNumberIcon.setOnClickListener {
                    askConfirmDeleteBlockedNumber(blockedNumber)
                }

                binding.blockedNumbersContainer.addView(itemBinding.root)
            }
        }
    }

    private fun askConfirmDeleteBlockedNumber(blockedNumber: BlockedNumber) {
        if (!isPhonexaDefaultDialer()) {
            showDefaultDialerDialog()
            return
        }
        val message = String.format(getString(R.string.unblock_number_confirmation), blockedNumber.number)
        ConfirmationDialog(this, message) {
            ensureBackgroundThread {
                deleteBlockedNumber(blockedNumber.number)
                com.callpilot.phone.helpers.RecentsHelper(applicationContext).invalidateCache()
                org.greenrobot.eventbus.EventBus.getDefault().post(com.callpilot.phone.models.Events.RefreshCallLog)
                updateBlockedNumbers()
            }
        }
    }

    private fun showAddBlockedNumberDialog() {
        val dialogView = layoutInflater.inflate(org.fossify.commons.R.layout.dialog_add_blocked_number, null)
        val editText = dialogView.findViewById<EditText>(org.fossify.commons.R.id.add_blocked_number_edittext)

        getAlertDialogBuilder()
            .setTitle(R.string.add_a_blocked_number)
            .setView(dialogView)
            .setPositiveButton(org.fossify.commons.R.string.ok) { dialog, _ ->
                val number = editText?.text?.toString()?.trim().orEmpty()
                val isValidDialable = number.any { it.isDigit() } && number.all { it.isDigit() || it in "+#*()- ." }
                if (isValidDialable) {
                    if (blockedNumbers.any { it.number == number }) {
                        toast("Number is already blocked")
                        return@setPositiveButton
                    }
                    ensureBackgroundThread {
                        addBlockedNumber(number)
                        com.callpilot.phone.helpers.RecentsHelper(applicationContext).invalidateCache()
                        org.greenrobot.eventbus.EventBus.getDefault().post(com.callpilot.phone.models.Events.RefreshCallLog)
                        updateBlockedNumbers()
                    }
                } else {
                    toast(org.fossify.commons.R.string.invalid_destination)
                }
                dialog.dismiss()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .show()
    }
}
