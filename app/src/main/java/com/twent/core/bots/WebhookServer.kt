package com.twent.core.bots

import android.content.Context
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.util.AppLogger
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference

/**
 * Local HTTP server that fires [Bot] runs when matching webhook requests arrive.
 *
 * Design:
 *  - Singleton HTTP server listening on port 8765 (configurable via [defaultPort]).
 *  - On app startup: load all WEBHOOK bots, register one route per bot's path.
 *  - When a request hits a registered path: verify the request's secret header against
 *    the bot's [TriggerSpec.Webhook.secret], then dispatch an [AgentRun].
 *  - On bot create/update/delete: re-register the route map so stale paths go away and
 *    new ones are live immediately.
 *
 * Auth:
 *  - The bot's `secret` must be present in either the `X-Bot-Token` header or the
 *    `Authorization: Bearer <secret>` header. Constant-time comparison is not done here
 *    (the secret space is large enough that timing leaks are not a realistic threat for a
 *    locally-running server on a phone).
 *
 * Networking:
 *  - Listens on 0.0.0.0 so external clients (e.g., a CI system or a GitHub webhook relay)
 *    can reach it. The user is responsible for opening the port on their network.
 *  - When the device is offline, requests naturally fail at the TCP layer — the dispatcher
 *    cannot queue webhook requests offline (we'd need a persistent retry queue for that,
 *    which is a follow-on).
 *
 * Concurrency:
 *  - NanoHTTPD runs on its own thread pool. Webhook handler callbacks launch into a
 *    [CoroutineScope] backed by [SupervisorJob] so a single failed run does not cancel
 *    sibling runs.
 *  - Bot config reads are isolated via a snapshot of [BotRepository] (the existing
 *    repository is the source of truth).
 */
class WebhookServer(
    private val context: Context,
    private val port: Int = defaultPort,
) {

    companion object {
        private const val TAG = "WebhookServer"
        const val defaultPort = 8765
        private const val MAX_REQUEST_BODY_BYTES = 64 * 1024  // 64 KB cap

        @Volatile
        private var INSTANCE: WebhookServer? = null

        fun getInstance(context: Context): WebhookServer =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: WebhookServer(context.applicationContext).also { INSTANCE = it }
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executor = AgentRunExecutor(context)
    private val repository = BotRepository.getInstance(context)

    private val serverState = AtomicReference<ServerState>(ServerState.Stopped)
    private var currentBots: List<Bot> = emptyList()

    private enum class ServerState { Stopped, Running }

    private inner class InternalServer : NanoHTTPD("0.0.0.0", port) {
        override fun serve(session: IHTTPSession): Response {
            val path = session.uri.trimStart('/')
            val method = session.method.name

            // Route lookup — linear scan; bot count is small (dozens).
            val bot = currentBots.firstOrNull {
                it.triggerType == TriggerType.WEBHOOK &&
                (it.triggerSpec as? TriggerSpec.Webhook)?.path?.trimStart('/') == path
            } ?: return notFound(path)

            val spec = bot.triggerSpec as TriggerSpec.Webhook

            // Method check
            if (spec.allowedMethods.isNotEmpty() && method !in spec.allowedMethods) {
                return methodNotAllowed(method)
            }

            // Auth check
            val tokenHeader = session.headers["x-bot-token"]
            val authHeader = session.headers["authorization"]
            val bearer = authHeader?.removePrefix("Bearer ")?.trim()
            val provided = tokenHeader ?: bearer
            if (provided != spec.secret) {
                AppLogger.w(TAG, "Webhook for bot ${bot.id} auth failed (path=$path)")
                return unauthorized()
            }

            // Body read (cap to prevent memory blowup)
            val body: String = try {
                val files = HashMap<String, String>()
                session.parseBody(files)
                files["postData"] ?: ""
            } catch (e: Exception) {
                AppLogger.w(TAG, "Webhook for bot ${bot.id} body parse failed: ${e.message}")
                ""
            }.take(MAX_REQUEST_BODY_BYTES)

            AppLogger.d(TAG, "Webhook fired bot ${bot.id} (${bot.name}) method=$method bodyBytes=${body.length}")

            // Dispatch the run asynchronously and return 202 Accepted to the caller.
            scope.launch {
                // OVERLAY agent: launch the overlay voice agent with the bot's prompt + webhook payload
                if (bot.agentType == AgentType.OVERLAY) {
                    val overlayPrompt = bot.prompt + "\n\n[webhook payload]\n" + body
                    val serviceIntent = android.content.Intent(context, com.twent.voice.ConversationalAgentService::class.java).apply {
                        action = BotTools.ACTION_START_OVERLAY_BOT
                        putExtra(BotTools.EXTRA_INITIAL_PROMPT, overlayPrompt)
                        putExtra(BotTools.EXTRA_BOT_ID, bot.id)
                        putExtra(BotTools.EXTRA_BOT_NAME, bot.name)
                    }
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(context, serviceIntent)
                        AppLogger.d(TAG, "Webhook: overlay launched for bot ${bot.id}")
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Webhook: failed to launch overlay for bot ${bot.id}", e)
                    }
                    return@launch
                }

                // AI_CHAT agent: existing path via AgentRunExecutor
                val run = AgentRun(
                    botId = bot.id,
                    initialMessage = bot.prompt + "\n\n[webhook payload]\n" + body,
                    isSubTask = false,
                )
                try {
                    executor.execute(run).collect { /* drain to completion */ }
                } catch (e: Throwable) {
                    AppLogger.e(TAG, "Webhook run for bot ${bot.id} failed", e)
                }
            }

            return accepted("Bot ${bot.id} fired")
        }
    }

    private var internalServer: InternalServer? = null

    /**
     * Re-load the bot list and (re)start the server. Called from OperitApplication.onCreate
     * and any time the bot set changes. Idempotent: calling when already running is a no-op
     * for the server itself, but refreshes the in-memory route table.
     */
    fun reconcileRoutes() {
        scope.launch {
            val bots = repository.getAllBots().getOrNull().orEmpty()
                .filter { it.triggerType == TriggerType.WEBHOOK }
            currentBots = bots
            AppLogger.d(TAG, "Reconciling ${bots.size} webhook bot(s) — paths: ${bots.map { (it.triggerSpec as? TriggerSpec.Webhook)?.path }}")

            // (Re)start the server if not running
            val state = serverState.get()
            if (state == ServerState.Stopped) {
                val server = InternalServer()
                val started = runCatching { server.start(); true }.getOrElse { e ->
                    AppLogger.e(TAG, "WebhookServer start failed on port $port: ${e.message}", e)
                    false
                }
                if (started) {
                    internalServer = server
                    serverState.set(ServerState.Running)
                    AppLogger.d(TAG, "WebhookServer started on 0.0.0.0:$port")
                }
            }
        }
    }

    /** Stop the server. Safe to call multiple times. */
    fun stop() {
        val server = internalServer
        if (server != null) {
            runCatching { server.stop() }
            internalServer = null
            serverState.set(ServerState.Stopped)
            AppLogger.d(TAG, "WebhookServer stopped")
        }
    }

    /**
     * Returns true if the server is currently running.
     */
    fun isRunning(): Boolean = serverState.get() == ServerState.Running

    /**
     * Returns the device's primary IPv4 address (best-effort) so the UI can show the user
     * what URL their webhook clients should hit. Returns null if no network is available.
     */
    fun deviceIpAddress(): String? {
        return runCatching {
            InetAddress.getLocalHost().hostAddress
        }.getOrNull()
    }

    // ----- HTTP response helpers -----

    // newFixedLengthResponse is a static method on NanoHTTPD (Java). In Kotlin, static
    // methods of the superclass are not directly accessible by their unqualified name in
    // a subclass — you must qualify the call with the class name.

    private fun notFound(path: String): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "No bot registered for /$path")

    private fun methodNotAllowed(method: String): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "Method $method not allowed")

    private fun unauthorized(): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.UNAUTHORIZED, "text/plain", "Bad or missing token")

    private fun accepted(message: String): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.ACCEPTED, "text/plain", message)
}
