package com.watranslate.app.overlay

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.watranslate.app.R
import com.watranslate.app.translation.SupportedLanguages
import kotlin.math.abs

/**
 * Clean dark WhatsApp-native floating overlay using 100% Material Vector Icons:
 * - Collapsed: sleek floating icon pill + auto typing translate pill.
 * - Expanded Mode 1 (Translate): tap specific incoming message -> translate + 1-tap Smart Reply AI.
 * - Expanded Mode 2 (Mini AI Chat): synced with local storage, focusable EditText, Copy & Insert-to-WA.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onOpenPanelClick: () -> Unit,
    private val onRefreshMessagesClick: () -> Unit,
    private val onMessageSelected: (SelectableMessageItem) -> Unit,
    private val onRequestSmartReplies: (SelectableMessageItem) -> Unit,
    private val onInsertTextToWhatsApp: (String) -> Unit,
    private val onCopyText: (String) -> Unit,
    private val onSendMiniChat: (String) -> Unit,
    private val onTranslateOutgoingClick: () -> Unit,
    private val onSwapDirectionClick: () -> Unit,
    private val onUndoOutgoingClick: () -> Unit,
    private val onTargetLangSelected: (String) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var isExpanded = false
    private var isChatMode = false
    private var showLangPicker = false
    private var currentState = OverlayUiState()

    // Collapsed single smart bullet views
    private lateinit var smartBullet: ImageView
    private var pulseAnimator: AnimatorSet? = null
    private var isPulsing = false
    private var lastBulletMode = -1 // 0=idle, 1=typing, 2=translating

    // Expanded card views
    private lateinit var expandedCard: LinearLayout
    private lateinit var langSelectorPill: LinearLayout
    private lateinit var chatHeaderTitle: TextView
    private lateinit var headerPeerCode: TextView
    private lateinit var headerNativeCode: TextView
    private lateinit var modeSwitchBtn: ImageView
    private lateinit var refreshBtn: ImageView
    private lateinit var langPickerScroll: HorizontalScrollView
    private lateinit var statusView: TextView

    // Translate mode views
    private lateinit var translateBody: LinearLayout
    private lateinit var messagesContainer: LinearLayout
    private lateinit var smartRepliesContainer: LinearLayout
    private lateinit var outgoingBtn: LinearLayout
    private lateinit var outgoingFrom: TextView
    private lateinit var outgoingTo: TextView
    private lateinit var outgoingUndoBtn: ImageView

    // Mini AI Chat mode views
    private lateinit var chatBody: LinearLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatMessagesContainer: LinearLayout
    private lateinit var chatInputEdit: EditText
    private lateinit var chatSendBtn: ImageView

    fun isPanelExpanded(): Boolean = isExpanded

    fun isChatModeActive(): Boolean = isExpanded && isChatMode

    fun show() {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (isAttached) {
                rootView?.visibility = View.VISIBLE
                return@post
            }
            createOverlayView()
            try {
                windowManager.addView(rootView, layoutParams)
                isAttached = true
                renderState()
            } catch (_: Exception) {
                isAttached = false
            }
        }
    }

    fun hide() {
        mainHandler.post {
            isExpanded = false
            isChatMode = false
            showLangPicker = false
            stopBulletPulse()
            updateFocusableFlag(focusable = false)
            rootView?.visibility = View.GONE
        }
    }

    fun destroy() {
        mainHandler.post {
            stopBulletPulse()
            if (isAttached && rootView != null) {
                try {
                    windowManager.removeView(rootView)
                } catch (_: Exception) {
                }
            }
            isAttached = false
            rootView = null
        }
    }

    fun updateState(reducer: (OverlayUiState) -> OverlayUiState) {
        mainHandler.post {
            currentState = reducer(currentState)
            if (isAttached) {
                renderState()
            }
        }
    }

    private fun updateFocusableFlag(focusable: Boolean) {
        val params = layoutParams ?: return
        val desiredFlags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        if (params.flags != desiredFlags) {
            params.flags = desiredFlags
            if (isAttached && rootView != null) {
                try {
                    windowManager.updateViewLayout(rootView, params)
                } catch (_: Exception) {
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlayView() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(112)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        layoutParams = params

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // ================= 1. SINGLE SMART FLOATING BULLET =================
        smartBullet = ImageView(context).apply {
            setImageResource(R.drawable.ic_translate)
            setColorFilter(Color.parseColor("#00A884"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = circleBg(Color.parseColor("#111B21"), Color.parseColor("#00A884"), dp(2))
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            attachSmartBulletTouch(
                view = this,
                params = params,
                onTap = {
                    if (currentState.isTyping && !currentState.isTranslatingOutgoing) {
                        // Active green pulse mode: 1 tap translates outgoing draft directly!
                        onTranslateOutgoingClick()
                    } else {
                        isExpanded = true
                        isChatMode = false
                        stopBulletPulse()
                        updateFocusableFlag(false)
                        onOpenPanelClick()
                        renderState()
                    }
                },
                onLongPress = {
                    // Long-press always opens the full card even while typing
                    isExpanded = true
                    isChatMode = false
                    stopBulletPulse()
                    updateFocusableFlag(false)
                    onOpenPanelClick()
                    renderState()
                }
            )
        }

        // ================= 2. EXPANDED CLEAN CARD =================
        expandedCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#111B21"), dp(16).toFloat(), Color.parseColor("#2A3942"), dp(1))
            elevation = dp(10).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(308), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // Header (draggable)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            background = topRoundedBg(Color.parseColor("#1F2C34"), dp(16).toFloat())
            attachDragOnly(this, params)
        }

        langSelectorPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(8), dp(5))
            background = roundedBg(Color.parseColor("#2A3942"), dp(12).toFloat())
            setOnClickListener {
                showLangPicker = !showLangPicker
                renderState()
            }
        }
        langSelectorPill.addView(vectorIcon(R.drawable.ic_translate, 15, Color.parseColor("#00A884")))
        headerPeerCode = compactLabel(Color.parseColor("#E9EDEF"), marginStartDp = 6)
        langSelectorPill.addView(headerPeerCode)
        langSelectorPill.addView(vectorIcon(R.drawable.ic_swap_horiz, 14, Color.parseColor("#8696A0"), marginH = 4))
        headerNativeCode = compactLabel(Color.parseColor("#E9EDEF"))
        langSelectorPill.addView(headerNativeCode)
        langSelectorPill.addView(vectorIcon(R.drawable.ic_expand_more, 16, Color.parseColor("#8696A0"), marginH = 2))

        chatHeaderTitle = TextView(context).apply {
            text = "AI Chat"
            setTextColor(Color.parseColor("#E9EDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
            visibility = View.GONE
        }

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        modeSwitchBtn = headerIcon(R.drawable.ic_chat, Color.parseColor("#00A884")) {
            isChatMode = !isChatMode
            showLangPicker = false
            updateFocusableFlag(focusable = isChatMode)
            renderState()
        }
        refreshBtn = headerIcon(R.drawable.ic_refresh) { onRefreshMessagesClick() }
        val closeBtn = headerIcon(R.drawable.ic_close) {
            isExpanded = false
            isChatMode = false
            showLangPicker = false
            updateFocusableFlag(false)
            renderState()
        }

        header.addView(langSelectorPill)
        header.addView(chatHeaderTitle)
        header.addView(spacer)
        header.addView(modeSwitchBtn)
        header.addView(refreshBtn)
        header.addView(closeBtn)

        // Language chips
        langPickerScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0B141A"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val chipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        SupportedLanguages.all.forEach { lang ->
            val chip = TextView(context).apply {
                text = lang.nameId
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#E9EDEF"))
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundedBg(
                    Color.parseColor(if (lang.isRegional) "#15322C" else "#1F2C34"),
                    dp(12).toFloat(),
                    Color.parseColor(if (lang.isRegional) "#00A884" else "#2A3942"),
                    dp(1)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    showLangPicker = false
                    onTargetLangSelected(lang.code)
                    renderState()
                }
            }
            chipsRow.addView(chip)
        }
        langPickerScroll.addView(chipsRow)

        statusView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#00A884"))
            setBackgroundColor(Color.parseColor("#0B141A"))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            visibility = View.GONE
        }

        // -------- TRANSLATE MODE BODY --------
        translateBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val msgScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(210)
            )
        }
        val msgWrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        messagesContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        smartRepliesContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        msgWrapper.addView(messagesContainer)
        msgWrapper.addView(smartRepliesContainer)
        msgScroll.addView(msgWrapper)

        val actionBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(10))
        }
        val swapDirectionBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_swap_horiz)
            setColorFilter(Color.parseColor("#00A884"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundedBg(Color.parseColor("#1F2C34"), dp(10).toFloat(), Color.parseColor("#2A3942"), dp(1))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(8) }
            setOnClickListener { onSwapDirectionClick() }
        }

        outgoingBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBg(Color.parseColor("#00A884"), dp(10).toFloat())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onTranslateOutgoingClick() }
        }
        outgoingBtn.addView(vectorIcon(R.drawable.ic_translate, 16, Color.WHITE))
        outgoingFrom = compactLabel(Color.WHITE, marginStartDp = 8)
        outgoingBtn.addView(outgoingFrom)
        outgoingBtn.addView(vectorIcon(R.drawable.ic_arrow_forward, 14, Color.WHITE, marginH = 6))
        outgoingTo = compactLabel(Color.WHITE)
        outgoingBtn.addView(outgoingTo)

        outgoingUndoBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_undo)
            setColorFilter(Color.parseColor("#E9EDEF"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundedBg(Color.parseColor("#1F2C34"), dp(10).toFloat(), Color.parseColor("#2A3942"), dp(1))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) }
            setOnClickListener { onUndoOutgoingClick() }
        }
        actionBar.addView(swapDirectionBtn)
        actionBar.addView(outgoingBtn)
        actionBar.addView(outgoingUndoBtn)

        translateBody.addView(msgScroll)
        translateBody.addView(actionBar)

        // -------- MINI AI CHAT MODE BODY --------
        chatBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        chatScrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(210)
            )
        }
        chatMessagesContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        chatScrollView.addView(chatMessagesContainer)

        val chatInputBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
        }
        chatInputEdit = EditText(context).apply {
            hint = "Tanya AI..."
            setHintTextColor(Color.parseColor("#8696A0"))
            setTextColor(Color.parseColor("#E9EDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg(Color.parseColor("#1F2C34"), dp(12).toFloat(), Color.parseColor("#2A3942"), dp(1))
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        chatSendBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_send)
            setColorFilter(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundedBg(Color.parseColor("#00A884"), dp(12).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) }
            setOnClickListener {
                val q = chatInputEdit.text?.toString()?.trim().orEmpty()
                if (q.isNotEmpty() && !currentState.isSendingChat) {
                    chatInputEdit.setText("")
                    onSendMiniChat(q)
                }
            }
        }
        chatInputBar.addView(chatInputEdit)
        chatInputBar.addView(chatSendBtn)

        chatBody.addView(chatScrollView)
        chatBody.addView(chatInputBar)

        expandedCard.addView(header)
        expandedCard.addView(langPickerScroll)
        expandedCard.addView(statusView)
        expandedCard.addView(translateBody)
        expandedCard.addView(chatBody)

        root.addView(smartBullet)
        root.addView(expandedCard)
        rootView = root
    }

    private fun renderState() {
        val state = currentState
        val nativeCode = SupportedLanguages.badge(state.nativeLang)
        val peerCode = SupportedLanguages.badge(state.activePeerLang)
        val outFromCode = SupportedLanguages.badge(state.outgoingSourceLang)
        val outToCode = SupportedLanguages.badge(state.outgoingTargetLang)

        smartBullet.visibility = if (isExpanded) View.GONE else View.VISIBLE
        expandedCard.visibility = if (isExpanded) View.VISIBLE else View.GONE

        // Update 1-bullet active visual state & pulse trigger ONLY when mode actually changes (0% flicker!)
        if (!isExpanded) {
            val mode = when {
                state.isTranslatingOutgoing -> 2
                state.isTyping -> 1
                else -> 0
            }
            if (mode != lastBulletMode) {
                lastBulletMode = mode
                when (mode) {
                    2 -> {
                        smartBullet.background = circleBg(Color.parseColor("#F59E0B"), Color.WHITE, dp(2))
                        smartBullet.setColorFilter(Color.WHITE)
                        startBulletPulse()
                    }
                    1 -> {
                        smartBullet.background = circleBg(Color.parseColor("#00A884"), Color.WHITE, dp(2))
                        smartBullet.setColorFilter(Color.WHITE)
                        startBulletPulse()
                    }
                    else -> {
                        smartBullet.background = circleBg(Color.parseColor("#111B21"), Color.parseColor("#00A884"), dp(2))
                        smartBullet.setColorFilter(Color.parseColor("#00A884"))
                        stopBulletPulse()
                    }
                }
            }
        } else {
            lastBulletMode = -1
            stopBulletPulse()
        }

        // Header switch between Translate and AI Chat
        langSelectorPill.visibility = if (!isChatMode) View.VISIBLE else View.GONE
        chatHeaderTitle.visibility = if (isChatMode) View.VISIBLE else View.GONE
        refreshBtn.visibility = if (!isChatMode) View.VISIBLE else View.GONE
        modeSwitchBtn.setImageResource(if (isChatMode) R.drawable.ic_translate else R.drawable.ic_chat)

        translateBody.visibility = if (!isChatMode) View.VISIBLE else View.GONE
        chatBody.visibility = if (isChatMode) View.VISIBLE else View.GONE

        headerPeerCode.text = "AUTO ($peerCode)"
        headerNativeCode.text = nativeCode
        langPickerScroll.visibility = if (showLangPicker && isExpanded && !isChatMode) View.VISIBLE else View.GONE

        if (!state.statusMessage.isNullOrBlank()) {
            statusView.text = state.statusMessage
            statusView.visibility = View.VISIBLE
        } else {
            statusView.visibility = View.GONE
        }

        outgoingFrom.text = if (state.isTranslatingOutgoing) "..." else outFromCode
        outgoingTo.text = outToCode
        outgoingBtn.isEnabled = !state.isTranslatingOutgoing
        outgoingUndoBtn.visibility = if (state.canUndoOutgoing) View.VISIBLE else View.GONE

        if (!isChatMode) {
            renderTranslateMessages(state)
            renderSmartReplies(state)
        } else {
            renderMiniChat(state)
        }
    }

    private fun renderTranslateMessages(state: OverlayUiState) {
        messagesContainer.removeAllViews()
        if (state.messages.isEmpty()) {
            val emptyView = TextView(context).apply {
                text = "Ketuk muat ulang untuk melihat pesan"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#8696A0"))
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(12))
            }
            messagesContainer.addView(emptyView)
            return
        }

        state.messages.forEachIndexed { idx, item ->
            val isTranslated = !item.translatedText.isNullOrBlank()
            val bgHex = when {
                !item.isIncoming && isTranslated -> "#005C4B"
                !item.isIncoming -> "#073E34"
                isTranslated -> "#1F2C34"
                else -> "#17232A"
            }
            val borderHex = if (isTranslated) "#00A884" else "#2A3942"
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundedBg(
                    fillColor = Color.parseColor(bgHex),
                    radiusPx = dp(10).toFloat(),
                    strokeColor = Color.parseColor(borderHex),
                    strokeWidthPx = dp(1)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(6)
                    if (item.isIncoming) marginEnd = dp(18) else marginStart = dp(18)
                }
                setOnClickListener {
                    if (!item.isTranslating) onMessageSelected(item)
                }
            }

            val origView = TextView(context).apply {
                text = item.snippet
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor(if (isTranslated) "#8696A0" else "#E9EDEF"))
                maxLines = 2
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }
            row.addView(origView)

            when {
                item.isTranslating -> {
                    val loadingView = TextView(context).apply {
                        text = "Menerjemahkan..."
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        setTextColor(Color.parseColor("#00A884"))
                        setPadding(0, dp(4), 0, 0)
                    }
                    row.addView(loadingView)
                }
                isTranslated -> {
                    val transView = TextView(context).apply {
                        text = item.translatedText
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(Color.parseColor("#E9EDEF"))
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(4), 0, 0)
                    }
                    row.addView(transView)

                    // Show Smart Reply button ONLY on the active incoming message from peer
                    if (item.isIncoming && item.id == state.selectedMessageId) {
                        val smartBtn = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(8), dp(4), dp(10), dp(4))
                            background = roundedBg(Color.parseColor("#111B21"), dp(10).toFloat(), Color.parseColor("#00A884"), dp(1))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(6) }
                            setOnClickListener { onRequestSmartReplies(item) }
                        }
                        smartBtn.addView(vectorIcon(R.drawable.ic_auto_awesome, 13, Color.parseColor("#00A884")))
                        smartBtn.addView(TextView(context).apply {
                            text = "Saran Balas"
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                            setTextColor(Color.parseColor("#00A884"))
                            setTypeface(null, Typeface.BOLD)
                            setPadding(dp(5), 0, 0, 0)
                        })
                        row.addView(smartBtn)
                    }
                }
            }

            messagesContainer.addView(row)
        }
    }

    private fun renderSmartReplies(state: OverlayUiState) {
        smartRepliesContainer.removeAllViews()
        if (state.isLoadingSmartReplies) {
            smartRepliesContainer.addView(TextView(context).apply {
                text = "Menyiapkan saran balasan..."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#00A884"))
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
            return
        }
        if (state.smartReplies.isEmpty()) return

        state.smartReplies.forEachIndexed { idx, opt ->
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(Color.parseColor("#0D2F27"), dp(10).toFloat(), Color.parseColor("#00A884"), dp(1))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) topMargin = dp(5) }
                setOnClickListener { onInsertTextToWhatsApp(opt.replyText) }
            }
            chip.addView(TextView(context).apply {
                text = opt.replyText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(Color.parseColor("#E9EDEF"))
                setTypeface(null, Typeface.BOLD)
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            if (opt.meaningText.isNotBlank()) {
                chip.addView(TextView(context).apply {
                    text = opt.meaningText
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(Color.parseColor("#A7F3D0"))
                    setPadding(0, dp(2), 0, 0)
                })
            }
            smartRepliesContainer.addView(chip)
        }
    }

    private fun renderMiniChat(state: OverlayUiState) {
        chatMessagesContainer.removeAllViews()
        chatSendBtn.alpha = if (state.isSendingChat) 0.5f else 1f

        val recent = state.chatMessages.takeLast(12)
        if (recent.isEmpty()) {
            chatMessagesContainer.addView(TextView(context).apply {
                text = "Mulai chat dengan AI (tersimpan lokal)"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#8696A0"))
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(20), dp(8), dp(20))
            })
            return
        }

        recent.forEachIndexed { idx, msg ->
            val bubble = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = roundedBg(
                    fillColor = Color.parseColor(if (msg.isUser) "#005C4B" else "#1F2C34"),
                    radiusPx = dp(10).toFloat()
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(6)
                    if (msg.isUser) marginStart = dp(28) else marginEnd = dp(16)
                }
            }
            bubble.addView(TextView(context).apply {
                text = msg.text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(Color.parseColor("#E9EDEF"))
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            if (!msg.isUser) {
                val actions = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, dp(4), 0, 0)
                }
                actions.addView(smallActionIcon(R.drawable.ic_copy) { onCopyText(msg.text) })
                actions.addView(smallActionIcon(R.drawable.ic_input_insert) {
                    isChatMode = false
                    updateFocusableFlag(false)
                    onInsertTextToWhatsApp(msg.text)
                    renderState()
                })
                bubble.addView(actions)
            }
            chatMessagesContainer.addView(bubble)
        }

        if (state.isSendingChat) {
            chatMessagesContainer.addView(TextView(context).apply {
                text = "Mengetik..."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#00A884"))
                setPadding(dp(4), dp(6), dp(4), dp(2))
            })
        }

        chatScrollView.post { chatScrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun smallActionIcon(@DrawableRes resId: Int, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(resId)
            setColorFilter(Color.parseColor("#00A884"))
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(24))
            setOnClickListener { onClick() }
        }

    private fun vectorIcon(
        @DrawableRes resId: Int,
        sizeDp: Int,
        tintColor: Int,
        marginH: Int = 0
    ): ImageView = ImageView(context).apply {
        setImageResource(resId)
        setColorFilter(tintColor)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
            if (marginH > 0) {
                marginStart = dp(marginH)
                marginEnd = dp(marginH)
            }
        }
    }

    private fun headerIcon(
        @DrawableRes resId: Int,
        tint: Int = Color.parseColor("#AEBAC1"),
        onClick: () -> Unit
    ): ImageView = ImageView(context).apply {
        setImageResource(resId)
        setColorFilter(tint)
        setPadding(dp(7), dp(7), dp(7), dp(7))
        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        setOnClickListener { onClick() }
    }

    private fun compactLabel(color: Int, marginStartDp: Int = 0): TextView =
        TextView(context).apply {
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            if (marginStartDp > 0) setPadding(dp(marginStartDp), 0, 0, 0)
        }

    private fun startBulletPulse() {
        if (isPulsing || !::smartBullet.isInitialized) return
        isPulsing = true
        val scaleX = ObjectAnimator.ofFloat(smartBullet, View.SCALE_X, 1f, 1.10f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            duration = 950L
        }
        val scaleY = ObjectAnimator.ofFloat(smartBullet, View.SCALE_Y, 1f, 1.10f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            duration = 950L
        }
        pulseAnimator = AnimatorSet().apply {
            playTogether(scaleX, scaleY)
            start()
        }
    }

    private fun stopBulletPulse() {
        if (!isPulsing) return
        isPulsing = false
        pulseAnimator?.cancel()
        pulseAnimator = null
        if (::smartBullet.isInitialized) {
            smartBullet.scaleX = 1f
            smartBullet.scaleY = 1f
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSmartBulletTouch(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: () -> Unit,
        onLongPress: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        var longPressed = false
        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                onLongPress()
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    longPressed = false
                    mainHandler.postDelayed(longPressRunnable, 420L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    if (isAttached && rootView != null) {
                        windowManager.updateViewLayout(rootView, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (event.action == MotionEvent.ACTION_UP && !moved && !longPressed) {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun circleBg(fillColor: Int, strokeColor: Int, strokeWidthPx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(strokeWidthPx, strokeColor)
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragOnly(view: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    if (isAttached && rootView != null) {
                        windowManager.updateViewLayout(rootView, params)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int? = null,
        strokeWidthPx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeColor != null && strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    private fun topRoundedBg(fillColor: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)
            setColor(fillColor)
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
