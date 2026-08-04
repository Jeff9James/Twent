package com.twent.features.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewTreeLifecycleOwner

/**
 * Owns the window that renders [DynamicIslandContent] — a rounded pill pinned
 * just under the status bar / punch-hole cutout. Taps outside it dismiss the
 * assistant; focusing the text field lifts
 * [WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE] so the on-screen keyboard
 * appears (typing then stops listening — handled by the ViewModel).
 *
 * The pill is a ComposeView inside a touch-wrapper container: the container
 * only intercepts [MotionEvent.ACTION_OUTSIDE] (so taps outside dismiss),
 * while touches on the Compose area pass through to the composable unchanged.
 */
class DynamicIslandWindow(
    private val context: Context,
    private val viewModel: OverlayAgentViewModel,
) {

    private val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var container: ViewGroup? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    fun show() {
        if (container != null) return
        val newCompose = ComposeView(context.applicationContext).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setContent {
                val state by viewModel.state.collectAsState()
                val level by viewModel.voiceLevel.collectAsState()
                DynamicIslandContent(
                    state = state,
                    voiceLevel = level,
                    onTextChanged = viewModel::onTextChanged,
                    onTextFocused = { viewModel.onTextFocused(); showKeyboard() },
                    onSend = viewModel::send,
                )
            }
        }
        val newContainer = FrameLayout(context.applicationContext).apply {
            setBackgroundColor(0x00000000)
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    viewModel.dismiss()
                    true
                } else {
                    false
                }
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        newContainer.addView(
            newCompose,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Compose needs a LifecycleOwner in the view tree (this is a window,
        // not an Activity) or it crashes on attach with
        // "ViewTreeLifecycleOwner not found".
        val owners = OverlayLifecycleOwner()
        lifecycleOwner = owners
        ViewTreeLifecycleOwner.set(newContainer, owners)

        runCatching { wm.addView(newContainer, islandLayoutParams()) }.onSuccess {
            container = newContainer
            composeView = newCompose
        }
    }

    fun hide() {
        composeView = null
        container?.let { c -> runCatching { wm.removeView(c) } }
        container = null
        lifecycleOwner?.destroy()
        lifecycleOwner = null
    }

    fun showKeyboard() {
        val target = composeView ?: container ?: return
        container?.layoutParams?.let { lp ->
            if (lp is WindowManager.LayoutParams) {
                lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                runCatching { wm.updateViewLayout(target, lp) }
            }
        }
        target.requestFocus()
        runCatching {
            val ime = context.applicationContext
                .getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            ime.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun islandLayoutParams(): WindowManager.LayoutParams {
        val top = topInset()
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = top
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
        }
    }

    /** Pins the island just under the status bar / punch-hole cutout. */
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
        val inset = maxOf(cutout, statusBar)
        val pad = (8 * context.resources.displayMetrics.density).toInt()
        return inset + pad
    }
}