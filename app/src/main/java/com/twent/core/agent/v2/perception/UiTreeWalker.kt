package com.twent.core.agent.v2.perception

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest

/**
 * NeuralBridge-inspired compact UI tree walker.
 * Walks AccessibilityNodeInfo tree directly — no XML serialization.
 * Produces compact tabular output with stable MD5 element IDs.
 */
object UiTreeWalker {

    data class WalkResult(
        val compactText: String,
        val elementMap: Map<String, AccessibilityNodeInfo>,
        val totalCount: Int,
        val interactiveCount: Int
    )

    fun walk(root: AccessibilityNodeInfo?, interactiveOnly: Boolean = true): WalkResult {
        if (root == null) return WalkResult("⚠️ No UI tree available", emptyMap(), 0, 0)

        val elements = mutableListOf<Triple<String, AccessibilityNodeInfo, Int>>()
        var totalCount = 0
        var interactiveCount = 0
        var idx = 0

        fun traverse(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 50) return // Prevent infinite recursion

            val isInteractive = node.isClickable || node.isFocusable ||
                node.isScrollable || node.isLongClickable || node.isCheckable ||
                node.isEditable

            val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()

            totalCount++

            if (isInteractive || hasText) {
                val id = generateId(node)
                elements.add(Triple(id, node, idx))
                idx++
                interactiveCount++
            } else if (!interactiveOnly) {
                val id = generateId(node)
                elements.add(Triple(id, node, idx))
                idx++
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child, depth + 1)
            }
        }

        traverse(root, 0)

        if (elements.isEmpty()) {
            return WalkResult("⚠️ No interactive elements found", emptyMap(), totalCount, 0)
        }

        val sb = StringBuilder()
        elements.forEachIndexed { index, (id, node, _) ->
            val rid = node.viewIdResourceName?.substringAfterLast('.') ?: ""
            val txt = (node.text?.toString() ?: "").take(30).replace("\n", " ")
            val desc = (node.contentDescription?.toString() ?: "").take(30).replace("\n", " ")
            val flags = buildFlags(node)
            val bounds = getBounds(node)

            sb.appendLine("${index}\t${rid}\t${txt}\t${desc}\t${flags}\t${bounds}")
        }

        val map = elements.associate { (id, node, _) -> id to node }

        return WalkResult(
            compactText = sb.toString().trimEnd(),
            elementMap = map,
            totalCount = totalCount,
            interactiveCount = interactiveCount
        )
    }

    fun formatCompact(root: AccessibilityNodeInfo?, interactiveOnly: Boolean = true): WalkResult {
        return walk(root, interactiveOnly)
    }

    fun generateId(node: AccessibilityNodeInfo): String {
        val rid = node.viewIdResourceName ?: ""
        val cls = node.className?.toString() ?: ""
        val txt = node.text?.toString() ?: ""
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val bndStr = "${bounds.left / 10},${bounds.top / 10},${bounds.right / 10},${bounds.bottom / 10}"
        val parent = node.parent?.hashCode() ?: 0

        val raw = "${rid}${cls}${txt}${bndStr}${parent}"
        val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    private fun buildFlags(node: AccessibilityNodeInfo): String {
        val flags = mutableListOf<String>()
        if (node.isClickable) flags.add("c")
        if (node.isFocusable) flags.add("f")
        if (node.isScrollable) flags.add("s")
        if (node.isLongClickable) flags.add("l")
        if (node.isCheckable) flags.add("k")
        if (node.isEditable) flags.add("e")
        if (node.isEnabled) flags.add("n")
        return flags.joinToString(",")
    }

    private fun getBounds(node: AccessibilityNodeInfo): String {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        return "[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]"
    }
}
