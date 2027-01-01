package com.watranslate.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationCacheTest {

    @Test
    fun returnsCachedTranslationAndEvictsOldest() {
        val cache = TranslationCache(maxEntries = 2)
        cache.put("ar", "id", "مرحبا", "Halo")
        cache.put("en", "id", "Hello", "Halo")

        assertEquals("Halo", cache.get("ar", "id", "  مرحبا "))

        // Adding a 3rd entry should evict the least recently used ("en|id|Hello")
        cache.put("id", "ar", "Apa kabar", "كيف حالك")
        assertEquals(2, cache.size())
        assertEquals("Halo", cache.get("ar", "id", "مرحبا"))
        assertNull(cache.get("en", "id", "Hello"))
        assertEquals("كيف حالك", cache.get("id", "ar", "Apa kabar"))
    }
}
