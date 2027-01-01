package com.watranslate.app.translation

/**
 * Remembers the detected/selected peer language per WhatsApp chat room
 * (e.g., "Ahmad" -> "ar", "John" -> "en") so switching chats automatically
 * switches the outgoing translation target language.
 */
class ChatLanguageMemory(initial: Map<String, String> = emptyMap()) {
    private val chatToLang = LinkedHashMap<String, String>(initial)

    @Synchronized
    fun getLanguage(chatKey: String, fallback: String): String {
        val normalized = normalizeKey(chatKey)
        if (normalized.isEmpty()) return fallback
        return chatToLang[normalized] ?: fallback
    }

    @Synchronized
    fun rememberLanguage(chatKey: String, langCode: String): Boolean {
        val normalized = normalizeKey(chatKey)
        val cleanLang = langCode.trim().lowercase()
        if (normalized.isEmpty() || cleanLang.isEmpty()) return false
        val previous = chatToLang.put(normalized, cleanLang)
        return previous != cleanLang
    }

    @Synchronized
    fun loadAll(entries: Map<String, String>) {
        chatToLang.clear()
        entries.forEach { (k, v) ->
            val normalized = normalizeKey(k)
            if (normalized.isNotEmpty() && v.isNotBlank()) {
                chatToLang[normalized] = v.trim().lowercase()
            }
        }
    }

    @Synchronized
    fun snapshot(): Map<String, String> = LinkedHashMap(chatToLang)

    private fun normalizeKey(raw: String): String = raw.trim().lowercase()
}
