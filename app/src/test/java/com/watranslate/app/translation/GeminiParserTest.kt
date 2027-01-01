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
}
