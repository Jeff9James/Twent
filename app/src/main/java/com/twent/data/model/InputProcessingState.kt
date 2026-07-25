package com.twent.data.model

sealed class InputProcessingState {
    /** idlestate */
    object Idle : InputProcessingState()

    data class Processing(val message: String) : InputProcessingState()

    data class Connecting(val message: String) : InputProcessingState()

    data class Receiving(val message: String) : InputProcessingState()

    data class ExecutingTool(val toolName: String) : InputProcessingState()

    data class ToolProgress(
        val toolName: String,
        val progress: Float,
        val message: String = ""
    ) : InputProcessingState()

    /** new：currentlyprocesstoolresult */
    data class ProcessingToolResult(val toolName: String) : InputProcessingState()

    data class Summarizing(val message: String) : InputProcessingState()

    data class ExecutingPlan(val message: String) : InputProcessingState()

    /** processdone */
    object Completed : InputProcessingState()

    data class Error(val message: String) : InputProcessingState()

    /**
     * A Composio tool requires authentication. The UI should show an auth dialog
     * and open the Connect Link in the browser. After the user completes auth,
     * the tool will be retried automatically.
     */
    data class NeedsAuth(val toolkitSlug: String) : InputProcessingState()
}