package com.watranslate.app.translation

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import kotlinx.coroutines.tasks.await

enum class EngineType {
    ML_KIT,
    GEMINI
}

interface TranslationEngine {
    suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        onStatus: ((String) -> Unit)? = null
    ): Result<String>
}

class LanguageDetector(confidenceThreshold: Float = 0.45f) {
    private val identifier = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder()
            .setConfidenceThreshold(confidenceThreshold)
            .build()
    )

    /**
     * Detects ISO-639-1 language code (e.g., "ar", "en", "id") completely offline.
     * Returns null if undetermined or confidence is below threshold.
     */
    suspend fun detectLanguage(text: String): String? {
        val clean = text.trim()
        if (clean.length < 2) return null
        return try {
            val code = identifier.identifyLanguage(clean).await()
            if (code == "und" || code.isBlank()) null else code.lowercase()
        } catch (_: Exception) {
            null
        }
    }
}

class TranslationCoordinator(
    private val mlKitEngine: MlKitTranslationEngine,
    private val geminiEngine: GeminiTranslationEngine,
    private val cache: TranslationCache = TranslationCache()
) {
    suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        engineType: EngineType,
        geminiApiKey: String,
        geminiModel: String = GeminiTranslationEngine.DEFAULT_MODEL,
        onStatus: ((String) -> Unit)? = null
    ): Result<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success("")
        if (sourceLang.equals(targetLang, ignoreCase = true)) {
            return Result.success(trimmed)
        }

        cache.get(sourceLang, targetLang, trimmed)?.let { cached ->
            return Result.success(cached)
        }

        val result = when {
            engineType == EngineType.GEMINI && geminiApiKey.isNotBlank() -> {
                geminiEngine.translateWithKey(
                    text = trimmed,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    apiKey = geminiApiKey,
                    model = geminiModel,
                    onStatus = onStatus
                ).recoverCatching {
                    onStatus?.invoke("Fallback offline...")
                    mlKitEngine.translate(trimmed, sourceLang, targetLang, onStatus).getOrThrow()
                }
            }
            else -> mlKitEngine.translate(trimmed, sourceLang, targetLang, onStatus)
        }

        result.onSuccess { translated ->
            if (translated.isNotBlank()) {
                cache.put(sourceLang, targetLang, trimmed, translated)
            }
        }
        return result
    }

    fun getCached(sourceLang: String, targetLang: String, text: String): String? {
        return cache.get(sourceLang, targetLang, text)
    }

    fun clearCache() = cache.clear()
}
