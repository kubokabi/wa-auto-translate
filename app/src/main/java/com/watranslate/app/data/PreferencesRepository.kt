package com.watranslate.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.watranslate.app.translation.EngineType
import com.watranslate.app.translation.GeminiTranslationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wa_translate_prefs")

data class UserSettings(
    val isEnabled: Boolean = true,
    val showOnlyWhenTyping: Boolean = false,
    val nativeLanguage: String = "id",
    val defaultTargetLanguage: String = "ar",
    val engineType: EngineType = EngineType.ML_KIT,
    val geminiApiKey: String = "",
    val geminiModel: String = GeminiTranslationEngine.DEFAULT_MODEL,
    val chatLanguageMap: Map<String, String> = emptyMap()
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val IS_ENABLED = booleanPreferencesKey("is_enabled")
        val SHOW_ONLY_WHEN_TYPING = booleanPreferencesKey("show_only_when_typing")
        val NATIVE_LANG = stringPreferencesKey("native_lang")
        val DEFAULT_TARGET_LANG = stringPreferencesKey("default_target_lang")
        val ENGINE_TYPE = stringPreferencesKey("engine_type")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val CHAT_LANG_MAP_JSON = stringPreferencesKey("chat_lang_map_json")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            isEnabled = prefs[Keys.IS_ENABLED] ?: true,
            showOnlyWhenTyping = prefs[Keys.SHOW_ONLY_WHEN_TYPING] ?: false,
            nativeLanguage = prefs[Keys.NATIVE_LANG] ?: "id",
            defaultTargetLanguage = prefs[Keys.DEFAULT_TARGET_LANG] ?: "ar",
            engineType = prefs[Keys.ENGINE_TYPE]?.let {
                runCatching { EngineType.valueOf(it) }.getOrNull()
            } ?: EngineType.ML_KIT,
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            geminiModel = prefs[Keys.GEMINI_MODEL]?.ifBlank { GeminiTranslationEngine.DEFAULT_MODEL }
                ?: GeminiTranslationEngine.DEFAULT_MODEL,
            chatLanguageMap = decodeMap(prefs[Keys.CHAT_LANG_MAP_JSON])
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IS_ENABLED] = enabled }
    }

    suspend fun setShowOnlyWhenTyping(onlyWhenTyping: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_ONLY_WHEN_TYPING] = onlyWhenTyping }
    }

    suspend fun setNativeLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.NATIVE_LANG] = langCode }
    }

    suspend fun setDefaultTargetLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.DEFAULT_TARGET_LANG] = langCode }
    }

    suspend fun setEngineType(engineType: EngineType) {
        context.dataStore.edit { it[Keys.ENGINE_TYPE] = engineType.name }
    }

    suspend fun setGeminiApiKey(apiKey: String) {
        context.dataStore.edit { it[Keys.GEMINI_API_KEY] = apiKey.trim() }
    }

    suspend fun setGeminiModel(model: String) {
        context.dataStore.edit { it[Keys.GEMINI_MODEL] = model.trim().ifBlank { GeminiTranslationEngine.DEFAULT_MODEL } }
    }

    suspend fun saveChatLanguageMap(map: Map<String, String>) {
        val json = JSONObject().apply {
            map.forEach { (k, v) -> put(k, v) }
        }.toString()
        context.dataStore.edit { it[Keys.CHAT_LANG_MAP_JSON] = json }
    }

    private fun decodeMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.optString(key)
                if (value.isNotBlank()) result[key] = value
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
