package com.watranslate.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.watranslate.app.translation.GeminiTranslationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wa_translate_prefs")

data class UserSettings(
    val isEnabled: Boolean = true,
    val nativeLanguage: String = "id",
    val defaultTargetLanguage: String = "ar",
    val geminiApiKey: String = "",
    val geminiModel: String = GeminiTranslationEngine.DEFAULT_MODEL,
    val aiEndpointUrl: String = GeminiTranslationEngine.DEFAULT_ENDPOINT_URL,
    val translationStyle: String = "factual",
    val chatLanguageMap: Map<String, String> = emptyMap(),
    val allowAllApps: Boolean = true,
    val allowedAppPackages: Set<String> = emptySet()
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val IS_ENABLED = booleanPreferencesKey("is_enabled")
        val NATIVE_LANG = stringPreferencesKey("native_lang")
        val DEFAULT_TARGET_LANG = stringPreferencesKey("default_target_lang")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val AI_ENDPOINT_URL = stringPreferencesKey("ai_endpoint_url")
        val TRANSLATION_STYLE = stringPreferencesKey("translation_style")
        val CHAT_LANG_MAP_JSON = stringPreferencesKey("chat_lang_map_json")
        val ALLOW_ALL_APPS = booleanPreferencesKey("allow_all_apps")
        val ALLOWED_APP_PACKAGES = stringSetPreferencesKey("allowed_app_packages")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            isEnabled = prefs[Keys.IS_ENABLED] ?: true,
            nativeLanguage = prefs[Keys.NATIVE_LANG] ?: "id",
            defaultTargetLanguage = prefs[Keys.DEFAULT_TARGET_LANG] ?: "ar",
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            geminiModel = prefs[Keys.GEMINI_MODEL]?.ifBlank { GeminiTranslationEngine.DEFAULT_MODEL }
                ?: GeminiTranslationEngine.DEFAULT_MODEL,
            aiEndpointUrl = prefs[Keys.AI_ENDPOINT_URL]?.ifBlank { GeminiTranslationEngine.DEFAULT_ENDPOINT_URL }
                ?: GeminiTranslationEngine.DEFAULT_ENDPOINT_URL,
            translationStyle = prefs[Keys.TRANSLATION_STYLE]?.ifBlank { "factual" } ?: "factual",
            chatLanguageMap = decodeMap(prefs[Keys.CHAT_LANG_MAP_JSON]),
            allowAllApps = prefs[Keys.ALLOW_ALL_APPS] ?: true,
            allowedAppPackages = prefs[Keys.ALLOWED_APP_PACKAGES] ?: emptySet()
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IS_ENABLED] = enabled }
    }

    suspend fun setNativeLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.NATIVE_LANG] = langCode }
    }

    suspend fun setDefaultTargetLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.DEFAULT_TARGET_LANG] = langCode }
    }

    suspend fun setGeminiApiKey(apiKey: String) {
        context.dataStore.edit { it[Keys.GEMINI_API_KEY] = apiKey.trim() }
    }

    suspend fun setGeminiModel(model: String) {
        context.dataStore.edit {
            it[Keys.GEMINI_MODEL] = model.trim().ifBlank { GeminiTranslationEngine.DEFAULT_MODEL }
        }
    }

    suspend fun setAiEndpointUrl(url: String) {
        context.dataStore.edit {
            it[Keys.AI_ENDPOINT_URL] = url.trim().ifBlank { GeminiTranslationEngine.DEFAULT_ENDPOINT_URL }
        }
    }

    suspend fun setTranslationStyle(style: String) {
        context.dataStore.edit {
            it[Keys.TRANSLATION_STYLE] = if (style == "polite") "polite" else "factual"
        }
    }

    suspend fun setAllowAllApps(allowAll: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_ALL_APPS] = allowAll }
    }

    suspend fun setAllowedAppPackages(packages: Set<String>) {
        context.dataStore.edit { it[Keys.ALLOWED_APP_PACKAGES] = packages }
    }

    suspend fun toggleAllowedAppPackage(
        pkg: String,
        allowed: Boolean,
        allInstalledPackages: Set<String>
    ) {
        context.dataStore.edit { prefs ->
            val allowAll = prefs[Keys.ALLOW_ALL_APPS] ?: true
            if (allowAll && !allowed) {
                val updated = allInstalledPackages.toMutableSet()
                updated.remove(pkg)
                prefs[Keys.ALLOW_ALL_APPS] = false
                prefs[Keys.ALLOWED_APP_PACKAGES] = updated
            } else {
                val updated = (prefs[Keys.ALLOWED_APP_PACKAGES] ?: emptySet()).toMutableSet()
                if (allowed) updated.add(pkg) else updated.remove(pkg)
                prefs[Keys.ALLOWED_APP_PACKAGES] = updated
            }
        }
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
