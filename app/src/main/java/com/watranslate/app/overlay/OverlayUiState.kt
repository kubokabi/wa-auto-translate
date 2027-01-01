package com.watranslate.app.overlay

import com.watranslate.app.data.ChatMessage
import com.watranslate.app.translation.SmartReplyOption

data class SelectableMessageItem(
    val id: String,
    val originalText: String,
    val snippet: String,
    val isIncoming: Boolean = true,
    val detectedLang: String? = null,
    val translatedText: String? = null,
    val isTranslating: Boolean = false
)

data class OverlayUiState(
    val isVisible: Boolean = false,
    val isTyping: Boolean = false,
    val chatTitle: String = "",
    val nativeLang: String = "id",
    val activePeerLang: String = "ar",
    val isDirectionSwapped: Boolean = false,
    val selectedMessageId: String? = null,
    val messages: List<SelectableMessageItem> = emptyList(),
    val smartReplies: List<SmartReplyOption> = emptyList(),
    val isLoadingSmartReplies: Boolean = false,
    val chatMessages: List<ChatMessage> = emptyList(),
    val isSendingChat: Boolean = false,
    val statusMessage: String? = null,
    val canUndoOutgoing: Boolean = false,
    val isTranslatingOutgoing: Boolean = false
) {
    val outgoingSourceLang: String
        get() = if (isDirectionSwapped) activePeerLang else nativeLang

    val outgoingTargetLang: String
        get() = if (isDirectionSwapped) nativeLang else activePeerLang
}
