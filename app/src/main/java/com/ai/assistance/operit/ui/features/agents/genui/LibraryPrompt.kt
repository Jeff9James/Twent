package com.ai.assistance.operit.ui.features.agents.genui

/**
 * Structured documentation for the GenUI library. Mirrors the role of
 * `system-prompts.mdx` — the library owns its own docs, and the
 * prompt is GENERATED from these. Adding a new example, rule, or
 * feature note means editing data, not hand-written prompt text.
 */
data class LibraryDocs(
    val syntax: SyntaxSummary,
    val examples: List<ExampleBlock>,
    val rules: List<String>,
    val builtins: BuiltinDocs,
    val featureFlagDocs: Map<FeatureFlag, String>
)

/**
 * Compact, line-oriented description of the language forms the
 * LLM can emit. Mirrors the "Expression forms: …" line in
 * `openui-docs/openui-lang/system-prompts.mdx`.
 */
data class SyntaxSummary(
    val statementForms: List<String>,
    val expressionForms: List<String>,
    val actionStepForms: List<String>
)

/**
 * A single copy-pasteable example. `source` is the OpenUI Lang
 * program (no XML wrapper — the generator adds that).
 */
data class ExampleBlock(
    val title: String,
    val source: String,
    /** Only included in the prompt when all of these flags are enabled. */
    val requires: Set<FeatureFlag> = emptySet()
)

/**
 * Documentation for the @-prefixed builtins. The generator emits
 * a one-line summary when ANY of `toolCalls` or `bindings` is on.
 */
data class BuiltinDocs(
    val name: String,
    val signatures: List<String>,
    val brief: String
)

enum class FeatureFlag { TOOL_CALLS, BINDINGS, EDIT_MODE, INLINE_MODE }

/**
 * User-facing options for prompt generation. Mirrors
 * `library.prompt(options)` from `defining-components.mdx`.
 */
data class PromptOptions(
    val preamble: String? = null,
    val flags: Set<FeatureFlag> = setOf(FeatureFlag.TOOL_CALLS, FeatureFlag.BINDINGS),
    val additionalRules: List<String> = emptyList(),
    val additionalExamples: List<ExampleBlock> = emptyList()
)

/**
 * Pure function: walks a [GenUiLibrary] + [PromptOptions] and produces
 * the system-prompt string. The library is the single source of truth;
 * the prompt is derived.
 *
 * Mirrors `@openuidev/cli generate` + `library.prompt()` from
 * `openui-docs/openui-lang/system-prompts.mdx`.
 */
object LibraryPromptGenerator {

    fun generate(library: GenUiLibrary, options: PromptOptions = PromptOptions()): String {
        val sb = StringBuilder()
        val docs = library.docs
        val flags = options.flags

        // ── 1. Header + preamble ──────────────────────────────────────────
        sb.appendLine("=== GENERATIVE UI (GenUI) ===")
        if (options.preamble != null) {
            sb.appendLine(options.preamble)
        } else {
            sb.appendLine("You can render structured UI inline in your responses using the GenUI language.")
        }
        sb.appendLine()

        // ── 2. Statement forms (derived from the language grammar) ───────
        sb.appendLine("Statements (one per line):")
        docs.syntax.statementForms.forEach { sb.appendLine("  $it") }
        sb.appendLine("Top-level: root = ${library.rootName}([children])")
        sb.appendLine()

        // ── 3. Component signatures (derived from the library) ───────────
        appendComponentSignatures(sb, library)

        // ── 4. Expression forms ──────────────────────────────────────────
        sb.appendLine("Expression forms:")
        docs.syntax.expressionForms.forEach { sb.appendLine("  $it") }
        sb.appendLine()

        // ── 5. Action step forms (only when bindings OR toolCalls on) ────
        if (FeatureFlag.BINDINGS in flags || FeatureFlag.TOOL_CALLS in flags) {
            sb.appendLine("Action steps (inside Action([...])):")
            docs.syntax.actionStepForms.forEach { sb.appendLine("  $it") }
            sb.appendLine()
        }

        // ── 6. Feature-flag sections (conditional) ───────────────────────
        val toolCallsOn = FeatureFlag.TOOL_CALLS in flags
        val bindingsOn = FeatureFlag.BINDINGS in flags
        val editModeOn = FeatureFlag.EDIT_MODE in flags
        val inlineModeOn = FeatureFlag.INLINE_MODE in flags

        if (toolCallsOn || bindingsOn) {
            appendSection(sb, "Built-ins", docs.builtins.brief)
            sb.appendLine("  ${docs.builtins.signatures.joinToString("  ")}")
            sb.appendLine()
        }

        if (toolCallsOn) {
            appendFeatureSection(sb, flags, FeatureFlag.TOOL_CALLS, docs)
        }
        if (bindingsOn) {
            appendFeatureSection(sb, flags, FeatureFlag.BINDINGS, docs)
        }
        if (editModeOn) {
            appendFeatureSection(sb, flags, FeatureFlag.EDIT_MODE, docs)
        }
        if (inlineModeOn) {
            appendFeatureSection(sb, flags, FeatureFlag.INLINE_MODE, docs)
        }

        // ── 7. Examples (built-in + user-provided, filtered by flags) ───
        val allExamples = docs.examples.filter { ex ->
            ex.requires.all { it in flags }
        } + options.additionalExamples
        if (allExamples.isNotEmpty()) {
            sb.appendLine("EXAMPLES — copy the pattern:")
            sb.appendLine()
            allExamples.forEachIndexed { i, ex ->
                sb.appendLine("# ${i + 1}. ${ex.title}")
                sb.appendLine("<genui>")
                sb.appendLine(ex.source.trim())
                sb.appendLine("</genui>")
                sb.appendLine()
            }
        }

        // ── 8. Rules (built-in + user-provided) ──────────────────────────
        sb.appendLine("RULES:")
        val allRules = docs.rules + options.additionalRules
        allRules.forEach { sb.appendLine("  $it") }

        return sb.toString()
    }

    private fun appendComponentSignatures(sb: StringBuilder, library: GenUiLibrary) {
        val groups = library.componentGroups
        if (groups.isNotEmpty()) {
            for (group in groups) {
                val comps = group.components.mapNotNull { library.components[it] }
                if (comps.isEmpty()) continue
                sb.appendLine("### ${group.name}")
                for (c in comps) {
                    val sig = c.argNames.joinToString(", ")
                    sb.appendLine("  ${c.name}($sig) — ${c.description}")
                }
                group.notes.forEach { sb.appendLine("  $it") }
                sb.appendLine()
            }
            val grouped = groups.flatMap { it.components }.toSet()
            val ungrouped = library.components.values.filter { it.name !in grouped }
            if (ungrouped.isNotEmpty()) {
                sb.appendLine("### Ungrouped")
                for (c in ungrouped) {
                    val sig = c.argNames.joinToString(", ")
                    sb.appendLine("  ${c.name}($sig) — ${c.description}")
                }
                sb.appendLine()
            }
        } else {
            sb.appendLine("Available components (positional args in order, comma-separated):")
            library.components.values.sortedBy { it.name }.forEach { c ->
                val sig = c.argNames.joinToString(", ")
                sb.appendLine("  ${c.name}($sig) — ${c.description}")
            }
            sb.appendLine()
        }
    }

    private fun appendSection(sb: StringBuilder, title: String, body: String) {
        sb.appendLine(title)
        body.lines().forEach { line ->
            if (line.isNotBlank()) sb.appendLine("  $line") else sb.appendLine()
        }
    }

    private fun appendFeatureSection(
        sb: StringBuilder,
        flags: Set<FeatureFlag>,
        flag: FeatureFlag,
        docs: LibraryDocs
    ) {
        val text = docs.featureFlagDocs[flag] ?: return
        sb.appendLine()
        sb.appendLine(text.lines().first())
        text.lines().drop(1).forEach { line ->
            if (line.isNotBlank()) sb.appendLine("  $line") else sb.appendLine()
        }
    }
}
