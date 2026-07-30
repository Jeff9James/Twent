package com.twent.voice.v2.perception

import android.view.accessibility.AccessibilityNodeInfo
import com.twent.voice.v2.engine.UiTreeWalker

/**
 * NeuralBridge-based ScreenAnalysis.
 * Contains compact UI tree representation + element lookup map.
 */
data class ScreenAnalysis(
    /** Compact tabular UI tree string (73% fewer tokens than verbose XML). */
    val uiRepresentation: String,
    /** Foreground app package name. */
    val foregroundApp: String,
    /** Total nodes in the UI tree. */
    val totalNodes: Int,
    /** Number of filtered elements shown. */
    val shownElements: Int,
    /** Element lookup map: index → AccessibilityNodeInfo for action execution. */
    val elementMap: MutableMap<Int, AccessibilityNodeInfo>,
    /** Screen width in pixels. */
    val screenWidth: Int,
    /** Screen height in pixels. */
    val screenHeight: Int,
    /** Keyboard open status. */
    val isKeyboardOpen: Boolean,
    /** Current activity name. */
    val activityName: String
)
