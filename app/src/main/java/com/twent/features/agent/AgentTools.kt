package com.twent.features.agent

import android.util.Log
import com.twent.features.agent.llm.ToolDef
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The action space exposed to the model, plus the schema definitions used by
 * [AgentLoop] to request tool calls.
 */
object AgentTools {

    val definitions: List<ToolDef> = buildList {
        add(
            tool(
                "tap",
                "Tap/click the on-screen element with the given index from the elements list.",
                buildJsonObject {
                    putJsonObject("index") {
                        put("type", "integer")
                        put("description", "Index of the element to tap, e.g. 5 for [5].")
                    }
                },
                required = listOf("index"),
            ),
        )
        add(
            tool(
                "tap_coordinates",
                "Tap at raw screen pixel coordinates. Use only when the target is not in the elements list (custom-drawn screens, maps, games).",
                buildJsonObject {
                    putJsonObject("x") { put("type", "integer") }
                    putJsonObject("y") { put("type", "integer") }
                },
                required = listOf("x", "y"),
            ),
        )
        add(
            tool(
                "type",
                "Focus the editable element at index and type text into it. Verifies the text landed; for web fields that reject direct set it taps the field first to open the editor, then sets the text. Optionally submit with the keyboard action.",
                buildJsonObject {
                    putJsonObject("index") { put("type", "integer") }
                    putJsonObject("text") { put("type", "string") }
                    putJsonObject("press_enter") {
                        put("type", "boolean")
                        put("description", "Submit after typing (search/go/send). Default false.")
                    }
                },
                required = listOf("index", "text"),
            ),
        )
        add(
            tool(
                "scroll",
                "Scroll the screen to reveal more content.",
                buildJsonObject {
                    putJsonObject("direction") {
                        put("type", "string")
                        putJsonArray("enum", listOf("up", "down", "left", "right"))
                    }
                    putJsonObject("index") {
                        put("type", "integer")
                        put("description", "Optional element index to center the scroll on.")
                    }
                },
                required = listOf("direction"),
            ),
        )
        add(
            tool(
                "swipe",
                "Free-form swipe between two pixel points (drag, dismiss, unlock, sliders).",
                buildJsonObject {
                    putJsonObject("x1") { put("type", "integer") }
                    putJsonObject("y1") { put("type", "integer") }
                    putJsonObject("x2") { put("type", "integer") }
                    putJsonObject("y2") { put("type", "integer") }
                },
                required = listOf("x1", "y1", "x2", "y2"),
            ),
        )
        add(
            tool(
                "pinch",
                "Pinch with two fingers to zoom in or out on maps, images, browser pages, and canvas apps.",
                buildJsonObject {
                    putJsonObject("direction") {
                        put("type", "string")
                        putJsonArray("enum", listOf("in", "out"))
                        put("description", "'out' = spread fingers apart (zoom IN). 'in' = bring fingers together (zoom OUT).")
                    }
                    putJsonObject("center_x") {
                        put("type", "integer")
                        put("description", "Optional center X in the screenshot grid. Default: screen center.")
                    }
                    putJsonObject("center_y") {
                        put("type", "integer")
                        put("description", "Optional center Y in the screenshot grid. Default: screen center.")
                    }
                    putJsonObject("distance") {
                        put("type", "integer")
                        put("description", "Optional finger travel distance in screenshot-grid pixels. Default 100, clamped 20-400.")
                    }
                },
                required = listOf("direction"),
            ),
        )
        add(tool("back", "Press the system Back button.", buildJsonObject {}))
        add(tool("home", "Go to the device home screen.", buildJsonObject {}))
        add(
            tool(
                "open_app",
                "Launch an installed app by its package name (e.g. com.spotify.music).",
                buildJsonObject { putJsonObject("package") { put("type", "string") } },
                required = listOf("package"),
            ),
        )
        add(
            tool(
                "open_url",
                "Open any website, link, or URL (e.g. https://…, spotify:search:jazz, geo:0,0?q=…, tel:…). Use for EVERY user-mentioned URL/link and for deep links.",
                buildJsonObject {
                    putJsonObject("uri") {
                        put("type", "string")
                        put("description", "The full URL, link, or deep link to open.")
                    }
                    putJsonObject("package") {
                        put("type", "string")
                        put("description", "Optional: open the URL inside this specific app (e.g. the package of a browser the user @-tagged).")
                    }
                },
                required = listOf("uri"),
            ),
        )
        add(
            tool(
                "wait",
                "Wait for the screen to load/animate before observing again.",
                buildJsonObject {
                    putJsonObject("seconds") {
                        put("type", "number")
                        put("description", "How long to wait, max 5.")
                    }
                },
            ),
        )
        add(
            tool(
                "take_screenshot",
                "Attach a screenshot of the current screen on the next observation. Use when the element list is insufficient.",
                buildJsonObject {},
            ),
        )
        add(
            tool(
                "tap_ocr",
                "Tap an OCR-derived target by its [9xx] index (listed as 'OCR targets' when the screen is custom-rendered). Same as tap, but for text found by on-device OCR instead of the element list.",
                buildJsonObject {
                    putJsonObject("index") {
                        put("type", "integer")
                        put("description", "OCR target index, e.g. 901 for [901].")
                    }
                },
                required = listOf("index"),
            ),
        )
        add(
            tool(
                "multi_tap",
                "Tap one spot N times in a single dispatch (no re-observe between taps). Use for rapid consecutive taps: developer-options unlock (7 taps on build number), double-tap zoom, game taps. Give either an element index or x/y coordinates.",
                buildJsonObject {
                    putJsonObject("index") {
                        put("type", "integer")
                        put("description", "Element index to tap repeatedly. Either index or x+y.")
                    }
                    putJsonObject("x") { put("type", "integer") }
                    putJsonObject("y") { put("type", "integer") }
                    putJsonObject("times") {
                        put("type", "integer")
                        put("description", "Tap count, 2-10. Default 2.")
                    }
                    putJsonObject("delay_ms") {
                        put("type", "integer")
                        put("description", "Gap between taps in ms, 0-1000. Default 100.")
                    }
                },
            ),
        )
        add(
            tool(
                "set_plan",
                "Record the remaining work as 2-8 numbered milestones (Pro runs). The checker verifies them before completion, so keep each milestone observable (e.g. 'Find the fare total on screen').",
                buildJsonObject {
                    putJsonObject("milestones") {
                        put("type", "array")
                        put("description", "Ordered milestone texts.")
                        put("items", buildJsonObject { put("type", "string") })
                    }
                },
                required = listOf("milestones"),
            ),
        )
        add(
            tool(
                "mark_milestone",
                "Update one milestone's status once its outcome is visible on screen: done, failed, or active.",
                buildJsonObject {
                    putJsonObject("index") { put("type", "integer") }
                    putJsonObject("status") {
                        put("type", "string")
                        putJsonArray("enum", listOf("done", "failed", "active"))
                    }
                },
                required = listOf("index", "status"),
            ),
        )
        add(
            tool(
                "ask_user",
                "Pause and ask the user a question in chat. Required before any payment, booking, purchase, or sending a message on their behalf. The loop resumes with their reply.",
                buildJsonObject { putJsonObject("question") { put("type", "string") } },
                required = listOf("question"),
            ),
        )
        add(
            tool(
                "task_complete",
                "End the task. Set success, give a SHORT user-facing summary (2-3 sentences, what the user sees and hears), and a DETAILED report of everything you did (tools used, screens navigated, results found) — the report is read by the agent that delegated this task to you. Write the summary FIRST: it is the higher-priority output (the user waits on it), so draft it before the report.",
                buildJsonObject {
                    putJsonObject("success") { put("type", "boolean") }
                    putJsonObject("summary") { put("type", "string") }
                    putJsonObject("report") { put("type", "string") }
                },
                required = listOf("success", "summary", "report"),
            ),
        )
    }

    private fun tool(
        name: String,
        description: String,
        properties: kotlinx.serialization.json.JsonObject,
        required: List<String> = emptyList(),
    ): ToolDef =
        ToolDef(
            name = name,
            description = description,
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", properties)
                putJsonArray("required", required)
            },
        )
}

// ---- JsonObject helpers ------------------------------------------------------

private fun kotlinx.serialization.json.JsonObjectBuilder.putJsonArray(
    key: String,
    values: List<String>,
) {
    put(key, buildJsonArray { values.forEach { add(it) } })
}
