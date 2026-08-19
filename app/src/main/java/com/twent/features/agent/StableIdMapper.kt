package com.twent.features.agent

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest

/**
 * Stable element identity system ported from NeuralBridge's hash-based element IDs.
 *
 * Generates stable IDs from: resource-id + class-name + text + bounds (rounded) + parent-id.
 * Tolerates minor layout shifts by rounding bounds to a 10px grid before hashing.
 *
 * Maintains a lifecycle registry so the agent can:
 * - Bind an element index from a prior observation to the current live node.
 * - Remap references across frames when the tree is rebuilt.
 * - Detect stale nodes safely without crashing.
 */
object StableIdMapper {
    private const val TAG = "StableIdMapper"
    private const val HASH_PREFIX_LENGTH = 16

    data class StableRef(
        val stableId: String,
        val lastKnownText: String?,
        val lastKnownResourceId: String?,
        val lastKnownBounds: StableBounds,
        val lastSeenTimestamp: Long,
        var stale: Boolean = false,
    )

    data class StableBounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        fun centerX(): Int = (left + right) / 2
        fun centerY(): Int = (top + bottom) / 2

        fun distanceTo(other: StableBounds): Int {
            val dx = centerX() - other.centerX()
            val dy = centerY() - other.centerY()
            return kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toInt()
        }

        fun areaDelta(other: StableBounds): Int {
            val a1 = (right - left) * (bottom - top)
            val a2 = (other.right - other.left) * (other.bottom - other.top)
            return kotlin.math.abs(a1 - a2)
        }

        fun toRect(): android.graphics.Rect = android.graphics.Rect(left, top, right, bottom)
    }

    private val registry = LinkedHashMap<String, StableRef>()
    private val mutex = Any()

    fun registerOrRefresh(
        resourceId: String?,
        className: String?,
        text: String?,
        bounds: StableBounds,
        parentStableId: String?,
    ): String {
        val candidate = generateStableId(resourceId, className, text, bounds, parentStableId)
        return synchronized(mutex) {
            registry[candidate]?.let { existing ->
                if (!existing.stale) {
                    existing.lastSeenTimestamp = System.currentTimeMillis()
                    existing.lastKnownText = text
                    existing.lastKnownResourceId = resourceId
                    existing.lastKnownBounds = bounds
                    return@synchronized existing.stableId
                }
            }
            val ref = StableRef(
                stableId = candidate,
                lastKnownText = text,
                lastKnownResourceId = resourceId,
                lastKnownBounds = bounds,
                lastSeenTimestamp = System.currentTimeMillis(),
            )
            registry[candidate] = ref
            // Evict oldest entries if registry grows too large.
            if (registry.size > MAX_REGISTRY_SIZE) {
                val oldest = registry.entries.minByOrNull { it.value.lastSeenTimestamp }
                oldest?.let { registry.remove(it.key) }
            }
            candidate
        }
    }

    fun findByStableId(stableId: String): StableRef? = synchronized(mutex) {
        registry[stableId]
    }

    fun remapStableId(
        oldId: String,
        newResourceId: String?,
        newClassName: String?,
        newText: String?,
        newBounds: StableBounds,
        parentStableId: String?,
    ): String? {
        val oldRef = findByStableId(oldId) ?: return null
        val moved = oldRef.lastKnownBounds.distanceTo(newBounds) <= MAX_REMAP_DISTANCE_PX
        val areaChange = oldRef.lastKnownBounds.areaDelta(newBounds)
        val areaStable = areaChange <= MAX_AREA_DELTA
        if (!moved && !areaStable) {
            oldRef.stale = true
            Log.w(TAG, "stableId=$oldId marked stale: bounds moved too far")
            return null
        }
        // Re-register under a new ID reflecting current properties.
        val newId = registerOrRefresh(newResourceId, newClassName, newText, newBounds, parentStableId)
        oldRef.stale = true
        Log.d(TAG, "stableId remap: $oldId -> $newId")
        return newId
    }

    fun markStaleOlderThan(ageMs: Long) = synchronized(mutex) {
        val cutoff = System.currentTimeMillis() - ageMs
        registry.values.forEach { ref ->
            if (!ref.stale && ref.lastSeenTimestamp < cutoff) ref.stale = true
        }
    }

    fun clearStale() = synchronized(mutex) {
        registry.entries.removeAll { it.value.stale }
    }

    fun prune() {
        markStaleOlderThan(STALE_THRESHOLD_MS)
        clearStale()
    }

    fun fromNode(
        node: AccessibilityNodeInfo,
        parentStableId: String?,
    ): StableRefData {
        val boundsRect = android.graphics.Rect()
        node.getBoundsInScreen(boundsRect)
        val bounds = StableBounds(
            left = (boundsRect.left / BOUNDS_GRID) * BOUNDS_GRID,
            top = (boundsRect.top / BOUNDS_GRID) * BOUNDS_GRID,
            right = (boundsRect.right / BOUNDS_GRID) * BOUNDS_GRID,
            bottom = (boundsRect.bottom / BOUNDS_GRID) * BOUNDS_GRID,
        )
        val rid = node.viewIdResourceName
        val cls = node.className?.toString()
        val txt = node.text?.toString()
        val stableId = registerOrRefresh(
            resourceId = rid?.ifEmpty { null },
            className = cls?.ifEmpty { null },
            text = txt?.ifEmpty { null },
            bounds = bounds,
            parentStableId = parentStableId,
        )
        return StableRefData(stableId, bounds)
    }

    data class StableRefData(
        val stableId: String,
        val bounds: StableBounds,
    )

    // ---- Internals ----

    private fun generateStableId(
        resourceId: String?,
        className: String?,
        text: String?,
        bounds: StableBounds,
        parentId: String?,
    ): String {
        val combined = listOfNotNull(
            resourceId?.ifEmpty { null },
            className?.ifEmpty { null },
            text?.ifEmpty { null },
            bounds.left.toString(),
            bounds.top.toString(),
            bounds.right.toString(),
            bounds.bottom.toString(),
            parentId,
        ).joinToString("|")
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(combined.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(HASH_PREFIX_LENGTH)
    }

    companion object {
        private const val BOUNDS_GRID = 10
        private const val MAX_REMAP_DISTANCE_PX = 40
        private const val MAX_AREA_DELTA = 4000
        private const val MAX_REGISTRY_SIZE = 2000
        private const val STALE_THRESHOLD_MS = 5 * 60 * 1000L // 5 minutes
    }
}
