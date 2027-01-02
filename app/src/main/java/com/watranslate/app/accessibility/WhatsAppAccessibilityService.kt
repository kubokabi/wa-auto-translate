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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class WhatsAppAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: FloatingOverlayManager

    private var currentSettings = UserSettings()
    private var currentContextKey = ""
    private var activeSourceLang = "id"
    private var activePeerLang = "ar"
    private var lastOriginalDraft: String? = null
    private var detectedContextsThisSession = HashSet<String>()
    private var manualOverrideContexts = HashSet<String>()
    private var isInOwnApp = false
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

        private val _serviceAliveFlow = MutableStateFlow(false)
        val serviceAliveFlow: StateFlow<Boolean> = _serviceAliveFlow

        fun isServiceAlive(): Boolean = activeInstance != null

        fun disableServiceNow(): Boolean {
            val svc = activeInstance ?: return false
            return try {
                if (svc::overlayManager.isInitialized) {
                    svc.overlayManager.destroy()
                }
                svc.disableSelf()
                activeInstance = null
                _serviceAliveFlow.value = false
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        _serviceAliveFlow.value = true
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
                currentSettings = settings
                app.chatLanguageMemory.loadAll(settings.chatLanguageMap)
                if (currentContextKey !in manualOverrideContexts) {
                    activeSourceLang = settings.nativeLanguage
                    activePeerLang = app.chatLanguageMemory.getLanguage(
                        currentContextKey,
                        settings.defaultTargetLanguage
                    )
                }
                overlayManager.updateState {
                    it.copy(
                        nativeLang = activeSourceLang,
                        activePeerLang = activePeerLang
                    )
                }
                if (!settings.isEnabled || !Settings.canDrawOverlays(this@WhatsAppAccessibilityService)) {
                    lastOriginalDraft = null
                    overlayManager.hide()
                } else if (!isInOwnApp) {
                    scheduleLightweightCheck(delayMs = 50L)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (isSystemOrKeyboardPackage(pkg)) return

        if (pkg == packageName) {
            val cls = event.className?.toString().orEmpty()
            if (cls.contains("MainActivity")) {
                isInOwnApp = true
                overlayManager.hide()
            }
            return
        }

        if (isInOwnApp && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (rootInActiveWindow?.packageName?.toString() == packageName) return
        }

        isInOwnApp = false
        if (!currentSettings.isEnabled || !Settings.canDrawOverlays(this)) {
            overlayManager.hide()
            return
        }

        if (!isPackageAllowed(pkg)) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && findActiveAppRoot() == null) {
                overlayManager.hide()
            }
            return
        }

        if (!overlayManager.isShowing()) {
            overlayManager.show()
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
                scheduleLightweightCheck(delayMs = 180L)
            }
        }
    }

    override fun onInterrupt() {
        uiCheckJob?.cancel()
        dropTranslateJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance === this) {
            activeInstance = null
            _serviceAliveFlow.value = false
        }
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

    private fun isPackageAllowed(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == packageName) return false
        return currentSettings.allowAllApps || pkg in currentSettings.allowedAppPackages
    }

    private fun findActiveAppRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        val activePkg = active?.packageName?.toString().orEmpty()
        if (active != null && isPackageAllowed(activePkg) && !isSystemOrKeyboardPackage(activePkg)) {
            return active
        }
        try {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (win in allWindows) {
                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val root = win.root ?: continue
                        val pkg = root.packageName?.toString().orEmpty()
                        if (isPackageAllowed(pkg) && !isSystemOrKeyboardPackage(pkg)) {
                            return root
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun scheduleLightweightCheck(delayMs: Long = 180L) {
        uiCheckJob?.cancel()
        uiCheckJob = serviceScope.launch {
            delay(delayMs)
            if (!currentSettings.isEnabled || !Settings.canDrawOverlays(this@WhatsAppAccessibilityService) || isInOwnApp) {
                overlayManager.hide()
                return@launch
            }

            val root = findActiveAppRoot()
            if (root == null) {
                if (!currentSettings.allowAllApps) {
                    overlayManager.hide()
                }
                return@launch
            }

            overlayManager.show()
            val screenWidth = resources.displayMetrics.widthPixels
            val parsed = WhatsAppNodeParser.parseScreen(root, screenWidth)

            val contextChanged = parsed.contextKey != currentContextKey
            if (contextChanged) {
                currentContextKey = parsed.contextKey
                lastOriginalDraft = null
                dropTranslateJob?.cancel()
                overlayManager.dismissTooltip()
                activeSourceLang = currentSettings.nativeLanguage
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentContextKey,
                    currentSettings.defaultTargetLanguage
                )
            }

            if (currentContextKey.isNotBlank() &&
                currentContextKey !in manualOverrideContexts &&
                parsed.visibleMessages.isNotEmpty()
            ) {
                val instantScript = ScriptLanguageDetector.detectFromMessages(parsed.visibleMessages.takeLast(10))
                if (instantScript != null && !instantScript.equals(activeSourceLang, ignoreCase = true)) {
                    if (!instantScript.equals(activePeerLang, ignoreCase = true)) {
                        rememberPeerLang(currentContextKey, instantScript)
                    }
                } else if (currentContextKey !in detectedContextsThisSession) {
                    detectedContextsThisSession.add(currentContextKey)
                    autoDetectContextLanguage(currentContextKey, parsed.incomingMessages.takeLast(10))
                }
            }

            val isTyping = parsed.inputText.isNotBlank()
            if (!isTyping && lastOriginalDraft != null) {
                lastOriginalDraft = null
            }

            overlayManager.updateState {
                it.copy(
                    isVisible = true,
                    isTyping = isTyping,
                    chatTitle = currentContextKey,
                    nativeLang = activeSourceLang,
                    activePeerLang = activePeerLang,
                    canUndoOutgoing = lastOriginalDraft != null
                )
            }
        }
    }

    private fun autoDetectContextLanguage(contextKey: String, lastMessages: List<String>) {
        val scriptLang = ScriptLanguageDetector.detectFromMessages(lastMessages)
        if (scriptLang != null && !scriptLang.equals(currentSettings.nativeLanguage, ignoreCase = true)) {
            rememberPeerLang(contextKey, scriptLang)
            return
        }

        val memorized = currentSettings.chatLanguageMap[contextKey.trim().lowercase()]
        if (!memorized.isNullOrBlank()) {
            activePeerLang = memorized
            return
        }

        if (currentSettings.geminiApiKey.isBlank()) return
        serviceScope.launch {
            val res = app.geminiEngine.detectLanguageBatch(
                messages = lastMessages,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl
            )
            res.onSuccess { detected ->
                if (!detected.isNullOrBlank() &&
                    !detected.equals(currentSettings.nativeLanguage, ignoreCase = true)
                ) {
                    rememberPeerLang(contextKey, detected)
                }
            }
        }
    }

    private fun rememberPeerLang(contextKey: String, langCode: String) {
        activePeerLang = langCode
        if (app.chatLanguageMemory.rememberLanguage(contextKey, langCode)) {
            serviceScope.launch {
                app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
            }
        }
        overlayManager.updateState { it.copy(activePeerLang = langCode) }
    }

    private fun handleDropOnBubble(rawX: Int, rawY: Int) {
        val root = findActiveAppRoot() ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val hit = WhatsAppNodeParser.findMessageBubbleAt(root, rawX, rawY, screenWidth)
        if (hit == null) {
            if (rawX in (screenWidth / 6)..(screenWidth * 5 / 6)) {
                overlayManager.showInlineTooltip("Lepas kapsul tepat di atas teks", null)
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
                        if (currentContextKey !in manualOverrideContexts) {
                            rememberPeerLang(currentContextKey, res.detectedLang)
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
            manualOverrideContexts.remove(currentContextKey)
            detectedContextsThisSession.remove(currentContextKey)
            activeSourceLang = currentSettings.nativeLanguage
            activePeerLang = app.chatLanguageMemory.getLanguage(
                currentContextKey,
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
            if (currentContextKey.isNotBlank()) {
                manualOverrideContexts.add(currentContextKey)
            }
            activeSourceLang = sourceLang
            activePeerLang = targetLang
            if (currentContextKey.isNotBlank() && !targetLang.equals(currentSettings.nativeLanguage, ignoreCase = true)) {
                rememberPeerLang(currentContextKey, targetLang)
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
        val root = findActiveAppRoot() ?: return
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
                val freshInput = WhatsAppNodeParser.findInputNode(findActiveAppRoot())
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
                    overlayManager.showInlineTooltip("Ketuk kotak ketik lalu coba lagi", null)
                }
            }.onFailure { err ->
                overlayManager.updateState { it.copy(isTranslatingOutgoing = false) }
                overlayManager.showInlineTooltip(err.localizedMessage ?: "Gagal menerjemahkan", null)
            }
        }
    }

    private fun handleUndoOutgoing() {
        val original = lastOriginalDraft ?: return
        val freshInput = WhatsAppNodeParser.findInputNode(findActiveAppRoot())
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
