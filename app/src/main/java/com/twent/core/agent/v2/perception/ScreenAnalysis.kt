package com.twent.core.agent.v2.perception

import android.view.accessibility.AccessibilityNodeInfo

/**
 * A data class that holds a complete analysis of the screen at a single point in time.
 *
 * @param uiRepresentation A clean, LLM-friendly string describing the UI elements.
 * @param screenshot A bitmap of the current screen, used for vision models.
 * @param isKeyboardOpen True if the software keyboard is likely visible.
 * @param activityName The name of the current foreground activity for context.
 * @param elementMap A map from stable MD5 element IDs to AccessibilityNodeInfo,
 * allowing the ActionExecutor to find center coordinates for taps.
 * @param compactTree The compact tabular UI tree output from UiTreeWalker.
 * @param interactiveCount Number of interactive elements found.
 * @param totalCount Total number of elements in the tree.
 */
data class ScreenAnalysis(
    val uiRepresentation: String,
    val isKeyboardOpen: Boolean,
    val activityName: String,
    val elementMap: Map<String, AccessibilityNodeInfo>,
    val scrollUp: Int?,
    val scrollDown: Int?,
    val isLikelyEmpty: Boolean = false,
    val compactTree: String? = null,
    val interactiveCount: Int = 0,
    val totalCount: Int = 0
)
