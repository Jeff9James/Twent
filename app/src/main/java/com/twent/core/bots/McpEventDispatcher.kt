package com.twent.core.bots

import android.content.Context
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Dispatcher for bots with TriggerSpec.McpEvent.
 *
 * Status: SCAFFOLD ONLY. The bot data model and trigger discriminator support MCP_EVENT
 * triggers, but the actual event-subscription mechanism is server-specific (most MCP
 * servers Do Not push events; they expose resources and tools). To make an MCP_EVENT bot
 * actually fire, the user must either:
 *
 *   (a) Set up a webhook-bridge MCP server that forwards events to the local WebhookServer
 *       (the simplest workaround — define the bot as WEBHOOK instead of MCP_EVENT, point
 *       the MCP server at it, and you're done), OR
 *   (b) Implement a custom [McpEventSource] that polls a specific MCP server's resource
 *       list and detects changes; register it via [registerEventSource] before the
 *       dispatcher's first poll cycle.
 *
 * This skeleton:
 * - Provides the [registerEventSource] / [unregisterEventSource] extension points
 * - Polls registered event sources on a fixed interval (default 30s)
 * - When an event matches a bot's McpEvent trigger, dispatches an AgentRun
 * - Logs a clear "not configured" warning on first run if no event sources are registered
 *   so the user knows the bot Will Not auto-fire
 *
 * Why we Do Not ship a default event source: there's no standard "subscribe to events"
 * verb in the MCP spec. The standard MCP protocol exposes tools/list, tools/call,
 * resources/list, resources/read, and prompts/(asterisk) — none of which are event
 * subscriptions. Custom event-ubscription semantics are a per-server extension.
 */
object McpEventDispatcher {

    private const val TAG = "McpEventDispatcher"
    private const val DEFAULT_POLL_INTERVAL_MS = 30_000L

    private val state = AtomicReference<State>(State.Stopped)
    private val eventSources = mutableListOf<McpEventSource>()
    private val lock = Any()

    private enum class State { Stopped, Running }

    /**
     * Register an event source. Sources are polled in order; each source emits zero or
     * more [McpEvent]s per poll cycle. Multiple sources may be registered (e.g., one per
     * connected MCP server).
     */
    fun registerEventSource(source: McpEventSource) {
        synchronized(lock) { eventSources.add(source) }
        AppLogger.d(TAG, "Registered event source: ${source.name}")
        // If we already started polling, the new source is included on the next cycle.
    }

    fun unregisterEventSource(name: String) {
        synchronized(lock) { eventSources.removeAll { it.name == name } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastPollHadAnySources = false

    /**
     * Start the polling loop. Idempotent — calling when already running is a no-op.
     */
    fun start() {
        if (state.compareAndSet(State.Stopped, State.Running)) {
            AppLogger.d(TAG, "Starting MCP event poll loop")
            scope.launch {
                while (isActive) {
                    pollOnce()
                    delay(DEFAULT_POLL_INTERVAL_MS)
                }
            }
        }
    }

    fun stop() {
        if (state.compareAndSet(State.Running, State.Stopped)) {
            AppLogger.d(TAG, "Stopping MCP event poll loop")
        }
    }

    fun isRunning(): Boolean = state.get() == State.Running

    private suspend fun pollOnce() {
        val sources = synchronized(lock) { eventSources.toList() }
        if (sources.isEmpty()) {
            if (!lastPollHadAnySources) {
                AppLogger.w(TAG, "No McpEventSource registered. MCP_EVENT bots will not auto-fire. " +
                        "Register one via McpEventDispatcher.registerEventSource() or use a " +
                        "WEBHOOK bot with an MCP server that forwards events to the local HTTP server.")
                lastPollHadAnySources = false
            }
            return
        }
        lastPollHadAnySources = true

        for (source in sources) {
            try {
                val events = source.poll()
                for (event in events) {
                    dispatchMatchingBots(event)
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Poll of source ${source.name} failed: ${e.message}", e)
            }
        }
    }

    private fun dispatchMatchingBots(event: McpEvent) {
        val ctx = lastContext ?: return  // Dispatcher not yet bound to an Application context
        val repository = BotRepository.getInstance(ctx)
        val executor = AgentRunExecutor(ctx)
        val bots = runCatching { kotlinx.coroutines.runBlocking { repository.getAllBots() }.getOrNull().orEmpty() }
            .getOrNull().orEmpty()
        val matching = bots.filter { bot ->
            bot.triggerType == TriggerType.MCP_EVENT &&
            (bot.triggerSpec as? TriggerSpec.McpEvent)?.let { spec ->
                spec.mcpServerId == event.serverId && spec.eventName == event.name
            } == true
        }
        for (bot in matching) {
            AppLogger.d(TAG, "MCP_EVENT bot ${bot.id} fired by ${event.serverId}/${event.name}")
            scope.launch {
                // OVERLAY agent: launch the overlay voice agent
                if (bot.agentType == AgentType.OVERLAY) {
                    val overlayPrompt = bot.prompt + "\n\n[mcp event]\n" + (event.payload?.toString() ?: "")
                    val serviceIntent = android.content.Intent(ctx, com.twent.voice.ConversationalAgentService::class.java).apply {
                        action = BotTools.ACTION_START_OVERLAY_BOT
                        putExtra(BotTools.EXTRA_INITIAL_PROMPT, overlayPrompt)
                        putExtra(BotTools.EXTRA_BOT_ID, bot.id)
                        putExtra(BotTools.EXTRA_BOT_NAME, bot.name)
                    }
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(ctx, serviceIntent)
                        AppLogger.d(TAG, "MCP_EVENT: overlay launched for bot ${bot.id}")
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "MCP_EVENT: failed to launch overlay for bot ${bot.id}", e)
                    }
                    return@launch
                }

                // AI_CHAT agent: existing path
                val run = AgentRun(
                    botId = bot.id,
                    initialMessage = bot.prompt + "\n\n[mcp event]\n" + (event.payload?.toString() ?: ""),
                    isSubTask = false,
                )
                runCatching { executor.execute(run).collect { /* drain */ } }
                    .onFailure { e -> AppLogger.e(TAG, "MCP bot run failed", e) }
            }
        }
    }

    /**
     * An event from an MCP server. [serverId] matches the bot's mcpServerId field; [name]
     * matches the eventName; [payload] is the optional JSON payload forwarded as context
     * to the bot's prompt.
     */
    data class McpEvent(
        val serverId: String,
        val name: String,
        val payload: Any? = null,
    )

    /**
     * Implement and register to feed events into the dispatcher. Each poll cycle, the
     * dispatcher calls [poll] which should return any new events since the last call.
     * Implementations are responsible for de-duplication if needed.
     */
    interface McpEventSource {
        val name: String
        suspend fun poll(): List<McpEvent>
    }

    /**
     * Application context binding. Called from OperitApplication.onCreate() so the
     * dispatcher can read bot configs and dispatch runs.
     */
    private var lastContext: Context? = null

    fun bind(context: Context) {
        lastContext = context.applicationContext
    }
}
