package com.twent.features.agent

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Turns the live accessibility tree into a compact, indexed description the model
 * can reason over, plus an index→node map the [ActionExecutor] uses to act. This
 * is the "eyes" of the agent: an a11y-tree-first observation, with screenshots
 * captured separately only when the tree is too sparse to be trustworthy.
 *
 * Output format (NeuralBridge-compatible compact table):
 *   IDX | resource_id | text | desc | flags | bounds
 */
class ScreenObserver(private val service: AgentAccessibilityService) {

    data class Element(
        val index: Int,
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        val stableId: String,
    )

    data class Observation(
        val text: String,
        val elements: Map<Int, Element>,
        val packageName: String?,
        val interactiveCount: Int,
        val isSparse: Boolean,
        /** Real device pixels. */
        val screenWidth: Int,
        val screenHeight: Int,
        /**
         * The coordinate space the model works in: identical to the downscaled
         * screenshot's pixel grid. tap_coordinates/swipe inputs arrive in this
         * space and must be scaled up to real pixels before dispatching.
         */
        val imageWidth: Int,
        val imageHeight: Int,
        val captureTimestampMs: Long,
        /**
         * Hash of the screen's structure (per-element actionable|label|flags),
         * excluding coordinates. Stable across layout shifts / pixel jitter but
         * changes when the set of interactive elements changes. Used by
         * [LoopDetector] to detect a genuinely stalled run (screen unchanged)
         * independent of the coarse full-text diff in [AgentLoop].
         */
        val structureHash: Int,
    )

    data class ScreenContextBundle(
        val observation: Observation,
        val screenshotBase64: String?,
        val screenshotWidth: Int,
        val screenshotHeight: Int,
    )

    private val ownPackage = service.packageName

    fun observe(): Observation {
        val metrics = service.resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels

        val elements = LinkedHashMap<Int, Element>()
        val tableRows = mutableListOf<String>()
        val seen = HashSet<String>()
        var index = 0
        var interactive = 0
        var skippedNodes = 0

        val (imageW, imageH) = imageDimensions(screenW, screenH)

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addAll(rootWindows())
        var visited = 0
        var parentId: String? = null
        val structureParts = mutableListOf<String>()

        while (queue.isNotEmpty() && index < MAX_ELEMENTS && visited < MAX_VISIT) {
            val node = queue.removeFirst()
            visited++

            // Depth tracking via a parallel stack is expensive; use a simpler
            // parent-id pass from StableIdMapper for stable identity.
            try {
                for (i in 0 until node.childCount) {
                    runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
                }

                val pkg = node.packageName?.toString()
                if (pkg == ownPackage) continue
                if (!node.isVisibleToUser) continue

                val bounds = Rect().also { node.getBoundsInScreen(it) }
                if (bounds.width() <= 0 || bounds.height() <= 0) continue

                val clickable = node.isClickable
                val editable = node.isEditable
                val scrollable = node.isScrollable
                val checkable = node.isCheckable
                val label = nodeLabel(node)
                val actionable = clickable || editable || scrollable || checkable

                // Emit actionable nodes and any node that carries visible text.
                if (!actionable && label.isEmpty()) continue

                val signature = "$actionable|$label|${bounds.toShortString()}"
                if (!seen.add(signature)) continue

                // Stable ID from NeuralBridge-style hash of key properties.
                val stableData = StableIdMapper.fromNode(node, parentId)
                parentId = stableData.stableId

                val cls = node.className?.toString()?.substringAfterLast('.') ?: "View"
                val flags = buildString {
                    if (clickable) append('C')
                    if (editable) append('E')
                    if (scrollable) append('S')
                    if (checkable) append(if (node.isChecked) "K+" else "K-")
                }
                if (actionable) interactive++
                structureParts.add("$actionable|$label|$flags")

                // Compact table row (NeuralBridge format, mobile-use parity):
                // the harness computes the element center in the model's image
                // grid — the model NEVER does coordinate math (mobile-use
                // ElementBounds.get_center() + cortex "provide ALL target info"
                // principle). Both a center @(cx,cy) and absolute [l,t,r,b]
                // bounds ship, so index taps and tap_coordinates share one grid.
                val cx = if (screenW > 0) bounds.centerX() * imageW / screenW else bounds.centerX()
                val cy = if (screenH > 0) bounds.centerY() * imageH / screenH else bounds.centerY()
                tableRows.add(
                    "$index | ${node.viewIdResourceName ?: ""} | ${label.escapePipe()} | ${node.contentDescription?.toString()?.escapePipe() ?: ""} | $flags | @($cx,$cy) | [${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]"
                )

                // Keep the node only for this immediate action step.
                elements[index] = Element(index, node, bounds, stableData.stableId)
                index++
            } catch (_: Exception) {
                skippedNodes++
            }
        }

        val pkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        val sparse = interactive < SPARSE_INTERACTIVE || index < SPARSE_TOTAL

        AgentLog.log(
            "OBSERVE",
            "foreground=$pkg elements=$index interactive=$interactive visited=$visited " +
                "skipped=$skippedNodes sparse=$sparse windows=[${windowSummary()}]",
        )

        val header = buildString {
            append("Foreground app: ").append(pkg ?: "unknown").append('\n')
            append("Screen: ").append(imageW).append('x').append(imageH)
            append(" (screenshots and tap/swipe coordinates use this size)").append('\n')
            if (index == 0) {
                append("(No readable UI elements — the screen is likely custom-rendered; ")
                append("use take_screenshot and tap_coordinates.)\n")
            } else {
                append("IDX | resource_id | text | desc | flags | bounds\n")
            }
        }

        val observationText = header + tableRows.joinToString("\n")
        // Task 6: ledger ingest — throttled screen observation → INGEST commit (ephemeral, 1/min)
        try {
            val rawForLedger = observationText.take(500)
            if (rawForLedger.isNotBlank()) {
                // Fire-and-forget on IO; observe() is not suspend so launch via runBlocking fallback
                // Use a lightweight thread to avoid blocking a11y path
                Thread {
                    try {
                        val ctx = service.applicationContext
                        kotlinx.coroutines.runBlocking {
                            com.twent.api.chat.brain.TwIngestionService.getInstance(ctx).onScreenObservation(rawForLedger)
                        }
                    } catch (_: Exception) {}
                }.start()
            }
        } catch (_: Exception) {}

        return Observation(
            text = observationText,
            elements = elements,
            packageName = pkg,
            interactiveCount = interactive,
            isSparse = sparse,
            screenWidth = screenW,
            screenHeight = screenH,
            imageWidth = imageW,
            imageHeight = imageH,
            captureTimestampMs = System.currentTimeMillis(),
            structureHash = structureParts.joinToString("\n").hashCode(),
        )
    }

    /**
     * Lightweight structure hash for stability polling (Artemis dynamic-settle
     * equivalent): walks the live tree with the SAME emission filters and the
     * SAME "$actionable|$label|$flags" format as [observe]'s structureHash
     * (minus the duplicate-signature dedupe and rect allocation details), so
     * the value is directly comparable across full and light observations.
     * No element table, no strings, no ledger ingest. Cheap enough to sample
     * every ~120ms while waiting for the screen to stabilize.
     *
     * Note: on screens heavy with duplicate siblings (deduped in [observe]
     * but counted here) the hashes can differ spuriously — the poll loop,
     * which compares light-vs-light, is the backstop and stays correct.
     */
    fun observeLight(): Int {
        val parts = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addAll(rootWindows())
        var visited = 0
        var emitted = 0
        val bounds = Rect()
        while (queue.isNotEmpty() && emitted < MAX_ELEMENTS && visited < LIGHT_VISIT) {
            val node = queue.removeFirst()
            visited++
            try {
                for (i in 0 until node.childCount) {
                    runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
                }
                if (node.packageName?.toString() == ownPackage) continue
                if (!node.isVisibleToUser) continue
                bounds.set(0, 0, -1, -1)
                runCatching { node.getBoundsInScreen(bounds) }
                if (bounds.width() <= 0 || bounds.height() <= 0) continue
                val clickable = node.isClickable
                val editable = node.isEditable
                val scrollable = node.isScrollable
                val checkable = node.isCheckable
                val label = nodeLabel(node)
                val actionable = clickable || editable || scrollable || checkable
                if (!actionable && label.isEmpty()) continue
                val flags = buildString {
                    if (clickable) append('C')
                    if (editable) append('E')
                    if (scrollable) append('S')
                    if (checkable) append(if (node.isChecked) "K+" else "K-")
                }
                parts.add("$actionable|$label|$flags")
                emitted++
            } catch (_: Exception) {
            }
        }
        return parts.joinToString("\n").hashCode()
    }

    /** Captures the screen and returns a downscaled base64 JPEG, or null. */
    suspend fun screenshotBase64(): String? = withContext(Dispatchers.Default) {
        // Fast path: raw `screencap` pixels via the Shizuku shell (Artemis
        // `adb exec-out screencap` equivalent) — true pixels with no
        // AccessibilityService rate limiting. Falls through on any failure.
        captureViaShizukuScreencap()?.let { return@withContext it }
        // Opt-in high-fidelity path: MediaProjection captures true pixels
        // (better than AccessibilityService.takeScreenshot on some OEM skins,
        // which can blank out or rate-limit). Falls back to the a11y path when
        // no live projection token exists.
        if (service.captureMode == AgentAccessibilityService.CaptureMode.MEDIA_PROJECTION) {
            captureViaMediaProjection()?.let { return@withContext it }
            AgentLog.log("SCREENSHOT", "MediaProjection unavailable — falling back to a11y capture")
        }
        val bitmap = service.captureScreenshot()
        if (bitmap == null) {
            AgentLog.log("SCREENSHOT", "capture returned null")
            return@withContext null
        }
        val scaled = downscale(bitmap, MAX_IMAGE_DIM)
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * Raw-pixel capture via Shizuku `screencap -p` to a cache file, decoded
     * and downscaled exactly like every other path. Null when Shizuku is
     * unavailable, denied, or the capture fails — the caller falls back to
     * MediaProjection / accessibility capture.
     */
    private suspend fun captureViaShizukuScreencap(): String? = withContext(Dispatchers.IO) {
        if (!com.twent.core.tools.system.ShizukuAuthorizer.hasShizukuPermission()) return@withContext null
        runCatching {
            val ctx = service.applicationContext ?: service
            val executor = com.twent.core.tools.system.shell.ShellExecutorFactory.getExecutor(
                ctx,
                com.twent.core.tools.system.AndroidPermissionLevel.SHIZUKU,
            )
            if (!executor.isAvailable() || !executor.hasPermission().granted) return@withContext null
            val tmp = java.io.File(service.cacheDir, "agent_shizuku_shot.png")
            val result = executor.executeCommand(
                "screencap -p ${tmp.absolutePath}",
                com.twent.core.tools.system.ShellIdentity.DEFAULT,
            )
            if (!result.success) return@withContext null
            val bitmap = android.graphics.BitmapFactory.decodeFile(tmp.absolutePath)
                ?: return@withContext null
            val scaled = downscale(bitmap, MAX_IMAGE_DIM)
            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            runCatching { tmp.delete() }
            AgentLog.log("SCREENSHOT", "captured via shizuku screencap (${stream.size() / 1024} KB jpeg)")
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        }.onFailure {
            AgentLog.log("SCREENSHOT", "shizuku screencap failed: ${it.message}")
        }.getOrNull()
    }

    /**
     * Captures via an active MediaProjection (if one is held) and returns a
     * downscaled base64 JPEG, or null when no projection is active / capture
     * fails. Reuses the app-wide [MediaProjectionHolder] + capture manager so we
     * don't stand up a second virtual display.
     */
    private suspend fun captureViaMediaProjection(): String? = withContext(Dispatchers.IO) {
        val projection = com.twent.core.tools.system.MediaProjectionHolder.mediaProjection
            ?: return@withContext null
        runCatching {
            val manager = com.twent.core.tools.system.MediaProjectionCaptureManager(
                service.applicationContext,
                projection,
            )
            manager.setupDisplay()
            val tmp = java.io.File(service.cacheDir, "agent_mp_shot.png")
            if (!manager.captureToFile(tmp)) return@withContext null
            val bitmap = android.graphics.BitmapFactory.decodeFile(tmp.absolutePath)
                ?: return@withContext null
            val scaled = downscale(bitmap, MAX_IMAGE_DIM)
            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            runCatching { tmp.delete() }
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        }.onFailure {
            AgentLog.log("SCREENSHOT", "MediaProjection capture failed: ${it.message}")
        }.getOrNull()
    }

    /** Combined observation bundle: compact UI table + optional screenshot. */
    suspend fun observeWithScreenshot(includeScreenshot: Boolean = false): ScreenContextBundle {
        val observation = observe()
        val screenshotBase64 = if (includeScreenshot) screenshotBase64() else null
        return ScreenContextBundle(
            observation = observation,
            screenshotBase64 = screenshotBase64,
            screenshotWidth = observation.imageWidth,
            screenshotHeight = observation.imageHeight,
        )
    }

    private fun downscale(src: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxDim) return src
        val scale = maxDim.toFloat() / longest
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun rootWindows(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        runCatching { service.rootInActiveWindow }.getOrNull()?.let { roots.add(it) }
        runCatching { service.windows }.getOrNull()?.forEach { window ->
            runCatching { window.root }.getOrNull()?.let { roots.add(it) }
        }
        return roots
    }

    private fun windowSummary(): String =
        runCatching { service.windows }.getOrNull().orEmpty().joinToString(", ") { window ->
            val root = runCatching { window.root }.getOrNull()
            val pkg = runCatching { root?.packageName }.getOrNull() ?: "?"
            val type = runCatching { window.type }.getOrDefault(-1)
            "type=$type pkg=$pkg root=${root != null}"
        }

    private fun nodeLabel(node: AccessibilityNodeInfo): String {
        val raw = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: node.hintText?.toString()?.takeIf { it.isNotBlank() }?.let { "hint:$it" }
            ?: ""
        return raw.replace('\n', ' ').trim().take(MAX_LABEL)
    }

    private fun String.escapePipe(): String = replace("|", "\\|")

    private fun imageDimensions(screenW: Int, screenH: Int): Pair<Int, Int> {
        val longest = maxOf(screenW, screenH)
        if (longest <= MAX_IMAGE_DIM) return screenW to screenH
        val scale = MAX_IMAGE_DIM.toFloat() / longest
        return (screenW * scale).toInt().coerceAtLeast(1) to
            (screenH * scale).toInt().coerceAtLeast(1)
    }

    companion object {
        private const val MAX_ELEMENTS = 120
        private const val MAX_VISIT = 4_000
        private const val LIGHT_VISIT = 1_500
        private const val MAX_LABEL = 60
        private const val SPARSE_INTERACTIVE = 3
        private const val SPARSE_TOTAL = 5
        private const val MAX_IMAGE_DIM = 1092
        private const val JPEG_QUALITY = 70
    }
}
