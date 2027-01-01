package com.watranslate.app.overlay

data class TranslatedMessageItem(
    val originalText: String,
    val translatedText: String,
    val sourceLang: String,
    val targetLang: String
)

data class OverlayUiState(
    val isVisible: Boolean = false,
    val isAutoTranslateEnabled: Boolean = true,
    val chatTitle: String = "",
    val nativeLang: String = "id",
    val activePeerLang: String = "ar",
    val items: List<TranslatedMessageItem> = emptyList(),
    val statusMessage: String? = null,
    val canUndoOutgoing: Boolean = false,
    val isTranslatingOutgoing: Boolean = false
)
