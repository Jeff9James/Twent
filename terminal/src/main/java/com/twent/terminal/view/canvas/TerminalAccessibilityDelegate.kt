package com.twent.terminal.view.canvas

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.twent.terminal.view.domain.ansi.AnsiTerminalEmulator
import com.twent.terminal.view.domain.ansi.TerminalChar

/**
 */
class TerminalAccessibilityDelegate(
    private val view: CanvasTerminalView,
    private val getEmulator: () -> AnsiTerminalEmulator?,
    private val getTextMetrics: () -> TextMetrics,
    private val getScrollOffsetY: () -> Float
) : View.AccessibilityDelegate() {

    private val nodeProvider = TerminalAccessibilityNodeProvider()

    private fun isAccessibilityEnabled(): Boolean {
        val manager = view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        return manager?.isEnabled == true
    }

    override fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProvider {
        return nodeProvider
    }

    /**
     */
    fun notifyContentChanged() {
        view.post {
            if (!isAccessibilityEnabled()) return@post
            try {
                view.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            } catch (_: IllegalStateException) {
            }
        }
    }

    /**
     */
    private inner class TerminalAccessibilityNodeProvider : AccessibilityNodeProvider() {

        private val HOST_VIEW_ID = -1
        private val VIRTUAL_NODE_ID_BASE = 1000
        
        private var currentAccessibilityFocusedVirtualViewId: Int = -1

        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            val emulator = getEmulator() ?: return null
            
            return when (virtualViewId) {
                HOST_VIEW_ID -> createHostNodeInfo()
                else -> createVirtualNodeInfo(virtualViewId, emulator)
            }
        }

        /**
         */
        private fun createHostNodeInfo(): AccessibilityNodeInfo {
            val info = AccessibilityNodeInfo.obtain(view)
            view.onInitializeAccessibilityNodeInfo(info)
            
            info.className = CanvasTerminalView::class.java.name
            
            info.isFocusable = false
            info.isAccessibilityFocused = false
            info.isClickable = false
            info.isLongClickable = false
            info.isEnabled = true
            
            val emulator = getEmulator()
            if (emulator != null) {
                val screenContent = emulator.getScreenContent()
                val visibleLines = screenContent.size
                
                for (i in 0 until visibleLines) {
                    info.addChild(view, VIRTUAL_NODE_ID_BASE + i)
                }
            }
            
            return info
        }

        /**
         */
        private fun createVirtualNodeInfo(
            virtualViewId: Int,
            emulator: AnsiTerminalEmulator
        ): AccessibilityNodeInfo? {
            val lineIndex = virtualViewId - VIRTUAL_NODE_ID_BASE
            val screenContent = emulator.getScreenContent()
            
            if (lineIndex < 0 || lineIndex >= screenContent.size) {
                return null
            }
            
            val info = AccessibilityNodeInfo.obtain(view, virtualViewId)
            info.setParent(view)
            info.className = "android.widget.TextView"
            info.packageName = view.context.packageName
            
            val lineContent = getLineText(screenContent[lineIndex])
            info.text = lineContent
            info.contentDescription = "${lineIndex + 1}: $lineContent"
            
            val bounds = getLineBounds(lineIndex)
            info.setBoundsInParent(bounds)
            
            val screenBounds = Rect(bounds)
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            screenBounds.offset(location[0], location[1])
            info.setBoundsInScreen(screenBounds)
            
            val isVisible = bounds.top >= 0 && bounds.top < view.height
            info.isVisibleToUser = isVisible
            info.isEnabled = true
            info.isFocusable = true
            
            info.isAccessibilityFocused = (virtualViewId == currentAccessibilityFocusedVirtualViewId)
            
            info.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            info.addAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
            
            return info
        }

        /**
         */
        private fun getLineText(line: Array<TerminalChar>): String {
            val sb = StringBuilder()
            for (terminalChar in line) {
                if (terminalChar.char != '\u0000' && terminalChar.char != ' ') {
                    sb.append(terminalChar.char)
                } else if (terminalChar.char == ' ') {
                    sb.append(' ')
                }
            }
            return sb.toString().trimEnd()
        }

        /**
         */
        private fun getLineBounds(lineIndex: Int): Rect {
            val emulator = getEmulator()
            val metrics = getTextMetrics()
            val charHeight = metrics.charHeight
            val scrollOffset = getScrollOffsetY()
            
            val historySize = emulator?.getHistorySize() ?: 0
            val absoluteRow = historySize + lineIndex
            
            val exactY = absoluteRow * charHeight - scrollOffset
            val top = exactY.toInt()
            val bottom = (exactY + charHeight).toInt()
            
            return Rect(
                0,
                top,
                view.width,
                bottom
            )
        }

        override fun performAction(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?
        ): Boolean {
            when (action) {
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (virtualViewId == HOST_VIEW_ID) {
                        return false
                    }
                    
                    if (currentAccessibilityFocusedVirtualViewId != -1) {
                        val oldFocusedId = currentAccessibilityFocusedVirtualViewId
                        currentAccessibilityFocusedVirtualViewId = -1
                        sendEventForVirtualView(oldFocusedId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                    }
                    
                    currentAccessibilityFocusedVirtualViewId = virtualViewId
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                    return true
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (virtualViewId == currentAccessibilityFocusedVirtualViewId) {
                        currentAccessibilityFocusedVirtualViewId = -1
                        sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                        return true
                    }
                    return false
                }
            }
            return false
        }

        /**
         */
        private fun sendEventForVirtualView(virtualViewId: Int, eventType: Int) {
            if (!isAccessibilityEnabled()) {
                return
            }

            val event = AccessibilityEvent.obtain(eventType)
            event.packageName = view.context.packageName
            event.className = "android.widget.TextView"
            
            event.setSource(view, virtualViewId)
            
            try {
                view.parent?.requestSendAccessibilityEvent(view, event)
            } catch (_: IllegalStateException) {
            }
        }
        
        /**
         */
        override fun findFocus(focus: Int): AccessibilityNodeInfo? {
            if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) {
                if (currentAccessibilityFocusedVirtualViewId != -1) {
                    return createAccessibilityNodeInfo(currentAccessibilityFocusedVirtualViewId)
                }
            }
            return null
        }
        
        /**
         */
        override fun findAccessibilityNodeInfosByText(
            text: String?,
            virtualViewId: Int
        ): List<AccessibilityNodeInfo>? {
            return null
        }
        
        /**
         */
        fun findVirtualViewAt(x: Float, y: Float): Int {
            val emulator = getEmulator() ?: return HOST_VIEW_ID
            val fullContent = emulator.getFullContent() // usingcompletecontent（includinghistory）
            val metrics = getTextMetrics()
            val charHeight = metrics.charHeight
            val scrollOffset = getScrollOffsetY()
            
            val absoluteRow = ((y + scrollOffset) / charHeight).toInt()
            
            val screenContent = emulator.getScreenContent()
            val historySize = emulator.getHistorySize()
            val visibleStartRow = (scrollOffset / charHeight).toInt()
            val lineIndex = absoluteRow - historySize
            
            if (lineIndex in 0 until screenContent.size) {
                return VIRTUAL_NODE_ID_BASE + lineIndex
            }
            
            return HOST_VIEW_ID
        }
        
        /**
         */
        fun clearAccessibilityFocus() {
            if (currentAccessibilityFocusedVirtualViewId != -1) {
                performAction(
                    currentAccessibilityFocusedVirtualViewId,
                    AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS,
                    null
                )
            }
        }
    }
    
    /**
     */
    fun findVirtualViewAt(x: Float, y: Float): Int {
        return nodeProvider.findVirtualViewAt(x, y)
    }
    
    /**
     */
    fun clearAccessibilityFocus() {
        nodeProvider.clearAccessibilityFocus()
    }
}
