package com.watranslate.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.watranslate.app.WaTranslateApp
import com.watranslate.app.data.UserSettings
import com.watranslate.app.overlay.FloatingOverlayManager
import com.watranslate.app.overlay.OverlayUiState
import com.watranslate.app.overlay.TranslatedMessageItem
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
 * AccessibilityService scoped strictly to com.whatsapp and com.whatsapp.w4b.
 * - Reads visible incoming foreign messages and renders translations on a floating overlay.
 * - Remembers the detected language per chat room.
 * - Translates outgoing drafts via ACTION_SET_TEXT ONLY when user taps the floating button.
 * - NEVER clicks WhatsApp's Send button (100% anti-ban / human-in-the-loop).
 */
class WhatsAppAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: FloatingOverlayManager

    private var currentSettings = UserSettings()
    private var currentChatTitle = ""
    private var activePeerLang = "ar"
    private var lastOriginalDraft: String? = null
    private var lastScannedSignature = ""
    private var isInWhatsApp = false
    private var scanJob: Job? = null

    private val app: WaTranslateApp
        get() = application as WaTranslateApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlayManager = FloatingOverlayManager(
            context = this,
            onTranslateOutgoingClick = { handleTranslateOutgoing() },
            onUndoOutgoingClick = { handleUndoOutgoing() },
            onTargetLangSelected = { lang -> handleManualTargetLang(lang) },
            onToggleEnabledClick = { handleToggleEnabled() },
            onRefreshClick = { scheduleScan(force = true) }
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
                        isAutoTranslateEnabled = settings.isEnabled,
                        nativeLang = settings.nativeLanguage,
                        activePeerLang = activePeerLang
                    )
                }
                if (isInWhatsApp && settings.isEnabled) {
                    scheduleScan(force = true)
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
        if (!Settings.canDrawOverlays(this)) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                scheduleScan(force = false)
            }
        }
    }

    override fun onInterrupt() {
        scanJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanJob?.cancel()
        if (::overlayManager.isInitialized) {
            overlayManager.destroy()
        }
        serviceScope.cancel()
    }

    private fun scheduleScan(force: Boolean) {
        scanJob?.cancel()
        scanJob = serviceScope.launch {
            if (!force) delay(400L)
            scanActiveWhatsAppScreen(force)
        }
    }

    private suspend fun scanActiveWhatsAppScreen(force: Boolean) {
        val root = rootInActiveWindow ?: return
        val parsed = WhatsAppNodeParser.parseScreen(root)

        if (!parsed.isInChatRoom) {
            overlayManager.hide()
            return
        }

        val chatChanged = parsed.chatTitle != currentChatTitle
        if (chatChanged) {
            currentChatTitle = parsed.chatTitle
            lastOriginalDraft = null
            activePeerLang = app.chatLanguageMemory.getLanguage(
                currentChatTitle,
                currentSettings.defaultTargetLanguage
            )
        }

        overlayManager.show()
        overlayManager.updateState {
            it.copy(
                isVisible = true,
                isAutoTranslateEnabled = currentSettings.isEnabled,
                chatTitle = currentChatTitle,
                nativeLang = currentSettings.nativeLanguage,
                activePeerLang = activePeerLang,
                canUndoOutgoing = lastOriginalDraft != null
            )
        }

        if (!currentSettings.isEnabled) {
            overlayManager.updateState { it.copy(statusMessage = "Auto-translate dijeda") }
            return
        }

        val recentMessages = parsed.visibleMessages.takeLast(8)
        val signature = "$currentChatTitle|${recentMessages.joinToString("\u001F")}"
        if (!force && signature == lastScannedSignature) return
        lastScannedSignature = signature

        val translatedItems = mutableListOf<TranslatedMessageItem>()
        val nativeLang = currentSettings.nativeLanguage

        for (msg in recentMessages) {
            val detected = app.languageDetector.detectLanguage(msg) ?: continue
            if (detected.equals(nativeLang, ignoreCase = true)) continue

            // Remember detected peer language for this chat room
            if (app.chatLanguageMemory.rememberLanguage(currentChatTitle, detected)) {
                activePeerLang = detected
                serviceScope.launch {
                    app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
                }
            } else {
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentChatTitle,
                    currentSettings.defaultTargetLanguage
                )
            }

            val result = app.translationCoordinator.translate(
                text = msg,
                sourceLang = detected,
                targetLang = nativeLang,
                engineType = currentSettings.engineType,
                geminiApiKey = currentSettings.geminiApiKey,
                onStatus = { status ->
                    overlayManager.updateState { it.copy(statusMessage = status) }
                }
            )

            result.onSuccess { translated ->
                if (translated.isNotBlank() && !translated.equals(msg, ignoreCase = true)) {
                    translatedItems.add(
                        TranslatedMessageItem(
                            originalText = MessageFilter.cleanSnippet(msg, 100),
                            translatedText = translated,
                            sourceLang = detected,
                            targetLang = nativeLang
                        )
                    )
                }
            }
        }

        val latestThree = translatedItems.takeLast(3)
        overlayManager.updateState {
            it.copy(
                activePeerLang = activePeerLang,
                items = if (latestThree.isNotEmpty() || chatChanged) latestThree else it.items,
                statusMessage = null
            )
        }
    }

    private fun handleTranslateOutgoing() {
        val root = rootInActiveWindow ?: return
        val inputNode = WhatsAppNodeParser.findInputNode(root)
        val draft = inputNode?.text?.toString()?.trim().orEmpty()

        if (draft.isEmpty()) {
            overlayManager.updateState { it.copy(statusMessage = "Ketik balasan dulu di kotak pesan WA") }
            return
        }

        val targetLang = activePeerLang.ifBlank { currentSettings.defaultTargetLanguage }
        val sourceLang = currentSettings.nativeLanguage

        serviceScope.launch {
            overlayManager.updateState {
                it.copy(
                    isTranslatingOutgoing = true,
                    statusMessage = "Menerjemahkan ke ${SupportedLanguages.label(targetLang)}..."
                )
            }

            val result = app.translationCoordinator.translate(
                text = draft,
                sourceLang = sourceLang,
                targetLang = targetLang,
                engineType = currentSettings.engineType,
                geminiApiKey = currentSettings.geminiApiKey,
                onStatus = { status ->
                    overlayManager.updateState { it.copy(statusMessage = status) }
                }
            )

            result.onSuccess { translated ->
                val freshRoot = rootInActiveWindow
                val freshInput = WhatsAppNodeParser.findInputNode(freshRoot)
                if (freshInput != null && setNodeText(freshInput, translated)) {
                    lastOriginalDraft = draft
                    overlayManager.updateState {
                        it.copy(
                            isTranslatingOutgoing = false,
                            canUndoOutgoing = true,
                            statusMessage = "Siap dikirim (${SupportedLanguages.label(targetLang)}). Tekan Kirim di WA."
                        )
                    }
                } else {
                    overlayManager.updateState {
                        it.copy(
                            isTranslatingOutgoing = false,
                            statusMessage = "Gagal mengisi kotak ketik WA. Coba tap kotak pesan dulu."
                        )
                    }
                }
            }.onFailure { err ->
                overlayManager.updateState {
                    it.copy(
                        isTranslatingOutgoing = false,
                        statusMessage = "Gagal menerjemahkan: ${err.localizedMessage ?: "Cek koneksi/model"}"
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
                    statusMessage = "Teks asli dikembalikan"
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
                statusMessage = "Target balasan: ${SupportedLanguages.label(langCode)}"
            )
        }
    }

    private fun handleToggleEnabled() {
        val next = !currentSettings.isEnabled
        serviceScope.launch {
            app.preferencesRepository.setEnabled(next)
        }
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
