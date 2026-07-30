package com.twent.voice.v2.engine

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log

/**
 * NeuralBridge-style GestureEngine.
 * Executes all gestures via AccessibilityService.dispatchGesture() (~2ms latency).
 *
 * Supported: tap, long press, double tap, swipe, pinch, drag.
 * All gestures are non-blocking — callbacks report completion.
 */
class GestureEngine(
    private val accessibilityService: AccessibilityService
) {
    companion object {
        private const val TAG = "GestureEngine"
        private const val TAP_DURATION_MS = 50L
        private const val LONG_PRESS_DURATION_MS = 1000L
        private const val DOUBLE_TAP_GAP_MS = 100L
        private const val SWIPE_DURATION_MS = 300L
    }

    fun executeTap(
        x: Float,
        y: Float,
        callback: GestureResultCallback? = null
    ) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        executeGesture(gesture, callback)
    }

    fun executeLongPress(
        x: Float,
        y: Float,
        durationMs: Long = LONG_PRESS_DURATION_MS,
        callback: GestureResultCallback? = null
    ) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        executeGesture(gesture, callback)
    }

    fun executeDoubleTap(
        x: Float,
        y: Float,
        callback: GestureResultCallback? = null
    ) {
        val firstStroke = GestureDescription.StrokeDescription(
            Path().apply { moveTo(x, y) }, 0, TAP_DURATION_MS
        )
        val secondStroke = GestureDescription.StrokeDescription(
            Path().apply { moveTo(x, y) },
            TAP_DURATION_MS + DOUBLE_TAP_GAP_MS,
            TAP_DURATION_MS
        )
        val gesture = GestureDescription.Builder()
            .addStroke(firstStroke)
            .addStroke(secondStroke)
            .build()
        executeGesture(gesture, callback)
    }

    fun executeSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = SWIPE_DURATION_MS,
        callback: GestureResultCallback? = null
    ) {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        executeGesture(gesture, callback)
    }

    fun executePinch(
        centerX: Float,
        centerY: Float,
        scale: Float,
        durationMs: Long = SWIPE_DURATION_MS,
        callback: GestureResultCallback? = null
    ) {
        val startDistance = 100f
        val endDistance = startDistance * scale

        val f1StartX = centerX - (if (scale > 1.0f) startDistance else endDistance) / 2
        val f1StartY = centerY - (if (scale > 1.0f) startDistance else endDistance) / 2
        val f1EndX = centerX - (if (scale > 1.0f) endDistance else startDistance) / 2
        val f1EndY = centerY - (if (scale > 1.0f) endDistance else startDistance) / 2

        val f2StartX = centerX + (if (scale > 1.0f) startDistance else endDistance) / 2
        val f2StartY = centerY + (if (scale > 1.0f) startDistance else endDistance) / 2
        val f2EndX = centerX + (if (scale > 1.0f) endDistance else startDistance) / 2
        val f2EndY = centerY + (if (scale > 1.0f) endDistance else startDistance) / 2

        val path1 = Path().apply { moveTo(f1StartX, f1StartY); lineTo(f1EndX, f1EndY) }
        val path2 = Path().apply { moveTo(f2StartX, f2StartY); lineTo(f2EndX, f2EndY) }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0, durationMs))
            .addStroke(GestureDescription.StrokeDescription(path2, 0, durationMs))
            .build()
        executeGesture(gesture, callback)
    }

    fun executeDrag(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        durationMs: Long = 1000L,
        callback: GestureResultCallback? = null
    ) {
        val path = Path().apply {
            moveTo(fromX, fromY)
            lineTo(toX, toY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        executeGesture(gesture, callback)
    }

    private fun executeGesture(
        gesture: GestureDescription,
        callback: GestureResultCallback?
    ) {
        val gestureCallback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Log.d(TAG, "Gesture completed")
                callback?.onCompleted(gestureDescription ?: gesture)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                Log.w(TAG, "Gesture cancelled")
                callback?.onCancelled(gestureDescription ?: gesture)
            }
        }
        val dispatched = accessibilityService.dispatchGesture(gesture, gestureCallback, null)
        if (!dispatched) {
            Log.e(TAG, "Failed to dispatch gesture")
            callback?.onCancelled(gesture)
        }
    }
}

interface GestureResultCallback {
    fun onCompleted(gesture: GestureDescription)
    fun onCancelled(gesture: GestureDescription)
}
