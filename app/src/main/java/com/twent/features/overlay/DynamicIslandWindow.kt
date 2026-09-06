package com.twent.features.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.OnFocusChangeListener
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.twent.R
import com.twent.features.agent.apps.InstalledApp
import com.twent.features.voice.VoiceSessionController
import com.twent.features.voice.VoiceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns the dynamic-island window: a rounded pill pinned just under the status
 * bar / punch-hole cutout. The pill is an EditText (grey hint, real-time
 * transcription while listening) with a paper-plane send button, plus the
 * voice-sound bars at the bottom of the island while the mic is live.
 *
 * App-tagging (Tappy-style): typing '@' in the field opens an installed-app
 * dropdown right under the pill; picking an app inserts its mention token
 * (e.g. "@spotify") and the agent opens that app when the prompt is sent. The
 * dropdown lives INSIDE the island window so tapping it can't trigger the
 * outside-tap dismissal.
 *
 * Plain Android views only — no ComposeView in this window, so the
 * "ViewTreeLifecycleOwner not found" crash class (which killed the old
 * Compose island) cannot occur. The window is focusable so tapping the field
 * pops the on-screen keyboard; taps outside the pill dismiss the assistant
 * ([MotionEvent.ACTION_OUTSIDE], with window-focus loss and taps on the
 * window's own transparent padding as backups — ACTION_OUTSIDE alone is
 * dropped in rare cases, e.g. while the IME is visible).
 */
class DynamicIslandWindow(
    private val context: Context,
    private val controller: VoiceSessionController,
    private val appsProvider: suspend () -> List<InstalledApp>,
) {

    private val wm =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val mentionRegex = Regex("""@([\w.]*)$""")

    private var container: ViewGroup? = null
    private var editText: EditText? = null
    private var barsView: VoiceBarsView? = null
    private var sendButton: ImageButton? = null
    private var resultText: TextView? = null
    private var inputRow: LinearLayout? = null
    private var appList: ListView? = null

    private var mentionApps: List<InstalledApp>? = null
    private var mentionFiltered: List<InstalledApp> = emptyList()
    private var mentionLoading = false
    private var mentionJustPicked = false

    private var applyingState = false

    /**
     * True once the island is in a dismissible post-run state (reply shown or
     * "Ask Follow Up" input). Window-focus loss only dismisses in this state:
     * dismissing on every focus flicker would kill the island while the user
     * is still dictating or while a delegated run brings the chat forward.
     */
    private var dismissOnFocusLoss = false
    private var pillView: FrameLayout? = null

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun show() {
        if (container != null) return

        val edit = EditText(context.applicationContext).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            setHintTextColor(0xFF8E8E93.toInt())
            maxLines = 3
            setPadding(dp(4), 0, dp(4), 0)
            setBackgroundColor(0x00000000)
            setSelectAllOnFocus(false)
            highlightColor = 0x330A84FF
            onFocusChangeListener = OnFocusChangeListener { _, focused ->
                if (focused) {
                    controller.onTextFocused()
                    showKeyboard()
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (applyingState) return
                    val text = s?.toString().orEmpty()
                    controller.onTextChanged(text)
                    updateMentionList(text)
                }
            })
        }
        editText = edit

        val send = ImageButton(context.applicationContext).apply {
            setImageResource(R.drawable.ic_send)
            background = null
            contentDescription = "Send"
            setPadding(dp(10), dp(10), dp(6), dp(10))
            setOnClickListener { controller.send(edit.text?.toString().orEmpty()) }
        }
        sendButton = send

        val inputRow = LinearLayout(context.applicationContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                send,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        this.inputRow = inputRow

        val bars = VoiceBarsView(context.applicationContext)
        barsView = bars

        val column = LinearLayout(context.applicationContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(inputRow)
            addView(
                bars,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)).apply {
                    topMargin = dp(6)
                },
            )
        }

        val result = TextView(context.applicationContext).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT
        }
        resultText = result

        val pill = FrameLayout(context.applicationContext).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat()
                setColor(0xFF1C1C1E.toInt())
            }
            setPadding(dp(16), dp(12), dp(10), dp(12))
            addView(
                column,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                result,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val appList = ListView(context.applicationContext).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xFF1C1C1E.toInt())
            }
            divider = null
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            adapter = mentionAdapter()
            onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ ->
                onAppPicked(pos)
            }
        }
        this.appList = appList

        val newContainer = object : LinearLayout(context.applicationContext) {
            private val tmpRect = android.graphics.Rect()

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    controller.stop()
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    // Taps on the window's own transparent padding are INSIDE
                    // the window bounds, so ACTION_OUTSIDE never fires for
                    // them — yet there is no pill child to consume them. Treat
                    // any press outside the pill as an outside tap. The
                    // @-mention dropdown lives inside this window by design,
                    // so presses on it must NOT dismiss.
                    val pill = pillView
                    if (pill != null && pill.visibility == View.VISIBLE) {
                        pill.getGlobalVisibleRect(tmpRect)
                        if (!tmpRect.contains(event.rawX.toInt(), event.rawY.toInt())) {
                            val list = appList
                            if (list != null && list.visibility == View.VISIBLE) {
                                list.getGlobalVisibleRect(tmpRect)
                                if (tmpRect.contains(event.rawX.toInt(), event.rawY.toInt())) {
                                    return super.dispatchTouchEvent(event)
                                }
                            }
                            controller.stop()
                            return true
                        }
                    }
                }
                return super.dispatchTouchEvent(event)
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                // Backup for OEMs/cases where ACTION_OUTSIDE is never
                // delivered (IME visible eating the first outside tap,
                // taps on system UI / another overlay window): losing window
                // focus means the user tapped away from the island.
                if (!hasWindowFocus && dismissOnFocusLoss) controller.stop()
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x00000000)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isFocusable = true
            isFocusableInTouchMode = true
            addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                appList,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240)).apply {
                    topMargin = dp(8)
                },
            )
        }
        pillView = pill

        runCatching { wm.addView(newContainer, islandLayoutParams()) }.onSuccess {
            container = newContainer
            // Keep focus off the EditText until the user taps it: auto-focus would
            // fire onTextFocused() (which stops listening) right after long-press.
            newContainer.post { if (newContainer.isAttachedToWindow) newContainer.requestFocus() }
            update(VoiceState.Input(hint = VoiceState.HINT_WAKE))
        }
    }

    fun hide() {
        container?.let { c -> runCatching { wm.removeView(c) } }
        container = null
        pillView = null
        dismissOnFocusLoss = false
        editText = null
        barsView = null
        sendButton = null
        resultText = null
        inputRow = null
        appList = null
        mentionJustPicked = false
    }

    fun update(state: VoiceState) {
        val edit = editText ?: return
        val bars = barsView ?: return
        val send = sendButton ?: return
        val result = resultText ?: return
        val row = inputRow ?: return

        when (state) {
            is VoiceState.Input -> {
                // Follow-up mode (mic off) is dismissible via focus loss; the
                // initial wake input keeps the old ACTION_OUTSIDE-only
                // behaviour so IME/focus flicker can't kill dictation early.
                dismissOnFocusLoss = !state.listening
                if (!state.listening) hideKeyboard()
                result.visibility = View.GONE
                row.visibility = View.VISIBLE
                bars.visibility = if (state.listening) View.VISIBLE else View.GONE
                edit.hint = state.hint
                if (!edit.isFocused && edit.text?.toString() != state.text) {
                    applyingState = true
                    try {
                        edit.setText(state.text)
                        edit.setSelection(state.text.length)
                    } finally {
                        applyingState = false
                    }
                }
                val enabled = state.text.isNotBlank()
                send.isEnabled = enabled
                send.imageTintList = ColorStateList.valueOf(
                    if (enabled) 0xFF0A84FF.toInt() else 0xFF48484A.toInt(),
                )
            }
            is VoiceState.Result -> {
                dismissOnFocusLoss = true
                hideKeyboard()
                row.visibility = View.GONE
                bars.visibility = View.GONE
                result.visibility = View.VISIBLE
                // The overlay agent's final reply is markdown. The island is a
                // plain TextView (no Compose), so render the markdown to a
                // Spanned here — raw asterisks/brackets must never reach the user.
                result.text = MarkdownToSpannable.render(state.text)
                appList?.visibility = View.GONE
            }
            else -> Unit
        }
    }

    fun setVoiceLevel(level: Float) {
        barsView?.setLevel(level)
    }

    // ---- app @-mention dropdown ----------------------------------------------

    /** Shows the installed-app picker while the user is typing a trailing @token. */
    private fun updateMentionList(text: String) {
        val list = appList ?: return
        if (mentionJustPicked) {
            mentionJustPicked = false
            list.visibility = View.GONE
            return
        }
        val match = mentionRegex.find(text) ?: run {
            list.visibility = View.GONE
            return
        }
        list.visibility = View.VISIBLE

        if (mentionApps == null) {
            if (!mentionLoading) {
                mentionLoading = true
                appScope.launch {
                    runCatching { appsProvider() }
                        .onSuccess { loaded ->
                            mentionApps = loaded
                            mentionLoading = false
                            val current = editText?.text?.toString().orEmpty()
                            if (mentionRegex.containsMatchIn(current)) {
                                filterMentions(current)
                            }
                        }
                        .onFailure { mentionLoading = false }
                }
            }
            return
        }
        filterMentions(text)
    }

    private fun filterMentions(text: String) {
        val match = mentionRegex.find(text) ?: return
        val token = match.groupValues.getOrElse(1) { "" }.lowercase()
        val apps = mentionApps.orEmpty()
        mentionFiltered = if (token.isEmpty()) {
            apps.take(60)
        } else {
            apps.filter {
                it.label.contains(token, ignoreCase = true) ||
                    it.mentionToken.contains(token, ignoreCase = true) ||
                    it.packageName.contains(token, ignoreCase = true)
            }.take(60)
        }
        // A dotted token (e.g. "@google.com") is a website/URL tag, not an app
        // pick — hide the dropdown instead of showing an empty app list.
        if (mentionFiltered.isEmpty() && token.contains('.')) {
            appList?.visibility = View.GONE
            return
        }
        (appList?.adapter as? BaseAdapter)?.notifyDataSetChanged()
    }

    private fun onAppPicked(pos: Int) {
        val edit = editText ?: return
        val app = mentionFiltered.getOrNull(pos) ?: return
        val text = edit.text?.toString().orEmpty()
        val match = mentionRegex.find(text) ?: return
        val token = app.mentionToken
            .takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '.' } }
            ?: app.packageName
        val newText = text.substring(0, match.range.first) + "@" + token
        mentionJustPicked = true
        edit.setText(newText)
        edit.setSelection(newText.length)
        // setText fires the watcher → controller.onTextChanged() (stops listening);
        // the mentionJustPicked flag hides the dropdown before it can re-open.
    }

    private fun mentionAdapter(): BaseAdapter = object : BaseAdapter() {
        override fun getCount(): Int = mentionFiltered.size
        override fun getItem(pos: Int): Any = mentionFiltered[pos]
        override fun getItemId(pos: Int): Long = pos.toLong()
        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val tv = convertView as? TextView ?: TextView(context.applicationContext).apply {
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 15f
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            tv.text = mentionFiltered.getOrNull(pos)?.label ?: ""
            return tv
        }
    }

    private fun showKeyboard() {
        val edit = editText ?: return
        edit.requestFocus()
        runCatching {
            val ime = context.applicationContext
                .getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            ime.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /**
     * Drops the IME and moves focus off the field when the island stops
     * accepting typing (reply shown / "Ask Follow Up"). A visible keyboard
     * eats the first outside tap on many OEMs, so ACTION_OUTSIDE never
     * reaches the island and it looks stuck until the second tap.
     */
    private fun hideKeyboard() {
        val edit = editText ?: return
        runCatching {
            val ime = context.applicationContext
                .getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            ime.hideSoftInputFromWindow(edit.windowToken, 0)
        }
        edit.clearFocus()
        container?.takeIf { it.isAttachedToWindow }?.requestFocus()
    }

    private fun islandLayoutParams(): WindowManager.LayoutParams {
        val top = topInset()
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = top
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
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