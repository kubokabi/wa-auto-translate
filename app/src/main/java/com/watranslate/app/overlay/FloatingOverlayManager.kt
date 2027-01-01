package com.watranslate.app.overlay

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
 * Clean, dark WhatsApp-native floating overlay using 100% Material Vector Icons (zero Unicode symbols).
 * - Starts collapsed as a compact floating icon pill so it never blocks chats.
 * - Shows a 1-tap outgoing translate pill automatically while typing.
 * - On tap, expands a clean message picker where user taps ONLY the specific message to translate.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onOpenPanelClick: () -> Unit,
    private val onRefreshMessagesClick: () -> Unit,
    private val onMessageSelected: (SelectableMessageItem) -> Unit,
    private val onTranslateOutgoingClick: () -> Unit,
    private val onUndoOutgoingClick: () -> Unit,
    private val onTargetLangSelected: (String) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var isExpanded = false
    private var showLangPicker = false
    private var currentState = OverlayUiState()

    // Collapsed bar views
    private lateinit var collapsedBar: LinearLayout
    private lateinit var collapsedLangLabel: TextView
    private lateinit var quickTypingBtn: LinearLayout
    private lateinit var quickTypingFrom: TextView
    private lateinit var quickTypingTo: TextView
    private lateinit var quickUndoBtn: ImageView

    // Expanded card views
    private lateinit var expandedCard: LinearLayout
    private lateinit var headerPeerCode: TextView
    private lateinit var headerNativeCode: TextView
    private lateinit var langPickerScroll: HorizontalScrollView
    private lateinit var statusView: TextView
    private lateinit var messagesContainer: LinearLayout
    private lateinit var outgoingBtn: LinearLayout
    private lateinit var outgoingFrom: TextView
    private lateinit var outgoingTo: TextView
    private lateinit var outgoingUndoBtn: ImageView

    fun isPanelExpanded(): Boolean = isExpanded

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
            showLangPicker = false
            rootView?.visibility = View.GONE
        }
    }

    fun destroy() {
        mainHandler.post {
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
        }
        layoutParams = params

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // ================= 1. COLLAPSED FLOATING BAR =================
        collapsedBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val mainPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg(Color.parseColor("#111B21"), dp(24).toFloat(), Color.parseColor("#00A884"), dp(1))
            elevation = dp(6).toFloat()
            attachDragAndTap(this, params) {
                isExpanded = true
                onOpenPanelClick()
                renderState()
            }
        }
        mainPill.addView(vectorIcon(R.drawable.ic_translate, 18, Color.parseColor("#00A884")))
        collapsedLangLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#E9EDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, 0, 0)
        }
        mainPill.addView(collapsedLangLabel)

        // Quick 1-tap outgoing translate pill (appears automatically when typing)
        quickTypingBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg(Color.parseColor("#00A884"), dp(24).toFloat())
            elevation = dp(6).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            setOnClickListener { onTranslateOutgoingClick() }
        }
        quickTypingBtn.addView(vectorIcon(R.drawable.ic_keyboard, 16, Color.WHITE))
        quickTypingFrom = compactLabel(Color.WHITE, marginStartDp = 6)
        quickTypingBtn.addView(quickTypingFrom)
        quickTypingBtn.addView(vectorIcon(R.drawable.ic_arrow_forward, 13, Color.WHITE, marginH = 4))
        quickTypingTo = compactLabel(Color.WHITE)
        quickTypingBtn.addView(quickTypingTo)

        quickUndoBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_undo)
            setColorFilter(Color.parseColor("#E9EDEF"))
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = roundedBg(Color.parseColor("#1F2C34"), dp(20).toFloat(), Color.parseColor("#2A3942"), dp(1))
            elevation = dp(6).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(6) }
            setOnClickListener { onUndoOutgoingClick() }
        }

        collapsedBar.addView(mainPill)
        collapsedBar.addView(quickTypingBtn)
        collapsedBar.addView(quickUndoBtn)

        // ================= 2. EXPANDED CLEAN CARD =================
        expandedCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#111B21"), dp(16).toFloat(), Color.parseColor("#2A3942"), dp(1))
            elevation = dp(10).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(304), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // Header (draggable)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            background = topRoundedBg(Color.parseColor("#1F2C34"), dp(16).toFloat())
            attachDragOnly(this, params)
        }

        val langSelectorPill = LinearLayout(context).apply {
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

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val refreshBtn = headerIcon(R.drawable.ic_refresh) { onRefreshMessagesClick() }
        val closeBtn = headerIcon(R.drawable.ic_close) {
            isExpanded = false
            showLangPicker = false
            renderState()
        }

        header.addView(langSelectorPill)
        header.addView(spacer)
        header.addView(refreshBtn)
        header.addView(closeBtn)

        // Inline language chips
        langPickerScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0B141A"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val chipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        SupportedLanguages.all.take(12).forEach { lang ->
            val chip = TextView(context).apply {
                text = lang.nameId
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#E9EDEF"))
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundedBg(Color.parseColor("#1F2C34"), dp(12).toFloat(), Color.parseColor("#2A3942"), dp(1))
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

        // Status line (only when needed)
        statusView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#00A884"))
            setBackgroundColor(Color.parseColor("#0B141A"))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            visibility = View.GONE
        }

        // Scrollable selectable messages list (max height 240dp)
        val scrollBox = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        messagesContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        scrollBox.addView(messagesContainer)

        // Bottom outgoing action row
        val actionBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(10))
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

        actionBar.addView(outgoingBtn)
        actionBar.addView(outgoingUndoBtn)

        expandedCard.addView(header)
        expandedCard.addView(langPickerScroll)
        expandedCard.addView(statusView)
        expandedCard.addView(scrollBox)
        expandedCard.addView(actionBar)

        root.addView(collapsedBar)
        root.addView(expandedCard)
        rootView = root
    }

    private fun renderState() {
        val state = currentState
        val nativeCode = state.nativeLang.uppercase()
        val peerCode = state.activePeerLang.uppercase()

        collapsedBar.visibility = if (isExpanded) View.GONE else View.VISIBLE
        expandedCard.visibility = if (isExpanded) View.VISIBLE else View.GONE

        collapsedLangLabel.text = peerCode
        quickTypingBtn.visibility = if (!isExpanded && state.isTyping) View.VISIBLE else View.GONE
        quickTypingFrom.text = nativeCode
        quickTypingTo.text = peerCode
        quickUndoBtn.visibility = if (!isExpanded && state.canUndoOutgoing) View.VISIBLE else View.GONE

        headerPeerCode.text = peerCode
        headerNativeCode.text = nativeCode
        langPickerScroll.visibility = if (showLangPicker && isExpanded) View.VISIBLE else View.GONE

        if (!state.statusMessage.isNullOrBlank()) {
            statusView.text = state.statusMessage
            statusView.visibility = View.VISIBLE
        } else {
            statusView.visibility = View.GONE
        }

        outgoingFrom.text = if (state.isTranslatingOutgoing) "..." else nativeCode
        outgoingTo.text = peerCode
        outgoingBtn.isEnabled = !state.isTranslatingOutgoing
        outgoingUndoBtn.visibility = if (state.canUndoOutgoing) View.VISIBLE else View.GONE

        // Render selectable message rows (user taps ONLY the message they want translated)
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
        } else {
            state.messages.forEachIndexed { idx, item ->
                val isTranslated = !item.translatedText.isNullOrBlank()
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = roundedBg(
                        fillColor = Color.parseColor(if (isTranslated) "#1F2C34" else "#17232A"),
                        radiusPx = dp(10).toFloat(),
                        strokeColor = Color.parseColor(if (isTranslated) "#00A884" else "#2A3942"),
                        strokeWidthPx = dp(1)
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) topMargin = dp(6)
                    }
                    setOnClickListener {
                        if (!item.isTranslating) {
                            onMessageSelected(item)
                        }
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
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                            setTextColor(Color.parseColor("#E9EDEF"))
                            setTypeface(null, Typeface.BOLD)
                            setPadding(0, dp(4), 0, 0)
                        }
                        row.addView(transView)
                    }
                }

                messagesContainer.addView(row)
            }
        }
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

    private fun headerIcon(@DrawableRes resId: Int, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(resId)
            setColorFilter(Color.parseColor("#AEBAC1"))
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { onClick() }
        }

    private fun compactLabel(color: Int, marginStartDp: Int = 0): TextView =
        TextView(context).apply {
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            if (marginStartDp > 0) {
                setPadding(dp(marginStartDp), 0, 0, 0)
            }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTap(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    if (isAttached && rootView != null) {
                        windowManager.updateViewLayout(rootView, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap()
                    true
                }
                else -> false
            }
        }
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
