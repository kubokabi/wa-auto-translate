package com.watranslate.app.overlay

data class OverlayUiState(
    val isVisible: Boolean = false,
    val isTyping: Boolean = false,
    val chatTitle: String = "",
    val nativeLang: String = "id",
    val activePeerLang: String = "ar",
    val canUndoOutgoing: Boolean = false,
    val isTranslatingOutgoing: Boolean = false
)
