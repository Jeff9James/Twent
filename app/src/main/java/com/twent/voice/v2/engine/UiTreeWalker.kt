package com.twent.voice.v2.engine

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest

/**
 * NeuralBridge-style UiTreeWalker.
 * Walks the accessibility node tree and extracts semantic information
 * optimized for AI agent consumption.
 *
 * Produces compact tabular format (73% token reduction vs verbose XML).
 * Uses hash-based stable element IDs for cross-frame consistency.
 */
class UiTreeWalker(
    private val accessibilityService: AccessibilityService
) {
    companion object {
        private const val TAG = "UiTreeWalker"
        private const val MAX_RECURSION_DEPTH = 50

        private val BUTTON_CLASSES = setOf(
            "android.widget.Button",
            "android.widget.ImageButton",
            "androidx.appcompat.widget.AppCompatButton",
            "com.google.android.material.button.MaterialButton"
        )
        private val INPUT_CLASSES = setOf(
            "android.widget.EditText",
            "androidx.appcompat.widget.AppCompatEditText",
            "com.google.android.material.textfield.TextInputEditText"
        )
        private val TEXT_CLASSES = setOf(
            "android.widget.TextView",
            "android.widget.TextClock",
            "androidx.appcompat.widget.AppCompatTextView"
        )
        private val IMAGE_CLASSES = setOf(
            "android.widget.ImageView",
            "androidx.appcompat.widget.AppCompatImageView"
        )
        private val LIST_CLASSES = setOf(
            "android.widget.ListView",
            "android.widget.RecyclerView",
            "androidx.recyclerview.widget.RecyclerView"
        )
        private val SCROLL_CLASSES = setOf(
            "android.widget.ScrollView",
            "android.widget.HorizontalScrollView",
            "androidx.core.widget.NestedScrollView"
        )
    }

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    data class UiElement(
        val elementId: String,
        val resourceId: String?,
        val className: String?,
        val text: String?,
        val contentDescription: String?,
        val bounds: Bounds?,
        val visible: Boolean,
        val enabled: Boolean,
        val clickable: Boolean,
        val scrollable: Boolean,
        val focusable: Boolean,
        val longClickable: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
        val semanticType: String
    )

    data class UiTree(
        val elements: List<UiElement>,
        val foregroundApp: String,
        val totalNodes: Int,
        val captureTimestamp: Long
    )

    suspend fun walkTree(
        rootNode: AccessibilityNodeInfo?,
        includeInvisible: Boolean = false,
        maxDepth: Int = 0
    ): UiTree {
        val startTime = System.currentTimeMillis()
        val elements = mutableListOf<UiElement>()
        var totalNodes = 0

        if (rootNode == null) {
            return UiTree(emptyList(), "unknown", 0, startTime)
        }

        val foregroundApp = rootNode.packageName?.toString() ?: "unknown"

        walkNode(
            node = rootNode,
            parentId = null,
            depth = 0,
            maxDepth = maxDepth,
            includeInvisible = includeInvisible,
            elements = elements,
            totalNodes = { totalNodes++ }
        )

        val elapsedMs = System.currentTimeMillis() - startTime
        Log.i(TAG, "UI tree walk: ${elements.size} elements, $totalNodes nodes, ${elapsedMs}ms")

        return UiTree(elements, foregroundApp, totalNodes, startTime)
    }

    /**
     * Format UI tree as compact tabular string for LLM consumption.
     * Format: IDX | resource_id | text | desc | flags | bounds
     */
    fun formatCompact(tree: UiTree, filter: String = "interactive"): String {
        val filtered = when (filter) {
            "all" -> tree.elements
            "text" -> tree.elements.filter { !it.text.isNullOrEmpty() || !it.contentDescription.isNullOrEmpty() }
            else -> tree.elements.filter {
                it.clickable || it.focusable || it.scrollable || it.checkable ||
                    !it.text.isNullOrEmpty() || !it.contentDescription.isNullOrEmpty()
            }
        }

        return buildString {
            append("IDX | resource_id | text | desc | flags | bounds\n")
            filtered.forEachIndexed { idx, e ->
                val flags = buildString {
                    if (e.clickable) append("c")
                    if (e.focusable) append("f")
                    if (e.scrollable) append("s")
                    if (e.checkable) append("k")
                }
                val bounds = e.bounds?.let { "[${it.left},${it.top},${it.right},${it.bottom}]" } ?: ""
                append("$idx | ${e.resourceId ?: ""} | ${e.text ?: ""} | ${e.contentDescription ?: ""} | $flags | $bounds\n")
            }
        }.trimEnd()
    }

    private fun walkNode(
        node: AccessibilityNodeInfo,
        parentId: String?,
        depth: Int,
        maxDepth: Int,
        includeInvisible: Boolean,
        elements: MutableList<UiElement>,
        totalNodes: () -> Unit
    ) {
        totalNodes()
        if (depth >= MAX_RECURSION_DEPTH) return
        if (maxDepth > 0 && depth >= maxDepth) return
        if (!includeInvisible && !node.isVisibleToUser) return

        val element = extractElement(node, parentId, depth)
        elements.add(element)

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            try {
                walkNode(
                    node = child,
                    parentId = element.elementId,
                    depth = depth + 1,
                    maxDepth = maxDepth,
                    includeInvisible = includeInvisible,
                    elements = elements,
                    totalNodes = totalNodes
                )
            } finally {
                @Suppress("DEPRECATION") child.recycle()
            }
        }
    }

    private fun extractElement(
        node: AccessibilityNodeInfo,
        parentId: String?,
        depth: Int
    ): UiElement {
        val className = node.className?.toString() ?: ""
        val resourceId = node.viewIdResourceName ?: ""
        val text = node.text?.toString() ?: ""
        val contentDesc = node.contentDescription?.toString() ?: ""

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val elementBounds = Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom)

        val elementId = generateElementId(resourceId, className, text, elementBounds, parentId)
        val semanticType = classifySemanticType(node, className)

        return UiElement(
            elementId = elementId,
            resourceId = resourceId.ifEmpty { null },
            className = className.ifEmpty { null },
            text = text.ifEmpty { null },
            contentDescription = contentDesc.ifEmpty { null },
            bounds = elementBounds,
            visible = node.isVisibleToUser,
            enabled = node.isEnabled,
            clickable = node.isClickable,
            scrollable = node.isScrollable,
            focusable = node.isFocusable,
            longClickable = node.isLongClickable,
            checkable = node.isCheckable,
            checked = node.isChecked,
            semanticType = semanticType
        )
    }

    private fun generateElementId(
        resourceId: String,
        className: String,
        text: String,
        bounds: Bounds,
        parentId: String?
    ): String {
        val roundedBounds = Bounds(
            (bounds.left / 10) * 10,
            (bounds.top / 10) * 10,
            (bounds.right / 10) * 10,
            (bounds.bottom / 10) * 10
        )
        val combined = "$resourceId|$className|$text|$roundedBounds|$parentId"
        return hashString(combined)
    }

    private fun hashString(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.substring(0, 16)
    }

    private fun classifySemanticType(
        node: AccessibilityNodeInfo,
        className: String
    ): String {
        return when {
            className in BUTTON_CLASSES || node.isClickable -> "button"
            className in INPUT_CLASSES || node.isEditable -> "input"
            className in TEXT_CLASSES -> "text"
            className in IMAGE_CLASSES -> "image"
            className in LIST_CLASSES -> "list"
            className in SCROLL_CLASSES || node.isScrollable -> "scroll"
            node.isCheckable -> "checkbox"
            else -> "container"
        }
    }
}
