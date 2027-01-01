package com.watranslate.app.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AutoTranslatedResult(
    val detectedLang: String,
    val translatedText: String
)

/**
 * Full Gemini AI translation engine tuned for natural WhatsApp chat (including colloquial
 * dialects like Saudi/Gulf Arabic Ammiyah and Indonesian slang). Uses thinkingBudget=0 for speed.
 */
class GeminiTranslationEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun translateAutoDetect(
        text: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL
    ): Result<AutoTranslatedResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan Gemini API Key di tab Pengaturan"))
        }
        val prompt = """
            Detect the ISO-639-1 language code of this WhatsApp message and translate it into natural ${SupportedLanguages.label(targetLang)} ($targetLang) chat style.
            Understand colloquial dialects (such as Gulf/Saudi/Egyptian Arabic Ammiyah) and slang accurately.
            Reply in EXACTLY two lines:
            LANG:<2-letter-code>
            TEXT:<translated message only, no quotes or notes>

            Message:
            $text
        """.trimIndent()

        callGemini(prompt, apiKey, model).map { raw ->
            parseAutoDetectResponse(raw, fallbackLang = "ar")
        }
    }

    suspend fun translateExplicit(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan Gemini API Key di tab Pengaturan"))
        }
        val prompt = "Translate this WhatsApp reply from ${SupportedLanguages.label(sourceLang)} ($sourceLang) " +
            "to natural, polite ${SupportedLanguages.label(targetLang)} ($targetLang) chat style. " +
            "Return ONLY the translated text without quotes or explanation:\n\n$text"

        callGemini(prompt, apiKey, model)
    }

    suspend fun testConnection(apiKey: String, model: String): Result<String> {
        return translateExplicit(
            text = "السلام عليكم كيف حالك؟",
            sourceLang = "ar",
            targetLang = "id",
            apiKey = apiKey,
            model = model
        )
    }

    private fun callGemini(prompt: String, apiKey: String, model: String): Result<String> {
        return try {
            val cleanModel = model.trim().ifBlank { DEFAULT_MODEL }
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put(
                        "thinkingConfig",
                        JSONObject().put("thinkingBudget", 0)
                    )
                )
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=${apiKey.trim()}"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(RuntimeException("Gemini HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val text = json
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
        val PRESET_MODELS = listOf(
            "gemini-flash-latest",
            "gemini-3.8-flash",
            "gemini-3.5-flash"
        )

        fun parseAutoDetectResponse(raw: String, fallbackLang: String): AutoTranslatedResult {
            val lines = raw.trim().lines()
            var detected = fallbackLang
            val textLines = mutableListOf<String>()
            var foundTextPrefix = false

            for (line in lines) {
                val trimmed = line.trim()
                if (!foundTextPrefix && trimmed.startsWith("LANG:", ignoreCase = true)) {
                    val code = trimmed.substringAfter(":").trim().lowercase().take(2)
                    if (code.length == 2 && code.all { it.isLetter() }) {
                        detected = code
                    }
                } else if (!foundTextPrefix && trimmed.startsWith("TEXT:", ignoreCase = true)) {
                    foundTextPrefix = true
                    val first = trimmed.substringAfter(":").trim()
                    if (first.isNotEmpty()) textLines.add(first)
                } else {
                    textLines.add(line)
                }
            }

            val finalText = textLines.joinToString("\n").trim().ifBlank { raw.trim() }
            return AutoTranslatedResult(detectedLang = detected, translatedText = finalText)
        }
    }
}
