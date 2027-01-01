package com.watranslate.app.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiParserTest {

    @Test
    fun parsesStandardTwoLineResponse() {
        val raw = "LANG:ar\nTEXT:Assalamualaikum, apa kabar?"
        val res = GeminiTranslationEngine.parseAutoDetectResponse(raw, fallbackLang = "en")
        assertEquals("ar", res.detectedLang)
        assertEquals("Assalamualaikum, apa kabar?", res.translatedText)
    }

    @Test
    fun handlesMultiLineTranslationAndFallback() {
        val raw = "Halo dunia\nBaris kedua"
        val res = GeminiTranslationEngine.parseAutoDetectResponse(raw, fallbackLang = "ar")
        assertEquals("ar", res.detectedLang)
        assertEquals("Halo dunia\nBaris kedua", res.translatedText)
    }

    @Test
    fun parsesSmartReplyOptions() {
        val raw = """
            - وعليكم السلام، بخير الحمد لله || Waalaikumsalam, alhamdulillah baik
            - تمام شكراً لسؤالك || Baik, terima kasih sudah bertanya
            - أهلاً وسهلاً، كيف يمكنني مساعدتك؟ || Halo, ada yang bisa saya bantu?
        """.trimIndent()
        val options = GeminiTranslationEngine.parseSmartReplies(raw)
        assertEquals(3, options.size)
        assertEquals("وعليكم السلام، بخير الحمد لله", options[0].replyText)
        assertEquals("Waalaikumsalam, alhamdulillah baik", options[0].meaningText)
    }
}
