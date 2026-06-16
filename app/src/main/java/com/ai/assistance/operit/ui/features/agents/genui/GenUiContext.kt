package com.ai.assistance.operit.ui.features.agents.genui

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.ActionStep
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Expr
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Stmt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════════════════════
// Context envelope
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Round-trip envelope used by the chat renderer to persist form/field
 * state across turns. Mirrors `<context>...</context>` framing from
 * `openui-docs/chat/artifacts.mdx` + `openui-docs/chat/persistence.mdx`.
 *
 * The trailing JSON object in the envelope carries reactive `$variable`
 * values the renderer needs to hydrate. Empty body = no state.
 */
object ContextEnvelope {
    private const val OPEN = "<context>"
    private const val CLOSE = "</context>"

    fun wrap(jsonBody: String, body: String = ""): String {
        // Escape `<` and `>` inside the JSON body so user-typed `<context>`
        // markers don't collide with the framing.
        val safe = jsonBody.replace("<", "\\u003c").replace(">", "\\u003e")
        val prefix = if (body.isNotEmpty()) body + "\n" else ""
        return "$prefix$OPEN$safe$CLOSE"
    }

    fun separate(raw: String): Pair<String, String> {
        // Anchor on the LAST </context> close (avoids backtracking traps
        // where a user-typed <context> mid-text would bind to the wrong close).
        val closeIdx = raw.lastIndexOf(CLOSE)
        if (closeIdx == -1) return raw to ""
        val body = raw.substring(0, closeIdx).trimEnd()
        // Strip the wrapper itself.
        val openIdx = body.lastIndexOf(OPEN)
        val contextString = if (openIdx != -1) {
            body.substring(openIdx + OPEN.length)
        } else ""
        val visibleBody = if (openIdx != -1) body.substring(0, openIdx).trimEnd() else body
        return visibleBody to contextString
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Inline-mode segmenter (text + ```openui-lang``` fences + <genui> tag)
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Splits a streaming response into ordered `{type:"text", content}` and
 * `{type:"openui", content}` segments. Handles:
 *  - `<genui>...</genui>` tags (the modern format)
 *  - ```openui-lang ... ``` fences (the alternate format)
 *  - "pure code" (no fences, no tags) — backward compat
 *  - streaming unclosed tail (renders progressively)
 *
 * Mirrors `parseInlineResponse` from `openui-docs/chat/genui.mdx` +
 * `incremental-editing.mdx`.
 */
object InlineSegmenter {

    private val FENCE = Regex("```openui-lang\\s*\\n([\\s\\S]*?)```")
    private val STREAMING_FENCE = Regex("```openui-lang\\s*\\n([\\s\\S]*)$")
    // A single OpenUI Lang statement: `ident = ...` (possibly with leading ws).
    // Used to detect a "pure code" stream when neither <genui> nor fences
    // are present. Note: arrays/objects span multiple lines, so we don't
    // require every line to be a statement — we just look for at least one
    // `ident = ` assignment on a non-blank line, which is the canonical
    // shape of an OpenUI Lang program.
    //
    // CRITICAL: this regex is matched via `containsMatchIn` below, NOT
    // `matches`. Kotlin's `Regex.matches()` is a FULL match anchored at
    // both ends, and this pattern has no end anchor — so `matches("root = Card([")`
    // returns false (it only matches the prefix `root = `, not the trailing
    // `Card([`). `containsMatchIn` uses `find()` semantics, which is what
    // "is this line an `ident = ...` assignment?" actually wants.
    private val STMT_LINE = Regex("^\\s*[a-zA-Z_$][\\w$]*\\s*=[^=]")

    fun segment(raw: String): List<Segment> {
        if (raw.isEmpty()) return emptyList()
        // Case 2: <genui>...</genui> tag → exactly that.
        val openIdx = raw.indexOf("<genui>")
        val closeIdx = raw.indexOf("</genui>")
        if (openIdx != -1) {
            if (closeIdx != -1 && closeIdx > openIdx) {
                val before = raw.substring(0, openIdx).trim()
                val middle = raw.substring(openIdx + "<genui>".length, closeIdx).trim()
                val after = raw.substring(closeIdx + "</genui>".length).trim()
                val segs = mutableListOf<Segment>()
                if (before.isNotEmpty()) segs.add(Segment.Text(before))
                if (middle.isNotEmpty()) segs.add(Segment.Openui(middle))
                if (after.isNotEmpty()) segs.add(Segment.Text(after))
                return segs
            } else {
                // Streaming: <genui> opened but not closed.
                val before = raw.substring(0, openIdx).trim()
                val middle = raw.substring(openIdx + "<genui>".length)
                val segs = mutableListOf<Segment>()
                if (before.isNotEmpty()) segs.add(Segment.Text(before))
                segs.add(Segment.Openui(middle))
                return segs
            }
        }
        // Case 3: ```openui-lang ... ``` fences
        if (FENCE.containsMatchIn(raw)) {
            val segs = mutableListOf<Segment>()
            var lastEnd = 0
            for (m in FENCE.findAll(raw)) {
                val before = raw.substring(lastEnd, m.range.first).trim()
                if (before.isNotEmpty()) segs.add(Segment.Text(before))
                segs.add(Segment.Openui(m.groupValues[1].trim()))
                lastEnd = m.range.last + 1
            }
            val after = raw.substring(lastEnd).trim()
            if (after.isNotEmpty()) segs.add(Segment.Text(after))
            return segs
        }
        // Streaming fence (unclosed at end) — treat the tail as an openui segment.
        val streamMatch = STREAMING_FENCE.find(raw)
        if (streamMatch != null) {
            val segs = mutableListOf<Segment>()
            val before = raw.substring(0, streamMatch.range.first).trim()
            if (before.isNotEmpty()) segs.add(Segment.Text(before))
            segs.add(Segment.Openui(streamMatch.groupValues[1]))
            return segs
        }
        // Final fallback: if the source contains at least one `ident = ` line,
        // treat it as an OpenUI Lang program. This catches multi-line programs
        // where arrays/objects span multiple lines (the canonical case from
        // an LLM emitting a single GenUI block). Pure prose will be rendered
        // as markdown instead, and the renderer's parse will fail safely into
        // the IncompleteBlock fallback.
        val hasStatement = raw.lines().any { STMT_LINE.containsMatchIn(it) }
        return if (hasStatement) {
            listOf(Segment.Openui(raw))
        } else {
            listOf(Segment.Text(raw))
        }
    }

    sealed class Segment {
        data class Text(val content: String) : Segment()
        data class Openui(val content: String) : Segment()
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Concrete EvalContext — wires the parser, library, tool provider, and form scope.
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Concrete [EvalContext] that the renderer constructs per message. Carries:
 *  - the parsed [program] (statements + errors)
 *  - the [library] registry
 *  - reactive [state] map (SnapshotStateMap so writes trigger re-render)
 *  - data map for completed Query results
 *  - the [toolProvider] that backs Query/Mutation calls
 *  - the parsed form scope, if any
 */
class GenUiContext(
    val library: GenUiLibrary,
    val program: GenUiLangParser.Program,
    private val toolProvider: ToolProvider?,
    private val initialState: Map<String, Any?>,
    private val stateMap: SnapshotStateMap<String, Any?>,
    private val dataMap: SnapshotStateMap<String, Any?>,
    private val formName: String?,
    private val formStateMap: SnapshotStateMap<String, Any?>,
    private val onStateUpdate: (Map<String, Any?>) -> Unit,
    private val onAction: (ActionEvent) -> Unit,
    private val coroutineScope: CoroutineScope
) : EvalContext() {

    override val state: Map<String, Any?> = stateMap
    override val data: Map<String, Any?> = dataMap

    override fun setVar(name: String, value: Any?) {
        stateMap[name] = value
        // Re-fire any Query that references this variable in its args.
        program.stmts.filterIsInstance<Stmt.Query>().forEach { q ->
            val refsState = q.args.values.any { referencesState(it, name) }
            if (refsState) {
                // runQuery is suspend; launch it on the renderer's coroutine scope
                // since setVar itself is called from synchronous Composable callbacks.
                coroutineScope.launch { runQuery(q.id) }
            }
        }
        // Notify host of the new state.
        onStateUpdate(stateMap.toMap())
    }

    private fun referencesState(e: Expr, name: String): Boolean = when (e) {
        is Expr.StateRef -> e.name == name
        is Expr.Arr -> e.items.any { referencesState(it, name) }
        is Expr.Obj -> e.fields.values.any { referencesState(it, name) }
        is Expr.Member -> referencesState(e.target, name)
        is Expr.Ternary -> referencesState(e.cond, name) || referencesState(e.a, name) || referencesState(e.b, name)
        is Expr.BinOp -> referencesState(e.l, name) || referencesState(e.r, name)
        is Expr.UnOp -> referencesState(e.v, name)
        is Expr.Builtin -> e.args.any { referencesState(it, name) }
        is Expr.Call -> e.args.any { referencesState(it, name) }
        else -> false
    }

    override suspend fun runQuery(id: String): ToolResult {
        val stmt = program.findQuery(id) ?: return ToolResult.err("query not found: $id")
        if (toolProvider == null) return ToolResult.err("no toolProvider set")
        val args = stmt.args.mapValues { (_, e) -> evalExpr(e, this, emptyMap()) }
        return try {
            val result = toolProvider.call(stmt.tool, args)
            if (result.status == "success") {
                val current = dataMap[id] as? Map<String, Any?> ?: emptyMap()
                val merged = LinkedHashMap<String, Any?>(current)
                if (result.value is Map<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    merged.putAll(result.value as Map<String, Any?>)
                } else {
                    merged["_value"] = result.value
                }
                dataMap[id] = merged
            }
            result
        } catch (t: Throwable) {
            ToolResult.err(t.message ?: t.javaClass.simpleName)
        }
    }

    override suspend fun runMutation(id: String): ToolResult {
        val stmt = program.findMutation(id) ?: return ToolResult.err("mutation not found: $id")
        if (toolProvider == null) return ToolResult.err("no toolProvider set")
        val args = stmt.args.mapValues { (_, e) -> evalExpr(e, this, emptyMap()) }
        return try {
            toolProvider.call(stmt.tool, args)
        } catch (t: Throwable) {
            ToolResult.err(t.message ?: t.javaClass.simpleName)
        }
    }

    override suspend fun runAction(steps: List<ActionStep>): List<ActionEvent> {
        val events = mutableListOf<ActionEvent>()
        for (step in steps) {
            when (step) {
                is ActionStep.SetVar -> {
                    setVar(step.varName, evalExpr(step.value, this, emptyMap()))
                }
                is ActionStep.ResetVars -> {
                    for (name in step.varNames) {
                        val decl = program.findState(name)
                        val def = decl?.default
                        if (def != null) {
                            stateMap[name] = evalLiteral(def)
                        } else {
                            initialState[name]?.let { stateMap[name] = it }
                        }
                    }
                    onStateUpdate(stateMap.toMap())
                }
                is ActionStep.RunRef -> {
                    val r = if (program.findQuery(step.target) != null) runQuery(step.target)
                            else runMutation(step.target)
                    if (r.status == "error") {
                        events.add(ActionEvent(
                            type = BuiltinActionType.TOOL_RUN,
                            params = mapOf("target" to step.target, "status" to "error", "error" to r.error),
                            humanFriendlyMessage = "Error: ${r.error}"
                        ))
                    } else {
                        events.add(ActionEvent(
                            type = BuiltinActionType.TOOL_RUN,
                            params = mapOf("target" to step.target, "status" to "success", "value" to r.value),
                            humanFriendlyMessage = "OK"
                        ))
                    }
                }
                is ActionStep.ToAssistant -> {
                    val msg = evalExpr(step.message, this, emptyMap())?.toString() ?: ""
                    events.add(ActionEvent(
                        type = BuiltinActionType.CONTINUE_CONVERSATION,
                        params = mapOf("message" to msg),
                        humanFriendlyMessage = msg,
                        formState = formStateMap.toMap(),
                        formName = formName
                    ))
                }
                is ActionStep.OpenUrl -> {
                    val url = evalExpr(step.url, this, emptyMap())?.toString() ?: ""
                    events.add(ActionEvent(
                        type = BuiltinActionType.OPEN_URL,
                        params = mapOf("url" to url),
                        humanFriendlyMessage = url
                    ))
                }
                is ActionStep.CopyToClipboard -> {
                    val text = evalExpr(step.text, this, emptyMap())?.toString() ?: ""
                    events.add(ActionEvent(
                        type = BuiltinActionType.COPY_TO_CLIPBOARD,
                        params = mapOf("text" to text),
                        humanFriendlyMessage = "Copied: $text"
                    ))
                }
                is ActionStep.ShowToast -> {
                    val msg = evalExpr(step.message, this, emptyMap())?.toString() ?: ""
                    events.add(ActionEvent(
                        type = BuiltinActionType.SHOW_TOAST,
                        params = mapOf("message" to msg),
                        humanFriendlyMessage = msg
                    ))
                }
                is ActionStep.Navigate -> {
                    val route = evalExpr(step.route, this, emptyMap())?.toString() ?: ""
                    events.add(ActionEvent(
                        type = BuiltinActionType.NAVIGATE,
                        params = mapOf("route" to route),
                        humanFriendlyMessage = "Navigate: $route"
                    ))
                }
                is ActionStep.SetFocus, is ActionStep.ScrollTo -> {
                    // Client-only steps; no event to dispatch.
                }
            }
        }
        return events
    }

    override fun formState(): Map<String, Any?> = formStateMap.toMap()
    override fun currentForm(): String? = formName
}

// ═══════════════════════════════════════════════════════════════════════════
// Tool result + ToolProvider — the bridge between the renderer and a tool
// backend (Android tools, MCP, function map, etc.)
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Result of a tool execution. The renderer's [ToolProvider] returns this
 * from each tool call. Mirrors the React renderer's "throw to surface
 * error" pattern, plus a `status` string for `result.status == "error"`
 * checks (queries-mutations.mdx).
 */
data class ToolResult(
    val status: String = "success",
    val value: Any? = null,
    val error: String? = null
) {
    companion object {
        fun ok(value: Any?) = ToolResult("success", value)
        fun err(message: String) = ToolResult("error", null, message)
    }
}

/**
 * Provider for tool execution. Either:
 *  - A function map: `Map<String, (args: Map<String, Any?>) -> ToolResult>` (or `suspend` lambda)
 *  - An MCP client implementing the `callTool(name, args)` method
 *  - The [AndroidToolBridge] which delegates to AIToolHandler
 *
 * From `queries-mutations.mdx`:
 *   <Renderer toolProvider={{ list_tickets: async (args) => fetch(...).then(r => r.json()) }} />
 *   <Renderer toolProvider={mcpClient} />
 */
fun interface ToolProvider {
    suspend fun call(tool: String, args: Map<String, Any?>): ToolResult
}

/**
 * Convenience builder: turn a map of suspending functions into a [ToolProvider].
 * Used by the renderer overload that accepts `toolMap: Map<String, suspend ...>`.
 */
fun toolProviderFrom(map: Map<String, suspend (Map<String, Any?>) -> Any?>): ToolProvider =
    ToolProvider { tool, args ->
        val fn = map[tool] ?: return@ToolProvider ToolResult.err("tool not found: $tool")
        try {
            ToolResult.ok(fn(args))
        } catch (e: Throwable) {
            ToolResult.err(e.message ?: e.javaClass.simpleName)
        }
    }
