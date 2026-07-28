package com.twent.core.agent.v2.perception

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Tappy-inspired coordinate mapping for the automation agent.
 *
 * Maps model output coordinates to device screen pixels. The model may
 * output coordinates in different spaces:
 *
 * 1. Normalized (0.0-1.0) — from vision models viewing screenshots
 * 2. Image-space pixels — from models viewing downscaled screenshots
 * 3. Direct device pixels — from the UI tree bounds
 *
 * This scaler handles cases 1 and 2. Case 3 needs no scaling since
 * the UI tree already provides device-pixel bounds.
 */
class AgentCoordinateScaler(
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val imageWidth: Int = screenWidth,
    private val imageHeight: Int = screenHeight
) {
    /**
     * Map normalized coordinates (0.0-1.0) to device screen pixels.
     */
    fun mapToScreen(normX: Float, normY: Float): Pair<Int, Int> {
        val x = (normX * screenWidth).toInt().coerceIn(0, screenWidth - 1)
        val y = (normY * screenHeight).toInt().coerceIn(0, screenHeight - 1)
        return Pair(x, y)
    }

    /**
     * Map image-space pixel coordinates to device screen pixels.
     * Used when the model views a screenshot of specific resolution.
     */
    fun mapFromImageToScreen(imageX: Int, imageY: Int): Pair<Int, Int> {
        val x = if (imageWidth > 0) (imageX.toLong() * screenWidth / imageWidth).toInt().coerceIn(0, screenWidth - 1) else imageX
        val y = if (imageHeight > 0) (imageY.toLong() * screenHeight / imageHeight).toInt().coerceIn(0, screenHeight - 1) else imageY
        return Pair(x, y)
    }

    /**
     * Get center coordinates from an AccessibilityNodeInfo element.
     * Returns device-pixel coordinates directly from the UI tree bounds.
     */
    fun getCenterFromNode(node: AccessibilityNodeInfo): Pair<Int, Int>? {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return null
        return Pair(bounds.centerX(), bounds.centerY())
    }

    companion object {
        fun fromScreenMetrics(context: android.content.Context): AgentCoordinateScaler {
            val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            return AgentCoordinateScaler(metrics.widthPixels, metrics.heightPixels)
        }
    }
}
