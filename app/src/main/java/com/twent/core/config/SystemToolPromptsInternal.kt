package com.twent.core.config

import com.twent.data.model.SystemToolPromptCategory
import com.twent.data.model.ToolPrompt
import com.twent.data.model.ToolParameterSchema

object SystemToolPromptsInternal {

    val internalToolCategoriesEn: List<SystemToolPromptCategory> =
        listOf(
            SystemToolPromptCategory(
                categoryName = "Internal Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "execute_shell",
                            description = "Execute a device shell command. Runs in Terminal app session by default.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "shell command to execute",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "optional: terminal session ID to use specific session",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "create_terminal_session",
                            description = "Create or get a terminal session.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_name",
                                        type = "string",
                                        description = "terminal session name",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "execute_in_terminal_session",
                            description = "Execute a command in a terminal session and collect full output.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "terminal session id",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "command to execute",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "timeout_ms",
                                        type = "integer",
                                        description = "optional, command timeout in milliseconds",
                                        required = false,
                                        default = "1800000"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "close_terminal_session",
                            description = "Close a terminal session.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "terminal session id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "calculate",
                            description = "Evaluate a math expression.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "expression",
                                        type = "string",
                                        description = "math expression, e.g. \"(1+2)*3\"",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "execute_intent",
                            description = "Execute an Android Intent (activity/broadcast/service).",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "action",
                                        type = "string",
                                        description = "optional, intent action",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "uri",
                                        type = "string",
                                        description = "optional, data URI",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "package",
                                        type = "string",
                                        description = "optional, package name",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "component",
                                        type = "string",
                                        description = "optional, component in \"package/class\" format",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "type",
                                        type = "string",
                                        description = "optional, one of activity/broadcast/service",
                                        required = false,
                                        default = "activity"
                                    ),
                                    ToolParameterSchema(
                                        name = "flags",
                                        type = "string",
                                        description = "optional, JSON array string of int flags (or a single int)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extras",
                                        type = "string",
                                        description = "optional, JSON object string for extras",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_broadcast",
                            description = "Send a broadcast intent.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "action",
                                        type = "string",
                                        description = "required, broadcast action",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "uri",
                                        type = "string",
                                        description = "optional, data URI",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "package",
                                        type = "string",
                                        description = "optional, package name",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "component",
                                        type = "string",
                                        description = "optional, component in \"package/class\" format",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extras",
                                        type = "string",
                                        description = "optional, JSON object string for extras",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_key",
                                        type = "string",
                                        description = "optional, a single string extra key",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_value",
                                        type = "string",
                                        description = "optional, a single string extra value",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_key2",
                                        type = "string",
                                        description = "optional, second string extra key",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_value2",
                                        type = "string",
                                        description = "optional, second string extra value",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "device_info",
                            description = "Get device information.",
                            parametersStructured = listOf()
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Extended Memory Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "create_memory",
                            description = "Creates a new memory node in the library. Use this when you want to save important information for future reference.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "title", type = "string", description = "required, string", required = true),
                                ToolParameterSchema(name = "content", type = "string", description = "required, string", required = true),
                                ToolParameterSchema(name = "content_type", type = "string", description = "optional", required = false, default = "\"text/plain\""),
                                ToolParameterSchema(name = "source", type = "string", description = "optional", required = false, default = "\"ai_created\""),
                                ToolParameterSchema(name = "folder_path", type = "string", description = "optional", required = false, default = "\"\"")
                            )
                        ),
                        ToolPrompt(
                            name = "update_memory",
                            description = "Updates an existing memory node by title. Use this to modify an existing memory's content or metadata.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "old_title", type = "string", description = "required, string to identify the memory", required = true),
                                ToolParameterSchema(name = "new_title", type = "string", description = "optional, string, new title if renaming", required = false),
                                ToolParameterSchema(name = "content", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "content_type", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "source", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "credibility", type = "number", description = "optional, float 0-1", required = false),
                                ToolParameterSchema(name = "importance", type = "number", description = "optional, float 0-1", required = false),
                                ToolParameterSchema(name = "folder_path", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "tags", type = "string", description = "optional, comma-separated string", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "delete_memory",
                            description = "Deletes a memory node from the library by title. Use with caution as this operation is irreversible.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "title", type = "string", description = "required, string to identify the memory", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "link_memories",
                            description = "Creates a semantic link between two memories in the library. Use this to establish relationships between related concepts, facts, or pieces of information. This helps build a knowledge graph structure for better memory retrieval and understanding.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source_title", type = "string", description = "required, string, the title of the source memory", required = true),
                                ToolParameterSchema(name = "target_title", type = "string", description = "required, string, the title of the target memory", required = true),
                                ToolParameterSchema(name = "link_type", type = "string", description = "optional, string, the type of relationship such as \"related\", \"causes\", \"explains\", \"part_of\", \"contradicts\", etc.", required = false, default = "\"related\""),
                                ToolParameterSchema(name = "weight", type = "number", description = "optional, float 0.0-1.0, the strength of the link with 1.0 being strongest", required = false, default = "0.7"),
                                ToolParameterSchema(name = "description", type = "string", description = "optional, string, additional context about the relationship", required = false, default = "\"\"")
                            )
                        ),
                        ToolPrompt(
                            name = "update_user_preferences",
                            description = "Updates user preference information directly. Use this when you learn new information about the user that should be remembered (e.g., their birthday, gender, personality traits, identity, occupation, or preferred AI interaction style). This allows immediate updates without waiting for the automatic system.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "birth_date", type = "integer", description = "optional, Unix timestamp in milliseconds", required = false),
                                ToolParameterSchema(name = "gender", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "personality", type = "string", description = "optional, string describing personality traits", required = false),
                                ToolParameterSchema(name = "identity", type = "string", description = "optional, string describing identity/role", required = false),
                                ToolParameterSchema(name = "occupation", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "ai_style", type = "string", description = "optional, string describing preferred AI interaction style. At least one parameter must be provided", required = false)
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Extended HTTP Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "http_request",
                            description = "Send HTTP request.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "url", type = "string", description = "url", required = true),
                                ToolParameterSchema(name = "method", type = "string", description = "GET/POST/PUT/DELETE", required = true),
                                ToolParameterSchema(name = "headers", type = "string", description = "headers", required = false),
                                ToolParameterSchema(name = "body", type = "string", description = "body", required = false),
                                ToolParameterSchema(name = "body_type", type = "string", description = "json/form/text/xml", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "multipart_request",
                            description = "Upload files.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "url", type = "string", description = "url", required = true),
                                ToolParameterSchema(name = "method", type = "string", description = "POST/PUT", required = true),
                                ToolParameterSchema(name = "headers", type = "string", description = "headers", required = false),
                                ToolParameterSchema(name = "form_data", type = "string", description = "form_data", required = false),
                                ToolParameterSchema(name = "files", type = "string", description = "JSON array string. Each item is an object: {\"field_name\": string, \"file_path\": string, \"content_type\"?: string, \"file_name\"?: string}", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "manage_cookies",
                            description = "Manage cookies.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "action", type = "string", description = "get/set/clear", required = true),
                                ToolParameterSchema(name = "domain", type = "string", description = "domain", required = false),
                                ToolParameterSchema(name = "cookies", type = "string", description = "cookies", required = false)
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Extended File Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "file_exists",
                            description = "Check if a file or directory exists.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "target path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "move_file",
                            description = "Move or rename a file or directory.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "source path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "destination path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "copy_file",
                            description = "Copy a file or directory. Supports cross-environment copying between Android and Linux.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "source path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "destination path", required = true),
                                ToolParameterSchema(name = "recursive", type = "boolean", description = "boolean", required = false, default = "false"),
                                ToolParameterSchema(name = "source_environment", type = "string", description = "optional, \"android\" or \"linux\"", required = false, default = "\"android\""),
                                ToolParameterSchema(name = "dest_environment", type = "string", description = "optional, \"android\" or \"linux\". For cross-environment copy (e.g., Android → Linux or Linux → Android), specify both source_environment and dest_environment", required = false, default = "\"android\"")
                            )
                        ),
                        ToolPrompt(
                            name = "file_info",
                            description = "Get detailed information about a file or directory including type, size, permissions, owner, group, and last modified time.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "target path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "zip_files",
                            description = "Compress files or directories.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "path to compress", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "output zip file", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "unzip_files",
                            description = "Extract a zip file.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "zip file path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "extract path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "open_file",
                            description = "Open a file using the system's default application.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "file path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "share_file",
                            description = "Share a file with other applications.",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "file path", required = true),
                                ToolParameterSchema(name = "title", type = "string", description = "optional share title", required = false, default = "\"Share File\"")
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Tasker Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "trigger_tasker_event",
                            description = "Trigger a Tasker event.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "task_type",
                                        type = "string",
                                        description = "Tasker event type",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "arg1",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg2",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg3",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg4",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg5",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "args_json",
                                        type = "string",
                                        description = "optional, JSON object string",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Chat Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "start_chat_service",
                            description = "Start the floating chat service.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "initial_mode",
                                        type = "string",
                                        description = "optional, initial floating mode: WINDOW, BALL, VOICE_BALL, FULLSCREEN, RESULT_DISPLAY, SCREEN_OCR",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "auto_enter_voice_chat",
                                        type = "boolean",
                                        description = "optional, if true then enter voice mode automatically when opening FULLSCREEN",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "timeout_ms",
                                        type = "integer",
                                        description = "optional, auto close the floating window after this timeout (milliseconds). <=0 disables auto-exit.",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "keep_if_exists",
                                        type = "boolean",
                                        description = "optional, if true and service already running, do not force floating window mode change",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "agent_mode",
                                        type = "string",
                                        description = "optional, for future use",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "stop_chat_service",
                            description = "Stop the floating chat service.",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "create_new_chat",
                            description = "Create a new chat.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "group",
                                        type = "string",
                                        description = "optional group name for the new chat",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "set_as_current_chat",
                                        type = "boolean",
                                        description = "optional, whether to switch to the new chat (default true)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "character_card_id",
                                        type = "string",
                                        description = "optional, character card id to bind for the new chat",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_chats",
                            description = "List chats (supports filtering and sorting).",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "query",
                                        type = "string",
                                        description = "optional, title keyword filter",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "match",
                                        type = "string",
                                        description = "optional, contains | exact | regex (default contains)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional, max results (default 50)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sort_by",
                                        type = "string",
                                        description = "optional, updatedAt | createdAt | messageCount (default updatedAt)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sort_order",
                                        type = "string",
                                        description = "optional, asc | desc (default desc)",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "find_chat",
                            description = "Find a chat by title and return its info.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "query",
                                        type = "string",
                                        description = "title keyword/regex",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "match",
                                        type = "string",
                                        description = "optional, contains | exact | regex (default contains)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "index",
                                        type = "integer",
                                        description = "optional, pick Nth match (default 0)",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "agent_status",
                            description = "Check a chat's input processing status.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "target chat id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "switch_chat",
                            description = "Switch to a chat.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "target chat id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_message_to_ai",
                            description = "Send a user message to AI.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "message content",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "optional, target chat id",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "role_card_id",
                                        type = "string",
                                        description = "optional, role card id to use for this send",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sender_name",
                                        type = "string",
                                        description = "optional, display name of the sender when AI sends as user",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_character_cards",
                            description = "List all role cards.",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "get_chat_messages",
                            description = "Get messages from a specific chat (cross-chat history read).",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "target chat id",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "order",
                                        type = "string",
                                        description = "optional, asc/desc (default desc)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional, number of messages to return (default 20, max 200)",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Bot Management Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "create_bot",
                            description = "Create a new bot with a pre-configured prompt and trigger. Bots are persistent AI agents triggered by schedule / webhook / MCP event / Composio event / manual.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "name",
                                        type = "string",
                                        description = "human-readable bot name",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "prompt",
                                        type = "string",
                                        description = "the bot's pre-configured initial user message (instructions for what the bot should do)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_type",
                                        type = "string",
                                        description = "one of: MANUAL, SCHEDULED, WEBHOOK, MCP_EVENT, COMPOSIO_EVENT",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_spec",
                                        type = "string",
                                        description = "EXACT JSON for trigger_type. For MANUAL: {\"type\":\"None\"}. For SCHEDULED: {\"type\":\"Schedule\",\"cronExpression\":\"0 9 * * *\",\"timezone\":\"UTC\"}. For WEBHOOK: {\"type\":\"Webhook\",\"path\":\"/my-bot\",\"secret\":\"...\"}. For MCP_EVENT: {\"type\":\"McpEvent\",\"mcpServerId\":\"...\",\"eventName\":\"...\"}. For COMPOSIO_EVENT: {\"type\":\"ComposioEvent\",\"toolkit\":\"...\",\"triggerName\":\"...\"}. CRITICAL: use EXACTLY these JSON keys — type must be the class name (None/Schedule/Webhook/McpEvent/ComposioEvent), not the trigger_type enum value. Use camelCase field names (cronExpression not cron_expression).",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_bots",
                            description = "List all configured bots.",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "get_bot",
                            description = "Get full configuration of a bot including its trigger spec.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "the bot id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "trigger_bot",
                            description = "Fire a bot immediately regardless of its configured trigger type. Per spec, any bot can be triggered on-demand by user or by you.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "the bot id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "update_bot",
                            description = "Update an existing bot. Pass bot_id plus any of name, prompt, trigger_type, trigger_spec. Unspecified fields keep their current values.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "the bot id",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "name",
                                        type = "string",
                                        description = "new bot name (optional)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "prompt",
                                        type = "string",
                                        description = "new bot prompt (optional)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_type",
                                        type = "string",
                                        description = "new trigger type (optional)",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_spec",
                                        type = "string",
                                        description = "new trigger spec (optional)",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "delete_bot",
                            description = "Delete a bot. Cancels any pending SCHEDULED / WEBHOOK triggers. Past runs remain visible on the Tasks page.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "the bot id",
                                        required = true
                                    )
                                )
                        ),
                    )
            ),

            SystemToolPromptCategory(
                categoryName = "Approval Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "request_approval",
                            description = "Request human or head-agent approval for a consequential decision. The request appears in the Tasks page Pending Approvals section. The user (or a running head-agent) responds, and a follow-up run in the same chatId carries the response.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "question",
                                        type = "string",
                                        description = "the decision you need approved (required)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "run_id",
                                        type = "string",
                                        description = "your current run id (from the [Run context] block in your initial message)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "your current chat id (from the [Run context] block)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "your current bot id, or empty string for head-agent runs (from [Run context])",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "provide_approval",
                            description = "Answer a pending approval request. Use this when you (the head chat agent) see a pending request from another run and want to decide on the user behalf. The original requesting run continues via a follow-up run in the same chatId.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "approval_id",
                                        type = "string",
                                        description = "the id of the pending approval to answer (from list_pending_approvals)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "response",
                                        type = "string",
                                        description = "your decision (required)",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_pending_approvals",
                            description = "List all approval requests awaiting human or head-agent decision.",
                            parametersStructured = listOf()
                        )
                    )
            ),

            SystemToolPromptCategory(
                categoryName = "Internal File Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "read_file_full",
                            description = "Read the full content of a file without enforcing size limit.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional, \"android\" (default) or \"linux\"",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "text_only",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "read_file_binary",
                            description = "Read binary file and return base64 content.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional, \"android\" (default) or \"linux\"",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "write_file",
                            description = "Write content to a file.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "content",
                                        type = "string",
                                        description = "file content",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "append",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional, \"android\" (default) or \"linux\"",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "write_file_binary",
                            description = "Write base64 content to a binary file.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "base64Content",
                                        type = "string",
                                        description = "base64 encoded content",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional, \"android\" (default) or \"linux\"",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Subagent Delegation Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "delegate_subagent",
                            description = "Delegate a sub-task to a subagent (Hermes-style). Same system prompts, tools, and LLM config as you; only the initial message differs.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "task_description",
                                        type = "string",
                                        description = "the subtask to delegate to the subagent (becomes its initial user message)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "parent_depth",
                                        type = "string",
                                        description = "current nesting depth (1 for top-level subagent). Omit if you are the head agent.",
                                        required = false
                                    )
                                )
                        )
                    )
            ),

            SystemToolPromptCategory(
                categoryName = "Internal System Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "close_all_virtual_displays",
                            description = "Close all virtual display overlays.",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "modify_system_setting",
                            description = "Modify a system setting.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "setting",
                                        type = "string",
                                        description = "setting key (alias: key)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "value",
                                        type = "string",
                                        description = "setting value",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "namespace",
                                        type = "string",
                                        description = "optional, system/secure/global",
                                        required = false,
                                        default = "system"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_system_setting",
                            description = "Get a system setting.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "setting",
                                        type = "string",
                                        description = "setting key (alias: key)",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "namespace",
                                        type = "string",
                                        description = "optional, system/secure/global",
                                        required = false,
                                        default = "system"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "install_app",
                            description = "Request installing an APK.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "APK file path (alias: path)",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "uninstall_app",
                            description = "Request uninstalling an app.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app package name",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_installed_apps",
                            description = "List installed apps.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "include_system_apps",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "start_app",
                            description = "Start an app.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app package name",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "activity",
                                        type = "string",
                                        description = "optional, activity class name",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "stop_app",
                            description = "Stop an app background process.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app package name",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_notifications",
                            description = "Get device notifications.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional",
                                        required = false,
                                        default = "10"
                                    ),
                                    ToolParameterSchema(
                                        name = "include_ongoing",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "toast",
                            description = "Show a short toast message on the device.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "toast text",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_notification",
                            description = "Send a notification using the AI reply completion notification channel.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "title",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "notification body",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_device_location",
                            description = "Get device location.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "timeout",
                                        type = "integer",
                                        description = "optional, seconds",
                                        required = false,
                                        default = "10"
                                    ),
                                    ToolParameterSchema(
                                        name = "high_accuracy",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "include_address",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "true"
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "FFmpeg Tools",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "ffmpeg_execute",
                            description = "Execute an FFmpeg command.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "ffmpeg command",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "ffmpeg_info",
                            description = "Get FFmpeg information.",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "ffmpeg_convert",
                            description = "Convert a video file using FFmpeg.",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "input_path",
                                        type = "string",
                                        description = "input file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "output_path",
                                        type = "string",
                                        description = "output file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "format",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "resolution",
                                        type = "string",
                                        description = "optional, e.g. 1280x720",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "bitrate",
                                        type = "string",
                                        description = "optional, e.g. 1000k",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "audio_codec",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "video_codec",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    )
                                )
                        )
                    )
            )
        )

    val internalToolCategoriesCn: List<SystemToolPromptCategory> =
        listOf(
            SystemToolPromptCategory(
                categoryName = "internaltool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "execute_shell",
                            description = "device Shell command。defaultinappsessionmedium。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "wantcommand",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "optional：session ID",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "create_terminal_session",
                            description = "createorgetsession。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_name",
                                        type = "string",
                                        description = "sessionname",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "execute_in_terminal_session",
                            description = "insessionmediumcommand，nextbackcompleteoutput。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "session ID",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "wantcommand",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "timeout_ms",
                                        type = "integer",
                                        description = "optional，timeoutwhenbetween（）",
                                        required = false,
                                        default = "1800000"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "close_terminal_session",
                            description = "offsession。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "session_id",
                                        type = "string",
                                        description = "session ID",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "calculate",
                            description = "。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "expression",
                                        type = "string",
                                        description = "，e.g. \"(1+2)*3\"",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "execute_intent",
                            description = " Android Intent（activity/broadcast/service）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "action",
                                        type = "string",
                                        description = "optional，Intent action",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "uri",
                                        type = "string",
                                        description = "optional，data URI",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "package",
                                        type = "string",
                                        description = "optional，",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "component",
                                        type = "string",
                                        description = "optional，\"package/class\" format",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "type",
                                        type = "string",
                                        description = "optional，activity/broadcast/service",
                                        required = false,
                                        default = "activity"
                                    ),
                                    ToolParameterSchema(
                                        name = "flags",
                                        type = "string",
                                        description = "optional，flag array JSON string（orsimple）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extras",
                                        type = "string",
                                        description = "optional，extras  JSON objectstring",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_broadcast",
                            description = "send Intent。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "action",
                                        type = "string",
                                        description = "required， action",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "uri",
                                        type = "string",
                                        description = "optional，data URI",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "package",
                                        type = "string",
                                        description = "optional，",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "component",
                                        type = "string",
                                        description = "optional，\"package/class\" format",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extras",
                                        type = "string",
                                        description = "optional，extras  JSON objectstring",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_key",
                                        type = "string",
                                        description = "optional，simplestring extra  key",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_value",
                                        type = "string",
                                        description = "optional，simplestring extra  value",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_key2",
                                        type = "string",
                                        description = "optional，string extra  key",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "extra_value2",
                                        type = "string",
                                        description = "optional，string extra  value",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "device_info",
                            description = "getdeviceinformation。",
                            parametersStructured = listOf()
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "tool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "create_memory",
                            description = "inmediumcreatenewnode。whenyousaveimportantinformationwillwhenusing。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "title", type = "string", description = "need, string", required = true),
                                ToolParameterSchema(name = "content", type = "string", description = "need, string", required = true),
                                ToolParameterSchema(name = "content_type", type = "string", description = "optional", required = false, default = "\"text/plain\""),
                                ToolParameterSchema(name = "source", type = "string", description = "optional", required = false, default = "\"ai_created\""),
                                ToolParameterSchema(name = "folder_path", type = "string", description = "optional", required = false, default = "\"\"")
                            )
                        ),
                        ToolPrompt(
                            name = "update_memory",
                            description = "viatitleupdatenownode。used fornowcontentordata。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "old_title", type = "string", description = "need, string，used foridentify", required = true),
                                ToolParameterSchema(name = "new_title", type = "string", description = "optional, string, whennewtitle", required = false),
                                ToolParameterSchema(name = "content", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "content_type", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "source", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "credibility", type = "number", description = "optional,  0-1", required = false),
                                ToolParameterSchema(name = "importance", type = "number", description = "optional,  0-1", required = false),
                                ToolParameterSchema(name = "folder_path", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "tags", type = "string", description = "optional, string", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "delete_memory",
                            description = "viatitlefrommediumdeletenode。using，thisnotcan。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "title", type = "string", description = "need, string，used foridentify", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "link_memories",
                            description = "inmediumbetweencreatelink。used forrelated、actuallyorinformationsegmentbetweenoff。atbuildknowidentifygraphend，withmoreandunderstand。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source_title", type = "string", description = "need, string, title", required = true),
                                ToolParameterSchema(name = "target_title", type = "string", description = "need, string, title", required = true),
                                ToolParameterSchema(name = "link_type", type = "string", description = "optional, string, offtype，e.g.\"related\"（related）、\"causes\"（）、\"explains\"（understand）、\"part_of\"（partial）、\"contradicts\"（）etc.", required = false, default = "\"related\""),
                                ToolParameterSchema(name = "weight", type = "number", description = "optional,  0.0-1.0, link，1.0most", required = false, default = "0.7"),
                                ToolParameterSchema(name = "description", type = "string", description = "optional, string, aboutoffoutercontext", required = false, default = "\"\"")
                            )
                        ),
                        ToolPrompt(
                            name = "update_user_preferences",
                            description = "updateuserinformation。whenyouunderstandtousernewinformationwhenusing（e.g.day、、、、orAI）。i.e.updatenoneneedwaitautosystem。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "birth_date", type = "integer", description = "optional, Unixwhenbetween，", required = false),
                                ToolParameterSchema(name = "gender", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "personality", type = "string", description = "optional, descriptionstring", required = false),
                                ToolParameterSchema(name = "identity", type = "string", description = "optional, description/rolestring", required = false),
                                ToolParameterSchema(name = "occupation", type = "string", description = "optional, string", required = false),
                                ToolParameterSchema(name = "ai_style", type = "string", description = "optional, descriptionAIstring. missingparameters", required = false)
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = " HTTP tool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "http_request",
                            description = "sendHTTPrequest。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "url", type = "string", description = "url", required = true),
                                ToolParameterSchema(name = "method", type = "string", description = "GET/POST/PUT/DELETE", required = true),
                                ToolParameterSchema(name = "headers", type = "string", description = "headers", required = false),
                                ToolParameterSchema(name = "body", type = "string", description = "body", required = false),
                                ToolParameterSchema(name = "body_type", type = "string", description = "json/form/text/xml", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "multipart_request",
                            description = "uploadfile。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "url", type = "string", description = "url", required = true),
                                ToolParameterSchema(name = "method", type = "string", description = "POST/PUT", required = true),
                                ToolParameterSchema(name = "headers", type = "string", description = "headers", required = false),
                                ToolParameterSchema(name = "form_data", type = "string", description = "form_data", required = false),
                                ToolParameterSchema(name = "files", type = "string", description = "JSONarraystring。eachyesobject: {\"field_name\": string, \"file_path\": string, optional \"content_type\": string, optional \"file_name\": string}", required = false)
                            )
                        ),
                        ToolPrompt(
                            name = "manage_cookies",
                            description = "cookies。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "action", type = "string", description = "get/set/clear", required = true),
                                ToolParameterSchema(name = "domain", type = "string", description = "domain", required = false),
                                ToolParameterSchema(name = "cookies", type = "string", description = "cookies", required = false)
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "filetool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "file_exists",
                            description = "checkfileordirectoryyesnoin。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "move_file",
                            description = "orfileordirectory。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "copy_file",
                            description = "copyfileordirectory。supportAndroidandLinuxbetweenenvironmentcopy。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "path", required = true),
                                ToolParameterSchema(name = "recursive", type = "boolean", description = "value", required = false, default = "false"),
                                ToolParameterSchema(name = "source_environment", type = "string", description = "optional，\"android\"or\"linux\"", required = false, default = "\"android\""),
                                ToolParameterSchema(name = "dest_environment", type = "string", description = "optional，\"android\"or\"linux\"。environmentcopy（e.g.Android → LinuxorLinux → Android）when，needsource_environmentanddest_environment", required = false, default = "\"android\"")
                            )
                        ),
                        ToolPrompt(
                            name = "file_info",
                            description = "getfileordirectorydetailedinformation，includingtype、largesmall、permission、、andfinallywhenbetween。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "zip_files",
                            description = "compressfileordirectory。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "wantcompresspath", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "outputzipfile", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "unzip_files",
                            description = "decompresszipfile。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "source", type = "string", description = "zipfile path", required = true),
                                ToolParameterSchema(name = "destination", type = "string", description = "decompresspath", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "open_file",
                            description = "usingsystemdefaultappprogramopenfile。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "file path", required = true)
                            )
                        ),
                        ToolPrompt(
                            name = "share_file",
                            description = "andotherappprogramfile。",
                            parametersStructured = listOf(
                                ToolParameterSchema(name = "path", type = "string", description = "file path", required = true),
                                ToolParameterSchema(name = "title", type = "string", description = "optionaltitle", required = false, default = "\"Share File\"")
                            )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Tasker tool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "trigger_tasker_event",
                            description = "trigger Tasker event。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "task_type",
                                        type = "string",
                                        description = "Tasker eventtype",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "arg1",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg2",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg3",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg4",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "arg5",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "args_json",
                                        type = "string",
                                        description = "optional，JSON objectstring",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "chattool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "start_chat_service",
                            description = "startchatservice（floating window）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "initial_mode",
                                        type = "string",
                                        description = "optional，startmode：WINDOW, BALL, VOICE_BALL, FULLSCREEN, RESULT_DISPLAY, SCREEN_OCR",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "auto_enter_voice_chat",
                                        type = "boolean",
                                        description = "optional，for true wheninopen FULLSCREEN whenautointomode",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "timeout_ms",
                                        type = "integer",
                                        description = "optional，timeoutbackautoofffloating window（），<=0 disableautooff",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "keep_if_exists",
                                        type = "boolean",
                                        description = "optional，servicealreadyinnotfloating windowmode",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "stop_chat_service",
                            description = "stopchatservice（floating window）。",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "create_new_chat",
                            description = "createnewchat。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "group",
                                        type = "string",
                                        description = "newchat（optional）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "set_as_current_chat",
                                        type = "boolean",
                                        description = "optional，yesnotonewchat（default true）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "character_card_id",
                                        type = "string",
                                        description = "optional，createchatwhenrole ID",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_chats",
                            description = "outchat（supportand）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "query",
                                        type = "string",
                                        description = "optional，titleoffkey",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "match",
                                        type = "string",
                                        description = "optional，contains | exact | regex（default contains）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional，mostmanybackitem（default 50）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sort_by",
                                        type = "string",
                                        description = "optional，updatedAt | createdAt | messageCount（default updatedAt）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sort_order",
                                        type = "string",
                                        description = "optional，asc | desc（default desc）",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "find_chat",
                            description = "pertitlechatbackitsinformation。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "query",
                                        type = "string",
                                        description = "titleoffkey/correct",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "match",
                                        type = "string",
                                        description = "optional，contains | exact | regex（default contains）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "index",
                                        type = "integer",
                                        description = "optional，select N （default 0）",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "agent_status",
                            description = "chatinputprocessstate。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "chat ID",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "switch_chat",
                            description = "tochat。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "chat ID",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_message_to_ai",
                            description = " AI sendmessage。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "messagecontent",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "optional，chat ID",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "role_card_id",
                                        type = "string",
                                        description = "optional，nextsendusingrole ID",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "sender_name",
                                        type = "string",
                                        description = "optional，whenwithusersendwhenshowname",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_character_cards",
                            description = "outrole。",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "get_chat_messages",
                            description = "chatmessagecontent（）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "chat_id",
                                        type = "string",
                                        description = "chat ID",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "order",
                                        type = "string",
                                        description = "optional，asc/desc（default desc）",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional，backmessageitem（default20，mostlarge200）",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "Bottool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "create_bot",
                            description = "createnewbot。BotyesconfigurationpromptandtriggerAI Agent，canbyscheduled/Webhook/MCPevent/Composioevent/manualtrigger。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "name",
                                        type = "string",
                                        description = "botname",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "prompt",
                                        type = "string",
                                        description = "botconfigurationstartusermessage",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_type",
                                        type = "string",
                                        description = "MANUAL/SCHEDULED/WEBHOOK/MCP_EVENT/COMPOSIO_EVENT ",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "trigger_spec",
                                        type = "string",
                                        description = "MANUALpair: {\"type\":\"None\"}. SCHEDULEDpair: {\"type\":\"Schedule\",\"cronExpression\":\"0 9 * * *\",\"timezone\":\"UTC\"}. WEBHOOKpair: {\"type\":\"Webhook\",\"path\":\"/my-bot\",\"secret\":\"...\"}. MCP_EVENTpair: {\"type\":\"McpEvent\",\"mcpServerId\":\"...\",\"eventName\":\"...\"}. COMPOSIO_EVENTpair: {\"type\":\"ComposioEvent\",\"toolkit\":\"...\",\"triggerName\":\"...\"}. note: typevalueyesclass(None/Schedule/Webhook/McpEvent/ComposioEvent)，fieldusing(cronExpression)",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_bots",
                            description = "outbot。",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "get_bot",
                            description = "bot。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "bot id",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "trigger_bot",
                            description = "i.e.triggerbot，noneitstrigger_type。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "bot_id",
                                        type = "string",
                                        description = "bot id",
                                        required = true
                                    )
                                )
                        )
                    )
            ),

            SystemToolPromptCategory(
                categoryName = "internalfiletool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "read_file_full",
                            description = "completefilecontent（notlargesmall）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional，\"android\"（default）or \"linux\"",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "text_only",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "read_file_binary",
                            description = "intofileback Base64 content。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional，\"android\"（default）or \"linux\"",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "write_file",
                            description = "filecontent。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "content",
                                        type = "string",
                                        description = "filecontent",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "append",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional，\"android\"（default）or \"linux\"",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "write_file_binary",
                            description = "will Base64 contentintofile。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "file path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "base64Content",
                                        type = "string",
                                        description = "Base64 encodecontent",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "environment",
                                        type = "string",
                                        description = "optional，\"android\"（default）or \"linux\"",
                                        required = false
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "internalsystemtool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "close_all_virtual_displays",
                            description = "off。",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "modify_system_setting",
                            description = "systemsettings。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "setting",
                                        type = "string",
                                        description = "settingsitem key（：key）",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "value",
                                        type = "string",
                                        description = "settingsvalue",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "namespace",
                                        type = "string",
                                        description = "optional，system/secure/global",
                                        required = false,
                                        default = "system"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_system_setting",
                            description = "getsystemsettings。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "setting",
                                        type = "string",
                                        description = "settingsitem key（：key）",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "namespace",
                                        type = "string",
                                        description = "optional，system/secure/global",
                                        required = false,
                                        default = "system"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "install_app",
                            description = "requestinstall APK（needwantuserconfirm）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "path",
                                        type = "string",
                                        description = "APK file path（：path）",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "uninstall_app",
                            description = "requestuninstallapp（needwantuserconfirm）。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "list_installed_apps",
                            description = "outinstalledapp。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "include_system_apps",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "start_app",
                            description = "startapp。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "activity",
                                        type = "string",
                                        description = "optional，Activity class",
                                        required = false
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "stop_app",
                            description = "stopappbackinto。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "package_name",
                                        type = "string",
                                        description = "app",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_notifications",
                            description = "getdevicenotify。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "limit",
                                        type = "integer",
                                        description = "optional",
                                        required = false,
                                        default = "10"
                                    ),
                                    ToolParameterSchema(
                                        name = "include_ongoing",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "toast",
                            description = "indeviceupshow Toast 。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "Toast text",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "send_notification",
                            description = "using AI timecomplexdonenotifythroughsendnotify。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "title",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "message",
                                        type = "string",
                                        description = "notifycontent",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "get_device_location",
                            description = "getdeviceinformation。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "timeout",
                                        type = "integer",
                                        description = "optional，timeout（）",
                                        required = false,
                                        default = "10"
                                    ),
                                    ToolParameterSchema(
                                        name = "high_accuracy",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "false"
                                    ),
                                    ToolParameterSchema(
                                        name = "include_address",
                                        type = "boolean",
                                        description = "optional",
                                        required = false,
                                        default = "true"
                                    )
                                )
                        )
                    )
            ),
            SystemToolPromptCategory(
                categoryName = "FFmpeg tool",
                tools =
                    listOf(
                        ToolPrompt(
                            name = "ffmpeg_execute",
                            description = " FFmpeg command。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "command",
                                        type = "string",
                                        description = "FFmpeg command",
                                        required = true
                                    )
                                )
                        ),
                        ToolPrompt(
                            name = "ffmpeg_info",
                            description = "get FFmpeg information。",
                            parametersStructured = listOf()
                        ),
                        ToolPrompt(
                            name = "ffmpeg_convert",
                            description = "using FFmpeg convertvideofile。",
                            parametersStructured =
                                listOf(
                                    ToolParameterSchema(
                                        name = "input_path",
                                        type = "string",
                                        description = "inputfile path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "output_path",
                                        type = "string",
                                        description = "outputfile path",
                                        required = true
                                    ),
                                    ToolParameterSchema(
                                        name = "format",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "resolution",
                                        type = "string",
                                        description = "optional，e.g. 1280x720",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "bitrate",
                                        type = "string",
                                        description = "optional，e.g. 1000k",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "audio_codec",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    ),
                                    ToolParameterSchema(
                                        name = "video_codec",
                                        type = "string",
                                        description = "optional",
                                        required = false
                                    )
                                )
                        )
                    )
            )
        )
}
