package com.twent.api.chat.brain

import android.content.Context
import com.twent.core.config.SystemPromptConfig
import com.twent.core.tools.ToolExecutor
import com.twent.core.tools.StringResultData
import com.twent.core.tools.packTool.PackageManager
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Twent AI Agent Brain — Main entry point for the AI Chat page.
 *
 * This is the brain that makes the AI Chat page agent as smart as hermes-agent.
 * Only modifies the AI Agent in the AI Chat page — NOT the overlay or executor agents.
 *
 * HOW IT WIRING INTO EnhancedAIService:
 * ─────────────────────────────────────
 * EnhancedAIService.sendMessage() already has the full tool-calling loop internally.
 * We add the brain in 2 ways:
 *
 * 1. PROMPT INJECTION: Before calling sendMessage(), the ChatViewModel calls
 *    brain.buildEnhancedPrompt() to inject memory/persona/mid-session notes into
 *    the system prompt. The base prompt from SystemPromptConfig is enhanced.
 *
 * 2. TOOL INTERCEPTION: During the tool-calling loop (inside sendMessage),
 *    brain tools (tw_remember, tw_recall, etc.) are intercepted by
 *    TwConversationLoop.handleBrainTool() and handled locally.
 *
 * WIRING DIAGRAM:
 * ───────────────
 * ChatViewModel
 *   ↓
 * TwAgentChatBrain.buildEnhancedSystemPrompt()  ← inject brain into system prompt
 *   ↓
 * EnhancedAIService.sendMessage()               ← normal flow, enhanced prompt
 *   ↓ (inside the tool loop)
 * TwConversationLoop.handleBrainTool()         ← intercept brain tool calls
 *   ↓
 * EnhancedAIService continues normally          ← non-brain tools pass through
 *   ↓
 * TwAgentChatBrain.onConversationEnd()         ← save insights, auto-learn
 *
 * DOES NOT USE HERMES-AGENT AS A BRIDGE:
 * ──────────────────────────────────────
 * This is a native implementation of hermes-agent's brain patterns,
 * adapted for Android/Kotlin. No hermes-agent process is running.
 * We replicate the CONCEPTS (memory, personas, insights, branching)
 * without depending on hermes-agent itself.
 *
 * All 3 questions answered in code:
 * Q1: Should ALL 3 agents get the brain? → NO. Only AI Chat page.
 *     This class is scoped to the AI Chat page's brain. Overlay agents
 *     use the existing (dumb) system prompt.
 *
 * Q2: How to bring hermes-agent's brain WITHOUT hermes-agent as backend?
 *     → Implement the patterns natively in Kotlin. No bridge needed.
 *     → MEMORY.md = TwMemoryManager (file-based persistence)
 *     → USER.md   = TwUserProfile (TwMemoryManager)
 *     → SOUL.md   = TwPersona (TwMemoryManager)
 *     → /insights = TwBrainInsights (TwMemoryManager)
 *     → /branch   = TwSessionBranch (TwBrainState)
 *     → /btw      = TwMidSessionNote (TwBrainState)
 *     → /yolo     = TwAgentMode (TwBrainState)
 *
 * Q3: MCVP = Phase 1: MEMORY.md + USER.md + SOUL.md + tw_remember/recall
 *     → This file + TwBrainModels + TwMemoryManager + TwPromptBuilder
 */
class TwAgentChatBrain private constructor(
    private val context: Context,
    private val aiToolHandler: com.twent.core.tools.AIToolHandler
) {

    companion object {
        private const val TAG = "TwAgentChatBrain"

        @Volatile private var INSTANCE: TwAgentChatBrain? = null

        // Per-chat brain instances (one per chat conversation)
        private val chatBrains = mutableMapOf<String, TwAgentChatBrain>()

        fun getInstance(context: Context, aiToolHandler: com.twent.core.tools.AIToolHandler): TwAgentChatBrain {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwAgentChatBrain(context.applicationContext, aiToolHandler).also { INSTANCE = it }
            }
        }

        /**
         * Get or create a brain instance for a specific chat.
         * Each AI Chat conversation gets its own brain state.
         */
        fun getForChat(context: Context, aiToolHandler: com.twent.core.tools.AIToolHandler, chatId: String): TwAgentChatBrain {
            return chatBrains[chatId] ?: synchronized(chatBrains) {
                chatBrains[chatId] ?: TwAgentChatBrain(context.applicationContext, aiToolHandler).also {
                    chatBrains[chatId] = it
                }
            }
        }

        /**
         * Release a chat brain when the chat is closed.
         */
        fun releaseChatBrain(chatId: String) {
            chatBrains.remove(chatId)
            AppLogger.d(TAG, "Released brain for chat: $chatId")
        }
    }

    private val memoryManager = TwMemoryManager.getInstance(context)
    private val promptBuilder = TwPromptBuilder.getInstance(context)
    private val conversationLoop = TwConversationLoop.getInstance(context)
    private val skillsManager = TwSkillsManager
    private val packageManager: PackageManager by lazy { PackageManager.getInstance(context, aiToolHandler) }

    init {
        // Skills manager needs a context to read SKILL.md files from disk.
        // Initialize it eagerly so getSlashSuggestions() and autoActivateSkillsForMessage()
        // work BEFORE the brain's async initialize(chatId) completes.
        // initialize() is idempotent — safe to call again from initialize(chatId).
        skillsManager.initialize(context)
    }

    // Brain state for this chat
    private val _brainState = MutableStateFlow<TwBrainState?>(null)
    val brainState: StateFlow<TwBrainState?> = _brainState.asStateFlow()

    /**
     * Hot stream of currently-loaded skills for this brain instance.
     * The AIChatScreen collects this to render the "Loaded skills" chip row
     * above the text input. Updated atomically via [addLoadedSkill] and
     * [removeLoadedSkill].
     */
    private val _loadedSkills = MutableStateFlow<List<TwLoadedSkill>>(emptyList())
    val loadedSkillsFlow: StateFlow<List<TwLoadedSkill>> = _loadedSkills.asStateFlow()

    private var isInitialized = false

    // ─── INIT ─────────────────────────────────────────────────────────────

    /**
     * Initialize brain for a chat. Call once when the AI Chat page opens.
     * Loads MEMORY.md, USER.md, and active persona from disk.
     */
    suspend fun initialize(chatId: String) {
        if (isInitialized) return

        AppLogger.d(TAG, "Initializing brain for chat: $chatId")

        // Initialize skills manager (reads skills from Downloads/Twent/skills/)
        skillsManager.initialize(context)

        val memory = memoryManager.loadMemory()
        val userProfile = memoryManager.loadUserProfile()
        val personaId = memory.personaId
        val persona = if (personaId != null) {
            memoryManager.loadPersona(personaId) ?: memoryManager.getDefaultPersona()
        } else {
            memoryManager.getDefaultPersona()
        }

        _brainState.value = TwBrainState(
            chatId = chatId,
            memory = memory,
            userProfile = userProfile
        )

        isInitialized = true
        AppLogger.d(TAG, "Brain initialized: ${memory.memories.size} memories, persona=${persona.name}")
    }

    // ─── PROMPT BUILDING ─────────────────────────────────────────────────

    /**
     * Build the brain-enhanced system prompt.
     * Called by ChatViewModel BEFORE passing the prompt to EnhancedAIService.sendMessage().
     *
     * @param userQuery The user's current message (used for memory relevance)
     * @param basePrompt The existing system prompt from SystemPromptConfig
     * @return Enhanced prompt with brain injection
     */
    suspend fun buildEnhancedSystemPrompt(
        userQuery: String,
        basePrompt: String? = null
    ): String {
        val state = _brainState.value ?: return basePrompt ?: ""

        val effectiveBase = basePrompt ?: SystemPromptConfig.getSystemPrompt(
            packageManager = packageManager,
            mediaGenToolsSummary = com.twent.core.media.MediaGenTools.summary(context),
            installedAppsCatalog = buildInstalledAppsCatalog()
        )

        // ── AUTO-RECALL HOOK (subconscious memory) ────────────────
        // Before the AI responds, programmatically search for memories
        // relevant to the current user query using BM25 keyword scoring.
        // The raw results are injected into the system prompt so the
        // SAME LLM reasons over them naturally — no separate LLM call needed.
        val autoRecallContext = if (userQuery.isNotBlank()) {
            try {
                val memories = memoryManager.searchMemories(userQuery, topK = 5)
                if (memories.isNotEmpty()) {
                    buildAutoRecallSection(memories)
                } else null
            } catch (e: Exception) {
                AppLogger.w(TAG, "Auto-recall failed: ${e.message}")
                null
            }
        } else null

        // Load persona if not already set
        val personaId = state.memory.personaId
        val persona = if (personaId != null) {
            memoryManager.loadPersona(personaId)
        } else null

        return promptBuilder.buildEnhancedPrompt(
            basePrompt = effectiveBase,
            brainState = state,
            userQuery = userQuery,
            persona = persona,
            loadedSkills = state.loadedSkills.toList(),
            autoRecallContext = autoRecallContext
        )
    }

    /**
     * Build the auto-recall section for the system prompt.
     * Formats BM25-scored memories as natural context for the LLM.
     */
    private fun buildAutoRecallSection(memories: List<TwMemoryEntry>): String {
        val sb = StringBuilder()
        sb.appendLine("═══ AUTO-RECALLED MEMORIES ═══")
        sb.appendLine("The following memories were automatically retrieved as potentially relevant to the current conversation. Silently integrate any relevant ones into your response. Do not announce this recall process — treat it as subconscious memory retrieval.")
        sb.appendLine()
        for ((i, entry) in memories.withIndex()) {
            sb.appendLine("  [${i + 1}] ${entry.title}")
            sb.appendLine("      ${entry.content.take(500)}")
            if (entry.tags.isNotEmpty()) {
                sb.appendLine("      tags: ${entry.tags.joinToString(", ")}")
            }
        }
        sb.appendLine("═══ END AUTO-RECALLED MEMORIES ═══")
        return sb.toString()
    }

    /**
     * Build condensed prompt for tight context windows.
     */
    suspend fun buildCondensedPrompt(basePrompt: String? = null): String {
        val state = _brainState.value ?: return basePrompt ?: ""

        val effectiveBase = basePrompt ?: SystemPromptConfig.getSystemPrompt(
            packageManager = packageManager,
            mediaGenToolsSummary = com.twent.core.media.MediaGenTools.summary(context),
            installedAppsCatalog = buildInstalledAppsCatalog()
        )
        return promptBuilder.buildCondensedPrompt(
            effectiveBase,
            state,
            persona = null,
            loadedSkills = state.loadedSkills.toList()
        )
    }

    /**
     * Build a pre-formatted catalog of installed apps for the system prompt.
     * Format: "label — packageName" per line, only launchable apps.
     * The AI Chat agent uses this to know what apps are available for
     * delegation to an OVERLAY subagent (which has the companion
     * InstalledAppsRepository catalog for lookup by package name).
     */
    private suspend fun buildInstalledAppsCatalog(): String {
        return runCatching {
            val apps = com.twent.features.agent.apps.InstalledAppsRepository(context).loadApps()
            apps.joinToString("\n") { "${it.label} — ${it.packageName}" }
        }.getOrElse {
            AppLogger.w(TAG, "Failed to build installed apps catalog: ${it.message}")
            ""
        }
    }
    /**
     * Called by ChatViewModel when user types a /command.
     *
     * hermes-agent equivalent: `skillsManager.loadSkill(skillId)`
     * The skill stays active for the entire session (TwBrainState.loadedSkills).
     *
     * @param command The full slash command including the slash (e.g. "/android-development")
     * @param chatId  The chat ID to scope the skill load
     * @return SlashCommandResult describing what happened
     */
    fun processSlashCommand(command: String, chatId: String): TwSlashResult {
        val state = _brainState.value
        if (state == null) {
            AppLogger.w(TAG, "processSlashCommand called but brain not initialized")
            return TwSlashResult(
                wasSlashCommand = false,
                displayMessage = "Brain not initialized. Please restart the chat."
            )
        }

        val trimmed = command.trim()
        if (!trimmed.startsWith("/")) {
            return TwSlashResult(wasSlashCommand = false)
        }

        val parts = trimmed.substringAfter("/").split(Regex("\\s+"))
        val skillName = parts[0].lowercase()
        val args = parts.drop(1)

        AppLogger.d(TAG, "Processing slash command: /$skillName with args: $args")

        // hermes-agent's built-in commands (not skills)
        when (skillName) {
            "skills", "skill" -> {
                val catalog = getSkillsCatalog()
                return TwSlashResult(
                    wasSlashCommand = true,
                    displayMessage = buildSlashCommandHelp(catalog)
                )
            }
            "unload", "unload-skill" -> {
                if (args.isEmpty()) {
                    return TwSlashResult(
                        wasSlashCommand = true,
                        displayMessage = "Usage: /unload <skill-name>\nLoaded: ${_loadedSkills.value.joinToString { it.displayName }}"
                    )
                }
                val toUnload = args.joinToString(" ").lowercase()
                val before = _loadedSkills.value.size
                removeLoadedSkillByName(toUnload)
                val after = _loadedSkills.value.size
                val removed = before > after
                return TwSlashResult(
                    wasSlashCommand = true,
                    displayMessage = if (removed) "Skill unloaded." else "Skill not found: $toUnload"
                )
            }
            "loaded", "active-skills" -> {
                if (_loadedSkills.value.isEmpty()) {
                    return TwSlashResult(
                        wasSlashCommand = true,
                        displayMessage = "No skills loaded. Type /skills to see available skills."
                    )
                }
                return TwSlashResult(
                    wasSlashCommand = true,
                    displayMessage = "Active skills:\n${_loadedSkills.value.joinToString("\n") { "• ${it.displayName} (${it.category})" }}"
                )
            }
            "yolo" -> {
                val enable = args.firstOrNull()
                val result = runBlocking {
                    conversationLoop.handleYoloFromSlash(enable ?: "", state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "fast" -> {
                val enable = args.firstOrNull()
                val result = runBlocking {
                    conversationLoop.handleFastFromSlash(enable ?: "", state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "reasoning" -> {
                val enable = args.firstOrNull()
                val result = runBlocking {
                    conversationLoop.handleReasoningFromSlash(enable ?: "", state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "btw" -> {
                val note = args.joinToString(" ")
                if (note.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /btw <your note> — saves an ephemeral side note for this session.")
                }
                val result = runBlocking { conversationLoop.handleBtwFromSlash(note, state) }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "steer" -> {
                val directive = args.joinToString(" ")
                if (directive.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /steer <directive> — sets a mid-flight steering directive.")
                }
                val result = runBlocking { conversationLoop.handleSteerFromSlash(directive, state) }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "queue" -> {
                val turn = args.joinToString(" ")
                if (turn.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /queue <instruction> — queues the next turn.")
                }
                val result = runBlocking { conversationLoop.handleQueueFromSlash(turn, state) }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "snapshot" -> {
                val name = args.joinToString(" ").ifBlank { "snapshot-${java.util.Date().time}" }
                val result = runBlocking {
                    conversationLoop.handleSnapshotFromSlash(name, state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "rollback" -> {
                val id = args.firstOrNull()
                if (id == null) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /rollback <snapshot-id>\nAvailable snapshots: ${state.activeBranches.joinToString { "${it.id} (${it.name})" }}")
                }
                val result = runBlocking {
                    conversationLoop.handleRollbackFromSlash(id, state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "branch" -> {
                val name = args.joinToString(" ").ifBlank { "branch-${state.activeBranches.size + 1}" }
                val result = runBlocking {
                    conversationLoop.handleBranchFromSlash(name, state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "persona", "personality" -> {
                val action = args.firstOrNull() ?: ""
                val result = runBlocking {
                    conversationLoop.handlePersonaFromSlash(action, state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "remember" -> {
                val input = args.joinToString(" ")
                val pipeIdx = input.indexOf('|')
                if (pipeIdx < 0) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /remember <title>|<content> — saves a memory with a title and content separated by a pipe.")
                }
                val title = input.substring(0, pipeIdx).trim()
                val content = input.substring(pipeIdx + 1).trim()
                if (title.isBlank() || content.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /remember <title>|<content> — both title and content are required.")
                }
                val result = runBlocking {
                    conversationLoop.handleRememberFromSlash(
                        title = title, content = content, category = "chat",
                        importance = 5, tags = emptyList(), state = state
                    )
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "recall" -> {
                val query = args.joinToString(" ")
                if (query.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /recall <query> — searches memories by keyword.")
                }
                val result = runBlocking {
                    conversationLoop.handleRecallFromSlash(query, state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "forget" -> {
                val title = args.joinToString(" ")
                if (title.isBlank()) {
                    return TwSlashResult(wasSlashCommand = true,
                        displayMessage = "Usage: /forget <title> — deletes a memory by title.")
                }
                val result = runBlocking { conversationLoop.handleForgetFromSlash(title, state) }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "insights" -> {
                val result = runBlocking {
                    conversationLoop.handleInsightsFromSlash(state)
                }
                return TwSlashResult(wasSlashCommand = true, displayMessage = result)
            }
            "help", "?" -> {
                return TwSlashResult(
                    wasSlashCommand = true,
                    displayMessage = """
                        |Twent Skills & Commands:
                        |
                        |Skill Management:
                        |  /skills          — List all available skills
                        |  /<skill-name>    — Load a skill (e.g. /android-development)
                        |  /loaded          — Show active skills
                        |  /unload <name>   — Unload a skill
                        |
                        |Memory:
                        |  /remember <title>|<content> — Save a memory
                        |  /recall <query>              — Search memories
                        |  /forget <title>              — Delete a memory
                        |  /insights                    — View session analytics
                        |
                        |Session Control:
                        |  /snapshot [name]              — Save conversation state
                        |  /rollback <id>                — Restore a snapshot
                        |  /branch [name]                — Branch the conversation
                        |  /btw <note>                   — Ephemeral side note
                        |  /steer <directive>            — Mid-flight steering directive
                        |  /queue <instruction>          — Queue next turn
                        |
                        |Modes:
                        |  /yolo [on|off]                — Skip danger confirmations
                        |  /fast [on|off]                — Fast/cheap model mode
                        |  /reasoning [on|off]           — Deep reasoning mode
                        |
                        |Persona:
                        |  /persona [list|switch <id>]   — Manage personas
                    """.trimMargin()
                )
            }
        }

        // Try to load as a skill (if not a built-in command)
        val catalog = getSkillsCatalog()
        val match = catalog.find {
            it.name.lowercase() == skillName ||
            it.aliases.any { a -> a.lowercase() == skillName }
        }

        return if (match != null) {
            val loaded = skillsManager.loadSkill(match.name)
            if (loaded != null) {
                addLoadedSkill(loaded) // updates StateFlow + brain state atomically
                AppLogger.d(TAG, "Loaded skill: ${loaded.displayName}")
                TwSlashResult(
                    wasSlashCommand = true,
                    skillLoaded = loaded.id,
                    displayMessage = buildSkillLoadedMessage(loaded),
                    // If the user typed "/brainstorm some question", the
                    // cleanedInput is "some question" — the part the AI
                    // should actually answer.
                    cleanedInput = args.joinToString(" ").takeIf { it.isNotBlank() }
                )
            } else {
                TwSlashResult(
                    wasSlashCommand = true,
                    displayMessage = "Failed to load skill: ${match.name}",
                    cleanedInput = args.joinToString(" ").takeIf { it.isNotBlank() }
                )
            }
        } else {
            TwSlashResult(
                wasSlashCommand = false,
                displayMessage = "Unknown command: $command\nType /skills to see available skills."
            )
        }
    }

    private fun buildSlashCommandHelp(catalog: List<TwSkillInfo>): String {
        val grouped = catalog.groupBy { it.category }
        val sb = StringBuilder()
        sb.appendLine("Available Skills (${catalog.size} total):")
        sb.appendLine()
        grouped.forEach { (cat, skills) ->
            sb.appendLine("── $cat ──")
            skills.forEach { s ->
                val aliases = if (s.aliases.isNotEmpty()) " (${s.aliases.joinToString(", ")})" else ""
                sb.appendLine("  /${s.name}$aliases")
                sb.appendLine("    ${s.description}")
            }
            sb.appendLine()
        }
        sb.appendLine("Usage: /<skill-name> to load. Loaded skills stay active for the session.")
        return sb.toString().trimEnd()
    }

    private fun buildSkillLoadedMessage(loaded: TwLoadedSkill): String {
        val keywords = if (loaded.triggerKeywords.isNotEmpty()) {
            "\nAuto-triggers on: ${loaded.triggerKeywords.joinToString(", ")}"
        } else ""
        return """
            |✓ Skill loaded: ${loaded.displayName}
            |${loaded.description}$keywords
            |
            |This skill is now active for your entire session.
            |Type /unload ${loaded.id} to remove it.
        """.trimMargin()
    }

    // ─── SKILL CATALOG (no IO — in-memory from TwSkillsManager) ────────────

    /**
     * Get the in-memory skill catalog. Fast, no disk IO.
     * hermes-agent equivalent: skill directory scan at boot.
     */
    fun getSkillsCatalog(): List<TwSkillInfo> {
        return skillsManager.getSkillsCatalog()
    }

    /**
     * Get the current set of loaded skills for this session.
     */
    fun getLoadedSkills(): List<TwLoadedSkill> {
        return _loadedSkills.value
    }

    /**
     * Add a skill to the loaded-skills list. Idempotent — case-insensitive
     * name match prevents duplicates. Updates both the StateFlow (for the UI
     * chip row) AND the brain state's `loadedSkills` (for the prompt builder).
     */
    fun addLoadedSkill(skill: TwLoadedSkill) {
        // StateFlow — atomic update, drives the UI
        val current = _loadedSkills.value
        if (current.any { it.name.equals(skill.name, ignoreCase = true) }) return
        _loadedSkills.value = current + skill
        // Brain state — used by the prompt builder for full content injection
        _brainState.value?.loadedSkills?.let { list ->
            if (list.none { it.name.equals(skill.name, ignoreCase = true) }) {
                list.add(skill)
            }
        }
    }

    /**
     * Remove a skill from the loaded-skills list by id (preferred) or name.
     * Used by the chip-row `×` button.
     */
    fun removeLoadedSkill(skillId: String) {
        _loadedSkills.value = _loadedSkills.value.filter { it.id != skillId }
        _brainState.value?.loadedSkills?.removeAll { it.id == skillId }
    }

    fun removeLoadedSkillByName(skillName: String) {
        val lower = skillName.lowercase()
        _loadedSkills.value = _loadedSkills.value.filter { !it.name.equals(lower, ignoreCase = true) }
        _brainState.value?.loadedSkills?.removeAll { it.name.equals(lower, ignoreCase = true) }
    }

    // ─── KEYWORD-BASED SKILLS PRELOAD ─────────────────────────────────────

    /**
     * Result of a keyword-based skills-preload pass.
     */
    data class AutoActivationResult(
        /** Skills that were newly auto-loaded for this turn. */
        val newlyLoaded: List<TwLoadedSkill>,
        /** Display-friendly summary for the user (e.g. toast text). */
        val summaryMessage: String?
    ) {
        val hasNew: Boolean get() = newlyLoaded.isNotEmpty()
    }

    /**
     * Keyword-based skills preload for the AI Agent in the AI Chat page.
     *
     * Scans the user's [userMessage] for any keyword/trigger declared in
     * the YAML frontmatter of installed SKILL.md files. Matching skills are
     * loaded into the current session's brain state (same path as `/skill-name`).
     *
     * - hermes-agent equivalent: progressive disclosure of relevant skills.
     * - Idempotent: already-loaded skills are skipped.
     * - Capped at 3 skills per call to avoid prompt bloat.
     *
     * Works even if [initialize] has not yet completed (first turn): the keyword
     * check + skill loading runs immediately, and loaded skills are attached to
     * the brain state as soon as it becomes available.
     *
     * Returns the freshly loaded skills and a human-readable summary.
     */
    fun autoActivateSkillsForMessage(userMessage: String): AutoActivationResult {
        if (userMessage.isBlank()) return AutoActivationResult(emptyList(), null)

        // If the brain state isn't initialized yet (e.g. first turn before
        // async initialize(chatId) completes), create a minimal one so the
        // loaded skills are still attached and injected into the system prompt.
        val state = _brainState.value ?: run {
            val newState = TwBrainState(chatId = "auto-activate")
            _brainState.value = newState
            newState
        }
        val alreadyLoadedNames = (_loadedSkills.value.map { it.name } + state.loadedSkills.map { it.name }).toSet()

        val matches = skillsManager.checkAutoActivation(
            userMessage = userMessage,
            loadedSkillNames = alreadyLoadedNames,
            maxResults = 3
        )
        if (matches.isEmpty()) return AutoActivationResult(emptyList(), null)

        val newlyLoaded = mutableListOf<TwLoadedSkill>()
        for (info in matches) {
            val loaded = skillsManager.loadSkill(info.name) ?: continue
            // De-dup against both the in-memory list and the brain state
            val already = newlyLoaded.any { it.name.equals(loaded.name, ignoreCase = true) } ||
                state.loadedSkills.any { it.name.equals(loaded.name, ignoreCase = true) }
            if (already) continue
            // Attach via the canonical helper — updates StateFlow + brain state
            addLoadedSkill(loaded)
            newlyLoaded.add(loaded)
            AppLogger.d(TAG, "Auto-activated skill: ${loaded.displayName} (triggered by user message)")
        }

        if (newlyLoaded.isEmpty()) return AutoActivationResult(emptyList(), null)

        val summary = buildString {
            append("✨ Auto-loaded skill")
            if (newlyLoaded.size > 1) append("s")
            append(": ")
            append(newlyLoaded.joinToString(", ") { it.displayName })
        }
        return AutoActivationResult(newlyLoaded, summary)
    }

    /**
     * Set conversation history for snapshot/branch capture.
     * Called by ChatViewModel before sending a user message.
     */
    fun setConversationHistory(history: List<Pair<String, String>>) {
        _brainState.value?.let { state ->
            state.conversationHistory = history
        }
    }

    /**
     * Called when the chat session ends.
     *
     * Triggers:
     * 1. Save session insights (tokens, tool calls, session count)
     * 2. AUTO-REMEMBER: makes a FRESH LLM API call (same model as CHAT config,
     *    but a completely new context) to extract structured memories from the
     *    conversation and save them to the agent's permanent memory.
     *
     * Call this from ChatViewModel.onCleared() or whenever the chat closes.
     */
    suspend fun onConversationEnd() {
        val state = _brainState.value ?: return
        // Task 6: ingest conversation turns (ephemeral → ledger) BEFORE digestion
        try {
            val ingestion = com.twent.api.chat.brain.TwIngestionService.getInstance(context)
            for ((role, content) in state.conversationHistory) {
                if (content.isNotBlank()) ingestion.onConversationTurn(role, content.take(2000))
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Ingestion onConversationEnd failed: ${e.message}")
        }
        conversationLoop.onConversationEnd(state)
    }

    /**
     * Consume the next queued turn (/queue) and return its content.
     * Called by ChatViewModel at the start of each user message send.
     */
    fun consumeQueuedTurn(): String? {
        return _brainState.value?.consumeQueuedTurn()
    }

    /**
     * Get the configured provider for a specific auxiliary task type.
     * Falls back to main provider if no auxiliary routing is configured.
     */
    fun getRoutedProvider(taskType: TwAuxiliaryTaskType): String {
        return _brainState.value?.modelRouter?.getProvider(taskType) ?: ""
    }

    /**
     * Get the configured model for a specific auxiliary task type.
     * Falls back to main model if no auxiliary routing is configured.
     */
    fun getRoutedModel(taskType: TwAuxiliaryTaskType): String {
        return _brainState.value?.modelRouter?.getModel(taskType) ?: ""
    }

    /**
     * Set the model router configuration for this session.
     * Allows configuring different models for different task types.
     */
    fun setModelRouter(router: TwModelRouter) {
        _brainState.value?.let { state ->
            _brainState.value = state.copy(modelRouter = router)
        }
    }

    // ─── FILESYSTEM ROLLBACK

    /**
     * Snapshot a file before the AI modifies it.
     * Call this from the ChatViewModel before file writes.
     */
    suspend fun snapshotFileBeforeWrite(filePath: String, currentContent: String) {
        val state = _brainState.value ?: return
        conversationLoop.snapshotFileBeforeWrite(filePath, currentContent, state)
    }

    /**
     * Get the original content of a file before the AI modified it.
     * Returns null if no snapshot exists for this file.
     */
    suspend fun getFileSnapshot(filePath: String): String? {
        val state = _brainState.value ?: return null
        return conversationLoop.restoreFileFromSnapshot(filePath, state)
    }

    /**
     * Get all tracked file snapshots (path -> original content).
     */
    suspend fun getAllFileSnapshots(): List<Pair<String, String>> {
        val state = _brainState.value ?: return emptyList()
        return conversationLoop.rollbackAllFiles(state)
    }

    // ─── PERSONA MANAGEMENT ────────────────────────────────────────────────

    /**
     * hermes-agent's /personality equivalent.
     * Lists or switches active persona.
     */
    fun getPersonaList(): List<TwPersona> {
        return runBlocking { memoryManager.listPersonas() }
    }

    /**
     * hermes-agent's /personality <name> equivalent.
     */
    fun switchPersona(personaId: String): Boolean {
        val state = _brainState.value ?: return false
        val personas = runBlocking { memoryManager.listPersonas() }
        val found = personas.find { it.id == personaId } ?: return false
        state.memory = state.memory.copy(personaId = found.id)
        return true
    }

    // ─── TOOL HANDLING ────────────────────────────────────────────────────

    /**
     * Check if a tool is a brain tool.
     * Used by ChatViewModel to decide whether to intercept.
     */
    fun isBrainTool(toolName: String): Boolean {
        return conversationLoop.isBrainTool(toolName)
    }

    /**
     * Handle a brain tool call.
     * Returns ToolResultData for brain tools, null for normal tools.
     * Called by ChatViewModel/EnhancedAIService during the tool loop.
     */
    suspend fun handleBrainTool(
        toolName: String,
        parameters: Map<String, String>
    ): ToolResult? {
        val state = _brainState.value ?: return null
        return conversationLoop.handleBrainTool(toolName, parameters, state)
    }

    /**
     * Create a brain tool executor for EnhancedAIService.
     * The executor wraps handleBrainTool as a ToolExecutor-compatible object.
     * Uses runBlocking since ToolExecutor.invoke() is not suspend.
     */
    fun createToolExecutor(): ToolExecutor = object : ToolExecutor {
        override fun invoke(tool: AITool): ToolResult {
            val state = _brainState.value ?: return ToolResult(
                toolName = tool.name, success = false,
                result = StringResultData(""), error = "Brain not initialized"
            )
            // Extract name and params from AITool
            val toolName = tool.name
            val params = tool.parameters.associate { it.name to (it.value ?: "") }
            return runBlocking {
                conversationLoop.handleBrainTool(toolName, params, state)
                    ?: ToolResult(
                        toolName = tool.name, success = false,
                        result = StringResultData(""), error = "Unknown brain tool: $toolName"
                    )
            }
        }
    }

    /**
     * Track a tool call for insights.
     * Called after EVERY tool execution (brain or normal).
     */
    suspend fun trackToolCall(toolName: String) {
        val state = _brainState.value ?: return
        conversationLoop.afterToolCall(toolName, state)
    }

    /**
     * Check if iteration budget is exhausted.
     * Called during the tool loop to prevent infinite loops.
     */
    fun isIterationBudgetExhausted(): Boolean {
        val state = _brainState.value ?: return false
        return !state.consumeIteration()
    }

    // ─── PUBLIC TOOL REGISTRATION ─────────────────────────────────────────
    // Registers all brain tools with the AIToolHandler.
    // This makes them available to the AI just like any other tool.
    // Call this ONCE when the AI Chat page loads.
    //
    // INTEGRATION: Call from ChatViewModel.init() or wherever you init the brain.
    /**
     * Register all brain tools with the AIToolHandler.
     * This makes them appear in the system prompt and be executable by the AI.
     *
     * Call this once when initializing the AI Chat page brain.
     *
     * @param handler The AIToolHandler from the ChatViewModel (call: AIToolHandler.getInstance(context))
     */
    fun registerBrainTools(handler: com.twent.core.tools.AIToolHandler) {
        // Use the (AITool) -> ToolResult lambda overload of registerTool
        // to avoid ToolExecutor interface type inference issues
        val brainToolNames = listOf(
            "tw_remember", "tw_recall", "tw_forget", "tw_insights",
            "tw_forget_user", "tw_learn_user",
            "tw_maintain",
            "tw_supersede", "tw_dependents", "tw_belief", "tw_purge",
            "tw_watch_add", "tw_watch_list", "tw_watch_fire", "tw_gate_history",
            "tw_snapshot", "tw_rollback", "tw_branch", "tw_persona", "tw_btw", "tw_steer", "tw_queue", "tw_yolo", "tw_fast", "tw_reasoning"
        )
        brainToolNames.forEach { name ->
            handler.registerTool(
                name = name,
                dangerCheck = { false },
                descriptionGenerator = { tool: com.twent.data.model.AITool ->
                    getBrainToolDescription(name)
                },
                executor = { tool: com.twent.data.model.AITool ->
                    val toolName = tool.name
                    val parameters = tool.parameters.associate { p -> p.name to (p.value ?: "") }
                    var result: com.twent.data.model.ToolResult? = null
                    kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                        result = conversationLoop.handleBrainTool(toolName, parameters, _brainState.value ?: return@runBlocking)
                    }
                    result ?: com.twent.data.model.ToolResult(
                        toolName = toolName,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "Brain not initialized"
                    )
                }
            )
        }
        com.twent.util.AppLogger.d(TAG, "Registered ${brainToolNames.size} brain tools")
    }

    private fun getBrainToolDescription(name: String): String {
        return when (name) {
            "tw_remember" -> "Save a memory for the AI to recall in future sessions. Parameters: title (str, required), content (str, required), category (str, optional, default: general), importance (float 0.0-1.0 or int 1-10, optional, default: 5), tags (str, comma-separated, optional), entities (str, comma-separated, optional)."
            "tw_recall" -> "Search and recall memories from previous sessions. Parameters: query (str, required) - what to search for, limit (int, optional, default: 5) - max results."
            "tw_forget" -> "Delete a memory. Parameters: title (str) or id (str) of the memory to forget."
            "tw_insights" -> "View cross-session analytics: tokens used, tools called, stalled sessions, top tools."
            "tw_forget_user" -> "Remove user knowledge. Parameters: key (str) - the fact to remove."
            "tw_learn_user" -> "Learn a fact about the user. Parameters: fact (str) - what to remember."
            "tw_maintain" -> "Force-run memory maintenance: recompute decay scores, consolidate stale entries into insights, compact storage. No parameters needed."
            "tw_supersede" -> "Supersede old belief with new (belief is projection). Params: old_title (required), new_title (required), new_content (required), category?, importance?, tags?. Marks dependents stale."
            "tw_dependents" -> "LIST DEPENDENTS: find memories transitively compiled from root. Params: id or title or query (required). Ghost-inference check."
            "tw_belief" -> "Belief projection: ranked by importance×decayScore where supersededBy==null. Params: topK? (default 15)."
            "tw_purge" -> "PURGE PAYLOAD: destroy raw bytes keep digest+provenance. Params: id or title or memoryId (required)."
            "tw_watch_add" -> "Add durable Watch. Params: title (required), description?, predicate? (default title), silence_after_ms? (silence watch), priority? (1-10), tags? (csv)."
            "tw_watch_list" -> "List all watches with predicate/silenceWindow/priority/status. No params."
            "tw_watch_fire" -> "Evaluate watches against ledger — shows MATCH vs SILENCE fires. No params."
            "tw_gate_history" -> "Auditable gate history (ACT/ASK/DEFER/SILENCE). Params: hours? (default 24)."
            "tw_snapshot" -> "Save conversation snapshot. Params: name? (optional)."
            "tw_rollback" -> "Restore a snapshot. Params: snapshot_id (required)."
            "tw_branch" -> "Fork conversation branch. Params: name? (optional)."
            "tw_persona" -> "List/switch persona. Params: action? (list or persona id)."
            "tw_btw" -> "Add ephemeral side note for this session. Params: note (required)."
            "tw_steer" -> "Mid-flight steering directive. Params: directive (required)."
            "tw_queue" -> "Queue next turn content. Params: content (required)."
            "tw_yolo" -> "Toggle dangerous command approval skip. Params: enable? (on/off)."
            "tw_fast" -> "Toggle fast mode. Params: enable? (on/off)."
            "tw_reasoning" -> "Toggle reasoning effort. Params: enable? (on/off/high/medium/low)."
            else -> "Unknown brain tool: $name"
        }
    }

    // ─── SLASH COMMAND AUTOCOMPLETE ─────────────────────────────────────────────

    /**
     * A suggestion for slash command autocomplete.
     */
    data class SlashSuggestion(
        val command: String,       // e.g., "/android-development" or "/persona switch"
        val description: String,   // e.g., "Android/Kotlin development guides"
        val type: SuggestionType
    )

    enum class SuggestionType {
        BUILTIN,    // /help, /snapshot, etc.
        SKILL,      // /android-development
        PERSONA     // /persona switch
    }

    /**
     * Get all available slash command suggestions for autocomplete.
     * Returns built-in commands + skills. Personas are loaded via callback for async.
     *
     * @param filter Text to filter suggestions (case-insensitive, matches command or description)
     * @param onPersonasLoaded Callback to load personas asynchronously (optional)
     */
    fun getSlashSuggestions(filter: String = "", onPersonasLoaded: ((List<SlashSuggestion>) -> Unit)? = null): List<SlashSuggestion> {
        val suggestions = mutableListOf<SlashSuggestion>()
        val filterLower = filter.lowercase().removePrefix("/")

        // Built-in commands
        val builtins = listOf(
            SlashSuggestion("/help", "Show available commands", SuggestionType.BUILTIN),
            SlashSuggestion("/skills", "List all available skills", SuggestionType.BUILTIN),
            SlashSuggestion("/snapshot", "Save conversation snapshot", SuggestionType.BUILTIN),
            SlashSuggestion("/rollback", "Restore a snapshot", SuggestionType.BUILTIN),
            SlashSuggestion("/branch", "Fork conversation branch", SuggestionType.BUILTIN),
            SlashSuggestion("/btw", "Add ephemeral side note", SuggestionType.BUILTIN),
            SlashSuggestion("/steer", "Mid-flight steering directive", SuggestionType.BUILTIN),
            SlashSuggestion("/queue", "Queue next turn", SuggestionType.BUILTIN),
            SlashSuggestion("/yolo", "Skip dangerous command approval", SuggestionType.BUILTIN),
            SlashSuggestion("/fast", "Toggle fast mode", SuggestionType.BUILTIN),
            SlashSuggestion("/reasoning", "Toggle reasoning effort", SuggestionType.BUILTIN),
            SlashSuggestion("/persona switch", "Switch AI persona", SuggestionType.PERSONA),
            SlashSuggestion("/persona list", "List available personas", SuggestionType.PERSONA),
            SlashSuggestion("/loaded", "Show loaded skills", SuggestionType.BUILTIN),
            SlashSuggestion("/unload", "Unload a skill", SuggestionType.BUILTIN),
            SlashSuggestion("/remember", "Save memory", SuggestionType.BUILTIN),
            SlashSuggestion("/recall", "Search memories", SuggestionType.BUILTIN),
            SlashSuggestion("/forget", "Delete memory", SuggestionType.BUILTIN),
            SlashSuggestion("/insights", "View usage analytics", SuggestionType.BUILTIN)
        )

        // Filter built-ins
        suggestions.addAll(builtins.filter {
            it.command.lowercase().contains(filterLower) ||
            it.description.lowercase().contains(filterLower)
        })

        // Add skills as /skill-name
        val skills = getSkillsCatalog()
        suggestions.addAll(skills.map { skill ->
            SlashSuggestion(
                command = "/${skill.name}",
                description = skill.description,
                type = SuggestionType.SKILL
            )
        }.filter {
            it.command.lowercase().contains(filterLower) ||
            it.description.lowercase().contains(filterLower)
        })

        // Sort: builtins first, then skills, then personas
        return suggestions.sortedWith(compareBy(
            { it.type.ordinal },
            { it.command }
        ))
    }
}
