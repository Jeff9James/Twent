package com.twent.voice.v2.actions

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.twent.services.automation.OperitAutomationService
import com.twent.voice.api.Finger
import com.twent.voice.utilities.SpeechCoordinator
import com.twent.voice.utilities.UserInputManager
import com.twent.voice.v2.ActionResult
import com.twent.voice.v2.perception.ScreenAnalysis
import com.twent.voice.intents.IntentRegistry
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import kotlinx.coroutines.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.system.measureTimeMillis
import kotlin.text.removePrefix

/**
 * Executes a pre-validated, type-safe Action command.
 * The 'when' block is exhaustive, ensuring every action is handled.
 */
class ActionExecutor(private val finger: Finger) {

    private fun getExtraInfo(node: AccessibilityNodeInfo): String {
        val infoParts = mutableListOf<String>()
        if (node.isCheckable) infoParts.add("checkable")
        if (node.isChecked) infoParts.add("checked")
        if (node.isClickable) infoParts.add("clickable")
        if (node.isEnabled) infoParts.add("enabled")
        if (node.isFocusable) infoParts.add("focusable")
        if (node.isFocused) infoParts.add("focused")
        if (node.isScrollable) infoParts.add("scrollable")
        if (node.isLongClickable) infoParts.add("long clickable")
        if (node.isSelected) infoParts.add("selected")

        return if (infoParts.isNotEmpty()) {
            "This element is ${infoParts.joinToString(", ")}."
        } else {
            ""
        }
    }

    private fun findPackageNameFromAppName(appName: String, context: Context): String? {
        val pm = context.packageManager
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

        // First, try for an exact match (case-insensitive)
        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString()
            if (label.equals(appName, ignoreCase = true)) {
                return appInfo.packageName
            }
        }

        // If no exact match, try for a partial match (contains)
        for (appInfo in packages) {
            val label = pm.getApplicationLabel(appInfo).toString()
            if (label.contains(appName, ignoreCase = true)) {
                return appInfo.packageName
            }
        }

        return null // Not found
    }

    private fun getVisibleText(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString() ?: ""
        val contentDesc = node.contentDescription?.toString() ?: ""
        // Prefer text, fall back to content description
        return (if (text.isNotBlank()) text else contentDesc).replace("\n", " ")
    }

    private fun getCenterFromNode(node: AccessibilityNodeInfo): Pair<Int, Int>? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) {
            return null // Node is not on screen or has no bounds
        }
        return Pair(bounds.centerX(), bounds.centerY())
    }

    /**
     * Executes a single action and returns the result.
     * @return An ActionResult detailing the outcome of the action.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun execute(
        action: Action,
        screenAnalysis: ScreenAnalysis,
        context: Context
    ): ActionResult {
        // This 'when' block now returns an ActionResult for every case.
        return when (action) {
            is Action.TapElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val service = OperitAutomationService.instance

                    var signatureBefore = ""
                    var signatureAfter = ""
                    var screenChanged = false

                    // --- START: Time Measurement ---
                    val diffTime = measureTimeMillis {
                        // 1. GET SIGNATURE (The entire XML tree)
                        signatureBefore = service?.getWindowHierarchySignature() ?: ""

                        // 2. ATTEMPT 1: Polite Accessibility Action
                        elementNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

                        // 3. WAIT & VERIFY
                        // We wait for the app to process the click and update the UI
                        delay(100)

                        signatureAfter = service?.getWindowHierarchySignature() ?: ""

                        // If the XML strings are different, the screen changed.
                        screenChanged = signatureBefore != signatureAfter
                    }

                    // --- LOG THE RESULT ---
                    Log.d("ActionExecutor", "Signature diff + 100ms delay took ${diffTime}ms. Screen changed: $screenChanged")

                    if (screenChanged) {
                        ActionResult(longTermMemory = "Clicked element '$text'. Screen updated successfully.")
                    } else {
                        // 4. ESCALATE: BRUTE FORCE TAP
                        // The XML is identical, so the app ignored the click.
                        val center = getCenterFromNode(elementNode)
                        if (center != null) {
                            finger.tap(center.first, center.second)
                            delay(500) // Wait for the physical tap to register
                            ActionResult(longTermMemory = "Accessibility click failed (screen didn't change). Escalated to physical tap at ${center.first},${center.second} on '$text'.")
                        } else {
                            ActionResult(error = "Click sent to '$text' but screen did not change, and cannot find coordinates for physical retry.")
                        }
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found.")
                }
            }

            is Action.LongPressElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val resourceId = elementNode.viewIdResourceName ?: ""
                    val extraInfo = getExtraInfo(elementNode)
                    val className = (elementNode.className ?: "").removePrefix("android.")

                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        elementNode.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                        ActionResult(longTermMemory = "Long-pressed element text:$text <$resourceId> <$extraInfo> <$className>")
                    } else {
                        ActionResult(error = "Element with ID ${action.elementId} has no visible bounds.")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found in the current screen state.")
                }
            }

            is Action.Speak -> {
                val message = action.message
                runBlocking {
                    SpeechCoordinator.getInstance(context).speakToUser(message)
                }
                ActionResult(longTermMemory = "Spoke the message: \"${message.take(50)}...\"")
            }

            is Action.Ask -> {
                val question = action.question
                val userResponse = withContext(Dispatchers.IO) {
                    val userInputManager = UserInputManager(context)
                    userInputManager.askQuestion(question)
                }
                val memory = "Asked user: '$question'. User responded: '$userResponse'."
                ActionResult(
                    longTermMemory = memory,
                    extractedContent = userResponse,
                    includeExtractedContentOnlyOnce = true
                )
            }

            is Action.OpenApp -> {
                val packageName = findPackageNameFromAppName(action.appName, context)
                if (packageName != null) {
                    val success = finger.openApp(packageName)
                    if (success) {
                        ActionResult(longTermMemory = "Opened app '${action.appName}'.")
                    } else {
                        ActionResult(error = "Failed to open app '${action.appName}' (package: $packageName). Maybe try using different name or use app drawer by scrolling up.")
                    }
                } else {
                    ActionResult(error = "App '${action.appName}' not found. Maybe try using different name or use app drawer by scrolling up.")
                }
            }

            Action.Back -> {
                finger.back()
                ActionResult(longTermMemory = "Pressed the back button.")
            }

            Action.Home -> {
                finger.home()
                ActionResult(longTermMemory = "Pressed the home button.")
            }

            Action.SwitchApp -> {
                finger.switchApp()
                ActionResult(longTermMemory = "Opened the app switcher.")
            }

            Action.Wait -> {
                delay(5_000)
                ActionResult(longTermMemory = "Waited for 5 seconds.")
            }

            is Action.ScrollDown -> {
                finger.scrollDown(action.amount)
                ActionResult(longTermMemory = "Scrolled down by ${action.amount} pixels.")
            }

            is Action.ScrollUp -> {
                finger.scrollUp(action.amount)
                ActionResult(longTermMemory = "Scrolled up by ${action.amount} pixels.")
            }

            is Action.SearchGoogle -> {
                finger.openApp("com.android.chrome")
                ActionResult(longTermMemory = "Opened Chrome to search Google.")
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
                finger.type(action.text)
                ActionResult(longTermMemory = "Input text ${action.text}.")
            }

            is Action.TapElementInputTextPressEnter -> {
                val elementNode = screenAnalysis.elementMap[action.index]
                if (elementNode != null) {
                    val text = getVisibleText(elementNode)
                    val resourceId = elementNode.viewIdResourceName ?: ""
                    val extraInfo = getExtraInfo(elementNode)
                    val className = (elementNode.className ?: "").removePrefix("android.")

                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        elementNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        delay(200)
                        finger.type(action.text)
                        delay(100)
                        finger.enter()
                        ActionResult(longTermMemory = "Tapped, typed '${action.text}', and pressed Enter on element: text:$text <$resourceId> <$extraInfo> <$className>.")
                    } else {
                        ActionResult(error = "Element with ID ${action.index} has no visible bounds.")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.index} for input not found.")
                }
            }

            is Action.LaunchIntent -> {
                val name = action.intentName
                val params = action.parameters
                val appIntent = IntentRegistry.findByName(context, name)
                if (appIntent == null) {
                    return ActionResult(error = "Intent '$name' not found. Check intents catalog for valid names.")
                }
                val intent = appIntent.buildIntent(context, params)
                return if (intent == null) {
                    ActionResult(error = "Intent '$name' missing or invalid parameters: ${params}")
                } else {
                    try {
                        val launchSuccess = finger.launchIntent(intent)
                        if (launchSuccess) {
                            ActionResult(longTermMemory = "Launched intent '$name' with params ${params}")
                        } else {
                            ActionResult(error = "Failed to launch intent '$name' with params ${params}")
                        }
                    } catch (t: Throwable) {
                        ActionResult(error = "Failed to launch intent '$name': ${t.message}")
                    }
                }
            }

            is Action.TapAt -> {
                finger.tap(action.x, action.y)
                ActionResult(longTermMemory = "Tapped at (${action.x}, ${action.y})")
            }

            is Action.LongPressAt -> {
                finger.longPress(action.x, action.y)
                ActionResult(longTermMemory = "Long pressed at (${action.x}, ${action.y}) for ${action.durationMs}ms")
            }

            is Action.DoubleTapAt -> {
                finger.tap(action.x, action.y)
                delay(200)
                finger.tap(action.x, action.y)
                ActionResult(longTermMemory = "Double tapped at (${action.x}, ${action.y})")
            }

            is Action.MultiTapAt -> {
                val count = action.count.coerceIn(1, 10)
                val delayMs = action.delayMs.coerceIn(50, 1000)
                for (i in 0 until count) {
                    finger.tap(action.x, action.y)
                    if (i < count - 1) delay(delayMs)
                }
                ActionResult(longTermMemory = "Multi-tapped ${count}x at (${action.x}, ${action.y}) with ${delayMs}ms delay")
            }

            is Action.MultiTapElement -> {
                val elementNode = screenAnalysis.elementMap[action.elementId]
                if (elementNode != null) {
                    val center = getCenterFromNode(elementNode)
                    if (center != null) {
                        val count = action.count.coerceIn(1, 10)
                        val delayMs = action.delayMs.coerceIn(50, 1000)
                        for (i in 0 until count) {
                            finger.tap(center.first, center.second)
                            if (i < count - 1) delay(delayMs)
                        }
                        val text = getVisibleText(elementNode)
                        ActionResult(longTermMemory = "Multi-tapped element '$text' ${count}x with ${delayMs}ms delay")
                    } else {
                        ActionResult(error = "Element with ID ${action.elementId} has no visible bounds.")
                    }
                } else {
                    ActionResult(error = "Element with ID ${action.elementId} not found.")
                }
            }

            is Action.HoldAt -> {
                finger.longPress(action.x, action.y)
                ActionResult(longTermMemory = "Held at (${action.x}, ${action.y}) for ${action.durationMs}ms")
            }

            is Action.Swipe -> {
                finger.swipe(action.startX, action.startY, action.endX, action.endY, action.durationMs.toInt())
                ActionResult(longTermMemory = "Swiped from (${action.startX}, ${action.startY}) to (${action.endX}, ${action.endY})")
            }

            is Action.SwipeLeft -> {
                finger.swipeLeft(action.pixels)
                ActionResult(longTermMemory = "Swiped left ${action.pixels} pixels")
            }

            is Action.SwipeRight -> {
                finger.swipeRight(action.pixels)
                ActionResult(longTermMemory = "Swiped right ${action.pixels} pixels")
            }

            is Action.PressKey -> {
                when (action.key.lowercase()) {
                    "enter" -> finger.enter()
                    "back" -> finger.back()
                    "home" -> finger.home()
                    "recents", "switch_app" -> finger.switchApp()
                }
                ActionResult(longTermMemory = "Pressed key: ${action.key}")
            }

            is Action.LaunchUrlInBrowser -> {
                try {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                    intent.data = android.net.Uri.parse(action.url)
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    ActionResult(longTermMemory = "Opened URL in default browser: ${action.url}")
                } catch (e: Exception) {
                    ActionResult(error = "Failed to launch URL in browser: ${e.message}")
                }
            }

            is Action.CaptureScreenshot -> {
                try {
                    val screenshotDir = android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_PICTURES
                    )
                    val filename = action.saveAs ?: "operit_screenshot_${System.currentTimeMillis()}.png"
                    val file = java.io.File(screenshotDir, filename)

                    val process = java.lang.ProcessBuilder("screencap", "-p", file.absolutePath).start()
                    process.waitFor()

                    if (file.exists() && file.length() > 0) {
                        ActionResult(
                            longTermMemory = "Screenshot captured and saved to ${file.absolutePath}.",
                            extractedContent = file.absolutePath,
                            includeExtractedContentOnlyOnce = true
                        )
                    } else {
                        ActionResult(error = "Screenshot capture failed: file not created or empty.")
                    }
                } catch (e: Exception) {
                    ActionResult(error = "Failed to capture screenshot: ${e.message}")
                }
            }

            // ========== Extended UI Automation Tools (bridged through AIToolHandler) ==========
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

            is Action.DelegateToChat -> {
                try {
                    Log.d(TAG, "🔄 delegate_to_chat: Starting delegation...")
                    val executor = AgentRunExecutor(context)
                    val run = AgentRun(
                        initialMessage = action.taskDescription,
                        isSubTask = true,
                        depth = 1,
                    )
                    Log.d("ActionExecutor", "delegate_to_chat: delegating to chat agent, run=${run.runId}")
                    val result = withContext(Dispatchers.IO) {
                        executor.execute(run).first()
                    }
                    Log.d("ActionExecutor", "delegate_to_chat: completed in ${result.durationMs}ms")
                    ActionResult(
                        longTermMemory = "Delegated to chat agent: \"${action.taskDescription.take(80)}...\" → Result: ${result.finalMessage.take(200)}",
                        extractedContent = result.finalMessage,
                        includeExtractedContentOnlyOnce = true
                    )
                } catch (e: Exception) {
                    Log.e("ActionExecutor", "delegate_to_chat failed", e)
                    ActionResult(error = "Failed to delegate to chat agent: ${e.message ?: "unknown error"}")
                }
            }
        }
    }

    /**
     * Helper function to execute a tool via AIToolHandler and convert the result to ActionResult
     */
    private fun executeViaAIToolHandler(toolName: String, params: Map<String, String>, context: Context): ActionResult {
        return try {
            val toolHandler = com.twent.core.tools.AIToolHandler.getInstance(context)
            val toolParams = params.map { (key, value) ->
                com.twent.data.model.ToolParameter(name = key, value = value)
            }
            val aiTool = com.twent.data.model.AITool(
                name = toolName,
                parameters = toolParams
            )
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
