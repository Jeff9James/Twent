package com.twent.features.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Full-screen transparent tap-capture layer shown while the agent is working.
 * One tap anywhere stops the running task (req: tap once → stop + "Ask Follow
 * Up"; the island reappears and a second outside tap dismisses it).
 *
 * Uses TYPE_APPLICATION_OVERLAY (Twent holds SYSTEM_ALERT_WINDOW) and is hidden
 * from the accessibility tree so ScreenObserver doesn't pick it up as an app
 * element.
 */
class TapToStopInterceptor(private val context: Context) {

    private val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile
    private var view: View? = null

    val isActive: Boolean get() = view != null

    fun enable(onTap: () -> Unit) {
        disable()
        val v = View(context.applicationContext).apply {
            setBackgroundColor(0x00000000)
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    onTap()
                    true
                } else {
                    false
                }
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        runCatching { wm.addView(v, lp) }.onSuccess { view = v }
    }

    fun disable() {
        view?.let { v -> runCatching { wm.removeView(v) } }
        view = null
    }
}