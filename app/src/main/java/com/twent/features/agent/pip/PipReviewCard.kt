package com.twent.features.agent.pip

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/*
 * The review card, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * Freedive shows the step it is about to take and waits for "Allow once". The
 * card is a touchable accessibility overlay, so it works over any app without
 * the draw-over-other-apps permission, and it is removed before the action is
 * dispatched so it cannot sit between the agent and the control it is using.
 */
class PipReviewCard(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager =
        service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager

    private var card: View? = null

    fun show(preview: PipPreview, onAllow: () -> Unit, onSkip: () -> Unit) {
        handler.post {
            removeNow()
            val density = service.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()

            val title = TextView(service).apply {
                text = preview.title
                setTextColor(Color.WHITE)
                textSize = 15f
                maxLines = 3
                maxWidth = service.resources.displayMetrics.widthPixels - (72 * density).toInt()
                ellipsize = TextUtils.TruncateAt.END
            }
            val detail = TextView(service).apply {
                text = preview.detail
                setTextColor(0xFFB9B4C7.toInt())
                textSize = 12f
                maxLines = 1
            }
            val allow = TextView(service).apply {
                text = "Allow once"
                setTextColor(0xFF1C1B22.toInt())
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(12), dp(20), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(22).toFloat()
                    setColor(0xFFB9A8F5.toInt())
                }
                isClickable = true
                setOnClickListener { onAllow() }
            }
            val skip = TextView(service).apply {
                text = "Skip"
                setTextColor(0xFFCFCADD.toInt())
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isClickable = true
                setOnClickListener { onSkip() }
            }
            val buttons = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(skip)
                addView(allow)
            }
            val column = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(16), dp(20), dp(12))
                addView(title)
                addView(detail, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) })
                addView(buttons, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) })
                background = GradientDrawable().apply {
                    cornerRadius = dp(22).toFloat()
                    setColor(0xF21C1B22.toInt())
                }
                // A LinearLayout has no maxWidth, so the cap lives on the title
                // and detail text; the buttons are short and never set the width.
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(88)
            }

            runCatching { windowManager.addView(column, params) }
                .onSuccess { card = column }
        }
    }

    fun hide() {
        if (Looper.myLooper() == Looper.getMainLooper()) removeNow() else handler.post { removeNow() }
    }

    private fun removeNow() {
        val view = card ?: return
        card = null
        runCatching { windowManager.removeViewImmediate(view) }
    }
}
