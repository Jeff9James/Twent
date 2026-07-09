package com.twent.core.bots

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Tool-side facade: the [com.twent.core.tools.AIToolHandler.registerTool] entries
 * delegate their executors to this object so the chat AI Agent can manage bots.
 *
 * Four tools are exposed:
 *
 * - `create_bot(name, prompt, trigger_type, trigger_spec_json, agent_type)` — creates a new
 *   bot. The chat agent uses this to translate a non-technical user's "remind me to drink
 *   water every hour" into a concrete [Bot] config (SCHEDULED trigger, cron `0 * * * *`).
 *   When `agent_type` is "OVERLAY", the bot runs through the overlay voice agent instead
 *   of the AI Chat agent.
 *
 * - `list_bots()` — returns all configured bots as a summary list. Lets the chat agent
 *   reason about what's already configured before creating duplicates.
 *
 * - `get_bot(bot_id)` — returns a single bot's full config (including trigger spec).
 *
 * - `trigger_bot(bot_id)` — fires a bot immediately, regardless of its trigger type. Per the
 *   user's spec: "regardless of whether or not a 'bot' is manull-trigger-based or not, if
 *   the user or the AI Agent want to trigger a specific bot at any given time, they BOTH
 *   are free to do so."
 *   When the bot's [Bot.agentType] is [AgentType.OVERLAY], the overlay voice agent is
 *   launched with the bot's prompt auto-inserted instead of running through AgentRunExecutor.
 *
 * Each public method matches the `ToolExecutor.invoke(AITool): ToolResult` signature so it
 * can be passed directly to `handler.registerTool(...)`.
 *
 * Why this lives in `core/bots/` (not `core/tools/`): the tools ARE the bots feature's
 * chat-side surface. Co-locating keeps the surface area in one place — adding a new
 * bot-related tool only touches this directory.
 */
class BotTools(private val context: Context) {

    private val repository = BotRepository.getInstance(context)
    private val executor = AgentRunExecutor(context)

    /**
     * Tool executor: create_bot. Validates the JSON-encoded [TriggerSpec] matches the
     * requested [TriggerType] (the repository will reject mismatches anyway; we surface a
     * friendlier error here). Accepts optional `agent_type` parameter (default AI_CHAT).
     */
    fun createBot(tool: AITool): ToolResult {
        val name = tool.parameters.find { it.name == "name" }?.value ?: ""
        val prompt = tool.parameters.find { it.name == "prompt" }?.value ?: ""
        val triggerTypeStr = tool.parameters.find { it.name == "trigger_type" }?.value ?: ""
        val triggerSpecJson = tool.parameters.find { it.name == "trigger_spec" }?.value ?: "{}"
        val agentTypeStr = tool.parameters.find { it.name == "agent_type" }?.value ?: "AI_CHAT"

        val agentType = runCatching { AgentType.valueOf(agentTypeStr.uppercase()) }
            .getOrNull()
            ?: return failure(tool, "agent_type must be one of ${AgentType.values().joinToString { it.name }}")

        val triggerType = runCatching { TriggerType.valueOf(triggerTypeStr.uppercase()) }
            .getOrNull()
            ?: return failure(tool, "trigger_type must be one of ${TriggerType.values().joinToString { it.name }}")

        val triggerSpec = runCatching {
            parseTriggerSpec(triggerType, triggerSpecJson)
        }.getOrElse { e ->
            return failure(tool, "trigger_spec JSON is invalid: ${e.message}")
        }

        val bot = Bot(
            name = name,
            prompt = prompt,
            agentType = agentType,
            triggerType = triggerType,
            triggerSpec = triggerSpec,
            createdBy = CreatedBy.AGENT,
        )

        return runBlocking { repository.createBot(bot) }.fold(
            onSuccess = {
                AppLogger.d(TAG, "create_bot: created ${it.id} (${it.name}) agent=${it.agentType}")
                // If the bot is SCHEDULED, register it with WorkManager immediately so the
                // user doesn't have to restart the app for the first scheduled run to occur.
                if (it.triggerType == com.twent.core.bots.TriggerType.SCHEDULED) {
                    val scheduled = com.twent.core.bots.BotScheduler.scheduleBot(context, it)
                    if (!scheduled) {
                        AppLogger.w(TAG, "create_bot: bot ${it.id} cron unparseable; bot will not auto-fire")
                    }
                }
                // If the bot is WEBHOOK, re-reconcile the server routes so the new path is
                // live without an app restart.
                if (it.triggerType == com.twent.core.bots.TriggerType.WEBHOOK) {
                    com.twent.core.bots.WebhookServer.getInstance(context)
                        .reconcileRoutes()
                }
                val agentLabel = if (it.agentType == AgentType.OVERLAY) "overlay" else "chat"
                success(tool, "Bot created: id=${it.id} name=${it.name} trigger=${it.triggerType} agent=$agentLabel")
            },
            onFailure = { failure(tool, it.message ?: "unknown error") },
        )
    }

    /** Tool executor: list_bots. Returns a one-line-per-bot summary. */
    fun listBots(tool: AITool): ToolResult {
        val bots = runBlocking { repository.getAllBots() }.getOrNull().orEmpty()
        if (bots.isEmpty()) {
            return success(tool, "No bots configured. Use create_bot to add one.")
        }
        val sb = StringBuilder("Bots (${bots.size}):\n")
        bots.forEach { bot ->
            val agentLabel = if (bot.agentType == AgentType.OVERLAY) "overlay" else "chat"
            sb.appendLine("- ${bot.id}  name=\"${bot.name}\"  agent=$agentLabel  trigger=${bot.triggerType}  status=${bot.status}  nextRunAt=${bot.nextRunAt ?: "(none)"}")
        }
        return success(tool, sb.toString().trim())
    }

    /** Tool executor: get_bot. Returns the full config including trigger spec JSON. */
    fun getBot(tool: AITool): ToolResult {
        val id = tool.parameters.find { it.name == "bot_id" }?.value ?: ""
        if (id.isBlank()) return failure(tool, "bot_id is required")
        val bot = runBlocking { repository.getBotById(id) }.getOrNull()
            ?: return failure(tool, "Bot not found: $id")
        val specJson = JsonLenient.encodeToString(TriggerSpec.serializer(), bot.triggerSpec)
        val promptPreview = bot.prompt.take(200) + if (bot.prompt.length > 200) "…" else ""
        val agentLabel = if (bot.agentType == AgentType.OVERLAY) "overlay" else "chat"
        return success(
            tool,
            "Bot ${bot.id}\n  name=${bot.name}\n  agent=$agentLabel\n  trigger_type=${bot.triggerType}\n  trigger_spec=$specJson\n  status=${bot.status}\n  nextRunAt=${bot.nextRunAt ?: "(none)"}\n  prompt=\"$promptPreview\""
        )
    }

    /**
     * Tool executor: trigger_bot. Fires a bot immediately by starting a new [AgentRun] and
     * collecting the response. Returns the bot's final message.
     *
     * When the bot's [Bot.agentType] is [AgentType.OVERLAY], the overlay voice agent is
     * launched with the bot's prompt auto-inserted via Intent extra, and a status message
     * is returned (the overlay runs asynchronously).
     *
     * Note: the chat agent's tool call is BLOCKING on this — it awaits the full run. For
     * long-running bots the chat agent should be patient (the LLM runtime handles timeouts
     * on its own end). If a bot fires and pauses for `request_approval`, this call returns
     * a status message instead of hanging — full pause/resume comes in the approval-
     * mechanism iteration.
     */
    fun triggerBot(tool: AITool): ToolResult {
        val id = tool.parameters.find { it.name == "bot_id" }?.value ?: ""
        if (id.isBlank()) return failure(tool, "bot_id is required")
        val bot = runBlocking { repository.getBotById(id) }.getOrNull()
            ?: return failure(tool, "Bot not found: $id")

        // OVERLAY agent: launch ConversationalAgentService with the bot's prompt
        if (bot.agentType == AgentType.OVERLAY) {
            return triggerOverlayBot(tool, bot)
        }

        // AI_CHAT agent: existing path via AgentRunExecutor
        val run = AgentRun(
            botId = bot.id,
            initialMessage = bot.prompt,
            isSubTask = true,  // bot is triggered from chat — the chat already owns the foreground service slot
        )
        AppLogger.d(TAG, "trigger_bot: firing ${bot.id} (${bot.name}) as run ${run.runId} via AI_CHAT")

        return runCatching {
            runBlocking(Dispatchers.IO) { executor.execute(run).first() }
        }.fold(
            onSuccess = { result ->
                AppLogger.d(TAG, "trigger_bot: ${bot.id} completed in ${result.durationMs}ms")
                success(
                    tool,
                    "Bot fired: run_id=${result.runId}\nStatus: ${result.status}\nDuration: ${result.durationMs}ms\n\n${result.finalMessage}"
                )
            },
            onFailure = { e ->
                AppLogger.e(TAG, "trigger_bot: ${bot.id} failed", e)
                failure(tool, "firing bot ${bot.id}: ${e.message ?: "unknown error"}")
            },
        )
    }

    /**
     * Launches the overlay voice agent with the bot's prompt auto-inserted.
     * The overlay runs asynchronously — we return immediately with a status message.
     */
    private fun triggerOverlayBot(tool: AITool, bot: Bot): ToolResult {
        AppLogger.d(TAG, "trigger_bot: launching overlay for ${bot.id} (${bot.name})")

        val serviceIntent = Intent(context, com.twent.voice.ConversationalAgentService::class.java).apply {
            action = ACTION_START_OVERLAY_BOT
            putExtra(EXTRA_INITIAL_PROMPT, bot.prompt)
            putExtra(EXTRA_BOT_ID, bot.id)
            putExtra(EXTRA_BOT_NAME, bot.name)
        }

        return runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }.fold(
            onSuccess = {
                AppLogger.d(TAG, "trigger_bot: overlay launched for ${bot.id}")
                success(
                    tool,
                    "Overlay bot fired: id=${bot.id} name=\"${bot.name}\"\n" +
                        "The overlay voice agent has been launched with the bot's prompt auto-inserted.\n" +
                        "The overlay will process the prompt and execute the task."
                )
            },
            onFailure = { e ->
                AppLogger.e(TAG, "trigger_bot: failed to launch overlay for ${bot.id}", e)
                failure(tool, "Failed to launch overlay agent for bot ${bot.id}: ${e.message ?: "unknown error"}")
            },
        )
    }

    /**
     * Tool executor: update_bot. Mirrors create_bot but for an existing bot id. The AI
     * provides the full updated config; we keep id + createdBy + createdAt from the
     * existing record. On success, dispatcher wiring is rebuilt for the new trigger type
     * (cancel old SCHEDULED, re-reconcile WEBHOOK routes, etc.) — same as the UI form.
     */
    fun updateBot(tool: AITool): ToolResult {
        val id = tool.parameters.find { it.name == "bot_id" }?.value ?: ""
        if (id.isBlank()) return failure(tool, "bot_id is required")

        val existing = runBlocking { repository.getBotById(id) }.getOrNull()
            ?: return failure(tool, "Bot not found: $id")

        val name = tool.parameters.find { it.name == "name" }?.value ?: existing.name
        val prompt = tool.parameters.find { it.name == "prompt" }?.value ?: existing.prompt
        val triggerTypeStr = tool.parameters.find { it.name == "trigger_type" }?.value
            ?: existing.triggerType.name
        val triggerSpecJson = tool.parameters.find { it.name == "trigger_spec" }?.value
            ?: JsonLenient.encodeToString(TriggerSpec.serializer(), existing.triggerSpec)
        val agentTypeStr = tool.parameters.find { it.name == "agent_type" }?.value
            ?: existing.agentType.name

        val agentType = runCatching { AgentType.valueOf(agentTypeStr.uppercase()) }
            .getOrNull()
            ?: return failure(tool, "agent_type must be one of ${AgentType.values().joinToString { it.name }}")

        val triggerType = runCatching { TriggerType.valueOf(triggerTypeStr.uppercase()) }
            .getOrNull()
            ?: return failure(tool, "trigger_type must be one of ${TriggerType.values().joinToString { it.name }}")

        val newSpec = runCatching {
            parseTriggerSpec(triggerType, triggerSpecJson)
        }.getOrElse { e ->
            return failure(tool, "trigger_spec JSON is invalid: ${e.message}")
        }

        val updated = existing.copy(
            name = name.trim().ifBlank { existing.name },
            prompt = prompt.trim().ifBlank { existing.prompt },
            agentType = agentType,
            triggerType = triggerType,
            triggerSpec = newSpec,
            updatedAt = System.currentTimeMillis(),
        )

        return runBlocking { repository.updateBot(updated) }.fold(
            onSuccess = {
                // Tear down old wiring + re-wire for the new trigger type
                when (existing.triggerType) {
                    TriggerType.SCHEDULED -> BotScheduler.cancelBot(context, it.id)
                    TriggerType.WEBHOOK -> WebhookServer.getInstance(context).reconcileRoutes()
                    else -> {}
                }
                when (it.triggerType) {
                    TriggerType.SCHEDULED -> BotScheduler.scheduleBot(context, it)
                    TriggerType.WEBHOOK -> WebhookServer.getInstance(context).reconcileRoutes()
                    TriggerType.MCP_EVENT -> McpEventDispatcher.start()
                    TriggerType.COMPOSIO_EVENT -> ComposioEventDispatcher.start()
                    else -> {}
                }
                AppLogger.d(TAG, "update_bot: updated ${it.id} (${it.name}) agent=${it.agentType}")
                val agentLabel = if (it.agentType == AgentType.OVERLAY) "overlay" else "chat"
                success(tool, "Bot updated: id=${it.id} name=${it.name} trigger=${it.triggerType} agent=$agentLabel")
            },
            onFailure = { failure(tool, it.message ?: "unknown error") },
        )
    }

    /**
     * Tool executor: delete_bot. Mirrors the UI's delete flow: cancel the dispatcher's
     * wiring first, then remove the bot's JSON file.
     */
    fun deleteBot(tool: AITool): ToolResult {
        val id = tool.parameters.find { it.name == "bot_id" }?.value ?: ""
        if (id.isBlank()) return failure(tool, "bot_id is required")

        val existing = runBlocking { repository.getBotById(id) }.getOrNull()
            ?: return failure(tool, "Bot not found: $id")

        return runBlocking { repository.deleteBot(id) }.fold(
            onSuccess = { deleted ->
                if (deleted) {
                    when (existing.triggerType) {
                        TriggerType.SCHEDULED -> BotScheduler.cancelBot(context, id)
                        TriggerType.WEBHOOK -> WebhookServer.getInstance(context).reconcileRoutes()
                        else -> {}
                    }
                    AppLogger.d(TAG, "delete_bot: removed ${existing.id} (${existing.name})")
                    success(tool, "Bot deleted: id=${existing.id} name=${existing.name}. Past runs remain in the timeline.")
                } else {
                    failure(tool, "Bot file existed but delete returned false (concurrent delete?)")
                }
            },
            onFailure = { failure(tool, it.message ?: "unknown error") },
        )
    }

    private fun success(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(message))

    private fun failure(tool: AITool, error: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = error)

    /**
     * Parse a trigger_spec JSON string based on the known [triggerType], avoiding
     * Kotlinx Serialization's polymorphic sealed-class deserializer (which fails with
     * custom Json instances in version 1.5.1).
     */
    private fun parseTriggerSpec(triggerType: TriggerType, json: String): TriggerSpec {
        val obj = kotlinx.serialization.json.Json
            .decodeFromString<kotlinx.serialization.json.JsonObject>(json)
        return when (triggerType) {
            TriggerType.MANUAL -> TriggerSpec.None
            TriggerType.SCHEDULED -> TriggerSpec.Schedule(
                cronExpression = obj["cronExpression"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: cronExpression"),
                timezone = obj["timezone"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: "UTC",
            )
            TriggerType.WEBHOOK -> TriggerSpec.Webhook(
                path = obj["path"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: path"),
                secret = obj["secret"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: "",
            )
            TriggerType.MCP_EVENT -> TriggerSpec.McpEvent(
                mcpServerId = obj["mcpServerId"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: mcpServerId"),
                eventName = obj["eventName"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: eventName"),
            )
            TriggerType.COMPOSIO_EVENT -> TriggerSpec.ComposioEvent(
                toolkit = obj["toolkit"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: toolkit"),
                triggerName = obj["triggerName"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: triggerName"),
            )
        }
    }

    companion object {
        private const val TAG = "BotTools"

        /** Intent action to start the overlay voice agent with a bot's initial prompt. */
        const val ACTION_START_OVERLAY_BOT = "com.twent.voice.ACTION_START_OVERLAY_BOT"

        /** Intent extra key for the initial prompt to inject into the overlay agent. */
        const val EXTRA_INITIAL_PROMPT = "initial_prompt"

        /** Intent extra key for the bot ID that triggered the overlay. */
        const val EXTRA_BOT_ID = "bot_id"

        /** Intent extra key for the bot name. */
        const val EXTRA_BOT_NAME = "bot_name"

        /**
         * Lenient JSON parser for trigger_spec inputs from the chat agent. Permits unknown
         * keys so the chat agent can include speculative fields without crashing the tool.
         */
        private val JsonLenient = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
