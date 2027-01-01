package com.watranslate.app.translation

import com.watranslate.app.data.ChatMessage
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

data class SmartReplyOption(
    val replyText: String,
    val meaningText: String
)

data class AiProviderPreset(
    val name: String,
    val endpointUrl: String,
    val defaultModel: String
)

/**
 * Universal AI engine supporting ALL major API formats automatically:
 * 1) Google Gemini (:generateContent)
 * 2) Anthropic Claude (api.anthropic.com / /v1/messages)
 * 3) OpenAI-Compatible (OpenAI, Groq, OpenRouter, DeepSeek, Mistral, Together, custom proxies)
 */
class GeminiTranslationEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun translateAutoDetect(
        text: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL,
        style: String = "factual"
    ): Result<AutoTranslatedResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
        }
        val targetName = englishLanguageName(targetLang)
        val styleRule = if (style == "polite") {
            "Write like a polite, respectful native speaker of $targetName chatting on WhatsApp. Use authentic, natural native phrasing (never stiff word-for-word translation) and automatically soften any profanity or harsh slang while preserving the core message."
        } else {
            "Write like an authentic native speaker of $targetName chatting on WhatsApp — use natural, idiomatic native phrasing rather than robotic word-for-word translation, while staying 100% faithful to the exact factual meaning, numbers, names, and original tone. Do NOT soften, censor, or invent words."
        }
        val prompt = """
            You are a native-level, factual WhatsApp translator.
            Task:
            1. Detect the ISO-639-1 language code of the input message.
            2. Translate the input message into natural, native $targetName.
            $styleRule
            CRITICAL RULE: The TEXT line MUST be written strictly in $targetName. NEVER paraphrase in the input language or output Arabic script when translating to Indonesian.
            Reply in EXACTLY two lines:
            LANG:<language-code>
            TEXT:<native translation strictly in $targetName>

            Input message:
            $text
        """.trimIndent()

        val firstAttempt = callSinglePrompt(prompt, apiKey, model, endpointUrl).map { raw ->
            parseAutoDetectResponse(raw, fallbackLang = "ar")
        }

        // Auto-guard: if target is Latin-script (e.g. Indonesian/English) but model accidentally
        // returned Arabic script, retry once with an ultra-strict translation-only prompt.
        val res = firstAttempt.getOrNull()
        if (res != null &&
            !SupportedLanguages.isRtl(targetLang) &&
            containsArabicScript(res.translatedText)
        ) {
            val strictPrompt = "Translate the following text into $targetName using Latin alphabet ONLY. " +
                "Do NOT output any Arabic characters. Return ONLY the $targetName translation:\n\n$text"
            val retry = callSinglePrompt(strictPrompt, apiKey, model, endpointUrl)
            if (retry.isSuccess) {
                return@withContext Result.success(
                    AutoTranslatedResult(
                        detectedLang = res.detectedLang,
                        translatedText = retry.getOrThrow().trim()
                    )
                )
            }
        }
        firstAttempt
    }

    suspend fun translateExplicit(
        text: String,
        sourceLang: String,
        targetLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL,
        style: String = "factual"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
        }
        val srcName = englishLanguageName(sourceLang)
        val tgtName = englishLanguageName(targetLang)
        val styleRule = if (style == "polite") {
            "Write like a polite, courteous native speaker of $tgtName chatting on WhatsApp. Use authentic native phrasing and automatically remove or soften any profanity or harsh slang while keeping the core message clear."
        } else {
            "Write like a true native speaker of $tgtName chatting on WhatsApp — use natural, authentic native phrasing rather than robotic literal translation, while staying 100% faithful to the exact meaning, tone, numbers, and facts. Do NOT invent greetings and do NOT soften casual interjections (e.g. 'woi' means a casual 'hey' / 'يا هي', NEVER 'welcome')."
        }
        val prompt = "Translate this WhatsApp message from $srcName to native $tgtName. $styleRule " +
            "Output ONLY the $tgtName translation with no quotes or extra notes:\n\n$text"

        callSinglePrompt(prompt, apiKey, model, endpointUrl)
    }

    private fun containsArabicScript(text: String): Boolean {
        return text.any { ch -> ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' }
    }

    private fun englishLanguageName(code: String): String = SupportedLanguages.promptName(code)

    suspend fun generateSmartReplies(
        incomingMessage: String,
        peerLang: String,
        nativeLang: String,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL
    ): Result<List<SmartReplyOption>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
        }
        val peerName = SupportedLanguages.promptName(peerLang)
        val nativeName = SupportedLanguages.promptName(nativeLang)
        val prompt = """
            Give 3 short, polite, natural WhatsApp reply suggestions to the message below.
            Write each reply in $peerName and provide its meaning in $nativeName.
            Return EXACTLY 3 lines in this format (no numbering, no markdown):
            <reply in $peerName> || <meaning in $nativeName>

            Incoming message:
            $incomingMessage
        """.trimIndent()

        callSinglePrompt(prompt, apiKey, model, endpointUrl).map { raw ->
            parseSmartReplies(raw)
        }
    }

    suspend fun sendChat(
        history: List<ChatMessage>,
        apiKey: String,
        model: String = DEFAULT_MODEL,
        endpointUrl: String = DEFAULT_ENDPOINT_URL
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Masukkan API Key di tab Pengaturan"))
        }
        val recent = history.takeLast(12)
        val systemPrompt = "Kamu adalah asisten AI ATrans yang membantu chat WhatsApp, terjemahan, dan penyusunan balasan sopan. Jawab singkat, jelas, dan langsung pada intinya."
        callMultiTurn(systemPrompt, recent, apiKey.trim(), model.trim().ifBlank { DEFAULT_MODEL }, endpointUrl.trim().ifBlank { DEFAULT_ENDPOINT_URL })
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

    private fun callSinglePrompt(
        prompt: String,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        val singleMsg = listOf(ChatMessage(isUser = true, text = prompt))
        return callMultiTurn(
            systemPrompt = null,
            messages = singleMsg,
            apiKey = apiKey.trim(),
            model = model.trim().ifBlank { DEFAULT_MODEL },
            endpointUrl = endpointUrl.trim().ifBlank { DEFAULT_ENDPOINT_URL }
        )
    }

    private fun callMultiTurn(
        systemPrompt: String?,
        messages: List<ChatMessage>,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        if (!endpointUrl.startsWith("http://", ignoreCase = true) &&
            !endpointUrl.startsWith("https://", ignoreCase = true)
        ) {
            return Result.failure(IllegalArgumentException("Endpoint URL tidak valid, harus diawali https://"))
        }
        return when {
            endpointUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) ||
                endpointUrl.contains(":generateContent", ignoreCase = true) -> {
                callGeminiEndpoint(systemPrompt, messages, apiKey, model, endpointUrl)
            }
            endpointUrl.contains("api.anthropic.com", ignoreCase = true) ||
                endpointUrl.endsWith("/v1/messages", ignoreCase = true) -> {
                callAnthropicEndpoint(systemPrompt, messages, apiKey, model, endpointUrl)
            }
            else -> {
                callOpenAiCompatibleEndpoint(systemPrompt, messages, apiKey, model, endpointUrl)
            }
        }
    }

    private fun callGeminiEndpoint(
        systemPrompt: String?,
        messages: List<ChatMessage>,
        apiKey: String,
        model: String,
        endpointTemplate: String
    ): Result<String> {
        return try {
            val contents = JSONArray()
            messages.forEach { msg ->
                contents.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                    }
                )
            }
            val payload = JSONObject().apply {
                if (!systemPrompt.isNullOrBlank()) {
                    put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    )
                }
                put("contents", contents)
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.0)
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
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

    private fun callAnthropicEndpoint(
        systemPrompt: String?,
        messages: List<ChatMessage>,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        return try {
            val arr = JSONArray()
            messages.forEach { msg ->
                arr.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "assistant")
                        put("content", msg.text)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("model", model)
                put("max_tokens", 1024)
                if (!systemPrompt.isNullOrBlank()) put("system", systemPrompt)
                put("messages", arr)
            }

            val request = Request.Builder()
                .url(endpointUrl)
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(RuntimeException("HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val text = json
                    .getJSONArray("content")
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
        systemPrompt: String?,
        messages: List<ChatMessage>,
        apiKey: String,
        model: String,
        endpointUrl: String
    ): Result<String> {
        return try {
            val arr = JSONArray()
            if (!systemPrompt.isNullOrBlank()) {
                arr.put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
            }
            messages.forEach { msg ->
                arr.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "assistant")
                        put("content", msg.text)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", arr)
                put("temperature", 0.0)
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
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite"
        const val DEFAULT_ENDPOINT_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"

        val PROVIDER_PRESETS = listOf(
            AiProviderPreset("Gemini", DEFAULT_ENDPOINT_URL, "gemini-3.1-flash-lite"),
            AiProviderPreset("OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
            AiProviderPreset("Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
            AiProviderPreset("OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "google/gemini-2.0-flash-001"),
            AiProviderPreset("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-chat"),
            AiProviderPreset("Claude", "https://api.anthropic.com/v1/messages", "claude-3-5-haiku-latest")
        )

        val PRESET_MODELS = listOf(
            "gemini-3.1-flash-lite",
            "gemini-flash-latest",
            "gemini-3.8-flash"
        )

        fun parseAutoDetectResponse(raw: String, fallbackLang: String): AutoTranslatedResult {
            val lines = raw.trim().lines()
            var detected = fallbackLang
            val textLines = mutableListOf<String>()
            var foundTextPrefix = false

            for (line in lines) {
                val trimmed = line.trim()
                if (!foundTextPrefix && trimmed.startsWith("LANG:", ignoreCase = true)) {
                    val code = trimmed.substringAfter(":").trim().lowercase().take(12)
                    if (code.length >= 2 && code.all { it.isLetter() || it == '-' }) {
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

        fun parseSmartReplies(raw: String): List<SmartReplyOption> {
            return raw.lines()
                .map { it.trim().removePrefix("-").removePrefix("*").trim() }
                .filter { it.contains("||") }
                .mapNotNull { line ->
                    val parts = line.split("||", limit = 2)
                    val reply = parts[0].trim()
                    val meaning = parts.getOrNull(1)?.trim().orEmpty()
                    if (reply.isNotBlank()) SmartReplyOption(reply, meaning) else null
                }
                .take(3)
        }
    }
}
