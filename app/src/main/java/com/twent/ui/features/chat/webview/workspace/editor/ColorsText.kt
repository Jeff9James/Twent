package com.twent.ui.features.chat.webview.workspace.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.HashMap
import com.twent.util.AppLogger

/**
 */
open class ColorsText : AppCompatEditText {
    companion object {
        const val TAG = "ColorsText_DEBUG"
    }
    private val colorLock = Any()
    
    private var codeColors: IntArray? = null
    
    private var scrollView: View? = null
    
    private var mMaxLineNumber = 0
    
    private var mNumberPadding = 0
    private var mTextPadding = 0
    private var mLineNumberBgStrokeWidth = 0
    
    private var defaultTextColor = 0xffffffff.toInt()
    private var lineNumberColor = 0x99ffffff.toInt()
    private var lineNumberBackgroundColor = 0x99ffffff.toInt()
    private var lineNumberSplitColor = 0x99ffffff.toInt()
    private var lineNumberSplitWidth = 1
    private var cursorColor = 0xffffffff.toInt()
    private var selectBackgroundColor = 0x33ffffff.toInt()
    
    private var rangDraw = false
    private var lastLineRang: IntArray? = null
    
    protected var check: GrammarCheck.Check = object : GrammarCheck.Check {
        override fun publicTest(msg: String) {}
        override fun getError(): GrammarCheck.ShowError? = null
        override fun prepare(complete: Boolean) {}
        override fun setPaint(s: String, fontWidths: Float, mPaint: Paint) {}
        override fun nextLine(xOffset: Float, lbaseline: Float) {}
    }
    
    private val delay = TimeDelayer(200)
    
    private var errorShow: GrammarCheck.ShowError? = null
    private var errorShowSafe: GrammarCheck.ShowError? = null
    
    // JSONpath
    var jsonPath: String? = null
    
    private var textSize = 0f
    private var lineNumMap: Map<Int, String>? = null
    
    protected var fixedHeight = 0
    protected var fixedWidth = 0
    
    private var lineCountCache = 0
    private var visualFirstLine = 0
    private var visualLastLine = 0
    private var mlineCountCache = 0
    
    /**
     * settingserrorshow
     */
    fun setErrorShow(errorShow: GrammarCheck.ShowError?) {
        this.errorShow = errorShow
    }
    
    /**
     * geterrorshow
     */
    fun getErrorShow(): GrammarCheck.ShowError? {
        return errorShow
    }
    
    /**
     */
    fun setLineNumberColor(lineNumberColor: Int) {
        this.lineNumberColor = lineNumberColor
    }
    
    /**
     */
    fun setLineNumberBackgroundColor(lineNumberBackgroundColor: Int) {
        this.lineNumberBackgroundColor = lineNumberBackgroundColor
    }
    
    /**
     */
    fun setLineNumberSplitColor(lineNumberSplitColor: Int) {
        this.lineNumberSplitColor = lineNumberSplitColor
    }
    
    /**
     */
    fun setSelectBackgroundColor(selectBackgroundColor: Int) {
        this.selectBackgroundColor = selectBackgroundColor
    }
    
    /**
     */
    fun setDefaultTextColor(defaultTextColor: Int) {
        this.defaultTextColor = defaultTextColor
    }
    
    /**
     */
    fun removeRangDraw() {
        rangDraw = false
    }
    
    /**
     */
    fun addRangDraw() {
        rangDraw = true
    }
    
    constructor(context: Context) : super(context) {
        init()
    }
    
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init()
    }
    
    /**
     */
    fun setCursorColor(cursorColor: Int) {
        this.cursorColor = cursorColor
    }
    
    private fun init() {
        mNumberPadding = DpiUtils.dip2px(context, 5f)
        mTextPadding = DpiUtils.dip2px(context, 4f)
        mLineNumberBgStrokeWidth = DpiUtils.dip2px(context, 2f)
        
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        layoutParams = params
        gravity = Gravity.START
        
        setBackgroundColor(Color.TRANSPARENT)
        
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
        
        setTextColor(Color.TRANSPARENT)
        setTypeface(Typeface.MONOSPACE)
        setPadding(
            0,
            DpiUtils.dip2px(context, 2f),
            DpiUtils.dip2px(context, 8f),
            DpiUtils.dip2px(context, 48f)
        )
        
        setHorizontallyScrolling(false)
    }
    
    /**
     */
    fun getLineNumbers(): Map<Int, String> {
        if (lineNumMap != null && lineCount == mlineCountCache) {
            return lineNumMap!!
        } else {
            mlineCountCache = lineCountCache
            val maps = HashMap<Int, String>()
            val layout = layout
            if (layout == null) {
                return maps
            }
            var lineNumber = 1
            maps[0] = lineNumber.toString()
            val lineCount = lineCount
            mMaxLineNumber = 1
            
            val currentText = text
            for (i in 1 until lineCount) {
                val charPos = layout.getLineStart(i)
                // Directly access Editable which is a CharSequence, much more efficient
                if (charPos > 0 && !currentText.isNullOrEmpty() && charPos - 1 < currentText.length && currentText[charPos - 1] == '\n') {
                    lineNumber++
                    maps[i] = lineNumber.toString()
                    mMaxLineNumber = lineNumber
                }
            }
            lineNumMap = maps
            return maps
        }
    }
    
    /**
     */
    fun getLineRangeForDraw(rect: Rect, ret: IntArray) {
        if (rangDraw) {
            ret[0] = lastLineRang?.get(0) ?: 0
            ret[1] = lastLineRang?.get(1) ?: 0
        } else {
            val layout = layout
            val top = rect.top.coerceAtLeast(0)
            val bottom = (layout.getLineTop(layout.lineCount)).coerceAtMost(rect.bottom)
            if (top >= bottom) {
                ret[0] = -1
                ret[1] = -1
                return
            }
            ret[0] = layout.getLineForVertical(top)
            ret[1] = layout.getLineForVertical(bottom)
            lastLineRang = ret
        }
    }
    
    /**
     */
    fun getLineFirstCharPosForDraw(widths: FloatArray): FloatArray {
        val max = (viewScrollX - paddingLeft).toFloat()
        var count = 0
        var size = 0f
        for (i in widths.indices) {
            if (size + widths[i] >= max) {
                break
            }
            size += widths[i]
            count++
        }
        return floatArrayOf(count.toFloat(), size)
    }
    
    private var getUpdatedHighlightPathMethod: Method? = null
    
    /**
     */
    @SuppressLint("SoonBlockedPrivateApi")
    @Throws(Exception::class)
    fun getUpdatedHighlightPath(): Path? {
        if (getUpdatedHighlightPathMethod == null) {
            getUpdatedHighlightPathMethod = TextView::class.java
                .getDeclaredMethod("getUpdatedHighlightPath")
            getUpdatedHighlightPathMethod!!.isAccessible = true
        }
        return getUpdatedHighlightPathMethod!!.invoke(this) as Path?
    }
    
    private var mHighlightPaintField: Field? = null
    
    /**
     */
    @Throws(Exception::class)
    fun getHighlightPaint(): Paint {
        if (mHighlightPaintField == null) {
            mHighlightPaintField = TextView::class.java
                .getDeclaredField("mHighlightPaint")
            mHighlightPaintField!!.isAccessible = true
        }
        return mHighlightPaintField!!.get(this) as Paint
    }
    
    private var mEditorField: Field? = null
    
    /**
     */
    @Throws(Exception::class)
    fun getEditor(): Any {
        if (mEditorField == null) {
            mEditorField = TextView::class.java.getDeclaredField("mEditor")
            mEditorField!!.isAccessible = true
        }
        return mEditorField!!.get(this)
    }
    
    /**
     */
    @Throws(Exception::class)
    fun drawCursorAndSelectPath(canvas: Canvas) {
        val selectionStart = selectionStart
        val selectionEnd = selectionEnd
        val highlight = getUpdatedHighlightPath()
        val mHighlightPaint = getHighlightPaint()
        
        if (selectBackgroundColor != 0) {
            mHighlightPaint.color = selectBackgroundColor
        }
        canvas.save()
        
        canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat())
        try {
            if (highlight != null) {
                if (selectionEnd == selectionStart) {
                    val paint = paint
                    paint.color = cursorColor
                    canvas.drawRect(cursorRect, paint)
                } else {
                    canvas.drawPath(highlight, mHighlightPaint)
                }
            }
        } finally {
            canvas.restore()
        }
    }
    
    override fun onDraw(canvas: Canvas) {
        val paint = paint
        
        try {
            drawCursorAndSelectPath(canvas)
        } catch (e: Exception) {
            super.onDraw(canvas)
        }
        
        canvas.save()
        canvas.translate(0f, extendedPaddingTop.toFloat())
        
        synchronized(colorLock) {
            drawText(canvas)
        }
        
        canvas.restore()
        
        paint.strokeWidth = lineNumberSplitWidth.toFloat()
        paint.color = lineNumberSplitColor
        canvas.drawLine(
            (paddingLeft - mTextPadding).toFloat(),
            0f,
            (paddingLeft - mTextPadding).toFloat(),
            height.toFloat(),
            paint
        )
        
        val max = mMaxLineNumber.toString()
        val lineNumberSize = paint.measureText(max) + mNumberPadding + mNumberPadding + mTextPadding
        
        if (paddingLeft != lineNumberSize.toInt()) {
            setPadding(lineNumberSize.toInt(), paddingTop, paddingRight, paddingBottom)
            invalidate()
        }
    }
    
    /**
     */
    fun getSelectLine(): Int {
        val layout = layout
        return if (selectionStart != selectionEnd) {
            -1
        } else layout.getLineForOffset(selectionStart)
    }
    
    /**
     */
    private fun drawText(canvas: Canvas) {
        val lineNumbers = getLineNumbers()
        val layout = layout
        val selectLine = getSelectLine()
        val range = IntArray(4)
        val currentText = text ?: return
        run {
            val clipLeft = 0
            val clipTop = if (scrollView!!.scrollY == 0) 0
                else extendedPaddingTop + scrollView!!.scrollY - scrollView!!.paddingTop
            val clipRight = width
            val clipBottom = clipTop + scrollView!!.height
            val rect = Rect(clipLeft, clipTop, clipRight, clipBottom)
            getLineRangeForDraw(rect, range)
        }
        var firstLine = range[0]
        var lastLine = range[1]
        
        if (rangDraw) {
            firstLine = 0.coerceAtLeast(firstLine - (lastLine - firstLine))
            lastLine += lastLine - firstLine
        }
        
        visualFirstLine = firstLine
        visualLastLine = lastLine
        
        if (firstLine < 0) {
            return
        }
        
        var previousLineBottom = layout.getLineTop(firstLine)
        var previousLineEnd = layout.getLineStart(firstLine)
        val lineCount = lineCount
        val paint = paint
        
        if (delay.isExceed()) {
            Thread {
                try {
                    check.publicTest(currentText.toString())
                } catch (e: Exception) {
                }
                errorShowSafe = check.getError()
            }.start()
            
            if (check is GrammarCheck.JSON) {
                Thread {
                    try {
                        jsonPath = (check as GrammarCheck.JSON).getSurface(currentText.toString().subSequence(0, selectionStart))
                    } catch (e: Exception) {
                    }
                }.start()
            }
        }
        
        check.prepare(false)
        
        for (lineNum in firstLine..lastLine.coerceAtMost(lineCount - 1)) {
            val start = previousLineEnd
            previousLineEnd = layout.getLineStart(lineNum + 1)
            
            val end = layout.getLineVisibleEnd(lineNum)
            val ltop = previousLineBottom
            val lbottom = layout.getLineTop(lineNum + 1)
            previousLineBottom = lbottom
            val lbaseline = lbottom - layout.getLineDescent(lineNum)
            val left = paddingLeft
            
            if (lineNum == selectLine) {
                paint.color = lineNumberBackgroundColor
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = mLineNumberBgStrokeWidth.toFloat()
                canvas.drawRect(
                    (paddingLeft - mLineNumberBgStrokeWidth).toFloat(),
                    ltop.toFloat(),
                    (right - paddingRight + mLineNumberBgStrokeWidth).toFloat(),
                    lbottom.toFloat(),
                    paint
                )
                paint.style = Paint.Style.FILL
            }
            
            val lineNumberText = lineNumbers[lineNum]
            if (lineNumberText != null) {
                paint.color = lineNumberColor
                canvas.drawText(
                    lineNumberText,
                    0f,
                    lbaseline.toFloat(),
                    paint
                )
            }
            
            val textLength = currentText.length
            
            if (start < textLength) {
                var indentCount = 0
                var charPos = start
                while (charPos < end && charPos < textLength) {
                    val char = currentText[charPos]
                    if (char == ' ') {
                        indentCount++
                        charPos++
                    } else {
                        break
                    }
                }
                
                val indentLevels = indentCount / 4
                if (indentLevels > 0) {
                    val spaceWidth = paint.measureText(" ")
                    paint.color = 0x80FFFFFF.toInt() // light，morelight
                    paint.strokeWidth = 2f // wide
                    paint.style = Paint.Style.STROKE
                    
                    val dashPath = Path()
                    for (level in 1..indentLevels) {
                        val x = left + (level * 4 * spaceWidth)
                        
                        var y = ltop.toFloat()
                        val dashLength = 8f // segmentlong
                        val gapLength = 3f // missingbetween
                        
                        while (y < lbottom) {
                            canvas.drawLine(x, y, x, (y + dashLength).coerceAtMost(lbottom.toFloat()), paint)
                            y += dashLength + gapLength
                        }
                    }
                    
                    paint.style = Paint.Style.FILL
                }
            }
            
            if (start < textLength) {
                val widths = FloatArray(end - start + 1)
                paint.getTextWidths(currentText, start, end, widths)
                
                val firstNeedDrawPos = getLineFirstCharPosForDraw(widths)
                val firstPos = firstNeedDrawPos[0].toInt()
                var offsetX = firstNeedDrawPos[1]
                val maxOffX = viewScrollX + visibleWidth
                
                check.nextLine(left + offsetX, lbaseline.toFloat())
                
                var i = start + firstPos
                while (i < end && i < textLength) {
                    if (offsetX > maxOffX) {
                        break
                    }
                    val color = getCodeColor(i)
                    run {
                        var fontWidths = widths[i - start]
                        var fontCount = 1
                        for (j in i + 1 until end.coerceAtMost(textLength)) {
                            if (color == getCodeColor(j)) {
                                fontCount++
                                fontWidths += widths[j - start]
                            } else {
                                break
                            }
                        }
                        val finalColor = if (color == 0) defaultTextColor else color
                        paint.color = finalColor
                        
                        // The subsequence's toString() is acceptable as it's a small string.
                        check.setPaint(currentText.subSequence(i, i + fontCount).toString(), fontWidths, paint)
                        errorShow = errorShowSafe
                        
                        if (errorShow != null) {
                            if (i <= errorShow!!.point && errorShow!!.point <= i + fontCount) {
                                paint.isUnderlineText = true
                                paint.color = Color.RED
                            } else {
                                paint.isUnderlineText = false
                            }
                        } else {
                            paint.isUnderlineText = false
                        }
                        
                        // Use the overload that accepts a CharSequence
                        canvas.drawText(
                            currentText,
                            i,
                            i + fontCount,
                            left + offsetX,
                            lbaseline.toFloat(),
                            paint
                        )
                        
                        i += fontCount
                        offsetX += fontWidths
                    }
                }
            }
        }
    }
    
    /**
     */
    private fun getCodeColor(i: Int): Int {
        return if (codeColors != null && i < codeColors!!.size) {
            codeColors!![i]
        } else 0
    }
    
    /**
     */
    fun getCodeColors(): IntArray {
        val textLength = length()
        if (codeColors == null) {
            codeColors = IntArray(textLength)
        }
        
        if (textLength >= codeColors!!.size) {
            val newColors = IntArray(textLength + 500)
            for (i in codeColors!!.indices) {
                newColors[i] = codeColors!![i]
            }
            codeColors = newColors
        }
        return codeColors!!
    }
    
    /**
     */
    val viewScrollX: Int
        get() = scrollView!!.scrollX
    
    /**
     */
    val viewScrollY: Int
        get() = scrollView!!.scrollY
    
    /**
     */
    fun getScrollView(): View {
        return scrollView ?: this
    }
    
    /**
     */
    fun setScrollView(scrollView: View?) {
        this.scrollView = scrollView
    }
    
    /**
     */
    val visibleWidth: Int
        get() = width.coerceAtMost(scrollView!!.width)
    
    /**
     */
    val visibleHeight: Int
        get() = height.coerceAtMost(scrollView!!.height)
    
    /**
     */
    val cursorRect: Rect
        get() {
            val layout = layout
            val offset = selectionStart
            val line = layout.getLineForOffset(offset)
            val top = layout.getLineTop(line)
            val bottom = layout.getLineTop(line + 1)
            val horizontal = layout.getSecondaryHorizontal(offset)
            val left = horizontal.toInt()
            return Rect(left, top, left + DpiUtils.dip2px(context, 1f), bottom)
        }
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val result = super.onTouchEvent(event)
        return result
    }
    
    override fun setTextSize(size: Float) {
        super.setTextSize(size)
    }
    
    override fun getTextSize(): Float {
        return super.getTextSize()
    }
    
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val specSizeW = getParentWidth()  // wide（wide）
        val specSizeH = getParentHeight() // high（high）
        
        if (specSizeW <= 0 || specSizeH <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        
        fixedHeight = (lineCount + 1) * lineHeight + paddingTop + paddingBottom
        fixedWidth = specSizeW
        fixedHeight = fixedHeight.coerceAtLeast(specSizeH)
        
        if (visualFirstLine == 0 && visualLastLine == 0) {
            visualFirstLine = 0
            visualLastLine = lineCount
        }
        
        setMeasuredDimension(fixedWidth, fixedHeight)
    }
    
    /**
     */
    protected open fun getParentWidth(): Int {
        return 0
    }
    
    /**
     */
    protected open fun getParentHeight(): Int {
        return 0
    }
    
    /**
     */
    private fun getLineMaxWidth(layout: Layout?, startLine: Int, endLine: Int): Int {
        if (layout == null) return 2000
        val n = endLine
        
        var max = 0f
        try {
            for (i in startLine until n) {
                max = max.coerceAtLeast(layout.getLineWidth(i))
            }
        } catch (e: Exception) {
            return 0
        }
        return Math.ceil(max.toDouble()).toInt()
    }
    
    override fun getLineCount(): Int {
        if (layout != null) {
            lineCountCache = super.getLineCount()
        }
        return lineCountCache
    }
} 