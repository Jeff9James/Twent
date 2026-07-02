package com.twent.ui.floating.ui.window.viewmodel

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.twent.ui.floating.FloatContext
import com.twent.ui.floating.ui.window.models.ResizeEdge
import com.twent.core.agent.UIAgentModeManager
import com.twent.services.automation.AutomationController
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class DraggableWindowState(
    val width: Dp,
    val height: Dp,
    val scale: Float,
)

class FloatingChatWindowModeViewModel(
    private val floatContext: FloatContext
) {
    private val context: Context
        get() = floatContext.chatService?.let {
            try {
                val field = it.javaClass.getDeclaredMethod("getApplicationContext")
                field.invoke(it) as? Context
            } catch (e: Exception) {
                null
            }
        } ?: floatContext.chatService?.let {
            try {
                val field = it.javaClass.getDeclaredMethod("getApplication")
                field.invoke(it) as? Context
            } catch (e: Exception) {
                null
            }
        } ?: android.app.Application()

    var windowState by mutableStateOf(
        DraggableWindowState(
            width = floatContext.windowWidthState,
            height = floatContext.windowHeightState,
            scale = floatContext.windowScale
        )
    )
        private set

    var isDragging by mutableStateOf(false)
        private set

    var titleBarHover by mutableStateOf(false)

    var closeButtonPressed by mutableStateOf(false)
    var closeHover by mutableStateOf(false)
    // minimizeHover removed — pebble minimize (MinimizeButton + FloatingChatBallMode) was deleted

    var streamUpdateTrigger by mutableStateOf(0)

    /**
     */
    fun syncWindowState() {
        if (!isDragging) {
            windowState = DraggableWindowState(
                width = floatContext.windowWidthState,
                height = floatContext.windowHeightState,
                scale = floatContext.windowScale
            )
        }
    }

    /**
     */
    fun startDragging() {
        isDragging = true
    }

    /**
     */
    fun endDragging() {
        isDragging = false
    }

    /**
     */
    fun startEdgeResize() {
        isDragging = true
        floatContext.isEdgeResizing = true
    }

    /**
     */
    fun endEdgeResize() {
        isDragging = false
        floatContext.isEdgeResizing = false
        floatContext.saveWindowState?.invoke()
    }

    /**
     */
    fun handleResize(newWidth: Dp, newHeight: Dp) {
        val maxWidth = (floatContext.screenWidth * 0.8f).coerceAtLeast(150.dp)
        val maxHeight = (floatContext.screenHeight * 0.8f).coerceAtLeast(200.dp)
        val constrainedWidth = newWidth.coerceIn(150.dp, maxWidth)
        val constrainedHeight = newHeight.coerceIn(200.dp, maxHeight)

        windowState = windowState.copy(
            width = constrainedWidth,
            height = constrainedHeight
        )
        floatContext.onResize(constrainedWidth, constrainedHeight)
    }

    /**
     */
    fun handleScaleChange(newScale: Float) {
        val oldScale = windowState.scale
        val constrainedScale = newScale.coerceIn(0.3f, 1.0f)

        if (kotlin.math.abs(oldScale - constrainedScale) < 0.01f) {
            return
        }

        windowState = windowState.copy(scale = constrainedScale)
        floatContext.onScaleChange(constrainedScale)
    }

    /**
     */
    fun toggleScale() {
        val newScale = when {
            windowState.scale <= 0.3f -> 0.5f
            windowState.scale <= 0.5f -> 0.7f
            windowState.scale <= 0.7f -> 1.0f
            else -> 0.3f
        }
        handleScaleChange(newScale)
    }

    /**
     */
    fun incrementStreamUpdateTrigger() {
        streamUpdateTrigger++
    }

    /**
     */
    fun handleMove(dx: Float, dy: Float) {
        floatContext.onMove(dx, dy, windowState.scale)
    }

    /**
     */
    fun toggleAttachmentPanel() {
        floatContext.showAttachmentPanel = !floatContext.showAttachmentPanel
    }

    /**
     */
    fun showInputDialog() {
        floatContext.showInputDialog = true
    }

    /**
     */
    fun hideInputDialog() {
        floatContext.showInputDialog = false
        floatContext.showAttachmentPanel = false
    }

    /**
     */
    fun startUIAutomation(task: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = AutomationController.getInstance(context)
                controller.runAutomationTask(
                    task = task,
                    maxSteps = 150,
                    onStatusChange = { status ->
                        AppLogger.d("UIAgent", "UI Automation: $status")
                    },
                    onComplete = { success, message ->
                        AppLogger.d("UIAgent", "UI Automation complete: success=$success, message=$message")
                        UIAgentModeManager.setEnabled(false)
                        UIAgentModeManager.setRunning(false)
                        UIAgentModeManager.notifyComplete(success)
                    }
                )
                UIAgentModeManager.setRunning(true)
            } catch (e: Exception) {
                AppLogger.e("UIAgent", "Failed to start UI automation", e)
                UIAgentModeManager.setEnabled(false)
            }
        }
    }
}

/**
 */
@Composable
fun rememberFloatingChatWindowModeViewModel(
    floatContext: FloatContext
): FloatingChatWindowModeViewModel {
    return remember(floatContext) {
        FloatingChatWindowModeViewModel(floatContext)
    }
}

