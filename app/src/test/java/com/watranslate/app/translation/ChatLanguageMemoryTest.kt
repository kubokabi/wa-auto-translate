package com.watranslate.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLanguageMemoryTest {

    @Test
    fun remembersAndSwitchesLanguagePerChat() {
        val memory = ChatLanguageMemory()

        assertEquals("ar", memory.getLanguage("Ahmad", fallback = "ar"))
        assertTrue(memory.rememberLanguage("Ahmad", "ar"))
        assertFalse(memory.rememberLanguage("ahmad ", "AR"))

        assertTrue(memory.rememberLanguage("John Doe", "en"))
        assertEquals("ar", memory.getLanguage("Ahmad", fallback = "en"))
        assertEquals("en", memory.getLanguage("john doe", fallback = "ar"))
        assertEquals("ja", memory.getLanguage("Unknown Contact", fallback = "ja"))
    }

    @Test
    fun restoresFromSnapshot() {
        val memory = ChatLanguageMemory()
        memory.loadAll(mapOf("Ustadz Ali" to "ar", "Client US" to "en"))
        val snap = memory.snapshot()
        assertEquals(2, snap.size)
        assertEquals("ar", memory.getLanguage("Ustadz Ali", "en"))
        assertEquals("en", memory.getLanguage("Client US", "ar"))
    }
}
