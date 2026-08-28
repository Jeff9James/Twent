package com.twent.features.agent

import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * Minimal agent input method used only as an opt-in, transient typing substrate
 * (see [AgentAccessibilityService.imeTypingEnabled]). It is never a user-facing
 * keyboard: it renders an empty, non-interactive view and exists solely so the
 * agent can call [typeViaIme] to inject text through the real IME pipeline —
 * which is the one path that reliably lands text in hostile custom editors
 * (contenteditable, shadow-DOM, CodeMirror) where AccessibilityNodeInfo
 * ACTION_SET_TEXT is silently ignored.
 *
 * Lifecycle is managed by [ImeSwitcher]: it records the user's previous default
 * IME, switches the device keyboard to this service for a single type, then
 * restores the previous IME. Because switching requires WRITE_SECURE_SETTINGS,
 * this whole path is inert unless the device grants it — Twent ships with it
 * OFF and falls back to the SET_TEXT path otherwise.
 */
class AgentInputMethodService : InputMethodService() {

    override fun onCreateInputView(): View = View(this)

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        // Hide any soft UI; the agent drives typing programmatically.
        currentInputConnection?.let { updateInputViewShown() }
    }

    override fun onBindInput(binding: android.view.inputmethod.InputBinding?) {
        super.onBindInput(binding)
        // Surface the live connection so typeViaIme can reach it.
        activeConnection = currentInputConnection
    }

    override fun onUnbindInput() {
        activeConnection = null
        super.onUnbindInput()
    }

    companion object {
        /** The most recently bound input connection, or null if no field focused. */
        @Volatile
        var activeConnection: InputConnection? = null
            private set

        /** True once this service has been bound to a focused editor. */
        fun isConnected(): Boolean = activeConnection != null

        /**
         * Injects [text] through the live IME connection's commitText. Returns
         * true if the text was dispatched. Caller must ensure an editor is
         * focused (the agent taps the field first) and that [switchToIme] has
         * been called so this service owns the connection.
         */
        fun typeViaIme(text: String): Boolean {
            val conn = activeConnection ?: return false
            val ok = conn.commitText(text, text.length)
            return ok
        }
    }
}
