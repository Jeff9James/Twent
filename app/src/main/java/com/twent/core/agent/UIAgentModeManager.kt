package com.twent.core.agent

import android.content.Context
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object UIAgentModeManager {
    private const val TAG = "UIAgentModeManager"

    // Lazy singleton for cross-session brain
    private var _globalBrain: com.twent.api.chat.brain.TwGlobalBrain? = null
    private fun getGlobalBrain(context: Context): com.twent.api.chat.brain.TwGlobalBrain {
        return _globalBrain ?: com.twent.api.chat.brain.TwGlobalBrain.getInstance(context).also { _globalBrain = it }
    }

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private var _onCompleteCallback: ((Boolean) -> Unit)? = null
    
    val uiAutomationKeywords = listOf(
        "open", "tap", "click", "scroll", "swipe", "type", "input",
        "navigate", "press", "back", "home", "switch", "delete",
        "settings", "app", "screen", "menu", "button", "text field",
        "open", "", "", "input", "", "per", "settings", "app", "", "simple", "per"
    )
    
    fun setEnabled(enabled: Boolean) {
        Log.d(TAG, "UI Agent Mode ${if (enabled) "enabled" else "disabled"}")
        _isEnabled.value = enabled
    }
    
    fun toggle() {
        setEnabled(!_isEnabled.value)
    }
    
    fun isUIAutomationTask(message: String): Boolean {
        val lowerMessage = message.lowercase()
        return uiAutomationKeywords.any { keyword ->
            lowerMessage.contains(keyword)
        } || message.contains("automation") || message.contains("automate")
    }
    
    fun setRunning(running: Boolean) {
        _isRunning.value = running
    }
    
    fun onComplete(callback: ((Boolean) -> Unit)?) {
        _onCompleteCallback = callback
    }
    
    fun notifyComplete(success: Boolean) {
        _onCompleteCallback?.invoke(success)
    }

    // ─── TwGlobalBrain integration ─────────────────────────────────────────

    /**
     * Get cross-session memory context for the overlay agent.
     * Called by AutomationController or wherever the overlay agent is wired.
     */
    fun getOverlaySystemPromptAddition(context: Context, currentTask: String? = null): String {
        return getGlobalBrain(context).getOverlaySystemPromptAddition(currentTask)
    }

    /**
     * Get a condensed one-line memory summary for tight contexts.
     */
    fun getOverlayMemorySummary(context: Context): String {
        return getGlobalBrain(context).getOverlayMemorySummary()
    }

    /**
     * Track a tool call from the overlay agent for shared insights.
     */
    fun trackOverlayToolCall(context: Context, toolName: String) {
        getGlobalBrain(context).trackToolCall(
            toolName,
            com.twent.api.chat.brain.TwGlobalBrain.AgentType.OVERLAY
        )
    }

    /**
     * Handle a brain tool call from overlay context.
     */
    fun handleOverlayBrainTool(context: Context, toolName: String, parameters: Map<String, String>): String? {
        return getGlobalBrain(context).handleBrainTool(toolName, parameters)
    }
}