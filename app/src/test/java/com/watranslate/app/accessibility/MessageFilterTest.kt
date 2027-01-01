package com.watranslate.app.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFilterTest {

    @Test
    fun rejectsTimestampsAndDates() {
        assertFalse(MessageFilter.isTranslatableMessage("16:20"))
        assertFalse(MessageFilter.isTranslatableMessage("4:05 PM"))
        assertFalse(MessageFilter.isTranslatableMessage("09.15"))
        assertFalse(MessageFilter.isTranslatableMessage("12/05/2026"))
        assertFalse(MessageFilter.isTranslatableMessage("Today"))
        assertFalse(MessageFilter.isTranslatableMessage("Kemarin"))
    }

    @Test
    fun rejectsWhatsAppSystemChromeAndNoise() {
        assertFalse(MessageFilter.isTranslatableMessage("Ketik pesan"))
        assertFalse(MessageFilter.isTranslatableMessage("Type a message"))
        assertFalse(MessageFilter.isTranslatableMessage("2 unread messages"))
        assertFalse(MessageFilter.isTranslatableMessage("Messages and calls are end-to-end encrypted"))
        assertFalse(MessageFilter.isTranslatableMessage("123456"))
        assertFalse(MessageFilter.isTranslatableMessage("😂😂😂"))
        assertFalse(MessageFilter.isTranslatableMessage("a"))
    }

    @Test
    fun acceptsRealMultiLanguageChatMessages() {
        assertTrue(MessageFilter.isTranslatableMessage("السلام عليكم كيف حالك؟"))
        assertTrue(MessageFilter.isTranslatableMessage("Hello, how are you doing?"))
        assertTrue(MessageFilter.isTranslatableMessage("こんにちは、お元気ですか"))
        assertTrue(MessageFilter.isTranslatableMessage("Halo, barangnya ready?"))
    }

    @Test
    fun cleansSnippetLengthAndWhitespace() {
        val cleaned = MessageFilter.cleanSnippet("  Halo\n\n  dunia   ", maxChars = 20)
        assertEquals("Halo dunia", cleaned)

        val truncated = MessageFilter.cleanSnippet("ABCDEFGHIJKLMNOPQRSTUVWXYZ", maxChars = 10)
        assertEquals("ABCDEFGHI…", truncated)
    }
}
