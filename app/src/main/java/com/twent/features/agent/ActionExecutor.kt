package com.twent.features.agent

import android.util.Log
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Outcome of executing one tool call, interpreted by [AgentLoop].
 */
sealed interface ActionOutcome {
    /** A normal action ran; [result] is fed back and the loop re-observes. [ok]=false aborts a burst. */
    data class Acted(val result: String, val ok: Boolean = true) : ActionOutcome

    /** Attach a screenshot on the next observation. */
    data object Screenshot : ActionOutcome

    /** Pause the loop and surface [question] to the user. */
    data class AskUser(val question: String) : ActionOutcome

    /** Terminal: task finished. */
    data class Complete(val success: Boolean, val summary: String, val report: String = "") : ActionOutcome
}

/**
 * Runs a single tool call against the live screen using [UiDriver] and the node
 * snapshot from the most recent [ScreenObserver.Observation].
 */
class ActionExecutor(
    private val driver: UiDriver,
    /**
     * The snapshot this executor acts on. Read by [com.twent.features.agent.pip.PipSession]
     * to resolve a target's label and bounds for the action preview.
     */
    val observation: ScreenObserver.Observation,
    private val plan: TaskPlan = TaskPlan(),
    private val ocrTargets: Map<Int, OcrGrounding.OcrTarget> = emptyMap(),
) {
    private val scaler = CoordinateScaler.of(observation)

    /** SafetyNet precondition: is [index] still on this snapshot? */
    fun hasElement(index: Int): Boolean = observation.elements.containsKey(index)

    /** SafetyNet precondition: is this OCR target still live? */
    fun hasOcrTarget(index: Int): Boolean = ocrTargets.containsKey(index)

    suspend fun execute(name: String, input: JsonObject): ActionOutcome {
        Log.d(TAG, "tool=$name input=$input")
        return try {
            when (name) {
                "tap" -> tap(intValue(input, "index"))
                "tap_coordinates" -> tapCoordinates(intValue(input, "x"), intValue(input, "y"))
                "tap_ocr" -> tapOcr(intValue(input, "index"))
                "multi_tap" -> multiTap(
                    intValue(input, "index"),
                    intValue(input, "x"), intValue(input, "y"),
                    intValue(input, "times"), intValue(input, "delay_ms"),
                )
                "set_plan" -> setPlan(input)
                "mark_milestone" -> markMilestone(intValue(input, "index"), strValue(input, "status"))
                "type" -> type(intValue(input, "index"), strValue(input, "text"), boolValue(input, "press_enter"))
                "scroll" -> scroll(strValue(input, "direction"), intValue(input, "index"))
                "swipe" -> swipe(intValue(input, "x1"), intValue(input, "y1"), intValue(input, "x2"), intValue(input, "y2"))
                "pinch" -> pinch(strValue(input, "direction"), intValue(input, "center_x"), intValue(input, "center_y"), intValue(input, "distance"))
                "back" -> {
                    driver.pressBack()
                    ActionOutcome.Acted("Pressed back.")
                }
                "home" -> {
                    driver.pressHome()
                    ActionOutcome.Acted("Went to home screen.")
                }
                "open_app" -> openApp(strValue(input, "package"))
                "open_url" -> openUrl(strValue(input, "uri"), strValue(input, "package"))
                "wait" -> {
                    val seconds = (doubleValue(input, "seconds") ?: 1.0).coerceIn(0.0, 5.0)
                    kotlinx.coroutines.delay((seconds * 1000).toLong())
                    ActionOutcome.Acted("Waited ${seconds}s.")
                }
                "take_screenshot" -> ActionOutcome.Screenshot
                "ask_user" -> ActionOutcome.AskUser(
                    strValue(input, "question") ?: "Could you clarify what you'd like me to do?",
                )
                "task_complete" -> ActionOutcome.Complete(
                    success = boolValue(input, "success") ?: true,
                    summary = strValue(input, "summary") ?: "Done.",
                    report = strValue(input, "report") ?: "",
                )
                else -> ActionOutcome.Acted("Unknown tool \"$name\" — ignored.")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AgentLog.log("ACTION_FAIL", "tool=$name error=${e.javaClass.simpleName}: ${e.message}")
            ActionOutcome.Acted("$name could not be completed because the screen changed. Re-observe and try another action.")
        }
    }

    private suspend fun tap(index: Int?): ActionOutcome {
        if (index == null) return ActionOutcome.Acted("tap needs an element index.", ok = false)
        val element = observation.elements[index]
            ?: return ActionOutcome.Acted("No element with index $index. Re-check the elements list.", ok = false)
        element.node.refresh()
        if (driver.click(element.node)) {
            return ActionOutcome.Acted("Tapped element [$index].")
        }
        // Coordinate correction (Artemis new_location equivalent): the node
        // refused a direct click, so re-resolve the deepest clickable at its
        // center before falling back to a raw gesture.
        val cx = element.bounds.centerX()
        val cy = element.bounds.centerY()
        val reResolved = driver.clickableNodeAt(cx, cy)
        if (reResolved != null && driver.click(reResolved)) {
            AgentLog.log("DISPATCH", "tap [$index] via re-resolved node at ($cx,$cy)")
            return ActionOutcome.Acted("Tapped [$index] via re-resolved node.")
        }
        val ok = driver.tapAt(cx, cy)
        return ActionOutcome.Acted(if (ok) "Tapped [$index] by coordinates." else "Tap on [$index] failed.", ok = ok)
    }

    private suspend fun tapCoordinates(x: Int?, y: Int?): ActionOutcome {
        if (x == null || y == null) return ActionOutcome.Acted("tap_coordinates needs x and y.", ok = false)
        val sx = scaleX(x)
        val sy = scaleY(y)
        val node = driver.clickableNodeAt(sx, sy)
        if (node != null && driver.click(node)) {
            AgentLog.log("DISPATCH", "tap model=($x,$y) device=($sx,$sy) via node click")
            return ActionOutcome.Acted("Tapped ($x, $y).")
        }
        AgentLog.log("DISPATCH", "tap model=($x,$y) device=($sx,$sy) via gesture (no clickable node)")
        val ok = driver.tapAt(sx, sy)
        return ActionOutcome.Acted(if (ok) "Tapped ($x, $y)." else "Tap at ($x, $y) failed.", ok = ok)
    }

    private suspend fun tapOcr(index: Int?): ActionOutcome {
        if (index == null) return ActionOutcome.Acted("tap_ocr needs an OCR target index.")
        val target = ocrTargets[index]
            ?: return ActionOutcome.Acted(
                "No OCR target [$index]. OCR targets only exist right after a sparse-screen " +
                    "observation that listed them — re-observe (take_screenshot on a sparse " +
                    "screen refreshes them) and use a live index.",
                ok = false,
            )
        val sx = scaleX(target.imageX)
        val sy = scaleY(target.imageY)
        val node = driver.clickableNodeAt(sx, sy)
        if (node != null && driver.click(node)) {
            AgentLog.log("DISPATCH", "tap_ocr [$index] \"${target.text}\" via node click")
            return ActionOutcome.Acted("Tapped OCR target [$index] (\"${target.text}\").")
        }
        AgentLog.log("DISPATCH", "tap_ocr [$index] model=(${target.imageX},${target.imageY}) device=($sx,$sy) via gesture")
        val ok = driver.tapAt(sx, sy)
        return ActionOutcome.Acted(
            if (ok) "Tapped OCR target [$index] (\"${target.text}\")."
            else "Tap on OCR target [$index] failed.",
            ok = ok,
        )
    }

    /**
     * Repeated taps at one point in a SINGLE dispatch (Artemis
     * adb_driver.tap times/delay_ms equivalent): rapid consecutive taps
     * (developer-options unlock, double-tap zoom, game taps) without paying
     * one process-spawn + settle + re-observe per tap. Element-index or raw
     * coordinates; times clamped 2..10, gap 0..1000ms (default 100ms).
     */
    private suspend fun multiTap(
        index: Int?,
        x: Int?,
        y: Int?,
        times: Int?,
        delayMs: Int?,
    ): ActionOutcome {
        val n = (times ?: 2).coerceIn(2, 10)
        val gap = (delayMs ?: 100).coerceIn(0, 1_000).toLong()
        val point = when {
            index != null -> {
                val element = observation.elements[index]
                    ?: return ActionOutcome.Acted(
                        "No element with index $index. Re-check the elements list.",
                        ok = false,
                    )
                element.bounds.centerX() to element.bounds.centerY()
            }
            x != null && y != null -> scaleX(x) to scaleY(y)
            else -> return ActionOutcome.Acted(
                "multi_tap needs an element index or x and y.",
                ok = false,
            )
        }
        val (px, py) = point
        val ok = driver.tapChained(px, py, n, gap)
        return ActionOutcome.Acted(
            if (ok) "Tapped ($px, $py) $n times." else "Multi-tap at ($px, $py) failed.",
            ok = ok,
        )
    }

    private fun setPlan(input: JsonObject): ActionOutcome {
        val items = (input["milestones"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?: return ActionOutcome.Acted("set_plan needs a milestones string array.")
        return ActionOutcome.Acted(plan.replace(items))
    }

    private fun markMilestone(index: Int?, status: String?): ActionOutcome {
        if (index == null) return ActionOutcome.Acted("mark_milestone needs an index.")
        val parsed = when (status?.lowercase()) {
            "done" -> TaskPlan.Status.DONE
            "failed" -> TaskPlan.Status.FAILED
            "active", null -> TaskPlan.Status.ACTIVE
            else -> return ActionOutcome.Acted("mark_milestone status must be done, failed, or active.")
        }
        val ack = plan.mark(index, parsed)
        // mobile-use convergence_gate equivalent: a FAILED milestone is a
        // replanning trigger, not a status the loop silently runs past. The
        // next observation tells the model to pivot strategy (needs_replanning
        // semantics from OrchestratorOutput).
        if (parsed == TaskPlan.Status.FAILED) {
            return ActionOutcome.Acted(
                ack + "\n\nREPLAN REQUIRED: milestone $index failed. Do NOT retry the " +
                    "same approach — change strategy (different element, scroll, deep link, " +
                    "app↔web fallback) or reshape the plan with set_plan continuing from the " +
                    "current screen.",
                ok = false,
            )
        }
        return ActionOutcome.Acted(ack)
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
            return ActionOutcome.Acted("Could not type into [$index] — the field rejected the text even after tapping it to focus. It may not be a real text field; re-observe and check for a different input element.")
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
        val bounds = index?.let { observation.elements[it]?.bounds }
        val cx = bounds?.centerX() ?: (observation.screenWidth / 2)
        val cy = bounds?.centerY() ?: (observation.screenHeight / 2)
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
        if (x1 == null || y1 == null || x2 == null || y2 == null) return ActionOutcome.Acted("swipe needs x1,y1,x2,y2.")
        val ok = driver.swipe(scaleX(x1), scaleY(y1), scaleX(x2), scaleY(y2))
        return ActionOutcome.Acted(if (ok) "Swiped." else "Swipe failed.")
    }

    private suspend fun pinch(direction: String?, centerX: Int?, centerY: Int?, distance: Int?): ActionOutcome {
        val dir = direction?.lowercase() ?: "out"
        if (dir != "in" && dir != "out") return ActionOutcome.Acted("pinch direction must be 'in' (zoom out) or 'out' (zoom in).")
        val travel = (distance ?: 100).coerceIn(20, 400)
        val scale = if (observation.imageWidth > 0) observation.screenWidth.toFloat() / observation.imageWidth else 1f
        val travelDevice = (travel * scale).toInt().coerceAtLeast(8)
        val cx = scaleX(centerX ?: (observation.imageWidth / 2))
        val cy = scaleY(centerY ?: (observation.imageHeight / 2))
        val ok = driver.pinch(cx, cy, travelDevice, zoomIn = dir == "out")
        return ActionOutcome.Acted(if (ok) "Pinched $dir (zoom ${if (dir == "out") "in" else "out"})." else "Pinch $dir failed.")
    }

    private suspend fun openApp(pkg: String?): ActionOutcome {
        if (pkg.isNullOrBlank()) return ActionOutcome.Acted("open_app needs a package name.")
        val ok = driver.launchApp(pkg)
        if (ok) return ActionOutcome.Acted("Launched $pkg.")
        // App not installed — tell the model to use the website fallback, NOT Play Store.
        val hint = appToWebsiteHint(pkg)
        return ActionOutcome.Acted(
            "Could not launch $pkg — app is NOT installed on this device. " +
                "Do NOT open Play Store to install it. " +
                (hint ?: "Try the website equivalent instead with open_url (e.g. youtube→https://youtube.com, x/twitter→https://x.com, instagram→https://instagram.com).") +
                " Use open_url immediately.",
        )
    }

    private fun appToWebsiteHint(pkg: String): String? = when (pkg) {
        "com.google.android.youtube" -> "Fallback: open https://youtube.com (or https://youtube.com/feed/subscriptions for subscriptions) with open_url."
        "com.twitter.android", "com.twitter.android.lite" -> "Fallback: open https://x.com (or https://x.com/notifications) with open_url."
        "com.instagram.android" -> "Fallback: open https://instagram.com with open_url."
        "com.facebook.katana", "com.facebook.lite" -> "Fallback: open https://facebook.com with open_url."
        "com.reddit.frontpage" -> "Fallback: open https://reddit.com with open_url."
        "com.spotify.music" -> "Fallback: open https://open.spotify.com with open_url."
        "com.netflix.mediaclient" -> "Fallback: open https://netflix.com with open_url."
        "com.amazon.mShop.android.shopping" -> "Fallback: open https://amazon.com with open_url."
        "com.google.android.gm" -> "Fallback: open https://mail.google.com with open_url."
        "com.google.android.apps.maps" -> "Fallback: open https://maps.google.com with open_url."
        "com.whatsapp" -> "Fallback: open https://web.whatsapp.com with open_url."
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> "Fallback: open https://tiktok.com with open_url."
        else -> null
    }

    private suspend fun openUrl(uri: String?, pkg: String?): ActionOutcome {
        if (uri.isNullOrBlank()) return ActionOutcome.Acted("open_url needs a uri.")
        val ok = driver.launchDeepLink(uri, pkg)
        return ActionOutcome.Acted(if (ok) "Opened $uri." else "Could not open $uri.")
    }

    /**
     * XML-half grounding gate (Artemis precondition_xml equivalent): is [index]
     * a live, visible, sanely-bounded target right now? Refreshes the node so
     * a tree that shifted after the last observation fails closed instead of
     * mis-tapping. Pixel-VLM fallback intentionally omitted on-device; sparse
     * screens escalate to screenshot+OCR in the loop.
     */
    fun targetSane(index: Int, screenW: Int, screenH: Int): Boolean {
        val el = observation.elements[index] ?: return false
        runCatching { el.node.refresh() }
        if (!runCatching { el.node.isVisibleToUser }.getOrDefault(true)) return false
        return SafetyNet.boundsSane(el.bounds, screenW, screenH)
    }

    fun screenDims(): Pair<Int, Int> = observation.screenWidth to observation.screenHeight

    private fun scaleX(x: Int): Int = scaler.x(x)
    private fun scaleY(y: Int): Int = scaler.y(y)
    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)

    companion object {
        private const val TAG = "ActionExecutor"
    }
}

// ---- JsonObject accessors ----------------------------------------------------

private fun elementValue(input: Map<String, kotlinx.serialization.json.JsonElement>, key: String): kotlinx.serialization.json.JsonElement? =
    input[key]

private fun intValue(input: Map<String, kotlinx.serialization.json.JsonElement>, key: String): Int? =
    (elementValue(input, key) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()

private fun doubleValue(input: Map<String, kotlinx.serialization.json.JsonElement>, key: String): Double? =
    (elementValue(input, key) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()

private fun strValue(input: Map<String, kotlinx.serialization.json.JsonElement>, key: String): String? =
    (elementValue(input, key) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()

private fun boolValue(input: Map<String, kotlinx.serialization.json.JsonElement>, key: String): Boolean? =
    (elementValue(input, key) as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNullSafe()

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

private fun kotlinx.serialization.json.JsonPrimitive.booleanOrNullSafe(): Boolean? =
    when (content.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }
