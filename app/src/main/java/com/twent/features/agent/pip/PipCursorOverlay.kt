package com.twent.features.agent.pip

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/*
 * The pearl cursor, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * Freedive's cursor is a small pearl with a lavender edge that flies to the
 * control it is about to use, and a ring that marks a control it is only
 * pointing at. It is drawn in an accessibility overlay so no app permission is
 * needed, and it never takes a touch: the tap goes through the accessibility
 * tree, the cursor is only what the user watches.
 */

/** Hosts [PipCursorView] in a full-screen, non-touchable accessibility overlay. */
class PipCursorOverlay(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager =
        service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager

    private var view: PipCursorView? = null

    /**
     * Fly to [bounds] and mark it. [indicate] draws the ring without a tap,
     * which is how Freedive answers "where is the timer".
     */
    fun point(bounds: PipBounds?, indicate: Boolean) {
        handler.post {
            if (bounds == null) return@post
            val cursor = ensureView() ?: return@post
            cursor.point(bounds, indicate)
        }
    }

    /** Move the pearl to a bare point (a coordinate tap has no element). */
    fun pointAt(x: Int, y: Int) {
        handler.post { ensureView()?.pointAt(x, y) }
    }

    fun clear() {
        handler.post {
            val cursor = view ?: return@post
            view = null
            runCatching { windowManager.removeViewImmediate(cursor) }
        }
    }

    private fun ensureView(): PipCursorView? {
        view?.let { return it }
        val density = service.resources.displayMetrics.density
        val cursor = PipCursorView(service, density)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        return runCatching {
            windowManager.addView(cursor, params)
            view = cursor
            cursor
        }.getOrNull()
    }
}

/**
 * Draws the pearl and the target ring. One view for the whole screen, so the
 * pearl can travel between controls instead of popping at each one.
 */
class PipCursorView(context: Context, private val density: Float) : View(context) {

    private fun dp(value: Float) = value * density

    private val pearl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = LAVENDER
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = LAVENDER
    }
    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AB9A8F5 }

    private var tipX = -1f
    private var tipY = -1f
    private var targetRing: RectF? = null
    private var animateToX: Float = 0f
    private var animateToY: Float = 0f
    private var animator: ValueAnimator? = null

    fun point(bounds: PipBounds, indicate: Boolean) {
        targetRing = RectF(
            bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), bounds.bottom.toFloat(),
        )
        val above = bounds.top > dp(48f)
        // Freedive points just inside the edge for a pure point, so the label
        // stays readable; a tap goes to the middle, where the control is.
        val x = bounds.centerX.toFloat()
        val y = if (indicate) {
            val inset = minOf(dp(14f), (bounds.bottom - bounds.top) / 4f)
            if (above) bounds.top + inset else bounds.bottom - inset
        } else {
            bounds.centerY.toFloat()
        }
        flyTo(x, y)
    }

    fun pointAt(x: Int, y: Int) {
        targetRing = null
        flyTo(x.toFloat(), y.toFloat())
    }

    private fun flyTo(x: Float, y: Float) {
        animator?.cancel()
        if (tipX < 0f) {
            tipX = x
            tipY = y
            invalidate()
            return
        }
        animateToX = x
        animateToY = y
        val fromX = tipX
        val fromY = tipY
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animation ->
                val t = animation.animatedValue as Float
                tipX = fromX + (animateToX - fromX) * t
                tipY = fromY + (animateToY - fromY) * t
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tipX < 0f) return
        val radius = dp(13f)

        targetRing?.let { rect ->
            val rounded = RectF(rect)
            rounded.inset(-dp(3f), -dp(3f))
            canvas.drawRoundRect(rounded, dp(14f), dp(14f), ringFill)
            canvas.drawRoundRect(rounded, dp(14f), dp(14f), ring)
        }

        // Pearl: a soft radial body, a lavender edge, and one highlight, which
        // is what makes it read as a pearl rather than a dot.
        pearl.shader = RadialGradient(
            tipX - radius * 0.35f, tipY - radius * 0.4f, radius * 1.5f,
            intArrayOf(Color.WHITE, 0xFFF3EFFF.toInt(), 0xFFD9CEFF.toInt()),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(tipX, tipY, radius, pearl)
        canvas.drawCircle(tipX, tipY, radius, edge)
        canvas.drawCircle(tipX - radius * 0.3f, tipY - radius * 0.35f, radius * 0.3f, shine)
        pearl.shader = null
    }

    private companion object {
        const val LAVENDER = 0xFFB9A8F5.toInt()
    }
}
