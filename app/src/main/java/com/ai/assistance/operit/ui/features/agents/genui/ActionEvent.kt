package com.ai.assistance.operit.ui.features.agents.genui

/**
 * Structured action event emitted by interactive GenUI components.
 *
 * Mirrors the React renderer's [ActionEvent] contract from
 * `openui-docs/openui-lang/interactivity.mdx` + the OpenClaw-OS architecture
 * reference's `renderer-actions.ts` (OpenUrl, ContinueConversation handlers,
 * appContext prefix, SECRET_KEY redaction).
 *
 * @param type Action type — see [BuiltinActionType] for built-ins, or a
 *   custom string for component-specific actions.
 * @param params Extra parameters from the triggering component.
 * @param humanFriendlyMessage Display label for the action.
 * @param formState Raw field values at the moment of the action.
 * @param formName Name of the form that scoped this action, if any.
 */
data class ActionEvent(
    val type: String,
    val params: Map<String, Any?> = emptyMap(),
    val humanFriendlyMessage: String? = null,
    val formState: Map<String, Any?>? = null,
    val formName: String? = null
)

/**
 * Built-in action types handled by the runtime / host.
 * Mirrors `interactivity.mdx` + OpenClaw-OS renderer-actions.ts.
 */
object BuiltinActionType {
    /** Open a URL in the system browser (mirrors @OpenUrl). */
    const val OPEN_URL = "open_url"

    /** Send the user's intent back to the LLM (mirrors @ToAssistant). */
    const val CONTINUE_CONVERSATION = "continue_conversation"

    /** Copy text to the system clipboard (mirrors @CopyToClipboard). */
    const val COPY_TO_CLIPBOARD = "copy_to_clipboard"

    /** Show a brief system toast (mirrors @ShowToast). */
    const val SHOW_TOAST = "show_toast"

    /** Navigate to an in-app route (mirrors @Navigate). */
    const val NAVIGATE = "navigate"

    // Custom Twent action types.
    const val BUTTON_CLICK = "button_click"
    const val FOLLOW_UP = "follow_up"
    const val STATE_SET = "state_set"
    const val TOOL_RUN = "tool_run"
}

/**
 * Structured error reported via the `onError` callback. Mirrors the
 * React renderer's [OpenUIError] shape from
 * `openui-docs/openui-lang/troubleshooting.mdx`.
 */
data class GenUiError(
    val source: ErrorSource,
    val code: ErrorCode,
    val message: String,
    val hint: String? = null,
    val statementId: String? = null
)

enum class ErrorSource { PARSER, QUERY, MUTATION, RUNTIME, RENDERER }

enum class ErrorCode {
    UNKNOWN_COMPONENT,   // Component name not in the library
    MISSING_REQUIRED,    // Required prop not provided
    NULL_REQUIRED,       // Required prop explicitly null
    EXCESS_ARGS,         // More positional args than schema params
    INLINE_RESERVED,     // Query/Mutation used inline instead of top-level
    PARSE_FAILED,        // Response produced no renderable root
    PARSE_EXCEPTION,     // Parser crashed on malformed input
    TOOL_NOT_FOUND,      // Tool name not in toolProvider
    SET_ON_NON_STATE,    // @Set($var) where $var is a component/query/mutation
    RESET_ON_NON_STATE,  // @Reset($var) where $var is a component/query/mutation
    RUNTIME_ERROR,       // Expression evaluation failed on a prop
    RENDER_ERROR,        // Component threw during render
    ACTION_STEP_FAILED   // @Set / @Reset / @Run / @ToAssistant / @OpenUrl failed
}

/**
 * Form-field binding, mirroring `useStateField` from
 * `openui-docs/openui-lang/interactivity.mdx`.
 */
data class Field(
    val name: String,
    val value: Any?,
    val setValue: (Any?) -> Unit
)

/**
 * Pattern used to redact likely-secret keys before sending the
 * reactive state back to the LLM as `appContext` (defense in depth).
 * From OpenClaw-OS `renderer-actions.ts::SECRET_KEY_PATTERN`.
 */
val SECRET_KEY_PATTERN = Regex("password|token|secret|apikey|api_key|auth", RegexOption.IGNORE_CASE)

/**
 * Strips values for keys that look like secrets from a state map.
 * The host should call this before serializing state into the
 * `<context>` envelope that ships back to the LLM.
 */
fun redactSecrets(state: Map<String, Any?>): Map<String, Any?> {
    if (state.isEmpty()) return state
    val out = LinkedHashMap<String, Any?>(state.size)
    for ((k, v) in state) {
        if (SECRET_KEY_PATTERN.containsMatchIn(k)) {
            out[k] = "[REDACTED]"
        } else out[k] = v
    }
    return out
}
