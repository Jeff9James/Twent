package com.ai.assistance.operit.ui.features.agents.genui

/**
 * Hooks the GenUI system prompt into the AI agent.
 *
 * Wraps [GenUiLibrary.prompt] with caching and runtime flag toggles.
 * The library is the single source of truth — the prompt is GENERATED
 * from its component definitions, [LibraryDocs], and [componentGroups]
 * via [LibraryPromptGenerator]. No hand-written prompt text lives here.
 *
 * Default flags enable all the OpenUI v0.5+ features so the LLM can
 * emit interactive, tool-backed UI inline in chat.
 */
object GenUiPrompt {
    @Volatile private var cached: String? = null

    /**
     * Master toggle for the GenUI feature. Default ON.
     */
    @Volatile var enabled: Boolean = true

    /** Feature flags matching `system-prompts.mdx`. All on by default. */
    data class Flags(
        val toolCalls: Boolean = true,
        val bindings: Boolean = true,
        val editMode: Boolean = true,
        val inlineMode: Boolean = true,
        val additionalRules: List<String> = emptyList()
    )

    @Volatile var flags: Flags = Flags()

    fun section(): String {
        val f = flags
        val lib = GenUiLibrary()
        val options = PromptOptions(
            flags = f.toFeatureFlags(),
            additionalRules = f.additionalRules
        )
        val section = lib.prompt(options)
        cached = section
        return section
    }

    private fun Flags.toFeatureFlags(): Set<FeatureFlag> = buildSet {
        if (toolCalls) add(FeatureFlag.TOOL_CALLS)
        if (bindings) add(FeatureFlag.BINDINGS)
        if (editMode) add(FeatureFlag.EDIT_MODE)
        if (inlineMode) add(FeatureFlag.INLINE_MODE)
    }
}
