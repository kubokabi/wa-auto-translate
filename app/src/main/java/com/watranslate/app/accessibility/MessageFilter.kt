package com.watranslate.app.accessibility

/**
 * Pure Kotlin message filter to remove WhatsApp UI noise (timestamps, date dividers,
 * system notices, pure emojis/numbers, placeholders) before language detection & translation.
 */
object MessageFilter {

    private val timeRegex = Regex("""^\d{1,2}[:.]\d{2}(\s?[APap][Mm])?$""")
    private val dateNumericRegex = Regex("""^\d{1,2}[/-]\d{1,2}([/-]\d{2,4})?$""")
    private val unreadRegex = Regex("""^\d+\s+(unread\s+messages?|pesan\s+belum\s+dibaca)$""", RegexOption.IGNORE_CASE)

    private val ignoredExact = setOf(
        "today", "yesterday", "hari ini", "kemarin",
        "message", "type a message", "ketik pesan", "pesan",
        "online", "typing...", "mengetik...", "recording audio...", "merekam audio...",
        "voice message", "pesan suara", "photo", "foto", "video", "sticker", "stiker",
        "document", "dokumen", "gif", "audio", "forwarded", "diteruskan",
        "this message was deleted", "pesan ini telah dihapus", "you deleted this message",
        "anda menghapus pesan ini", "edited", "diedit"
    )

    private val ignoredSubstrings = listOf(
        "end-to-end encrypted",
        "terenkripsi secara end-to-end",
        "last seen",
        "terakhir dilihat",
        "tap here for contact info",
        "ketuk di sini untuk info kontak"
    )

    fun isTranslatableMessage(raw: String?): Boolean {
        val text = raw?.trim() ?: return false
        if (text.length < 2 || text.length > 1500) return false
        if (timeRegex.matches(text)) return false
        if (dateNumericRegex.matches(text)) return false
        if (unreadRegex.matches(text)) return false

        val lower = text.lowercase()
        if (lower in ignoredExact) return false
        if (ignoredSubstrings.any { lower.contains(it) }) return false

        // Must contain at least 2 Unicode letters (works for Latin, Arabic, CJK, Cyrillic, etc.)
        val letterCount = text.count { it.isLetter() }
        return letterCount >= 2
    }

    fun cleanSnippet(text: String, maxChars: Int = 140): String {
        val singleLine = text.trim().replace(Regex("""\s+"""), " ")
        return if (singleLine.length <= maxChars) singleLine else singleLine.take(maxChars - 1) + "…"
    }
}
