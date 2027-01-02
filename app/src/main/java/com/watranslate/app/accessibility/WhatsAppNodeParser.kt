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

data class ParsedAppScreen(
    val contextKey: String,
    val parsedMessages: List<ParsedMessageNode>,
    val visibleMessages: List<String>,
    val incomingMessages: List<String>,
    val inputText: String
)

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

    private val knownInputPlaceholders = setOf(
        "ketik pesan",
        "pesan",
        "message",
        "message...",
        "type a message",
        "write a message",
        "kirim pesan",
        "kirim pesan...",
        "tambahkan komentar",
        "tambahkan komentar...",
        "add a comment",
        "add a comment...",
        "tulis komentar",
        "tulis komentar...",
        "balas",
        "reply",
        "post your reply",
        "tambah keterangan",
        "add a caption",
        "caption",
        "search",
        "cari",
        "مراسلة",
        "اكتب رسالة"
    )

    fun parseScreen(root: AccessibilityNodeInfo?, screenWidthPx: Int = 1080): ParsedAppScreen {
        if (root == null) {
            return ParsedAppScreen("", emptyList(), emptyList(), emptyList(), "")
        }

        val pkg = root.packageName?.toString().orEmpty()
        val inputNode = findInputNode(root)
        val chatTitle = findChatTitle(root)
        val contextKey = chatTitle.ifBlank { pkg.ifBlank { "active_app" } }
        val cleanInput = extractCleanInputText(inputNode)

        val parsedNodes = extractVisibleMessages(root, pkg, chatTitle, cleanInput, screenWidthPx)
        val allTexts = parsedNodes.map { it.text }
        val incomingTexts = parsedNodes.filter { it.isIncoming }.map { it.text }

        return ParsedAppScreen(
            contextKey = contextKey,
            parsedMessages = parsedNodes,
            visibleMessages = allTexts,
            incomingMessages = incomingTexts.ifEmpty { allTexts },
            inputText = cleanInput
        )
    }

    fun findMessageBubbleAt(
        root: AccessibilityNodeInfo?,
        rawX: Int,
        rawY: Int,
        screenWidthPx: Int = 1080
    ): BubbleHitResult? {
        if (root == null) return null

        val pkg = root.packageName?.toString().orEmpty()
        val chatTitle = findChatTitle(root)
        val currentInput = extractCleanInputText(findInputNode(root))

        val candidates = if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") {
            extractVisibleMessages(root, pkg, chatTitle, currentInput, screenWidthPx)
                .filter { it.bounds.width() > 0 && it.bounds.height() > 0 }
        } else {
            val hits = mutableListOf<ParsedMessageNode>()
            val seen = HashSet<String>()
            collectNodesNearPoint(
                node = root,
                rawX = rawX,
                rawY = rawY,
                chatTitle = chatTitle,
                currentInput = currentInput,
                screenWidthPx = screenWidthPx,
                seen = seen,
                out = hits,
                visited = intArrayOf(0)
            )
            hits
        }

        if (candidates.isEmpty()) return null

        val pad = 36
        val directMatches = candidates.filter { node ->
            val b = node.bounds
            rawX in (b.left - pad)..(b.right + pad) && rawY in (b.top - pad)..(b.bottom + pad)
        }
        val direct = directMatches.minByOrNull { it.bounds.width().toLong() * it.bounds.height().toLong() }
        if (direct != null) {
            return BubbleHitResult(direct.text, Rect(direct.bounds), direct.isIncoming)
        }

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

        val nearest = candidates.minWithOrNull(
            compareBy<ParsedMessageNode> { verticalDist(rawY, it.bounds) }
                .thenBy { horizontalDist(rawX, it.bounds) }
        )
        if (nearest != null && verticalDist(rawY, nearest.bounds) <= 72) {
            return BubbleHitResult(nearest.text, Rect(nearest.bounds), nearest.isIncoming)
        }
        return null
    }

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
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) {
            return focused
        }
        for (id in inputIds) {
            val found = root.findAccessibilityNodeInfosByViewId(id)
            if (!found.isNullOrEmpty()) {
                return found.firstOrNull { it.isEditable } ?: found.first()
            }
        }
        return findFirstEditableNode(root, intArrayOf(0))
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo, visited: IntArray): AccessibilityNodeInfo? {
        if (visited[0]++ >= 220) return null
        if (node.isEditable && node.isVisibleToUser) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val result = findFirstEditableNode(child, visited)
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

    private fun extractNodeReadableText(node: AccessibilityNodeInfo): String? {
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrBlank()) return text
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrBlank()) return desc
        return null
    }

    private fun extractVisibleMessages(
        root: AccessibilityNodeInfo,
        pkg: String,
        chatTitle: String,
        currentInput: String,
        screenWidthPx: Int
    ): List<ParsedMessageNode> {
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<ParsedMessageNode>()
        val rect = Rect()
        val halfScreen = screenWidthPx / 2

        if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") {
            for (id in messageTextIds) {
                val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
                for (node in nodes) {
                    val text = node.text?.toString()?.trim() ?: continue
                    if (text != chatTitle && text != currentInput && MessageFilter.isTranslatableMessage(text) && seen.add(text)) {
                        node.getBoundsInScreen(rect)
                        val centerX = (rect.left + rect.right) / 2
                        val isIncoming = centerX <= halfScreen
                        results.add(ParsedMessageNode(text = text, isIncoming = isIncoming, bounds = Rect(rect)))
                    }
                }
            }
        }

        if (results.isEmpty()) {
            collectVisibleTextNodes(root, chatTitle, currentInput, screenWidthPx, seen, results, intArrayOf(0))
        }

        return results
    }

    private fun collectVisibleTextNodes(
        node: AccessibilityNodeInfo,
        chatTitle: String,
        currentInput: String,
        screenWidthPx: Int,
        seen: MutableSet<String>,
        out: MutableList<ParsedMessageNode>,
        visited: IntArray
    ) {
        if (visited[0]++ >= 600 || out.size >= 40) return
        if (!node.isEditable && node.isVisibleToUser) {
            val text = extractNodeReadableText(node)
            if (!text.isNullOrBlank() &&
                text != chatTitle &&
                text != currentInput &&
                MessageFilter.isTranslatableMessage(text) &&
                seen.add(text)
            ) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    val isIncoming = ((rect.left + rect.right) / 2) <= (screenWidthPx / 2)
                    out.add(ParsedMessageNode(text = text, isIncoming = isIncoming, bounds = Rect(rect)))
                }
            }
        }
        for (i in 0 until node.childCount) {
            if (visited[0] >= 600 || out.size >= 40) return
            val child = node.getChild(i) ?: continue
            collectVisibleTextNodes(child, chatTitle, currentInput, screenWidthPx, seen, out, visited)
        }
    }

    private fun collectNodesNearPoint(
        node: AccessibilityNodeInfo,
        rawX: Int,
        rawY: Int,
        chatTitle: String,
        currentInput: String,
        screenWidthPx: Int,
        seen: MutableSet<String>,
        out: MutableList<ParsedMessageNode>,
        visited: IntArray
    ) {
        if (visited[0]++ >= 1500) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val hasValidBounds = rect.width() > 0 && rect.height() > 0

        if (hasValidBounds && (rawY < rect.top - 96 || rawY > rect.bottom + 96)) {
            return
        }

        if (!node.isEditable && node.isVisibleToUser && hasValidBounds) {
            val text = extractNodeReadableText(node)
            if (!text.isNullOrBlank() &&
                text != chatTitle &&
                text != currentInput &&
                MessageFilter.isTranslatableMessage(text) &&
                seen.add(text)
            ) {
                val isIncoming = ((rect.left + rect.right) / 2) <= (screenWidthPx / 2)
                out.add(ParsedMessageNode(text = text, isIncoming = isIncoming, bounds = Rect(rect)))
            }
        }

        for (i in 0 until node.childCount) {
            if (visited[0] >= 1500) return
            val child = node.getChild(i) ?: continue
            collectNodesNearPoint(child, rawX, rawY, chatTitle, currentInput, screenWidthPx, seen, out, visited)
        }
    }
}
