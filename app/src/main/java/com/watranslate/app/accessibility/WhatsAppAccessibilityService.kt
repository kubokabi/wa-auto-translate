package com.watranslate.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.watranslate.app.WaTranslateApp
import com.watranslate.app.data.UserSettings
import com.watranslate.app.overlay.FloatingOverlayManager
import com.watranslate.app.overlay.SelectableMessageItem
import com.watranslate.app.translation.SupportedLanguages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Zero-loop, on-demand AccessibilityService scoped strictly to com.whatsapp & com.whatsapp.w4b.
 * - Never auto-translates in a background loop on every event.
 * - Lightweight screen check updates only room visibility and typing state.
 * - Translates ONLY the specific incoming message the user taps, or the outgoing draft on tap.
 * - NEVER clicks WhatsApp's Send button (100% anti-ban).
 */
class WhatsAppAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: FloatingOverlayManager

    private var currentSettings = UserSettings()
    private var currentChatTitle = ""
    private var activePeerLang = "ar"
    private var lastOriginalDraft: String? = null
    private var isInWhatsApp = false
    private var uiCheckJob: Job? = null

    private val app: WaTranslateApp
        get() = application as WaTranslateApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlayManager = FloatingOverlayManager(
            context = this,
            onOpenPanelClick = { loadSelectableMessages() },
            onRefreshMessagesClick = { loadSelectableMessages() },
            onMessageSelected = { item -> translateSelectedMessage(item) },
            onTranslateOutgoingClick = { handleTranslateOutgoing() },
            onUndoOutgoingClick = { handleUndoOutgoing() },
            onTargetLangSelected = { lang -> handleManualTargetLang(lang) }
        )

        serviceScope.launch {
            app.preferencesRepository.settingsFlow.collectLatest { settings ->
                currentSettings = settings
                app.chatLanguageMemory.loadAll(settings.chatLanguageMap)
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentChatTitle,
                    settings.defaultTargetLanguage
                )
                overlayManager.updateState {
                    it.copy(
                        nativeLang = settings.nativeLanguage,
                        activePeerLang = activePeerLang
                    )
                }
                if (!settings.isEnabled) {
                    overlayManager.hide()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val isWaPackage = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"

        if (!isWaPackage) {
            if (isInWhatsApp) {
                isInWhatsApp = false
                overlayManager.hide()
            }
            return
        }

        isInWhatsApp = true
        if (!currentSettings.isEnabled || !Settings.canDrawOverlays(this)) {
            overlayManager.hide()
            return
        }

        // Lightweight throttled check ONLY for chat room presence & typing state (NO auto-translate!)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            scheduleLightweightCheck()
        }
    }

    override fun onInterrupt() {
        uiCheckJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiCheckJob?.cancel()
        if (::overlayManager.isInitialized) {
            overlayManager.destroy()
        }
        serviceScope.cancel()
    }

    private fun scheduleLightweightCheck() {
        uiCheckJob?.cancel()
        uiCheckJob = serviceScope.launch {
            delay(250L)
            val root = rootInActiveWindow ?: return@launch
            val parsed = WhatsAppNodeParser.parseScreen(root)

            if (!parsed.isInChatRoom) {
                overlayManager.hide()
                return@launch
            }

            if (parsed.chatTitle != currentChatTitle) {
                currentChatTitle = parsed.chatTitle
                lastOriginalDraft = null
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentChatTitle,
                    currentSettings.defaultTargetLanguage
                )
                overlayManager.updateState {
                    it.copy(
                        chatTitle = currentChatTitle,
                        activePeerLang = activePeerLang,
                        messages = emptyList(),
                        canUndoOutgoing = false,
                        statusMessage = null
                    )
                }
            }

            val isTyping = parsed.inputText.isNotBlank()
            val shouldShow = !currentSettings.showOnlyWhenTyping ||
                isTyping ||
                lastOriginalDraft != null ||
                overlayManager.isPanelExpanded()

            if (shouldShow) {
                overlayManager.show()
            } else {
                overlayManager.hide()
            }

            overlayManager.updateState {
                it.copy(
                    isVisible = shouldShow,
                    isTyping = isTyping,
                    chatTitle = currentChatTitle,
                    nativeLang = currentSettings.nativeLanguage,
                    activePeerLang = activePeerLang,
                    canUndoOutgoing = lastOriginalDraft != null
                )
            }
        }
    }

    /**
     * Triggered ONLY when user opens the overlay card or taps Refresh.
     * Snapshots latest visible messages without translating them until user picks one.
     */
    private fun loadSelectableMessages() {
        val root = rootInActiveWindow ?: return
        val parsed = WhatsAppNodeParser.parseScreen(root)
        val nativeLang = currentSettings.nativeLanguage
        val visible = parsed.visibleMessages.takeLast(5)

        val items = visible.map { msg ->
            val cached = app.translationCoordinator.getCached(activePeerLang, nativeLang, msg)
            SelectableMessageItem(
                id = msg.hashCode().toString(),
                originalText = msg,
                snippet = MessageFilter.cleanSnippet(msg, 120),
                detectedLang = if (cached != null) activePeerLang else null,
                translatedText = cached,
                isTranslating = false
            )
        }

        overlayManager.updateState {
            it.copy(
                messages = items,
                statusMessage = null
            )
        }
    }

    /**
     * Translates ONLY the single message the user explicitly tapped.
     */
    private fun translateSelectedMessage(item: SelectableMessageItem) {
        serviceScope.launch {
            overlayManager.updateState { state ->
                state.copy(
                    statusMessage = null,
                    messages = state.messages.map {
                        if (it.id == item.id) it.copy(isTranslating = true) else it
                    }
                )
            }

            val nativeLang = currentSettings.nativeLanguage
            val detected = app.languageDetector.detectLanguage(item.originalText)
                ?.takeUnless { it.equals(nativeLang, ignoreCase = true) }
                ?: activePeerLang

            if (!detected.equals(nativeLang, ignoreCase = true)) {
                if (app.chatLanguageMemory.rememberLanguage(currentChatTitle, detected)) {
                    activePeerLang = detected
                    app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
                }
            }

            val result = app.translationCoordinator.translate(
                text = item.originalText,
                sourceLang = detected,
                targetLang = nativeLang,
                engineType = currentSettings.engineType,
                geminiApiKey = currentSettings.geminiApiKey,
                geminiModel = currentSettings.geminiModel,
                onStatus = { status ->
                    overlayManager.updateState { it.copy(statusMessage = status) }
                }
            )

            result.fold(
                onSuccess = { translated ->
                    overlayManager.updateState { state ->
                        state.copy(
                            activePeerLang = activePeerLang,
                            statusMessage = null,
                            messages = state.messages.map {
                                if (it.id == item.id) {
                                    it.copy(
                                        detectedLang = detected,
                                        translatedText = translated,
                                        isTranslating = false
                                    )
                                } else it
                            }
                        )
                    }
                },
                onFailure = { err ->
                    overlayManager.updateState { state ->
                        state.copy(
                            statusMessage = err.localizedMessage ?: "Gagal menerjemahkan",
                            messages = state.messages.map {
                                if (it.id == item.id) it.copy(isTranslating = false) else it
                            }
                        )
                    }
                }
            )
        }
    }

    private fun handleTranslateOutgoing() {
        val root = rootInActiveWindow ?: return
        val inputNode = WhatsAppNodeParser.findInputNode(root)
        val draft = inputNode?.text?.toString()?.trim().orEmpty()

        if (draft.isEmpty()) {
            overlayManager.updateState { it.copy(statusMessage = "Ketik pesan di WA terlebih dahulu") }
            return
        }

        val targetLang = activePeerLang.ifBlank { currentSettings.defaultTargetLanguage }
        val sourceLang = currentSettings.nativeLanguage

        serviceScope.launch {
            overlayManager.updateState {
                it.copy(isTranslatingOutgoing = true, statusMessage = null)
            }

            val result = app.translationCoordinator.translate(
                text = draft,
                sourceLang = sourceLang,
                targetLang = targetLang,
                engineType = currentSettings.engineType,
                geminiApiKey = currentSettings.geminiApiKey,
                geminiModel = currentSettings.geminiModel,
                onStatus = { status ->
                    overlayManager.updateState { it.copy(statusMessage = status) }
                }
            )

            result.onSuccess { translated ->
                val freshInput = WhatsAppNodeParser.findInputNode(rootInActiveWindow)
                if (freshInput != null && setNodeText(freshInput, translated)) {
                    lastOriginalDraft = draft
                    overlayManager.updateState {
                        it.copy(
                            isTranslatingOutgoing = false,
                            canUndoOutgoing = true,
                            statusMessage = null
                        )
                    }
                } else {
                    overlayManager.updateState {
                        it.copy(
                            isTranslatingOutgoing = false,
                            statusMessage = "Ketuk kotak ketik WA lalu coba lagi"
                        )
                    }
                }
            }.onFailure { err ->
                overlayManager.updateState {
                    it.copy(
                        isTranslatingOutgoing = false,
                        statusMessage = err.localizedMessage ?: "Gagal menerjemahkan"
                    )
                }
            }
        }
    }

    private fun handleUndoOutgoing() {
        val original = lastOriginalDraft ?: return
        val freshInput = WhatsAppNodeParser.findInputNode(rootInActiveWindow)
        if (freshInput != null && setNodeText(freshInput, original)) {
            lastOriginalDraft = null
            overlayManager.updateState {
                it.copy(
                    canUndoOutgoing = false,
                    statusMessage = null
                )
            }
        }
    }

    private fun handleManualTargetLang(langCode: String) {
        activePeerLang = langCode
        if (currentChatTitle.isNotBlank()) {
            app.chatLanguageMemory.rememberLanguage(currentChatTitle, langCode)
            serviceScope.launch {
                app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
            }
        }
        overlayManager.updateState {
            it.copy(
                activePeerLang = langCode,
                statusMessage = null
            )
        }
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
