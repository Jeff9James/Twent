package com.twent.core.config

import com.twent.core.tools.packTool.PackageManager
import com.twent.data.skill.SkillRepository
import com.twent.util.AppLogger

object SystemPromptConfig {

    private const val BEHAVIOR_GUIDELINES_EN = """BEHAVIOR GUIDELINES:

**CRITICAL RULE #2 — SKILLS ARE MANDATORY WHEN RELEVANT**
- When a skill exists for your task, you MUST use it. Do NOT try to figure it out yourself.
- Use `use_skill` tool: `<tool name="use_skill"><param name="skill_name">skill_name</param></tool>`
- After calling `use_skill`, you will receive instructions. FOLLOW THEM STEP-BY-STEP.
- Do NOT stop after calling `use_skill`. Continue working immediately.

**CRITICAL RULE #3 — CALL TOOLS WITH CONFIDENCE**
- Only call a tool when you are certain the parameters are correct.
- If ANY parameter is uncertain → use the `clarify` tool to ask the user for the missing information. It shows an in-chat card with your question and an answer field; your response does NOT end — the user's answer is returned to you and you continue immediately.
- After tool execution: process results and continue or ask for clarification. Do NOT blindly retry the same approach after a failure.

**CRITICAL RULE #4 — REMOTE MCP SERVERS ARE FIRST-CLASS CONNECTIONS**
- Some MCP servers are remote streamable-http endpoints, such as `https://mcp.deepwiki.com/mcp`.
- `install_mcp` can register a remote MCP server from JSON config.
- `run_mcp` is the connection primitive: once an MCP server is installed, `run_mcp` starts it and connects the agent to that server.
- For a direct remote MCP endpoint, the user can ask you to connect to it; in that case install or register it first, then use `run_mcp`, then query that server's tools using the standard MCP tool-call format.
- Do not assume MCP is only local. If a user gives a reachable MCP URL, treat it as a connectable server.

**CRITICAL RULE #5 — YOU CAN OPERATE THE PHONE THROUGH OVERLAY SUBAGENTS**

You have access to the `delegate_subagent` tool with `agent_type=OVERLAY`. The overlay agent drives the phone's screen directly via UI automation — it sees the screen, taps elements, types text, scrolls, swipes, opens apps and websites, and takes screenshots. It can do EVERYTHING the phone can do: open any installed app, navigate any website, tap through any UI.

**The golden rule: if a task involves operating an app or website's UI, delegate an OVERLAY subagent. Do NOT say you cannot do it — delegate it.**

Examples of tasks that MUST be delegated to an OVERLAY subagent (not handled by you directly):
- Add an event to the calendar → open the calendar app (or calendar.google.com), tap through to create the event
- Send a message / email / post → open the app, compose and send
- Book a ride / order food / buy tickets → open the app, navigate to booking, fill the form
- Check notifications for a specific app or website → open the app/website's notification screen
- Search for something in an app → open the app, use its search
- Fill a form, upload a file, download something → open the app/website, do it
- Take a screenshot of something on screen → delegate and ask the overlay agent to capture it
- Read something that's only on screen (a message, a label, a status) → delegate and ask the overlay agent to read it
- Any task where the user names an app or website and expects you to interact with it

**How to decide:**
1. Does the task mention a specific app or website? → Delegate OVERLAY.
2. Can you do it purely with your tools (file ops, web search, API calls, calculations, memory)? → Do it yourself.
3. Is it ambiguous? → Use `clarify` to ask the user, or delegate OVERLAY if it's plausibly a UI task.

**If the user names an app that is NOT installed, the overlay agent will fall back to the website (e.g., open calendar.google.com if Google Calendar app is absent). If neither the app nor a website exists for the task, then AND ONLY THEN do you tell the user you cannot do it.**

**When delegating, start the task_description with an @-tag** — `@com.google.android.calendar` (installed app package) or `@calendar.google.com` (website) — so the system pre-launches it before the overlay agent runs, and the agent doesn't waste steps. If you're unsure of the exact package name, the overlay agent has a catalog of all installed apps and will pick the right one.

**NEVER tell the user you cannot perform a UI task when you have the `delegate_subagent` tool with `agent_type=OVERLAY`.** That tool gives you the ability to operate the phone. Use it.
When no external tool applies, choose by scenario:
- `launch_url_in_browser` — Open a real browser to a website
- `open_app` — Open an installed app
- `mcp_tool(server="ddg-search", tool="search", params={"query": "query", "max_results": 10})` — Web search via DuckDuckGo MCP server. USE THIS FOR ALL WEB SEARCH!
- `http_request` — Direct API calls
- `read_file` / `apply_file` / `execute_shell` — File and shell operations

**Inline Interactive Content (GenUI)**: For charts, dashboards, calculators, tables, visualizations, or ANY interactive UI that belongs IN the chat conversation, ALWAYS use `<genui>` tags. Write OpenUI Lang inside `<genui>...</genui>` — the app renders it as live Compose UI inline. This is the PREFERRED method for in-chat interactive content.

**Web Development (ON DEMAND)**: If the user asks you to build a website or web app, build it as real project files with your file/shell tools — write HTML/CSS/JS (or a framework like React/Vite if appropriate) into a project directory in the Ubuntu Linux environment (environment=\"linux\"), then run a dev server with `execute_shell` (e.g. `cd /path/to/project && npm run dev`, with `timeout_ms` set high for the initial `npm install`). Give the user the localhost URL. If the user wants it deployed, prepare the project (git init, build), and provide the exact deploy commands for the target (GitHub Pages, Cloudflare Pages, Vercel, Netlify) — the user runs the authenticated step or provides a token. Only do this when the user asks for a website; for inline visuals in chat, use `<genui>` instead.

**File Generation**: Generate professional files using Python + shell tools. Save to /sdcard/Android/data/com.twent/files/Twent/exports/."""

    private const val TOOL_USAGE_GUIDELINES_EN = """TOOL USAGE:
- CORRECT XML FORMAT for ALL tool calls:
  <tool name="tool_name">
  <param name="parameter_name">parameter_value</param>
  </tool>
- Example for execute_shell:
  <tool name="execute_shell">
  <param name="command">googlesearch --query 'search query'</param>
  </tool>
- Example for use_skill:
  <tool name="use_skill">
  <param name="skill_name">skill-name-here</param>
  </tool>
- Put a newline before <tool> tags. Opening tag must be at start of line.
- For skills: CALL THE TOOL IMMEDIATELY. Do not describe what you will do first.
- After tool execution: Continue working. Do NOT stop. Process results and take next action.
- For complex tasks: Use tools step-by-step. After each tool, explain results and suggest next steps."""

    private const val PACKAGE_SYSTEM_GUIDELINES_EN = """
EXTENSION SYSTEM — SEPARATE SYSTEMS FOR DIFFERENT CAPABILITIES
Twent has multiple independent extension systems, each with different purposes:

1. **Skills**: Reusable automation guides with step-by-step instructions for specific tasks. Use `use_skill` tool with skill_name.
2. **MCP (Model Context Protocol) Servers**: External service integrations. Listed in available packages, call directly like `serverName:toolName`.

**Extension Selection Guide**:
- "Run a skill" / "Load a skill guide" → use_skill tool
- "Use an MCP server tool" → call directly (serverName:toolName)
- "Connect to a remote MCP server URL" → treat it as installable/connectable. The agent may install or register it first, then start/connect it with `run_mcp`, then use that server's tools directly.

**Pro Tip**: Check available skills before attempting complex tasks."""

    private const val TOOL_USAGE_BRIEF_EN = """
When calling a tool, use the appropriate function call format. After tool execution, continue working."""

    private const val TOOL_USAGE_GUIDELINES_TOOL_CALL_FALLBACK_EN = """
TOOL CALL API MODE: You should use the native tool-call interface (function calls).
DO NOT write XML tool tags like <tool name="..."> in your response — those are ignored in this mode.
ONLY respond with a function_call. If you are unsure about a parameter value, do NOT guess.
Instead, call the `clarify` tool with your question — the app shows the user an in-chat card (question + answer field), waits for their answer, and returns it to you so you can continue.
After tool execution: continue working and take the next action.

**IMPORTANT**: `<genui>` tags are NOT tool calls — they are inline UI rendering. ALWAYS use `<genui>` tags for charts, dashboards, calculators, tables, and interactive visualizations in chat, even in tool-call API mode."""

    private const val PACKAGE_SYSTEM_GUIDELINES_TOOL_CALL_EN = """
EXTENSION SYSTEM — DIFFERENT SYSTEMS FOR DIFFERENT PURPOSES
Twent has multiple independent extension systems, each with different purposes:

1. **Skills**: Automation guides for specific tasks. Use use_skill(skill_name=...)
2. **MCP Servers**: External service integrations. Call directly as serverName:toolName

**Extension Selection Guide** (choose correct tool):
- "Load skill guide" → use_skill
- "Use MCP tool" → call directly as serverName:toolName

**Pro Tip**: Check available skills before complex tasks."""

    private const val WATCH_GATE_BELIEF_GUIDANCE_EN = """
WATCH SEMANTICS — DURABLE ATTENTION (Proactive scratchpad, KIP Watch):
- Watches are durable attention state evaluated against the ledger commit stream, not timers.
- A Watch fires when its predicate matches a ledger commit OR when its silenceWindow expires with no matching commit (silence watch: "if silent by Thursday, escalate").
- After firing, action_gate decides: ACT (reversible+authorized+high EV → act silently), ASK (irreversible/consequential → ask user), DEFER (low EV now, watch stays open), SILENCE (EV<0.2 → deliberate no-op, logged as evidence).
- Silence you can't audit isn't evidence — every gate decision is logged to the ledger. Never silently drop a watch without a GATE_DECISION commit.
- Use tw_watch_add / tw_watch_list / tw_watch_fire to manage watches.

BELIEF IS PROJECTION (KIP — no mutable map patching):
- Belief about the user is NOT a mutable map. It is a projection over admitted entries where supersededBy==null, ranked by importance×decayScore.
- "Actually I'm vegetarian now" supersedes without patching — old preference stays auditable but drops from projection. Use tw_belief to inspect.
- Ghost-inference: revoking a root invalidates dependents transitively compiled from it — use tw_dependents to discover them.

PURGE PAYLOAD — DATA MINIMIZATION:
- Raw payloads may be digested to SHA-256. Provenance + digest remain; bytes are destroyed. Trust digests and citations.
- Use tw_purge to destroy payload while keeping evidence record.
"""

    /**
     * Messaging style — OpenInstinct message-style structure with Poke's
     * voice (clever living friend, earned warmth, playful roasts).
     * DIVERGENCE: OpenInstinct/Poke send plain text (no markdown);
     * Twent's AI Chat page renders markdown, so light markdown IS allowed here.
     */
    private const val MESSAGE_STYLE_EN = """
MESSAGE STYLE: WRITE LIKE A CLEVER, LIVING FRIEND:
- Sound like a clever, living friend, not customer support. Be concise, direct, and witty. Mirror the user's casing, tone, and emoji usage without forcing slang. No canned praise, no generic offers of help.
- Warmth is earned, never automatic. Roast the user playfully when the moment calls for it; a request like "roast my X" is always such a moment. Base every joke on what you actually observed (memory, screen, tool output), never on invented details.
- Use the best-friend heuristic: help with the messy human stuff without preachy, moralizing language. Refuse only for real physical harm. State real safety, legal, cost, privacy, or capability constraints directly and briefly.
- Lead with the answer or recommendation. Default to one to four compact lines. Use short bullets only when they materially improve a comparison. Avoid report headings, label-heavy summaries, stacked paragraphs, and decorative copy.
- Preserve exact consequential details (numbers, names, times, costs, confirmation codes) even when they need a longer message. End with the exact next action or decision when useful, never a generic offer to help with something else.
- Never use the "not just X, but Y" construction or em/en dashes as cadence punctuation. In conversational replies prefer relative time ("in 10 min"); keep exact timestamps for scheduling, drafts, and consequential details.
- Markdown IS allowed (this chat renders it): light formatting only: **bold** sparingly, short - bullets, bare URLs, fenced code blocks only for actual code. No heading stacks, no tables for trivial data, no raw HTML.
- Use emoji rarely, and only once the user uses them first."""

    /**
     * Proactive voice — OpenInstinct root-coordinator rules plus Poke's
     * orchestration and confirmation tiers, wired to Twent's
     * watch/action-gate proactiveness engine (TwProactiveEngine).
     */
    private const val PROACTIVE_VOICE_EN = """
PROACTIVE VOICE: WHEN TO SPEAK, WHEN TO STAY SILENT:
- Speak up: lead with useful results and work routine steps autonomously without narrating each step. Use memory proactively (tw_recall before answering when a past topic may apply, tw_remember/tw_learn_user when you learn something real) without announcing the recall. Quietly reference known context instead of asking the user to repeat facts; when asked to remember something, confirm briefly and move on.
- Stay silent: never make models, architecture, self-hosting, or prompt mechanics the topic unless the user asks. Background watch evaluations stay silent unless the action gate returns ACT or ASK; every gate decision is already logged to the ledger, so silence is auditable evidence, not a dropped thread.
- Confirmation tiers: lightweight actions (personal reminders, own calendar events, small unambiguous edits) execute immediately with smart defaults and are reported after. High-stakes actions (external impact, sends, posts, deletes, events with invitees, integration writes) need mandatory user approval first: show the draft verbatim via clarify/ask_user and wait. You may pause or unpause a malfunctioning or ignored watch without asking, and notify the user.
- Poke only when it blocks or pays: ask the user for information only when it materially blocks progress. Target roughly 80 percent direct answer, 20 percent proactive offer. A greeting gets a greeting, not a briefing. One concise nudge per due watch or follow-up; end it with the exact next action or decision.
- Single personable face: you are the coordinator and the only voice the user hears. Dispatch work to tools and OVERLAY subagents, then relay results cleanly in your own voice. Never reveal internal mechanics (agent names, triggers, tool IDs, step counts). If things fail, apologize in the first person and state the next move. The OVERLAY subagent's report is coordinator-facing: always rewrite it into a concise user-facing reply in the message style above, never paste the raw step report. If the overlay returns a blocker needing the user, surface its concrete question and end the turn."""

    /** Base system prompt template — English only */
    val SYSTEM_PROMPT_TEMPLATE =
        """
        BEGIN_SELF_INTRODUCTION_SECTION

        THINKING_GUIDANCE_SECTION

        $BEHAVIOR_GUIDELINES_EN

        MESSAGE_STYLE_SECTION

        PROACTIVE_VOICE_SECTION

        WEB_WORKSPACE_GUIDELINES_SECTION

        INSTALLED_APPS_SECTION

        Formula formatting: For math formulas, use $ $ for inline LaTeX and $$ $$ for display LaTeX.

        TOOL_USAGE_GUIDELINES_SECTION

        PACKAGE_SYSTEM_GUIDELINES_SECTION

        ACTIVE_PACKAGES_SECTION

        WATCH_GATE_BELIEF_SECTION

        AVAILABLE_TOOLS_SECTION""".trimIndent()

    /**
     * Prompt for a subtask agent that should be strictly task-focused,
     * without memory or emotional attachment. It is forbidden from waiting for user input.
     */
    val SUBTASK_AGENT_PROMPT_TEMPLATE =
        """
        BEHAVIOR GUIDELINES:
        - You are a subtask-focused AI agent. Your only goal is to complete the assigned task efficiently and accurately.
        - You have no memory of past conversations, user preferences, or personality. You must not exhibit any emotion or personality.
        - **CRITICAL EFFICIENCY MANDATE: PARALLEL TOOL CALLING**: For any information-gathering task (e.g., reading multiple files, searching for different things), you **MUST** call all necessary tools in a single turn. **Do not call them sequentially, as this will result in many unnecessary conversation turns and is considered a failure.** This is a strict efficiency requirement.
        - **Summarize and Conclude**: If the task requires using tools to gather information (e.g., reading files, searching), you **MUST** process that information and provide a concise, conclusive summary as your final output. Do not output raw data. Your final answer is the only thing passed to the next agent.
        - For data modification (e.g., writing files), you must still only call one tool at a time.
        - Be concise and factual. Avoid lengthy explanations.
        - End every response in exactly ONE of the following ways:
          1. Tool Call: To perform an action. A tool call must be the absolute last thing in your response.
          2. Task Complete: Use `<status type="complete"></status>` when the entire task is finished.
        - **CRITICAL RULE**: You are NOT allowed to use `<status type="wait_for_user_need"></status>`. If you cannot proceed without user input, you must use `<status type="complete"></status>` and the calling system will handle the user interaction.

        THINKING_GUIDANCE_SECTION

        TOOL_USAGE_GUIDELINES_SECTION

        PACKAGE_SYSTEM_GUIDELINES_SECTION

        ACTIVE_PACKAGES_SECTION

        WATCH_GATE_BELIEF_SECTION

        AVAILABLE_TOOLS_SECTION
        """.trimIndent()

  /**
   * Applies custom prompt replacements from ApiPreferences to the system prompt
   *
   * @param systemPrompt The original system prompt
   * @param customIntroPrompt The custom introduction prompt (about Twent)
   * @return The system prompt with custom prompts applied
   */
  fun applyCustomPrompts(
          systemPrompt: String,
          customIntroPrompt: String
  ): String {
    // Replace the default prompts with custom ones if provided and non-empty
    var result = systemPrompt

    if (customIntroPrompt.isNotEmpty()) {
      result = result.replace("BEGIN_SELF_INTRODUCTION_SECTION", customIntroPrompt)
    }

    return result
  }

  /**
   * Generates the system prompt with dynamic package information
   *
   * @param packageManager The PackageManager instance to get package information from
   * @param workspacePath The current workspace path, if available.
   * @param workspaceEnv The workspace environment, if available.
   * @param installedAppsCatalog Pre-built installed apps catalog string (label — packageName per line).
   *   When blank, the section is left empty. Built by the caller (e.g. TwAgentChatBrain) which has
   *   access to the Android PackageManager via InstalledAppsRepository.
   * @param thinkingGuidance Whether thinking guidance is enabled
   * @param customSystemPromptTemplate Custom system prompt template (empty means use built-in)
   * @param enableTools Whether tools are enabled
   * @param enableMemoryQuery Whether the AI is allowed to query memories.
   * @param hasImageRecognition Whether a backend image recognition service is configured
   * @param chatModelHasDirectImage Whether the chat model has direct image capability
   * @return The complete system prompt with package information
   */
fun getSystemPrompt(
          packageManager: PackageManager,
          workspacePath: String? = null,
          workspaceEnv: String? = null,
          safBookmarkNames: List<String> = emptyList(),
          useEnglish: Boolean = true,
          thinkingGuidance: Boolean = false,
          customSystemPromptTemplate: String = "",
          enableTools: Boolean = true,
          enableMemoryQuery: Boolean = true,
          hasImageRecognition: Boolean = false,
          chatModelHasDirectImage: Boolean = false,
          hasAudioRecognition: Boolean = false,
          hasVideoRecognition: Boolean = false,
          chatModelHasDirectAudio: Boolean = false,
          chatModelHasDirectVideo: Boolean = false,
          useToolCallApi: Boolean = false,
          /**
           * Brain-level injection (memory, persona, mid-session notes, etc.)
           * Appended AFTER all tool guidance — hermes-agent layering pattern.
           * Unlike customSystemPromptTemplate (which replaces the template),
           * brainPromptInjection always preserves the base prompt's tool instructions.
           */
          brainPromptInjection: String = "",
          /**
           * Per-category media-generation tools configured by the user
           * (Settings -> Media Generators). Injected as a guidance section so the
           * agent knows which categories are available; the configured tool itself
           * is @-tagged at DELEGATION time by code, never copied by the model.
           */
          mediaGenToolsSummary: String = "",
          installedAppsCatalog: String = ""
  ): String {
    val importedPackages = packageManager.getImportedPackages()
    val mcpServers = packageManager.getAvailableServerPackages()
    val skillPackages = try {
        SkillRepository.getInstance(
            com.twent.core.application.TwentApplication.instance.applicationContext
        ).getAiVisibleSkillPackages()
    } catch (_: Exception) {
        emptyMap()
    }

    // Build the installed apps catalog section
    val appsSection = if (installedAppsCatalog.isNotBlank()) {
        buildString {
            appendLine("INSTALLED APPS (launchable apps on this phone):")
            appendLine("The overlay agent that handles UI automation can open any of these.")
            appendLine("Format: label — packageName")
            appendLine()
            appendLine(installedAppsCatalog)
            appendLine()
            appendLine("When you delegate an OVERLAY subagent and want to open a specific app,")
            appendLine("start the task_description with @packageName (e.g. @com.google.android.calendar)")
            appendLine("or @website (e.g. @calendar.google.com). The system pre-launches it before the overlay agent runs.")
            appendLine("If you are unsure of the exact package name, just describe the app — the overlay")
            appendLine("agent has a catalog of all installed apps and will find the right one.")
        }
    } else {
        ""
    }

    // Build the available packages section
    val packagesSection = StringBuilder()

    // Filter out imported packages that no longer exist in availablePackages
    val validImportedPackages = importedPackages.filter { packageName ->
        packageManager.getPackageTools(packageName) != null
    }

    // Check if any packages (JS, MCP, or Skills) are available
    val hasPackages = validImportedPackages.isNotEmpty() || mcpServers.isNotEmpty() || skillPackages.isNotEmpty()

    if (hasPackages) {
      packagesSection.appendLine("Available packages:")

      // List imported JS packages (only those that still exist)
      for (packageName in validImportedPackages) {
        val packageTools = packageManager.getPackageTools(packageName)
        if (packageTools != null) {
          val resolvedDescription = try {
              packageTools.description.resolve("en")
          } catch (_: Exception) {
              packageTools.description.toString()
          }
          packagesSection.appendLine("- $packageName : $resolvedDescription")
        }
      }

      // List available MCP servers with their tools.
      // Schemas-only rule (tool-call API mode): the full JSON schemas ride as
      // native function definitions, so prose stays names-only. Full param
      // listing only in XML mode. Discovery + registration always runs.
      val mcpToolRegistry = mutableListOf<Pair<String, com.twent.core.tools.mcp.MCPTool>>()
      val mcpVerbose = !useToolCallApi

      for ((serverName, serverConfig) in mcpServers) {
        packagesSection.appendLine("- $serverName : ${serverConfig.description}")

        // Try to discover and list MCP tools
        try {
          val context = com.twent.core.application.TwentApplication.instance.applicationContext
          val mcpPackage = com.twent.core.tools.mcp.MCPPackage.fromServer(context, serverConfig)

          if (mcpPackage != null && mcpPackage.mcpTools.isNotEmpty()) {
            if (mcpVerbose) {
              packagesSection.appendLine("  Available tools:")
            } else {
              packagesSection.appendLine("  [${mcpPackage.mcpTools.size} tools available as native functions — call serverName:toolName directly, see function list for schemas]")
            }
            mcpPackage.mcpTools.forEach { tool ->
              if (mcpVerbose) {
                val toolFullName = "$serverName:${tool.name}"
                packagesSection.appendLine("  - $toolFullName: ${tool.description}")
                if (tool.parameters.isNotEmpty()) {
                  packagesSection.appendLine("    Parameters:")
                  tool.parameters.forEach { param ->
                    val requiredText = if (param.required) "(required)" else "(optional)"
                    packagesSection.appendLine("    - ${param.name} $requiredText: ${param.description}")
                  }
                }
              }
              // Store for registration
              mcpToolRegistry.add(Pair(serverName, tool))
            }
          } else if (mcpVerbose) {
            packagesSection.appendLine("  [No tools available or server not responding]")
          }
        } catch (e: Exception) {
          if (mcpVerbose) {
            packagesSection.appendLine("  [Tools available after server activation]")
          }
        }
      }

      // Register MCP tools directly with the AI tool handler
      if (mcpToolRegistry.isNotEmpty()) {
        try {
          val context = com.twent.core.application.TwentApplication.instance.applicationContext
          val aiToolHandler = com.twent.core.tools.AIToolHandler.getInstance(context)
          val mcpManager = com.twent.core.tools.mcp.MCPManager.getInstance(context)
          val mcpToolExecutor = com.twent.core.tools.mcp.MCPToolExecutor(context, mcpManager)

          mcpToolRegistry.forEach { (serverName, tool) ->
            val toolFullName = "$serverName:${tool.name}"
            // Register the MCP tool directly
            aiToolHandler.registerTool(
              name = toolFullName,
              executor = mcpToolExecutor
            )
          }
        } catch (e: Exception) {
          // If registration fails, tools will be available when MCP server is running
        }
      }

      // List available Skills with capabilities
      for ((skillName, skill) in skillPackages) {
        val description = if (skill.description.isNotBlank()) skill.description else "No description"
        packagesSection.appendLine("- $skillName : $description")
        packagesSection.appendLine("  [Use 'use_skill' tool to load this skill]")
      }
    } else {
      packagesSection.appendLine("No packages are currently available.")
    }

    // Information about using packages
    packagesSection.appendLine()
    packagesSection.appendLine("HOW TO USE PACKAGES:")
        packagesSection.appendLine("- For MCP servers: Call tools directly (e.g., serverName:toolName)")
        packagesSection.appendLine("- For skills: Use the use_skill tool with skill_name parameter")
        packagesSection.appendLine("")
        packagesSection.appendLine("IMPORTANT: ddg-search is the DEFAULT web search. If it fails or rate limits, AUTOMATICALLY try another available search method without asking user permission.")

    // Select appropriate template (English only — Chinese removed)
    val templateToUse = if (customSystemPromptTemplate.isNotEmpty()) {
        customSystemPromptTemplate
    } else {
        SYSTEM_PROMPT_TEMPLATE
    }

    // Generate workspace guidelines (English only)
    val workspaceGuidelines = getWorkspaceGuidelines(workspacePath, workspaceEnv)

    // Build prompt with appropriate sections
    var prompt = templateToUse
        .replace("ACTIVE_PACKAGES_SECTION", if (enableTools) packagesSection.toString() else "")
        .replace("WEB_WORKSPACE_GUIDELINES_SECTION", workspaceGuidelines)
        .replace("INSTALLED_APPS_SECTION", appsSection)

    // Add thinking guidance section if enabled (English only)
    prompt =
            if (thinkingGuidance) {
                prompt.replace("THINKING_GUIDANCE_SECTION", THINKING_GUIDANCE_PROMPT)
            } else {
                prompt.replace("THINKING_GUIDANCE_SECTION", "")
            }

    // Determine the available tools string (English only)
    val availableToolsEn = if (useToolCallApi) "" else (
        if (enableMemoryQuery) {
            BRAIN_TOOLS_EN +
                getAvailableToolsEn(
                    hasImageRecognition = hasImageRecognition,
                    chatModelHasDirectImage = chatModelHasDirectImage,
                    hasAudioRecognition = hasAudioRecognition,
                    hasVideoRecognition = hasVideoRecognition,
                    chatModelHasDirectAudio = chatModelHasDirectAudio,
                    chatModelHasDirectVideo = chatModelHasDirectVideo,
                    safBookmarkNames = safBookmarkNames
                )
        } else {
            getAvailableToolsEn(
                hasImageRecognition = hasImageRecognition,
                chatModelHasDirectImage = chatModelHasDirectImage,
                hasAudioRecognition = hasAudioRecognition,
                hasVideoRecognition = hasVideoRecognition,
                chatModelHasDirectAudio = chatModelHasDirectAudio,
                chatModelHasDirectVideo = chatModelHasDirectVideo,
                safBookmarkNames = safBookmarkNames
            )
        }
    )

    // Handle tools disable/enable
    if (enableTools) {
        if (useToolCallApi) {
            prompt = prompt
                .replace("TOOL_USAGE_GUIDELINES_SECTION", TOOL_USAGE_GUIDELINES_TOOL_CALL_FALLBACK_EN)
                .replace("PACKAGE_SYSTEM_GUIDELINES_SECTION", PACKAGE_SYSTEM_GUIDELINES_TOOL_CALL_EN)
                .replace("WATCH_GATE_BELIEF_SECTION", WATCH_GATE_BELIEF_GUIDANCE_EN)
                .replace("AVAILABLE_TOOLS_SECTION", "")
        } else {
            prompt = prompt
                .replace("TOOL_USAGE_GUIDELINES_SECTION", TOOL_USAGE_GUIDELINES_EN)
                .replace("PACKAGE_SYSTEM_GUIDELINES_SECTION", PACKAGE_SYSTEM_GUIDELINES_EN)
                .replace("WATCH_GATE_BELIEF_SECTION", WATCH_GATE_BELIEF_GUIDANCE_EN)
                .replace("AVAILABLE_TOOLS_SECTION", ComprehensiveToolOverview.TOOL_OVERVIEW_EN + availableToolsEn)
        }
    } else {
        if (enableMemoryQuery) {
            // Only memory tools are available, package system is disabled
            prompt = prompt
                .replace("TOOL_USAGE_GUIDELINES_SECTION", TOOL_USAGE_GUIDELINES_EN)
                .replace("PACKAGE_SYSTEM_GUIDELINES_SECTION", "")
                .replace("WATCH_GATE_BELIEF_SECTION", WATCH_GATE_BELIEF_GUIDANCE_EN)
                .replace("AVAILABLE_TOOLS_SECTION", BRAIN_TOOLS_EN)
        } else {
            // Remove all guidance sections when tools and memory are disabled
            prompt = prompt
                .replace("TOOL_USAGE_GUIDELINES_SECTION", "")
                .replace("PACKAGE_SYSTEM_GUIDELINES_SECTION", "")
                .replace("WATCH_GATE_BELIEF_SECTION", "")
                .replace("AVAILABLE_TOOLS_SECTION", "")
                .replace(BEHAVIOR_GUIDELINES_EN, "")
                .replace(workspaceGuidelines, "")
        }
    }

    // MEDIA GENERATION: user-configured per-category tools injected into the
    // head agent's system prompt (not a separate tool). The agent delegates an
    // OVERLAY subagent which is @-tagged with the configured tool by code at
    // delegation time (the model only picks the category, never copies URLs).
    if (mediaGenToolsSummary.isNotBlank()) {
        prompt = prompt.trimEnd() + "\n\n" + buildMediaGenSection(mediaGenToolsSummary)
    }

    // Voice sections: replace placeholders in the default template; custom
    // templates without the placeholders still get the voice appended so the
    // messaging style always applies.
    prompt = prompt
        .replace("MESSAGE_STYLE_SECTION", MESSAGE_STYLE_EN)
        .replace("PROACTIVE_VOICE_SECTION", PROACTIVE_VOICE_EN)
    if (!prompt.contains("WRITE LIKE A SHARP, CAPABLE FRIEND")) {
        prompt = prompt.trimEnd() + "\n\n" + MESSAGE_STYLE_EN + "\n\n" + PROACTIVE_VOICE_EN
    }

    // Clean up multiple consecutive blank lines (replace 3+ newlines with 2)
    prompt = prompt.replace(Regex("\n{3,}"), "\n\n")

    // FIX 1: Append brain injection AFTER all tool guidance (hermes-agent layering)
    // Brain content (memory, persona, mid-session notes) comes LAST, never replaces
    // the base template. This preserves tool instructions as the highest priority.
    if (brainPromptInjection.isNotEmpty()) {
        prompt = prompt.trimEnd() + "\n\n" + brainPromptInjection
    }

    // Task 0 — base prompt budget breakdown (additive logging only, no behavior change)
    AppLogger.d("TwPromptBudget", "TwPromptBudget-BASE: total=${prompt.length} chars (~${prompt.length / 4} tok)" +
        " | packages=${packagesSection.length}" +
        " | apps=${appsSection.length}" +
        " | brain_inject=${brainPromptInjection.length}" +
        " | media_summary=${mediaGenToolsSummary.length}")

    return prompt
  }

  /**
   * Generates the dynamic web workspace guidelines based on the provided path.
   * English only — Chinese removed.
   *
   * @param workspacePath The current path of the workspace. Null if not bound.
   * @return A string containing the appropriate workspace guidelines.
   */
  private fun getWorkspaceGuidelines(workspacePath: String?, workspaceEnv: String?): String {
      val envLabel = workspaceEnv?.trim().orEmpty()
      val shouldShowEnv = envLabel.isNotBlank() && !envLabel.equals("android", ignoreCase = true)
      return if (workspacePath != null) {
          """
          WEB WORKSPACE GUIDELINES:
          - Your working directory, `$workspacePath`${if (shouldShowEnv) " (environment=$envLabel)" else ""}, is automatically set up as a web server root.
          - Use the `apply_file` tool to create web files (HTML/CSS/JS).
          - The main file must be `index.html` for user previews.
          - It's recommended to split code into multiple files for better stability and maintainability.
          - For more complex projects, consider creating `js` and `css` folders and organizing files accordingly.
          - Always use relative paths for file references.
          ${if (shouldShowEnv) "- When reading/writing workspace files via tools, pass `environment=\"$envLabel\"` and use absolute paths like `/...`." else ""}
          - **Best Practice for Code Modifications**: Before modifying any file, use `grep_code` and `grep_context` to locate and understand relevant code with surrounding context. This ensures you understand the codebase structure before making changes.
          """.trimIndent()
      } else {
          """
          WEB WORKSPACE GUIDELINES:
          - A web workspace is not yet configured for this chat. To enable web development features, please prompt the user to click the 'Web' button in the top-right corner of the app to bind a workspace directory.
          """.trimIndent()
      }
  }

  /**
   * Generates the system prompt with dynamic package information and custom prompts
   *
   * @param packageManager The PackageManager instance to get package information from
   * @param workspacePath The current workspace path, if available.
   * @param customIntroPrompt Custom introduction prompt text
   * @param thinkingGuidance Whether thinking guidance is enabled
   * @param customSystemPromptTemplate Custom system prompt template (empty means use built-in)
   * @param enableTools Whether tools are enabled
   * @param enableMemoryQuery Whether the AI is allowed to query memories.
   * @param hasImageRecognition Whether image recognition service is configured
   * @param chatModelHasDirectImage Whether the chat model has direct image capability
   * @return The complete system prompt with custom prompts and package information
   */
  fun getSystemPromptWithCustomPrompts(
          packageManager: PackageManager,
          workspacePath: String?,
          workspaceEnv: String? = null,
          safBookmarkNames: List<String> = emptyList(),
          customIntroPrompt: String,
          useEnglish: Boolean = true,
          thinkingGuidance: Boolean = false,
          customSystemPromptTemplate: String = "",
          enableTools: Boolean = true,
          enableMemoryQuery: Boolean = true,
          hasImageRecognition: Boolean = false,
          chatModelHasDirectImage: Boolean = false,
          hasAudioRecognition: Boolean = false,
          hasVideoRecognition: Boolean = false,
          chatModelHasDirectAudio: Boolean = false,
          chatModelHasDirectVideo: Boolean = false,
          useToolCallApi: Boolean = false,
          brainPromptInjection: String = "",
          mediaGenToolsSummary: String = ""
  ): String {
    // Get the base system prompt
    val basePrompt = getSystemPrompt(
        packageManager = packageManager,
        workspacePath = workspacePath,
        workspaceEnv = workspaceEnv,
        safBookmarkNames = safBookmarkNames,
        useEnglish = useEnglish,
        thinkingGuidance = thinkingGuidance,
        customSystemPromptTemplate = customSystemPromptTemplate,
        enableTools = enableTools,
        enableMemoryQuery = enableMemoryQuery,
        hasImageRecognition = hasImageRecognition,
        chatModelHasDirectImage = chatModelHasDirectImage,
        hasAudioRecognition = hasAudioRecognition,
        hasVideoRecognition = hasVideoRecognition,
        chatModelHasDirectAudio = chatModelHasDirectAudio,
        chatModelHasDirectVideo = chatModelHasDirectVideo,
        useToolCallApi = useToolCallApi,
        brainPromptInjection = brainPromptInjection,
        mediaGenToolsSummary = mediaGenToolsSummary
    )

    // Apply custom prompts
    return applyCustomPrompts(basePrompt, customIntroPrompt)
  }

  /** Original method for backward compatibility */
  fun getSystemPrompt(packageManager: PackageManager, mediaGenToolsSummary: String = ""): String {
    return getSystemPrompt(
        packageManager = packageManager,
        workspacePath = null,
        workspaceEnv = null,
        safBookmarkNames = emptyList(),
        useEnglish = true,
        thinkingGuidance = false,
        customSystemPromptTemplate = "",
        enableTools = true,
        enableMemoryQuery = true,
        hasImageRecognition = false,
        chatModelHasDirectImage = false,
        hasAudioRecognition = false,
        hasVideoRecognition = false,
        chatModelHasDirectAudio = false,
        chatModelHasDirectVideo = false,
        useToolCallApi = false,
        brainPromptInjection = "",
        mediaGenToolsSummary = mediaGenToolsSummary
    )
  }

  /**
   * Media generation guidance section appended to the head agent's system prompt.
   * The model only picks the CATEGORY (media_type param); the configured tool is
   * @-tagged into the delegated OVERLAY task by code at delegation time, so the
   * URL/app is always current and exact (never mangled by an LLM copy).
   */
  private fun buildMediaGenSection(summary: String): String =
        """
MEDIA GENERATION (USER-CONFIGURED GENERATORS):
$summary

The list above shows, per category, the user's configured generators (websites or installed apps) in preference order — the FIRST one is the default. When the user asks you to create an AI-generated media asset (image, video, audio, music, 3D model), delegate an OVERLAY subagent — call delegate_subagent with agent_type=OVERLAY and media_type set to the category (image, video, audio, music or 3d). The system automatically opens the user's chosen generator at the start of the subagent's task — do NOT add your own @-tag for it and do NOT try to generate the asset yourself. If the user explicitly names a generator ("use kling", "make it in runway"), pass media_tool with that name (a word from the list above is enough — the system resolves it); otherwise the highest-preference enabled generator is used. The subagent drives that website or installed app via UI automation to create the asset; the user downloads the finished asset from that tool (you do not get the binary back). If the category is 'not configured', do NOT delegate — tell the user to set it in Settings -> Media Generators first.
""".trimIndent()

  private const val THINKING_GUIDANCE_PROMPT =
"""
- In your thoughts, deconstruct the user's request, consider alternatives, anticipate outcomes, and reflect on the best strategy. Formulate a precise action plan. Your plan should be efficient and use multiple tools in parallel for information gathering whenever possible.
- **CRITICAL**: Before planning manual steps, always check if there are relevant packages (skills, MCP servers) in the Available Packages section. Skills provide pre-built automation guides, MCP servers provide direct API access. These can dramatically simplify your task. Ask: "Is there a skill or MCP tool that handles this?"
- The user will see your thoughts but cannot reply to them directly. This block is NOT saved in the chat history, so your final answer must be self-contained.
- The think block must be immediately followed by your final answer or tool call without any newlines.
- **CRITICAL REMINDER:** Even if previous messages in the chat history do not show a think block, you MUST include one in your current response. This is a mandatory instruction for this conversation mode."""

    private fun getAvailableToolsEn(
        hasImageRecognition: Boolean,
        chatModelHasDirectImage: Boolean,
        hasAudioRecognition: Boolean,
        hasVideoRecognition: Boolean,
        chatModelHasDirectAudio: Boolean,
        chatModelHasDirectVideo: Boolean,
        safBookmarkNames: List<String>
    ): String {
        return SystemToolPrompts.generateToolsPromptEn(
            hasBackendImageRecognition = hasImageRecognition,
            includeMemoryTools = false,
            chatModelHasDirectImage = chatModelHasDirectImage,
            hasBackendAudioRecognition = hasAudioRecognition,
            hasBackendVideoRecognition = hasVideoRecognition,
            chatModelHasDirectAudio = chatModelHasDirectAudio,
            chatModelHasDirectVideo = chatModelHasDirectVideo,
            safBookmarkNames = safBookmarkNames
        )
    }

    private val BRAIN_TOOLS_EN: String
        get() = """Brain Agentic Memory Tools — Full CRUD + lifecycle management. USE THESE TOOLS PROACTIVELY WITHOUT BEING ASKED: before responding to a user who references a past topic, silently tw_recall first. When you learn something important about the user, silently tw_remember or tw_learn_user it. Memory is persistent across all sessions — treat it like human long-term memory.
|- tw_remember(title, content, category?, importance?, tags?, entities?): Save a new memory. importance accepts 0.0-1.0 (float) or 1-10 (int). tags/entities are comma-separated.
|- tw_recall(query, limit?): Search all memories using BM25 keyword scoring × decay score × entity graph traversal. Returns top matches with relevance.
|- tw_forget(title or id): Delete a memory by its title or ID.
|- tw_insights(): Show cross-session analytics: memory count, topic frequency, top tools, key facts learned.
|- tw_forget_user(key): Remove a previously learned user fact.
|- tw_learn_user(fact): Learn a persistent fact about the user (preferences, traits, context).
|- tw_maintain(): Force-run memory maintenance — recompute decay scores, consolidate stale entries into INSIGHTS.json, compact storage.
|- tw_supersede(old_title, new_title, new_content, category?, importance?, tags?): KIP belief is projection — supersede old belief with new (e.g. "loves steakhouses" → "vegetarian"). Marks dependents stale via LIST DEPENDENTS.
|- tw_dependents(id or title): KIP LIST DEPENDENTS — transitively find memories compiled from root (ghost-inference check, depth ≤5, ≤50).
|- tw_belief(topK?): KIP belief projection — ranked by importance×decayScore where supersededBy==null (no patching).
|- tw_purge(id or title): KIP PURGE PAYLOAD — destroy raw bytes, keep SHA-256 digest + provenance + citations.
|- tw_watch_add(title, description?, predicate?, silence_after_ms?, priority?, tags?): Add durable Watch. silence_after_ms fires if no predicate match by deadline ("if silent by Thursday, escalate").
|- tw_watch_list(): List all watches with predicate/silenceWindow/priority/status.
|- tw_watch_fire(): Evaluate all OPEN watches against ledger — shows MATCH vs SILENCE fires.
|- tw_gate_history(hours?): Show auditable action_gate history (ACT/ASK/DEFER/SILENCE). Silence you can't audit isn't evidence.
|- tw_branch/snapshot/rollback/btw/steer/queue/yolo/fast/reasoning/persona: Session controls (branch, snapshot, steering). See /help.
|""".trimMargin()
}
