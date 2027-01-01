package com.watranslate.app

import android.app.Application
import com.watranslate.app.data.ChatHistoryRepository
import com.watranslate.app.data.PreferencesRepository
import com.watranslate.app.translation.ChatLanguageMemory
import com.watranslate.app.translation.GeminiTranslationEngine
import com.watranslate.app.translation.TranslationCache
import com.watranslate.app.translation.TranslationCoordinator

class WaTranslateApp : Application() {
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var chatHistoryRepository: ChatHistoryRepository
        private set
    lateinit var geminiEngine: GeminiTranslationEngine
        private set
    lateinit var translationCoordinator: TranslationCoordinator
        private set
    lateinit var chatLanguageMemory: ChatLanguageMemory
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = PreferencesRepository(this)
        chatHistoryRepository = ChatHistoryRepository(this)
        geminiEngine = GeminiTranslationEngine()
        translationCoordinator = TranslationCoordinator(
            geminiEngine = geminiEngine,
            cache = TranslationCache(maxEntries = 500)
        )
        chatLanguageMemory = ChatLanguageMemory()
    }
}
