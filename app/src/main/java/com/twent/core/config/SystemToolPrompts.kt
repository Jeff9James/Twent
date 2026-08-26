package com.twent.core.config

import com.twent.data.model.SystemToolPromptCategory
import com.twent.data.model.ToolPrompt
import com.twent.data.model.ToolParameterSchema

/**
 * Tool prompt manager — English only. Chinese content removed.
 */
object SystemToolPrompts {

    private fun buildSafBookmarksSection(safBookmarkNames: List<String>): String {
        val names = safBookmarkNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        if (names.isEmpty()) return ""
        val listed = names.joinToString(", ") { "repo:$it" }
        return """**Attached Local Storage Repository:**
                  - environment (optional): you can also use `environment="repo:<repositoryName>"` to operate in an attached local storage repository.
                  - Paths are absolute (e.g., `/`, `/work/index.html`).
                  - Available repositories: $listed
                  """.trimEnd()
    }

    // ==================== Basic Tools ====================
    val basicTools = SystemToolPromptCategory(
        categoryName = "Available tools",
        tools = listOf(
            ToolPrompt(
                name = "sleep",
                description = "Demonstration tool that pauses briefly.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "duration_ms", type = "integer", description = "milliseconds, default 1000, max 10000", required = false, default = "1000")
                )
            ),
            ToolPrompt(
                name = "clarify",
                description = "Ask the user a clarifying question when you need missing information to continue. Shows an in-chat card with your question (title) and an answer text field. The card waits for the user's answer and returns it to you — your response does NOT end; you continue right after receiving the answer. Use this whenever a request is ambiguous, a parameter is missing, or you need the user's choice before proceeding, instead of guessing or ending your turn. IMPORTANT: Only use this as the head agent with the user present (e.g., on the AI Chat page) — subagents and background runs must not use it, as no user will be available to answer.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "question", type = "string", description = "the question to ask the user, phrased clearly and specifically", required = true)
                )
            )
        )
    )

    // ==================== File System Tools ====================
    val fileSystemTools = SystemToolPromptCategory(
        categoryName = "File System Tools",
        tools = listOf(
            ToolPrompt(
                name = "list_files",
                description = "List files in a directory.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "e.g. /sdcard/Android/data/com.twent/files/Twent", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false)
                )
            ),
            ToolPrompt(
                name = "read_file",
                description = "Read the content of a file. For image files (jpg, jpeg, png, gif, bmp), it automatically extracts text using OCR.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "file path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, execution environment. Values: android (default, Android file system) | linux (local Ubuntu 24 terminal via proot; Linux paths like /home/... /etc/hosts) | repo:<repositoryName> (attached local storage repository)", required = false),
                    ToolParameterSchema(name = "intent", type = "string", description = "optional, your question about the media/file (used for backend recognition)", required = false),
                    ToolParameterSchema(name = "direct_image", type = "boolean", description = "optional, when true: return an image tag for models that support vision", required = false),
                    ToolParameterSchema(name = "direct_audio", type = "boolean", description = "optional, when true: return an audio tag for models that support audio", required = false),
                    ToolParameterSchema(name = "direct_video", type = "boolean", description = "optional, when true: return a video tag for models that support video", required = false)
                )
            ),
            ToolPrompt(
                name = "read_file_part",
                description = "Read file content by line range.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "file path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "start_line", type = "integer", description = "starting line number, 1-indexed, default 1", required = false, default = "1"),
                    ToolParameterSchema(name = "end_line", type = "integer", description = "ending line number, 1-indexed, inclusive, default start_line + 99", required = false, default = "100")
                )
            ),
            ToolPrompt(
                name = "apply_file",
                description = "Applies edits to a file by finding and replacing/deleting a matched content block.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "file path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "type", type = "string", description = "operation type: replace | delete | create", required = true),
                    ToolParameterSchema(name = "old", type = "string", description = "the exact content to be matched and replaced/deleted (required for replace/delete)", required = false),
                    ToolParameterSchema(name = "new", type = "string", description = "the new content to insert (required for replace/create)", required = false)
                ),
                details = """
  - **How it works**:
    - The tool finds the best fuzzy match of `old` in the current file content (not by line numbers) and applies the requested operation.
    - You can call this tool multiple times to apply multiple independent edits.
  - **Parameters**:
    - `type`: `replace` = replace matched `old` with `new`; `delete` = remove matched `old`; `create` = create file with `new` content
    - `old`: required for replace/delete
    - `new`: required for replace/create
  - **CRITICAL RULES**:
    1. To rewrite a whole existing file: call `delete_file` first, then `write_file`. Do NOT use apply_file to overwrite.
    2. To modify an existing file: use `type=replace` with `old`/`new`. Do NOT delete and rewrite the whole file.
"""
            ),
            ToolPrompt(
                name = "delete_file",
                description = "Delete a file or directory.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "target path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "recursive", type = "boolean", description = "optional, default false", required = false, default = "false")
                )
            ),
            ToolPrompt(
                name = "make_directory",
                description = "Create a directory.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "directory path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "create_parents", type = "boolean", description = "optional, create parent directories, default false", required = false, default = "false")
                )
            ),
            ToolPrompt(
                name = "find_files",
                description = "Search for files matching a pattern.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "search path. Android: /sdcard/Android/data/com.twent/files/Twent... Linux: /home/... or /etc/...", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "pattern", type = "string", description = "search pattern, e.g. *.jpg", required = true),
                    ToolParameterSchema(name = "max_depth", type = "integer", description = "optional, controls depth of subdirectory search, -1=unlimited", required = false),
                    ToolParameterSchema(name = "use_path_pattern", type = "boolean", description = "optional, default false", required = false, default = "false"),
                    ToolParameterSchema(name = "case_insensitive", type = "boolean", description = "optional, default false", required = false, default = "false")
                )
            ),
            ToolPrompt(
                name = "grep_code",
                description = "Search code content matching a regex pattern in files. Returns matches with surrounding context lines.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "search path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "pattern", type = "string", description = "regex pattern", required = true),
                    ToolParameterSchema(name = "file_pattern", type = "string", description = "optional, file filter, default *", required = false, default = "*"),
                    ToolParameterSchema(name = "case_insensitive", type = "boolean", description = "optional, default false", required = false, default = "false"),
                    ToolParameterSchema(name = "context_lines", type = "integer", description = "optional, lines of context before/after match, default 3", required = false, default = "3"),
                    ToolParameterSchema(name = "max_results", type = "integer", description = "optional, max matches, default 100", required = false, default = "100")
                )
            ),
            ToolPrompt(
                name = "grep_context",
                description = "Search for relevant content based on intent/context understanding. Directory mode: finds most relevant files. File mode: finds most relevant code segments within a file. Uses semantic relevance scoring.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "path", type = "string", description = "directory or file path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "intent", type = "string", description = "intent or context description string", required = true),
                    ToolParameterSchema(name = "file_pattern", type = "string", description = "optional, file filter for directory mode, default *", required = false, default = "*"),
                    ToolParameterSchema(name = "max_results", type = "integer", description = "optional, maximum items to return, default 10", required = false, default = "10")
                )
            ),
            ToolPrompt(
                name = "download_file",
                description = "Download a file from the internet.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "url", type = "string", description = "file URL to download", required = true),
                    ToolParameterSchema(name = "destination", type = "string", description = "save path", required = true),
                    ToolParameterSchema(name = "environment", type = "string", description = "optional, same as read_file environment", required = false),
                    ToolParameterSchema(name = "headers", type = "string", description = "optional, HTTP headers as JSON object string, e.g. {\"Referer\":\"...\"}", required = false)
                )
            )
        )
    )

    // ==================== Web Search / Shell Tools ====================
    val httpTools = SystemToolPromptCategory(
        categoryName = "Web Search Tools",
        tools = listOf(
            ToolPrompt(
                name = "execute_shell",
                description = "Execute shell commands in Terminal app session.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "command", type = "string", description = "shell command to execute", required = true),
                    ToolParameterSchema(name = "session_id", type = "string", description = "optional: terminal session ID to use specific session", required = false),
                    ToolParameterSchema(name = "timeout_ms", type = "integer", description = "optional, maximum time to wait for command completion in milliseconds. Default 30000. Range: 1000-300000.", required = false, default = "30000"),
                )
            )
        )
    )

    // ==================== Brain Memory Tools ====================
    val brainMemoryTools = SystemToolPromptCategory(
        categoryName = "Brain Memory Tools",
        tools = listOf(
            ToolPrompt(
                name = "tw_recall",
                description = "Search all agentic memories using BM25 keyword scoring × decay score × entity graph traversal. Use this when you need to recall past knowledge, user preferences, or session context from the persistent brain memory. Returns top matches with relevance, access count, and age. Keywords are space-separated.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "query", type = "string", description = "the keyword or question to search for. Space-separated keywords for AND search.", required = true),
                    ToolParameterSchema(name = "limit", type = "integer", description = "optional, maximum number of results, default 5", required = false, default = "5")
                )
            ),
            ToolPrompt(
                name = "tw_remember",
                description = "Save a new memory that persists across ALL sessions. Use when you learn something important about the user, their preferences, projects, or any information worth recalling later. Memories automatically decay over time if not accessed.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "title", type = "string", description = "required, a concise title for the memory", required = true),
                    ToolParameterSchema(name = "content", type = "string", description = "required, the content/details of the memory", required = true),
                    ToolParameterSchema(name = "category", type = "string", description = "optional, category (general, user_pref, project, technical, personal, etc.)", required = false),
                    ToolParameterSchema(name = "importance", type = "string", description = "optional, 0.0-1.0 (float) or 1-10 (int). Higher = more persistent.", required = false),
                    ToolParameterSchema(name = "tags", type = "string", description = "optional, comma-separated tags", required = false),
                    ToolParameterSchema(name = "entities", type = "string", description = "optional, comma-separated entities (people, places, concepts) for entity graph linking", required = false)
                )
            ),
            ToolPrompt(
                name = "tw_forget",
                description = "Delete a memory by its title or ID.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "title", type = "string", description = "the title of the memory to delete (alternative to id)", required = false),
                    ToolParameterSchema(name = "id", type = "string", description = "the ID of the memory to delete (alternative to title)", required = false)
                )
            ),
            ToolPrompt(
                name = "tw_learn_user",
                description = "Learn a persistent fact about the user (preferences, traits, context). Use this when the user shares personal information about themselves.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "fact", type = "string", description = "required, the fact to learn about the user", required = true)
                )
            ),
            ToolPrompt(
                name = "tw_forget_user",
                description = "Remove a previously learned user fact.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "key", type = "string", description = "required, the key of the fact to remove", required = true)
                )
            ),
        ),
            categoryFooter = "\nNote: The memory library and user personality profile are automatically updated by a separate system after you output the task completion marker. However, if you need to manage memories immediately or update user preferences, use the appropriate tools directly."
    )


    // ==================== Agent Management Tools ====================
    // Agent-facing install/run/browse tools for MCP servers and skills.
    // These delegate to the existing MCP/skill backend; the agent must NOT edit raw configs.
    val agentManagementTools = SystemToolPromptCategory(
        categoryName = "Agent Management Tools",
        categoryHeader = "Use these tools to browse, install, and run MCP servers and skills. MCP/skill operations go through the app's existing backend, not raw config edits. For OAuth-enabled MCP servers, run_mcp may trigger the same browser-based OAuth flow as the Plugins page.",
        tools = listOf(
            ToolPrompt(
                name = "browse_mcps",
                description = "Browse or search available MCP servers from the public registry. Use this when the user asks what MCP servers are available or wants to discover MCP plugins.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "query", type = "string", description = "optional search keywords", required = false),
                    ToolParameterSchema(name = "installed_only", type = "boolean", description = "optional, default false", required = false, default = "false")
                )
            ),
            ToolPrompt(
                name = "install_mcp",
                description = "Install or register an MCP server. Prefer source=browse after browse_mcps, or provide config_json/install config from the registry. For remote HTTP MCP endpoints, provide the URL as server_id or config_json and the tool will handle registration.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "source", type = "string", description = "optional: browse | json", required = false),
                    ToolParameterSchema(name = "server_id", type = "string", description = "optional server identifier or remote MCP URL", required = false),
                    ToolParameterSchema(name = "config_json", type = "string", description = "optional MCP config JSON", required = false)
                )
            ),
            ToolPrompt(
                name = "run_mcp",
                description = "Start/connect an installed MCP server. This is the same connection primitive as the Plugins page MCP run button. For OAuth-enabled servers, it can trigger the browser-based OAuth flow automatically.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "server_id", type = "string", description = "installed server id or remote MCP URL", required = true)
                )
            ),
            ToolPrompt(
                name = "browse_skills",
                description = "Browse or search available skills from public catalogs/awesome lists.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "query", type = "string", description = "optional search keywords", required = false)
                )
            ),
            ToolPrompt(
                name = "install_skill",
                description = "Install a skill from a repo URL, ZIP, markdown content, or prior browse_skills result.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "source", type = "string", description = "github | zip | content | browse", required = false),
                    ToolParameterSchema(name = "skill_name", type = "string", description = "optional skill name/path", required = false),
                    ToolParameterSchema(name = "repo_url", type = "string", description = "optional GitHub repo URL", required = false),
                    ToolParameterSchema(name = "zip_uri", type = "string", description = "optional local ZIP URI", required = false),
                    ToolParameterSchema(name = "skill_content", type = "string", description = "optional SKILL.md content", required = false),
                    ToolParameterSchema(name = "display_name", type = "string", description = "optional display name", required = false)
                )
            ),
            ToolPrompt(
                name = "list_skills",
                description = "List installed skills (use after install_skill or to discover what is available locally). Set only_visible=true to list only skills currently enabled for AI use.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "only_visible", type = "boolean", description = "optional, default false; when true only returns skills enabled for AI use", required = false, default = "false")
                )
            ),
            ToolPrompt(
                name = "load_skill",
                description = "Load the full SKILL.md content of an installed skill so you can read and follow its instructions. Returns the skill's path, subdirectories, and the SKILL.md text. Call list_skills first if you don't know the exact skill_name. This is the way to actually use a skill you have installed — it does not edit files, it just returns the skill content for you to follow.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "skill_name", type = "string", description = "the installed skill's name (from list_skills or install_skill)", required = true)
                )
            )
        )
    )

    // ==================== MCP Tools ====================
    // MCP tools are DIFFERENT from packages.
    // - MCP tools are always available when the server is running (no activation needed)
    // - Tool format: server_name:tool_name (e.g., ddg-search:search)
    // - MCP servers are AUTOMATICALLY available when running
    // - To use DuckDuckGo web search: mcp_tool with server="ddg-search", tool="search", params={"query": "your search", "max_results": 10}
    private val mcpToolsEn = SystemToolPromptCategory(
        categoryName = "mcp_tools",
        categoryHeader = "MCP Server Tools - Tools from Model Context Protocol servers. These are AUTOMATICALLY available when servers are running. IMPORTANT: For web search, use mcp_tool with server='ddg-search' and tool='search', params={'query': 'your search query', 'max_results': 10}. To install/start servers first, use Agent Management Tools: browse_mcps, install_mcp, run_mcp.",
        tools = listOf(
            ToolPrompt(
                name = "mcp_tool",
                description = "Call a tool from a running MCP server. Format: 'server_name:tool_name' or use this tool with server/tool params. For DuckDuckGo search use: server='ddg-search', tool='search', params={'query': 'search query', 'max_results': 10}. MCP tools are different from packages — they are ready to use immediately without activation. To see available tools, check Plugins > MCP tab.",
                parametersStructured = listOf(
                    ToolParameterSchema(name = "server", type = "string", description = "The MCP server name (must be running). For web search use 'ddg-search'", required = true),
                    ToolParameterSchema(name = "tool", type = "string", description = "The tool name on the server. For search use 'search', for content fetch use 'fetch_content'", required = true),
                    ToolParameterSchema(name = "params", type = "object", description = "optional, tool parameters as JSON object. For search: {'query': 'search string', 'max_results': 10, 'region': 'us-en'}. For fetch_content: {'url': 'https://...', 'start_index': 0, 'max_length': 8000}", required = false)
                )
            )
        )
    )

    // ==================== Device Control Tools ====================
    val deviceControlTools = SystemToolPromptCategory(
        categoryName = "Device Control Tools",
        tools = listOf(
            ToolPrompt(name = "get_battery_status", description = "Get current battery status including level, charging state, health, and temperature.", parametersStructured = listOf(ToolParameterSchema(name = "detailed", type = "boolean", description = "optional, include detailed info like health and temperature", required = false, default = "false"))),
        )
    )

    private val internalToolCategoriesEn: List<SystemToolPromptCategory> = SystemToolPromptsInternal.internalToolCategoriesEn

    /**
     * Agent-facing tool categories extracted from [internalToolCategoriesEn] — the AI Agent
     * in the AI Chat page should see these alongside the standard AI-visible tools.
     */
    private val agentToolCategoriesEn: List<SystemToolPromptCategory> =
        internalToolCategoriesEn.filter { cat ->
            cat.categoryName in setOf(
                "Bot Management Tools",
                "Approval Tools",
                "Subagent Delegation Tools",
            )
        }

    /**
     * Get all English tool categories for AI-visible tools
     */
    fun getAIAllCategoriesEn(
        hasBackendImageRecognition: Boolean = false,
        chatModelHasDirectImage: Boolean = false,
        hasBackendAudioRecognition: Boolean = false,
        hasBackendVideoRecognition: Boolean = false,
        chatModelHasDirectAudio: Boolean = false,
        chatModelHasDirectVideo: Boolean = false,
        safBookmarkNames: List<String> = emptyList()
    ): List<SystemToolPromptCategory> {
        val shouldExposeIntent =
            (hasBackendImageRecognition && !chatModelHasDirectImage) ||
                (hasBackendAudioRecognition && !chatModelHasDirectAudio) ||
                (hasBackendVideoRecognition && !chatModelHasDirectVideo)

        val adjustedFileSystemTools = fileSystemTools.copy(
            tools = fileSystemTools.tools.map { tool ->
                if (tool.name != "read_file") return@map tool

                val filteredParams = (tool.parametersStructured ?: emptyList()).filter { param ->
                    when (param.name) {
                        "direct_image" -> false
                        "direct_audio" -> false
                        "direct_video" -> false
                        "intent" -> shouldExposeIntent
                        else -> true
                    }
                }

                val adjustedDescription =
                    if (shouldExposeIntent) {
                        "Read the content of a file. For media files, you can also provide an 'intent' parameter to use a backend recognition model for analysis."
                    } else {
                        tool.description
                    }

                tool.copy(
                    description = adjustedDescription + buildSafBookmarksSection(safBookmarkNames),
                    parametersStructured = filteredParams
                )
            }
        )

        return listOf(
            basicTools,
            adjustedFileSystemTools,
            httpTools,
            brainMemoryTools,
            deviceControlTools,
            agentManagementTools,
            mcpToolsEn
        ) + agentToolCategoriesEn
    }

    /**
     * Get all English tool categories (AI + internal tools)
     */
    fun getAllCategoriesEn(
        hasBackendImageRecognition: Boolean = false,
        chatModelHasDirectImage: Boolean = false,
        hasBackendAudioRecognition: Boolean = false,
        hasBackendVideoRecognition: Boolean = false,
        chatModelHasDirectAudio: Boolean = false,
        chatModelHasDirectVideo: Boolean = false,
        safBookmarkNames: List<String> = emptyList()
    ): List<SystemToolPromptCategory> {
        return getAIAllCategoriesEn(
            hasBackendImageRecognition = hasBackendImageRecognition,
            chatModelHasDirectImage = chatModelHasDirectImage,
            hasBackendAudioRecognition = hasBackendAudioRecognition,
            hasBackendVideoRecognition = hasBackendVideoRecognition,
            chatModelHasDirectAudio = chatModelHasDirectAudio,
            chatModelHasDirectVideo = chatModelHasDirectVideo,
            safBookmarkNames = safBookmarkNames
        ) + internalToolCategoriesEn
    }

    /**
     * Generate the complete tools prompt text (English only)
     */
    fun generateToolsPromptEn(
        hasBackendImageRecognition: Boolean = false,
        includeMemoryTools: Boolean = true,
        chatModelHasDirectImage: Boolean = false,
        hasBackendAudioRecognition: Boolean = false,
        hasBackendVideoRecognition: Boolean = false,
        chatModelHasDirectAudio: Boolean = false,
        chatModelHasDirectVideo: Boolean = false,
        safBookmarkNames: List<String> = emptyList()
    ): String {
        val categories = if (includeMemoryTools) {
            getAIAllCategoriesEn(
                hasBackendImageRecognition = hasBackendImageRecognition,
                chatModelHasDirectImage = chatModelHasDirectImage,
                hasBackendAudioRecognition = hasBackendAudioRecognition,
                hasBackendVideoRecognition = hasBackendVideoRecognition,
                chatModelHasDirectAudio = chatModelHasDirectAudio,
                chatModelHasDirectVideo = chatModelHasDirectVideo,
                safBookmarkNames = safBookmarkNames
            )
        } else {
            getAIAllCategoriesEn(
                hasBackendImageRecognition = hasBackendImageRecognition,
                chatModelHasDirectImage = chatModelHasDirectImage,
                hasBackendAudioRecognition = hasBackendAudioRecognition,
                hasBackendVideoRecognition = hasBackendVideoRecognition,
                chatModelHasDirectAudio = chatModelHasDirectAudio,
                chatModelHasDirectVideo = chatModelHasDirectVideo,
                safBookmarkNames = safBookmarkNames
            )
                .filter { it.categoryName != "Brain Memory Tools" }
        }

        return categories.joinToString("\n\n") { it.toString() }
    }
}
