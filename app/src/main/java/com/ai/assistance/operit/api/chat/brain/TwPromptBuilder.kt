package com.ai.assistance.operit.api.chat.brain

/**
 * Constructs enriched system prompts by injecting brain state, persona, memory,
 * mid-session context, user instincts, mode flags, skills, iteration tracking,
 * Composio toolkit docs, and brain enhancement rules.
 *
 * Uses a Kotlin [object] singleton — no context dependency (pure string logic).
 */
object TwPromptBuilder {

    private const val TAG = "TwPromptBuilder"

    /**
     * Builds a full enhanced prompt with all brain sections.
     *
     * Sections in order:
     * 1. BASE — the original system prompt
     * 2. PERSONA — persona identity block (if persona provided)
     * 3. MEMORY — brain memory injection (importance-sorted, capped ~2000 chars)
     * 4. MID-SESSION — steer directives from mid-session notes
     * 5. INSTINCTS — learned user facts from profile
     * 6. MODE — active mode flags
     * 7. SKILLS — loaded skill names
     * 8. ITERATION — iteration budget tracking
     * 9. COMPOSIO — Composio toolkit reminder (mandatory)
     * 10. RULES — brain enhancement rules
     */
    fun buildEnhancedPrompt(
        basePrompt: String,
        brainState: TwBrainState,
        userQuery: String,
        persona: TwPersona? = null,
        loadedSkills: List<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine(basePrompt)
        sb.appendLine()

        // 2. PERSONA
        persona?.let { p ->
            sb.appendLine("<persona>")
            sb.appendLine("${p.name}: ${p.description}")
            if (p.systemPromptAddition.isNotBlank()) {
                sb.appendLine(p.systemPromptAddition)
            }
            sb.appendLine("</persona>")
            sb.appendLine()
        }

        // 3. MEMORY
        val memoryBlock = brainState.buildMemoryInjection(userQuery)
        if (memoryBlock.isNotBlank()) {
            sb.appendLine("<memory>")
            sb.appendLine(memoryBlock)
            sb.appendLine("</memory>")
            sb.appendLine()
        }

        // 4. MID-SESSION (steer directives only)
        val steerNotes = brainState.midSessionNotes.filter { it.type == NoteType.STEER_DIRECTIVE }
        if (steerNotes.isNotEmpty()) {
            sb.appendLine("<steer_directives>")
            for (note in steerNotes) {
                sb.appendLine("- ${note.content}")
            }
            sb.appendLine("</steer_directives>")
            sb.appendLine()
        }

        // 5. INSTINCTS
        val profile = brainState.userProfile
        if (profile.notes.isNotBlank()) {
            sb.appendLine("<instincts>")
            sb.appendLine(profile.notes)
            sb.appendLine("</instincts>")
            sb.appendLine()
        }

        // 6. MODE
        val mode = brainState.mode
        sb.appendLine("<mode yolo=\"${mode.yoloMode}\" fast=\"${mode.fastMode}\" high_effort=\"${mode.highEffortReasoning}\" />")
        sb.appendLine()

        // 7. SKILLS
        if (loadedSkills.isNotEmpty()) {
            sb.appendLine("<skills>")
            for (skill in loadedSkills) {
                sb.appendLine("- $skill")
            }
            sb.appendLine("</skills>")
            sb.appendLine()
        }

        // 8. ITERATION
        val remaining = brainState.iterationBudget - brainState.currentIteration
        sb.appendLine("<iteration current=\"${brainState.currentIteration}\" budget=\"${brainState.iterationBudget}\" remaining=\"$remaining\" />")
        sb.appendLine()

        // 9. COMPOSIO (mandatory toolkit docs reminder)
        sb.appendLine("<composio_toolkit_docs>")
        sb.appendLine("Composio integration tools are available. Use them when appropriate via the tool execution system.")
        sb.appendLine("</composio_toolkit_docs>")
        sb.appendLine()

        // 10. RULES — brain enhancement rules
        sb.appendLine("<brain_enhancement_rules>")
        sb.appendLine("- Use the memory system to store and retrieve important user information.")
        sb.appendLine("- Memories are automatically managed and persisted between sessions.")
        sb.appendLine("- Personas define the assistant's character and response style.")
        sb.appendLine("- Iteration budget limits work within a single session.")
        sb.appendLine("- Mid-session notes can be used to steer ongoing conversations.")
        sb.appendLine("</brain_enhancement_rules>")

        return sb.toString()
    }

    /**
     * Builds a condensed prompt for fast-mode or low-cost sessions.
     * Includes only the most essential brain context.
     */
    fun buildCondensedPrompt(
        basePrompt: String,
        brainState: TwBrainState,
        persona: TwPersona? = null,
        loadedSkills: List<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine(basePrompt)
        sb.appendLine()

        // Persona
        persona?.let { p ->
            sb.appendLine("<persona>${p.name}: ${p.description}</persona>")
        }

        // Top 5 memories
        val sorted = brainState.memory.memories
            .sortedWith(compareByDescending<TwMemoryEntry> { it.importance }
                .thenByDescending { it.lastAccessedAt })
            .take(5)
        if (sorted.isNotEmpty()) {
            sb.appendLine("<memory>")
            for (entry in sorted) {
                sb.appendLine("- [${entry.title}]: ${entry.content}")
            }
            sb.appendLine("</memory>")
        }

        // Mode flags (single line)
        val mode = brainState.mode
        sb.appendLine("<mode yolo=\"${mode.yoloMode}\" fast=\"${mode.fastMode}\" high_effort=\"${mode.highEffortReasoning}\" />")

        // Steer directives only
        val steerNotes = brainState.midSessionNotes.filter { it.type == NoteType.STEER_DIRECTIVE }
        if (steerNotes.isNotEmpty()) {
            sb.appendLine("<steer_directives>")
            for (note in steerNotes) {
                sb.appendLine("- ${note.content}")
            }
            sb.appendLine("</steer_directives>")
        }

        // Skills list
        if (loadedSkills.isNotEmpty()) {
            sb.appendLine("<skills>${loadedSkills.joinToString(", ")}</skills>")
        }

        // Composio reminder (compact)
        sb.appendLine("<composio>Composio toolkit available.</composio>")

        return sb.toString()
    }

    /**
     * Estimates the token count that brain sections will add to the context.
     * Uses a rough heuristic of total characters / 4.
     */
    fun estimateBrainTokenCount(
        brainState: TwBrainState,
        persona: TwPersona? = null
    ): Int {
        var charCount = 0

        // Memory
        for (entry in brainState.memory.memories) {
            charCount += entry.title.length + entry.content.length +
                entry.category.length + entry.tags.sumOf { it.length }
        }

        // Persona
        persona?.let { p ->
            charCount += p.name.length + p.description.length + p.systemPromptAddition.length
        }

        // Profile
        val profile = brainState.userProfile
        charCount += profile.notes.length
        for ((key, value) in profile.preferences) {
            charCount += key.length + value.length
        }

        // Mid-session notes
        for (note in brainState.midSessionNotes) {
            charCount += note.content.length
        }

        // Skills
        for (skill in brainState.loadedSkills) {
            charCount += skill.length
        }

        return charCount / 4 + 50 // +50 for XML tags
    }

    // ──────────────────────────────────────────────
    // Helpers
    // ──────────────────────────────────────────────

    /**
     * Strips YAML frontmatter (--- ... ---) from the beginning of markdown content.
     */
    fun stripFrontmatter(content: String): String {
        val trimmed = content.trimStart()
        if (!trimmed.startsWith("---")) return content
        val endIndex = trimmed.indexOf("---", startIndex = 3)
        if (endIndex == -1) return content
        return trimmed.substring(endIndex + 3).trimStart()
    }

    /**
     * Quickly extracts a category name from a skill file path.
     * Returns the parent directory name if the file is nested, or "general" for root-level skills.
     */
    fun parseSkillCategoryQuick(skillFilePath: String): String {
        val normalized = skillFilePath.replace('\\', '/').trimEnd('/')
        val lastSlash = normalized.lastIndexOf('/')
        if (lastSlash == -1) return "general"

        // Get the path without the filename
        val parent = normalized.substring(0, lastSlash)
        val parentSlash = parent.lastIndexOf('/')
        return if (parentSlash == -1) {
            "general"
        } else {
            parent.substring(parentSlash + 1)
        }
    }
}
