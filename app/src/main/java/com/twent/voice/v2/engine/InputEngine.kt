package com.twent.voice.v2.engine

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * NeuralBridge-style InputEngine.
 * Multi-strategy text input: ACTION_SET_TEXT → clipboard paste fallback.
 */
class InputEngine(
    private val accessibilityService: AccessibilityService
) {
    companion object {
        private const val TAG = "InputEngine"
        private const val MAX_TEXT_LENGTH = 10000
    }

    private val clipboardManager: ClipboardManager by lazy {
        accessibilityService.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    fun inputText(
        element: AccessibilityNodeInfo,
        text: String,
        append: Boolean = false
    ): Boolean {
        if (text.length > MAX_TEXT_LENGTH) {
            Log.e(TAG, "Text length ${text.length} exceeds max $MAX_TEXT_LENGTH")
            return false
        }

        if (!element.isFocused) {
            element.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            element.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }

        // Strategy 1: ACTION_SET_TEXT
        if (element.isAccessibilityFocused || element.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            val arguments = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    if (append && element.text != null) "${element.text}$text" else text
                )
            }
            if (element.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
                Log.d(TAG, "Text set via ACTION_SET_TEXT")
                return true
            }
        }

        // Strategy 2: Clipboard paste fallback
        Log.w(TAG, "ACTION_SET_TEXT failed, falling back to clipboard paste")
        return inputViaClipboard(element, text, append)
    }

    private fun inputViaClipboard(
        element: AccessibilityNodeInfo,
        text: String,
        append: Boolean
    ): Boolean {
        if (!append) {
            element.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val existingText = element.text
            if (existingText != null) {
                val args = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existingText.length)
                }
                element.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
            }
        }

        val clip = ClipData.newPlainText("", text)
        clipboardManager.setPrimaryClip(clip)

        val pasted = element.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (pasted) {
            Log.d(TAG, "Text pasted successfully")
            return true
        }

        Log.w(TAG, "Failed to paste text")
        return false
    }

    fun pressKey(keyName: String, focusedNode: AccessibilityNodeInfo?): Boolean {
        Log.d(TAG, "Pressing key: $keyName")
        val key = keyName.lowercase()

        // Enter via ACTION_IME_ENTER (API 30+)
        if (key == "enter" && focusedNode != null) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                if (focusedNode.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                    )) {
                    Log.d(TAG, "Enter pressed via ACTION_IME_ENTER")
                    return true
                }
            }
            val currentText = focusedNode.text?.toString() ?: ""
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    "$currentText\n"
                )
            }
            if (focusedNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                Log.d(TAG, "Enter simulated via newline append")
                return true
            }
        }

        // Delete/Backspace via text truncation
        if ((key == "delete" || key == "backspace") && focusedNode != null) {
            val currentText = focusedNode.text?.toString() ?: ""
            if (currentText.isNotEmpty()) {
                val newText = currentText.dropLast(1)
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        newText
                    )
                }
                if (focusedNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    Log.d(TAG, "Delete performed via ACTION_SET_TEXT")
                    return true
                }
            } else {
                Log.d(TAG, "Nothing to delete")
                return true
            }
        }

        // Clipboard actions
        if (focusedNode != null) {
            val clipAction = when (key) {
                "select_all" -> {
                    val text = focusedNode.text?.toString()
                    if (text != null) {
                        val args = Bundle().apply {
                            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length)
                        }
                        focusedNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
                    } else false
                }
                "cut" -> focusedNode.performAction(AccessibilityNodeInfo.ACTION_CUT)
                "copy" -> focusedNode.performAction(AccessibilityNodeInfo.ACTION_COPY)
                "paste" -> focusedNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                else -> null
            }
            if (clipAction != null) {
                Log.d(TAG, "Clipboard action '$key': $clipAction")
                return clipAction
            }
        }

        // Escape -> GLOBAL_ACTION_BACK
        if (key == "escape") {
            val result = accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            Log.d(TAG, "Escape via GLOBAL_ACTION_BACK: $result")
            return result
        }

        // Tab -> move focus
        if (key == "tab" && focusedNode != null) {
            if (focusedNode.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)) {
                val parent = focusedNode.parent
                if (parent != null) {
                    var foundCurrent = false
                    for (i in 0 until parent.childCount) {
                        val child = parent.getChild(i)
                        if (child != null) {
                            if (foundCurrent && child.isFocusable) {
                                val result = child.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                                @Suppress("DEPRECATION") child.recycle()
                                @Suppress("DEPRECATION") parent.recycle()
                                return result
                            }
                            if (child == focusedNode) foundCurrent = true
                            @Suppress("DEPRECATION") child.recycle()
                        }
                    }
                    @Suppress("DEPRECATION") parent.recycle()
                }
            }
            Log.w(TAG, "Tab: could not find next focusable element")
            return false
        }

        // Space -> type a space
        if (key == "space" && focusedNode != null) {
            val currentText = focusedNode.text?.toString() ?: ""
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    "$currentText "
                )
            }
            if (focusedNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                Log.d(TAG, "Space inserted via ACTION_SET_TEXT")
                return true
            }
        }

        Log.w(TAG, "Key '$keyName' not supported via accessibility actions")
        return false
    }

    fun getClipboardText(): String? {
        val clip = clipboardManager.primaryClip
        if (clip != null && clip.itemCount > 0) {
            return clip.getItemAt(0).text?.toString()
        }
        return null
    }

    fun setClipboardText(text: String) {
        val clip = ClipData.newPlainText("", text)
        clipboardManager.setPrimaryClip(clip)
        Log.d(TAG, "Clipboard set: ${text.length} chars")
    }
}
