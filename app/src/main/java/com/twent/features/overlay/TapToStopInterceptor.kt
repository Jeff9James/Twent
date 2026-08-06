package com.twent.features.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * Small "Agent working…" pill shown while the agent executes. Tap it to stop
 * the run (req: tap once → stop + "Ask Follow Up"; the island reappears and a
 * second outside tap dismisses it).
 *
 * IMPORTANT — this MUST stay a small WRAP_CONTENT window with FLAG_NOT_TOUCH_MODAL.
 * The accessibility service injects the agent's tap/swipe gestures via
 * dispatchGesture, and the InputDispatcher hit-tests the TOPMOST touchable
 * window at each injected point. The previous implementation was a full-screen
 * (MATCH_PARENT × MATCH_PARENT) touch-capture layer: every gesture the agent
 * dispatched landed on THAT layer instead of the app below — the action never
 * registered, and the layer's own ACTION_DOWN handler cancelled the run.
 * Tappy's proven design is a small pill: touches outside its bounds pass
 * through to the app, so the agent's gestures reach their targets.
 */
class TapToStopInterceptor(private val context: Context) {

    private val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile
    private var view: View? = null

    val isActive: Boolean get() = view != null

    fun enable(onTap: () -> Unit, task: String? = null) {
        disable()
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val pill = TextView(context.applicationContext).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(18), dp(12), dp(18), dp(12))
            text = if (task.isNullOrBlank()) "Agent working…" else task
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#F0201A35"))
            }
            setOnClickListener { onTap() }
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = topInset() + dp(8)
        }
        runCatching { wm.addView(pill, lp) }.onSuccess { view = pill }
    }

    fun disable() {
        view?.let { v -> runCatching { wm.removeView(v) } }
        view = null
    }

    private fun topInset(): Int {
        val cutout = try {
            wm.defaultDisplay.cutout?.safeInsetTop ?: 0
        } catch (_: Exception) {
            0
        }
        val statusBar = try {
            val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) context.resources.getDimensionPixelSize(id) else 0
        } catch (_: Exception) {
            0
        }
        return maxOf(cutout, statusBar)
    }
}
