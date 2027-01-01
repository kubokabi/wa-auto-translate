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
 * Flexible AI translation engine supporting both:
 * 1) Google Gemini REST API (default: https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent)
 * 2) OpenAI-compatible APIs (OpenRouter, Groq, DeepSeek, custom proxies ending in /chat/completions)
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
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL
    ): Result<AutoTranslatedResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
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

        callAi(prompt, apiKey, model, endpointUrl).map { raw ->
            parseAutoDetectResponse(raw, fallbackLang = "ar")
        }
    }

    suspend fun translateExplicit(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
        }
        val prompt = "Translate this WhatsApp reply from ${SupportedLanguages.label(sourceLang)} ($sourceLang) " +
            "to natural, polite ${SupportedLanguages.label(targetLang)} ($targetLang) chat style. " +
            "Return ONLY the translated text without quotes or explanation:\n\n$text"

        callAi(prompt, apiKey, model, endpointUrl)
    }

    suspend fun testConnection(
        apiKey: String,
        model: String,
        endpointUrl: String = DEFAULT_ENDPOINT_URL
    ): Result<String> {
        return translateExplicit(
            text = "السلام عليكم كيف حالك؟",
            sourceLang = "ar",
            targetLang = "id",
            apiKey = apiKey,
            model = model,
            endpointUrl = endpointUrl
        )
    }

    private fun callAi(
        prompt: String,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        val cleanModel = model.trim().ifBlank { DEFAULT_MODEL }
        val cleanUrl = endpointUrl.trim().ifBlank { DEFAULT_ENDPOINT_URL }
        val isGemini = cleanUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) ||
            cleanUrl.contains(":generateContent", ignoreCase = true)

        return if (isGemini) {
            callGeminiEndpoint(prompt, apiKey.trim(), cleanModel, cleanUrl)
        } else {
            callOpenAiCompatibleEndpoint(prompt, apiKey.trim(), cleanModel, cleanUrl)
        }
    }

    private fun callGeminiEndpoint(
        prompt: String,
        apiKey: String,
        model: String,
        endpointTemplate: String
    ): Result<String> {
        return try {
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

            var resolvedUrl = endpointTemplate.replace("{model}", model)
            if (!resolvedUrl.contains("key=")) {
                val sep = if (resolvedUrl.contains("?")) "&" else "?"
                resolvedUrl = "$resolvedUrl${sep}key=$apiKey"
            }

            val request = Request.Builder()
                .url(resolvedUrl)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(RuntimeException("HTTP ${response.code}"))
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

    private fun callOpenAiCompatibleEndpoint(
        prompt: String,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        return try {
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", prompt)
                        }
                    )
                )
                put("temperature", 0.2)
            }

            val request = Request.Builder()
                .url(endpointUrl)
                .header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(RuntimeException("HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val text = json
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
        const val DEFAULT_ENDPOINT_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"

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
