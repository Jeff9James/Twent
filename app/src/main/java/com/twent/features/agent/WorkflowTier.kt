package com.twent.features.agent

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Workflow-tiered automation policy ported from NeuralBridge's approach.
 *
 * - SEMANTIC: uses accessibility semantics (text, resource-id, content-desc, bounds).
 *   Fast path for native apps, system UI, and most web forms.
 * - VISUAL/COORDINATE: uses screenshots + coordinates. For canvas apps, rich editors,
 *   games, maps, and any custom-drawn UI where accessibility nodes are absent.
 * - DIRECT/BROWSER: for browser/WebView targets that expose a direct input channel.
 *   Twent's current policy avoids browser DOM parsing; this tier keeps that constraint
 *   while still allowing real-touch + SET_TEXT for web inputs.
 *
 * The tier is chosen automatically per task and can be overridden by the agent
 * when observation says the current tier is insufficient.
 */
object WorkflowTier {
    private const val TAG = "WorkflowTier"

    enum class Tier {
        SEMANTIC,
        VISUAL,
        DIRECT_BROWSER,
    }

    data class TierDecision(
        val tier: Tier,
        val reason: String,
        val hints: List<String> = emptyList(),
    )

    fun decide(
        packageName: String?,
        isBrowserTarget: Boolean,
        interactiveCount: Int,
        totalNodes: Int,
        sparse: Boolean,
        hasEditable: Boolean,
        classNameHint: String? = null,
    ): TierDecision {
        // Browser / WebView target: prefer semantic first, fall back to direct
        // touch-then-SET_TEXT if the field is custom-rendered.
        if (isBrowserTarget || packageName.isBrowser()) {
            return if (sparse && totalNodes < 5) {
                TierDecision(
                    tier = Tier.DIRECT_BROWSER,
                    reason = "browser/webview with sparse tree",
                    hints = listOf(
                        "Tap the field with real touch to open the editor session,",
                        "then retry typeText on the focused node.",
                        "Avoid relying on coordinate-only input for form fields.",
                    ),
                )
            } else {
                TierDecision(
                    tier = Tier.SEMANTIC,
                    reason = "browser/webview with usable a11y tree",
                    hints = listOf(
                        "Use text/resource_id/content_desc selectors first.",
                        "If typeText fails, fall back to real-touch tap + SET_TEXT.",
                    ),
                )
            }
        }

        // Native app with usable semantics.
        if (!sparse && interactiveCount > 0) {
            return TierDecision(Tier.SEMANTIC, "native app with interactive nodes")
        }

        // Sparse or empty tree on a native app: visual/coordinate fallback.
        return TierDecision(
            tier = Tier.VISUAL,
            reason = "sparse/empty tree on native app",
            hints = listOf(
                "Use take_screenshot and tap_coordinates/swipe.",
                "Use clickableNodeAt(x,y) so coordinate taps still go through ACTION_CLICK.",
            ),
        )
    }

    fun isSemantic(decision: TierDecision): Boolean = decision.tier == Tier.SEMANTIC
    fun isVisual(decision: TierDecision): Boolean = decision.tier == Tier.VISUAL
    fun isBrowserDirect(decision: TierDecision): Boolean = decision.tier == Tier.DIRECT_BROWSER

    private fun String?.isBrowser(): Boolean {
        if (this == null) return false
        val lower = this.lowercase()
        return lower.contains("chrome") ||
            lower.contains("browser") ||
            lower.contains("firefox") ||
            lower.contains("edge") ||
            lower.contains("opera") ||
            lower.contains("brave") ||
            lower.contains("webview")
    }
}
