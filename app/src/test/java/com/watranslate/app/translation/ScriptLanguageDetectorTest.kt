package com.watranslate.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptLanguageDetectorTest {

    @Test
    fun detectsNonLatinScriptsAtZeroTokenCost() {
        assertEquals("ar", ScriptLanguageDetector.detectFromMessages(listOf("ok", "السلام عليكم كيف حالك؟")))
        assertEquals("ja", ScriptLanguageDetector.detectFromMessages(listOf("こんにちは、元気ですか")))
        assertEquals("ko", ScriptLanguageDetector.detectFromMessages(listOf("안녕하세요 잘 지내세요")))
        assertEquals("zh", ScriptLanguageDetector.detectFromMessages(listOf("你好吗今天怎么样")))
        assertEquals("ru", ScriptLanguageDetector.detectFromMessages(listOf("Привет, как дела?")))
        assertEquals("th", ScriptLanguageDetector.detectFromMessages(listOf("สวัสดีครับ สบายดีไหม")))
    }

    @Test
    fun returnsNullForLatinScriptsSoLayer2HandlesThem() {
        assertNull(ScriptLanguageDetector.detectFromMessages(listOf("Hello, how are you?", "See you tomorrow")))
        assertNull(ScriptLanguageDetector.detectFromMessages(listOf("Piye kabare mas?", "Apik-apik wae")))
    }
}
