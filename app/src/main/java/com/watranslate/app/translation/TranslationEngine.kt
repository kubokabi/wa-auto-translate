package com.watranslate.app.translation

class TranslationCoordinator(
    private val geminiEngine: GeminiTranslationEngine,
    private val cache: TranslationCache = TranslationCache()
) {
    suspend fun translateIncomingAuto(
        text: String,
        targetLang: String,
        apiKey: String,
        model: String,
        endpointUrl: String = GeminiTranslationEngine.DEFAULT_ENDPOINT_URL
    ): Result<AutoTranslatedResult> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success(AutoTranslatedResult(targetLang, ""))

        cache.get("auto", targetLang, trimmed)?.let { cached ->
            val parts = cached.split("\u001E", limit = 2)
            if (parts.size == 2) {
                return Result.success(AutoTranslatedResult(parts[0], parts[1]))
            }
        }

        val result = geminiEngine.translateAutoDetect(trimmed, targetLang, apiKey, model, endpointUrl)
        result.onSuccess { res ->
            if (res.translatedText.isNotBlank()) {
                cache.put("auto", targetLang, trimmed, "${res.detectedLang}\u001E${res.translatedText}")
            }
        }
        return result
    }

    suspend fun translateOutgoing(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        model: String,
        endpointUrl: String = GeminiTranslationEngine.DEFAULT_ENDPOINT_URL
    ): Result<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success("")
        if (sourceLang.equals(targetLang, ignoreCase = true)) return Result.success(trimmed)

        cache.get(sourceLang, targetLang, trimmed)?.let { return Result.success(it) }

        val result = geminiEngine.translateExplicit(trimmed, sourceLang, targetLang, apiKey, model, endpointUrl)
        result.onSuccess { translated ->
            if (translated.isNotBlank()) {
                cache.put(sourceLang, targetLang, trimmed, translated)
            }
        }
        return result
    }

    fun getCachedIncoming(targetLang: String, text: String): AutoTranslatedResult? {
        val raw = cache.get("auto", targetLang, text) ?: return null
        val parts = raw.split("\u001E", limit = 2)
        return if (parts.size == 2) AutoTranslatedResult(parts[0], parts[1]) else null
    }
}
