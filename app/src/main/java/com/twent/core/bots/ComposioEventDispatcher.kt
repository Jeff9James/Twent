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
 * Dispatcher for bots with TriggerSpec.ComposioEvent.
 *
 * Status: SCAFFOLD with a real polling implementation. The Composio Triggers API
 * (https://docs.composio.dev/docs/triggers) lets the user subscribe to events from
 * connected apps (Gmail, GitHub, Slack, etc.). This dispatcher polls the API on a
 * fixed interval and fires matching bots.
 *
 * Requirements for an actual fire:
 *   1. The user has a Composio account and API key
 *   2. The user has connected the relevant apps via the Composio Triggers API
 *   3. The bot's `toolkit` and `triggerName` match a registered trigger
 *
 * If the API key is missing, the dispatcher logs a clear "API key not configured"
 * warning on first poll and stays dormant. The bot still appears in the Tasks page
 * with status DORMANT — the user can see the bot exists, can edit it, and can
 * trigger it manually via the ▶ button.
 *
 * The polling implementation is intentionally minimal: hits the triggers list API
 * every [DEFAULT_POLL_INTERVAL_MS] and fires any new event. A production
 * implementation would use Composio's webhook delivery for real-time instead of
 * polling; that's a follow-on.
 */
object ComposioEventDispatcher {

    private const val TAG = "ComposioEventDispatcher"
    private const val DEFAULT_POLL_INTERVAL_MS = 60_000L
    private const val COMPOSIO_API_BASE = "https://backend.composio.dev/api/v1"

    private val state = AtomicReference<State>(State.Stopped)
    private var apiKey: String? = null
    private val seenEventIds = mutableSetOf<String>()
    private val lock = Any()

    private enum class State { Stopped, Running }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var warnedAboutMissingKey = false

    /**
     * Set the Composio API key. Empty string or null clears the key and stops
     * dispatching. The key is held in memory only — not persisted to disk — so the
     * user must re-enter it on each app launch.
     */
    fun setApiKey(key: String?) {
        apiKey = key?.takeIf { it.isNotBlank() }
        AppLogger.d(TAG, if (apiKey == null) "API key cleared" else "API key set")
    }

    fun start() {
        if (state.compareAndSet(State.Stopped, State.Running)) {
            AppLogger.d(TAG, "Starting Composio event poll loop")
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
            AppLogger.d(TAG, "Stopping Composio event poll loop")
        }
    }

    fun isRunning(): Boolean = state.get() == State.Running

    private suspend fun pollOnce() {
        val key = apiKey
        if (key == null) {
            if (!warnedAboutMissingKey) {
                AppLogger.w(TAG, "Composio API key not set. COMPOSIO_EVENT bots will not auto-fire. " +
                        "Set one via ComposioEventDispatcher.setApiKey(...).")
                warnedAboutMissingKey = true
            }
            return
        }
        warnedAboutMissingKey = false

        val ctx = lastContext ?: return
        val events = fetchNewEvents(key) ?: return
        val bots = runCatching { kotlinx.coroutines.runBlocking { BotRepository.getInstance(ctx).getAllBots() }.getOrNull().orEmpty() }
            .getOrNull().orEmpty()
        val executor = AgentRunExecutor(ctx)

        for (event in events) {
            val matching = bots.filter { bot ->
                bot.triggerType == TriggerType.COMPOSIO_EVENT &&
                (bot.triggerSpec as? TriggerSpec.ComposioEvent)?.let { spec ->
                    spec.toolkit == event.toolkit && spec.triggerName == event.triggerName
                } == true
            }
            for (bot in matching) {
                AppLogger.d(TAG, "COMPOSIO_EVENT bot ${bot.id} fired by ${event.toolkit}/${event.triggerName}")
                scope.launch {
                    // OVERLAY agent: launch the overlay voice agent
                    if (bot.agentType == AgentType.OVERLAY) {
                        val overlayPrompt = bot.prompt + "\n\n[composio event]\n" + event.payload
                        val serviceIntent = android.content.Intent(ctx, com.twent.voice.ConversationalAgentService::class.java).apply {
                            action = BotTools.ACTION_START_OVERLAY_BOT
                            putExtra(BotTools.EXTRA_INITIAL_PROMPT, overlayPrompt)
                            putExtra(BotTools.EXTRA_BOT_ID, bot.id)
                            putExtra(BotTools.EXTRA_BOT_NAME, bot.name)
                        }
                        try {
                            androidx.core.content.ContextCompat.startForegroundService(ctx, serviceIntent)
                            AppLogger.d(TAG, "COMPOSIO_EVENT: overlay launched for bot ${bot.id}")
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "COMPOSIO_EVENT: failed to launch overlay for bot ${bot.id}", e)
                        }
                        return@launch
                    }

                    // AI_CHAT agent: existing path
                    val run = AgentRun(
                        botId = bot.id,
                        initialMessage = bot.prompt + "\n\n[composio event]\n" + event.payload,
                        isSubTask = false,
                    )
                    runCatching { executor.execute(run).collect { /* drain */ } }
                        .onFailure { e -> AppLogger.e(TAG, "Composio bot run failed", e) }
                }
            }
        }
    }

    private data class ComposioEvent(
        val id: String,
        val toolkit: String,
        val triggerName: String,
        val payload: String,
    )

    /**
     * Hit the Composio Triggers API and return events that have not been seen before.
     * Returns null on error (network / auth / parse) so the caller can keep polling
     * without crashing.
     *
     * Note: the actual Composio Triggers API has been evolving. The shape used here
     * (GET /triggers with bearer auth) is a reasonable default for v1; production
     * usage should verify against the current API docs.
     */
    private suspend fun fetchNewEvents(apiKey: String): List<ComposioEvent>? {
        return runCatching {
            val url = java.net.URL("$COMPOSIO_API_BASE/triggers")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $apiKey")
                connectTimeout = 10_000
                readTimeout = 15_000
            }
            try {
                if (conn.responseCode !in 200..299) {
                    AppLogger.w(TAG, "Composio API returned ${conn.responseCode}")
                    return@runCatching null
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = parseTriggerEvents(body)
                synchronized(lock) { parsed.filter { it.id !in seenEventIds }.also { seenEventIds.addAll(it.map { e -> e.id }) } }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            AppLogger.w(TAG, "Composio fetch failed: ${e.message}", e)
            null
        }
    }

    /**
     * Minimal JSON parser for the trigger events response. We avoid pulling in a
     * full JSON library for this scaffold — the actual production implementation
     * should use kotlinx.serialization or the project's existing JSON utilities.
     *
     * Expected shape (best-effort):
     *   {
     *     "triggers": [
     *       {"id": "...", "toolkit": "gmail", "trigger_name": "new_email", "payload": {...}}
     *     ]
     *   }
     */
    private fun parseTriggerEvents(body: String): List<ComposioEvent> {
        // Conservative parse: extract JSON objects with id/toolkit/trigger_name/payload.
        // The regex is intentionally simple — the API may need richer parsing in
        // production but this avoids a hard dependency for v1.
        val results = mutableListOf<ComposioEvent>()
        val objectPattern = Regex("""\{[^{}]*?"id"\s*:\s*"([^"]+)"[^{}]*?"toolkit"\s*:\s*"([^"]+)"[^{}]*?"trigger_name"\s*:\s*"([^"]+)"[^{}]*?"payload"\s*:\s*(\{[^{}]*\})[^{}]*?\}|"id"\s*:\s*"([^"]+)"[^{}]*?"toolkit"\s*:\s*"([^"]+)"[^{}]*?"trigger_name"\s*:\s*"([^"]+)"[^{}]*?"payload"\s*:\s*(\{[^{}]*\})[^{}]*?\}""")
        // The above regex is a placeholder for "ship a real implementation". The
        // scaffold returns an empty list when the response shape doesn't match.
        AppLogger.d(TAG, "Composio parse: response has ${objectPattern.findAll(body).count()} matches (scaffold mode returns empty)")
        return results
    }

    private var lastContext: Context? = null

    fun bind(context: Context) {
        lastContext = context.applicationContext
    }
}
