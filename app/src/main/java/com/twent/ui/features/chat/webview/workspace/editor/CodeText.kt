package com.twent.ui.features.chat.webview.workspace.editor

import android.content.Context
import android.graphics.Canvas
import android.text.Editable
import android.text.Layout
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.util.AttributeSet
import com.twent.util.AppLogger
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.twent.ui.features.chat.webview.workspace.editor.completion.CompletionItem
import com.twent.ui.features.chat.webview.workspace.editor.completion.CompletionProviderFactory
import android.text.TextUtils

/**
 */
private data class Edit(val type: EditType, val text: String, val start: Int)

private enum class EditType {
    INSERT,
    DELETE
}

/**
 */
class CodeText : ColorsText {
    private lateinit var codeParser: CodeParser
    
    private var currentLanguage = "text"
    
    private val undoHistory = mutableListOf<Edit>()
    private val redoHistory = mutableListOf<Edit>()
    private var isUndoingOrRedoing = false
    private var ignoreNextChange = false
    
    private var completionProvider = CompletionProviderFactory.getProvider(currentLanguage)
    private var showingCompletion = false
    private var completionItems = listOf<CompletionItem>()
    private var completionPrefix = ""
    
    var cursorOffset: IntOffset = IntOffset.Zero
    
    interface CompletionCallback {
        fun showCompletions(items: List<CompletionItem>, prefix: String)
        fun hideCompletions()
        fun isCompletionVisible(): Boolean
    }
    
    var completionCallback: CompletionCallback? = null
    
    private var pWidth = 0
    private var pHeight = 0
    
    fun setPHeight(pHeight: Int) {
        this.pHeight = pHeight
    }
    
    fun getPHeight(): Int {
        return pHeight
    }
    
    fun setPWidth(pWidth: Int) {
        this.pWidth = pWidth
    }
    
    fun getPWidth(): Int {
        return pWidth
    }
    
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        
        updateCompletion()
    }
    
    /**
     */
    fun canUndo(): Boolean {
        return undoHistory.isNotEmpty()
    }
    
    /**
     */
    fun undo() {
        if (undoHistory.isEmpty() || isUndoingOrRedoing) return
        
        isUndoingOrRedoing = true
        val edit = undoHistory.removeAt(undoHistory.size - 1)
        
        when (edit.type) {
            EditType.INSERT -> {
                text?.let { editable ->
                    val end = edit.start + edit.text.length
                    if (end <= editable.length) {
                        editable.delete(edit.start, end)
                    }
                }
                Selection.setSelection(text, edit.start)
            }
            EditType.DELETE -> {
                text?.insert(edit.start, edit.text)
                Selection.setSelection(text, edit.start + edit.text.length)
            }
        }
        
        redoHistory.add(edit)
        isUndoingOrRedoing = false
    }
    
    /**
     */
    fun canRedo(): Boolean {
        return redoHistory.isNotEmpty()
    }
    
    /**
     */
    fun redo() {
        if (redoHistory.isEmpty() || isUndoingOrRedoing) return
        
        isUndoingOrRedoing = true
        val edit = redoHistory.removeAt(redoHistory.size - 1)
        
        when (edit.type) {
            EditType.INSERT -> {
                text?.insert(edit.start, edit.text)
                Selection.setSelection(text, edit.start + edit.text.length)
            }
            EditType.DELETE -> {
                text?.let { editable ->
                    val end = edit.start + edit.text.length
                    if (end <= editable.length) {
                        editable.delete(edit.start, end)
                    }
                }
                Selection.setSelection(text, edit.start)
            }
        }
        
        undoHistory.add(edit)
        isUndoingOrRedoing = false
    }
    
    /**
     */
    fun ignoreNextChange() {
        ignoreNextChange = true
    }
    
    /**
     */
    fun insertTextProgrammatically(start: Int, text: String) {
        if (isUndoingOrRedoing) return
        
        ignoreNextChange = true
        
        val edit = Edit(EditType.INSERT, text, start)
        undoHistory.add(edit)
        
        this.text?.insert(start, text)
        
        redoHistory.clear()
    }

    /**
     */
    fun replaceAllText(newText: String) {
        val oldText = text.toString()
        if (oldText == newText) return

        isUndoingOrRedoing = true

        undoHistory.add(Edit(EditType.DELETE, oldText, 0))
        undoHistory.add(Edit(EditType.INSERT, newText, 0))

        text?.replace(0, oldText.length, newText)

        redoHistory.clear()

        // unlock
        isUndoingOrRedoing = false
    }

    /**
     */
    private fun onCompletionRequest(items: List<CompletionItem>) {
        if (items.isNotEmpty()) {
            showingCompletion = true
            completionItems = items
            completionCallback?.showCompletions(items, completionPrefix)
        } else {
            hideCompletion()
        }
    }
    
    /**
     */
    private fun updateCompletion() {
        if (completionProvider == null) {
            onCompletionRequest(emptyList())
            return
        }
        
        val cursorPosition = selectionStart
        val editable = text ?: return
        
        completionPrefix = completionProvider!!.getPrefix(editable, cursorPosition)
        
        if (completionProvider?.shouldShowCompletion(editable, cursorPosition) == true) {
            val items = completionProvider!!.getCompletionItems(editable, cursorPosition)
            updateCursorOffset()
            onCompletionRequest(items)
        } else {
            onCompletionRequest(emptyList())
        }
    }
    
    /**
     */
    private fun updateCursorOffset() {
        val layout = this.layout ?: return
        val line = layout.getLineForOffset(selectionStart)
        val x = layout.getPrimaryHorizontal(selectionStart).toInt()
        val y = layout.getLineBottom(line) // usingY
        
        val scrollX = this.scrollX
        val scrollY = this.scrollY
        
        cursorOffset = IntOffset(x - scrollX, y - scrollY)
    }
    
    /**
     */
    private fun hideCompletion() {
        if (showingCompletion) {
            showingCompletion = false
            completionCallback?.hideCompletions()
        }
    }
    
    /**
     */
    fun applyCompletion(item: CompletionItem) {
        val start = selectionStart - completionPrefix.length
        val end = selectionStart
        
        if (start >= 0 && end <= text?.length ?: 0) {
            text?.delete(start, end)
            insertTextProgrammatically(start, item.insertText)
        }
        
        hideCompletion()
    }
    
    fun setLanguage(language: String) {
        currentLanguage = language
        codeParser.setLanguage(language)
        completionProvider = CompletionProviderFactory.getProvider(language)
    }

    /**
     */
    fun triggerParse() {
        val textLength = text?.length ?: 0
        if (textLength > 0) {
            codeParser.parse(0, 0, textLength)
        }
    }

    /**
     */
    fun setCheckGrammar(c: GrammarCheck.Check) {
        check = c
    }
    
    override fun getParentWidth(): Int {
        return pWidth
    }
    
    override fun getParentHeight(): Int {
        return pHeight
    }
    
    constructor(context: Context) : super(context) {
        init()
    }
    
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init()
    }
    
    private fun init() {
        codeParser = CodeParser(this)
        
        addTextChangedListener(object : TextWatcher {
            var deletedText: String? = null
            var insertedText: String? = null
            var insertionStart: Int = 0
            
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                if (isUndoingOrRedoing || ignoreNextChange) return
                
                deletedText = s.subSequence(start, start + count).toString()
                insertionStart = start
            }
            
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (isUndoingOrRedoing || ignoreNextChange) return
                
                insertedText = s.subSequence(start, start + count).toString()
                
                // parsecode
                codeParser.parse(start, before, count)
                
                updateCompletion()
            }
            
            override fun afterTextChanged(s: Editable) {
                if (isUndoingOrRedoing) return
                
                if (ignoreNextChange) {
                    ignoreNextChange = false
                    return
                }
                
                if (deletedText?.isNotEmpty() == true) {
                    undoHistory.add(Edit(EditType.DELETE, deletedText!!, insertionStart))
                }
                
                if (insertedText?.isNotEmpty() == true) {
                    undoHistory.add(Edit(EditType.INSERT, insertedText!!, insertionStart))
                }
                
                if (deletedText?.isNotEmpty() == true || insertedText?.isNotEmpty() == true) {
                    redoHistory.clear()
                }
                
                deletedText = null
                insertedText = null
            }
        })
    }
    
    private var drawUseTimeCount: Long = 0
    private var lastEnterTime: Long = 0
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
    }
    
    /**
     */
    private var defaultDeviceId = -1000
    
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (completionCallback?.isCompletionVisible() == true) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_TAB -> {
                    return true
                }
                KeyEvent.KEYCODE_ESCAPE -> {
                    hideCompletion()
                    return true
                }
            }
        }
        
        // processdeviceID
        val deviceId = event.deviceId
        if (defaultDeviceId == -1000) {
            defaultDeviceId = deviceId
        } else {
            if (defaultDeviceId == -1) {
                if (deviceId != defaultDeviceId) {
                    defaultDeviceId = deviceId
                    return true
                }
            }
        }
        
        if (deviceId != defaultDeviceId) {
            return true
        }
        
        // processTabkey
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            val start = selectionStart
            val end = selectionEnd
            if (start == end) {
                text?.insert(start, "    ")
            }
            return true
        }
        
        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            lastEnterTime = System.currentTimeMillis()
            val layout = layout
            if (layout == null) {
                return true
            }
            val start = selectionStart
            val end = selectionEnd
            if (start == end) {
                val line = layout.getLineForOffset(start)
                val startPos = layout.getLineStart(line)
                var space = ""
                for (i in startPos until (text?.length ?: 0)) {
                    if (text?.get(i) == ' ') {
                        space += " "
                    } else {
                        break
                    }
                }
                text?.insert(start, "\n$space")
                if (start > 0) {
                    val c = text?.get(start - 1)
                    if (c == '{' || c == '[' || c == '(') {
                        val newStart = selectionStart
                        text?.insert(newStart, "    ")
                        val afterIndentStart = selectionStart
                        text?.insert(afterIndentStart, "\n$space")
                        setSelection(afterIndentStart)
                    }
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}