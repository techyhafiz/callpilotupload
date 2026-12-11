package com.callpilot.phone.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.callpilot.phone.ai.AiSettingsStore
import com.callpilot.phone.ai.AiVaultStore
import com.callpilot.phone.ai.JarvisAgentTools
import com.callpilot.phone.ai.JarvisQuickAction
import com.callpilot.phone.ai.ListedContactCandidate
import com.callpilot.phone.ai.ScheduledAiCallScheduler
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.ui.main.AssistantMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.addBlockedNumber

/**
 * Shared execution engine for interactive [JarvisQuickAction] chips and confirmation gates,
 * used uniformly by both Self Call and Jarvis management sheets.
 */
internal object JarvisQuickActionDispatcher {

    fun copyToClipboard(context: Context, text: String, toastMessage: String = "Copied to clipboard") {
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("CallPilot Jarvis", text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun dispatch(
        context: Context,
        action: JarvisQuickAction,
        onSendPrompt: (String) -> Unit,
        onOpenWizard: () -> Unit = {},
        onOpenTraining: () -> Unit = {},
        onSelectMode: (AssistantMode) -> Unit = {},
        onTriggerScheduledCallNow: (Long) -> Unit = {},
        onPlaceDirectCall: (phoneNumber: String, recipientName: String) -> Unit = { _, _ -> },
        onPlaceAiCall: (phoneNumber: String, recipientName: String?, objective: String) -> Unit = { _, _, _ -> },
        onBlockPhoneNumber: (String) -> Unit = { num ->
            runCatching { context.addBlockedNumber(num) }
        },
        onUnblockPhoneNumber: (String) -> Unit = { num ->
            JarvisAgentTools.unblockNumberNow(context, num)
        },
        onMutated: () -> Unit = {},
    ) {
        when (action.actionType) {
            "UNDO_MEMORY" -> action.targetId?.let { id ->
                AiVaultStore.deleteMemory(context, id)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Removed that memory rule, Sir.")
                onMutated()
            }
            "UNDO_SCHEDULE" -> action.targetId?.let { id ->
                ScheduledAiCallScheduler.cancel(context, id)
                AiVaultStore.deleteScheduledCall(context, id)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Cancelled that scheduled call, Sir.")
                onMutated()
            }
            "CALL_SCHEDULE_NOW" -> action.targetId?.let { id ->
                onTriggerScheduledCallNow(id)
            }
            "SWITCH_MODE" -> action.payload?.let { modeName ->
                runCatching { AssistantMode.valueOf(modeName) }.getOrNull()?.let { targetMode ->
                    onSelectMode(targetMode)
                    AiVaultStore.appendChatMessage(
                        context = context,
                        isUser = false,
                        text = "Switched to ${targetMode.label} mode, Sir.",
                        actionBadges = listOf("Mode: ${targetMode.label}"),
                    )
                    onMutated()
                }
            }
            "SEND_PROMPT" -> action.payload?.let { prompt ->
                onSendPrompt(prompt)
            }
            "OPEN_WIZARD" -> onOpenWizard()
            "OPEN_TRAINING" -> onOpenTraining()
            "COPY_TEXT" -> action.payload?.let { copyToClipboard(context, it) }
            "DIAL_DIRECT" -> action.payload?.takeIf { it.isNotBlank() }?.let { number ->
                onPlaceDirectCall(number, action.extra.orEmpty().ifBlank { number })
            }
            "START_AI_CALL" -> action.payload?.takeIf { it.isNotBlank() }?.let { number ->
                val rawExtra = action.extra.orEmpty()
                val parts = if (rawExtra.contains("::")) rawExtra.split("::", limit = 2) else rawExtra.split("||", limit = 2)
                val rName = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
                val obj = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Assist on my behalf"
                onPlaceAiCall(number, rName, obj)
            }
            "SEND_SMS" -> {
                val encoded = action.extra?.split("||", limit = 2)
                val phone = (encoded?.getOrNull(0) ?: action.payload).orEmpty().trim()
                val body = encoded?.getOrNull(1).orEmpty()
                if (phone.isNotBlank()) {
                    val uri = Uri.parse("smsto:${Uri.encode(phone)}")
                    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                        if (body.isNotBlank()) putExtra("sms_body", body)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        Toast.makeText(context, "No SMS app found", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "SEND_WHATSAPP" -> {
                val encoded = action.extra?.split("||", limit = 2)
                val phone = (encoded?.getOrNull(0) ?: action.payload).orEmpty().trim()
                val body = encoded?.getOrNull(1).orEmpty()
                val rawDigits = phone.filter { it.isDigit() }
                if (rawDigits.isNotBlank()) {
                    val cleanWaPhone = when {
                        phone.startsWith("+") -> rawDigits
                        rawDigits.length == 11 && rawDigits.startsWith("0") -> "91${rawDigits.drop(1)}"
                        rawDigits.length == 10 -> "91$rawDigits"
                        else -> rawDigits
                    }
                    val waUri = Uri.parse("https://wa.me/$cleanWaPhone?text=${Uri.encode(body)}")
                    val intent = Intent(Intent.ACTION_VIEW, waUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        Toast.makeText(context, "Could not open WhatsApp", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "BLOCK_NUMBER" -> action.payload?.takeIf { it.isNotBlank() }?.let { num ->
                onBlockPhoneNumber(num)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Blocked $num, Sir.", actionBadges = listOf("Blocked • $num"))
                onMutated()
            }
            "UNBLOCK_NUMBER" -> action.payload?.takeIf { it.isNotBlank() }?.let { num ->
                onUnblockPhoneNumber(num)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Unblocked $num, Sir.", actionBadges = listOf("Unblocked • $num"))
                onMutated()
            }
            "DISMISS_ATTENTION" -> action.targetId?.let { recId ->
                AiVaultStore.dismissCallAttention(context, recId)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Marked that call attention item as resolved, Sir.", actionBadges = listOf("Resolved"))
                onMutated()
            }
            "COMPLETE_NOTE" -> action.targetId?.let { noteId ->
                AiSettingsStore.dismissNote(context, noteId)
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Marked that reminder complete, Sir.", actionBadges = listOf("Completed"))
                onMutated()
            }
            "CANCEL_CONFIRMED_ACTION" -> {
                val cardId = action.payload.orEmpty()
                action.targetId?.let { msgId ->
                    if (cardId.isNotBlank()) {
                        AiVaultStore.markChatCardResolved(context, msgId, cardId, "CANCELLED")
                    }
                }
                AiVaultStore.appendChatMessage(context, isUser = false, text = "Understood, Sir — cancelled that action.")
                onMutated()
            }
            "EXECUTE_CONFIRMED_ACTION" -> {
                val actionKey = action.payload.orEmpty()
                val parts = action.extra.orEmpty().split("||")
                val mainPayload = parts.getOrNull(0).orEmpty()
                val extraVal = parts.getOrNull(1).orEmpty()
                val cardId = parts.lastOrNull().orEmpty()
                action.targetId?.let { msgId ->
                    if (cardId.isNotBlank()) {
                        AiVaultStore.markChatCardResolved(context, msgId, cardId, "CONFIRMED")
                    }
                }
                when (actionKey) {
                    "PLACE_CALL" -> if (mainPayload.isNotBlank()) {
                        onPlaceDirectCall(mainPayload, extraVal.ifBlank { mainPayload })
                    }
                    "LAUNCH_AI_CALL" -> if (mainPayload.isNotBlank()) {
                        val sub = extraVal.split("::", limit = 2)
                        val rName = sub.getOrNull(0)?.takeIf { it.isNotBlank() }
                        val obj = sub.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Assist on my behalf"
                        onPlaceAiCall(mainPayload, rName, obj)
                    }
                    "BLOCK_NUMBER" -> if (mainPayload.isNotBlank()) {
                        onBlockPhoneNumber(mainPayload)
                        AiVaultStore.appendChatMessage(context, isUser = false, text = "Blocked $mainPayload, Sir.", actionBadges = listOf("Blocked • $mainPayload"))
                    }
                    "DELETE_PERSONA" -> if (mainPayload.isNotBlank()) {
                        val deleted = AiVaultStore.deletePersona(context, mainPayload)
                        AiVaultStore.appendChatMessage(
                            context = context,
                            isUser = false,
                            text = if (deleted) "Deleted the $mainPayload persona, Sir." else "Kept the default Jarvis persona intact, Sir.",
                            actionBadges = if (deleted) listOf("Deleted persona • $mainPayload") else emptyList(),
                        )
                    }
                }
                onMutated()
            }
        }
    }

    suspend fun assignContactsToGroup(
        context: Context,
        groupName: String,
        selected: List<ListedContactCandidate>,
    ) {
        if (selected.isEmpty()) return
        val synced = withContext(Dispatchers.IO) {
            AiVaultStore.addMembersToGroup(
                context = context,
                groupName = groupName,
                members = selected.map { it.name to it.phoneNumber },
            )
            ContactCategoryHelper.assignContactsToGroup(
                context = context,
                contactIds = selected.mapNotNull { c -> c.contactId.takeIf { it > 0L } },
                groupTitle = groupName,
            )
        }
        val syncTag = if (synced > 0) " (Contacts synced)" else ""
        AiVaultStore.appendChatMessage(
            context = context,
            isUser = false,
            text = "Assigned ${selected.size} contact${if (selected.size == 1) "" else "s"} to $groupName$syncTag, Sir.",
            actionBadges = listOf("Group: $groupName"),
        )
    }
}
