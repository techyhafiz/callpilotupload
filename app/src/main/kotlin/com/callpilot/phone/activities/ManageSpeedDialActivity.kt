package com.callpilot.phone.activities

import android.os.Bundle
import com.google.gson.Gson
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.contacts.Contact
import com.callpilot.phone.adapters.SpeedDialAdapter
import com.callpilot.phone.databinding.ActivityManageSpeedDialBinding
import com.callpilot.phone.dialogs.SelectContactDialog
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.interfaces.RemoveSpeedDialListener
import com.callpilot.phone.models.SpeedDial

class ManageSpeedDialActivity : SimpleActivity(), RemoveSpeedDialListener {
    private val binding by viewBinding(ActivityManageSpeedDialBinding::inflate)

    private var allContacts = mutableListOf<Contact>()
    private var speedDialValues = mutableListOf<SpeedDial>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        binding.apply {
            setupEdgeToEdge(padBottomSystem = listOf(manageSpeedDialScrollview))
            setupMaterialScrollListener(binding.manageSpeedDialScrollview, binding.manageSpeedDialAppbar)
            val bgColor = getNovaBackgroundColor()
            manageSpeedDialCoordinator.setBackgroundColor(bgColor)
            manageSpeedDialAppbar.setBackgroundColor(bgColor)
            manageSpeedDialToolbar.setBackgroundColor(bgColor)
        }

        speedDialValues = config.getSpeedDialValues()
        updateAdapter()

        handlePermission(org.fossify.commons.helpers.PERMISSION_READ_CONTACTS) { granted ->
            if (granted) {
                com.callpilot.phone.helpers.ContactsCache.getContacts(this) { contacts ->
                    runOnUiThread {
                        allContacts = contacts
                        contactsLoaded = true
                    }
                }
            } else {
                toast(org.fossify.commons.R.string.no_contacts_permission)
            }
        }

        updateTextColors(binding.manageSpeedDialScrollview)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.manageSpeedDialAppbar, NavigationIcon.Arrow)
    }

    override fun onStop() {
        super.onStop()
        persistSpeedDial()
    }

    private fun persistSpeedDial() {
        config.speedDial = Gson().toJson(speedDialValues)
    }

    private var contactsLoaded = false

    private fun updateAdapter() {
        SpeedDialAdapter(this, speedDialValues, this, binding.speedDialList) { any ->
            val clickedContact = any as SpeedDial
            if (!contactsLoaded) {
                toast(org.fossify.commons.R.string.loading)
                com.callpilot.phone.helpers.ContactsCache.getContacts(this) { contacts ->
                    runOnUiThread {
                        allContacts = contacts
                        contactsLoaded = true
                    }
                }
                return@SpeedDialAdapter
            }
            if (allContacts.isEmpty()) {
                toast(org.fossify.commons.R.string.no_contacts_found)
                return@SpeedDialAdapter
            }

            SelectContactDialog(this, allContacts) { selectedContact ->
                val validNumbers = selectedContact.phoneNumbers.filter { it.value.isNotBlank() }
                if (validNumbers.isEmpty()) {
                    toast(org.fossify.commons.R.string.no_phone_number_found)
                    return@SelectContactDialog
                }
                if (validNumbers.size > 1) {
                    val radioItems = validNumbers.mapIndexed { index, item ->
                        RadioItem(index, "${item.value} (${getPhoneNumberTypeText(item.type, item.label)})", item)
                    }
                    val userPhoneNumbersList = validNumbers.map { it.value }
                    val checkedItemId = userPhoneNumbersList.indexOf(clickedContact.number)
                    RadioGroupDialog(this, ArrayList(radioItems), checkedItemId = checkedItemId) { selectedValue ->
                        val selectedNumber = selectedValue as PhoneNumber
                        speedDialValues.firstOrNull { it.id == clickedContact.id }?.apply {
                            displayName = selectedContact.getNameToDisplay(this@ManageSpeedDialActivity)
                            number = selectedNumber.value
                            type = selectedNumber.type
                            label = selectedNumber.label
                        }
                        persistSpeedDial()
                        updateAdapter()
                    }
                } else {
                    val onlyNumber = validNumbers.first()
                    speedDialValues.firstOrNull { it.id == clickedContact.id }?.apply {
                        displayName = selectedContact.getNameToDisplay(this@ManageSpeedDialActivity)
                        number = onlyNumber.value
                        type = onlyNumber.type
                        label = onlyNumber.label
                    }
                    persistSpeedDial()
                    updateAdapter()
                }
            }
        }.apply {
            binding.speedDialList.adapter = this
        }
    }

    override fun removeSpeedDial(ids: ArrayList<Int>) {
        ids.forEach { dialId ->
            speedDialValues.firstOrNull { it.id == dialId }?.apply {
                displayName = ""
                number = ""
                type = null
                label = null
            }
        }
        persistSpeedDial()
        updateAdapter()
    }
}
