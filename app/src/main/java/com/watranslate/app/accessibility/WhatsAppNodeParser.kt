package com.watranslate.app.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

data class ParsedMessageNode(
    val text: String,
    val isIncoming: Boolean,
    val bounds: Rect = Rect()
)

data class BubbleHitResult(
    val text: String,
    val bounds: Rect,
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

        val cleanInput = extractCleanInputText(inputNode)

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

    /**
     * Finds the exact WhatsApp message bubble at screen coordinates (rawX, rawY)
     * when the user drags and drops the floating bullet onto a chat bubble.
     */
    fun findMessageBubbleAt(
        root: AccessibilityNodeInfo?,
        rawX: Int,
        rawY: Int,
        screenWidthPx: Int = 1080
    ): BubbleHitResult? {
        val parsed = parseScreen(root, screenWidthPx)
        val validMessages = parsed.parsedMessages.filter { it.bounds.width() > 0 && it.bounds.height() > 0 }
        if (!parsed.isInChatRoom || validMessages.isEmpty()) return null

        val pad = 40
        // 1. Direct hit (with generous touch padding around the text node)
        val direct = validMessages.firstOrNull { node ->
            val b = node.bounds
            rawX in (b.left - pad)..(b.right + pad) && rawY in (b.top - pad)..(b.bottom + pad)
        }
        if (direct != null) {
            return BubbleHitResult(direct.text, Rect(direct.bounds), direct.isIncoming)
        }

        // 2. Row-band match: in WhatsApp each message occupies its own vertical band,
        // so dropping anywhere horizontally on that row (including short 1-word bubbles or tall multi-line bubbles) hits reliably.
        fun verticalDist(y: Int, r: Rect): Int = when {
            y in r.top..r.bottom -> 0
            y < r.top -> r.top - y
            else -> y - r.bottom
        }

        fun horizontalDist(x: Int, r: Rect): Int = when {
            x in r.left..r.right -> 0
            x < r.left -> r.left - x
            else -> x - r.right
        }

        val nearest = validMessages.minWithOrNull(
            compareBy<ParsedMessageNode> { verticalDist(rawY, it.bounds) }
                .thenBy { horizontalDist(rawX, it.bounds) }
        )
        if (nearest != null && verticalDist(rawY, nearest.bounds) <= 72) {
            return BubbleHitResult(nearest.text, Rect(nearest.bounds), nearest.isIncoming)
        }
        return null
    }

    private val knownInputPlaceholders = setOf(
        "ketik pesan",
        "pesan",
        "message",
        "type a message",
        "write a message",
        "tambah keterangan",
        "add a caption",
        "caption",
        "مراسلة",
        "اكتب رسالة"
    )

    /**
     * Safely extracts ONLY real user-typed text from WhatsApp's input box.
     * Uses Android API 26+ isShowingHintText + hint comparison + known WA placeholder filter
     * so empty "Ketik pesan" / "Message" boxes are NEVER treated as user input!
     */
    fun extractCleanInputText(inputNode: AccessibilityNodeInfo?): String {
        if (inputNode == null) return ""
        if (inputNode.isShowingHintText) return ""
        val raw = inputNode.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val hint = inputNode.hintText?.toString()?.trim().orEmpty()
        if (hint.isNotEmpty() && raw.equals(hint, ignoreCase = true)) return ""
        if (raw.lowercase() in knownInputPlaceholders) return ""
        return raw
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
                    // Use horizontal bubble center so long outgoing bubbles are not misclassified
                    val centerX = (rect.left + rect.right) / 2
                    val isIncoming = centerX <= halfScreen
                    results.add(ParsedMessageNode(text = text, isIncoming = isIncoming, bounds = Rect(rect)))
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
                val isIncoming = ((rect.left + rect.right) / 2) <= (screenWidthPx / 2)
                out.add(ParsedMessageNode(text = text, isIncoming = isIncoming, bounds = Rect(rect)))
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectFallbackTexts(child, chatTitle, currentInput, screenWidthPx, seen, out)
        }
    }
}
