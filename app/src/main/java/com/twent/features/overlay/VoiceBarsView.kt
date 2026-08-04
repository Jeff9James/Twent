package com.twent.features.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The animated voice-sound bars ("you can speak instead of type") shown at the
 * bottom of the island while the mic is live. A travelling sine wave drives the
 * bar heights, modulated by the live mic [setLevel] so the bars visibly react
 * to speech. Plain View — no Compose in overlay windows.
 */
class VoiceBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val barCount = 26
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    @Volatile
    private var level = 0f

    private val animator = ValueAnimator.ofFloat(0f, 2 * PI.toFloat()).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { invalidate() }
    }

    fun setLevel(value: Float) {
        level = value.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val phase = animator.animatedValue as? Float ?: 0f
        val density = resources.displayMetrics.density
        val minBar = 4 * density
        val gap = width.toFloat() / barCount
        val barWidth = gap * 0.55f
        val maxH = height.toFloat()

        for (i in 0 until barCount) {
            val wave = sin(phase + i * 0.55f)
            val amp = (0.25f + 0.75f * abs(wave)) * (0.3f + 0.7f * level)
            val h = (minBar + maxH * amp).coerceAtMost(maxH)
            val cx = gap * i + gap / 2f
            paint.color = if (amp > 0.55f) 0xFF0A84FF.toInt() else 0xFF6E6E73.toInt()
            canvas.drawRoundRect(
                cx - barWidth / 2f,
                (maxH - h) / 2f,
                cx + barWidth / 2f,
                (maxH + h) / 2f,
                barWidth / 2f,
                barWidth / 2f,
                paint,
            )
        }
    }
}