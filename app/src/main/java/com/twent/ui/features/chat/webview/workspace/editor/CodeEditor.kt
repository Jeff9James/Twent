package com.twent.ui.features.chat.webview.workspace.editor

import android.content.Context
import android.graphics.Point
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import com.twent.ui.components.CustomScaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.twent.ui.features.chat.webview.workspace.editor.completion.CompletionItem
import com.twent.ui.features.chat.webview.workspace.editor.completion.CompletionPopup
import com.twent.ui.features.chat.webview.workspace.editor.theme.getThemeForLanguage

/**
 */
@Composable
fun CodeEditor(
        code: String,
        language: String,
        onCodeChange: (String) -> Unit,
        modifier: Modifier = Modifier,
        readOnly: Boolean = false,
        showLineNumbers: Boolean = true,
        enableCompletion: Boolean = true,
        editorRef: ((NativeCodeEditor) -> Unit)? = null
) {
    val theme = getThemeForLanguage(language)
    
    var showCompletions by remember { mutableStateOf(false) }
    var completionItems by remember { mutableStateOf<List<CompletionItem>>(emptyList()) }
    var completionPrefix by remember { mutableStateOf("") }
    var completionPosition by remember { mutableStateOf(Offset.Zero) }
    var cursorOffset by remember { mutableStateOf(IntOffset.Zero) }
    
    val editorRefState = remember { mutableStateOf<NativeCodeEditor?>(null) }
    
    val density = LocalDensity.current
    
    CustomScaffold(modifier = modifier.fillMaxSize()) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coordinates ->
                                val position = coordinates.positionInRoot()
                                completionPosition = position
                            },
                        factory = { context ->
                            NativeCodeEditor(context).apply {
                                this.layoutParams =
                                        ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                
                                if (enableCompletion) {
                                    setCompletionCallback(object : CodeText.CompletionCallback {
                                        override fun showCompletions(items: List<CompletionItem>, prefix: String) {
                                            showCompletions = true
                                            completionItems = items
                                            completionPrefix = prefix
                                            
                                            val cursorPos = getCursorScreenPosition()
                                            if (cursorPos != null) {
                                                completionPosition = Offset(
                                                    completionPosition.x + cursorPos.x,
                                                    completionPosition.y + cursorPos.y
                                                )
                                            }
                                        }
                                        
                                        override fun hideCompletions() {
                                            showCompletions = false
                                        }
                                        
                                       override fun isCompletionVisible(): Boolean {
                                            return showCompletions
                                        }
                                    })
                                }
                                
                                editorRefState.value = this
                                editorRef?.invoke(this)
                            }
                        },
                        update = { view ->
                            view.setLanguage(language)
                            view.isEnabled = !readOnly

                            view.setOnTextChangedListener { newText ->
                                if (newText != code) {
                                    onCodeChange(newText)
                                }
                            }

                            if (view.getText() != code) {
                                view.setText(code, true)
                            }
                        }
                )
                
                if (showCompletions && completionItems.isNotEmpty()) {
                    val density = LocalDensity.current
                    val popupOffset = with(density) {
                        IntOffset(cursorOffset.x, cursorOffset.y + 4.dp.toPx().toInt())
                    }
                    
                    CompletionPopup(
                        completionItems = completionItems,
                        onItemSelected = { item ->
                            editorRefState.value?.applyCompletion(item)
                            showCompletions = false
                        },
                        onDismissRequest = {
                            showCompletions = false
                        },
                        offset = popupOffset
                    )
                }
            }
            
            Surface(
                modifier = Modifier.fillMaxWidth().height(40.dp), // smallhigh
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 4.dp
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), // usingbetween
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val symbols = listOf(
                        "{", "}", "(", ")", "[", "]", "=", ".", ",", ";", ":",
                        "\"", "'", "+", "-", "*", "/", "_", "<", ">", "&", "|",
                        "!", "?"
                    )
                    
                    items(symbols) { symbol ->
                        SymbolButton(symbol = symbol) {
                            editorRefState.value?.insertSymbol(symbol)
                        }
                    }
                }
            }
        }
    }
}

/**
 */
@Composable
private fun SymbolButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp) // smallperlargesmall
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

class NativeCodeEditor : ViewGroup {
    private val codePane: CodePane

    private var onTextChangedListener: ((String) -> Unit)? = null

    constructor(context: Context) : super(context) {
        codePane = CodePane(context)
        init()
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        codePane = CodePane(context, attrs)
        init()
    }

    private fun init() {
        addView(codePane)

        codePane.getCodeText()
                .addTextChangedListener(
                        object : android.text.TextWatcher {
                            override fun beforeTextChanged(
                                    s: CharSequence?,
                                    start: Int,
                                    count: Int,
                                    after: Int
                            ) {}

                            override fun onTextChanged(
                                    s: CharSequence?,
                                    start: Int,
                                    before: Int,
                                    count: Int
                            ) {}

                            override fun afterTextChanged(s: android.text.Editable?) {
                                onTextChangedListener?.invoke(s?.toString() ?: "")
                            }
                        }
                )
    }

    fun setOnTextChangedListener(listener: (String) -> Unit) {
        onTextChangedListener = listener
    }

    fun setLanguage(language: String) {
        codePane.setLanguage(language)
    }

    fun setText(text: String, fromUpdate: Boolean = false) {
        val codeText = codePane.getCodeText()
        if (fromUpdate) {
            codeText.ignoreNextChange()
        }
        codeText.setText(text)
        
        if (fromUpdate) {
            codeText.triggerParse()
        }
    }

    /** gettextcontent */
    fun getText(): String {
        return codePane.getCodeText().text.toString()
    }
    
    fun setCompletionCallback(callback: CodeText.CompletionCallback) {
        codePane.getCodeText().completionCallback = callback
    }
    
    fun applyCompletion(item: CompletionItem) {
        codePane.getCodeText().applyCompletion(item)
    }
    
    fun undo() {
        val codeText = codePane.getCodeText()
        codeText.undo()
    }
    
    fun redo() {
        val codeText = codePane.getCodeText()
        codeText.redo()
    }
    
    fun insertSymbol(symbol: String) {
        val codeText = codePane.getCodeText()
        val start = codeText.selectionStart
        
        if (start != -1) {
            codeText.insertTextProgrammatically(start, symbol)
            codeText.setSelection(start + symbol.length)
        }
    }

    /**
     */
    fun replaceAllText(newText: String) {
        codePane.getCodeText().replaceAllText(newText)
    }
    
    fun getCursorScreenPosition(): Point? {
        val codeText = codePane.getCodeText()
        val layout = codeText.layout ?: return null
        
        val line = layout.getLineForOffset(codeText.selectionStart)
        val baseline = layout.getLineBaseline(line)
        val ascent = layout.getLineAscent(line)
        
        val x = layout.getPrimaryHorizontal(codeText.selectionStart)
        val y = baseline + ascent
        
        val scrollX = codePane.scrollX
        val scrollY = codePane.scrollY
        
        return Point((x - scrollX).toInt(), (y - scrollY).toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)

        codePane.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        )

        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        codePane.layout(0, 0, r - l, b - t)
    }
}
