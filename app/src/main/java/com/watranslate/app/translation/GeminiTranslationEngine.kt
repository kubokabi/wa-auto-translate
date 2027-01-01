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
 * Optional Gemini API translation engine for natural/colloquial WhatsApp chat translation.
 * Disabled by default; only invoked if the user explicitly enables it and provides an API key.
 */
class GeminiTranslationEngine : TranslationEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        onStatus: ((String) -> Unit)?
    ): Result<String> {
        return Result.failure(IllegalStateException("Gunakan translateWithKey() dengan API key"))
    }

    suspend fun translateWithKey(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        onStatus: ((String) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            onStatus?.invoke("Menerjemahkan via Gemini...")
            val prompt = "Translate the following WhatsApp chat message from ${SupportedLanguages.label(sourceLang)} ($sourceLang) " +
                "to ${SupportedLanguages.label(targetLang)} ($targetLang). " +
                "Keep the tone natural for chat. Return ONLY the translated text without quotes or explanation:\n\n$text"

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
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey"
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
}
