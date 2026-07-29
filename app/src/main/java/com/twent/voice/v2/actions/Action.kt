package com.twent.voice.v2.actions

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.*
import kotlin.reflect.KClass

// Data class to hold parameter metadata without reflection
data class ParamSpec(val name: String, val type: KClass<*>, val description: String)

/**
 * A sealed class representing all possible type-safe commands the agent can execute.
 * It is annotated to use the custom, data-driven ActionSerializer.
 *
 * This is restricted to UI automation actions only — no filesystem, SSH, HTTP,
 * Automations, chat management, memory, or other non-UI capabilities.
 */
@Serializable(with = Action.ActionSerializer::class)
sealed class Action {
    // Core UI Automation
    data class LongPressElement(val elementId: Int) : Action()
    data class TapElement(val elementId: Int) : Action()
    data object SwitchApp : Action()
    data object Back : Action()
    data object Home : Action()
    data object Wait : Action()
    data class Speak(val message: String) : Action()
    data class Ask(val question: String) : Action()
    data class OpenApp(val appName: String) : Action()
    data class ScrollDown(val amount: Int) : Action()
    data class ScrollUp(val amount: Int) : Action()
    data class SearchGoogle(val query: String) : Action()
    data class TapElementInputTextPressEnter(val index: Int, val text: String) : Action()
    data class InputText(val text: String) : Action()
    data class Done(val success: Boolean, val text: String, val filesToDisplay: List<String>? = null) : Action()
    data class LaunchIntent(val intentName: String, val parameters: Map<String, String>) : Action()

    // Coordinate-based UI Automation
    data class TapAt(val x: Int, val y: Int) : Action()
    data class LongPressAt(val x: Int, val y: Int, val durationMs: Long = 1500) : Action()
    data class DoubleTapAt(val x: Int, val y: Int) : Action()
    data class Swipe(val startX: Int, val startY: Int, val endX: Int, val endY: Int, val durationMs: Long = 500) : Action()
    data class SwipeLeft(val pixels: Int = 500) : Action()
    data class SwipeRight(val pixels: Int = 500) : Action()
    data class MultiTapAt(val x: Int, val y: Int, val count: Int = 2, val delayMs: Long = 150) : Action()
    data class MultiTapElement(val elementId: Int, val count: Int = 2, val delayMs: Long = 150) : Action()
    data class HoldAt(val x: Int, val y: Int, val durationMs: Long = 2000) : Action()
    data class PressKey(val key: String) : Action()

    // Browser / URL Launch
    data class LaunchUrlInBrowser(val url: String) : Action()

    // Screenshot
    data class CaptureScreenshot(val saveAs: String? = null) : Action()

    // Cross-agent delegation
    /**
     * Delegate a task to the AI Chat agent (EnhancedAIService).
     * The chat agent has MCP, terminal, file ops, web search, skills, integrations,
     * memory, code writing, generative UI — everything except UI automation.
     * The task runs synchronously and returns the chat agent's final response.
     */
    data class DelegateToChat(val taskDescription: String) : Action()

    // Extended UI Automation (bridged through AIToolHandler)
    data class ClickElement(
        val index: Int? = null,
        val text: String? = null,
        val contentDescription: String? = null
    ) : Action()
    data class ScrollLeft(val pixels: Int = 500) : Action()
    data class ScrollRight(val pixels: Int = 500) : Action()
    data object GetPageInfo : Action()
    data object GetCurrentActivity : Action()

    // --- The Custom Serializer ---
    // This serializer is now data-driven, using the `allSpecs` map as its source of truth.
    object ActionSerializer : KSerializer<Action> {
        override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Action")

        override fun serialize(encoder: Encoder, value: Action) {
            throw NotImplementedError("Serialization is not supported for this agent.")
        }

        override fun deserialize(decoder: Decoder): Action {
            val jsonInput = (decoder as JsonDecoder).decodeJsonElement().jsonObject
            val actionName = jsonInput.keys.first()
            val paramsJson = jsonInput[actionName]?.jsonObject

            // Look up the action's specification from our single source of truth.
            val spec = allSpecs[actionName]
                ?: throw IllegalArgumentException("Unknown action received from LLM: $actionName")

            val args = mutableMapOf<String, Any?>()

            // If the action has parameters, parse them according to the spec.
            paramsJson?.let {
                for (paramSpec in spec.params) {
                    val paramName = paramSpec.name
                    val jsonValue = it[paramName]
                        ?: continue // Allow optional parameters

                    // Convert JSON element to the correct Kotlin type.
                    val value = when (paramSpec.type) {
                        Int::class -> jsonValue.jsonPrimitive.int
                        String::class -> jsonValue.jsonPrimitive.content
                        Boolean::class -> jsonValue.jsonPrimitive.boolean
                        List::class -> jsonValue.jsonArray.map { el -> el.jsonPrimitive.content }
                        Map::class -> jsonValue.jsonObject.mapValues { entry ->
                            // We coerce all values to string for intent parameter passing
                            entry.value.jsonPrimitive.content
                        }
                        else -> throw IllegalStateException("Unsupported parameter type in Spec: ${paramSpec.type}")
                    }
                    args[paramName] = value
                }
            }
            // Use the 'build' lambda from the spec to construct the final, type-safe Action object.
            return spec.build(args)
        }
    }

    // --- Companion Object: The Registry and Single Source of Truth ---
    companion object {
        data class Spec(
            val name: String,
            val description: String,
            val params: List<ParamSpec>,
            val build: (args: Map<String, Any?>) -> Action
        )

        // The single source of truth for all actions.
        // Keys and names are consistently in snake_case for the LLM.
        private val allSpecs: Map<String, Spec> = mapOf(
            "tap_element" to Spec(
                name = "tap_element",
                description = "Tap the element with the specified numeric ID.",
                params = listOf(ParamSpec("element_id", Int::class, "The numeric ID of the element.")),
                build = { args -> TapElement(args["element_id"] as Int) }
            ),
            "switch_app" to Spec("switch_app", "Show the App switcher.", emptyList()) { SwitchApp },
            "back" to Spec("back", "Go back to the previous screen.", emptyList()) { Back },
            "home" to Spec("home", "Go to the device's home screen.", emptyList()) { Home },
            "wait" to Spec("wait", "Wait for a few seconds for loading.", emptyList()) { Wait },
            "speak" to Spec(
                name = "speak",
                description = "Speak the 'message' to the user.",
                params = listOf(ParamSpec("message", String::class, "The message to speak.")),
                build = { args -> Speak(args["message"] as String) }
            ),
            "ask" to Spec(
                name = "ask",
                description = "Ask the 'question' to the user and await a response.",
                params = listOf(ParamSpec("question", String::class, "The question to ask.")),
                build = { args -> Ask(args["question"] as String) }
            ),
            "open_app" to Spec(
                name = "open_app",
                description = "Open an installed app by its user-friendly name (e.g., 'Brave', 'Gmail'). Use ONLY when the app is confirmed installed. For websites, prefer launch_url_in_browser instead.",
                params = listOf(ParamSpec("app_name", String::class, "The name of the app.")),
                build = { args -> OpenApp(args["app_name"] as String) }
            ),
            "launch_url_in_browser" to Spec(
                name = "launch_url_in_browser",
                description = "OPENS A URL IN THE DEFAULT BROWSER (Brave, Chrome, etc.) with full JavaScript, cookies, and login sessions. THIS IS THE PRIMARY ACTION FOR ANY WEBSITE TASK. Use direct URLs like 'https://x.com/notifications'. DO NOT use open_app + typing for websites - use this instead. The user must be logged in for authenticated pages.",
                params = listOf(ParamSpec("url", String::class, "The full URL to open, e.g. 'https://x.com/notifications'.")),
                build = { args -> LaunchUrlInBrowser(args["url"] as String) }
            ),
            "swipe_down" to Spec(
                name = "swipe_down",
                description = "swipe down by the specified amount of pixels.",
                params = listOf(ParamSpec("amount", Int::class, "Amount of pixels to swipe down.")),
                build = { args -> ScrollDown(args["amount"] as Int) }
            ),
            "long_press_element" to Spec(
                name = "long_press_element",
                description = "Press and hold the element with the specified numeric ID. Useful for context menus, selecting text, etc.",
                params = listOf(ParamSpec("element_id", Int::class, "The numeric ID of the element to long press.")),
                build = { args -> LongPressElement(args["element_id"] as Int) }
            ),
            "swipe_up" to Spec(
                name = "swipe_up",
                description = "swipe up by the specified amount of pixels.",
                params = listOf(ParamSpec("amount", Int::class, "Amount of pixels to swipe up.")),
                build = { args -> ScrollUp(args["amount"] as Int) }
            ),
            "search_google" to Spec(
                name = "search_google",
                description = "Search Google with the specified query.",
                params = listOf(ParamSpec("query", String::class, "The search query to perform on Google")),
                build = { args -> SearchGoogle(args["query"] as String) }
            ),
            "tap_element_input_text_and_enter" to Spec(
                name = "tap_element_input_text_and_enter",
                description = "Taps an element, inputs text, and presses enter. Useful for search bars.",
                params = listOf(
                    ParamSpec("index", Int::class, "The numerical index of the input element."),
                    ParamSpec("text", String::class, "The text to be typed into the element.")
                ),
                build = { args -> TapElementInputTextPressEnter(args["index"] as Int, args["text"] as String) }
            ),
            "done" to Spec(
                name = "done",
                description = "Completes the current task.",
                params = listOf(
                    ParamSpec("success", Boolean::class, "True if the task was completed successfully, False otherwise."),
                    ParamSpec("text", String::class, "A summary of the results or a final message for the user."),
                    ParamSpec("files_to_display", List::class, "A list of filenames (e.g., ['report.pdf']) to show the user.")
                ),
                build = { args ->
                    @Suppress("UNCHECKED_CAST")
                    Done(
                        args["success"] as Boolean,
                        args["text"] as String,
                        args["files_to_display"] as? List<String>
                    )
                }
            ),
            "type" to Spec(
                name = "type",
                description = "Type text into a focused input field.",
                params = listOf(ParamSpec("text", String::class, "The text to type.")),
                build = { args -> InputText(args["text"] as String) }
            ),
            // New action spec: launch_intent
            "launch_intent" to Spec(
                name = "launch_intent",
                description = "Launch an Android AppIntent by name with parameters. Use this for OS-level actions like Dial, Share, etc.",
                params = listOf(
                    ParamSpec("intent_name", String::class, "The name of the intent to launch (see intents catalog)."),
                    ParamSpec("parameters", Map::class, "A map of parameter names to their string values as required by the intent.")
                ),
                build = { args ->
                    @Suppress("UNCHECKED_CAST")
                    LaunchIntent(
                        intentName = args["intent_name"] as String,
                        parameters = args["parameters"] as? Map<String, String> ?: emptyMap()
                    )
                }
            ),
            // Coordinate-based action specs for full UI automation parity
            "tap" to Spec(
                name = "tap",
                description = "Tap at coordinates.",
                params = listOf(
                    ParamSpec("x", Int::class, "X coordinate"),
                    ParamSpec("y", Int::class, "Y coordinate")
                ),
                build = { args -> TapAt(args["x"] as Int, args["y"] as Int) }
            ),
            "long_press" to Spec(
                name = "long_press",
                description = "Long press at coordinates.",
                params = listOf(
                    ParamSpec("x", Int::class, "X coordinate"),
                    ParamSpec("y", Int::class, "Y coordinate"),
                    ParamSpec("duration_ms", Int::class, "Duration in milliseconds")
                ),
                build = { args -> LongPressAt(args["x"] as Int, args["y"] as Int, (args["duration_ms"] as? Int ?: 1500).toLong()) }
            ),
            "double_tap" to Spec(
                name = "double_tap",
                description = "Double tap at coordinates.",
                params = listOf(
                    ParamSpec("x", Int::class, "X coordinate"),
                    ParamSpec("y", Int::class, "Y coordinate")
                ),
                build = { args -> DoubleTapAt(args["x"] as Int, args["y"] as Int) }
            ),
            "multi_tap" to Spec(
                name = "multi_tap",
                description = "Tap at coordinates N times rapidly. Use for multi-tap gestures (e.g., triple-tap to select text, N-tap to enable developer mode). count=2 is double-tap, count=3 is triple-tap, etc.",
                params = listOf(
                    ParamSpec("x", Int::class, "X coordinate"),
                    ParamSpec("y", Int::class, "Y coordinate"),
                    ParamSpec("count", Int::class, "Number of taps (default 2, max 10)"),
                    ParamSpec("delay_ms", Int::class, "Delay between taps in milliseconds (default 150)")
                ),
                build = { args ->
                    MultiTapAt(
                        x = args["x"] as Int,
                        y = args["y"] as Int,
                        count = (args["count"] as? Int ?: 2).coerceIn(1, 10),
                        delayMs = (args["delay_ms"] as? Int ?: 150).toLong()
                    )
                }
            ),
            "multi_tap_element" to Spec(
                name = "multi_tap_element",
                description = "Tap an element N times rapidly. Use for multi-tap gestures on UI elements (e.g., triple-tap a text field to select all, N-tap an element to enable hidden features).",
                params = listOf(
                    ParamSpec("element_id", Int::class, "The numeric ID of the element."),
                    ParamSpec("count", Int::class, "Number of taps (default 2, max 10)"),
                    ParamSpec("delay_ms", Int::class, "Delay between taps in milliseconds (default 150)")
                ),
                build = { args ->
                    MultiTapElement(
                        elementId = args["element_id"] as Int,
                        count = (args["count"] as? Int ?: 2).coerceIn(1, 10),
                        delayMs = (args["delay_ms"] as? Int ?: 150).toLong()
                    )
                }
            ),
            "hold" to Spec(
                name = "hold",
                description = "Press and hold at coordinates for a specified duration. Use for press-and-hold gestures (e.g., dragging, activating context menus, long-press to move icons). More intuitive than long_press with explicit duration control.",
                params = listOf(
                    ParamSpec("x", Int::class, "X coordinate"),
                    ParamSpec("y", Int::class, "Y coordinate"),
                    ParamSpec("duration_ms", Int::class, "Hold duration in milliseconds (default 2000, max 10000)")
                ),
                build = { args ->
                    HoldAt(
                        x = args["x"] as Int,
                        y = args["y"] as Int,
                        durationMs = (args["duration_ms"] as? Int ?: 2000).toLong().coerceIn(500, 10000)
                    )
                }
            ),
            "swipe" to Spec(
                name = "swipe",
                description = "Swipe from one coordinate to another.",
                params = listOf(
                    ParamSpec("start_x", Int::class, "Start X coordinate"),
                    ParamSpec("start_y", Int::class, "Start Y coordinate"),
                    ParamSpec("end_x", Int::class, "End X coordinate"),
                    ParamSpec("end_y", Int::class, "End Y coordinate"),
                    ParamSpec("duration_ms", Int::class, "Duration in milliseconds")
                ),
                build = { args -> Swipe(
                    startX = args["start_x"] as Int,
                    startY = args["start_y"] as Int,
                    endX = args["end_x"] as Int,
                    endY = args["end_y"] as Int,
                    durationMs = (args["duration_ms"] as? Int ?: 500).toLong()
                )}
            ),
            "swipe_left" to Spec(
                name = "swipe_left",
                description = "Swipe left by pixels.",
                params = listOf(ParamSpec("pixels", Int::class, "Pixels to swipe left.")),
                build = { args -> SwipeLeft(args["pixels"] as Int) }
            ),
            "swipe_right" to Spec(
                name = "swipe_right",
                description = "Swipe right by pixels.",
                params = listOf(ParamSpec("pixels", Int::class, "Pixels to swipe right.")),
                build = { args -> SwipeRight(args["pixels"] as Int) }
            ),
            "press_key" to Spec(
                name = "press_key",
                description = "Press a system key.",
                params = listOf(ParamSpec("key", String::class, "Key to press: enter, back, home, recents.")),
                build = { args -> PressKey(args["key"] as String) }
            ),

            // Screenshot
            "capture_screenshot" to Spec(
                name = "capture_screenshot",
                description = "Capture the current screen and optionally save it. Returns the screenshot file path.",
                params = listOf(
                    ParamSpec("save_as", String::class, "Optional filename to save the screenshot as (e.g., 'screen.png').")
                ),
                build = { args -> CaptureScreenshot(args["save_as"] as? String) }
            ),

            // ========== Extended UI Automation Tools ==========
            "click_element" to Spec(
                name = "click_element",
                description = "Click a UI element by index, text, or content description.",
                params = listOf(
                    ParamSpec("index", Int::class, "Element index."),
                    ParamSpec("text", String::class, "Element text to match."),
                    ParamSpec("content_description", String::class, "Element content description.")
                ),
                build = { args ->
                    ClickElement(
                        index = args["index"] as? Int,
                        text = args["text"] as? String,
                        contentDescription = args["content_description"] as? String
                    )
                }
            ),
            "scroll_left" to Spec(
                name = "scroll_left",
                description = "Scroll left by pixels.",
                params = listOf(ParamSpec("pixels", Int::class, "Pixels to scroll.")),
                build = { args -> ScrollLeft(args["pixels"] as Int) }
            ),
            "scroll_right" to Spec(
                name = "scroll_right",
                description = "Scroll right by pixels.",
                params = listOf(ParamSpec("pixels", Int::class, "Pixels to scroll.")),
                build = { args -> ScrollRight(args["pixels"] as Int) }
            ),
            "get_page_info" to Spec(
                name = "get_page_info",
                description = "Get current UI page information.",
                params = emptyList(),
                build = { _ -> GetPageInfo }
            ),
            "get_current_activity" to Spec(
                name = "get_current_activity",
                description = "Get the current foreground activity name.",
                params = emptyList(),
                build = { _ -> GetCurrentActivity }
            ),

            // ========== Cross-Agent Delegation ==========
            "delegate_to_chat" to Spec(
                name = "delegate_to_chat",
                description = "Delegate a task to the AI Chat agent. The chat agent has access to: MCP servers, web search, terminal commands (full Linux Ubuntu), file read/write, integrations (GitHub, Slack, Gmail, etc.), memory, code writing, mini-app generation, and generative UI. Use this when you need capabilities YOU don't have — like searching the web, running terminal commands, reading files, or calling external APIs. The task runs synchronously and returns the chat agent's final response.",
                params = listOf(
                    ParamSpec("task_description", String::class, "A complete, self-contained task description for the chat agent. Include all context it needs — it has no access to the screen or your conversation history.")
                ),
                build = { args -> DelegateToChat(args["task_description"] as String) }
            ),
        )

        fun getAllSpecs(): Collection<Spec> {
            return allSpecs.values
        }
    }
}
