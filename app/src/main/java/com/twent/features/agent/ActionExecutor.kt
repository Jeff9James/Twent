package com.twent.features.agent

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Runs a single tool call against the live screen using [UiDriver] and the node
 * snapshot from the most recent [ScreenObserver.Observation].
 *
 * Now uses NeuralBridge-style selector resolution via [ElementResolver] and
 * stable IDs from [StableIdMapper] to make element references robust across
 * UI tree rebuilds.
 */
class ActionExecutor(
    private val driver: UiDriver,
    private val observation: ScreenObserver.Observation,
) {
    private val scaler = CoordinateScaler.of(observation)

    suspend fun execute(name: String, input: kotlinx.serialization.json.JsonObject): ActionOutcome {
        Log.d(TAG, "tool=$name input=$input")
        return try {
            when (name) {
                "tap" -> tap(input.int("index"))
                "tap_coordinates" -> tapCoordinates(input.int("x"), input.int("y"))
                "type" -> type(input.int("index"), input.str("text"), input.bool("press_enter"))
                "scroll" -> scroll(input.str("direction"), input.intOrNull("index"))
                "swipe" -> swipe(
                    input.int("x1"), input.int("y1"),
                    input.int("x2"), input.int("y2"),
                )
                "pinch" -> pinch(
                    input.str("direction"),
                    input.intOrNull("center_x"),
                    input.intOrNull("center_y"),
                    input.intOrNull("distance"),
                )
                "back" -> {
                    driver.pressBack()
                    ActionOutcome.Acted("Pressed back.")
                }
                "home" -> {
                    driver.pressHome()
                    ActionOutcome.Acted("Went to home screen.")
                }
                "open_app" -> openApp(input.str("package"))
                "open_url" -> openUrl(input.str("uri"), input.str("package"))
                "wait" -> {
                    val seconds = (input.doubleOrNull("seconds") ?: 1.0).coerceIn(0.0, 5.0)
                    kotlinx.coroutines.delay((seconds * 1000).toLong())
                    ActionOutcome.Acted("Waited ${seconds}s.")
                }
                "take_screenshot" -> ActionOutcome.Screenshot
                "ask_user" -> ActionOutcome.AskUser(
                    input.str("question") ?: "Could you clarify what you'd like me to do?",
                )
                "task_complete" -> ActionOutcome.Complete(
                    success = input.boolOrNull("success") ?: true,
                    summary = input.str("summary") ?: "Done.",
                    report = input.str("report") ?: "",
                )
                else -> ActionOutcome.Acted("Unknown tool \"$name\" — ignored.")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ACTION_FAIL tool=$name error=${e.javaClass.simpleName}: ${e.message}")
            ActionOutcome.Acted(
                "$name could not be completed because the screen changed. Re-observe and try another action."
            )
        }
    }

    private suspend fun tap(index: Int?): ActionOutcome {
        if (index == null) return ActionOutcome.Acted("tap needs an element index.")
        val element = observation.elements[index]
            ?: return ActionOutcome.Acted("No element with index $index. Re-check the elements list.")

        // Use ElementResolver with stable ID fallback for robustness.
        val resolved = ElementResolver.resolve(
            elements = observation.elements,
            exactText = element.node.nodeText().takeIf { it.isNotBlank() },
        )
        val target = resolved ?: element

        target.node.refresh()
        if (driver.click(target.node)) {
            return ActionOutcome.Acted("Tapped element [$index].")
        }
        val ok = driver.tapAt(target.bounds.centerX(), target.bounds.centerY())
        return ActionOutcome.Acted(
            if (ok) "Tapped [$index] by coordinates." else "Tap on [$index] failed."
        )
    }

    private suspend fun tapCoordinates(x: Int?, y: Int?): ActionOutcome {
        if (x == null || y == null) return ActionOutcome.Acted("tap_coordinates needs x and y.")
        val sx = scaleX(x)
        val sy = scaleY(y)
        val node = driver.clickableNodeAt(sx, sy)
        if (node != null && driver.click(node)) {
            AgentLog.log("DISPATCH", "tap model=($x,$y) device=($sx,$sy) via node click")
            return ActionOutcome.Acted("Tapped ($x, $y).")
        }
        AgentLog.log("DISPATCH", "tap model=($x,$y) device=($sx,$sy) via gesture (no clickable node)")
        val ok = driver.tapAt(sx, sy)
        return ActionOutcome.Acted(if (ok) "Tapped ($x, $y)." else "Tap at ($x, $y) failed.")
    }

    private suspend fun type(index: Int?, text: String?, pressEnter: Boolean?): ActionOutcome {
        if (text == null) return ActionOutcome.Acted("type needs text.")
        val element = index?.let { observation.elements[it] }
            ?: return ActionOutcome.Acted("No element with index $index to type into.")

        element.node.refresh()
        val result = driver.typeText(element.node, text)
        val path = when (result) {
            TextInputResult.SET_OK -> "set_text"
            TextInputResult.FAILED -> "failed"
        }
        if (result == TextInputResult.FAILED) {
            return ActionOutcome.Acted(
                "Could not type into [$index] — the field rejected the text even after tapping it to focus. " +
                    "It may not be a real text field; re-observe and check for a different input element."
            )
        }
        var msg = "Typed \"$text\" into [$index] (via $path)."
        if (pressEnter == true) {
            val submitted = driver.pressImeAction(null)
            msg += if (submitted) " Submitted." else " (Could not press enter; tap the search/go button.)"
        }
        return ActionOutcome.Acted(msg)
    }

    private suspend fun scroll(direction: String?, index: Int?): ActionOutcome {
        val dir = direction?.lowercase() ?: "down"
        val element = index?.let { observation.elements[it] }
        val cx = element?.bounds?.centerX() ?: (observation.screenWidth / 2)
        val cy = element?.bounds?.centerY() ?: (observation.screenHeight / 2)
        val w = observation.screenWidth
        val h = observation.screenHeight
        val (x1, y1, x2, y2) = when (dir) {
            "up" -> Quad(cx, (h * 0.35).toInt(), cx, (h * 0.7).toInt())
            "left" -> Quad((w * 0.3).toInt(), cy, (w * 0.7).toInt(), cy)
            "right" -> Quad((w * 0.7).toInt(), cy, (w * 0.3).toInt(), cy)
            else -> Quad(cx, (h * 0.7).toInt(), cx, (h * 0.35).toInt()) // down
        }
        val ok = driver.swipe(x1, y1, x2, y2, durationMs = 300)
        return ActionOutcome.Acted(if (ok) "Scrolled $dir." else "Scroll $dir failed.")
    }

    private suspend fun swipe(x1: Int?, y1: Int?, x2: Int?, y2: Int?): ActionOutcome {
        if (x1 == null || y1 == null || x2 == null || y2 == null) {
            return ActionOutcome.Acted("swipe needs x1,y1,x2,y2.")
        }
        val ok = driver.swipe(scaleX(x1), scaleY(y1), scaleX(x2), scaleY(y2))
        return ActionOutcome.Acted(if (ok) "Swiped." else "Swipe failed.")
    }

    private suspend fun pinch(
        direction: String?,
        centerX: Int?,
        centerY: Int?,
        distance: Int?,
    ): ActionOutcome {
        val dir = direction?.lowercase() ?: "out"
        if (dir != "in" && dir != "out") {
            return ActionOutcome.Acted("pinch direction must be 'in' (zoom out) or 'out' (zoom in).")
        }
        val travel = (distance ?: 100).coerceIn(20, 400)
        val scale = if (observation.imageWidth > 0) observation.screenWidth.toFloat() / observation.imageWidth else 1f
        val travelDevice = (travel * scale).toInt().coerceAtLeast(8)
        val cx = scaleX(centerX ?: (observation.imageWidth / 2))
        val cy = scaleY(centerY ?: (observation.imageHeight / 2))
        val ok = driver.pinch(cx, cy, travelDevice, zoomIn = dir == "out")
        return ActionOutcome.Acted(
            if (ok) "Pinched $dir (zoom ${if (dir == "out") "in" else "out"})."
            else "Pinch $dir failed."
        )
    }

    private suspend fun openApp(pkg: String?): ActionOutcome {
        if (pkg.isNullOrBlank()) return ActionOutcome.Acted("open_app needs a package name.")
        val ok = driver.launchApp(pkg)
        return ActionOutcome.Acted(
            if (ok) "Launched $pkg." else "Could not launch $pkg (not installed?)."
        )
    }

    private suspend fun openUrl(uri: String?, pkg: String?): ActionOutcome {
        if (uri.isNullOrBlank()) return ActionOutcome.Acted("open_url needs a uri.")
        val ok = driver.launchDeepLink(uri, pkg)
        return ActionOutcome.Acted(if (ok) "Opened $uri." else "Could not open $uri.")
    }

    private fun scaleX(x: Int): Int = scaler.x(x)
    private fun scaleY(y: Int): Int = scaler.y(y)

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)

    private fun AccessibilityNodeInfo.nodeText(): String = this.text?.toString() ?: ""
    private fun AccessibilityNodeInfo.nodeContentDesc(): String = this.contentDescription?.toString() ?: ""
    private fun AccessibilityNodeInfo.nodeResourceId(): String = this.viewIdResourceName ?: ""
    private fun AccessibilityNodeInfo.nodeClass(): String = this.className?.toString() ?: ""

    companion object {
        private const val TAG = "ActionExecutor"
    }
}

// ---- JsonObject accessors ----------------------------------------------------

private fun kotlinx.serialization.json.JsonObject.int(key: String): Int? =
    this[key]?.jsonPrimitive?.intOrNull

private fun kotlinx.serialization.json.JsonObject.intOrNull(key: String): Int? =
    this[key]?.jsonPrimitive?.intOrNull

private fun kotlinx.serialization.json.JsonObject.doubleOrNull(key: String): Double? =
    this[key]?.jsonPrimitive?.doubleOrNull

private fun kotlinx.serialization.json.JsonObject.str(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNullSafe()

private fun kotlinx.serialization.json.JsonObject.bool(key: String): Boolean? =
    this[key]?.jsonPrimitive?.booleanOrNull

private fun kotlinx.serialization.json.JsonObject.boolOrNull(key: String): Boolean? =
    this[key]?.jsonPrimitive?.booleanOrNull

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content
