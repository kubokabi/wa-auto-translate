package com.watranslate.app.translation

/**
 * Layer 1: Zero-token, 0ms on-device script detector scanning the last 5-10 messages.
 * Instantly identifies non-Latin scripts (Arabic, Japanese, Korean, Chinese, Thai, Russian, Hindi)
 * without calling any AI API. Returns null for Latin-script languages so Layer 2 handles them once.
 */
object ScriptLanguageDetector {

    fun detectFromMessages(messages: List<String>): String? {
        if (messages.isEmpty()) return null
        val combined = messages.takeLast(10).joinToString(" ")
        var arabic = 0
        var japaneseKana = 0
        var korean = 0
        var cjk = 0
        var thai = 0
        var cyrillic = 0
        var devanagari = 0

        for (ch in combined) {
            when (ch) {
                in '\u0600'..'\u06FF', in '\u0750'..'\u077F' -> arabic++
                in '\u3040'..'\u30FF' -> japaneseKana++
                in '\uAC00'..'\uD7AF' -> korean++
                in '\u4E00'..'\u9FFF' -> cjk++
                in '\u0E00'..'\u0E7F' -> thai++
                in '\u0400'..'\u04FF' -> cyrillic++
                in '\u0900'..'\u097F' -> devanagari++
            }
        }

        val counts = listOf(
            "ar" to arabic,
            "ja" to japaneseKana,
            "ko" to korean,
            "zh" to cjk,
            "th" to thai,
            "ru" to cyrillic,
            "hi" to devanagari
        )

        // Japanese has Hiragana/Katakana + Kanji; prefer "ja" if Kana is present
        if (japaneseKana >= 2) return "ja"
        val best = counts.maxByOrNull { it.second } ?: return null
        return if (best.second >= 3) best.first else null
    }
}
