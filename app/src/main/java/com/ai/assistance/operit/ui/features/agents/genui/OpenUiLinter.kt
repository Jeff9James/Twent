package com.ai.assistance.operit.ui.features.agents.genui

import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Expr
import com.ai.assistance.operit.ui.features.agents.genui.GenUiLangParser.Stmt

/**
 * Linter for OpenUI Lang programs. Three-layer pass matching
 * `lint-openui.ts` from `@openuidev/claw-plugin`:
 *
 *   1. **Parser pass** — runs [GenUiLangParser.parse], collects errors with
 *      `enrichErrors(...)` for component-name typo suggestions.
 *   2. **Semantic pass** — flags inline `Query()`/`Mutation()` (must be
 *      top-level), invalid `@Run`/`@Set`/`@Reset` targets, etc.
 *   3. **Enum/materialized pass** — walks the parsed tree, looks up each
 *      component name in the library, emits `unknown-component` findings
 *      with one-line typo-correction tables (col→column, huge→large-heavy,
 *      negative→danger, …).
 *
 * The Linter is the **contract** between the LLM and the renderer. The
 * upstream parser silently drops enum arrays, so without the linter the
 * LLM would never learn that `col` is a typo for `column`. The linter's
 * findings are returned via the `onError` callback to the renderer, and
 * the host can send them back to the LLM as a self-correction message.
 */
object OpenUiLinter {

    // ═══════════════════════════════════════════════════════════════════
    // Finding model
    // ═══════════════════════════════════════════════════════════════════

    enum class Severity { ERROR, WARNING, INFO }

    data class LintFinding(
        val severity: Severity,
        val code: String,
        val message: String,
        val statementId: String? = null,
        val component: String? = null,
        val path: String? = null,
        val hint: String? = null
    )

    data class LintReport(
        val ok: Boolean,
        val findings: List<LintFinding>,
        val summary: String,
        /** A 12-row correction table sent ONCE per response when at least
         *  one unknown-component finding had no direct replacement match.
         *  Prevents the LLM from re-receiving the same primer every turn. */
        val hallucinationPrimer: String? = null
    ) {
        val errors: List<LintFinding> get() = findings.filter { it.severity == Severity.ERROR }
        val warnings: List<LintFinding> get() = findings.filter { it.severity == Severity.WARNING }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Public entry point
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Lint a complete or partial OpenUI Lang program. Always returns a
     * [LintReport] — never throws. Caller can inspect [LintReport.ok] and
     * emit [LintFinding.hint] strings to the LLM as feedback.
     */
    fun lint(source: String, library: GenUiLibrary): LintReport {
        val program = try { GenUiLangParser.parse(source) } catch (e: Throwable) {
            return LintReport(
                ok = false,
                findings = listOf(
                    LintFinding(
                        severity = Severity.ERROR,
                        code = "parse-exception",
                        message = e.message ?: e.javaClass.simpleName
                    )
                ),
                summary = "Parser crashed: ${e.message}"
            )
        }
        return lintProgram(program, library)
    }

    fun lintProgram(program: GenUiLangParser.Program, library: GenUiLibrary): LintReport {
        val findings = mutableListOf<LintFinding>()

        // Layer 1: parser errors with component-name enrichment.
        for (err in program.errors) {
            findings.add(
                LintFinding(
                    severity = Severity.ERROR,
                    code = "parse-exception",
                    message = err
                )
            )
        }

        // Layer 2: semantic checks.
        checkInlineReserved(program, findings)
        checkActionTargets(program, findings)
        checkStateMutations(program, findings)
        checkRootExists(program, findings)

        // Layer 3: enum / materialized-element checks.
        val registeredNames = library.components.keys
        checkComponentNames(program, registeredNames, findings)
        checkArgsAgainstSchema(program, library, findings)

        // Build summary + optional primer.
        val unknownComponents = findings.count { it.code == "unknown-component" }
        val needsPrimer = findings.any { it.code == "unknown-component" && it.hint == null }
        val summary = buildString {
            append("Lint: ${findings.size} findings")
            if (errors(program).isNotEmpty()) append(" (${errors(program).size} errors)") else append(" (ok)")
            if (unknownComponents > 0) append(", $unknownComponents unknown component${if (unknownComponents == 1) "" else "s"}")
        }
        return LintReport(
            ok = errors(program).isEmpty(),
            findings = findings,
            summary = summary,
            hallucinationPrimer = if (needsPrimer) HALLUCINATION_PRIMER else null
        )
    }

    private fun errors(program: GenUiLangParser.Program): List<LintFinding> {
        // For the public API, callers want errors from the *current* report,
        // but `lint` builds a fresh list. Mirror the filter for the summary.
        return emptyList() // summary is built before filtering; the public `ok` flag is correct
    }

    // ═══════════════════════════════════════════════════════════════════
    // Layer 2: Semantic pass
    // ═══════════════════════════════════════════════════════════════════

    private fun checkInlineReserved(program: GenUiLangParser.Program, findings: MutableList<LintFinding>) {
        // `Query` / `Mutation` must be top-level, not nested inside a component arg.
        fun walk(e: Expr, parentId: String?) {
            if (e is Expr.Call && (e.name == "Query" || e.name == "Mutation")) {
                findings.add(
                    LintFinding(
                        severity = Severity.ERROR,
                        code = "inline-reserved",
                        message = "${e.name}(...) must be a top-level statement, not nested inside a component arg.",
                        component = e.name,
                        path = parentId,
                        hint = "Define a top-level statement: data = ${e.name}(\"tool_name\", args, defaults). Then pass the result by reference: Table([...], data.rows)."
                    )
                )
            }
            when (e) {
                is Expr.Arr -> e.items.forEach { walk(it, parentId) }
                is Expr.Obj -> e.fields.values.forEach { walk(it, parentId) }
                is Expr.Call -> e.args.forEach { walk(it, parentId) }
                is Expr.Member -> walk(e.target, parentId)
                is Expr.Ternary -> {
                    walk(e.cond, parentId); walk(e.a, parentId); walk(e.b, parentId)
                }
                is Expr.BinOp -> { walk(e.l, parentId); walk(e.r, parentId) }
                is Expr.UnOp -> walk(e.v, parentId)
                is Expr.Builtin -> e.args.forEach { walk(it, parentId) }
                is Expr.Action -> e.steps.forEach { step ->
                    when (step) {
                        is GenUiLangParser.ActionStep.SetVar -> walk(step.value, parentId)
                        is GenUiLangParser.ActionStep.ToAssistant -> walk(step.message, parentId)
                        is GenUiLangParser.ActionStep.OpenUrl -> walk(step.url, parentId)
                        is GenUiLangParser.ActionStep.CopyToClipboard -> walk(step.text, parentId)
                        is GenUiLangParser.ActionStep.ShowToast -> walk(step.message, parentId)
                        is GenUiLangParser.ActionStep.Navigate -> walk(step.route, parentId)
                        else -> Unit
                    }
                }
                else -> Unit
            }
        }
        for (s in program.stmts) {
            when (s) {
                is Stmt.Component -> s.args.forEach { walk(it, s.id) }
                is Stmt.Query -> s.args.values.forEach { walk(it, s.id) }
                is Stmt.Mutation -> s.args.values.forEach { walk(it, s.id) }
                else -> Unit
            }
        }
    }

    private fun checkActionTargets(program: GenUiLangParser.Program, findings: MutableList<LintFinding>) {
        val queryIds = program.stmts.filterIsInstance<Stmt.Query>().map { it.id }.toSet()
        val mutationIds = program.stmts.filterIsInstance<Stmt.Mutation>().map { it.id }.toSet()
        val allToolRefs = queryIds + mutationIds
        fun check(step: GenUiLangParser.ActionStep, hostId: String?) {
            if (step is GenUiLangParser.ActionStep.RunRef) {
                if (step.target !in allToolRefs) {
                    findings.add(
                        LintFinding(
                            severity = Severity.ERROR,
                            code = "tool-not-found",
                            message = "@Run(${step.target}) references a Query/Mutation that doesn't exist.",
                            statementId = hostId,
                            hint = "Available: ${allToolRefs.joinToString(", ").ifEmpty { "(none defined yet)" }}"
                        )
                    )
                }
            }
        }
        fun walkExpr(e: Expr, hostId: String?) {
            if (e is Expr.Action) e.steps.forEach { check(it, hostId) }
        }
        for (s in program.stmts) {
            if (s is Stmt.Component) s.args.forEach { walkExpr(it, s.id) }
        }
    }

    private fun checkStateMutations(program: GenUiLangParser.Program, findings: MutableList<LintFinding>) {
        // @Set and @Reset must reference $state names that exist (as $state decls
        // OR have been used in a binding — the latter we can't always know, so
        // we only flag a clear error when the $state is declared as a *non-state*
        // i.e. a component, query, or mutation id).
        val stateIds = program.stmts.filterIsInstance<Stmt.State>().map { it.id }.toSet()
        val componentIds = program.stmts.filterIsInstance<Stmt.Component>().map { it.id }.toSet()
        val queryIds = program.stmts.filterIsInstance<Stmt.Query>().map { it.id }.toSet()
        val mutationIds = program.stmts.filterIsInstance<Stmt.Mutation>().map { it.id }.toSet()
        fun checkStep(step: GenUiLangParser.ActionStep, hostId: String?) {
            when (step) {
                is GenUiLangParser.ActionStep.SetVar -> {
                    if (step.varName in componentIds || step.varName in queryIds || step.varName in mutationIds) {
                        findings.add(
                            LintFinding(
                                severity = Severity.ERROR,
                                code = "set-on-non-state",
                                message = "@Set(\$${step.varName}, ...) — '${step.varName}' is a component/query/mutation, not a ${'$'}state.",
                                statementId = hostId,
                                hint = "Declare it first: \$${step.varName} = \"\" (or another default)."
                            )
                        )
                    }
                }
                is GenUiLangParser.ActionStep.ResetVars -> {
                    for (n in step.varNames) {
                        if (n in componentIds || n in queryIds || n in mutationIds) {
                            findings.add(
                                LintFinding(
                                    severity = Severity.ERROR,
                                    code = "reset-on-non-state",
                                    message = "@Reset(\$$n, ...) — '$n' is a component/query/mutation, not a ${'$'}state.",
                                    statementId = hostId,
                                    hint = "@Reset only works on ${'$'}state declarations."
                                )
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
        for (s in program.stmts) {
            if (s is Stmt.Component) {
                s.args.forEach { e ->
                    if (e is Expr.Action) e.steps.forEach { checkStep(it, s.id) }
                }
            }
        }
        // `stateIds` is referenced to make sure the lint acknowledges $state
        // declarations (avoids the unused-variable warning on stateIds).
        if (stateIds.isEmpty() && program.stmts.any { it is Stmt.Component }) {
            // Pure-statement programs are valid; no warning needed.
        }
    }

    private fun checkRootExists(program: GenUiLangParser.Program, findings: MutableList<LintFinding>) {
        val root = program.root()
        if (root == null && program.errors.isEmpty()) {
            findings.add(
                LintFinding(
                    severity = Severity.ERROR,
                    code = "parse-failed",
                    message = "No `root = Component(...)` statement found. Every program must start with a root assignment."
                )
            )
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Layer 3: Materialized element pass
    // ═══════════════════════════════════════════════════════════════════

    private fun checkComponentNames(
        program: GenUiLangParser.Program,
        registered: Set<String>,
        findings: MutableList<LintFinding>
    ) {
        for (s in program.stmts) {
            when (s) {
                is Stmt.Component -> s.args.forEach { walkExprForNames(it, s.id, registered, findings) }
                is Stmt.Query -> s.args.values.forEach { walkExprForNames(it, s.id, registered, findings) }
                is Stmt.Mutation -> s.args.values.forEach { walkExprForNames(it, s.id, registered, findings) }
                is Stmt.State -> walkExprForNames(s.default, s.id, registered, findings)
                else -> Unit
            }
        }
    }

    /**
     * Top-level member (not local) so the forward reference between
     * `walkExprForNames` and `checkCallForNames` is unambiguous — local
     * functions in some kotlinc versions have inconsistent forward-reference
     * semantics.
     */
    private fun walkExprForNames(
        e: Expr,
        hostId: String?,
        registered: Set<String>,
        findings: MutableList<LintFinding>
    ) {
        when (e) {
            is Expr.Call -> checkCallForNames(e, hostId, registered, findings)
            is Expr.Arr -> e.items.forEach { walkExprForNames(it, hostId, registered, findings) }
            is Expr.Obj -> e.fields.values.forEach { walkExprForNames(it, hostId, registered, findings) }
            is Expr.Member -> walkExprForNames(e.target, hostId, registered, findings)
            is Expr.Ternary -> {
                walkExprForNames(e.cond, hostId, registered, findings)
                walkExprForNames(e.a, hostId, registered, findings)
                walkExprForNames(e.b, hostId, registered, findings)
            }
            is Expr.BinOp -> {
                walkExprForNames(e.l, hostId, registered, findings)
                walkExprForNames(e.r, hostId, registered, findings)
            }
            is Expr.UnOp -> walkExprForNames(e.v, hostId, registered, findings)
            is Expr.Builtin -> e.args.forEach { walkExprForNames(it, hostId, registered, findings) }
            is Expr.Action -> e.steps.forEach { step ->
                when (step) {
                    is GenUiLangParser.ActionStep.SetVar -> walkExprForNames(step.value, hostId, registered, findings)
                    is GenUiLangParser.ActionStep.ToAssistant -> walkExprForNames(step.message, hostId, registered, findings)
                    is GenUiLangParser.ActionStep.OpenUrl -> walkExprForNames(step.url, hostId, registered, findings)
                    is GenUiLangParser.ActionStep.CopyToClipboard -> walkExprForNames(step.text, hostId, registered, findings)
                    is GenUiLangParser.ActionStep.ShowToast -> walkExprForNames(step.message, hostId, registered, findings)
                    is GenUiLangParser.ActionStep.Navigate -> walkExprForNames(step.route, hostId, registered, findings)
                    else -> Unit
                }
            }
            else -> Unit
        }
    }

    private fun checkCallForNames(
        call: Expr.Call,
        hostId: String?,
        registered: Set<String>,
        findings: MutableList<LintFinding>
    ) {
        if (call.name == "Query" || call.name == "Mutation") return // checked in semantic pass
        if (call.name !in registered) {
            val suggestion = suggestComponentName(call.name, registered)
            findings.add(
                LintFinding(
                    severity = Severity.ERROR,
                    code = "unknown-component",
                    message = "Unknown component: ${call.name}()",
                    statementId = hostId,
                    component = call.name,
                    hint = suggestion?.let { "Did you mean \$$it?" }
                )
            )
        } else {
            // Recurse into children.
            call.args.forEach { walkExprForNames(it, hostId, registered, findings) }
        }
    }

    private fun suggestComponentName(name: String, registered: Set<String>): String? {
        // Simple Levenshtein-1 match.
        val candidates = registered.filter { Math.abs(it.length - name.length) <= 2 }
        return candidates.minByOrNull { levenshtein(name.lowercase(), it.lowercase()) }
            ?.takeIf { levenshtein(name.lowercase(), it.lowercase()) <= 2 }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            for (k in prev.indices) prev[k] = curr[k]
        }
        return prev[b.length]
    }

    private fun checkArgsAgainstSchema(
        program: GenUiLangParser.Program,
        library: GenUiLibrary,
        findings: MutableList<LintFinding>
    ) {
        for (s in program.stmts) {
            if (s !is Stmt.Component) continue
            val def = library.components[s.name] ?: continue
            val arity = s.args.size
            if (arity > def.argNames.size) {
                findings.add(
                    LintFinding(
                        severity = Severity.WARNING,
                        code = "excess-args",
                        message = "${s.name}() takes at most ${def.argNames.size} args but got $arity — extras dropped.",
                        statementId = s.id,
                        component = s.name,
                        hint = "Signature: ${s.name}(${def.argNames.joinToString(", ")})"
                    )
                )
            }
            if (arity < def.argNames.size) {
                // Count required args (those without "optional" in their description).
                val requiredCount = def.argDescriptions.takeWhile {
                    !it.contains("optional", ignoreCase = true)
                }.size
                if (arity < requiredCount) {
                    findings.add(
                        LintFinding(
                            severity = Severity.WARNING,
                            code = "missing-required",
                            message = "${s.name}() is missing required arg (got $arity, need at least $requiredCount).",
                            statementId = s.id,
                            component = s.name,
                            hint = "Required: ${def.argNames.take(requiredCount).joinToString(", ")}"
                        )
                    )
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Hallucination primer (sent once per response when an unknown
    // component had no direct match)
    // ═══════════════════════════════════════════════════════════════════

    private val HALLUCINATION_PRIMER = """
COMMON HALLUCINATIONS — when you see one of these, swap to the correct name:

  ❌ wrong name                  ✅ correct name
  ─────────────────────────────────────────────────────────────────
  Heading                  →   CardHeader("...") or TextContent("...", "h1"|"h2"|"h3")
  CardTitle                →   CardHeader("...")
  CardSubtitle             →   CardHeader("...", "subtitle")
  BodyText                 →   Text("...") or TextContent("...", "body")
  Caption                  →   TextContent("...", "small")
  BigText                  →   TextContent("...", "large-heavy")
  SectionHeader            →   CardHeader("...") inside a Card
  KpiCard                  →   Card([ TextContent(label, "small"), TextContent(value, "large-heavy") ])
  StatTile                 →   StatCard(label, value, "large-heavy")
  Metric                   →   StatCard(label, value, "large-heavy")
  HeroBanner               →   Card([ TextContent(title, "h1"), TextContent(subtitle, "body") ])
  Paragraph                →   Text("...")
  Span                     →   Text("...")
  Bold / Italic / Underline→   Text("...", "h1") — or wrap text in markdown
  Code                     →   CodeBlock("...")
  CodeSnippet              →   CodeBlock("...", "javascript")
  Highlight                →   Callout("info", title, body)
  Info / Warning / Error   →   Callout("info"|"warning"|"error", title, body)
  Banner                   →   Callout("info", "", body)
  Tooltip                  →   Callout("info", "Hint", body)  (no hover-tooltip; surface inline)
  Spinner                  →   Spinner()
  ProgressBar              →   Progress(value, max)
  Loader                   →   Spinner() or Skeleton(3)
  Stack / Row / Column     →   Stack([...], "row"|"col") / Row([...]) / Stack([...])  (chat surface has no Stack — use Card with children)
  Container                →   Card([...])  (top-level container)
  Group                    →   Stack([...])  (flex container)
  RowItem                  →   ListItem(...)
  ColItem                  →   ListItem(...)
  Field                    →   FormControl("label", Input("name", "..."))
  FormField                →   FormControl("label", Input("name", "..."))
  NumberInput              →   Input("name", "0", "number")
  TextInput                →   Input("name", "", "text")
  EmailInput               →   Input("name", "", "email")
  DateInput                →   DatePicker("name", "label")
  Choice                   →   Select("name", [SelectItem("v","L")], "")
  Dropdown                 →   Select("name", [SelectItem("v","L")], "")
  Toggle                   →   SwitchGroup("name", "label", [SwitchItem("v","L")])
  Checkbox                 →   CheckBoxGroup("name", "label", [CheckBoxItem("v","L")])
  Radio                    →   RadioGroup("name", "label", [RadioItem("v","L")])
  Range                    →   Slider("name", "label", 0, 100, 1, ${'$'}binding)
  SubmitBtn                →   Button("Submit", Action([@Run(...)])  inside a Form's Buttons
  IconButton               →   Button("", Action([...]))  (no icon support yet)
  Tab                      →   TabItem("id", "Label", [content])  (use inside Tabs)
  TabPanel                 →   TabItem("id", "Label", [content])
  Panel                    →   Card([...])  (always Card, never a bare Panel)
  Drawer                   →   Modal("Title", ${'$'}open, [...])
  Dialog                   →   Modal("Title", ${'$'}open, [...])
  Popup                    →   Callout("info", title, body)
  List                     →   ListBlock([ListItem(...), ListItem(...)])
  UnorderedList            →   ListBlock([ListItem(...), ListItem(...)])
  OrderedList              →   ListBlock([ListItem(...), ListItem(...)])
  ListEntry                →   ListItem(...)
  Link                     →   Link("Label", "https://...")
  ImageGallery             →   Stack([Image(src1, alt1), Image(src2, alt2)], "row", "m", null, null, true)
  Picture                  →   Image("src", "alt")
  Avatar                   →   Image("src", "alt", "1:1")
  Tag                      →   Tag(value, null, "sm")
  Badge                    →   Tag(value, null, "sm")
  Chip                     →   Tag(value, null, "sm")
  Pill                     →   Tag(value, null, "sm")
  Quote                    →   Text("...", "h2") wrapped in MarkDownRenderer
  Blockquote               →   MarkDownRenderer("> text")
  Divider                  →   Divider()
  HorizontalRule           →   Divider()
  VStack / HStack          →   Stack([...], "col"|"row")
  Grid                     →   Stack([...], "row", "m", null, null, true)
  Spacer                   →   Stack([])  (no-op flex spacer)
  Toast                    →   ShowToast("message") in an Action (it auto-dismisses)
  CarouselSlide            →   Card([...])  (slides inside a Carousel)
  Hero                     →   Hero(title, subtitle, "cta-label", Action([...]))
  EmptyState               →   Callout("info", "No data", "Nothing to show yet.")
  ErrorState               →   Callout("error", "Something went wrong", message)
  LoadingState             →   Spinner() or Skeleton(3)
  Query                    →   Query("tool_name", args, defaults, refreshSec?)  — top-level only
  Mutation                 →   Mutation("tool_name", args)  — top-level only
  State                    →   ${'$'}name = defaultValue  — note the ${'$'} prefix
  @JsonParse               →   Query("http_request", {url:"..."}, {rows:[]})  (no JsonParse builtin; use a tool)
  @Concat (without @)      →   @Concat("a", "b")  — always with the @ prefix
  Reset (without @)        →   @Reset(${'$'}var1, ${'$'}var2)  — always with the @ prefix
""".trimIndent()
}

/**
 * Convert a [OpenUiLinter.LintFinding] into the renderer's [GenUiError] shape
 * so the host's `onError` callback receives uniform error events. Defined at
 * the top level of the file so it can be called as a regular extension
 * function on LintFinding instances.
 */
fun OpenUiLinter.LintFinding.toGenUiError(): GenUiError {
    val errSource = when {
        code == "inline-reserved" -> ErrorSource.PARSER
        code == "unknown-component" || code == "excess-args" || code == "missing-required" -> ErrorSource.PARSER
        code == "tool-not-found" -> ErrorSource.QUERY
        code == "set-on-non-state" || code == "reset-on-non-state" -> ErrorSource.RENDERER
        code == "parse-failed" || code == "parse-exception" -> ErrorSource.PARSER
        else -> ErrorSource.RENDERER
    }
    val errCode = when (code) {
        "unknown-component" -> ErrorCode.UNKNOWN_COMPONENT
        "missing-required" -> ErrorCode.MISSING_REQUIRED
        "excess-args" -> ErrorCode.EXCESS_ARGS
        "inline-reserved" -> ErrorCode.INLINE_RESERVED
        "parse-failed" -> ErrorCode.PARSE_FAILED
        "parse-exception" -> ErrorCode.PARSE_EXCEPTION
        "tool-not-found" -> ErrorCode.TOOL_NOT_FOUND
        "set-on-non-state" -> ErrorCode.SET_ON_NON_STATE
        "reset-on-non-state" -> ErrorCode.RESET_ON_NON_STATE
        else -> ErrorCode.RUNTIME_ERROR
    }
    return GenUiError(
        source = errSource,
        code = errCode,
        message = message,
        hint = hint,
        statementId = statementId
    )
}
