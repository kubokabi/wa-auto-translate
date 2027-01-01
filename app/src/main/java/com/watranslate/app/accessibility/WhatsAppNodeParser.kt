package com.watranslate.app.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

data class ParsedMessageNode(
    val text: String,
    val isIncoming: Boolean
)

data class ParsedWhatsAppScreen(
    val isInChatRoom: Boolean,
    val chatTitle: String,
    val parsedMessages: List<ParsedMessageNode>,
    val visibleMessages: List<String>,
    val incomingMessages: List<String>,
    val inputText: String
)

/**
 * Safely parses visible WhatsApp / WA Business AccessibilityNodeInfo trees.
 * Uses screen bounds to separate incoming messages (left) from outgoing sent messages (right).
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

    fun parseScreen(root: AccessibilityNodeInfo?, screenWidthPx: Int = 1080): ParsedWhatsAppScreen {
        if (root == null) {
            return ParsedWhatsAppScreen(false, "", emptyList(), emptyList(), emptyList(), "")
        }

        val inputNode = findInputNode(root)
        val chatTitle = findChatTitle(root)
        val isInChatRoom = inputNode != null || chatTitle.isNotBlank()

        if (!isInChatRoom) {
            return ParsedWhatsAppScreen(false, "", emptyList(), emptyList(), emptyList(), "")
        }

        val rawInputText = inputNode?.text?.toString().orEmpty()
        val inputHint = inputNode?.hintText?.toString().orEmpty()
        val cleanInput = if (rawInputText.equals(inputHint, ignoreCase = true)) "" else rawInputText

        val parsedNodes = extractVisibleMessages(root, chatTitle, cleanInput, screenWidthPx)
        val allTexts = parsedNodes.map { it.text }
        val incomingTexts = parsedNodes.filter { it.isIncoming }.map { it.text }

        return ParsedWhatsAppScreen(
            isInChatRoom = true,
            chatTitle = chatTitle.ifBlank { "Chat Aktif" },
            parsedMessages = parsedNodes,
            visibleMessages = allTexts,
            incomingMessages = incomingTexts.ifEmpty { allTexts },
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
        currentInput: String,
        screenWidthPx: Int
    ): List<ParsedMessageNode> {
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<ParsedMessageNode>()
        val rect = Rect()
        val halfScreen = screenWidthPx / 2

        for (id in messageTextIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
            for (node in nodes) {
                val text = node.text?.toString()?.trim() ?: continue
                if (text != chatTitle && text != currentInput && MessageFilter.isTranslatableMessage(text) && seen.add(text)) {
                    node.getBoundsInScreen(rect)
                    // Incoming bubbles align closer to the left edge than the right edge
                    val leftMargin = rect.left
                    val rightMargin = (screenWidthPx - rect.right).coerceAtLeast(0)
                    val isIncoming = leftMargin <= rightMargin || rect.left < halfScreen / 2
                    results.add(ParsedMessageNode(text = text, isIncoming = isIncoming))
                }
            }
        }

        if (results.isEmpty()) {
            collectFallbackTexts(root, chatTitle, currentInput, screenWidthPx, seen, results)
        }

        return results
    }

    private fun collectFallbackTexts(
        node: AccessibilityNodeInfo,
        chatTitle: String,
        currentInput: String,
        screenWidthPx: Int,
        seen: MutableSet<String>,
        out: MutableList<ParsedMessageNode>
    ) {
        if (!node.isEditable && node.className?.toString() == "android.widget.TextView") {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() &&
                text != chatTitle &&
                text != currentInput &&
                MessageFilter.isTranslatableMessage(text) &&
                seen.add(text)
            ) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val isIncoming = rect.left <= (screenWidthPx - rect.right).coerceAtLeast(0)
                out.add(ParsedMessageNode(text = text, isIncoming = isIncoming))
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectFallbackTexts(child, chatTitle, currentInput, screenWidthPx, seen, out)
        }
    }
}
