package com.watranslate.app.overlay

data class SelectableMessageItem(
    val id: String,
    val originalText: String,
    val snippet: String,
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
    val messages: List<SelectableMessageItem> = emptyList(),
    val statusMessage: String? = null,
    val canUndoOutgoing: Boolean = false,
    val isTranslatingOutgoing: Boolean = false
)
