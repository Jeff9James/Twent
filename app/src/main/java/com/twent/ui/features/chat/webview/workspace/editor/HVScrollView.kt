package com.twent.ui.features.chat.webview.workspace.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewParent
import android.view.animation.AnimationUtils
import android.view.animation.TranslateAnimation
import android.widget.FrameLayout
import android.widget.Scroller
import androidx.customview.view.AbsSavedState as BaseSavedState
import com.twent.util.AppLogger

/**
 */
open class HVScrollView : FrameLayout {
    companion object {
        const val TAG = "HVScrollView_DEBUG"
        const val ANIMATED_SCROLL_GAP = 250
        const val MAX_SCROLL_FACTOR = 0.5f
        private const val INVALID_POINTER = -1
    }

    private var mLastScroll: Long = 0
    private val mTempRect = Rect()
    private lateinit var mScroller: Scroller

    /**
     */
    private var mScrollViewMovedFocus = false

    /**
     */
    private var mLastMotionY = 0f
    private var mLastMotionX = 0f

    /**
     */
    private var mIsLayoutDirty = true

    /**
     */
    private var mChildToScrollTo: View? = null

    /**
     */
    private var mIsBeingDragged = false

    /**
     */
    private var mVelocityTracker: VelocityTracker? = null

    /**
     */
    private var mFillViewport = false

    /**
     */
    private var mSmoothScrollingEnabled = true

    private var mTouchSlop = 0
    private var mMinimumVelocity = 0
    private var mMaximumVelocity = 0

    /**
     */
    private var mActivePointerId = INVALID_POINTER

    private var mFlingEnabled = true
    
    /**
     */
    private var inner: View? = null
    private val normal = Rect()
    
    /**
     */
    private var scrollableOutsideTouch = false
    
    /**
     */
    private var flexible = true
    
    private var lastEvenTime: Long = 0

    constructor(context: Context) : super(context) {
        initScrollView()
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs, 16842880) {
        initScrollView()
    }

    private fun initScrollView() {
        mScroller = Scroller(context)
        isFocusable = true
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        setWillNotDraw(false)
        val configuration = ViewConfiguration.get(context)
        mTouchSlop = configuration.scaledTouchSlop
        mMinimumVelocity = configuration.scaledMinimumFlingVelocity
        mMaximumVelocity = configuration.scaledMaximumFlingVelocity * 2
    }
    
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        AppLogger.d(TAG, "requestDisallowInterceptTouchEvent(disallow: $disallowIntercept)")
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    /**
     */
    fun setScrollableOutsideChile(b: Boolean) {
        scrollableOutsideTouch = b
    }
    
    /**
     */
    fun setFlexible(b: Boolean) {
        flexible = b
    }
    
    override fun getTopFadingEdgeStrength(): Float {
        if (childCount == 0) {
            return 0.0f
        }

        val length = verticalFadingEdgeLength
        return if (scrollY < length) {
            scrollY.toFloat() / length
        } else 1.0f
    }

    override fun getLeftFadingEdgeStrength(): Float {
        if (childCount == 0) {
            return 0.0f
        }

        val length = horizontalFadingEdgeLength
        return if (scrollX < length) {
            scrollX.toFloat() / length
        } else 1.0f
    }

    override fun getRightFadingEdgeStrength(): Float {
        if (childCount == 0) {
            return 0.0f
        }

        val length = horizontalFadingEdgeLength
        val rightEdge = width - paddingRight
        val span = getChildAt(0).right - scrollX - rightEdge
        return if (span < length) {
            span.toFloat() / length
        } else 1.0f
    }

    override fun getBottomFadingEdgeStrength(): Float {
        if (childCount == 0) {
            return 0.0f
        }

        val length = verticalFadingEdgeLength
        val bottomEdge = height - paddingBottom
        val span = getChildAt(0).bottom - scrollY - bottomEdge
        return if (span < length) {
            span.toFloat() / length
        } else 1.0f
    }

    /**
     */
    fun getMaxScrollAmountV(): Int {
        return (MAX_SCROLL_FACTOR * (bottom - top)).toInt()
    }

    fun getMaxScrollAmountH(): Int {
        return (MAX_SCROLL_FACTOR * (right - left)).toInt()
    }
    
    /**
     */
    private fun canScrollV(): Boolean {
        val child = getChildAt(0)
        if (child != null) {
            val childHeight = child.height
            return height < childHeight + paddingTop + paddingBottom
        }
        return false
    }

    private fun canScrollH(): Boolean {
        val child = getChildAt(0)
        if (child != null) {
            val childWidth = child.width
            return width < childWidth + paddingLeft + paddingRight
        }
        return false
    }

    /**
     *
     */
    fun isFillViewport(): Boolean {
        return mFillViewport
    }

    /**
     *
     */
    fun setFillViewport(fillViewport: Boolean) {
        if (fillViewport != mFillViewport) {
            mFillViewport = fillViewport
            requestLayout()
        }
    }

    /**
     */
    fun isSmoothScrollingEnabled(): Boolean {
        return mSmoothScrollingEnabled
    }

    /**
     *
     */
    fun setSmoothScrollingEnabled(smoothScrollingEnabled: Boolean) {
        mSmoothScrollingEnabled = smoothScrollingEnabled
    }
    
    fun isFlingEnabled(): Boolean {
        return mFlingEnabled
    }

    fun setFlingEnabled(flingEnabled: Boolean) {
        this.mFlingEnabled = flingEnabled
    }
    
    fun isNeedAnimation(): Boolean {
        return !normal.isEmpty
    }
    
    fun isNeedMove(): Boolean {
        if (inner != null) {
            val offsetX = inner!!.measuredWidth - width
            val scrollX = scrollX
            if (scrollX == 0 || scrollX == offsetX) {
                return true
            }

            val offsetY = inner!!.measuredHeight - height
            val scrollY = scrollY
            return scrollY == 0 || scrollY == offsetY
        }
        return false
    }
    
    fun animation() {
        val ta = TranslateAnimation(0f, -inner!!.left.toFloat(), 0f, -inner!!.top.toFloat())
        ta.duration = 200
        inner!!.startAnimation(ta)
        Handler(Looper.getMainLooper()).postDelayed({
            inner!!.clearAnimation()
            inner!!.layout(normal.left, normal.top, normal.right, normal.bottom)
            normal.setEmpty()
        }, 200)
    }
    
    override fun addView(child: View) {
        if (childCount > 0) {
            throw IllegalStateException("ScrollView can host only one direct child")
        }
        super.addView(child)
    }

    override fun addView(child: View, index: Int) {
        if (childCount > 0) {
            throw IllegalStateException("ScrollView can host only one direct child")
        }
        super.addView(child, index)
    }

    override fun addView(child: View, params: ViewGroup.LayoutParams) {
        if (childCount > 0) {
            throw IllegalStateException("ScrollView can host only one direct child")
        }
        super.addView(child, params)
    }

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        if (childCount > 0) {
            throw IllegalStateException("ScrollView can host only one direct child")
        }
        super.addView(child, index, params)
    }
    
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        if (!mFillViewport) {
            return
        }

        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        if (heightMode == MeasureSpec.UNSPECIFIED && widthMode == MeasureSpec.UNSPECIFIED) {
            return
        }

        if (childCount > 0) {
            val child = getChildAt(0)
            var height = measuredHeight
            var width = measuredWidth
            if (child.measuredHeight < height || child.measuredWidth < width) {
                width -= paddingLeft
                width -= paddingRight
                val childWidthMeasureSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)

                height -= paddingTop
                height -= paddingBottom
                val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)

                child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
            }
        }
    }
    
    override fun onFinishInflate() {
        super.onFinishInflate()
        if (childCount > 0) {
            inner = getChildAt(0)
        }
    }
    
    override fun measureChild(child: View, parentWidthMeasureSpec: Int, parentHeightMeasureSpec: Int) {
        val childWidthMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }

    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int
    ) {
        val lp = child.layoutParams as MarginLayoutParams
        val childWidthMeasureSpec = MeasureSpec.makeMeasureSpec(
            lp.leftMargin + lp.rightMargin,
            MeasureSpec.UNSPECIFIED
        )
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(
            lp.topMargin + lp.bottomMargin,
            MeasureSpec.UNSPECIFIED
        )
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }
    
    private fun inChild(x: Int, y: Int): Boolean {
        if (childCount > 0) {
            val scrollX = scrollX
            val scrollY = scrollY
            val child = getChildAt(0)
            return !(y < child.top - scrollY || y >= child.bottom - scrollY
                    || x < child.left - scrollX || x >= child.right - scrollX)
        }
        return false
    }
    
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        AppLogger.d(TAG, "onInterceptTouchEvent: received action=${ev.action}")

        val action = ev.action
        if (action == MotionEvent.ACTION_MOVE && mIsBeingDragged) {
            return true
        }

        when (action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_MOVE -> {
                val activePointerId = mActivePointerId
                if (activePointerId != INVALID_POINTER) {
                    val pointerIndex = ev.findPointerIndex(activePointerId)
                    if (pointerIndex != -1) {
                        val y = ev.getY(pointerIndex)
                        val yDiff = Math.abs(y - mLastMotionY).toInt()
                        if (yDiff > mTouchSlop) {
                            mIsBeingDragged = true
                        }

                        val x = ev.getX(pointerIndex)
                        val xDiff = Math.abs(x - mLastMotionX).toInt()
                        if (xDiff > mTouchSlop) {
                            mIsBeingDragged = true
                        }
                    }
                }
            }

            MotionEvent.ACTION_DOWN -> {
                val x = ev.x
                val y = ev.y
                if (!inChild(x.toInt(), y.toInt())) {
                    mIsBeingDragged = false
                } else {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    mLastMotionY = y
                    mLastMotionX = x
                    mActivePointerId = ev.getPointerId(0)

                    mIsBeingDragged = !mScroller.isFinished
                }
            }

            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                mIsBeingDragged = false
                mActivePointerId = INVALID_POINTER
            }
            MotionEvent.ACTION_POINTER_UP -> onSecondaryPointerUp(ev)
        }

        AppLogger.d(TAG, "onInterceptTouchEvent: returning mIsBeingDragged=$mIsBeingDragged for action=${ev.action}")
        return mIsBeingDragged
    }
    
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && ev.edgeFlags != 0) {
            return false
        }

        if (mVelocityTracker == null) {
            mVelocityTracker = VelocityTracker.obtain()
        }
        mVelocityTracker!!.addMovement(ev)

        val action = ev.action

        when (action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                val x = ev.x
                val y = ev.y

                // Crucial logic from Java reference: assignment within the condition
                mIsBeingDragged = inChild(x.toInt(), y.toInt())
                if (!mIsBeingDragged && !scrollableOutsideTouch) {
                    return false
                }

                if (System.currentTimeMillis() - lastEvenTime < 200) {
                    ev.action = MotionEvent.ACTION_CANCEL
                }
                lastEvenTime = System.currentTimeMillis()
                
                if (!mScroller.isFinished) {
                    mScroller.abortAnimation()
                }

                mLastMotionY = y
                mLastMotionX = x
                mActivePointerId = ev.getPointerId(0)
            }
            MotionEvent.ACTION_MOVE -> {
                if (mIsBeingDragged || scrollableOutsideTouch) {
                    val activePointerIndex = ev.findPointerIndex(mActivePointerId)
                    val y = ev.getY(activePointerIndex)
                    val deltaY = (mLastMotionY - y).toInt()
                    mLastMotionY = y

                    val x = ev.getX(activePointerIndex)
                    val deltaX = (mLastMotionX - x).toInt()
                    mLastMotionX = x
                    
                    scrollBy(deltaX, deltaY)
                    
                    if (isNeedMove() && flexible) {
                        if (normal.isEmpty) {
                            normal.set(inner!!.left, inner!!.top, inner!!.right, inner!!.bottom)
                        }
                        inner!!.layout(
                            inner!!.left - deltaX / 2,
                            inner!!.top - deltaY / 2,
                            inner!!.right - deltaX / 2,
                            inner!!.bottom - deltaY / 2
                        )
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mIsBeingDragged || scrollableOutsideTouch) {
                    if (mFlingEnabled) {
                        val velocityTracker = mVelocityTracker
                        velocityTracker!!.computeCurrentVelocity(1000, mMaximumVelocity.toFloat())
                        val initialVelocitx = velocityTracker.getXVelocity(mActivePointerId).toInt()
                        val initialVelocity = velocityTracker.getYVelocity(mActivePointerId).toInt()

                        if (childCount > 0) {
                            if (Math.abs(initialVelocitx) > mMinimumVelocity
                                || Math.abs(initialVelocity) > mMinimumVelocity
                            ) {
                                fling(-initialVelocitx, -initialVelocity)
                            }
                        }
                    }
                    if (isNeedAnimation()) {
                        animation()
                    }
                    mActivePointerId = INVALID_POINTER
                    mIsBeingDragged = false

                    if (mVelocityTracker != null) {
                        mVelocityTracker!!.recycle()
                        mVelocityTracker = null
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (mIsBeingDragged && childCount > 0) {
                    mActivePointerId = INVALID_POINTER
                    mIsBeingDragged = false
                    if (mVelocityTracker != null) {
                        mVelocityTracker!!.recycle()
                        mVelocityTracker = null
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> onSecondaryPointerUp(ev)
        }
        return true
    }
    
    private fun onSecondaryPointerUp(ev: MotionEvent) {
        val pointerIndex = (ev.action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val pointerId = ev.getPointerId(pointerIndex)
        if (pointerId == mActivePointerId) {
            val newPointerIndex = if (pointerIndex == 0) 1 else 0
            mLastMotionX = ev.getX(newPointerIndex)
            mLastMotionY = ev.getY(newPointerIndex)
            mActivePointerId = ev.getPointerId(newPointerIndex)
            if (mVelocityTracker != null) {
                mVelocityTracker!!.clear()
            }
        }
    }
    
    /**
     */
    fun fling(velocityX: Int, velocityY: Int) {
        if (childCount > 0) {
            val width = width - paddingRight - paddingLeft
            val right = getChildAt(0).width

            val height = height - paddingBottom - paddingTop
            val bottom = getChildAt(0).height
            
            mScroller.fling(
                scrollX, scrollY, velocityX, velocityY, 0,
                Math.max(0, right - width), 0, Math.max(0, bottom - height)
            )
            
            invalidate()
        }
    }
    
    override fun computeScroll() {
        if (mScroller.computeScrollOffset()) {
            //
            //
            //
            //
            val x = mScroller.currX
            val y = mScroller.currY

            if (childCount > 0) {
                val child = getChildAt(0)
                val clampedX = clamp(x, width - paddingRight - paddingLeft, child.width)
                val clampedY = clamp(y, height - paddingBottom - paddingTop, child.height)
                super.scrollTo(clampedX, clampedY)
            }
            
            awakenScrollBars()

            postInvalidate()
        }
    }
    
    /**
     */
    fun smoothScrollBy(dx: Int, dy: Int) {
        if (childCount == 0) {
            return
        }
        val duration = AnimationUtils.currentAnimationTimeMillis() - mLastScroll
        if (duration > ANIMATED_SCROLL_GAP) {
            val height = height - paddingBottom - paddingTop
            val bottom = getChildAt(0).height
            val maxY = Math.max(0, bottom - height)
            val scrollY = scrollY
            val newDy = Math.max(0, Math.min(scrollY + dy, maxY)) - scrollY

            val width = width - paddingRight - paddingLeft
            val right = getChildAt(0).width
            val maxX = Math.max(0, right - width)
            val scrollX = scrollX
            val newDx = Math.max(0, Math.min(scrollX + dx, maxX)) - scrollX

            mScroller.startScroll(scrollX, scrollY, newDx, newDy)
            invalidate()
        } else {
            if (!mScroller.isFinished) {
                mScroller.abortAnimation()
            }
            scrollBy(dx, dy)
        }
        mLastScroll = AnimationUtils.currentAnimationTimeMillis()
    }
    
    /**
     */
    fun smoothScrollTo(x: Int, y: Int) {
        smoothScrollBy(x - scrollX, y - scrollY)
    }
    
    /**
     */
    private fun clamp(n: Int, my: Int, child: Int): Int {
        if (my >= child || n < 0) {
            return 0
        }
        return if (my + n > child) {
            child - my
        } else n
    }
    
    override fun scrollTo(x: Int, y: Int) {
        if (childCount > 0) {
            val child = getChildAt(0)
            val clampedX = clamp(x, width - paddingRight - paddingLeft, child.width)
            val clampedY = clamp(y, height - paddingBottom - paddingTop, child.height)
            if (clampedX != scrollX || clampedY != scrollY) {
                super.scrollTo(clampedX, clampedY)
            }
        }
    }
    
    /**
     *
     * @param event keyevent。
     */
    fun executeKeyEvent(event: KeyEvent): Boolean {
        mTempRect.setEmpty()

        if (!canScrollV()) {
            if (isFocused && event.keyCode != KeyEvent.KEYCODE_BACK) {
                var currentFocused = findFocus()
                if (currentFocused === this) currentFocused = null
                val nextFocused = FocusFinder.getInstance().findNextFocus(
                    this, currentFocused,
                    View.FOCUS_DOWN
                )
                return nextFocused != null
                        && nextFocused !== this
                        && nextFocused.requestFocus(View.FOCUS_DOWN)
            }
            return false
        }

        val handled = false
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!event.isAltPressed) {
                        return arrowScrollV(View.FOCUS_UP)
                    } else {
                        return fullScrollV(View.FOCUS_UP)
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!event.isAltPressed) {
                        return arrowScrollV(View.FOCUS_DOWN)
                    } else {
                        return fullScrollV(View.FOCUS_DOWN)
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!event.isAltPressed) {
                        return arrowScrollH(View.FOCUS_LEFT)
                    } else {
                        return fullScrollH(View.FOCUS_LEFT)
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!event.isAltPressed) {
                        return arrowScrollH(View.FOCUS_RIGHT)
                    } else {
                        return fullScrollH(View.FOCUS_RIGHT)
                    }
                }
                KeyEvent.KEYCODE_SPACE -> {
                    pageScrollV(if (event.isShiftPressed) View.FOCUS_UP else View.FOCUS_DOWN)
                    return true
                }
            }
        }

        return handled
    }
    
    /**
     */
    override fun requestChildFocus(child: View, focused: View) {
        if (focused != null) {
            if (!mIsLayoutDirty) {
                scrollToChild(focused)
            } else {
                mChildToScrollTo = focused
            }
        }
        super.requestChildFocus(child, focused)
    }

    /**
     */
    override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean {
        rectangle.offset(child.left - child.scrollX, child.top - child.scrollY)

        return scrollToChildRect(rectangle, immediate)
    }

    override fun onRequestFocusInDescendants(direction: Int, previouslyFocusedRect: Rect?): Boolean {
        if (direction == View.FOCUS_FORWARD) {
            val direction2 = View.FOCUS_DOWN
            val focused = findFocus()
            val focusableRect = if (focused != null && focused !== this) {
                val focusedRect = mTempRect
                if (previouslyFocusedRect != null) {
                    focusedRect.set(previouslyFocusedRect)
                } else {
                    focusedRect.setEmpty()
                    focused.getFocusedRect(focusedRect)
                    offsetDescendantRectToMyCoords(focused, focusedRect)
                }
                focusedRect
            } else {
                previouslyFocusedRect
            }
            
            val nextFocused = FocusFinder.getInstance().findNextFocusFromRect(
                this, focusableRect, direction2
            )
            return nextFocused?.requestFocus(direction2, previouslyFocusedRect) ?: false
        } else {
            return super.onRequestFocusInDescendants(direction, previouslyFocusedRect)
        }
    }
    
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return super.dispatchKeyEvent(event) || executeKeyEvent(event)
    }
    
    /**
     */
    private fun scrollToChild(child: View) {
        child.getDrawingRect(mTempRect)

        offsetDescendantRectToMyCoords(child, mTempRect)

        val scrollDeltaV = computeScrollDeltaToGetChildRectOnScreenV(mTempRect)
        val scrollDeltaH = computeScrollDeltaToGetChildRectOnScreenH(mTempRect)

        if (scrollDeltaV != 0 || scrollDeltaH != 0) {
            scrollBy(scrollDeltaH, scrollDeltaV)
        }
    }
    
    /**
     */
    private fun scrollToChildRect(rect: Rect, immediate: Boolean): Boolean {
        val deltaV = computeScrollDeltaToGetChildRectOnScreenV(rect)
        val deltaH = computeScrollDeltaToGetChildRectOnScreenH(rect)
        val scroll = deltaV != 0 || deltaH != 0

        if (scroll) {
            if (immediate) {
                scrollBy(deltaH, deltaV)
            } else {
                smoothScrollBy(deltaH, deltaV)
            }
        }

        return scroll
    }
    
    /**
     */
    private fun computeScrollDeltaToGetChildRectOnScreenV(rect: Rect): Int {
        if (childCount == 0) return 0

        val height = height
        val screenTop = scrollY
        val screenBottom = screenTop + height

        val fadingEdge = verticalFadingEdgeLength

        if (rect.top < screenTop) {
            return rect.top - screenTop
        }

        if (rect.bottom > screenBottom) {
            return rect.bottom - screenBottom
        }

        return 0
    }

    /**
     */
    private fun computeScrollDeltaToGetChildRectOnScreenH(rect: Rect): Int {
        if (childCount == 0) return 0

        val width = width
        val screenLeft = scrollX
        val screenRight = screenLeft + width

        val fadingEdge = horizontalFadingEdgeLength

        if (rect.left < screenLeft) {
            return rect.left - screenLeft
        }

        if (rect.right > screenRight) {
            return rect.right - screenRight
        }

        return 0
    }
    
    /**
     */
    private fun arrowScrollV(direction: Int): Boolean {
        var currentFocused = findFocus()
        if (currentFocused === this) currentFocused = null

        val nextFocused = FocusFinder.getInstance().findNextFocus(this, currentFocused, direction)

        val maxJump = getMaxScrollAmountV()

        if (nextFocused != null && isWithinDeltaOfScreenV(nextFocused, maxJump, height)) {
            nextFocused.getDrawingRect(mTempRect)
            offsetDescendantRectToMyCoords(nextFocused, mTempRect)
            val scrollDelta = computeScrollDeltaToGetChildRectOnScreenV(mTempRect)
            doScrollY(scrollDelta)
            nextFocused.requestFocus(direction)
        } else {
            var scrollDelta = maxJump
            if (direction == View.FOCUS_UP && scrollY < scrollDelta) {
                scrollDelta = scrollY
            } else if (direction == View.FOCUS_DOWN) {
                if (childCount > 0) {
                    val child = getChildAt(0)
                    val daBottom = child.bottom
                    val screenBottom = scrollY + height
                    if (daBottom - screenBottom < maxJump) {
                        scrollDelta = daBottom - screenBottom
                    }
                }
            }
            if (scrollDelta == 0) {
                return false
            }
            doScrollY(if (direction == View.FOCUS_DOWN) scrollDelta else -scrollDelta)
        }

        if (currentFocused != null && currentFocused.isFocused && isOffScreenV(currentFocused)) {
            val descendantFocusability = descendantFocusability
            setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS)
            requestFocus()
            setDescendantFocusability(descendantFocusability)
        }
        return true
    }
    
    /**
     */
    private fun arrowScrollH(direction: Int): Boolean {
        var currentFocused = findFocus()
        if (currentFocused === this) currentFocused = null

        val nextFocused = FocusFinder.getInstance().findNextFocus(this, currentFocused, direction)

        val maxJump = getMaxScrollAmountH()

        if (nextFocused != null && isWithinDeltaOfScreenH(nextFocused, maxJump, width)) {
            nextFocused.getDrawingRect(mTempRect)
            offsetDescendantRectToMyCoords(nextFocused, mTempRect)
            val scrollDelta = computeScrollDeltaToGetChildRectOnScreenH(mTempRect)
            doScrollX(scrollDelta)
            nextFocused.requestFocus(direction)
        } else {
            var scrollDelta = maxJump
            if (direction == View.FOCUS_LEFT && scrollX < scrollDelta) {
                scrollDelta = scrollX
            } else if (direction == View.FOCUS_RIGHT) {
                if (childCount > 0) {
                    val child = getChildAt(0)
                    val daRight = child.right
                    val screenRight = scrollX + width
                    if (daRight - screenRight < maxJump) {
                        scrollDelta = daRight - screenRight
                    }
                }
            }
            if (scrollDelta == 0) {
                return false
            }
            doScrollX(if (direction == View.FOCUS_RIGHT) scrollDelta else -scrollDelta)
        }

        if (currentFocused != null && currentFocused.isFocused && isOffScreenH(currentFocused)) {
            val descendantFocusability = descendantFocusability
            setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS)
            requestFocus()
            setDescendantFocusability(descendantFocusability)
        }
        return true
    }
    
    /**
     */
    private fun isOffScreenV(descendant: View): Boolean {
        descendant.getDrawingRect(mTempRect)
        offsetDescendantRectToMyCoords(descendant, mTempRect)
        return mTempRect.bottom + 1 < scrollY || mTempRect.top - 1 > scrollY + height
    }
    
    /**
     */
    private fun isOffScreenH(descendant: View): Boolean {
        descendant.getDrawingRect(mTempRect)
        offsetDescendantRectToMyCoords(descendant, mTempRect)
        return mTempRect.right + 1 < scrollX || mTempRect.left - 1 > scrollX + width
    }
    
    /**
     */
    private fun isWithinDeltaOfScreenV(descendant: View, delta: Int, height: Int): Boolean {
        descendant.getDrawingRect(mTempRect)
        offsetDescendantRectToMyCoords(descendant, mTempRect)

        return (mTempRect.bottom + delta >= scrollY && mTempRect.top - delta <= scrollY + height)
    }
    
    /**
     */
    private fun isWithinDeltaOfScreenH(descendant: View, delta: Int, width: Int): Boolean {
        descendant.getDrawingRect(mTempRect)
        offsetDescendantRectToMyCoords(descendant, mTempRect)

        return (mTempRect.right + delta >= scrollX && mTempRect.left - delta <= scrollX + width)
    }
    
    /**
     */
    private fun fullScrollV(direction: Int): Boolean {
        val down = direction == View.FOCUS_DOWN
        val height = height

        mTempRect.top = 0
        mTempRect.bottom = height

        if (down) {
            val count = childCount
            if (count > 0) {
                val child = getChildAt(count - 1)
                mTempRect.bottom = child.bottom + paddingBottom
                mTempRect.top = mTempRect.bottom - height
            }
        }

        return scrollAndFocusV(direction, mTempRect.top, mTempRect.bottom)
    }
    
    /**
     */
    private fun fullScrollH(direction: Int): Boolean {
        val right = direction == View.FOCUS_RIGHT
        val width = width

        mTempRect.left = 0
        mTempRect.right = width

        if (right) {
            val count = childCount
            if (count > 0) {
                val child = getChildAt(count - 1)
                mTempRect.right = child.right + paddingRight
                mTempRect.left = mTempRect.right - width
            }
        }

        return scrollAndFocusH(direction, mTempRect.left, mTempRect.right)
    }
    
    /**
     */
    private fun scrollAndFocusV(direction: Int, top: Int, bottom: Int): Boolean {
        var handled = true

        val height = height
        val containerTop = scrollY
        val containerBottom = containerTop + height
        val up = direction == View.FOCUS_UP

        var newFocused: View? = findFocusableViewInBoundsV(up, top, bottom)
        if (newFocused == null) {
            newFocused = this
        }

        if (top >= containerTop && bottom <= containerBottom) {
            handled = false
        } else {
            val delta = if (up) top - containerTop else bottom - containerBottom
            doScrollY(delta)
        }

        if (newFocused !== findFocus()) newFocused?.requestFocus(direction)

        return handled
    }
    
    /**
     */
    private fun scrollAndFocusH(direction: Int, left: Int, right: Int): Boolean {
        var handled = true

        val width = width
        val containerLeft = scrollX
        val containerRight = containerLeft + width
        val goLeft = direction == View.FOCUS_LEFT

        var newFocused: View? = findFocusableViewInBoundsH(goLeft, left, right)
        if (newFocused == null) {
            newFocused = this
        }

        if (left >= containerLeft && right <= containerRight) {
            handled = false
        } else {
            val delta = if (goLeft) left - containerLeft else right - containerRight
            doScrollX(delta)
        }

        if (newFocused !== findFocus()) newFocused?.requestFocus(direction)

        return handled
    }
    
    /**
     */
    private fun findFocusableViewInBoundsV(up: Boolean, top: Int, bottom: Int): View? {
        val focusables = getFocusables(View.FOCUS_FORWARD)
        var focusCandidate: View? = null

        var foundFullyContainedFocusable = false

        for (view in focusables) {
            val viewTop = view.top
            val viewBottom = view.bottom

            if (top < viewBottom && viewTop < bottom) {
                val viewIsFullyContained = top < viewTop && viewBottom < bottom

                if (focusCandidate == null) {
                    focusCandidate = view
                    foundFullyContainedFocusable = viewIsFullyContained
                } else {
                    val viewIsCloserToBoundary = (up && viewTop < focusCandidate.top) ||
                            (!up && viewBottom > focusCandidate.bottom)

                    if (foundFullyContainedFocusable) {
                        if (viewIsFullyContained && viewIsCloserToBoundary) {
                            focusCandidate = view
                        }
                    } else {
                        if (viewIsFullyContained) {
                            focusCandidate = view
                            foundFullyContainedFocusable = true
                        } else if (viewIsCloserToBoundary) {
                            focusCandidate = view
                        }
                    }
                }
            }
        }

        return focusCandidate
    }
    
    /**
     */
    private fun findFocusableViewInBoundsH(leftFocus: Boolean, left: Int, right: Int): View? {
        val focusables = getFocusables(View.FOCUS_FORWARD)
        var focusCandidate: View? = null

        var foundFullyContainedFocusable = false

        for (view in focusables) {
            val viewLeft = view.left
            val viewRight = view.right

            if (left < viewRight && viewLeft < right) {
                val viewIsFullyContained = left < viewLeft && viewRight < right

                if (focusCandidate == null) {
                    focusCandidate = view
                    foundFullyContainedFocusable = viewIsFullyContained
                } else {
                    val viewIsCloserToBoundary = (leftFocus && viewLeft < focusCandidate.left) ||
                            (!leftFocus && viewRight > focusCandidate.right)

                    if (foundFullyContainedFocusable) {
                        if (viewIsFullyContained && viewIsCloserToBoundary) {
                            focusCandidate = view
                        }
                    } else {
                        if (viewIsFullyContained) {
                            focusCandidate = view
                            foundFullyContainedFocusable = true
                        } else if (viewIsCloserToBoundary) {
                            focusCandidate = view
                        }
                    }
                }
            }
        }

        return focusCandidate
    }
    
    /**
     */
    private fun pageScrollV(direction: Int) {
        val down = direction == View.FOCUS_DOWN
        val height = height

        if (down) {
            mTempRect.top = scrollY + height
            val count = childCount
            if (count > 0) {
                val child = getChildAt(count - 1)
                if (mTempRect.top + height > child.bottom) {
                    mTempRect.top = child.bottom - height
                }
            }
        } else {
            mTempRect.top = scrollY - height
            if (mTempRect.top < 0) {
                mTempRect.top = 0
            }
        }
        mTempRect.bottom = mTempRect.top + height

        scrollAndFocusV(direction, mTempRect.top, mTempRect.bottom)
    }
    
    /**
     */
    private fun doScrollY(delta: Int) {
        if (delta != 0) {
            if (mSmoothScrollingEnabled) {
                smoothScrollBy(0, delta)
            } else {
                scrollBy(0, delta)
            }
        }
    }
    
    /**
     */
    private fun doScrollX(delta: Int) {
        if (delta != 0) {
            if (mSmoothScrollingEnabled) {
                smoothScrollBy(delta, 0)
            } else {
                scrollBy(delta, 0)
            }
        }
    }
    
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        mIsLayoutDirty = false
        
        if (mChildToScrollTo != null && isViewDescendantOf(mChildToScrollTo!!, this)) {
            scrollToChild(mChildToScrollTo!!)
        }
        mChildToScrollTo = null

        if (!isLaidOut) {
            return
        }

        val scrollRange = getScrollRange()
        if (scrollY > scrollRange) {
            scrollTo(scrollX, scrollRange)
        } else if (scrollY < 0) {
            scrollTo(scrollX, 0)
        }
    }
    
    /**
     */
    private fun isViewDescendantOf(child: View, parent: View): Boolean {
        if (child === parent) {
            return true
        }

        val theParent = child.parent
        return (theParent is ViewGroup) && isViewDescendantOf(theParent as View, parent)
    }
    
    /**
     */
    private fun getScrollRange(): Int {
        var scrollRange = 0
        if (childCount > 0) {
            val child = getChildAt(0)
            scrollRange = Math.max(
                0,
                child.height - (height - paddingBottom - paddingTop)
            )
        }
        return scrollRange
    }
    
    /**
     */
    private fun getScrollRangeH(): Int {
        var scrollRange = 0
        if (childCount > 0) {
            val child = getChildAt(0)
            scrollRange = Math.max(
                0,
                child.width - (width - paddingRight - paddingLeft)
            )
        }
        return scrollRange
    }
    
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)

        val currentFocused = findFocus()
        if (null == currentFocused || this === currentFocused) {
            return
        }

    }
    
    /**
     */
    override fun draw(canvas: Canvas) {
        super.draw(canvas)
    }
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
    }
    
    /**
     * processsavestate
     */
    override fun onSaveInstanceState(): Parcelable {
        val superState = super.onSaveInstanceState()
        val ss = SavedState(superState)
        ss.scrollPositionX = scrollX
        ss.scrollPositionY = scrollY
        return ss
    }
    
    /**
     * processresumestate
     */
    override fun onRestoreInstanceState(state: Parcelable) {
        if (state !is SavedState) {
            super.onRestoreInstanceState(state)
            return
        }

        super.onRestoreInstanceState(state.superState)
        scrollTo(state.scrollPositionX, state.scrollPositionY)
    }
    
    /**
     */
    class SavedState : BaseSavedState {
        var scrollPositionX = 0
        var scrollPositionY = 0

        constructor(superState: Parcelable?) : super(superState)

        constructor(source: Parcel) : super(source) {
            scrollPositionX = source.readInt()
            scrollPositionY = source.readInt()
        }

        override fun writeToParcel(dest: Parcel, flags: Int) {
            super.writeToParcel(dest, flags)
            dest.writeInt(scrollPositionX)
            dest.writeInt(scrollPositionY)
        }

        companion object {
            @JvmField
            val CREATOR: Parcelable.Creator<SavedState> = object : Parcelable.Creator<SavedState> {
                override fun createFromParcel(source: Parcel): SavedState {
                    return SavedState(source)
                }

                override fun newArray(size: Int): Array<SavedState?> {
                    return arrayOfNulls(size)
                }
            }
        }
    }
} 