package com.twent.ui.features.chat.webview.workspace.editor

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.ScaleAnimation
import com.twent.util.AppLogger

/**
 */
class CodePane : HVScrollView, View.OnTouchListener, ScaleGestureDetector.OnScaleGestureListener {
    companion object {
        const val TAG = "CodePane_DEBUG"
        const val SCALE_MAX = 40.0f
        const val SCALE_MID = 20f
    }
    
    private var initScale = 5f
    
    private lateinit var mScaleGestureDetector: ScaleGestureDetector
    private var mScaleMatrix = SCALE_MID
    
    lateinit var mCodeText: CodeText
    private var mCodeTextMinHeight = 0
    private var mCodeTextMinWidth = 0
    
    private lateinit var delayer: TimeDelayer
    
    constructor(context: Context) : super(context) {
        init()
    }
    
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init()
    }
    
    private fun init() {
        isVerticalScrollBarEnabled = true
        
        val params = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        
        setBackgroundColor(0xFF333333.toInt())
        
        mCodeText = CodeText(context)
        mCodeText.setScrollView(this)
        addView(mCodeText)
        
        delayer = TimeDelayer(0)
        
        setOnTouchListener(this)
        mScaleGestureDetector = ScaleGestureDetector(context, this)
        setFlexible(false)
        setScale(mScaleMatrix)
        
        mCodeText.setPWidth(getScreenWidth())
        mCodeText.setPHeight(getScreenHeight())
        
        setScrollableOutsideChile(true)
    }
    
    /**
     */
    private fun getScreenWidth(): Int {
        return context.resources.displayMetrics.widthPixels
    }
    
    /**
     */
    private fun getScreenHeight(): Int {
        return context.resources.displayMetrics.heightPixels
    }
    
    override fun onDraw(canvas: Canvas) {
        val codeWidth = width - paddingLeft - paddingRight
        val codeHeight = height - paddingTop - paddingBottom

        if (mCodeTextMinHeight != codeHeight || mCodeTextMinWidth != codeWidth) {
            mCodeTextMinWidth = codeWidth
            mCodeTextMinHeight = codeHeight
            mCodeText.minimumWidth = mCodeTextMinWidth
            mCodeText.minimumHeight = mCodeTextMinHeight
            postInvalidate()
        }

        super.onDraw(canvas)
    }
    
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        mCodeText.postInvalidate()
    }
    
    /**
     */
    fun getCodeText(): CodeText {
        return mCodeText
    }
    
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setLanguage(language: String) {
        mCodeText.setLanguage(language)
    }

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        mScaleGestureDetector.onTouchEvent(event)
        
        return false
    }
    
    override fun onScale(detector: ScaleGestureDetector): Boolean {
        val oldScale = getScale()
        val scaleFactor = detector.scaleFactor

        if ((oldScale >= SCALE_MAX && scaleFactor > 1.0f) || (oldScale <= initScale && scaleFactor < 1.0f)) {
            return true
        }
        
        var newScale = oldScale * scaleFactor
        newScale = newScale.coerceIn(initScale, SCALE_MAX)

        if (newScale == oldScale) {
            return true
        }

        mScaleMatrix = newScale
        setScale(newScale)

        val effectiveScaleFactor = newScale / oldScale
        val focusX = detector.focusX
        val focusY = detector.focusY

        val newScrollX = ((scrollX + focusX) * effectiveScaleFactor - focusX).toInt()
        val newScrollY = ((scrollY + focusY) * effectiveScaleFactor - focusY).toInt()

        scrollTo(newScrollX, newScrollY)

        return true
    }
    
    override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
        delayer.updateLastTime()
        mCodeText.addRangDraw()
        return true
    }
    
    override fun onScaleEnd(detector: ScaleGestureDetector) {
        mCodeText.removeRangDraw()
    }
    
    /**
     */
    fun setScale(scale: Float = mScaleMatrix) {
        mScaleMatrix = scale
        val textSize = scale / 2.0f
        mCodeText.textSize = textSize
    }
    
    /**
     */
    fun getScale(): Float {
        return mScaleMatrix
    }
} 