package com.watranslate.app.accessibility

import android.view.accessibility.AccessibilityNodeInfo

data class ParsedWhatsAppScreen(
    val isInChatRoom: Boolean,
    val chatTitle: String,
    val visibleMessages: List<String>,
    val inputText: String
)

/**
 * Safely parses visible WhatsApp / WA Business AccessibilityNodeInfo trees.
 * Strictly read-only — never searches for or interacts with the Send button.
 */
object WhatsAppNodeParser {

    private val titleIds = listOf(
        "com.whatsapp:id/conversation_contact_name",
        "com.whatsapp.w4b:id/conversation_contact_name"
    )

    private val inputIds = listOf(
        "com.whatsapp:id/entry",
        "com.whatsapp.w4b:id/entry"
    )

    private val messageTextIds = listOf(
        "com.whatsapp:id/message_text",
        "com.whatsapp.w4b:id/message_text",
        "com.whatsapp:id/caption",
        "com.whatsapp.w4b:id/caption"
    )

    fun parseScreen(root: AccessibilityNodeInfo?): ParsedWhatsAppScreen {
        if (root == null) {
            return ParsedWhatsAppScreen(false, "", emptyList(), "")
        }

        val inputNode = findInputNode(root)
        val chatTitle = findChatTitle(root)
        val isInChatRoom = inputNode != null || chatTitle.isNotBlank()

        if (!isInChatRoom) {
            return ParsedWhatsAppScreen(false, "", emptyList(), "")
        }

        val rawInputText = inputNode?.text?.toString().orEmpty()
        val inputHint = inputNode?.hintText?.toString().orEmpty()
        val cleanInput = if (rawInputText.equals(inputHint, ignoreCase = true)) "" else rawInputText

        val messages = extractVisibleMessages(root, chatTitle, cleanInput)
        return ParsedWhatsAppScreen(
            isInChatRoom = true,
            chatTitle = chatTitle.ifBlank { "Chat Aktif" },
            visibleMessages = messages,
            inputText = cleanInput
        )
    }

    fun findInputNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        for (id in inputIds) {
            val found = root.findAccessibilityNodeInfosByViewId(id)
            if (!found.isNullOrEmpty()) {
                return found.firstOrNull { it.isEditable } ?: found.first()
            }
        }
        return findFirstEditableNode(root)
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.className?.toString()?.contains("EditText") == true) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val result = findFirstEditableNode(child)
            if (result != null) return result
        }
        return null
    }

    private fun findChatTitle(root: AccessibilityNodeInfo): String {
        for (id in titleIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val text = nodes?.firstOrNull()?.text?.toString()?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return ""
    }

    private fun extractVisibleMessages(
        root: AccessibilityNodeInfo,
        chatTitle: String,
        currentInput: String
    ): List<String> {
        val collected = LinkedHashSet<String>()

        // Primary path: official WhatsApp message_text & caption view IDs
        for (id in messageTextIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
            for (node in nodes) {
                val text = node.text?.toString()?.trim() ?: continue
                if (text != chatTitle && text != currentInput && MessageFilter.isTranslatableMessage(text)) {
                    collected.add(text)
                }
            }
        }

        // Fallback path if WhatsApp changes view IDs in a future update
        if (collected.isEmpty()) {
            collectFallbackTexts(root, chatTitle, currentInput, collected)
        }

        return collected.toList()
    }

    private fun collectFallbackTexts(
        node: AccessibilityNodeInfo,
        chatTitle: String,
        currentInput: String,
        out: MutableSet<String>
    ) {
        if (!node.isEditable && node.className?.toString() == "android.widget.TextView") {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() &&
                text != chatTitle &&
                text != currentInput &&
                MessageFilter.isTranslatableMessage(text)
            ) {
                out.add(text)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectFallbackTexts(child, chatTitle, currentInput, out)
        }
    }
}
