package com.watranslate.app.translation

class TranslationCache(private val maxEntries: Int = 500) {
    private val map = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(sourceLang: String, targetLang: String, text: String): String? {
        return map[cacheKey(sourceLang, targetLang, text)]
    }

    @Synchronized
    fun put(sourceLang: String, targetLang: String, text: String, translated: String) {
        map[cacheKey(sourceLang, targetLang, text)] = translated
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size

    private fun cacheKey(sourceLang: String, targetLang: String, text: String): String {
        return "${sourceLang.lowercase()}|${targetLang.lowercase()}|${text.trim()}"
    }
}
