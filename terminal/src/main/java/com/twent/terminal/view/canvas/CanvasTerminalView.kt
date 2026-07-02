package com.twent.terminal.view.canvas
 
 import android.content.ClipData
 import android.content.ClipboardManager
 import android.content.Context
 import android.graphics.*
 import android.os.Build
 import android.os.Handler
 import android.os.Looper
 import android.util.AttributeSet
 import android.util.Log
 import android.view.ActionMode
 import android.view.KeyEvent
 import android.view.Menu
 import android.view.MenuItem
 import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
 import android.view.inputmethod.BaseInputConnection
 import android.view.inputmethod.EditorInfo
 import android.view.inputmethod.InputConnection
 import android.view.inputmethod.InputMethodManager
 import android.widget.OverScroller
 import com.twent.terminal.R
 import com.twent.terminal.view.domain.ansi.AnsiTerminalEmulator
 import com.twent.terminal.view.domain.ansi.TerminalChar
 import java.io.File
 import java.util.concurrent.locks.ReentrantLock
 import kotlin.math.abs
 import kotlin.math.max
 import kotlin.math.min
 
 /**
 */
class CanvasTerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {
    
    private var config = RenderConfig()
    
    private val pauseLock = Object()
    @Volatile
    private var isPaused = false
    
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.MONOSPACE
        textSize = config.fontSize
    }
    
    private val bgPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    
    private val cursorPaint = Paint().apply {
        color = Color.GREEN
        alpha = 180
        style = Paint.Style.FILL
    }
    
    private val selectionPaint = Paint().apply {
        color = Color.argb(100, 100, 149, 237) // lightblue
        style = Paint.Style.FILL
    }

    private val selectionHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3B82F6")
        style = Paint.Style.FILL
    }

    private val selectionHandleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 220
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.8f
    }

    private val selectionHandleRadius: Float = resources.displayMetrics.density * 10f

    private val magnifierBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 20, 20, 20)
        style = Paint.Style.FILL
    }

    private val magnifierBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 180
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2f
    }

    private val magnifierCellStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 210
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.5f
    }

    private val magnifierPointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 220
        style = Paint.Style.FILL
    }

    private val magnifierRadius: Float = resources.displayMetrics.density * 58f
    private val magnifierPadding: Float = resources.displayMetrics.density * 10f
    private var isSelectionDragging: Boolean = false
    private var lastSelectionTouchX: Float = 0f
    private var lastSelectionTouchY: Float = 0f

    private val autoScrollEdgeThreshold: Float = resources.displayMetrics.density * 40f
    private val autoScrollStepPx: Float = resources.displayMetrics.density * 14f
    private var autoScrollDirection: Int = 0
    private var autoScrollRunnable: Runnable? = null
    private val touchSlop: Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var touchDownX: Float = 0f
    private var touchDownY: Float = 0f
    private var hasMovedBeyondTouchSlop: Boolean = false
    private var hadMultiTouch: Boolean = false
    
    private val textMetrics: TextMetrics
    
    private var emulator: AnsiTerminalEmulator? = null
    private var emulatorChangeListener: (() -> Unit)? = null
    private var emulatorNewOutputListener: (() -> Unit)? = null

    private val newOutputDispatchLock = Any()
    private var newOutputDispatchPosted = false
    private val newOutputDispatchRunnable = Runnable {
        synchronized(newOutputDispatchLock) {
            newOutputDispatchPosted = false
        }
        if (autoScrollToBottom) {
            scrollToBottom()
        }
    }

    private fun drawSelectionHandles(canvas: Canvas, charWidth: Float, charHeight: Float) {
        val centers = getSelectionHandleCenters(charWidth, charHeight) ?: return
        val start = centers.first
        val end = centers.second

        drawSelectionHandle(canvas, start)
        drawSelectionHandle(canvas, end)
    }

    private fun drawSelectionHandle(canvas: Canvas, center: PointF) {
        val r = selectionHandleRadius
        val bodyWidth = r * 1.2f
        val tipHeight = r * 0.9f
        val bodyHeight = r * 1.8f

        val tipX = center.x.coerceIn(0f, width.toFloat())
        val tipY = center.y.coerceIn(0f, height.toFloat())

        val baseY = (tipY + tipHeight).coerceIn(0f, height.toFloat())
        val bodyTop = baseY
        val bodyBottom = (bodyTop + bodyHeight).coerceIn(bodyTop, height.toFloat())

        val left = (tipX - bodyWidth / 2f).coerceIn(0f, width.toFloat())
        val right = (tipX + bodyWidth / 2f).coerceIn(0f, width.toFloat())

        val tipPath = Path().apply {
            moveTo(tipX, tipY)
            lineTo(left, baseY)
            lineTo(right, baseY)
            close()
        }

        val rect = RectF(left, bodyTop, right, bodyBottom)
        val rx = bodyWidth / 2f
        val ry = bodyWidth / 2f

        canvas.drawPath(tipPath, selectionHandlePaint)
        canvas.drawPath(tipPath, selectionHandleStrokePaint)

        canvas.drawRoundRect(rect, rx, ry, selectionHandlePaint)
        canvas.drawRoundRect(rect, rx, ry, selectionHandleStrokePaint)
    }

    private fun drawSelectionMagnifier(canvas: Canvas) {
        val em = emulator ?: return
        val fullContent = em.getFullContent()
        if (fullContent.isEmpty()) return

        val (row, col) = screenToTerminalCoords(lastSelectionTouchX, lastSelectionTouchY)
        val r = magnifierRadius
        val bubbleSize = r * 2f

        var cx = lastSelectionTouchX
        var cy = lastSelectionTouchY - r * 1.9f
        if (cy < r) {
            cy = lastSelectionTouchY + r * 1.9f
        }

        cx = cx.coerceIn(r + 2f, width - r - 2f)
        cy = cy.coerceIn(r + 2f, height - r - 2f)

        val bubbleRect = RectF(cx - r, cy - r, cx + r, cy + r)
        val corner = r * 0.32f

        canvas.drawRoundRect(bubbleRect, corner, corner, magnifierBgPaint)
        canvas.drawRoundRect(bubbleRect, corner, corner, magnifierBorderPaint)

        val inner = RectF(
            bubbleRect.left + magnifierPadding,
            bubbleRect.top + magnifierPadding,
            bubbleRect.right - magnifierPadding,
            bubbleRect.bottom - magnifierPadding
        )

        val contextCols = 3
        val contextRows = 1
        val cols = contextCols * 2 + 1
        val rows = contextRows * 2 + 1

        val charWidth = textMetrics.charWidth
        val charHeight = textMetrics.charHeight
        val baseline = textMetrics.charBaseline

        val regionWidth = cols * charWidth
        val regionHeight = rows * charHeight

        val maxScaleX = (inner.width() / regionWidth).coerceAtLeast(1f)
        val maxScaleY = (inner.height() / regionHeight).coerceAtLeast(1f)
        val scale = min(3.2f, max(1.6f, min(maxScaleX, maxScaleY)))

        val drawLeft = inner.centerX() - (regionWidth * scale) / 2f
        val drawTop = inner.centerY() - (regionHeight * scale) / 2f

        val startRow = (row - contextRows).coerceAtLeast(0)
        val endRow = (row + contextRows).coerceAtMost(fullContent.size - 1)

        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(
                inner,
                corner * 0.8f,
                corner * 0.8f,
                Path.Direction.CW
            )
        }
        canvas.clipPath(clipPath)
        canvas.translate(drawLeft, drawTop)
        canvas.scale(scale, scale)

        var localRowIndex = 0
        for (rr in startRow..endRow) {
            val srcLine = fullContent.getOrNull(rr) ?: emptyArray()
            val line = Array(cols) { i ->
                val srcCol = col - contextCols + i
                if (srcCol in srcLine.indices) srcLine[srcCol] else TerminalChar()
            }
            drawLine(canvas, line, localRowIndex, 0f, localRowIndex * charHeight, charWidth, charHeight, baseline)
            localRowIndex++
        }

        val centerLeft = contextCols * charWidth
        val centerTop = contextRows * charHeight
        val focusLine = fullContent.getOrNull(row) ?: emptyArray()
        val safeCol = if (focusLine.isNotEmpty()) col.coerceIn(0, focusLine.size - 1) else 0
        val cellWidth = if (focusLine.isNotEmpty()) {
            textMetrics.getCellWidth(focusLine[safeCol].char).toFloat()
        } else {
            1f
        }
        val cellLeft = if (focusLine.isNotEmpty()) {
            getXOffsetForCol(focusLine, safeCol, charWidth)
        } else {
            0f
        }
        val cellRight = cellLeft + charWidth * cellWidth
        val useRightEdge = when (activeDragHandle) {
            DragHandle.START -> false
            DragHandle.END -> true
            else -> lastSelectionTouchX >= (cellLeft + cellRight) / 2f
        }
        val pointerOffset = if (useRightEdge) charWidth * cellWidth else 0f
        val pointerX = (centerLeft + pointerOffset).coerceIn(0f, cols * charWidth)
        val pointerTop = centerTop + charHeight * 0.12f
        val pointerBottom = centerTop + charHeight * 0.88f
        val pointerWidth = max(2f, charWidth * 0.08f)
        canvas.drawRect(
            pointerX - pointerWidth / 2f,
            pointerTop,
            pointerX + pointerWidth / 2f,
            pointerBottom,
            magnifierPointerPaint
        )

        val tipHeight = charHeight * 0.2f
        val tipWidth = charWidth * 0.45f
        val tipBaseY = pointerBottom
        val tipY = min(rows * charHeight - 1f, tipBaseY + tipHeight)
        val tipPath = Path().apply {
            moveTo(pointerX, tipY)
            lineTo(pointerX - tipWidth / 2f, tipBaseY)
            lineTo(pointerX + tipWidth / 2f, tipBaseY)
            close()
        }
        canvas.drawPath(tipPath, magnifierPointerPaint)

        canvas.restore()
    }

    private fun updateAutoScrollForSelectionDrag() {
        if (!isSelectionDragging || !selectionManager.hasSelection()) {
            autoScrollDirection = 0
            return
        }
        val y = lastSelectionTouchY
        autoScrollDirection = when {
            y < autoScrollEdgeThreshold -> -1
            y > height - autoScrollEdgeThreshold -> 1
            else -> 0
        }

        if (autoScrollDirection == 0) {
            autoScrollRunnable?.let { handler.removeCallbacks(it) }
            autoScrollRunnable = null
            return
        }

        if (autoScrollRunnable != null) return
        autoScrollRunnable = object : Runnable {
            override fun run() {
                if (!isSelectionDragging || !selectionManager.hasSelection()) {
                    autoScrollRunnable = null
                    autoScrollDirection = 0
                    return
                }
                if (autoScrollDirection == 0) {
                    autoScrollRunnable = null
                    return
                }

                val em = emulator ?: run {
                    autoScrollRunnable = null
                    autoScrollDirection = 0
                    return
                }

                val maxScrollOffset = max(0f, em.getFullContent().size * textMetrics.charHeight - height)
                scrollOffsetY = (scrollOffsetY + autoScrollDirection * autoScrollStepPx).coerceIn(0f, maxScrollOffset)

                val (row, col) = screenToTerminalCoords(lastSelectionTouchX, lastSelectionTouchY)
                when (activeDragHandle) {
                    DragHandle.START -> selectionManager.setSelectionStart(row, col)
                    DragHandle.END -> selectionManager.setSelectionEnd(row, col)
                    else -> selectionManager.updateSelection(row, col)
                }

                actionMode?.invalidate()
                requestRender()
                postOnAnimation(this)
            }
        }
        postOnAnimation(autoScrollRunnable!!)
    }

    private fun getSelectionHandleCenters(charWidth: Float, charHeight: Float): Pair<PointF, PointF>? {
        val selection = selectionManager.selection?.normalize() ?: return null
        val em = emulator ?: return null
        val fullContent = em.getFullContent()
        if (fullContent.isEmpty()) return null

        val startRow = selection.startRow.coerceIn(0, fullContent.size - 1)
        val endRow = selection.endRow.coerceIn(0, fullContent.size - 1)

        val startLine = fullContent.getOrNull(startRow) ?: return null
        val endLine = fullContent.getOrNull(endRow) ?: return null

        val startCol = selection.startCol.coerceIn(0, max(0, startLine.size - 1))
        val endCol = selection.endCol.coerceIn(0, max(0, endLine.size - 1))

        val startX = getXOffsetForCol(startLine, startCol, charWidth)
        val startY = kotlin.math.round(startRow * charHeight - scrollOffsetY + charHeight)

        val endX = run {
            val x = getXOffsetForCol(endLine, endCol, charWidth)
            val w = if (endLine.isNotEmpty()) {
                charWidth * textMetrics.getCellWidth(endLine[endCol].char)
            } else {
                charWidth
            }
            x + w
        }
        val endY = kotlin.math.round(endRow * charHeight - scrollOffsetY + charHeight)

        val start = PointF(startX.coerceIn(0f, width.toFloat()), startY.coerceIn(0f, height.toFloat()))
        val end = PointF(endX.coerceIn(0f, width.toFloat()), endY.coerceIn(0f, height.toFloat()))

        return Pair(start, end)
    }
    
    private var autoScrollToBottom = true
    private var isUserScrolling = false
    private var needScrollToBottom = false
    
    private var pty: com.twent.terminal.Pty? = null
    
    private var renderThread: RenderThread? = null
    private val renderLock = ReentrantLock()
    private val renderCondition = renderLock.newCondition()
    @Volatile private var isDirty = true // yesnoneedwant
    
    private lateinit var gestureHandler: GestureHandler
    private val selectionManager = TextSelectionManager()
    
    private var scaleFactor = 1f
        set(value) {
            field = value.coerceIn(0.5f, 3f)
            updateFontSize()
        }
    
    private var scrollOffsetY = 0f
    
    private val scroller: OverScroller by lazy { OverScroller(context) }
    
    // inputcallback
    private var inputCallback: ((String) -> Unit)? = null
    
    private var onRequestShowKeyboard: (() -> Unit)? = null
    
    private var sessionId: String? = null
    private var onScrollOffsetChanged: ((String, Float) -> Unit)? = null
    private var getScrollOffset: ((String) -> Float)? = null
    
    private var cachedRows = 0
    private var cachedCols = 0
    
    private val tempCharBuffer = CharArray(1)
    
    // textselectActionMode
    private var actionMode: ActionMode? = null

    private enum class DragHandle {
        NONE, START, END
    }

    private var activeDragHandle: DragHandle = DragHandle.NONE
    
    private var isFullscreenMode = true
    
    private val handler = Handler(Looper.getMainLooper())
    private var currentArrowKey: Int? = null
    private var arrowKeyRepeatRunnable: Runnable? = null
    private var isArrowKeyPressed = false
    private val longPressDelay = 500L // longperwhenbetween（）
    private val repeatInterval = 200L // repeatsendbetween（）
    
    private val terminalAccessibilityDelegate: TerminalAccessibilityDelegate
    
    init {
        setZOrderOnTop(false)
        setZOrderMediaOverlay(false)
        holder.setFormat(PixelFormat.OPAQUE)

        holder.addCallback(this)
        setWillNotDraw(false)
        
        isFocusable = true
        isFocusableInTouchMode = true
        
        textMetrics = TextMetrics(textPaint, config)
        
        loadAndApplyFont()
        
        initGestureHandler()
        
        terminalAccessibilityDelegate = TerminalAccessibilityDelegate(
            view = this,
            getEmulator = { emulator },
            getTextMetrics = { textMetrics },
            getScrollOffsetY = { scrollOffsetY }
        )
        accessibilityDelegate = terminalAccessibilityDelegate
        
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        
    }

    private fun isAccessibilityEnabled(): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        return manager?.isEnabled == true
    }
    
    /**
     */
    private fun loadAndApplyFont() {
        textMetrics.updateFromRenderConfig(config)

        val nerdFontResId = R.font.jetbrains_mono_nerd_font_regular
        val nerdTypeface = try {
            config.nerdFontPath?.let { path ->
                val file = File(path)
                if (file.exists() && file.isFile) {
                    Typeface.createFromFile(file)
                } else {
                    resources.getFont(nerdFontResId)
                }
            } ?: resources.getFont(nerdFontResId) // ifpathfornull，default
        } catch (e: Exception) {
            null
        }
        textMetrics.setNerdTypeface(nerdTypeface)
    }
    
    private fun initGestureHandler() {
        gestureHandler = GestureHandler(
            context = context,
            onScale = { scale ->
                scaleFactor *= scale
                requestRender()
            },
            onScroll = { _, distanceY ->
                if (!selectionManager.hasSelection()) {
                    if (!scroller.isFinished) {
                        scroller.abortAnimation()
                    }
                    
                    val newOffset = clampScrollOffset(scrollOffsetY + distanceY)
                    if (newOffset == scrollOffsetY) {
                        return@GestureHandler
                    }
                    scrollOffsetY = newOffset
                    
                    sessionId?.let { id ->
                        onScrollOffsetChanged?.invoke(id, scrollOffsetY)
                    }
                    
                    if (scrollOffsetY > 0f) {
                        isUserScrolling = true
                    } else {
                        isUserScrolling = false
                    }
                    
                    requestRender()
                }
            },
            onFling = { velocityX, velocityY ->
                if (!selectionManager.hasSelection()) {
                    val em = emulator ?: return@GestureHandler
                    val fullContent = em.getFullContent()
                    val charHeight = textMetrics.charHeight
                    val maxScrollOffset = max(0f, fullContent.size * charHeight - height).toInt()
                    val startY = clampScrollOffset(scrollOffsetY)
                    
                    if ((startY <= 0f && velocityY > 0f) ||
                        (startY >= maxScrollOffset.toFloat() && velocityY < 0f)
                    ) {
                        return@GestureHandler
                    }
                    
                    scroller.fling(
                        0, startY.toInt(),  // startstart
                        0, (-velocityY).toInt(),    // （Y）
                        0, 0,                        // X
                        0, maxScrollOffset           // Y
                    )
                    requestRender()
                }
            },
            onDoubleTap = { x, y ->
                if (isFullscreenMode) {
                    if (!hasFocus()) {
                        requestFocus()
                    }
                    showSoftKeyboard()
                }
            },
            onLongPress = { x, y ->
                startTextSelection(x, y)
            }
        )
    }
    
    /**
     */
    fun setEmulator(emulator: AnsiTerminalEmulator) {
        sessionId?.let { id ->
            onScrollOffsetChanged?.invoke(id, scrollOffsetY)
        }

        removeEmulatorListeners()
        
        this.emulator = emulator
        sessionId?.let { id ->
            getScrollOffset?.invoke(id)?.let { offset ->
                scrollOffsetY = clampScrollOffset(offset)
            }
        }
        
        emulatorChangeListener = {
            isDirty = true
            requestRender()
            terminalAccessibilityDelegate.notifyContentChanged()
        }
        emulator.addChangeListener(emulatorChangeListener!!)
        
        emulatorNewOutputListener = {
            scheduleNewOutputDispatch()
        }
        emulator.addNewOutputListener(emulatorNewOutputListener!!)
        
        if (width > 0 && height > 0) {
            updateTerminalSize(width, height)
        }
        
        requestRender()
    }

    private fun removeEmulatorListeners() {
        val currentEmulator = emulator ?: return
        emulatorChangeListener?.let { listener ->
            currentEmulator.removeChangeListener(listener)
        }
        emulatorNewOutputListener?.let { listener ->
            currentEmulator.removeNewOutputListener(listener)
        }
        emulatorChangeListener = null
        emulatorNewOutputListener = null
    }

    private fun scheduleNewOutputDispatch() {
        var shouldPost = false
        synchronized(newOutputDispatchLock) {
            if (!newOutputDispatchPosted) {
                newOutputDispatchPosted = true
                shouldPost = true
            }
        }
        if (!shouldPost) return
        if (isAttachedToWindow) {
            postOnAnimation(newOutputDispatchRunnable)
        } else {
            post(newOutputDispatchRunnable)
        }
    }

    /**
     */
    private fun getMaxScrollOffset(): Float {
        val em = emulator ?: return 0f
        val contentHeight = em.getFullContent().size * textMetrics.charHeight
        return max(0f, contentHeight - height)
    }

    /**
     */
    private fun clampScrollOffset(offset: Float): Float {
        if (emulator == null) {
            return offset.coerceAtLeast(0f)
        }
        return offset.coerceIn(0f, getMaxScrollOffset())
    }
    
    /**
     */
    fun setScrollOffset(offset: Float) {
        scrollOffsetY = clampScrollOffset(offset)
        requestRender()
    }
    
    /**
     */
    fun getScrollOffset(): Float = scrollOffsetY
    
    /**
     */
    fun scrollToBottom() {
        needScrollToBottom = true
        isUserScrolling = false // resumeauto
        isDirty = true
        requestRender()
    }
    
    /**
     */
    fun setPty(pty: com.twent.terminal.Pty?) {
        this.pty = pty
        if (width > 0 && height > 0 && emulator != null) {
            updateTerminalSize(width, height)
        }
    }
    
    /**
     * settingsfullscreenmode
     */
    fun setFullscreenMode(isFullscreen: Boolean) {
        isFullscreenMode = isFullscreen
        isFocusable = isFullscreen
        isFocusableInTouchMode = isFullscreen
    }
    
    /**
     * settingsinputcallback
     */
    fun setInputCallback(callback: (String) -> Unit) {
        this.inputCallback = callback
    }
    
    /**
     */
    fun setOnRequestShowKeyboard(callback: (() -> Unit)?) {
        this.onRequestShowKeyboard = callback
    }
    
    /**
     */
    fun setSessionScrollCallbacks(
        sessionId: String?,
        onScrollOffsetChanged: ((String, Float) -> Unit)?,
        getScrollOffset: ((String) -> Float)?
    ) {
        this.sessionId = sessionId
        this.onScrollOffsetChanged = onScrollOffsetChanged
        this.getScrollOffset = getScrollOffset
        
        sessionId?.let { id ->
            getScrollOffset?.invoke(id)?.let { offset ->
                scrollOffsetY = clampScrollOffset(offset)
                requestRender()
            }
        }
    }
    
    /**
     */
    fun setScaleCallback(callback: (Float) -> Unit) {
        gestureHandler = GestureHandler(
            context = context,
            onScale = { scale ->
                scaleFactor *= scale
                callback(scaleFactor)
                updateTerminalSize(holder.surfaceFrame.width(), holder.surfaceFrame.height())
                requestRender()
            },
            onScroll = { _, distanceY ->
                if (!selectionManager.hasSelection()) {
                    if (!scroller.isFinished) {
                        scroller.abortAnimation()
                    }
                    
                    val newOffset = clampScrollOffset(scrollOffsetY + distanceY)
                    if (newOffset == scrollOffsetY) {
                        return@GestureHandler
                    }
                    scrollOffsetY = newOffset
                    
                    sessionId?.let { id ->
                        onScrollOffsetChanged?.invoke(id, scrollOffsetY)
                    }
                    
                    if (scrollOffsetY > 0f) {
                        isUserScrolling = true
                    } else {
                        isUserScrolling = false
                    }
                    
                    requestRender()
                }
            },
            onFling = { velocityX, velocityY ->
                if (!selectionManager.hasSelection()) {
                    val em = emulator ?: return@GestureHandler
                    val fullContent = em.getFullContent()
                    val charHeight = textMetrics.charHeight
                    val maxScrollOffset = max(0f, fullContent.size * charHeight - height).toInt()
                    val startY = clampScrollOffset(scrollOffsetY)
                    
                    if ((startY <= 0f && velocityY > 0f) ||
                        (startY >= maxScrollOffset.toFloat() && velocityY < 0f)
                    ) {
                        return@GestureHandler
                    }
                    
                    scroller.fling(
                        0, startY.toInt(),  // startstart
                        0, (-velocityY).toInt(),    // （Y）
                        0, 0,                        // X
                        0, maxScrollOffset           // Y
                    )
                    requestRender()
                }
            },
            onDoubleTap = { x, y ->
            },
            onLongPress = { x, y ->
                startTextSelection(x, y)
            }
        )
    }
    
    /**
     */
    fun setPerformanceCallback(callback: (fps: Float, frameTime: Long) -> Unit) {
    }
    
    /**
     */
    fun setConfig(newConfig: RenderConfig) {
        val oldTypeface = config.typeface
        val oldNerdFontPath = config.nerdFontPath
        val oldFontSize = config.fontSize

        // updateconfiguration
        config = newConfig

        if (oldTypeface != newConfig.typeface ||
            oldNerdFontPath != newConfig.nerdFontPath ||
            oldFontSize != newConfig.fontSize
        ) {
            loadAndApplyFont()
            updateTerminalSize(holder.surfaceFrame.width(), holder.surfaceFrame.height())
            requestRender()
        } else {
            requestRender()
        }
    }
    
    /**
     */
    private fun updateFontSize() {
        textMetrics.updateFromRenderConfig(config.copy(fontSize = config.fontSize * scaleFactor))
        updateTerminalSize(holder.surfaceFrame.width(), holder.surfaceFrame.height())
        requestRender()
    }
    
    /**
     */
    private fun requestRender() {
        isDirty = true
    }
    
    
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        Log.d("CanvasTerminalView", "onSizeChanged: ${w}x${h} (old: ${oldw}x${oldh})")
        
        if (w > 0 && h > 0 && (oldw <= 0 || oldh <= 0)) {
            cachedRows = 0
            cachedCols = 0
            Log.d("CanvasTerminalView", "onSizeChanged: Cleared terminal size cache due to 0->Normal transition")
        }

        if (w <= 0 || h <= 0) {
            Log.w("CanvasTerminalView", "onSizeChanged: Invalid size, stopping render thread")
            stopRenderThread()
            synchronized(pauseLock) { isPaused = true }
        } else {
            synchronized(pauseLock) { 
                isPaused = false
                pauseLock.notifyAll()
            }
            
            if (oldw != w || oldh != h) {
                Log.d("CanvasTerminalView", "onSizeChanged: Triggering updateTerminalSize(${w}x${h})")
                updateTerminalSize(w, h)
            }
        }
    }
    
    override fun surfaceCreated(holder: SurfaceHolder) {
        Log.d("CanvasTerminalView", "surfaceCreated")
        if (width > 0 && height > 0) {
            startRenderThread()
        }
    }
    
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        Log.d("CanvasTerminalView", "surfaceChanged: ${width}x${height}")
        
        if (width <= 0 || height <= 0) {
            Log.d("CanvasTerminalView", "surfaceChanged: Invalid size, stopping render thread")
            stopRenderThread()
            synchronized(pauseLock) {
                isPaused = true
            }
            return
        }
        
        // resumestate
        synchronized(pauseLock) {
            isPaused = false
            pauseLock.notifyAll()
        }
        
        if (renderThread == null || !renderThread!!.isAlive) {
            Log.d("CanvasTerminalView", "surfaceChanged: Starting render thread for valid size")
            startRenderThread()
        }

        updateTerminalSize(width, height)
        
        requestRender()
    }
    
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        Log.d("CanvasTerminalView", "surfaceDestroyed")
        stopRenderThread()
        handleArrowKeyUp()
    }
    
    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    
    private fun startRenderThread() {
        Log.d("CanvasTerminalView", "startRenderThread: Starting new thread")
        stopRenderThread()
        renderThread = RenderThread(holder).apply {
            start()
        }
    }
    
    /**
     */
    fun stopRenderThread() {
        Log.d("CanvasTerminalView", "stopRenderThread: Stopping thread")
        renderThread?.let { thread ->
            Log.d("CanvasTerminalView", "stopRenderThread: Requesting stop for thread ${thread.id}")
            thread.stopRendering()
            thread.interrupt()
            try {
                thread.join(1000)
                Log.d("CanvasTerminalView", "stopRenderThread: Thread joined")
            } catch (e: InterruptedException) {
                Log.e("CanvasTerminalView", "stopRenderThread: Interrupted while joining", e)
                e.printStackTrace()
            }
        }
        renderThread = null
    }

    /**
     */
    fun release() {
        stopRenderThread()
        handleArrowKeyUp()
        autoScrollRunnable?.let { handler.removeCallbacks(it) }
        autoScrollRunnable = null
        removeCallbacks(newOutputDispatchRunnable)
        synchronized(newOutputDispatchLock) {
            newOutputDispatchPosted = false
        }
        removeEmulatorListeners()
        emulator = null
        actionMode?.finish()
        actionMode = null
        inputCallback = null
        onRequestShowKeyboard = null
        onScrollOffsetChanged = null
        getScrollOffset = null
        sessionId = null
    }
    
    private inner class RenderThread(private val surfaceHolder: SurfaceHolder) : Thread("TerminalRenderThread") {
        @Volatile
        private var running = false
        
        override fun start() {
            Log.d("CanvasTerminalView", "RenderThread: start() called")
            running = true
            super.start()
        }
        
        fun stopRendering() {
            Log.d("CanvasTerminalView", "RenderThread: stopRendering() called")
            running = false
        }
        
        override fun run() {
            Log.d("CanvasTerminalView", "RenderThread started")
            var lastRenderTime = System.currentTimeMillis()
            val targetFrameTime = (1000L / config.targetFps.coerceAtLeast(1))
            
            while (running) {
                try {
                    // === 1. statecheck ===
                    if (width <= 0 || height <= 0) {
                        sleep(200)
                        continue
                    }
                    
                    if (isPaused) {
                        synchronized(pauseLock) {
                            while (isPaused && running) {
                                pauseLock.wait()
                            }
                        }
                        lastRenderTime = System.currentTimeMillis() // whenbetween
                        continue
                    }
                    
                    val currentTime = System.currentTimeMillis()
                    val timeSinceLastRender = currentTime - lastRenderTime
                    
                    if (!isDirty && timeSinceLastRender < targetFrameTime) {
                        sleep(5)
                        continue
                    }
                    
                    var canvas: Canvas? = null
                    try {
                        canvas = surfaceHolder.lockCanvas()
                        if (canvas != null) {
                            drawTerminal(canvas)
                            isDirty = false
                            lastRenderTime = currentTime
                        } else {
                            sleep(10)
                        }
                    } catch (e: Exception) {
                        Log.e("CanvasTerminalView", "Render error", e)
                    } finally {
                        canvas?.let {
                            try {
                                surfaceHolder.unlockCanvasAndPost(it)
                            } catch (e: Exception) {
                                Log.e("CanvasTerminalView", "Failed to unlock canvas", e)
                            }
                        }
                    }
                    
                    if (canvas != null) {
                        val frameTime = System.currentTimeMillis() - currentTime
                        val sleepTime = targetFrameTime - frameTime
                        if (sleepTime > 0) {
                            sleep(sleepTime)
                        }
                    }
                    
                } catch (e: InterruptedException) {
                    Log.d("CanvasTerminalView", "RenderThread interrupted")
                    break
                }
            }
            
            Log.d("CanvasTerminalView", "RenderThread stopped")
        }
    }
    
    
    private fun drawTerminal(canvas: Canvas) {
        val em = emulator ?: return
        
        if (scroller.computeScrollOffset()) {
            val newScrollY = clampScrollOffset(scroller.currY.toFloat())
            if (newScrollY != scrollOffsetY) {
                scrollOffsetY = newScrollY
                
                sessionId?.let { id ->
                    onScrollOffsetChanged?.invoke(id, scrollOffsetY)
                }
                
                if (scrollOffsetY > 0f) {
                    isUserScrolling = true
                } else {
                    isUserScrolling = false
                }
                
                isDirty = true
            }
        }
        
        val fullContent = em.getFullContent()
        val historySize = em.getHistorySize()
        
        val charWidth = textMetrics.charWidth
        val charHeight = textMetrics.charHeight
        val baseline = textMetrics.charBaseline
        
        bgPaint.color = config.backgroundColor
        canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), bgPaint)
        
        val maxScrollOffset = max(0f, fullContent.size * charHeight - canvas.height)
        
        if (needScrollToBottom) {
            scrollOffsetY = maxScrollOffset
            needScrollToBottom = false
        }
        
        scrollOffsetY = scrollOffsetY.coerceIn(0f, maxScrollOffset)
        
        val visibleRows = (canvas.height / charHeight).toInt() + 1
        val startRow = (scrollOffsetY / charHeight).toInt()
        val endRow = min(startRow + visibleRows, fullContent.size)
        

        var drawnCharCount = 0
        for (row in startRow until endRow) {
            if (row >= fullContent.size) break
            
            val line = fullContent[row]
            drawnCharCount += line.size
            
            val exactY = row * charHeight - scrollOffsetY
            val y = kotlin.math.round(exactY)
            
            drawLine(canvas, line, row, 0f, y, charWidth, charHeight, baseline)
        }
        
        if (selectionManager.hasSelection()) {
            drawSelection(canvas, charWidth, charHeight)
            drawSelectionHandles(canvas, charWidth, charHeight)
            if (isSelectionDragging) {
                drawSelectionMagnifier(canvas)
            }
        }
        
        if (em.isCursorVisible()) {
            val cursorRow = historySize + em.getCursorY()
            val cursorCol = em.getCursorX()
            
            if (cursorRow >= startRow && cursorRow < endRow) {
                val exactCursorY = cursorRow * charHeight - scrollOffsetY
                val cursorY = kotlin.math.round(exactCursorY)
                
                val line = fullContent.getOrNull(cursorRow) ?: arrayOf()
                var cursorX = 0f
                
                for (col in 0 until cursorCol.coerceAtMost(line.size)) {
                    val cellWidth = textMetrics.getCellWidth(line[col].char)
                    cursorX += charWidth * cellWidth
                }
                
                val cursorCharWidth = if (cursorCol < line.size) {
                    val cellWidth = textMetrics.getCellWidth(line[cursorCol].char)
                    charWidth * cellWidth
                } else {
                    charWidth
                }
                
                cursorPaint.color = Color.GREEN
                cursorPaint.alpha = 180
                canvas.drawRect(
                    cursorX,
                    cursorY,
                    cursorX + cursorCharWidth,
                    cursorY + charHeight,
                    cursorPaint
                )
            }
        }
    }
    
    private fun drawLine(
        canvas: Canvas,
        line: Array<TerminalChar>,
        row: Int,
        startX: Float,
        y: Float,
        charWidth: Float,
        charHeight: Float,
        baseline: Float
    ) {
        var x = startX
        
        // Pass 1: Draw Backgrounds (Batching consecutive same-color cells)
        var currentBgColor: Int? = null
        var bgStartX = x
        var bgRunWidth = 0f
        
        for (col in line.indices) {
            val termChar = line[col]
            val cellWidth = textMetrics.getCellWidth(termChar.char)
            val actualCharWidth = charWidth * cellWidth
            
            if (termChar.bgColor != config.backgroundColor) {
                if (currentBgColor != termChar.bgColor) {
                    // Flush previous BG
                    currentBgColor?.let {
                        bgPaint.color = it
                        canvas.drawRect(bgStartX, y, bgStartX + bgRunWidth, y + charHeight, bgPaint)
                    }
                    // Start new BG run
                    currentBgColor = termChar.bgColor
                    bgStartX = startX + (if (col == 0) 0f else getXOffsetForCol(line, col, charWidth))
                    bgRunWidth = 0f
                }
                bgRunWidth += actualCharWidth
            } else {
                // Flush previous BG
                currentBgColor?.let {
                    bgPaint.color = it
                    canvas.drawRect(bgStartX, y, bgStartX + bgRunWidth, y + charHeight, bgPaint)
                }
                currentBgColor = null
                bgRunWidth = 0f
            }
        }
        // Flush remaining BG
        currentBgColor?.let {
            bgPaint.color = it
            canvas.drawRect(bgStartX, y, bgStartX + bgRunWidth, y + charHeight, bgPaint)
        }

        // Pass 2: Draw Text (Batching consecutive compatible characters)
        x = startX
        val sb = StringBuilder()
        var runStartX = x
        
        // Current run attributes
        var currentFgColor = -1
        var currentFontType = -1
        var currentBold = false
        var currentItalic = false
        var currentUnderline = false
        var currentStrike = false
        
        for (col in line.indices) {
            val termChar = line[col]
            val char = termChar.char
            val cellWidth = textMetrics.getCellWidth(char)
            val actualCharWidth = charWidth * cellWidth
            
            if (char == ' ' || termChar.isHidden) {
                // Space/Hidden breaks the run
                if (sb.isNotEmpty()) {
                    drawTextRun(canvas, sb.toString(), runStartX, y + baseline, currentFgColor, currentFontType, currentBold, currentItalic, currentUnderline, currentStrike, charWidth)
                    sb.setLength(0)
                }
                x += actualCharWidth
                continue
            }

            // Calculate attributes
            var fgColor = termChar.fgColor
            if (termChar.isDim) {
                fgColor = Color.argb(180, Color.red(fgColor), Color.green(fgColor), Color.blue(fgColor))
            }
            if (termChar.isInverse) {
                fgColor = termChar.bgColor
            }
            
            val fontType = textMetrics.resolveFontType(char)
            val isBold = termChar.isBold
            val isItalic = termChar.isItalic
            val isUnderline = termChar.isUnderline
            val isStrike = termChar.isStrikethrough
            
            // Check if attributes match current run
            val matches = sb.isNotEmpty() &&
                    fgColor == currentFgColor &&
                    fontType == currentFontType &&
                    isBold == currentBold &&
                    isItalic == currentItalic &&
                    isUnderline == currentUnderline &&
                    isStrike == currentStrike
            
            if (!matches) {
                // Flush previous run
                if (sb.isNotEmpty()) {
                    drawTextRun(canvas, sb.toString(), runStartX, y + baseline, currentFgColor, currentFontType, currentBold, currentItalic, currentUnderline, currentStrike, charWidth)
                    sb.setLength(0)
                }
                // Start new run
                currentFgColor = fgColor
                currentFontType = fontType
                currentBold = isBold
                currentItalic = isItalic
                currentUnderline = isUnderline
                currentStrike = isStrike
                runStartX = x
            }
            
            if (cellWidth == 2) {
                // Wide char: Draw immediately to handle positioning correctly (centered in 2 cells)
                // Or just append? If we append, we rely on Paint to advance width. 
                // Paint.measureText might not match 2*charWidth exactly.
                // Safer to flush and draw individually for wide chars to ensure grid alignment.
                if (sb.isNotEmpty()) {
                    drawTextRun(canvas, sb.toString(), runStartX, y + baseline, currentFgColor, currentFontType, currentBold, currentItalic, currentUnderline, currentStrike, charWidth)
                    sb.setLength(0)
                }
                
                // Draw wide char
                drawTextRun(canvas, char.toString(), x + (charWidth / 2), y + baseline, fgColor, fontType, isBold, isItalic, isUnderline, isStrike, actualCharWidth)
                
                // Reset run
                runStartX = x + actualCharWidth
            } else {
                sb.append(char)
            }
            
            x += actualCharWidth
        }
        
        // Flush final run
        if (sb.isNotEmpty()) {
            drawTextRun(canvas, sb.toString(), runStartX, y + baseline, currentFgColor, currentFontType, currentBold, currentItalic, currentUnderline, currentStrike, charWidth)
        }
    }
    
    // Helper to calculate X offset for a column (for BG pass)
    private fun getXOffsetForCol(line: Array<TerminalChar>, col: Int, charWidth: Float): Float {
        var offset = 0f
        for (i in 0 until col) {
            offset += charWidth * textMetrics.getCellWidth(line[i].char)
        }
        return offset
    }

    private fun drawTextRun(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        color: Int,
        fontType: Int,
        isBold: Boolean,
        isItalic: Boolean,
        isUnderline: Boolean,
        isStrike: Boolean,
        charWidth: Float // Only used for decorations on wide chars
    ) {
        textMetrics.applyStyle(isBold, isItalic)
        textMetrics.setFont(fontType)
        textPaint.color = color
        
        canvas.drawText(text, x, y, textPaint)
        
        val runWidth = if (text.length == 1) charWidth else text.length * textMetrics.charWidth
        
        if (isUnderline) {
            val underlineY = y + 2
            canvas.drawLine(x, underlineY, x + runWidth, underlineY, textPaint)
        }
        
        if (isStrike) {
            val strikeY = y - textMetrics.charHeight / 2
            canvas.drawLine(x, strikeY, x + runWidth, strikeY, textPaint)
        }
        
        textMetrics.resetStyle()
    }
    
    private fun drawChar(canvas: Canvas, termChar: TerminalChar, x: Float, y: Float, charWidth: Float = textMetrics.charWidth) {
        // Legacy method, kept if needed but drawLine now uses drawTextRun
        // We can remove it or redirect.
    }
    
    private fun drawSelection(canvas: Canvas, charWidth: Float, charHeight: Float) {
        val selection = selectionManager.selection?.normalize() ?: return
        val em = emulator ?: return
        val fullContent = em.getFullContent()
        val historySize = em.getHistorySize()
        
        val startRow = (scrollOffsetY / charHeight).toInt()
        
        for (row in selection.startRow..selection.endRow) {
            val exactY = row * charHeight - scrollOffsetY
            val y = kotlin.math.round(exactY)
            
            val startCol = if (row == selection.startRow) selection.startCol else 0
            val endCol = if (row == selection.endRow) {
                selection.endCol
            } else {
                fullContent.getOrNull(row)?.size ?: 0
            }
            
            val line = fullContent.getOrNull(row) ?: continue
            var x1 = 0f
            var x2 = 0f
            
            for (col in 0 until startCol.coerceAtMost(line.size)) {
                val cellWidth = textMetrics.getCellWidth(line[col].char)
                x1 += charWidth * cellWidth
            }
            
            for (col in 0..endCol.coerceAtMost(line.size - 1)) {
                val cellWidth = textMetrics.getCellWidth(line[col].char)
                x2 += charWidth * cellWidth
            }
            
            canvas.drawRect(x1, y, x2, y + charHeight, selectionPaint)
        }
    }
    
    
    /**
     */
    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = CanvasTerminalView::class.java.name
        info.isClickable = false
        info.isFocusable = false
        info.isLongClickable = false
    }
    
    
    /**
     */
    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (!isAccessibilityEnabled()) {
            return super.dispatchHoverEvent(event)
        }
        
        terminalAccessibilityDelegate.let { delegate ->
            val virtualViewId = delegate.findVirtualViewAt(event.x, event.y)
            
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    if (virtualViewId != -1) {
                        accessibilityNodeProvider?.let { provider ->
                            provider.performAction(
                                virtualViewId,
                                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                                null
                            )
                        }
                        
                        val hoverEvent = android.view.accessibility.AccessibilityEvent.obtain(
                            android.view.accessibility.AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
                        )
                        hoverEvent.setSource(this, virtualViewId)
                        try {
                            parent?.requestSendAccessibilityEvent(this, hoverEvent)
                        } catch (_: IllegalStateException) {
                        }
                    }
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                }
            }
        }
        
        return super.dispatchHoverEvent(event)
    }
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = gestureHandler.onTouchEvent(event)
        val action = event.actionMasked
        
        if (action == MotionEvent.ACTION_DOWN) {
            touchDownX = event.x
            touchDownY = event.y
            hasMovedBeyondTouchSlop = false
            hadMultiTouch = false

            if (!hasFocus()) {
                requestFocus()
            }

            if (selectionManager.hasSelection()) {
                val charWidth = textMetrics.charWidth
                val charHeight = textMetrics.charHeight
                val centers = getSelectionHandleCenters(charWidth, charHeight)
                if (centers != null) {
                    val (start, end) = centers
                    val r = selectionHandleRadius * 2.4f
                    val r2 = r * r
                    val ds = (event.x - start.x) * (event.x - start.x) + (event.y - start.y) * (event.y - start.y)
                    val de = (event.x - end.x) * (event.x - end.x) + (event.y - end.y) * (event.y - end.y)
                    activeDragHandle = when {
                        ds <= r2 && de <= r2 -> if (ds <= de) DragHandle.START else DragHandle.END
                        ds <= r2 -> DragHandle.START
                        de <= r2 -> DragHandle.END
                        else -> DragHandle.NONE
                    }
                } else {
                    activeDragHandle = DragHandle.NONE
                }
            } else {
                activeDragHandle = DragHandle.NONE
            }
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            hadMultiTouch = true
            hasMovedBeyondTouchSlop = true
        }
        
        if (action == MotionEvent.ACTION_MOVE) {
            if (!hasMovedBeyondTouchSlop) {
                val dx = abs(event.x - touchDownX)
                val dy = abs(event.y - touchDownY)
                if (dx > touchSlop || dy > touchSlop) {
                    hasMovedBeyondTouchSlop = true
                }
            }
        }

        if (selectionManager.hasSelection() && action == MotionEvent.ACTION_MOVE) {
            isSelectionDragging = true
            lastSelectionTouchX = event.x
            lastSelectionTouchY = event.y

            val (row, col) = screenToTerminalCoords(event.x, event.y)
            when (activeDragHandle) {
                DragHandle.START -> selectionManager.setSelectionStart(row, col)
                DragHandle.END -> selectionManager.setSelectionEnd(row, col)
                else -> selectionManager.updateSelection(row, col)
            }
            actionMode?.invalidate()
            requestRender()
            updateAutoScrollForSelectionDrag()
            handled = true
        }
        
        if (action == MotionEvent.ACTION_UP) {
            if (selectionManager.hasSelection()) {
                showTextSelectionMenu()
            } else {
                val isClickGesture =
                    !hasMovedBeyondTouchSlop &&
                        !gestureHandler.isScaling &&
                        !hadMultiTouch
                if (isClickGesture) {
                    if (isFullscreenMode) {
                        showSoftKeyboard()
                    } else {
                        onRequestShowKeyboard?.invoke()
                    }
                }
            }

            activeDragHandle = DragHandle.NONE
            isSelectionDragging = false
            autoScrollDirection = 0
            autoScrollRunnable?.let { handler.removeCallbacks(it) }
            autoScrollRunnable = null
            hasMovedBeyondTouchSlop = false
            hadMultiTouch = false
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            activeDragHandle = DragHandle.NONE
            isSelectionDragging = false
            autoScrollDirection = 0
            autoScrollRunnable?.let { handler.removeCallbacks(it) }
            autoScrollRunnable = null
            hasMovedBeyondTouchSlop = false
            hadMultiTouch = false
        }
        
        return handled || super.onTouchEvent(event)
    }
    
    /**
     */
    private fun screenToTerminalCoords(x: Float, y: Float): Pair<Int, Int> {
        val em = emulator ?: return Pair(0, 0)
        val fullContent = em.getFullContent()
        val row = ((y + scrollOffsetY) / textMetrics.charHeight).toInt().coerceIn(0, fullContent.size - 1)
        
        val line = fullContent.getOrNull(row) ?: return Pair(row, 0)
        
        var currentX = 0f
        var col = 0
        val charWidth = textMetrics.charWidth
        
        for (i in line.indices) {
            val cellWidth = textMetrics.getCellWidth(line[i].char)
            val actualCharWidth = charWidth * cellWidth
            
            if (x < currentX + actualCharWidth / 2) {
                col = i
                break
            } else if (x < currentX + actualCharWidth) {
                col = i
                break
            }
            
            currentX += actualCharWidth
            col = i + 1
        }
        
        return Pair(row, col.coerceIn(0, line.size - 1))
    }
    
    /**
     * starttextselect
     */
    private fun startTextSelection(x: Float, y: Float) {
        val (row, col) = screenToTerminalCoords(x, y)
        selectionManager.startSelection(row, col)
        requestRender()
    }
    
    /**
     */
    private fun showTextSelectionMenu() {
        if (actionMode != null) return
        
        val callback = object : ActionMode.Callback2() {
            override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
                val selection = selectionManager.selection?.normalize()
                val em = emulator
                if (selection == null || em == null) {
                    outRect.set(0, 0, width, height)
                    return
                }

                val fullContent = em.getFullContent()
                val row = selection.endRow.coerceIn(0, fullContent.size - 1)
                val line = fullContent.getOrNull(row)
                if (line == null || line.isEmpty()) {
                    outRect.set(0, 0, width, height)
                    return
                }

                val col = selection.endCol.coerceIn(0, line.size - 1)
                val charWidth = textMetrics.charWidth
                val charHeight = textMetrics.charHeight

                val x = getXOffsetForCol(line, col, charWidth)
                val y = kotlin.math.round(row * charHeight - scrollOffsetY)
                val cellWidth = textMetrics.getCellWidth(line[col].char)
                val w = (charWidth * cellWidth).coerceAtLeast(charWidth)

                val left = x.toInt().coerceIn(0, width)
                val top = y.toInt().coerceIn(0, height)
                val right = (x + w).toInt().coerceIn(left, width)
                val bottom = (y + charHeight).toInt().coerceIn(top, height)

                outRect.set(left, top, right, bottom)
            }

            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(0, 1, 0, "Copy")
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                return false
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                when (item.itemId) {
                    1 -> {
                        copySelectedText()
                        mode.finish()
                        return true
                    }
                }
                return false
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                actionMode = null
                selectionManager.clearSelection()
                requestRender()
            }
        }

        actionMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            startActionMode(callback)
        }
    }
    
    /**
     */
    private fun copySelectedText() {
        val selection = selectionManager.selection?.normalize() ?: return
        val buffer = emulator?.getFullContent() ?: return
        
        val text = buildString {
            for (row in selection.startRow..selection.endRow) {
                if (row >= buffer.size) break

                val line = buffer[row]
                val startCol = if (row == selection.startRow) selection.startCol else 0
                val endCol = if (row == selection.endRow) selection.endCol else line.size - 1
                if (line.isEmpty()) {
                    if (row < selection.endRow) {
                        append('\n')
                    }
                    continue
                }
                if (endCol < startCol) {
                    if (row < selection.endRow) {
                        append('\n')
                    }
                    continue
                }
                
                for (col in startCol..endCol) {
                    if (col < line.size) {
                        append(line[col].char)
                    }
                }
                
                if (row < selection.endRow) {
                    append('\n')
                }
            }
        }
        
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }
    
    
    /**
     */
    private fun showSoftKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
    
    /**
     */
    fun hideSoftKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }
    
    /**
     */
    override fun onCreateInputConnection(outAttrs: EditorInfo?): InputConnection {
        outAttrs?.apply {
            inputType = EditorInfo.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        }
        
        return object : BaseInputConnection(this, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                text?.let { t ->
                    val str = t.toString()
                    // Many Android IMEs send Enter via commitText("\n") instead of
                    // sendKeyEvent(KEYCODE_ENTER).  Convert to \r so the PTY sees a
                    // proper carriage-return, which is what terminal programs expect.
                    val shouldSendCr = str == "\n" || str == "\r\n"
                    if (shouldSendCr) {
                        inputCallback?.invoke("\r")
                    } else if (str.isNotEmpty()) {
                        inputCallback?.invoke(str)
                    }
                    Unit
                }
                return true
            }
            
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0) {
                    inputCallback?.invoke("\u007F") // DEL character
                }
                return true
            }
            
            override fun sendKeyEvent(event: KeyEvent?): Boolean {
                event?.let {
                    when (it.action) {
                        KeyEvent.ACTION_DOWN -> {
                            when (it.keyCode) {
                                KeyEvent.KEYCODE_DEL -> {
                                    inputCallback?.invoke("\u007F")
                                    return true
                                }
                                KeyEvent.KEYCODE_ENTER -> {
                                    inputCallback?.invoke("\r")
                                    return true
                                }
                                KeyEvent.KEYCODE_DPAD_UP,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                KeyEvent.KEYCODE_DPAD_LEFT,
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (isFullscreenMode) {
                                        handleArrowKeyDown(it.keyCode)
                                        return true
                                    }
                                }
                            }
                        }
                        KeyEvent.ACTION_UP -> {
                            when (it.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP,
                                KeyEvent.KEYCODE_DPAD_DOWN,
                                KeyEvent.KEYCODE_DPAD_LEFT,
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (isFullscreenMode) {
                                        handleArrowKeyUp()
                                        return true
                                    }
                                }
                            }
                        }
                    }
                }
                return super.sendKeyEvent(event)
            }
        }
    }
    
    /**
     */
    private fun handleArrowKeyDown(keyCode: Int) {
        if (isArrowKeyPressed && currentArrowKey != keyCode) {
            handleArrowKeyUp()
        }
        
        currentArrowKey = keyCode
        isArrowKeyPressed = true
        
        sendArrowKey(keyCode)
        
        arrowKeyRepeatRunnable = object : Runnable {
            override fun run() {
                if (isArrowKeyPressed && currentArrowKey == keyCode) {
                    sendArrowKey(keyCode)
                    handler.postDelayed(this, repeatInterval)
                }
            }
        }
        handler.postDelayed(arrowKeyRepeatRunnable!!, longPressDelay)
    }
    
    /**
     */
    private fun handleArrowKeyUp() {
        isArrowKeyPressed = false
        currentArrowKey = null
        arrowKeyRepeatRunnable?.let {
            handler.removeCallbacks(it)
            arrowKeyRepeatRunnable = null
        }
    }
    
    /**
     */
    private fun sendArrowKey(keyCode: Int) {
        val escapeSequence = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> "\u001b[A"    // ESC [ A
            KeyEvent.KEYCODE_DPAD_DOWN -> "\u001b[B"  // ESC [ B
            KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C" // ESC [ C
            KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D"   // ESC [ D
            else -> return
        }
        inputCallback?.invoke(escapeSequence)
    }
    
    /**
     */
    override fun onCheckIsTextEditor(): Boolean {
        return isFullscreenMode
    }
    
    /**
     */
    private fun updateTerminalSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        val oldCharHeight = textMetrics.charHeight
        val currentScrollRows = if (oldCharHeight > 0) scrollOffsetY / oldCharHeight else 0f
        
        textMetrics.updateFromRenderConfig(config.copy(fontSize = config.fontSize * scaleFactor))

        val cols = (width / textMetrics.charWidth).toInt().coerceAtLeast(1)
        val rows = (height / textMetrics.charHeight).toInt().coerceAtLeast(1)
        
        if (rows == cachedRows && cols == cachedCols) {
            return
        }
        
        cachedRows = rows
        cachedCols = cols
        
        emulator?.resize(cols, rows)
        
        if (emulator != null) {
            val newCharHeight = textMetrics.charHeight
            val fullContentSize = emulator?.getFullContent()?.size ?: 0
            val maxScrollOffset = max(0f, fullContentSize * newCharHeight - height)
            
            scrollOffsetY = (currentScrollRows * newCharHeight).coerceIn(0f, maxScrollOffset)
        }
        
        val targetPty = pty
        Thread {
            try {
                targetPty?.setWindowSize(rows, cols)
            } catch (e: Exception) {
                Log.e("CanvasTerminalView", "Failed to update PTY window size", e)
            }
        }.start()
    }
}
