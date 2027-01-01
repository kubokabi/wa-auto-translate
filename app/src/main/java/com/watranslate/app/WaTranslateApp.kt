package com.watranslate.app

import android.app.Application
import com.watranslate.app.data.PreferencesRepository
import com.watranslate.app.translation.ChatLanguageMemory
import com.watranslate.app.translation.GeminiTranslationEngine
import com.watranslate.app.translation.LanguageDetector
import com.watranslate.app.translation.MlKitTranslationEngine
import com.watranslate.app.translation.TranslationCache
import com.watranslate.app.translation.TranslationCoordinator

class WaTranslateApp : Application() {
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var mlKitEngine: MlKitTranslationEngine
        private set
    lateinit var geminiEngine: GeminiTranslationEngine
        private set
    lateinit var languageDetector: LanguageDetector
        private set
    lateinit var translationCoordinator: TranslationCoordinator
        private set
    lateinit var chatLanguageMemory: ChatLanguageMemory
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = PreferencesRepository(this)
        mlKitEngine = MlKitTranslationEngine()
        geminiEngine = GeminiTranslationEngine()
        languageDetector = LanguageDetector()
        translationCoordinator = TranslationCoordinator(
            mlKitEngine = mlKitEngine,
            geminiEngine = geminiEngine,
            cache = TranslationCache(maxEntries = 500)
        )
        chatLanguageMemory = ChatLanguageMemory()
    }
}
