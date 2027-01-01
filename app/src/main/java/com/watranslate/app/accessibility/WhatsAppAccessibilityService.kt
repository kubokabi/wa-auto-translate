package com.watranslate.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.watranslate.app.WaTranslateApp
import com.watranslate.app.data.UserSettings
import com.watranslate.app.overlay.FloatingOverlayManager
import com.watranslate.app.translation.ScriptLanguageDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Ultra-clean, zero-flicker, zero-loop WhatsApp AccessibilityService:
 * - Auto-detects peer language from the last 5-10 messages using a 2-layer engine:
 *   Layer 1 (0 token on-device script check) + Layer 2 (1x tiny batch check per new contact).
 * - Tap 1x Bullet: translates outgoing text in WA input box (Long-press = Undo).
 * - Drag & Drop Bullet onto any WA message bubble: shows compact translation tooltip directly above it.
 * - NEVER clicks WhatsApp's Send button (100% anti-ban).
 */
class WhatsAppAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: FloatingOverlayManager

    private var currentSettings = UserSettings()
    private var currentChatTitle = ""
    private var activeSourceLang = "id"
    private var activePeerLang = "ar"
    private var lastOriginalDraft: String? = null
    private var detectedChatsThisSession = HashSet<String>()
    private var manualOverrideChats = HashSet<String>()
    private var isInWhatsApp = false
    private var uiCheckJob: Job? = null
    private var dropTranslateJob: Job? = null
    private var isTranslatingOutgoingNow = false
    private var lastDroppedBubbleText: String? = null
    private var lastDroppedBubbleBounds: Rect? = null

    private val app: WaTranslateApp
        get() = application as WaTranslateApp

    companion object {
        @Volatile
        private var activeInstance: WhatsAppAccessibilityService? = null

        fun disableServiceNow(): Boolean {
            val svc = activeInstance ?: return false
            return try {
                if (svc::overlayManager.isInitialized) {
                    svc.overlayManager.destroy()
                }
                svc.disableSelf()
                activeInstance = null
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        overlayManager = FloatingOverlayManager(
            context = this,
            onTranslateOutgoingClick = { handleTranslateOutgoing() },
            onUndoOutgoingClick = { handleUndoOutgoing() },
            onBulletDroppedAt = { rawX, rawY -> handleDropOnBubble(rawX, rawY) },
            onManualLanguageSelected = { src, tgt, isAuto -> handleManualLanguageChange(src, tgt, isAuto) },
            onRetranslateBubble = { targetLang -> handleRetranslateBubble(targetLang) }
        )

        serviceScope.launch {
            app.preferencesRepository.settingsFlow.collectLatest { settings ->
                val wasEnabled = currentSettings.isEnabled
                val wasOnlyTyping = currentSettings.showOnlyWhenTyping
                currentSettings = settings
                app.chatLanguageMemory.loadAll(settings.chatLanguageMap)
                if (currentChatTitle !in manualOverrideChats) {
                    activeSourceLang = settings.nativeLanguage
                    activePeerLang = app.chatLanguageMemory.getLanguage(
                        currentChatTitle,
                        settings.defaultTargetLanguage
                    )
                }
                overlayManager.updateState {
                    it.copy(
                        nativeLang = activeSourceLang,
                        activePeerLang = activePeerLang
                    )
                }
                if (!settings.isEnabled) {
                    lastOriginalDraft = null
                    overlayManager.hide()
                } else if (!wasEnabled || wasOnlyTyping != settings.showOnlyWhenTyping) {
                    if (isInWhatsApp || findWhatsAppRoot() != null) {
                        isInWhatsApp = true
                        scheduleLightweightCheck(delayMs = 50L)
                    }
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val isWaPackage = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"

        if (!isWaPackage) {
            if (isSystemOrKeyboardPackage(pkg)) return
            if (pkg == packageName) {
                val cls = event.className?.toString().orEmpty()
                if (cls.contains("MainActivity")) {
                    isInWhatsApp = false
                    overlayManager.hide()
                }
                return
            }
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                if (findWhatsAppRoot() == null) {
                    isInWhatsApp = false
                    overlayManager.hide()
                }
            }
            return
        }

        isInWhatsApp = true
        if (!currentSettings.isEnabled || !Settings.canDrawOverlays(this)) {
            overlayManager.hide()
            return
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                overlayManager.dismissTooltip()
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                scheduleLightweightCheck(delayMs = 80L)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                scheduleLightweightCheck(delayMs = 200L)
            }
        }
    }

    override fun onInterrupt() {
        uiCheckJob?.cancel()
        dropTranslateJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance === this) activeInstance = null
        uiCheckJob?.cancel()
        dropTranslateJob?.cancel()
        if (::overlayManager.isInitialized) {
            overlayManager.destroy()
        }
        serviceScope.cancel()
    }

    private fun isSystemOrKeyboardPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower == "com.android.systemui" ||
            lower.contains("inputmethod") ||
            lower.contains("keyboard") ||
            lower.contains("honeyboard") ||
            lower.contains("gboard") ||
            lower.contains("swiftkey")
    }

    private fun findWhatsAppRoot(): AccessibilityNodeInfo? {
        try {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (win in allWindows) {
                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val root = win.root ?: continue
                        val pkg = root.packageName?.toString()
                        if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") {
                            return root
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        val active = rootInActiveWindow
        val activePkg = active?.packageName?.toString()
        return if (activePkg == "com.whatsapp" || activePkg == "com.whatsapp.w4b") active else null
    }

    private fun scheduleLightweightCheck(delayMs: Long = 200L) {
        uiCheckJob?.cancel()
        uiCheckJob = serviceScope.launch {
            delay(delayMs)
            val root = findWhatsAppRoot() ?: return@launch
            val screenWidth = resources.displayMetrics.widthPixels
            val parsed = WhatsAppNodeParser.parseScreen(root, screenWidth)

            if (!parsed.isInChatRoom) {
                overlayManager.hide()
                return@launch
            }

            val chatChanged = parsed.chatTitle != currentChatTitle
            if (chatChanged) {
                currentChatTitle = parsed.chatTitle
                lastOriginalDraft = null
                dropTranslateJob?.cancel()
                overlayManager.dismissTooltip()
                activeSourceLang = currentSettings.nativeLanguage
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentChatTitle,
                    currentSettings.defaultTargetLanguage
                )
            }

            // Always run Layer 1 (0-token instant script detection over last 10 visible messages)
            // unless user manually overrode language for this chat. Fixes chats with images + Arabic outgoing!
            if (currentChatTitle.isNotBlank() &&
                currentChatTitle !in manualOverrideChats &&
                parsed.visibleMessages.isNotEmpty()
            ) {
                val instantScript = ScriptLanguageDetector.detectFromMessages(parsed.visibleMessages.takeLast(10))
                if (instantScript != null && !instantScript.equals(activeSourceLang, ignoreCase = true)) {
                    if (!instantScript.equals(activePeerLang, ignoreCase = true)) {
                        rememberPeerLang(currentChatTitle, instantScript)
                    }
                } else if (currentChatTitle !in detectedChatsThisSession) {
                    detectedChatsThisSession.add(currentChatTitle)
                    autoDetectChatLanguage(currentChatTitle, parsed.incomingMessages.takeLast(10))
                }
            }

            val isTyping = parsed.inputText.isNotBlank()
            if (!isTyping && lastOriginalDraft != null) {
                lastOriginalDraft = null
            }

            // Always show the capsule inside a WhatsApp chat room so Drag & Drop to any bubble works anytime
            overlayManager.show()

            overlayManager.updateState {
                it.copy(
                    isVisible = true,
                    isTyping = isTyping,
                    chatTitle = currentChatTitle,
                    nativeLang = activeSourceLang,
                    activePeerLang = activePeerLang,
                    canUndoOutgoing = lastOriginalDraft != null
                )
            }
        }
    }

    /**
     * Layer 1 (0 token script check) -> Layer 2 (1x tiny batch AI check if Latin & not yet memorized).
     */
    private fun autoDetectChatLanguage(chatTitle: String, lastIncoming: List<String>) {
        // Layer 1: instant 0-token script detection
        val scriptLang = ScriptLanguageDetector.detectFromMessages(lastIncoming)
        if (scriptLang != null && !scriptLang.equals(currentSettings.nativeLanguage, ignoreCase = true)) {
            rememberPeerLang(chatTitle, scriptLang)
            return
        }

        // If already memorized in persistent storage, skip AI call (0 token!)
        val memorized = currentSettings.chatLanguageMap[chatTitle.trim().lowercase()]
        if (!memorized.isNullOrBlank()) {
            activePeerLang = memorized
            return
        }

        // Layer 2: 1x tiny batch call (~80 tokens) over last 5-8 Latin messages
        if (currentSettings.geminiApiKey.isBlank()) return
        serviceScope.launch {
            val res = app.geminiEngine.detectLanguageBatch(
                messages = lastIncoming,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl
            )
            res.onSuccess { detected ->
                if (!detected.isNullOrBlank() &&
                    !detected.equals(currentSettings.nativeLanguage, ignoreCase = true)
                ) {
                    rememberPeerLang(chatTitle, detected)
                }
            }
        }
    }

    private fun rememberPeerLang(chatTitle: String, langCode: String) {
        activePeerLang = langCode
        if (app.chatLanguageMemory.rememberLanguage(chatTitle, langCode)) {
            serviceScope.launch {
                app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
            }
        }
        overlayManager.updateState { it.copy(activePeerLang = langCode) }
    }

    /**
     * Triggered when user drags and drops the floating capsule onto ANY WhatsApp message bubble.
     * Supports full 2-way & multi-language chats:
     * - Foreign bubble (AR, EN, JW, etc.) -> translates to native language (ID) & updates capsule badge.
     * - Native bubble (ID) -> translates to active peer language (e.g. ID -> AR / ID -> EN).
     */
    private fun handleDropOnBubble(rawX: Int, rawY: Int) {
        val root = findWhatsAppRoot() ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val hit = WhatsAppNodeParser.findMessageBubbleAt(root, rawX, rawY, screenWidth)
        if (hit == null) {
            // Only show a subtle hint if dropped near the center chat area (not when parking on screen edge)
            if (rawX in (screenWidth / 6)..(screenWidth * 5 / 6)) {
                overlayManager.showInlineTooltip("Lepas kapsul tepat di atas teks pesan WA", null)
            }
            return
        }

        lastDroppedBubbleText = hit.text
        lastDroppedBubbleBounds = Rect(hit.bounds)
        dropTranslateJob?.cancel()
        overlayManager.showInlineTooltip("Menerjemahkan...", hit.bounds)
        dropTranslateJob = serviceScope.launch {
            val nativeLang = currentSettings.nativeLanguage
            val result = app.translationCoordinator.translateIncomingAuto(
                text = hit.text,
                targetLang = nativeLang,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl,
                style = currentSettings.translationStyle
            )
            result.fold(
                onSuccess = { res ->
                    if (res.detectedLang.equals(nativeLang, ignoreCase = true)) {
                        // Bubble is already in user's native language -> translate 2nd way (native -> peer)
                        val peerTarget = activePeerLang.ifBlank { currentSettings.defaultTargetLanguage }
                        val reverse = app.translationCoordinator.translateOutgoing(
                            text = hit.text,
                            sourceLang = nativeLang,
                            targetLang = peerTarget,
                            apiKey = currentSettings.geminiApiKey,
                            model = currentSettings.geminiModel,
                            endpointUrl = currentSettings.aiEndpointUrl,
                            style = currentSettings.translationStyle
                        )
                        reverse.fold(
                            onSuccess = { revText -> overlayManager.showInlineTooltip(revText, hit.bounds, peerTarget) },
                            onFailure = { overlayManager.showInlineTooltip(res.translatedText, hit.bounds, nativeLang) }
                        )
                    } else {
                        // Foreign bubble -> remember its language so multilingual group chats adapt instantly!
                        if (currentChatTitle !in manualOverrideChats) {
                            rememberPeerLang(currentChatTitle, res.detectedLang)
                        }
                        overlayManager.showInlineTooltip(res.translatedText, hit.bounds, nativeLang)
                    }
                },
                onFailure = { err ->
                    overlayManager.showInlineTooltip(err.localizedMessage ?: "Gagal menerjemahkan", hit.bounds)
                }
            )
        }
    }

    private fun handleRetranslateBubble(targetLang: String) {
        val text = lastDroppedBubbleText ?: return
        val bounds = lastDroppedBubbleBounds
        dropTranslateJob?.cancel()
        overlayManager.showInlineTooltip("Menerjemahkan...", bounds, targetLang)
        dropTranslateJob = serviceScope.launch {
            val result = app.translationCoordinator.translateIncomingAuto(
                text = text,
                targetLang = targetLang,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl,
                style = currentSettings.translationStyle
            )
            result.fold(
                onSuccess = { res ->
                    overlayManager.showInlineTooltip(res.translatedText, bounds, targetLang)
                },
                onFailure = { err ->
                    overlayManager.showInlineTooltip(err.localizedMessage ?: "Gagal menerjemahkan", bounds, targetLang)
                }
            )
        }
    }

    private fun handleManualLanguageChange(sourceLang: String, targetLang: String, isAuto: Boolean) {
        if (isAuto) {
            manualOverrideChats.remove(currentChatTitle)
            detectedChatsThisSession.remove(currentChatTitle)
            activeSourceLang = currentSettings.nativeLanguage
            activePeerLang = app.chatLanguageMemory.getLanguage(
                currentChatTitle,
                currentSettings.defaultTargetLanguage
            )
            overlayManager.updateState {
                it.copy(
                    nativeLang = activeSourceLang,
                    activePeerLang = activePeerLang
                )
            }
            scheduleLightweightCheck(delayMs = 50L)
        } else {
            if (currentChatTitle.isNotBlank()) {
                manualOverrideChats.add(currentChatTitle)
            }
            activeSourceLang = sourceLang
            activePeerLang = targetLang
            if (currentChatTitle.isNotBlank() && !targetLang.equals(currentSettings.nativeLanguage, ignoreCase = true)) {
                rememberPeerLang(currentChatTitle, targetLang)
            }
            overlayManager.updateState {
                it.copy(
                    nativeLang = activeSourceLang,
                    activePeerLang = activePeerLang
                )
            }
        }
    }

    private fun handleTranslateOutgoing() {
        if (isTranslatingOutgoingNow) return
        val root = findWhatsAppRoot() ?: return
        val inputNode = WhatsAppNodeParser.findInputNode(root)
        val draft = WhatsAppNodeParser.extractCleanInputText(inputNode)

        if (draft.isEmpty()) {
            overlayManager.updateState { it.copy(isTyping = false) }
            return
        }

        val targetLang = activePeerLang.ifBlank { currentSettings.defaultTargetLanguage }
        val sourceLang = activeSourceLang.ifBlank { currentSettings.nativeLanguage }

        isTranslatingOutgoingNow = true
        serviceScope.launch {
            overlayManager.updateState { it.copy(isTranslatingOutgoing = true) }

            val result = app.translationCoordinator.translateOutgoing(
                text = draft,
                sourceLang = sourceLang,
                targetLang = targetLang,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl,
                style = currentSettings.translationStyle
            )

            isTranslatingOutgoingNow = false
            result.onSuccess { translated ->
                val freshInput = WhatsAppNodeParser.findInputNode(findWhatsAppRoot())
                if (freshInput != null && setNodeText(freshInput, translated)) {
                    lastOriginalDraft = draft
                    overlayManager.updateState {
                        it.copy(
                            isTranslatingOutgoing = false,
                            canUndoOutgoing = true
                        )
                    }
                } else {
                    overlayManager.updateState { it.copy(isTranslatingOutgoing = false) }
                    overlayManager.showInlineTooltip("Ketuk kotak ketik WA lalu coba lagi", null)
                }
            }.onFailure { err ->
                overlayManager.updateState { it.copy(isTranslatingOutgoing = false) }
                overlayManager.showInlineTooltip(err.localizedMessage ?: "Gagal menerjemahkan", null)
            }
        }
    }

    private fun handleUndoOutgoing() {
        val original = lastOriginalDraft ?: return
        val freshInput = WhatsAppNodeParser.findInputNode(findWhatsAppRoot())
        if (freshInput != null && setNodeText(freshInput, original)) {
            lastOriginalDraft = null
            overlayManager.updateState { it.copy(canUndoOutgoing = false) }
            overlayManager.showInlineTooltip("Teks asli dikembalikan", null)
        }
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
