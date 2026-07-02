package com.twent.ui.features.chat.webview.workspace.editor

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import com.twent.R
import java.util.*

/**
 */
class PerformEdit(private val editText: EditText) {
    private var index = 0
    private val history = Stack<Action>()
    // resumestack
    private val historyBack = Stack<Action>()

    var alreadyWrite = false

    private var editable: Editable = editText.text
    private var flag = false
    private var hasWriter = false

    init {
        val context = editText.context
        check(editText, context.getString(R.string.perform_edit_edittext_empty))
    }
    
    /**
     */
    protected open fun onEditableChanged(s: Editable) {}
    
    /**
     */
    protected open fun onTextChanged(s: Editable) {
        alreadyWrite = true
    }
    
    /**
     */
    fun clearHistory() {
        history.clear()
        historyBack.clear()
    }
    
    /**
     */
    fun canUndo(): Boolean {
        return !history.empty()
    }
    
    /**
     */
    fun lock() {
        flag = true
    }
    
    /**
     */
    fun unlock() {
        flag = false
    }
    
    /**
     */
    fun undo() {
        if (history.empty()) return
        flag = true
        val action = history.pop()
        historyBack.push(action)
        if (action.isAdd) {
            editable.delete(action.startCursor, action.startCursor + action.actionTarget.length)
            editText.setSelection(action.startCursor, action.startCursor)
        } else {
            editable.insert(action.startCursor, action.actionTarget)
            if (action.endCursor == action.startCursor) {
                editText.setSelection(action.startCursor + action.actionTarget.length)
            } else {
                editText.setSelection(action.startCursor, action.endCursor)
            }
        }
        flag = false
        if (!history.empty() && history.peek().index == action.index) {
            undo()
        }
    }
    
    /**
     */
    fun canRedo(): Boolean {
        return !historyBack.empty()
    }
    
    /**
     */
    fun redo() {
        if (historyBack.empty()) return
        flag = true
        val action = historyBack.pop()
        history.push(action)
        if (action.isAdd) {
            // resumeadd
            editable.insert(action.startCursor, action.actionTarget)
            if (action.endCursor == action.startCursor) {
                editText.setSelection(action.startCursor + action.actionTarget.length)
            } else {
                editText.setSelection(action.startCursor, action.endCursor)
            }
        } else {
            // resumedelete
            editable.delete(action.startCursor, action.startCursor + action.actionTarget.length)
            editText.setSelection(action.startCursor, action.startCursor)
        }
        flag = false
        if (!historyBack.empty() && historyBack.peek().index == action.index) {
            redo()
        }
    }
    
    /**
     */
    fun setDefaultText(text: CharSequence) {
        clearHistory()
        flag = true
        editable.replace(0, editable.length, text)
        flag = false
        if (!hasWriter) {
            editText.addTextChangedListener(Watcher())
            hasWriter = true
        }
        alreadyWrite = false
    }
    
    /**
     */
    fun setDefaultTextBuilderStart() {
        flag = true
    }
    
    /**
     */
    fun setDefaultTextBuilder(text: CharSequence) {
        editable.append(text)
    }
    
    /**
     */
    fun setDefaultTextBuilderEnd() {
        flag = false
        clearHistory()
        if (!hasWriter) {
            editText.addTextChangedListener(Watcher())
            hasWriter = true
        }
        alreadyWrite = false
    }
    
    /**
     * textlistener
     */
    private inner class Watcher : TextWatcher {
        /**
         */
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            if (flag) return
            val end = start + count
            if (end > start && end <= s.length) {
                val charSequence = s.subSequence(start, end)
                if (charSequence.isNotEmpty()) {
                    val action = Action(charSequence, start, false)
                    if (count > 1) {
                        action.setSelectCount(count)
                    } else if (count == 1 && count == after) {
                        action.setSelectCount(count)
                    }
                    history.push(action)
                    historyBack.clear()
                    action.updateIndex(++index)
                }
            }
        }
        
        /**
         */
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
            if (flag) return
            val end = start + count
            if (end > start) {
                val charSequence = s.subSequence(start, end)
                if (charSequence.isNotEmpty()) {
                    val action = Action(charSequence, start, true)
                    history.push(action)
                    historyBack.clear()
                    if (before > 0) {
                        action.updateIndex(index)
                    } else {
                        action.updateIndex(++index)
                    }
                }
            }
        }
        
        /**
         */
        override fun afterTextChanged(s: Editable) {
            if (flag) return
            if (s !== editable) {
                editable = s
                onEditableChanged(s)
            }
            this@PerformEdit.onTextChanged(s)
        }
    }
    
    /**
     * editaction
     */
    private inner class Action(
        val actionTarget: CharSequence,
        val startCursor: Int,
        val isAdd: Boolean
    ) {
        var endCursor = startCursor
        var index = 0
        
        /**
         */
        fun setSelectCount(count: Int) {
            endCursor += count
        }
        
        /**
         */
        fun updateIndex(newIndex: Int) {
            this.index = newIndex
        }
    }
    
    companion object {
        /**
         */
        private fun check(o: Any?, message: String) {
            if (o == null) throw IllegalStateException(message)
        }
    }
} 