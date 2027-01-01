package com.watranslate.app.overlay

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.watranslate.app.R
import kotlin.math.abs

/**
 * Ultra-clean, zero-flicker 1-Bullet + Inline Bubble Tooltip overlay:
 * - No bulky card blocking WhatsApp chats.
 * - Tap 1x bullet: translates outgoing text in WhatsApp input box (bullet glows green & pulses while typing).
 * - Long-press bullet: Undo last translated outgoing text.
 * - Drag & Drop bullet onto any WhatsApp chat bubble: pops up a compact translation tooltip
 *   positioned RIGHT ABOVE that exact WhatsApp bubble (tap tooltip or scroll WA to dismiss).
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onTranslateOutgoingClick: () -> Unit,
    private val onUndoOutgoingClick: () -> Unit,
    private val onBulletDroppedAt: (rawX: Int, rawY: Int) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    // Window 1: Single Smart Floating Bullet
    private var bulletView: ImageView? = null
    private var bulletParams: WindowManager.LayoutParams? = null
    private var isBulletAttached = false
    private var pulseAnimator: AnimatorSet? = null
    private var isPulsing = false
    private var lastBulletMode = -1 // 0=idle, 1=typing, 2=translating

    // Window 2: Inline Translation Tooltip anchored directly above the dropped WA bubble
    private var tooltipView: LinearLayout? = null
    private var tooltipParams: WindowManager.LayoutParams? = null
    private var tooltipTextView: TextView? = null
    private var isTooltipAttached = false

    private var currentState = OverlayUiState()

    fun show() {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (isBulletAttached) {
                bulletView?.visibility = View.VISIBLE
                return@post
            }
            createBulletView()
            try {
                windowManager.addView(bulletView, bulletParams)
                isBulletAttached = true
                renderBulletState()
            } catch (_: Exception) {
                isBulletAttached = false
            }
        }
    }

    fun hide() {
        mainHandler.post {
            lastBulletMode = -1
            stopBulletPulse()
            bulletView?.visibility = View.GONE
            dismissTooltipInternal()
        }
    }

    fun dismissTooltip() {
        mainHandler.post { dismissTooltipInternal() }
    }

    fun showInlineTooltip(text: String, anchorBounds: Rect?) {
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

            tooltipTextView?.text = text
            val screenWidth = context.resources.displayMetrics.widthPixels
            val screenHeight = context.resources.displayMetrics.heightPixels
            val tooltipWidth = dp(280).coerceAtMost(screenWidth - dp(24))

            val targetX = if (anchorBounds != null) {
                anchorBounds.left.coerceIn(dp(12), (screenWidth - tooltipWidth - dp(12)).coerceAtLeast(dp(12)))
            } else {
                (screenWidth - tooltipWidth) / 2
            }
            val targetY = if (anchorBounds != null) {
                // Position directly above the chosen WhatsApp bubble
                (anchorBounds.top - dp(72)).coerceIn(dp(64), (screenHeight - dp(160)).coerceAtLeast(dp(64)))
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
            stopBulletPulse()
            if (isBulletAttached && bulletView != null) {
                try {
                    windowManager.removeView(bulletView)
                } catch (_: Exception) {
                }
            }
            if (isTooltipAttached && tooltipView != null) {
                try {
                    windowManager.removeView(tooltipView)
                } catch (_: Exception) {
                }
            }
            isBulletAttached = false
            isTooltipAttached = false
            bulletView = null
            tooltipView = null
        }
    }

    fun updateState(reducer: (OverlayUiState) -> OverlayUiState) {
        mainHandler.post {
            currentState = reducer(currentState)
            if (isBulletAttached) {
                renderBulletState()
            }
        }
    }

    private fun dismissTooltipInternal() {
        tooltipView?.visibility = View.GONE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBulletView() {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            dp(48),
            dp(48),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - dp(60)
            y = dp(320)
        }
        bulletParams = params

        bulletView = ImageView(context).apply {
            setImageResource(R.drawable.ic_translate)
            setColorFilter(Color.parseColor("#00A884"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = circleBg(Color.parseColor("#111B21"), Color.parseColor("#00A884"), dp(2))
            elevation = dp(8).toFloat()
            attachBulletTouch(this, params)
        }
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
            background = roundedBg(Color.parseColor("#111B21"), dp(14).toFloat(), Color.parseColor("#00A884"), dp(1))
            elevation = dp(10).toFloat()
            setOnClickListener { dismissTooltipInternal() }
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_translate)
            setColorFilter(Color.parseColor("#00A884"))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        }

        val textView = TextView(context).apply {
            setTextColor(Color.parseColor("#E9EDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tooltipTextView = textView

        val closeIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(Color.parseColor("#8696A0"))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(6) }
            setOnClickListener { dismissTooltipInternal() }
        }

        box.addView(icon)
        box.addView(textView)
        box.addView(closeIcon)
        tooltipView = box
    }

    private fun renderBulletState() {
        val bullet = bulletView ?: return
        val mode = when {
            currentState.isTranslatingOutgoing -> 2
            currentState.isTyping -> 1
            else -> 0
        }
        if (mode != lastBulletMode) {
            lastBulletMode = mode
            when (mode) {
                2 -> {
                    bullet.background = circleBg(Color.parseColor("#F59E0B"), Color.WHITE, dp(2))
                    bullet.setColorFilter(Color.WHITE)
                    startBulletPulse()
                }
                1 -> {
                    bullet.background = circleBg(Color.parseColor("#00A884"), Color.WHITE, dp(2))
                    bullet.setColorFilter(Color.WHITE)
                    startBulletPulse()
                }
                else -> {
                    bullet.background = circleBg(Color.parseColor("#111B21"), Color.parseColor("#00A884"), dp(2))
                    bullet.setColorFilter(Color.parseColor("#00A884"))
                    stopBulletPulse()
                }
            }
        }
    }

    private fun startBulletPulse() {
        val bullet = bulletView ?: return
        if (isPulsing) return
        isPulsing = true
        val scaleX = ObjectAnimator.ofFloat(bullet, View.SCALE_X, 1f, 0.92f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            duration = 950L
        }
        val scaleY = ObjectAnimator.ofFloat(bullet, View.SCALE_Y, 1f, 0.92f, 1f).apply {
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
        bulletView?.let {
            it.scaleX = 1f
            it.scaleY = 1f
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBulletTouch(view: View, params: WindowManager.LayoutParams) {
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
            when (event.action) {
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
                        moved = true
                        view.alpha = 0.8f
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    if (isBulletAttached && bulletView != null) {
                        try {
                            windowManager.updateViewLayout(bulletView, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    view.alpha = 1f
                    if (event.action == MotionEvent.ACTION_UP) {
                        if (!moved && !longPressed) {
                            // Tap 1x: exclusively translates outgoing draft in WA input box
                            onTranslateOutgoingClick()
                        } else if (moved) {
                            val dropX = event.rawX.toInt()
                            val dropY = event.rawY.toInt()
                            // Snap bullet neatly back to nearest screen edge
                            val screenWidth = context.resources.displayMetrics.widthPixels
                            params.x = if (dropX < screenWidth / 2) dp(10) else screenWidth - dp(58)
                            if (isBulletAttached && bulletView != null) {
                                try {
                                    windowManager.updateViewLayout(bulletView, params)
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

    private fun circleBg(fillColor: Int, strokeColor: Int, strokeWidthPx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(strokeWidthPx, strokeColor)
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

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
