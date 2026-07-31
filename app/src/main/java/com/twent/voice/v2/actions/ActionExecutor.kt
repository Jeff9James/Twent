package com.twent.voice.v2.actions

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.twent.voice.utilities.SpeechCoordinator
import com.twent.voice.utilities.UserInputManager
import com.twent.voice.v2.ActionResult
import com.twent.voice.v2.engine.GestureEngine
import com.twent.voice.v2.engine.InputEngine
import com.twent.voice.v2.perception.ScreenAnalysis
import com.twent.voice.intents.IntentRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * NeuralBridge-based ActionExecutor.
 * Uses GestureEngine (dispatchGesture ~2ms) and InputEngine (multi-strategy text input).
 * Replaces the old performAction-based executor.
 */
class ActionExecutor(
    private val gestureEngineProvider: Lazy<GestureEngine>,
    private val inputEngineProvider: Lazy<InputEngine>
) {
    private val gestureEngine: GestureEngine get() = gestureEngineProvider.value
    private val inputEngine: InputEngine get() = inputEngineProvider.value
    companion object {
        private const val TAG = "ActionExecutor"
        private const val DEFAULT_TIMEOUT_MS = 5000L
    }

    /**
     * Execute gesture and wait for completion (suspend).
     * Bridges callback-based GestureEngine to coroutine world.
     */
    private suspend fun executeGestureAndWait(
        block: (com.twent.voice.v2.engine.GestureResultCallback) -> Unit
    ): Boolean = suspendCancellableCoroutine { cont ->
        block(object : com.twent.voice.v2.engine.GestureResultCallback {
            override fun onCompleted(gesture: android.accessibilityservice.GestureDescription) {
                if (cont.isActive) cont.resume(true)
            }
            override fun onCancelled(gesture: android.accessibilityservice.GestureDescription) {
                if (cont.isActive) cont.resume(false)
            }
        })
        cont.invokeOnCancellation { /* no-op: gesture runs to completion */ }
    }

    private fun findPackageNameFromAppName(appName: String, context: Context): String? {
        val pm = context.packageManager
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString()
            if (label.equals(appName, ignoreCase = true)) return appInfo.packageName
        }
        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString()
            if (label.contains(appName, ignoreCase = true)) return appInfo.packageName
        }
        return null
    }

    private fun getVisibleText(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString() ?: ""
        val contentDesc = node.contentDescription?.toString() ?: ""
        return (if (text.isNotBlank()) text else contentDesc).replace("\n", " ")
    }

    private fun getCenterFromNode(node: AccessibilityNodeInfo): Pair<Int, Int>? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return null
        return Pair(bounds.centerX(), bounds.centerY())
    }

    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun execute(
        action: Action,
        screenAnalysis: ScreenAnalysis,
        context: Context
    ): ActionResult {
        return when (action) {
            is Action.TapElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                            executeGestureAndWait { cb ->
                                gestureEngine.executeTap(center.first.toFloat(), center.second.toFloat(), cb)
                            }
                        } ?: false
                        if (success) {
                            ActionResult(longTermMemory = "Tapped element '$text' at ${center.first},${center.second}")
                        } else {
                            ActionResult(error = "Tap gesture was cancelled or timed out")
                        }
                    } else {
                        ActionResult(error = "Element '$text' has no visible bounds")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found")
                }
            }

            is Action.LongPressElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                            executeGestureAndWait { cb ->
                                gestureEngine.executeLongPress(center.first.toFloat(), center.second.toFloat(), 1000L, cb)
                            }
                        } ?: false
                        if (success) {
                            ActionResult(longTermMemory = "Long-pressed element '$text' at ${center.first},${center.second}")
                        } else {
                            ActionResult(error = "Long press gesture failed")
                        }
                    } else {
                        ActionResult(error = "Element '$text' has no visible bounds")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found")
                }
            }

            is Action.Speak -> {
                val message = action.message
                kotlinx.coroutines.runBlocking {
                    SpeechCoordinator.getInstance(context).speakToUser(message)
                }
                ActionResult(longTermMemory = "Spoke: \"${message.take(50)}...\"")
            }

            is Action.Ask -> {
                val question = action.question
                val userResponse = withContext(Dispatchers.IO) {
                    val userInputManager = UserInputManager(context)
                    userInputManager.askQuestion(question)
                }
                ActionResult(
                    longTermMemory = "Asked: '$question'. Response: '$userResponse'.",
                    extractedContent = userResponse,
                    includeExtractedContentOnlyOnce = true
                )
            }

            is Action.OpenApp -> {
                val packageName = findPackageNameFromAppName(action.appName, context)
                if (packageName != null) {
                    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
                    if (intent != null) {
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        ActionResult(longTermMemory = "Opened app '${action.appName}'")
                    } else {
                        ActionResult(error = "No launch intent for '${action.appName}'")
                    }
                } else {
                    ActionResult(error = "App '${action.appName}' not found")
                }
            }

            Action.Back -> {
                val success = com.twent.services.automation.OperitAutomationService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    ?: false
                ActionResult(longTermMemory = "Pressed back")
            }

            Action.Home -> {
                val success = com.twent.services.automation.OperitAutomationService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                    ?: false
                ActionResult(longTermMemory = "Pressed home")
            }

            Action.SwitchApp -> {
                val success = com.twent.services.automation.OperitAutomationService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
                    ?: false
                ActionResult(longTermMemory = "Opened app switcher")
            }

            Action.Wait -> {
                delay(5_000)
                ActionResult(longTermMemory = "Waited 5 seconds")
            }

            is Action.ScrollDown -> {
                val dm = context.resources.displayMetrics
                val x = dm.widthPixels / 2f
                val startY = dm.heightPixels * 0.7f
                val endY = dm.heightPixels * 0.3f
                executeGestureAndWait { cb ->
                    gestureEngine.executeSwipe(x, startY, x, endY, 300L, cb)
                }
                ActionResult(longTermMemory = "Scrolled down")
            }

            is Action.ScrollUp -> {
                val dm = context.resources.displayMetrics
                val x = dm.widthPixels / 2f
                val startY = dm.heightPixels * 0.3f
                val endY = dm.heightPixels * 0.7f
                executeGestureAndWait { cb ->
                    gestureEngine.executeSwipe(x, startY, x, endY, 300L, cb)
                }
                ActionResult(longTermMemory = "Scrolled up")
            }

            is Action.SearchGoogle -> {
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.content.Uri.parse("https://www.google.com/search?q=${action.query}"))
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                ActionResult(longTermMemory = "Searched Google: '${action.query}'")
            }

            is Action.Done -> {
                ActionResult(
                    isDone = true,
                    success = action.success,
                    longTermMemory = "Task finished: ${action.text}",
                    attachments = action.filesToDisplay
                )
            }

            is Action.InputText -> {
                // Find focused editable element
                val service = com.twent.services.automation.OperitAutomationService.instance
                val focusedNode = service?.rootInActiveWindow?.findFocus(
                    AccessibilityNodeInfo.FOCUS_INPUT
                )
                if (focusedNode != null) {
                    val success = inputEngine.inputText(focusedNode, action.text)
                    @Suppress("DEPRECATION") focusedNode.recycle()
                    if (success) {
                        ActionResult(longTermMemory = "Typed '${action.text}'")
                    } else {
                        ActionResult(error = "Failed to input text")
                    }
                } else {
                    ActionResult(error = "No focused input field found")
                }
            }

            is Action.TapElementInputTextPressEnter -> {
                val elementNode = screenAnalysis.elementMap[action.index]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        // Tap to focus
                        executeGestureAndWait { cb ->
                            gestureEngine.executeTap(center.first.toFloat(), center.second.toFloat(), cb)
                        }
                        delay(50)
                        // Find the focused element and input text
                        val service = com.twent.services.automation.OperitAutomationService.instance
                        val focusedNode = service?.rootInActiveWindow?.findFocus(
                            AccessibilityNodeInfo.FOCUS_INPUT
                        ) ?: elementNode
                        inputEngine.inputText(focusedNode, action.text)
                        ActionResult(longTermMemory = "Tapped, typed '${action.text}' on '$text'")
                    } else {
                        ActionResult(error = "Element '$text' has no visible bounds")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.index} not found")
                }
            }

            is Action.LaunchIntent -> {
                val name = action.intentName
                val params = action.parameters
                val appIntent = IntentRegistry.findByName(context, name)
                if (appIntent == null) {
                    ActionResult(error = "Intent '$name' not found")
                } else {
                    val intent = appIntent.buildIntent(context, params)
                    if (intent == null) {
                        ActionResult(error = "Intent '$name' missing parameters: $params")
                    } else {
                        try {
                            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                            ActionResult(longTermMemory = "Launched intent '$name' with $params")
                        } catch (t: Throwable) {
                            ActionResult(error = "Failed to launch intent '$name': ${t.message}")
                        }
                    }
                }
            }

            is Action.TapAt -> {
                val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeTap(action.x.toFloat(), action.y.toFloat(), cb)
                    }
                } ?: false
                if (success) ActionResult(longTermMemory = "Tapped at (${action.x}, ${action.y})")
                else ActionResult(error = "Tap gesture failed")
            }

            is Action.LongPressAt -> {
                val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeLongPress(
                            action.x.toFloat(), action.y.toFloat(),
                            action.durationMs, cb
                        )
                    }
                } ?: false
                if (success) ActionResult(longTermMemory = "Long pressed at (${action.x}, ${action.y})")
                else ActionResult(error = "Long press failed")
            }

            is Action.DoubleTapAt -> {
                val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeDoubleTap(action.x.toFloat(), action.y.toFloat(), cb)
                    }
                } ?: false
                if (success) ActionResult(longTermMemory = "Double tapped at (${action.x}, ${action.y})")
                else ActionResult(error = "Double tap failed")
            }

            is Action.MultiTapAt -> {
                val count = action.count.coerceIn(1, 10)
                val delayMs = action.delayMs.coerceIn(50, 1000)
                for (i in 0 until count) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeTap(action.x.toFloat(), action.y.toFloat(), cb)
                    }
                    if (i < count - 1) delay(delayMs)
                }
                ActionResult(longTermMemory = "Multi-tapped ${count}x at (${action.x}, ${action.y})")
            }

            is Action.MultiTapElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        val count = action.count.coerceIn(1, 10)
                        val delayMs = action.delayMs.coerceIn(50, 1000)
                        for (i in 0 until count) {
                            executeGestureAndWait { cb ->
                                gestureEngine.executeTap(center.first.toFloat(), center.second.toFloat(), cb)
                            }
                            if (i < count - 1) delay(delayMs)
                        }
                        val text = getVisibleText(elementNode)
                        ActionResult(longTermMemory = "Multi-tapped element '$text' ${count}x")
                    } else {
                        ActionResult(error = "Element has no visible bounds")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found")
                }
            }

            is Action.HoldAt -> {
                val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeLongPress(
                            action.x.toFloat(), action.y.toFloat(),
                            action.durationMs, cb
                        )
                    }
                } ?: false
                if (success) ActionResult(longTermMemory = "Held at (${action.x}, ${action.y})")
                else ActionResult(error = "Hold failed")
            }

            is Action.Swipe -> {
                val success = withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
                    executeGestureAndWait { cb ->
                        gestureEngine.executeSwipe(
                            action.startX.toFloat(), action.startY.toFloat(),
                            action.endX.toFloat(), action.endY.toFloat(),
                            action.durationMs, cb
                        )
                    }
                } ?: false
                if (success) ActionResult(longTermMemory = "Swiped from (${action.startX},${action.startY}) to (${action.endX},${action.endY})")
                else ActionResult(error = "Swipe failed")
            }

            is Action.SwipeLeft -> {
                val dm = context.resources.displayMetrics
                val startX = (dm.widthPixels * 0.8).toInt()
                val startY = dm.heightPixels / 2
                val endX = startX - action.pixels
                executeGestureAndWait { cb ->
                    gestureEngine.executeSwipe(
                        startX.toFloat(), startY.toFloat(),
                        endX.toFloat(), startY.toFloat(), 300L, cb
                    )
                }
                ActionResult(longTermMemory = "Swiped left ${action.pixels} pixels")
            }

            is Action.SwipeRight -> {
                val dm = context.resources.displayMetrics
                val startX = (dm.widthPixels * 0.2).toInt()
                val startY = dm.heightPixels / 2
                val endX = startX + action.pixels
                executeGestureAndWait { cb ->
                    gestureEngine.executeSwipe(
                        startX.toFloat(), startY.toFloat(),
                        endX.toFloat(), startY.toFloat(), 300L, cb
                    )
                }
                ActionResult(longTermMemory = "Swiped right ${action.pixels} pixels")
            }

            is Action.PressKey -> {
                when (action.key.lowercase()) {
                    "enter" -> {
                        val focusedNode = com.twent.services.automation.OperitAutomationService.instance
                            ?.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                        inputEngine.pressKey("enter", focusedNode)
                        @Suppress("DEPRECATION") focusedNode?.recycle()
                    }
                    "back" -> {
                        com.twent.services.automation.OperitAutomationService.instance
                            ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    }
                    "home" -> {
                        com.twent.services.automation.OperitAutomationService.instance
                            ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                    }
                    "recents", "switch_app" -> {
                        com.twent.services.automation.OperitAutomationService.instance
                            ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
                    }
                }
                ActionResult(longTermMemory = "Pressed key: ${action.key}")
            }

            is Action.LaunchUrlInBrowser -> {
                try {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                    intent.data = android.net.Uri.parse(action.url)
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    ActionResult(longTermMemory = "Opened URL: ${action.url}")
                } catch (e: Exception) {
                    ActionResult(error = "Failed to launch URL: ${e.message}")
                }
            }

            is Action.CaptureScreenshot -> {
                ActionResult(longTermMemory = "Screenshot capture delegated to ScreenshotEngine")
            }

            // Extended UI Automation Tools
            is Action.ClickElement -> {
                val params = mutableMapOf<String, String>()
                action.index?.let { params["index"] = it.toString() }
                action.text?.let { params["text"] = it }
                action.contentDescription?.let { params["content_description"] = it }
                executeViaAIToolHandler("click_element", params, context)
            }

            is Action.ScrollLeft -> {
                executeViaAIToolHandler("scroll_left", mapOf("pixels" to action.pixels.toString()), context)
            }

            is Action.ScrollRight -> {
                executeViaAIToolHandler("scroll_right", mapOf("pixels" to action.pixels.toString()), context)
            }

            is Action.GetPageInfo -> {
                executeViaAIToolHandler("get_page_info", emptyMap(), context)
            }

            is Action.GetCurrentActivity -> {
                executeViaAIToolHandler("get_current_activity", emptyMap(), context)
            }
        }
    }

    private fun executeViaAIToolHandler(toolName: String, params: Map<String, String>, context: Context): ActionResult {
        return try {
            val toolHandler = com.twent.core.tools.AIToolHandler.getInstance(context)
            val toolParams = params.map { (key, value) ->
                com.twent.data.model.ToolParameter(name = key, value = value)
            }
            val aiTool = com.twent.data.model.AITool(name = toolName, parameters = toolParams)
            val result = toolHandler.executeTool(aiTool)
            if (result.success) {
                ActionResult(
                    longTermMemory = "Executed $toolName successfully.",
                    extractedContent = result.result.toString(),
                    includeExtractedContentOnlyOnce = true
                )
            } else {
                ActionResult(error = result.error ?: "Tool execution failed: $toolName")
            }
        } catch (e: Exception) {
            ActionResult(error = "Failed to execute $toolName: ${e.message}")
        }
    }
}
