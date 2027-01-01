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
import android.widget.LinearLayout
import android.widget.TextView
import com.watranslate.app.translation.SupportedLanguages
import kotlin.math.abs

/**
 * Lightweight, crash-free WindowManager floating overlay rendered above WhatsApp.
 * Uses FLAG_NOT_FOCUSABLE so WhatsApp's keyboard & typing flow are never interrupted.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onTranslateOutgoingClick: () -> Unit,
    private val onUndoOutgoingClick: () -> Unit,
    private val onTargetLangSelected: (String) -> Unit,
    private val onToggleEnabledClick: () -> Unit,
    private val onRefreshClick: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var isExpanded = true
    private var showLangPicker = false
    private var currentState = OverlayUiState()

    // Cached UI references
    private lateinit var collapsedPill: TextView
    private lateinit var expandedCard: LinearLayout
    private lateinit var langBadgeBtn: TextView
    private lateinit var toggleBtn: TextView
    private lateinit var langPickerScroll: HorizontalScrollView
    private lateinit var statusView: TextView
    private lateinit var messagesContainer: LinearLayout
    private lateinit var translateOutgoingBtn: TextView
    private lateinit var undoBtn: TextView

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
            y = dp(96)
        }
        layoutParams = params

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 1) Collapsed draggable pill
        collapsedPill = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = roundedBg(Color.parseColor("#075E54"), dp(22).toFloat(), Color.parseColor("#25D366"), dp(1))
            elevation = dp(6).toFloat()
            attachDragAndTap(this, params) {
                isExpanded = true
                renderState()
            }
        }

        // 2) Expanded translation card
        expandedCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#F8FAF9"), dp(16).toFloat(), Color.parseColor("#D1E7DD"), dp(1))
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(312), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        // Header bar (draggable)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            background = topRoundedBg(Color.parseColor("#075E54"), dp(16).toFloat())
            attachDragOnly(this, params)
        }

        langBadgeBtn = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = roundedBg(Color.parseColor("#128C7E"), dp(10).toFloat())
            setOnClickListener {
                showLangPicker = !showLangPicker
                renderState()
            }
        }

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val refreshBtn = headerIconButton("↻") { onRefreshClick() }
        toggleBtn = headerIconButton("⏸") { onToggleEnabledClick() }
        val minimizeBtn = headerIconButton("—") {
            isExpanded = false
            showLangPicker = false
            renderState()
        }

        header.addView(langBadgeBtn)
        header.addView(spacer)
        header.addView(refreshBtn)
        header.addView(toggleBtn)
        header.addView(minimizeBtn)

        // Inline quick target-language picker (horizontal scroll chips)
        langPickerScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#EDF7F3"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        SupportedLanguages.all.forEach { lang ->
            val chip = TextView(context).apply {
                text = "${lang.nameId} (${lang.code.uppercase()})"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#075E54"))
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundedBg(Color.WHITE, dp(12).toFloat(), Color.parseColor("#B7DFD1"), dp(1))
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

        // Status banner
        statusView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.parseColor("#0F5132"))
            setBackgroundColor(Color.parseColor("#E6F4EA"))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            visibility = View.GONE
        }

        // Translated messages container
        messagesContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }

        // Bottom outgoing action bar
        val actionBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(10))
        }

        translateOutgoingBtn = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg(Color.parseColor("#128C7E"), dp(10).toFloat())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onTranslateOutgoingClick() }
        }

        undoBtn = TextView(context).apply {
            text = "Undo"
            setTextColor(Color.parseColor("#075E54"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBg(Color.WHITE, dp(10).toFloat(), Color.parseColor("#128C7E"), dp(1))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            visibility = View.GONE
            setOnClickListener { onUndoOutgoingClick() }
        }

        actionBar.addView(translateOutgoingBtn)
        actionBar.addView(undoBtn)

        expandedCard.addView(header)
        expandedCard.addView(langPickerScroll)
        expandedCard.addView(statusView)
        expandedCard.addView(messagesContainer)
        expandedCard.addView(actionBar)

        root.addView(collapsedPill)
        root.addView(expandedCard)
        rootView = root
    }

    private fun renderState() {
        val state = currentState
        val nativeCode = state.nativeLang.uppercase()
        val peerCode = state.activePeerLang.uppercase()

        collapsedPill.text = "🌐 $nativeCode ↔ $peerCode"
        collapsedPill.visibility = if (isExpanded) View.GONE else View.VISIBLE
        expandedCard.visibility = if (isExpanded) View.VISIBLE else View.GONE

        langBadgeBtn.text = "🌐 $peerCode ↔ $nativeCode ▾"
        toggleBtn.text = if (state.isAutoTranslateEnabled) "⏸" else "▶"
        langPickerScroll.visibility = if (showLangPicker && isExpanded) View.VISIBLE else View.GONE

        if (!state.statusMessage.isNullOrBlank()) {
            statusView.text = state.statusMessage
            statusView.visibility = View.VISIBLE
        } else {
            statusView.visibility = View.GONE
        }

        translateOutgoingBtn.text = if (state.isTranslatingOutgoing) {
            "Menerjemahkan..."
        } else {
            "Terjemahkan Ketikan ($nativeCode → $peerCode)"
        }
        translateOutgoingBtn.isEnabled = !state.isTranslatingOutgoing
        undoBtn.visibility = if (state.canUndoOutgoing) View.VISIBLE else View.GONE

        // Render incoming translated items
        messagesContainer.removeAllViews()
        if (state.items.isEmpty()) {
            val emptyHint = TextView(context).apply {
                text = if (state.isAutoTranslateEnabled) {
                    "Menunggu pesan bahasa asing di chat ini..."
                } else {
                    "Auto-translate sedang dijeda. Tekan ▶ untuk melanjutkan."
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(dp(2), dp(4), dp(2), dp(4))
            }
            messagesContainer.addView(emptyHint)
        } else {
            state.items.forEachIndexed { index, item ->
                val itemBox = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    background = roundedBg(Color.WHITE, dp(10).toFloat(), Color.parseColor("#E5E7EB"), dp(1))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (index > 0) topMargin = dp(6)
                    }
                }

                val origView = TextView(context).apply {
                    text = "[${item.sourceLang.uppercase()}] ${item.originalText}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(Color.parseColor("#6B7280"))
                    textDirection = if (SupportedLanguages.isRtl(item.sourceLang)) {
                        View.TEXT_DIRECTION_ANY_RTL
                    } else {
                        View.TEXT_DIRECTION_LTR
                    }
                }

                val transView = TextView(context).apply {
                    text = item.translatedText
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setTextColor(Color.parseColor("#111827"))
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(2), 0, 0)
                }

                itemBox.addView(origView)
                itemBox.addView(transView)
                messagesContainer.addView(itemBox)
            }
        }
    }

    private fun headerIconButton(symbol: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = symbol
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onClick() }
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
