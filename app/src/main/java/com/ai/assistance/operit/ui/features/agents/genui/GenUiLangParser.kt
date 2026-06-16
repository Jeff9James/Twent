package com.ai.assistance.operit.ui.features.agents.genui

/**
 * GenUI Lang v0.5+ — Parser for the OpenUI-derived DSL used by the AI agent.
 *
 * Language spec mirrors `openui-docs/openui-lang/specification-v05.mdx` +
 * `incremental-editing.mdx`:
 *
 *   Statements (one per line, identified by their LHS identifier):
 *     identifier = Expression                (component instance)
 *     $identifier = defaultValue             (state declaration, two-way bindable)
 *     identifier = Query("tool", args, defaults, refreshSec?)
 *     identifier = Mutation("tool", args)
 *
 *   Expressions:
 *     "text" | 123 | -5 | true | false | null
 *     [a, b, c]                              (array)
 *     {key: value, ...}                      (object)
 *     identifier | $identifier               (reference to prior statement)
 *     a.b.c                                  (member access / array pluck)
 *     cond ? a : b                           (ternary)
 *     a + b | a - b | a == b | ...            (binary)
 *     !a | -a | +a                           (unary)
 *     @Name(args)                            (builtin: Count, Filter, Each, ...)
 *     Action([@Set(...), @Run(ref), @ToAssistant("msg"), @OpenUrl("url"), ...])
 *     ComponentCall(arg1, arg2, ...)          (inline component invocation)
 *
 *   Robustness: invalid lines are dropped silently (not thrown). The streaming
 *   renderer re-parses the full source on every new chunk. Hoisting/forward
 *   references are allowed — the renderer shows a Skeleton for unresolved refs
 *   until their definition streams in (see `RenderAny` in GenUiRenderer).
 *
 *   Edit mode (`incremental-editing.mdx`): a *patch* source re-defining `root`
 *   and adding a new component does NOT delete the untouched statements. The
 *   renderer uses [Program.stmts] directly — redefinition is "last-write-wins",
 *   which is exactly the merge-by-name semantics the spec mandates.
 */
object GenUiLangParser {

    // ─── Statement / expression AST ────────────────────────────────────────

    sealed class Stmt {
        data class Component(val id: String, val name: String, val args: List<Expr>) : Stmt()
        data class State(val id: String, val default: Expr) : Stmt()
        data class Query(
            val id: String,
            val tool: String,
            val args: Map<String, Expr>,
            val defaults: Map<String, Expr>,
            val refreshSec: Int?
        ) : Stmt()
        data class Mutation(val id: String, val tool: String, val args: Map<String, Expr>) : Stmt()
    }

    sealed class Expr {
        data class Str(val v: String) : Expr()
        data class Num(val v: Double) : Expr()
        data class BoolVal(val v: Boolean) : Expr()
        data object NullVal : Expr()
        data class Arr(val items: List<Expr>) : Expr()
        data class Obj(val fields: LinkedHashMap<String, Expr>) : Expr()
        data class Ref(val name: String) : Expr()
        data class Call(val name: String, val args: List<Expr>) : Expr()
        data class StateRef(val name: String) : Expr()
        data class Member(val target: Expr, val name: String) : Expr()
        data class Ternary(val cond: Expr, val a: Expr, val b: Expr) : Expr()
        data class BinOp(val op: String, val l: Expr, val r: Expr) : Expr()
        data class UnOp(val op: String, val v: Expr) : Expr()
        data class Builtin(val name: String, val args: List<Expr>) : Expr()
        data class Action(val steps: List<ActionStep>) : Expr()
        /** Marker for parse-time failures — evaluator returns `null` for it. */
        data class ParseError(val raw: String) : Expr()
    }

    /**
     * One step inside `Action([...])`.
     * Mirrors the action-step language from the OpenUI docs:
     *   @Set($var, value)        — change a reactive variable
     *   @Reset($v1, $v2)         — restore variables to declared defaults
     *   @Run(ref)                — execute a Mutation or re-fetch a Query
     *   @ToAssistant("msg")      — send a message to the LLM
     *   @OpenUrl("url")          — open URL in a new tab/window
     *   @CopyToClipboard("text") — copy text to the system clipboard
     *   @ShowToast("msg")        — show a brief system toast
     *   @Navigate("route")       — navigate to an in-app route (host-defined)
     *   @SetFocus("field")       — focus a form field by name
     *   @ScrollTo("id")          — scroll a render-node into view
     */
    sealed class ActionStep {
        data class SetVar(val varName: String, val value: Expr) : ActionStep()
        data class ResetVars(val varNames: List<String>) : ActionStep()
        data class RunRef(val target: String) : ActionStep()
        data class ToAssistant(val message: Expr) : ActionStep()
        data class OpenUrl(val url: Expr) : ActionStep()
        data class CopyToClipboard(val text: Expr) : ActionStep()
        data class ShowToast(val message: Expr) : ActionStep()
        data class Navigate(val route: Expr) : ActionStep()
        data class SetFocus(val field: String) : ActionStep()
        data class ScrollTo(val target: String) : ActionStep()
    }

    /**
     * Parsed program. `errors` contains messages for dropped lines so the
     * renderer can surface them via the `onError` callback.
     */
    data class Program(
        val stmts: List<Stmt>,
        val errors: List<String>
    ) {
        fun root(): Stmt.Component? =
            stmts.firstOrNull { it is Stmt.Component && it.id == "root" } as? Stmt.Component

        fun findComponent(id: String): Stmt.Component? =
            stmts.firstOrNull { it is Stmt.Component && it.id == id } as? Stmt.Component

        fun findState(id: String): Stmt.State? =
            stmts.firstOrNull { it is Stmt.State && it.id == id } as? Stmt.State

        fun findQuery(id: String): Stmt.Query? =
            stmts.firstOrNull { it is Stmt.Query && it.id == id } as? Stmt.Query

        fun findMutation(id: String): Stmt.Mutation? =
            stmts.firstOrNull { it is Stmt.Mutation && it.id == id } as? Stmt.Mutation

        /** Statements reachable from `root` via the resolution graph. */
        fun reachableIds(): Set<String> {
            val out = HashSet<String>()
            val root = root() ?: return out
            collectRefs(root.args, out)
            return out
        }
    }

    private fun collectRefs(args: List<Expr>, out: MutableSet<String>) {
        for (a in args) collectRefs(a, out)
    }

    private fun collectRefs(e: Expr, out: MutableSet<String>) {
        when (e) {
            is Expr.Ref -> out.add(e.name)
            is Expr.Call -> collectRefs(e.args, out)
            is Expr.Arr -> collectRefs(e.items, out)
            is Expr.Obj -> e.fields.values.forEach { collectRefs(it, out) }
            is Expr.Member -> collectRefs(e.target, out)
            is Expr.Ternary -> { collectRefs(e.cond, out); collectRefs(e.a, out); collectRefs(e.b, out) }
            is Expr.BinOp -> { collectRefs(e.l, out); collectRefs(e.r, out) }
            is Expr.UnOp -> collectRefs(e.v, out)
            is Expr.Builtin -> collectRefs(e.args, out)
            is Expr.Action -> e.steps.forEach { step ->
                when (step) {
                    is ActionStep.SetVar -> collectRefs(listOf(step.value), out)
                    is ActionStep.ToAssistant -> collectRefs(listOf(step.message), out)
                    is ActionStep.OpenUrl -> collectRefs(listOf(step.url), out)
                    is ActionStep.CopyToClipboard -> collectRefs(listOf(step.text), out)
                    is ActionStep.ShowToast -> collectRefs(listOf(step.message), out)
                    is ActionStep.Navigate -> collectRefs(listOf(step.route), out)
                    else -> Unit
                }
            }
            else -> Unit
        }
    }

    // ─── Top-level entry point ────────────────────────────────────────────

    /**
     * Parse a complete (or partial) GenUI Lang source.
     * Invalid lines are dropped; the resulting [Program] still contains the
     * valid statements and a list of error messages.
     *
     * Statement bodies (which may contain brackets `[`, `(`, `{`) can span
     * multiple lines. Bracket matching — not line count — defines statement
     * boundaries.
     */
    fun parse(source: String): Program {
        val stmts = mutableListOf<Stmt>()
        val errors = mutableListOf<String>()
        val p = Parser(source)
        var stmtIndex = 0
        while (true) {
            p.skipWsAndNewlines()
            if (p.pos >= source.length) break
            // Skip comment lines (`#` or `//`).
            if (source[p.pos] == '#' ||
                (p.pos + 1 < source.length && source[p.pos] == '/' && source[p.pos + 1] == '/')
            ) {
                while (p.pos < source.length && source[p.pos] != '\n') p.pos++
                continue
            }
            try {
                val stmt = p.parseStatement() ?: break
                stmts.add(stmt)
            } catch (e: Throwable) {
                errors.add("statement ${stmtIndex + 1}: ${e.message ?: e.javaClass.simpleName}")
                // Skip to next newline to avoid cascading errors.
                while (p.pos < source.length && source[p.pos] != '\n') p.pos++
            }
            stmtIndex++
        }
        return Program(stmts, errors)
    }

    // ─── Internal recursive-descent parser ────────────────────────────────

    private class Parser(val src: String) {
        var pos = 0

        fun parseStatement(): Stmt? {
            skipWs()
            if (pos >= src.length) return null
            if (src[pos] == '$') {
                pos++
                val name = readIdent() ?: return null
                skipWs()
                expect('=')
                val default = parseExpr()
                return Stmt.State(name, default)
            }
            val name = readIdent() ?: return null
            skipWs()
            expect('=')
            skipWs()
            return when {
                src.regionMatches(pos, "Query(", 0, 6, ignoreCase = false) -> parseQueryTail(name)
                src.regionMatches(pos, "Mutation(", 0, 9, ignoreCase = false) -> parseMutationTail(name)
                else -> parseComponentTail(name)
            }
        }

        private fun parseComponentTail(id: String): Stmt.Component {
            val (name, args) = parseCall()
            return Stmt.Component(id, name, args)
        }

        private fun parseQueryTail(id: String): Stmt.Query {
            expectKeyword("Query")
            expect('(')
            val tool = parseStringLiteral()
            skipWsAndNewlines(); expect(','); skipWsAndNewlines()
            val args = parseObjectLiteral()
            skipWsAndNewlines(); expect(','); skipWsAndNewlines()
            val defaults = parseObjectLiteral()
            var refresh: Int? = null
            skipWsAndNewlines()
            if (peek() == ',') {
                pos++
                skipWsAndNewlines()
                val r = parseExpr()
                if (r is Expr.Num) refresh = r.v.toInt()
            }
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return Stmt.Query(id, tool, args, defaults, refresh)
        }

        private fun parseMutationTail(id: String): Stmt.Mutation {
            expectKeyword("Mutation")
            expect('(')
            val tool = parseStringLiteral()
            skipWsAndNewlines(); expect(','); skipWsAndNewlines()
            val args = parseObjectLiteral()
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return Stmt.Mutation(id, tool, args)
        }

        /**
         * Parse `Name(arg1, arg2, ...)` — returns (componentName, argExprs).
         * Supports nested brackets, parens, strings, and object/array literals.
         */
        private fun parseCall(): Pair<String, List<Expr>> {
            val name = readIdent() ?: error("expected component name")
            skipWsAndNewlines()
            expect('(')
            val args = mutableListOf<Expr>()
            skipWsAndNewlines()
            if (peek() == ')') { pos++; return name to args }
            while (pos < src.length) {
                args.add(parseExpr())
                skipWsAndNewlines()
                if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                break
            }
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return name to args
        }

        fun parseExpr(): Expr {
            skipWsAndNewlines()
            return parseTernary()
        }

        private fun parseTernary(): Expr {
            val cond = parseBinary()
            skipWsAndNewlines()
            if (peek() == '?') {
                pos++
                val a = parseExpr()
                skipWsAndNewlines()
                if (peek() == ':') { pos++; skipWsAndNewlines() } else error("expected ':' in ternary")
                val b = parseExpr()
                return Expr.Ternary(cond, a, b)
            }
            return cond
        }

        private fun parseBinary(minPrec: Int = 0): Expr {
            var left = parseUnary()
            while (true) {
                skipWsAndNewlines()
                val op = peekBinaryOp() ?: break
                val prec = precedence(op)
                if (prec < minPrec) break
                pos += op.length
                val right = parseBinary(prec + 1)
                left = Expr.BinOp(op, left, right)
            }
            return left
        }

        private fun peekBinaryOp(): String? {
            if (pos >= src.length) return null
            if (pos + 1 < src.length) {
                val two = src.substring(pos, pos + 2)
                if (two in TWO_CHAR_OPS) return two
            }
            val one = src[pos].toString()
            if (one in ONE_CHAR_OPS) return one
            return null
        }

        private fun parseUnary(): Expr {
            skipWsAndNewlines()
            val c = peek() ?: return Expr.NullVal
            return when {
                c == '!' -> { pos++; Expr.UnOp("!", parseUnary()) }
                c == '-' -> { pos++; Expr.UnOp("-", parseUnary()) }
                c == '+' -> { pos++; parseUnary() }
                else -> parsePostfix()
            }
        }

        private fun parsePostfix(): Expr {
            var e = parsePrimary()
            skipWsAndNewlines()
            while (peek() == '.') {
                pos++
                val name = readIdent() ?: error("expected member name after '.'")
                e = Expr.Member(e, name)
                skipWsAndNewlines()
            }
            return e
        }

        private fun parsePrimary(): Expr {
            skipWsAndNewlines()
            val c = peek() ?: return Expr.NullVal
            return when {
                c == '"' -> Expr.Str(parseStringLiteral())
                c == '[' -> parseArrayLiteral()
                c == '{' -> Expr.Obj(parseObjectLiteral())
                c == '@' -> {
                    pos++
                    val name = readIdent() ?: error("expected builtin name after '@'")
                    skipWsAndNewlines(); expect('(')
                    val args = mutableListOf<Expr>()
                    skipWsAndNewlines()
                    if (peek() != ')') {
                        while (pos < src.length) {
                            args.add(parseExpr())
                            skipWsAndNewlines()
                            if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                            break
                        }
                    }
                    if (peek() == ')') pos++
                    Expr.Builtin(name, args)
                }
                c == '$' -> {
                    pos++
                    val name = readIdent() ?: error("expected state name after '\$'")
                    Expr.StateRef(name)
                }
                c.isDigit() || (c == '-' && pos + 1 < src.length && src[pos + 1].isDigit()) -> parseNumber()
                c.isLetter() || c == '_' -> {
                    val name = readIdent() ?: return Expr.NullVal
                    when (name) {
                        "true" -> Expr.BoolVal(true)
                        "false" -> Expr.BoolVal(false)
                        "null" -> Expr.NullVal
                        "Action" -> {
                            // Action([@Set(...), @Run(ref), @ToAssistant(msg), @OpenUrl(url)])
                            // Special-cased because the items are action steps, not expressions.
                            skipWsAndNewlines(); expect('('); skipWsAndNewlines()
                            if (peek() == '[') parseActionBody() else { pos++; Expr.Action(emptyList()) }
                        }
                        else -> {
                            // Inline component call: Text("hi"), Button("apply", "act")
                            // when followed by '('. Otherwise just a reference.
                            skipWsAndNewlines()
                            if (peek() == '(') parseCallTail(name) else Expr.Ref(name)
                        }
                    }
                }
                else -> { pos++; Expr.NullVal }
            }
        }

        /**
         * Parse the body of `Action([step, step, ...])`. Expects the parser
         * to be positioned just after `Action(` (and after skipping whitespace).
         * Reads the leading `[`, then action steps until `]`, then `)`.
         */
        private fun parseActionBody(): Expr.Action {
            val steps = mutableListOf<ActionStep>()
            expect('[')
            skipWsAndNewlines()
            if (peek() == ']') { pos++; skipWsAndNewlines(); if (peek() == ')') pos++; return Expr.Action(steps) }
            while (pos < src.length) {
                steps.add(parseActionStep())
                skipWsAndNewlines()
                if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                break
            }
            skipWsAndNewlines()
            if (peek() == ']') pos++
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return Expr.Action(steps)
        }

        private fun parseActionStep(): ActionStep {
            skipWsAndNewlines()
            // Each step starts with `@Name(`
            if (peek() != '@') error("expected '@' for action step, got '${peek()}'")
            pos++
            val name = readIdent() ?: error("expected action step name after '@'")
            skipWsAndNewlines(); expect('('); skipWsAndNewlines()
            val step = when (name) {
                "Set" -> {
                    // @Set($var, value)  — first arg is a $state ref
                    if (peek() != '$') error("@Set requires a \$state as first arg")
                    pos++
                    val varName = readIdent() ?: error("expected state name after '\$'")
                    skipWsAndNewlines(); expect(','); skipWsAndNewlines()
                    val value = parseExpr()
                    ActionStep.SetVar(varName, value)
                }
                "Reset" -> {
                    // @Reset($v1, $v2, ...) — list of state refs
                    val names = mutableListOf<String>()
                    while (pos < src.length) {
                        if (peek() != '$') error("@Reset args must be \$state refs")
                        pos++
                        val n = readIdent() ?: error("expected state name after '\$'")
                        names.add(n)
                        skipWsAndNewlines()
                        if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                        break
                    }
                    ActionStep.ResetVars(names)
                }
                "Run" -> {
                    // @Run(ref) — identifier of a Query or Mutation
                    val target = readIdent() ?: error("@Run requires an identifier argument")
                    ActionStep.RunRef(target)
                }
                "ToAssistant" -> {
                    // @ToAssistant("msg" | expr)
                    val message = parseExpr()
                    ActionStep.ToAssistant(message)
                }
                "OpenUrl" -> ActionStep.OpenUrl(parseExpr())
                "CopyToClipboard" -> ActionStep.CopyToClipboard(parseExpr())
                "ShowToast" -> ActionStep.ShowToast(parseExpr())
                "Navigate" -> ActionStep.Navigate(parseExpr())
                "SetFocus" -> {
                    if (peek() == '"') {
                        val f = parseStringLiteral()
                        ActionStep.SetFocus(f)
                    } else {
                        val f = readIdent() ?: error("@SetFocus requires a field name")
                        ActionStep.SetFocus(f)
                    }
                }
                "ScrollTo" -> {
                    if (peek() == '"') {
                        val t = parseStringLiteral()
                        ActionStep.ScrollTo(t)
                    } else {
                        val t = readIdent() ?: error("@ScrollTo requires a target id")
                        ActionStep.ScrollTo(t)
                    }
                }
                else -> error("unknown action step: @$name")
            }
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return step
        }

        private fun parseCallTail(name: String): Expr.Call {
            expect('(')
            val args = mutableListOf<Expr>()
            skipWsAndNewlines()
            if (peek() == ')') { pos++; return Expr.Call(name, args) }
            while (pos < src.length) {
                args.add(parseExpr())
                skipWsAndNewlines()
                if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                break
            }
            skipWsAndNewlines()
            if (peek() == ')') pos++
            return Expr.Call(name, args)
        }

        private fun parseStringLiteral(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length && src[pos] != '"') {
                val c = src[pos]
                if (c == '\\' && pos + 1 < src.length) {
                    pos++
                    when (val n = src[pos]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> sb.append(n)
                    }
                } else {
                    sb.append(c)
                }
                pos++
            }
            if (peek() == '"') pos++
            return sb.toString()
        }

        private fun parseNumber(): Expr.Num {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            val raw = src.substring(start, pos)
            val v = raw.toDoubleOrNull() ?: 0.0
            return Expr.Num(v)
        }

        private fun parseArrayLiteral(): Expr.Arr {
            expect('[')
            val items = mutableListOf<Expr>()
            skipWsAndNewlines()
            if (peek() == ']') { pos++; return Expr.Arr(items) }
            while (pos < src.length) {
                items.add(parseExpr())
                skipWsAndNewlines()
                if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                break
            }
            skipWsAndNewlines()
            if (peek() == ']') pos++
            return Expr.Arr(items)
        }

        private fun parseObjectLiteral(): LinkedHashMap<String, Expr> {
            val map = LinkedHashMap<String, Expr>()
            expect('{')
            skipWsAndNewlines()
            if (peek() == '}') { pos++; return map }
            while (pos < src.length) {
                skipWsAndNewlines()
                val key = when (peek()) {
                    '"' -> parseStringLiteral()
                    else -> readIdent() ?: break
                }
                skipWsAndNewlines()
                if (peek() == ':') { pos++; skipWsAndNewlines() } else error("expected ':' in object literal")
                val value = parseExpr()
                map[key] = value
                skipWsAndNewlines()
                if (peek() == ',') { pos++; skipWsAndNewlines(); continue }
                break
            }
            skipWsAndNewlines()
            if (peek() == '}') pos++
            return map
        }

        // ─── Lexer helpers ────────────────────────────────────────────────

        fun peek(): Char? = if (pos < src.length) src[pos] else null

        fun skipWs() {
            // Used at the top level (between statements) and between
            // `ident = ...` boundaries. Does NOT skip newlines because
            // newlines are statement separators at the top level.
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\t' || src[pos] == '\r')) pos++
        }

        fun skipWsAndNewlines() {
            // Used INSIDE expressions (between tokens, inside brackets,
            // between array/object items). Newlines ARE valid whitespace
            // here because the LLM commonly emits multi-line array
            // literals, object literals, and function-call argument lists
            // where each item is on its own line.
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\t' ||
                        src[pos] == '\n' || src[pos] == '\r')) pos++
        }

        fun readIdent(): String? {
            val start = pos
            while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) pos++
            if (pos == start) return null
            return src.substring(start, pos)
        }

        fun expect(c: Char) {
            if (peek() != c) error("expected '$c' but got '${peek()}'")
            pos++
        }

        fun expectKeyword(kw: String) {
            skipWs()
            if (!src.regionMatches(pos, kw, 0, kw.length, ignoreCase = false)) {
                error("expected keyword '$kw'")
            }
            pos += kw.length
        }

        companion object {
            private val ONE_CHAR_OPS = setOf("+", "-", "*", "/", "%", "<", ">", "=")
            private val TWO_CHAR_OPS = setOf("==", "!=", "<=", ">=", "&&", "||")
            private fun precedence(op: String): Int = when (op) {
                "||" -> 1
                "&&" -> 2
                "==", "!=" -> 3
                "<", ">", "<=", ">=" -> 4
                "+", "-" -> 5
                "*", "/", "%" -> 6
                else -> 0
            }
        }
    }
}
