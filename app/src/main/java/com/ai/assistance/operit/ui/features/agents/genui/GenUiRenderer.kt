package com.ai.assistance.operit.ui.features.agents.genui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.ActionStep
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Expr
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Stmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════════════════════
// Top-level Renderer (the only public entry point)
// ═══════════════════════════════════════════════════════════════════════════

/**
 * Streaming GenUI renderer — v1.0 (OpenUI v0.5+).
 *
 * The renderer:
 *  1. Splits the source into text + openui-lang segments via [InlineSegmenter].
 *  2. For each openui segment, parses the DSL on every recomposition
 *     (invalid lines are dropped, surfaced through [onError]).
 *  3. Resolves forward references via the SnapshotStateMap of [data]
 *     (unresolved refs render as Skeleton placeholders).
 *  4. Executes [Query] / [Mutation] calls through the supplied [toolProvider].
 *  5. Auto-refreshes queries with a `refreshSec` arg via coroutine timers.
 *  6. Hydrates `$state` defaults and `initialState` overrides, then
 *     fires [onStateUpdate] on every change.
 *  7. Dispatches [ActionEvent]s (ContinueConversation, OpenUrl, etc.) to the
 *     host via [onAction].
 *
 * @param source Raw assistant content (the inside of `<genui>...</genui>` or
 *   the body of a `\`\`\`openui-lang` fence). May be partial while streaming.
 * @param isStreaming True while tokens are still arriving. Used to suppress
 *   the "Couldn't render" error and instead show a Skeleton.
 * @param modifier Compose modifier for the root render.
 * @param onAction Dispatched for interactive actions.
 * @param onError Reports structured parse/runtime/tool errors.
 * @param onStateUpdate Fires on every reactive state change. The state is
 *   persisted by the host (typically saved into the message context envelope
 *   so it round-trips on reload).
 * @param initialState Hydrates the renderer's reactive state on load
 *   (typically loaded from the message's `<context>` envelope).
 * @param library The component registry. Defaults to the standard
 *   [GenUiLibrary] (Card, Stack, Button, Table, etc.).
 * @param toolProvider Executes Query/Mutation tool calls. When null, queries
 *   show their declared defaults only.
 * @param toolMap Convenience overload: pass a plain function map.
 * @param queryLoader Optional Composable shown while a Query is fetching.
 */
@Composable
fun GenUiRenderer(
    source: String,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
    onAction: (ActionEvent) -> Unit = {},
    onError: (List<GenUiError>) -> Unit = {},
    onStateUpdate: (Map<String, Any?>) -> Unit = {},
    initialState: Map<String, Any?> = emptyMap(),
    library: GenUiLibrary = GenUiLibrary(),
    toolProvider: ToolProvider? = null,
    toolMap: Map<String, suspend (Map<String, Any?>) -> Any?>? = null,
    queryLoader: (@Composable () -> Unit)? = null
) {
    val provider = toolProvider ?: toolMap?.let { toolProviderFrom(it) }
    // Defensive fillMaxWidth: callers pass `Modifier` or `Modifier.fillMaxWidth()`
    // and we want the in-chat GenUI to always span the chat-bubble width so
    // text components never collapse to a one-character-per-line column.
    val rootModifier = if (modifier == Modifier) Modifier.fillMaxWidth() else modifier
    Column(modifier = rootModifier) {
        // Split the source into ordered text + openui segments.
        val segments = remember(source) { InlineSegmenter.segment(source) }
        for (seg in segments) {
            when (seg) {
                is InlineSegmenter.Segment.Text -> {
                    if (seg.content.isNotBlank()) {
                        MarkdownText(seg.content, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
                    }
                }
                is InlineSegmenter.Segment.Openui -> {
                    OpenuiBlock(
                        source = seg.content,
                        isStreaming = isStreaming,
                        onAction = onAction,
                        onError = onError,
                        onStateUpdate = onStateUpdate,
                        initialState = initialState,
                        library = library,
                        toolProvider = provider,
                        queryLoader = queryLoader
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    // Lightweight markdown render — uses the MarkdownNode composable.
    MarkdownNode(text)
}

@Composable
private fun OpenuiBlock(
    source: String,
    isStreaming: Boolean,
    onAction: (ActionEvent) -> Unit,
    onError: (List<GenUiError>) -> Unit,
    onStateUpdate: (Map<String, Any?>) -> Unit,
    initialState: Map<String, Any?>,
    library: GenUiLibrary,
    toolProvider: ToolProvider?,
    queryLoader: (@Composable () -> Unit)?
) {
    val program = remember(source) { GenUiLangParser.parse(source) }
    val stateMap: SnapshotStateMap<String, Any?> = remember(program) { mutableStateMapOf() }
    val dataMap: SnapshotStateMap<String, Any?> = remember(program) { mutableStateMapOf() }
    val formStateMap: SnapshotStateMap<String, Any?> = remember(program) { mutableStateMapOf() }

    // Seed `$state` defaults + initialState overrides.
    remember(program) {
        stateMap.clear()
        program.stmts.filterIsInstance<Stmt.State>().forEach { st ->
            stateMap[st.id] = evalLiteral(st.default)
        }
        // Apply initialState overrides.
        initialState.forEach { (k, v) -> stateMap[k] = v }
    }

    // Seed `Query` defaults so the UI renders while a fetch is in flight.
    remember(program) {
        for (s in program.stmts) {
            if (s is Stmt.Query) {
                val defaults = s.defaults.mapValues { (_, e) -> evalLiteral(e) }
                dataMap[s.id] = defaults
            }
        }
    }

    // Surface parse errors to the host.
    val parseErrors = program.errors.map { msg ->
        GenUiError(ErrorSource.PARSER, ErrorCode.PARSE_EXCEPTION, msg)
    }

    // Run the linter — this is the contract that makes the LLM self-correct.
    // Catches: unknown component names with typo suggestions, inline Query/Mutation,
    // @Run/@Set/@Reset on non-$state identifiers, missing required args,
    // excess args, etc. Optionally returns a hallucination primer the host
    // can send back to the LLM as a one-shot correction hint.
    val lintReport = remember(program, library) { OpenUiLinter.lintProgram(program, library) }
    val lintErrors = lintReport.findings.map { f -> f.toGenUiError() }
    if (lintErrors.isNotEmpty()) onError(lintErrors)
    if (lintReport.hallucinationPrimer != null) {
        // The primer is a meta-hint about the kind of mistakes the LLM is
        // making. Surface it as a special RENDERER-source error so the host
        // can decide whether to inject it into the next prompt to the LLM.
        onError(listOf(GenUiError(
            source = ErrorSource.RENDERER,
            code = ErrorCode.PARSE_EXCEPTION, // re-use; this is metadata
            message = "[HALLUCINATION_PRIMER] ${lintReport.hallucinationPrimer}",
            hint = "Send this primer back to the LLM as a one-shot correction"
        )))
    }

    if (parseErrors.isNotEmpty()) onError(parseErrors)

    val root = program.root()
    if (root == null) {
        IncompleteBlock(source, parseErrors, isStreaming, onError)
        return
    }

    // Build a context. Form scope = the first Form(...) we find in root args.
    val formName = findFormName(program)
    val renderScope = rememberCoroutineScope()
    val ctx = GenUiContext(
        library = library,
        program = program,
        toolProvider = toolProvider,
        initialState = initialState,
        stateMap = stateMap,
        dataMap = dataMap,
        formName = formName,
        formStateMap = formStateMap,
        onStateUpdate = onStateUpdate,
        onAction = onAction,
        coroutineScope = renderScope
    )

    // Run any auto-fetching Queries and any Mutations explicitly triggered
    // by the renderer mount (none for the chat surface, but Apps DO want
    // auto-fetch).
    LaunchedEffect(program) {
        for (s in program.stmts) {
            if (s is Stmt.Query) {
                ctx.runQuery(s.id)
            }
        }
    }

    // Set up auto-refresh timers for queries with refreshSec set.
    val scope = rememberCoroutineScope()
    LaunchedEffect(program) {
        for (s in program.stmts) {
            if (s is Stmt.Query && s.refreshSec != null && s.refreshSec > 0) {
                scope.launch {
                    while (true) {
                        delay(s.refreshSec * 1000L)
                        ctx.runQuery(s.id)
                    }
                }
            }
        }
    }

    // Resolve component args.
    val argCache = mutableMapOf<Stmt.Component, List<Any?>>()
    val collectedErrors = mutableListOf<GenUiError>().also { it.addAll(parseErrors) }
    repeat(3) {
        var progress = false
        for (s in program.stmts) {
            if (s is Stmt.Component && s !in argCache) {
                argCache[s] = s.args.map { safeEval(it, ctx, argCache, collectedErrors) }
                progress = true
            }
        }
        if (!progress) return@repeat
    }

    val args = argCache[root] ?: emptyList()
    val def = library.components[root.name]
    if (def == null) {
        Text(
            text = "Unknown root component: ${root.name}",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth()
        )
        onError(listOf(GenUiError(
            source = ErrorSource.RENDERER,
            code = ErrorCode.UNKNOWN_COMPONENT,
            message = "Root component '${root.name}' is not in the library",
            hint = "Use root = Card([...]) or another component defined in GenUiLibrary"
        )))
        return
    }

    def.render(args, ctx) { evt -> onAction(evt) }
    if (collectedErrors.isNotEmpty()) onError(collectedErrors.toList())
    if (queryLoader != null) queryLoader()
}

private fun findFormName(program: GenUiLangParser.Program): String? {
    // Walks the root's children to find a Form(...) node. Cheap & good enough.
    fun visit(e: Expr): String? {
        if (e is Expr.Call && e.name == "Form" && e.args.isNotEmpty()) {
            val first = e.args[0]
            if (first is Expr.Str) return first.v
        }
        if (e is Expr.Arr) for (x in e.items) visit(x)?.let { return it }
        if (e is Expr.Obj) for ((_, v) in e.fields) visit(v)?.let { return it }
        return null
    }
    val root = program.root() ?: return null
    return visit(Expr.Arr(root.args))
}

// ═══════════════════════════════════════════════════════════════════════════
// Incomplete-block fallback (no root yet)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun IncompleteBlock(
    rawSource: String,
    parseErrors: List<GenUiError>,
    isStreaming: Boolean,
    onError: (List<GenUiError>) -> Unit
) {
    if (parseErrors.isNotEmpty()) onError(parseErrors)
    val trimmed = rawSource.trim()
    val isLikelyCutOff = !isStreaming && trimmed.isNotEmpty()

    Column(modifier = Modifier.fillMaxWidth()) {
        if (isStreaming && trimmed.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("▍", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(6.dp))
                Text(
                    "Rendering GenUI…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (isLikelyCutOff) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⚠", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Couldn't render GenUI block",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (parseErrors.isNotEmpty())
                            "Parse error: ${parseErrors.first().message}. The LLM's response may be incomplete or malformed."
                        else
                            "The LLM's response was cut off before the </genui> tag closed. Ask it to finish the response.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Raw source:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = trimmed,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Expression evaluator (shared with the context).
// ═══════════════════════════════════════════════════════════════════════════

internal fun evalLiteral(e: Expr): Any? = when (e) {
    is Expr.Str -> e.v
    is Expr.Num -> e.v
    is Expr.BoolVal -> e.v
    Expr.NullVal -> null
    else -> null
}

internal fun safeEval(
    e: Expr,
    ctx: GenUiContext,
    argCache: Map<Stmt.Component, List<Any?>>,
    errors: MutableList<GenUiError>
): Any? = try {
    evalExpr(e, ctx, argCache)
} catch (t: Throwable) {
    errors.add(GenUiError(
        source = ErrorSource.RUNTIME,
        code = ErrorCode.RUNTIME_ERROR,
        message = t.message ?: t.javaClass.simpleName
    ))
    null
}

internal fun evalExpr(
    e: Expr,
    ctx: GenUiContext,
    argCache: Map<Stmt.Component, List<Any?>>
): Any? = when (e) {
    is Expr.Str -> e.v
    is Expr.Num -> e.v
    is Expr.BoolVal -> e.v
    Expr.NullVal -> null
    is Expr.Arr -> e.items.map { evalExpr(it, ctx, argCache) }
    is Expr.Obj -> {
        val m = LinkedHashMap<String, Any?>()
        e.fields.forEach { (k, v) -> m[k] = evalExpr(v, ctx, argCache) }
        m
    }
    is Expr.Ref -> {
        val s = ctx.program.findComponent(e.name)
        when {
            s != null && s in argCache -> mapOf("name" to s.name, "args" to (argCache[s] ?: emptyList<Any?>()))
            ctx.data.containsKey(e.name) -> ctx.data[e.name]
            else -> null
        }
    }
    is Expr.Call -> {
        val evaluatedArgs = e.args.map { evalExpr(it, ctx, argCache) }
        mapOf("name" to e.name, "args" to evaluatedArgs)
    }
    is Expr.StateRef -> ctx.state[e.name]
    is Expr.Member -> memberAccess(evalExpr(e.target, ctx, argCache), e.name)
    is Expr.Ternary -> {
        val c = evalExpr(e.cond, ctx, argCache) as? Boolean ?: false
        if (c) evalExpr(e.a, ctx, argCache) else evalExpr(e.b, ctx, argCache)
    }
    is Expr.BinOp -> applyBinOp(
        e.op,
        evalExpr(e.l, ctx, argCache),
        evalExpr(e.r, ctx, argCache)
    )
    is Expr.UnOp -> {
        val v = evalExpr(e.v, ctx, argCache)
        when (e.op) {
            "!" -> !(v as? Boolean ?: false)
            "-" -> -(v as? Number ?: 0.0).toDouble()
            else -> v
        }
    }
    is Expr.Builtin -> Builtins.apply(e.name, e.args.map { evalExpr(it, ctx, argCache) })
    is Expr.Action -> emptyList<ActionStep>()
    is Expr.ParseError -> null
}

internal fun memberAccess(target: Any?, name: String): Any? {
    if (target == null) return null
    if (target is List<*>) {
        return target.mapNotNull { item ->
            when (item) {
                is Map<*, *> -> item[name]
                else -> null
            }
        }
    }
    if (target is Map<*, *>) return target[name]
    return null
}

internal fun applyBinOp(op: String, l: Any?, r: Any?): Any? = when (op) {
    "+" -> when {
        l is String || r is String -> "$l$r"
        l is Number && r is Number -> l.toDouble() + r.toDouble()
        else -> null
    }
    "-" -> if (l is Number && r is Number) l.toDouble() - r.toDouble() else null
    "*" -> if (l is Number && r is Number) l.toDouble() * r.toDouble() else null
    "/" -> if (l is Number && r is Number && r.toDouble() != 0.0) l.toDouble() / r.toDouble() else null
    "%" -> if (l is Number && r is Number) l.toDouble() % r.toDouble() else null
    "==" -> l == r
    "!=" -> l != r
    "<" -> compareNum(l, r) { a, b -> a < b }
    ">" -> compareNum(l, r) { a, b -> a > b }
    "<=" -> compareNum(l, r) { a, b -> a <= b }
    ">=" -> compareNum(l, r) { a, b -> a >= b }
    "&&" -> (l as? Boolean ?: false) && (r as? Boolean ?: false)
    "||" -> (l as? Boolean ?: false) || (r as? Boolean ?: false)
    else -> null
}

private fun compareNum(l: Any?, r: Any?, cmp: (Double, Double) -> Boolean): Boolean {
    val a = (l as? Number)?.toDouble() ?: return false
    val b = (r as? Number)?.toDouble() ?: return false
    return cmp(a, b)
}
