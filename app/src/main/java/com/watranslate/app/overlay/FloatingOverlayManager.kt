package com.watranslate.app.overlay

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.watranslate.app.R
import com.watranslate.app.translation.SupportedLanguages
import kotlin.math.abs

/**
 * Sleek, zero-flicker oval floating capsule + inline WhatsApp bubble tooltip:
 * - Idle: clean theme-aware capsule showing [Translate Icon] + detected language (e.g. "AR", "EN", "JW").
 * - Typing: turns bright emerald + subtle pulse showing [Translate Icon] ID -> AR (1 tap translates draft!).
 * - Loading: turns warm amber.
 * - Long-press: Undo last translated outgoing text.
 * - Drag & Drop onto any WhatsApp bubble: shows compact translation tooltip directly above that bubble.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onTranslateOutgoingClick: () -> Unit,
    private val onUndoOutgoingClick: () -> Unit,
    private val onBulletDroppedAt: (rawX: Int, rawY: Int) -> Unit,
    private val onManualLanguageSelected: (sourceLang: String, targetLang: String, isAuto: Boolean) -> Unit,
    private val onRetranslateBubble: (targetLang: String) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    // Window 1: Single Smart Oval Capsule
    private var capsuleView: LinearLayout? = null
    private var capsuleParams: WindowManager.LayoutParams? = null
    private var capsuleIcon: ImageView? = null
    private var capsuleFromText: TextView? = null
    private var capsuleArrowIcon: ImageView? = null
    private var capsuleToText: TextView? = null
    private var capsuleLangDivider: View? = null
    private var capsuleLangButton: ImageView? = null
    private var isCapsuleAttached = false
    private var pulseAnimator: AnimatorSet? = null
    private var isPulsing = false
    private var lastRenderKey = ""

    // Window 2: Inline Translation Tooltip anchored directly above the dropped WA bubble
    private var tooltipView: LinearLayout? = null
    private var tooltipParams: WindowManager.LayoutParams? = null
    private var tooltipTextView: TextView? = null
    private var tooltipLangBadge: LinearLayout? = null
    private var tooltipLangText: TextView? = null
    private var currentTooltipTargetLang: String? = null
    private var isTooltipAttached = false

    // Window 3: Compact Quick Language Picker (shared by typing capsule & drag-drop tooltip)
    private var pickerView: LinearLayout? = null
    private var pickerParams: WindowManager.LayoutParams? = null
    private var pickerPickingSource: Boolean = false
    private var pickerForBubble: Boolean = false
    private var isPickerAttached = false

    private var currentState = OverlayUiState()

    fun show() {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (isCapsuleAttached) {
                capsuleView?.visibility = View.VISIBLE
                return@post
            }
            createCapsuleView()
            try {
                windowManager.addView(capsuleView, capsuleParams)
                isCapsuleAttached = true
                renderCapsuleState()
            } catch (_: Exception) {
                isCapsuleAttached = false
            }
        }
    }

    fun hide() {
        mainHandler.post {
            lastRenderKey = ""
            stopCapsulePulse()
            capsuleView?.visibility = View.GONE
            dismissTooltipInternal()
            dismissPickerInternal()
        }
    }

    fun dismissTooltip() {
        mainHandler.post {
            dismissTooltipInternal()
            dismissPickerInternal()
        }
    }

    fun showInlineTooltip(text: String, anchorBounds: Rect?, targetLangCode: String? = null) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (!isTooltipAttached) {
                createTooltipView()
                try {
                    windowManager.addView(tooltipView, tooltipParams)
                    isTooltipAttached = true
                } catch (_: Exception) {
                    isTooltipAttached = false
                    return@post
                }
            }

            currentTooltipTargetLang = targetLangCode
            applyTooltipTheme()
            tooltipTextView?.text = text
            if (targetLangCode != null) {
                tooltipLangText?.text = SupportedLanguages.badge(targetLangCode)
                tooltipLangBadge?.visibility = View.VISIBLE
            } else {
                tooltipLangBadge?.visibility = View.GONE
            }
            val screenWidth = getFullScreenWidth()
            val screenHeight = getFullScreenHeight()
            val tooltipWidth = dp(284).coerceAtMost(screenWidth - dp(24))

            tooltipView?.measure(
                View.MeasureSpec.makeMeasureSpec(tooltipWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val measuredHeight = (tooltipView?.measuredHeight ?: dp(64)).coerceAtLeast(dp(48))

            val targetX = if (anchorBounds != null) {
                anchorBounds.left.coerceIn(dp(12), (screenWidth - tooltipWidth - dp(12)).coerceAtLeast(dp(12)))
            } else {
                (screenWidth - tooltipWidth) / 2
            }
            val targetY = if (anchorBounds != null) {
                val aboveY = anchorBounds.top - measuredHeight - dp(8)
                val belowY = anchorBounds.bottom + dp(8)
                val preferred = if (aboveY >= dp(72)) aboveY else belowY
                preferred.coerceIn(dp(72), (screenHeight - measuredHeight - dp(64)).coerceAtLeast(dp(72)))
            } else {
                dp(110)
            }

            tooltipParams?.let { p ->
                p.width = tooltipWidth
                p.x = targetX
                p.y = targetY
                tooltipView?.visibility = View.VISIBLE
                try {
                    windowManager.updateViewLayout(tooltipView, p)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            stopCapsulePulse()
            if (isCapsuleAttached && capsuleView != null) {
                try {
                    windowManager.removeView(capsuleView)
                } catch (_: Exception) {
                }
            }
            if (isTooltipAttached && tooltipView != null) {
                try {
                    windowManager.removeView(tooltipView)
                } catch (_: Exception) {
                }
            }
            if (isPickerAttached && pickerView != null) {
                try {
                    windowManager.removeView(pickerView)
                } catch (_: Exception) {
                }
            }
            isCapsuleAttached = false
            isTooltipAttached = false
            isPickerAttached = false
            capsuleView = null
            tooltipView = null
            pickerView = null
        }
    }

    fun updateState(reducer: (OverlayUiState) -> OverlayUiState) {
        mainHandler.post {
            currentState = reducer(currentState)
            if (isCapsuleAttached) {
                renderCapsuleState()
            }
        }
    }

    private fun isSystemDark(): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun dismissTooltipInternal() {
        tooltipView?.visibility = View.GONE
    }

    private fun dismissPickerInternal() {
        pickerView?.visibility = View.GONE
    }

    private fun toggleLanguagePicker(forBubble: Boolean = false) {
        mainHandler.post {
            if (isPickerAttached && pickerView?.visibility == View.VISIBLE && pickerForBubble == forBubble) {
                dismissPickerInternal()
                return@post
            }
            pickerForBubble = forBubble
            pickerPickingSource = false
            showLanguagePickerInternal()
        }
    }

    private fun showLanguagePickerInternal() {
        if (!Settings.canDrawOverlays(context)) return
        if (!isPickerAttached) {
            val screenWidth = getFullScreenWidth()
            val width = dp(296).coerceAtMost(screenWidth - dp(24))
            val params = WindowManager.LayoutParams(
                width,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
                y = dp(110)
            }
            pickerParams = params
            pickerView = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(12))
                elevation = dp(12).toFloat()
            }
            try {
                windowManager.addView(pickerView, pickerParams)
                isPickerAttached = true
            } catch (_: Exception) {
                isPickerAttached = false
                return
            }
        }
        rebuildPickerContent()
        pickerParams?.let { p ->
            val screenHeight = getFullScreenHeight()
            val anchorY = if (pickerForBubble) (tooltipParams?.y ?: dp(140)) else (capsuleParams?.y ?: dp(260))
            val above = anchorY - dp(198)
            val below = anchorY + dp(56)
            val preferred = if (above >= dp(60)) above else below
            p.y = preferred.coerceIn(dp(60), (screenHeight - dp(220)).coerceAtLeast(dp(60)))
            pickerView?.visibility = View.VISIBLE
            try {
                windowManager.updateViewLayout(pickerView, p)
            } catch (_: Exception) {
            }
        }
    }

    private fun rebuildPickerContent() {
        val container = pickerView ?: return
        container.removeAllViews()
        val dark = isSystemDark()
        val bgCol = Color.parseColor(if (dark) "#1E293B" else "#FFFFFF")
        val textCol = Color.parseColor(if (dark) "#F1F5F9" else "#0F172A")
        val subCol = Color.parseColor(if (dark) "#94A3B8" else "#64748B")
        val chipBg = Color.parseColor(if (dark) "#273449" else "#F1F5F9")
        val accentColor = Color.parseColor(if (pickerForBubble) "#10B981" else "#4F46E5")

        container.background = roundedBg(bgCol, dp(16).toFloat(), accentColor, dp(1))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        if (pickerForBubble) {
            val title = TextView(context).apply {
                text = "Terjemahkan bubble ke:"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(textCol)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            header.addView(title)
        } else {
            val srcChip = TextView(context).apply {
                text = "Dari: ${SupportedLanguages.badge(currentState.nativeLang)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                setTextColor(if (pickerPickingSource) Color.WHITE else textCol)
                background = roundedBg(
                    if (pickerPickingSource) accentColor else chipBg,
                    dp(9).toFloat(),
                    Color.TRANSPARENT,
                    0
                )
                setOnClickListener {
                    pickerPickingSource = true
                    rebuildPickerContent()
                }
            }

            val swapBtn = ImageView(context).apply {
                setImageResource(R.drawable.ic_swap_horiz)
                setColorFilter(accentColor)
                setPadding(dp(5), dp(5), dp(5), dp(5))
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    val newSrc = currentState.activePeerLang
                    val newTgt = currentState.nativeLang
                    onManualLanguageSelected(newSrc, newTgt, false)
                    dismissPickerInternal()
                }
            }

            val tgtChip = TextView(context).apply {
                text = "Ke: ${SupportedLanguages.badge(currentState.activePeerLang)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                setTextColor(if (!pickerPickingSource) Color.WHITE else textCol)
                background = roundedBg(
                    if (!pickerPickingSource) accentColor else chipBg,
                    dp(9).toFloat(),
                    Color.TRANSPARENT,
                    0
                )
                setOnClickListener {
                    pickerPickingSource = false
                    rebuildPickerContent()
                }
            }

            val spacer = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            }

            header.addView(srcChip)
            header.addView(swapBtn)
            header.addView(tgtChip)
            header.addView(spacer)
        }

        val closeBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(subCol)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            setOnClickListener { dismissPickerInternal() }
        }
        header.addView(closeBtn)
        container.addView(header)

        // Build full list from SupportedLanguages.all (37 World + 16 Regional = 53 languages!)
        val items = mutableListOf<Pair<String, String>>()
        if (!pickerForBubble) {
            items.add("auto" to "Auto")
        }
        SupportedLanguages.all.forEach { lang ->
            items.add(lang.code to "${lang.badge} ${lang.nameId.substringBefore(" (")}")
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(146)
            ).apply { topMargin = dp(8) }
        }
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val activeCode = when {
            pickerForBubble -> currentTooltipTargetLang.orEmpty()
            pickerPickingSource -> currentState.nativeLang
            else -> currentState.activePeerLang
        }

        items.chunked(3).forEach { rowItems ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(5) }
            }
            for (idx in 0 until 3) {
                val pair = rowItems.getOrNull(idx)
                if (pair == null) {
                    val empty = View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (idx > 0) marginStart = dp(5)
                        }
                    }
                    row.addView(empty)
                    continue
                }
                val (code, label) = pair
                val isSelected = code != "auto" && code.equals(activeCode, ignoreCase = true)
                val chip = TextView(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTypeface(null, if (isSelected || code == "auto") Typeface.BOLD else Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(4), dp(7), dp(4), dp(7))
                    setTextColor(
                        when {
                            code == "auto" -> Color.parseColor("#00A884")
                            isSelected -> Color.WHITE
                            else -> textCol
                        }
                    )
                    background = roundedBg(
                        fillColor = if (isSelected) accentColor else chipBg,
                        radiusPx = dp(8).toFloat(),
                        strokeColor = if (code == "auto") Color.parseColor("#00A884") else Color.TRANSPARENT,
                        strokeWidthPx = if (code == "auto") dp(1) else 0
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) marginStart = dp(5)
                    }
                    setOnClickListener {
                        if (pickerForBubble) {
                            onRetranslateBubble(code)
                        } else if (code == "auto") {
                            onManualLanguageSelected(currentState.nativeLang, currentState.activePeerLang, true)
                        } else if (pickerPickingSource) {
                            onManualLanguageSelected(code, currentState.activePeerLang, false)
                        } else {
                            onManualLanguageSelected(currentState.nativeLang, code, false)
                        }
                        dismissPickerInternal()
                    }
                }
                row.addView(chip)
            }
            grid.addView(row)
        }
        scroll.addView(grid)
        container.addView(scroll)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createCapsuleView() {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - dp(84)
            y = dp(320)
        }
        capsuleParams = params

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            elevation = dp(8).toFloat()
            attachCapsuleTouch(this, params)
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_lisano_mark)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
        }
        val fromText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, 0, 0)
            visibility = View.GONE
        }
        val arrowIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_forward)
            layoutParams = LinearLayout.LayoutParams(dp(13), dp(13)).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            visibility = View.GONE
        }
        val toText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, 0, 0)
        }
        val langDivider = View(context).apply {
            setBackgroundColor(Color.parseColor("#66FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(16)).apply {
                marginStart = dp(8)
                marginEnd = dp(4)
            }
            visibility = View.GONE
        }
        val langButton = ImageView(context).apply {
            setImageResource(R.drawable.ic_expand_more)
            setColorFilter(Color.WHITE)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            visibility = View.GONE
            setOnClickListener { toggleLanguagePicker() }
        }

        pill.addView(icon)
        pill.addView(fromText)
        pill.addView(arrowIcon)
        pill.addView(toText)
        pill.addView(langDivider)
        pill.addView(langButton)

        capsuleIcon = icon
        capsuleFromText = fromText
        capsuleArrowIcon = arrowIcon
        capsuleToText = toText
        capsuleLangDivider = langDivider
        capsuleLangButton = langButton
        capsuleView = pill
    }

    private fun createTooltipView() {
        val params = WindowManager.LayoutParams(
            dp(280),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(100)
        }
        tooltipParams = params

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
            elevation = dp(10).toFloat()
            setOnClickListener {
                dismissTooltipInternal()
                dismissPickerInternal()
            }
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_lisano_mark)
            setColorFilter(Color.parseColor("#10B981"))
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(7) }
        }

        val textView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 8
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tooltipTextView = textView

        // Ultra-compact [ID v] language switcher badge (takes minimal horizontal space!)
        val langText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00A884"))
        }
        val langChevron = ImageView(context).apply {
            setImageResource(R.drawable.ic_expand_more)
            setColorFilter(Color.parseColor("#00A884"))
            layoutParams = LinearLayout.LayoutParams(dp(12), dp(12))
        }
        val langBadge = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(3), dp(4), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            visibility = View.GONE
            addView(langText)
            addView(langChevron)
            setOnClickListener { toggleLanguagePicker(forBubble = true) }
        }
        tooltipLangText = langText
        tooltipLangBadge = langBadge

        val closeIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(Color.parseColor("#8696A0"))
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(4) }
            setOnClickListener {
                dismissTooltipInternal()
                dismissPickerInternal()
            }
        }

        box.addView(icon)
        box.addView(textView)
        box.addView(langBadge)
        box.addView(closeIcon)
        tooltipView = box
    }

    private fun applyTooltipTheme() {
        val dark = isSystemDark()
        tooltipView?.background = roundedBg(
            fillColor = Color.parseColor(if (dark) "#1E293B" else "#FFFFFF"),
            radiusPx = dp(14).toFloat(),
            strokeColor = Color.parseColor("#10B981"),
            strokeWidthPx = dp(1)
        )
        tooltipTextView?.setTextColor(Color.parseColor(if (dark) "#F1F5F9" else "#0F172A"))
        tooltipLangBadge?.background = roundedBg(
            fillColor = Color.parseColor(if (dark) "#0F2E27" else "#ECFDF5"),
            radiusPx = dp(8).toFloat(),
            strokeColor = Color.parseColor("#10B981"),
            strokeWidthPx = dp(1)
        )
    }

    private fun renderCapsuleState() {
        val pill = capsuleView ?: return
        val nativeBadge = SupportedLanguages.badge(currentState.nativeLang)
        val peerBadge = SupportedLanguages.badge(currentState.activePeerLang)
        val dark = isSystemDark()

        val mode = when {
            currentState.isTranslatingOutgoing -> 2
            currentState.isTyping -> 1
            else -> 0
        }

        val renderKey = "$mode|$nativeBadge|$peerBadge|$dark"
        if (renderKey == lastRenderKey) return
        lastRenderKey = renderKey

        when (mode) {
            2 -> {
                // Translating (Amber)
                pill.background = roundedBg(Color.parseColor("#F59E0B"), dp(22).toFloat(), Color.WHITE, dp(2))
                capsuleIcon?.setColorFilter(Color.WHITE)
                capsuleFromText?.visibility = View.GONE
                capsuleArrowIcon?.visibility = View.GONE
                capsuleLangDivider?.visibility = View.GONE
                capsuleLangButton?.visibility = View.GONE
                capsuleToText?.apply {
                    text = "..."
                    setTextColor(Color.WHITE)
                    setPadding(dp(6), 0, 0, 0)
                }
                startCapsulePulse()
            }
            1 -> {
                // Typing active (Lisano Indigo + pulse: ID -> AR | v — stands out clearly against green WhatsApp UI!)
                pill.background = roundedBg(Color.parseColor("#4F46E5"), dp(22).toFloat(), Color.WHITE, dp(2))
                capsuleIcon?.setColorFilter(Color.WHITE)
                capsuleFromText?.apply {
                    text = nativeBadge
                    setTextColor(Color.WHITE)
                    visibility = View.VISIBLE
                }
                capsuleArrowIcon?.apply {
                    setColorFilter(Color.WHITE)
                    visibility = View.VISIBLE
                }
                capsuleToText?.apply {
                    text = peerBadge
                    setTextColor(Color.WHITE)
                    setPadding(0, 0, 0, 0)
                }
                capsuleLangDivider?.visibility = View.VISIBLE
                capsuleLangButton?.visibility = View.VISIBLE
                startCapsulePulse()
            }
            else -> {
                // Idle (Theme-aware clean capsule with thin 1dp Emerald Mint border for Drag & Drop translate)
                val fill = if (dark) Color.parseColor("#1E293B") else Color.WHITE
                val mintStroke = Color.parseColor("#10B981")
                val textCol = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
                pill.background = roundedBg(fill, dp(22).toFloat(), mintStroke, dp(1))
                capsuleIcon?.setColorFilter(mintStroke)
                capsuleFromText?.visibility = View.GONE
                capsuleArrowIcon?.visibility = View.GONE
                capsuleLangDivider?.visibility = View.GONE
                capsuleLangButton?.visibility = View.GONE
                capsuleToText?.apply {
                    text = peerBadge
                    setTextColor(textCol)
                    setPadding(dp(6), 0, 0, 0)
                }
                if (!pickerForBubble) {
                    dismissPickerInternal()
                }
                stopCapsulePulse()
            }
        }
    }

    private fun startCapsulePulse() {
        val pill = capsuleView ?: return
        if (isPulsing) return
        isPulsing = true
        val scaleX = ObjectAnimator.ofFloat(pill, View.SCALE_X, 1f, 0.94f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            duration = 950L
        }
        val scaleY = ObjectAnimator.ofFloat(pill, View.SCALE_Y, 1f, 0.94f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            duration = 950L
        }
        pulseAnimator = AnimatorSet().apply {
            playTogether(scaleX, scaleY)
            start()
        }
    }

    private fun stopCapsulePulse() {
        if (!isPulsing) return
        isPulsing = false
        pulseAnimator?.cancel()
        pulseAnimator = null
        capsuleView?.let {
            it.scaleX = 1f
            it.scaleY = 1f
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachCapsuleTouch(view: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                if (currentState.canUndoOutgoing) {
                    onUndoOutgoingClick()
                }
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    longPressed = false
                    mainHandler.postDelayed(longPressRunnable, 450L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        if (!moved) {
                            moved = true
                            mainHandler.removeCallbacks(longPressRunnable)
                            stopCapsulePulse()
                            view.alpha = 0.85f
                            view.scaleX = 1.06f
                            view.scaleY = 1.06f
                        }
                    }
                    val screenWidth = getFullScreenWidth()
                    val screenHeight = getFullScreenHeight()
                    val w = view.width.coerceAtLeast(dp(72))
                    val h = view.height.coerceAtLeast(dp(36))
                    params.x = (initialX + dx).coerceIn(0, (screenWidth - w).coerceAtLeast(0))
                    params.y = (initialY + dy).coerceIn(dp(20), (screenHeight - h - dp(12)).coerceAtLeast(dp(20)))
                    if (isCapsuleAttached && capsuleView != null) {
                        try {
                            windowManager.updateViewLayout(capsuleView, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    view.alpha = 1f
                    view.scaleX = 1f
                    view.scaleY = 1f
                    if (currentState.isTyping || currentState.isTranslatingOutgoing) {
                        startCapsulePulse()
                    }
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (!moved && !longPressed) {
                            onTranslateOutgoingClick()
                        } else if (moved) {
                            val dropX = event.rawX.toInt()
                            val dropY = event.rawY.toInt()
                            val screenWidth = context.resources.displayMetrics.widthPixels
                            val w = view.width.coerceAtLeast(dp(72))
                            params.x = if (dropX < screenWidth / 2) dp(10) else (screenWidth - w - dp(10)).coerceAtLeast(dp(10))
                            if (isCapsuleAttached && capsuleView != null) {
                                try {
                                    windowManager.updateViewLayout(capsuleView, params)
                                } catch (_: Exception) {
                                }
                            }
                            onBulletDroppedAt(dropX, dropY)
                        }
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
        strokeColor: Int,
        strokeWidthPx: Int
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        setStroke(strokeWidthPx, strokeColor)
    }

    private fun getFullScreenWidth(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            context.resources.displayMetrics.widthPixels
        }
    }

    private fun getFullScreenHeight(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.height()
        } else {
            context.resources.displayMetrics.heightPixels
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
