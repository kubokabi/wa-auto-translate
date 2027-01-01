package com.watranslate.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.watranslate.app.WaTranslateApp
import com.watranslate.app.data.UserSettings
import com.watranslate.app.overlay.FloatingOverlayManager
import com.watranslate.app.overlay.SelectableMessageItem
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
 * Supports Universal AI APIs (Gemini, OpenAI, Groq, OpenRouter, DeepSeek, Claude),
 * Smart Reply suggestions, and local persistent Mini AI Chatbot.
 * NEVER clicks WhatsApp's Send button (100% anti-ban).
 */
class WhatsAppAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var overlayManager: FloatingOverlayManager

    private var currentSettings = UserSettings()
    private var currentChatTitle = ""
    private var activePeerLang = "ar"
    private var isDirectionSwapped = false
    private var lastOriginalDraft: String? = null
    private var lastSeenIncomingKey = ""
    private var isInWhatsApp = false
    private var uiCheckJob: Job? = null

    private val app: WaTranslateApp
        get() = application as WaTranslateApp

    companion object {
        @Volatile
        private var activeInstance: WhatsAppAccessibilityService? = null

        /**
         * Officially disables the AccessibilityService via Android API 24+ disableSelf()
         * so banking apps (BCA, Mandiri, BRImo, etc.) open normally without going to Settings.
         */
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
            onOpenPanelClick = { loadSelectableMessages() },
            onRefreshMessagesClick = { loadSelectableMessages() },
            onMessageSelected = { item -> translateSelectedMessage(item) },
            onRequestSmartReplies = { item -> handleRequestSmartReplies(item) },
            onInsertTextToWhatsApp = { text -> handleInsertTextToWhatsApp(text) },
            onCopyText = { text -> copyToClipboard(text) },
            onSendMiniChat = { prompt -> handleSendMiniChat(prompt) },
            onTranslateOutgoingClick = { handleTranslateOutgoing() },
            onSwapDirectionClick = { handleSwapDirection() },
            onUndoOutgoingClick = { handleUndoOutgoing() },
            onTargetLangSelected = { lang -> handleManualTargetLang(lang) }
        )

        serviceScope.launch {
            app.preferencesRepository.settingsFlow.collectLatest { settings ->
                val wasEnabled = currentSettings.isEnabled
                val wasOnlyTyping = currentSettings.showOnlyWhenTyping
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
                    lastSeenIncomingKey = ""
                    lastOriginalDraft = null
                    overlayManager.hide()
                } else if (!wasEnabled || wasOnlyTyping != settings.showOnlyWhenTyping) {
                    // Cleanly reset & re-evaluate immediately when toggled OFF -> ON
                    lastSeenIncomingKey = ""
                    if (isInWhatsApp || findWhatsAppRoot() != null) {
                        isInWhatsApp = true
                        scheduleLightweightCheck(delayMs = 50L)
                    }
                }
            }
        }

        serviceScope.launch {
            app.chatHistoryRepository.messagesFlow.collectLatest { history ->
                overlayManager.updateState { it.copy(chatMessages = history) }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val isWaPackage = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"

        if (!isWaPackage) {
            // Ignore keyboard (Samsung Honeyboard, Gboard, IME) & SystemUI so opening keyboard NEVER hides overlay
            if (isSystemOrKeyboardPackage(pkg)) return
            // Ignore our own overlay window events! Only hide if user actually opened ATrans MainActivity.
            if (pkg == packageName) {
                val cls = event.className?.toString().orEmpty()
                if (cls.contains("MainActivity") && !overlayManager.isChatModeActive()) {
                    isInWhatsApp = false
                    overlayManager.hide()
                }
                return
            }

            // Privacy-first: never read non-WhatsApp apps; immediately hide overlay on app switch
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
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

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                scheduleLightweightCheck(delayMs = 80L)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                scheduleLightweightCheck(delayMs = 220L)
            }
        }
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

    /**
     * Always locates the actual WhatsApp application window even while Samsung Keyboard
     * or our own Mini AI Chat overlay is open.
     */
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

    override fun onInterrupt() {
        uiCheckJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance === this) {
            activeInstance = null
        }
        uiCheckJob?.cancel()
        if (::overlayManager.isInitialized) {
            overlayManager.destroy()
        }
        serviceScope.cancel()
    }

    private fun scheduleLightweightCheck(delayMs: Long = 220L) {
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

            if (parsed.chatTitle != currentChatTitle) {
                currentChatTitle = parsed.chatTitle
                lastOriginalDraft = null
                lastSeenIncomingKey = ""
                activePeerLang = app.chatLanguageMemory.getLanguage(
                    currentChatTitle,
                    currentSettings.defaultTargetLanguage
                )
                overlayManager.updateState {
                    it.copy(
                        chatTitle = currentChatTitle,
                        activePeerLang = activePeerLang,
                        messages = emptyList(),
                        smartReplies = emptyList(),
                        canUndoOutgoing = false,
                        statusMessage = null
                    )
                }
            }

            val isTyping = parsed.inputText.isNotBlank()
            // Clear Undo automatically once the user sends the message (input box becomes empty)
            if (!isTyping && lastOriginalDraft != null) {
                lastOriginalDraft = null
            }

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

            // Auto-detect ONLY when a genuinely NEW message arrives (0% loop!)
            val latestAny = parsed.parsedMessages.lastOrNull()
            val messageKey = if (latestAny != null) "$currentChatTitle|${latestAny.isIncoming}|${latestAny.text}" else ""
            if (overlayManager.isPanelExpanded() &&
                !overlayManager.isChatModeActive() &&
                messageKey.isNotEmpty() &&
                messageKey != lastSeenIncomingKey
            ) {
                lastSeenIncomingKey = messageKey
                applyTwoWayMessages(parsed.parsedMessages)
            }
        }
    }

    private fun loadSelectableMessages() {
        val root = findWhatsAppRoot() ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val parsed = WhatsAppNodeParser.parseScreen(root, screenWidth)
        val latestAny = parsed.parsedMessages.lastOrNull()
        if (latestAny != null) {
            lastSeenIncomingKey = "$currentChatTitle|${latestAny.isIncoming}|${latestAny.text}"
        }
        applyTwoWayMessages(parsed.parsedMessages)
    }

    private fun applyTwoWayMessages(allNodes: List<ParsedMessageNode>) {
        val nativeLang = currentSettings.nativeLanguage
        val style = currentSettings.translationStyle
        val recent = allNodes.takeLast(5)

        val items = recent.map { node ->
            val cached = app.translationCoordinator.getCachedIncoming(nativeLang, node.text, style)
            SelectableMessageItem(
                id = "${node.isIncoming}_${node.text.hashCode()}",
                originalText = node.text,
                snippet = MessageFilter.cleanSnippet(node.text, 120),
                isIncoming = node.isIncoming,
                detectedLang = cached?.detectedLang,
                translatedText = cached?.translatedText,
                isTranslating = false
            )
        }

        // Auto-select & translate ONLY the latest incoming message from peer (0% loop!)
        val latestIncoming = items.lastOrNull { it.isIncoming } ?: items.lastOrNull()
        overlayManager.updateState {
            it.copy(
                messages = items,
                selectedMessageId = latestIncoming?.id,
                smartReplies = emptyList(),
                statusMessage = null
            )
        }

        if (latestIncoming != null && latestIncoming.translatedText.isNullOrBlank()) {
            translateSelectedMessage(latestIncoming)
        }
    }

    private fun translateSelectedMessage(item: SelectableMessageItem) {
        serviceScope.launch {
            overlayManager.updateState { state ->
                state.copy(
                    selectedMessageId = item.id,
                    statusMessage = null,
                    smartReplies = emptyList(),
                    messages = state.messages.map {
                        if (it.id == item.id) it.copy(isTranslating = true) else it
                    }
                )
            }

            val nativeLang = currentSettings.nativeLanguage
            val result = app.translationCoordinator.translateIncomingAuto(
                text = item.originalText,
                targetLang = nativeLang,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl,
                style = currentSettings.translationStyle
            )

            result.fold(
                onSuccess = { res ->
                    if (!res.detectedLang.equals(nativeLang, ignoreCase = true)) {
                        if (app.chatLanguageMemory.rememberLanguage(currentChatTitle, res.detectedLang)) {
                            activePeerLang = res.detectedLang
                            app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
                        }
                    }
                    overlayManager.updateState { state ->
                        state.copy(
                            activePeerLang = activePeerLang,
                            statusMessage = null,
                            messages = state.messages.map {
                                if (it.id == item.id) {
                                    it.copy(
                                        detectedLang = res.detectedLang,
                                        translatedText = res.translatedText,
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

    private fun handleRequestSmartReplies(item: SelectableMessageItem) {
        serviceScope.launch {
            overlayManager.updateState {
                it.copy(isLoadingSmartReplies = true, smartReplies = emptyList(), statusMessage = null)
            }
            val peerLang = item.detectedLang
                ?.takeUnless { it.equals(currentSettings.nativeLanguage, ignoreCase = true) }
                ?: activePeerLang

            val result = app.geminiEngine.generateSmartReplies(
                incomingMessage = item.originalText,
                peerLang = peerLang,
                nativeLang = currentSettings.nativeLanguage,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl
            )

            result.fold(
                onSuccess = { options ->
                    overlayManager.updateState {
                        it.copy(
                            isLoadingSmartReplies = false,
                            smartReplies = options,
                            statusMessage = if (options.isEmpty()) "Tidak ada saran balasan" else null
                        )
                    }
                },
                onFailure = { err ->
                    overlayManager.updateState {
                        it.copy(
                            isLoadingSmartReplies = false,
                            statusMessage = err.localizedMessage ?: "Gagal membuat saran"
                        )
                    }
                }
            )
        }
    }

    private fun handleSendMiniChat(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        serviceScope.launch {
            overlayManager.updateState { it.copy(isSendingChat = true, statusMessage = null) }
            app.chatHistoryRepository.addMessage(isUser = true, text = clean)
            val history = app.chatHistoryRepository.messagesFlow.value
            val result = app.geminiEngine.sendChat(
                history = history,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl
            )
            result.fold(
                onSuccess = { reply ->
                    app.chatHistoryRepository.addMessage(isUser = false, text = reply)
                    overlayManager.updateState { it.copy(isSendingChat = false, statusMessage = null) }
                },
                onFailure = { err ->
                    overlayManager.updateState {
                        it.copy(
                            isSendingChat = false,
                            statusMessage = err.localizedMessage ?: "Gagal menghubungi AI"
                        )
                    }
                }
            )
        }
    }

    private fun handleInsertTextToWhatsApp(text: String) {
        val root = findWhatsAppRoot()
        val inputNode = WhatsAppNodeParser.findInputNode(root)
        if (inputNode != null) {
            val prev = inputNode.text?.toString()?.trim().orEmpty()
            if (setNodeText(inputNode, text)) {
                if (prev.isNotEmpty()) lastOriginalDraft = prev
                overlayManager.updateState {
                    it.copy(
                        canUndoOutgoing = lastOriginalDraft != null,
                        statusMessage = "Dimasukkan ke kotak ketik WA"
                    )
                }
                return
            }
        }
        copyToClipboard(text)
        overlayManager.updateState { it.copy(statusMessage = "Disalin ke clipboard") }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ATrans", text))
        overlayManager.updateState { it.copy(statusMessage = "Disalin") }
    }

    private fun handleTranslateOutgoing() {
        val root = findWhatsAppRoot() ?: return
        val inputNode = WhatsAppNodeParser.findInputNode(root)
        val draft = inputNode?.text?.toString()?.trim().orEmpty()

        if (draft.isEmpty()) {
            overlayManager.updateState { it.copy(statusMessage = "Ketik pesan di WA terlebih dahulu") }
            return
        }

        val peer = activePeerLang.ifBlank { currentSettings.defaultTargetLanguage }
        val native = currentSettings.nativeLanguage
        val sourceLang = if (isDirectionSwapped) peer else native
        val targetLang = if (isDirectionSwapped) native else peer

        serviceScope.launch {
            overlayManager.updateState {
                it.copy(isTranslatingOutgoing = true, statusMessage = null)
            }

            val result = app.translationCoordinator.translateOutgoing(
                text = draft,
                sourceLang = sourceLang,
                targetLang = targetLang,
                apiKey = currentSettings.geminiApiKey,
                model = currentSettings.geminiModel,
                endpointUrl = currentSettings.aiEndpointUrl,
                style = currentSettings.translationStyle
            )

            result.onSuccess { translated ->
                val freshInput = WhatsAppNodeParser.findInputNode(findWhatsAppRoot())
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
        val freshInput = WhatsAppNodeParser.findInputNode(findWhatsAppRoot())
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

    private fun handleSwapDirection() {
        isDirectionSwapped = !isDirectionSwapped
        overlayManager.updateState {
            it.copy(
                isDirectionSwapped = isDirectionSwapped,
                statusMessage = null
            )
        }
    }

    private fun handleManualTargetLang(langCode: String) {
        activePeerLang = langCode
        isDirectionSwapped = false
        if (currentChatTitle.isNotBlank()) {
            app.chatLanguageMemory.rememberLanguage(currentChatTitle, langCode)
            serviceScope.launch {
                app.preferencesRepository.saveChatLanguageMap(app.chatLanguageMemory.snapshot())
            }
        }
        overlayManager.updateState {
            it.copy(
                activePeerLang = langCode,
                isDirectionSwapped = false,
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
