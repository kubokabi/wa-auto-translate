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

/**
 * Gemini AI translation engine tuned for natural WhatsApp chat (including colloquial dialects
 * like Gulf/Saudi Arabic Ammiyah and Indonesian slang). Uses thinkingBudget=0 for fast responses.
 */
class GeminiTranslationEngine : TranslationEngine {

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
        val PRESET_MODELS = listOf(
            "gemini-flash-latest",
            "gemini-3.8-flash",
            "gemini-3.5-flash"
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        onStatus: ((String) -> Unit)?
    ): Result<String> {
        return Result.failure(IllegalStateException("Gunakan translateWithKey()"))
    }

    suspend fun translateWithKey(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        onStatus: ((String) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            onStatus?.invoke("Menerjemahkan...")
            val cleanModel = model.trim().ifBlank { DEFAULT_MODEL }
            val prompt = "Translate this WhatsApp message from ${SupportedLanguages.label(sourceLang)} ($sourceLang) " +
                "to natural ${SupportedLanguages.label(targetLang)} ($targetLang) chat style. " +
                "Understand colloquial/dialect expressions accurately. Return ONLY the translated text without quotes or notes:\n\n$text"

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
                    return@withContext Result.failure(RuntimeException("Gemini HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val translated = json
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
                Result.success(translated)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(apiKey: String, model: String): Result<String> {
        return translateWithKey(
            text = "السلام عليكم كيف حالك؟",
            sourceLang = "ar",
            targetLang = "id",
            apiKey = apiKey,
            model = model
        )
    }
}
