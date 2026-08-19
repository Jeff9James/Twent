package com.twent.features.agent

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Resolves element selectors using NeuralBridge's multi-strategy priority chain.
 *
 * Resolution order:
 * 1. Exact text match
 * 2. Partial text match
 * 3. Content description match
 * 4. Resource ID suffix match
 * 5. Combined AND logic (multiple criteria must match)
 * 6. Fuzzy fallback (best-effort match)
 *
 * Tiebreakers when multiple candidates match:
 * - Visible before invisible
 * - Interactive (clickable/focusable/scrollable) before non-interactive
 * - Closest to screen center before edge
 */
object ElementResolver {
    private const val TAG = "ElementResolver"

    /**
     * Resolve a target node from a flat element map using the provided criteria.
     * Each criterion is optional; if all are null, falls back to first visible interactive.
     */
    fun resolve(
        elements: Map<Int, ScreenObserver.Element>,
        exactText: String? = null,
        partialText: String? = null,
        contentDesc: String? = null,
        resourceIdSuffix: String? = null,
        className: String? = null,
        clickable: Boolean? = null,
        focusable: Boolean? = null,
        scrollable: Boolean? = null,
        editable: Boolean? = null,
    ): ScreenObserver.Element? {
        val candidates = elements.values.toList()
        if (candidates.isEmpty()) return null

        // Phase 1: exact match
        val exact = candidates.filter { e ->
            matchesExact(e, exactText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable)
        }
        if (exact.isNotEmpty()) return tiebreak(exact)

        // Phase 2: partial text match
        val partial = candidates.filter { e ->
            matchesPartial(e, partialText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable)
        }
        if (partial.isNotEmpty()) return tiebreak(partial)

        // Phase 3: content description only
        val descOnly = candidates.filter { e ->
            matchesDescOnly(e, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable)
        }
        if (descOnly.isNotEmpty()) return tiebreak(descOnly)

        // Phase 4: resource ID suffix only
        val idOnly = candidates.filter { e ->
            matchesIdOnly(e, resourceIdSuffix, className, clickable, focusable, scrollable, editable)
        }
        if (idOnly.isNotEmpty()) return tiebreak(idOnly)

        // Phase 5: combined AND logic (all non-null criteria must match)
        val combined = candidates.filter { e ->
            matchesCombined(e, exactText, partialText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable)
        }
        if (combined.isNotEmpty()) return tiebreak(combined)

        // Phase 6: fuzzy fallback - pick best candidate by heuristic score
        return fuzzyBest(candidates)
    }

    /**
     * Resolve from a live node tree rather than a pre-built element map.
     * Walks all windows and applies the same resolution chain.
     */
    suspend fun resolveFromTree(
        roots: List<AccessibilityNodeInfo>,
        exactText: String? = null,
        partialText: String? = null,
        contentDesc: String? = null,
        resourceIdSuffix: String? = null,
        className: String? = null,
        clickable: Boolean? = null,
        focusable: Boolean? = null,
        scrollable: Boolean? = null,
        editable: Boolean? = null,
    ): AccessibilityNodeInfo? {
        val all = mutableListOf<AccessibilityNodeInfo>()
        val visited = mutableSetOf<Int>()
        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                val id = node.hashCode()
                if (!visited.add(id)) continue
                all.add(node)
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }

        // Phase 1: exact
        val exact = all.filter { matchesNodeExact(it, exactText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable) }
        if (exact.isNotEmpty()) return tiebreakNodes(exact)

        // Phase 2: partial text
        val partial = all.filter { matchesNodePartial(it, partialText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable) }
        if (partial.isNotEmpty()) return tiebreakNodes(partial)

        // Phase 3: desc only
        val descOnly = all.filter { matchesNodeDescOnly(it, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable) }
        if (descOnly.isNotEmpty()) return tiebreakNodes(descOnly)

        // Phase 4: id only
        val idOnly = all.filter { matchesNodeIdOnly(it, resourceIdSuffix, className, clickable, focusable, scrollable, editable) }
        if (idOnly.isNotEmpty()) return tiebreakNodes(idOnly)

        // Phase 5: combined
        val combined = all.filter { matchesNodeCombined(it, exactText, partialText, contentDesc, resourceIdSuffix, className, clickable, focusable, scrollable, editable) }
        if (combined.isNotEmpty()) return tiebreakNodes(combined)

        // Phase 6: fuzzy
        return fuzzyBestNodes(all)
    }

    // ---- Phase matchers (ScreenObserver.Element) ----

    private fun matchesExact(
        e: ScreenObserver.Element,
        exactText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (exactText != null && !e.node.nodeText().equals(exactText, ignoreCase = true)) return false
        if (contentDesc != null && !e.node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !e.node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !e.node.nodeClass().contains(className)) return false
        if (clickable == true && !e.node.isClickable) return false
        if (focusable == true && !e.node.isFocusable) return false
        if (scrollable == true && !e.node.isScrollable) return false
        if (editable == true && !e.node.isEditable) return false
        return exactText != null || contentDesc != null || resourceIdSuffix != null || className != null
            || clickable != null || focusable != null || scrollable != null || editable != null
    }

    private fun matchesPartial(
        e: ScreenObserver.Element,
        partialText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (partialText != null && !e.node.nodeText().contains(partialText, ignoreCase = true)) return false
        if (contentDesc != null && !e.node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !e.node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !e.node.nodeClass().contains(className)) return false
        if (clickable == true && !e.node.isClickable) return false
        if (focusable == true && !e.node.isFocusable) return false
        if (scrollable == true && !e.node.isScrollable) return false
        if (editable == true && !e.node.isEditable) return false
        return partialText != null || contentDesc != null || resourceIdSuffix != null || className != null
            || clickable != null || focusable != null || scrollable != null || editable != null
    }

    private fun matchesDescOnly(
        e: ScreenObserver.Element,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (contentDesc == null && resourceIdSuffix == null && className == null
            && clickable == null && focusable == null && scrollable == null && editable == null) return false
        if (contentDesc != null && !e.node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !e.node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !e.node.nodeClass().contains(className)) return false
        if (clickable == true && !e.node.isClickable) return false
        if (focusable == true && !e.node.isFocusable) return false
        if (scrollable == true && !e.node.isScrollable) return false
        if (editable == true && !e.node.isEditable) return false
        return true
    }

    private fun matchesIdOnly(
        e: ScreenObserver.Element,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (resourceIdSuffix == null && className == null
            && clickable == null && focusable == null && scrollable == null && editable == null) return false
        if (resourceIdSuffix != null && !e.node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !e.node.nodeClass().contains(className)) return false
        if (clickable == true && !e.node.isClickable) return false
        if (focusable == true && !e.node.isFocusable) return false
        if (scrollable == true && !e.node.isScrollable) return false
        if (editable == true && !e.node.isEditable) return false
        return true
    }

    private fun matchesCombined(
        e: ScreenObserver.Element,
        exactText: String?,
        partialText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        val hasAny = exactText != null || partialText != null || contentDesc != null || resourceIdSuffix != null
                || className != null || clickable != null || focusable != null || scrollable != null || editable != null
        if (!hasAny) return false
        if (exactText != null && !e.node.nodeText().equals(exactText, ignoreCase = true)) return false
        if (partialText != null && !e.node.nodeText().contains(partialText, ignoreCase = true)) return false
        if (contentDesc != null && !e.node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !e.node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !e.node.nodeClass().contains(className)) return false
        if (clickable == true && !e.node.isClickable) return false
        if (focusable == true && !e.node.isFocusable) return false
        if (scrollable == true && !e.node.isScrollable) return false
        if (editable == true && !e.node.isEditable) return false
        return true
    }

    // ---- Phase matchers (raw AccessibilityNodeInfo) ----

    private fun matchesNodeExact(
        node: AccessibilityNodeInfo,
        exactText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (exactText != null && !node.nodeText().equals(exactText, ignoreCase = true)) return false
        if (contentDesc != null && !node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !node.nodeClass().contains(className)) return false
        if (clickable == true && !node.isClickable) return false
        if (focusable == true && !node.isFocusable) return false
        if (scrollable == true && !node.isScrollable) return false
        if (editable == true && !node.isEditable) return false
        return exactText != null || contentDesc != null || resourceIdSuffix != null || className != null
                || clickable != null || focusable != null || scrollable != null || editable != null
    }

    private fun matchesNodePartial(
        node: AccessibilityNodeInfo,
        partialText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (partialText != null && !node.nodeText().contains(partialText, ignoreCase = true)) return false
        if (contentDesc != null && !node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !node.nodeClass().contains(className)) return false
        if (clickable == true && !node.isClickable) return false
        if (focusable == true && !node.isFocusable) return false
        if (scrollable == true && !node.isScrollable) return false
        if (editable == true && !node.isEditable) return false
        return partialText != null || contentDesc != null || resourceIdSuffix != null || className != null
                || clickable != null || focusable != null || scrollable != null || editable != null
    }

    private fun matchesNodeDescOnly(
        node: AccessibilityNodeInfo,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (contentDesc == null && resourceIdSuffix == null && className == null
            && clickable == null && focusable == null && scrollable == null && editable == null) return false
        if (contentDesc != null && !node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !node.nodeClass().contains(className)) return false
        if (clickable == true && !node.isClickable) return false
        if (focusable == true && !node.isFocusable) return false
        if (scrollable == true && !node.isScrollable) return false
        if (editable == true && !node.isEditable) return false
        return true
    }

    private fun matchesNodeIdOnly(
        node: AccessibilityNodeInfo,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        if (resourceIdSuffix == null && className == null
            && clickable == null && focusable == null && scrollable == null && editable == null) return false
        if (resourceIdSuffix != null && !node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !node.nodeClass().contains(className)) return false
        if (clickable == true && !node.isClickable) return false
        if (focusable == true && !node.isFocusable) return false
        if (scrollable == true && !node.isScrollable) return false
        if (editable == true && !node.isEditable) return false
        return true
    }

    private fun matchesNodeCombined(
        node: AccessibilityNodeInfo,
        exactText: String?,
        partialText: String?,
        contentDesc: String?,
        resourceIdSuffix: String?,
        className: String?,
        clickable: Boolean?,
        focusable: Boolean?,
        scrollable: Boolean?,
        editable: Boolean?,
    ): Boolean {
        val hasAny = exactText != null || partialText != null || contentDesc != null || resourceIdSuffix != null
                || className != null || clickable != null || focusable != null || scrollable != null || editable != null
        if (!hasAny) return false
        if (exactText != null && !node.nodeText().equals(exactText, ignoreCase = true)) return false
        if (partialText != null && !node.nodeText().contains(partialText, ignoreCase = true)) return false
        if (contentDesc != null && !node.nodeContentDesc().contains(contentDesc, ignoreCase = true)) return false
        if (resourceIdSuffix != null && !node.nodeResourceId().endsWith(resourceIdSuffix)) return false
        if (className != null && !node.nodeClass().contains(className)) return false
        if (clickable == true && !node.isClickable) return false
        if (focusable == true && !node.isFocusable) return false
        if (scrollable == true && !node.isScrollable) return false
        if (editable == true && !node.isEditable) return false
        return true
    }

    // ---- Tiebreakers ----

    private fun tiebreak(candidates: List<ScreenObserver.Element>): ScreenObserver.Element {
        // Visible before invisible, interactive before non-interactive, then center-closest
        val sorted = candidates.sortedWith(compareBy(
            { !it.node.isVisibleToUser },
            { !(it.node.isClickable || it.node.isEditable || it.node.isScrollable || it.node.isCheckable) },
            { it.bounds.centerDistSq() },
        ))
        return sorted.first()
    }

    private fun tiebreakNodes(candidates: List<AccessibilityNodeInfo>): AccessibilityNodeInfo {
        val sorted = candidates.sortedWith(compareBy(
            { !it.isVisibleToUser },
            { !(it.isClickable || it.isEditable || it.isScrollable || it.isCheckable) },
            { it.screenCenterDistSq() },
        ))
        return sorted.first()
    }

    private fun fuzzyBest(candidates: List<ScreenObserver.Element>): ScreenObserver.Element? {
        if (candidates.isEmpty()) return null
        val scored = candidates.map { e ->
            val score = fuzzyScore(e)
            e to score
        }
        val max = scored.maxByOrNull { it.second } ?: return candidates.first()
        return max.first
    }

    private fun fuzzyBestNodes(candidates: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        if (candidates.isEmpty()) return null
        val scored = candidates.map { node ->
            val r = android.graphics.Rect()
            node.getBoundsInScreen(r)
            val score = fuzzyScoreNode(node, r)
            node to score
        }
        val max = scored.maxByOrNull { it.second } ?: return candidates.first()
        return max.first
    }

    private fun fuzzyScore(e: ScreenObserver.Element): Int {
        var score = 0
        val node = e.node
        if (node.isVisibleToUser) score += 10
        if (node.isClickable || node.isEditable) score += 20
        if (!node.nodeText().isNullOrBlank()) score += 15
        if (!node.nodeContentDesc().isNullOrBlank()) score += 10
        if (!node.nodeResourceId().isNullOrBlank()) score += 5
        return score
    }

    private fun fuzzyScoreNode(node: AccessibilityNodeInfo, bounds: Rect): Int {
        var score = 0
        if (node.isVisibleToUser) score += 10
        if (node.isClickable || node.isEditable) score += 20
        if (!node.nodeText().isNullOrBlank()) score += 15
        if (!node.nodeContentDesc().isNullOrBlank()) score += 10
        if (!node.nodeResourceId().isNullOrBlank()) score += 5
        // Slight preference for center-positioned elements
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        score -= (kotlin.math.abs(cx - 540) + kotlin.math.abs(cy - 800)) / 100
        return score
    }

    // ---- Node property helpers ----

    private fun AccessibilityNodeInfo.nodeText(): String = this.text?.toString() ?: ""
    private fun AccessibilityNodeInfo.nodeContentDesc(): String = this.contentDescription?.toString() ?: ""
    private fun AccessibilityNodeInfo.nodeResourceId(): String = this.viewIdResourceName ?: ""
    private fun AccessibilityNodeInfo.nodeClass(): String = this.className?.toString() ?: ""

    private fun android.graphics.Rect.centerDistSq(): Int {
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2
        val dx = cx - 540
        val dy = cy - 800
        return dx * dx + dy * dy
    }

    private fun AccessibilityNodeInfo.screenCenterDistSq(): Int {
        val r = android.graphics.Rect()
        getBoundsInScreen(r)
        return r.centerDistSq()
    }
}
