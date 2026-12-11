package com.callpilot.phone.adapters

import android.telecom.Call
import android.view.Menu
import android.view.ViewGroup
import com.bumptech.glide.Glide
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.LOWER_ALPHA
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.views.MyRecyclerView
import com.callpilot.phone.R
import com.callpilot.phone.activities.SimpleActivity
import com.callpilot.phone.databinding.ItemConferenceCallBinding
import com.callpilot.phone.extensions.hasCapability
import com.callpilot.phone.helpers.getCallContact

class ConferenceCallsAdapter(
    activity: SimpleActivity, recyclerView: MyRecyclerView, val data: ArrayList<Call>, itemClick: (Any) -> Unit
) : MyRecyclerViewAdapter(activity, recyclerView, itemClick) {

    override fun actionItemPressed(id: Int) {}

    override fun getActionMenuId(): Int = 0

    override fun getIsItemSelectable(position: Int): Boolean = false

    override fun getItemCount(): Int = data.size

    override fun getItemKeyPosition(key: Int): Int = -1

    override fun getItemSelectionKey(position: Int): Int? = null

    override fun getSelectableItemCount(): Int = data.size

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun prepareActionMode(menu: Menu) {}

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return createViewHolder(ItemConferenceCallBinding.inflate(layoutInflater, parent, false).root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val call = data[position]
        holder.bindView(call, allowSingleClick = false, allowLongClick = false) { itemView, _ ->
            itemView.tag = call
            ItemConferenceCallBinding.bind(itemView).apply {
                getCallContact(itemView.context, call) { callContact ->
                    root.post {
                        if (activity.isFinishing || activity.isDestroyed || itemView.tag !== call) return@post
                        itemConferenceCallName.text = callContact.name.ifEmpty { itemView.context.getString(R.string.unknown_caller) }
                        itemConferenceCallName.setTextColor(textColor)
                        val contactDrawable = androidx.appcompat.content.res.AppCompatResources
                            .getDrawable(activity, R.drawable.ic_person_vector)
                            ?.mutate()
                        contactDrawable?.applyColorFilter(textColor)
                        SimpleContactsHelper(activity).loadContactImage(
                            callContact.photoUri,
                            itemConferenceCallImage,
                            callContact.name,
                            contactDrawable
                        )
                    }
                }

                val canSeparate = call.hasCapability(Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE)
                val canDisconnect = call.hasCapability(Call.Details.CAPABILITY_DISCONNECT_FROM_CONFERENCE)
                itemConferenceCallSplit.isEnabled = canSeparate
                itemConferenceCallSplit.alpha = if (canSeparate) 1.0f else LOWER_ALPHA
                itemConferenceCallSplit.setColorFilter(textColor)
                itemConferenceCallSplit.setOnClickListener {
                    val idx = holder.bindingAdapterPosition
                    call.splitFromConference()
                    if (idx != androidx.recyclerview.widget.RecyclerView.NO_POSITION && idx < data.size) {
                        data.removeAt(idx)
                        notifyItemRemoved(idx)
                    } else {
                        val fallbackIdx = data.indexOf(call)
                        if (fallbackIdx >= 0) {
                            data.removeAt(fallbackIdx)
                            notifyItemRemoved(fallbackIdx)
                        }
                    }
                    if (data.size <= 1) {
                        activity.finish()
                    }
                }

                itemConferenceCallSplit.setOnLongClickListener {
                    if (!it.contentDescription.isNullOrEmpty()) {
                        root.context.toast(it.contentDescription.toString())
                    }
                    true
                }

                itemConferenceCallEnd.isEnabled = canDisconnect
                itemConferenceCallEnd.alpha = if (canDisconnect) 1.0f else LOWER_ALPHA
                itemConferenceCallEnd.setColorFilter(textColor)
                itemConferenceCallEnd.setOnClickListener {
                    val idx = holder.bindingAdapterPosition
                    call.disconnect()
                    if (idx != androidx.recyclerview.widget.RecyclerView.NO_POSITION && idx < data.size) {
                        data.removeAt(idx)
                        notifyItemRemoved(idx)
                    } else {
                        val fallbackIdx = data.indexOf(call)
                        if (fallbackIdx >= 0) {
                            data.removeAt(fallbackIdx)
                            notifyItemRemoved(fallbackIdx)
                        }
                    }
                    if (data.size <= 1) {
                        activity.finish()
                    }
                }

                itemConferenceCallEnd.setOnLongClickListener {
                    if (!it.contentDescription.isNullOrEmpty()) {
                        root.context.toast(it.contentDescription.toString())
                    }
                    true
                }
            }
        }
        bindViewHolder(holder)
    }

    fun updateCalls(newCalls: List<Call>) {
        data.clear()
        data.addAll(newCalls)
        notifyDataSetChanged()
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed && !activity.isFinishing) {
            ItemConferenceCallBinding.bind(holder.itemView).apply {
                Glide.with(activity).clear(itemConferenceCallImage)
            }
        }
    }
}
