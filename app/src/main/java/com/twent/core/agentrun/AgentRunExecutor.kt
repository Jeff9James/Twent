package com.twent.core.agentrun

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.twent.api.chat.EnhancedAIService
import com.twent.core.bots.AgentType
import com.twent.core.bots.BotRepository
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.repository.ChatHistoryManager
import com.twent.features.AppGraph
import com.twent.features.agent.apps.InstalledApp
import com.twent.features.voice.DelegatedOverlayOutcome
import com.twent.features.voice.VoiceSessionController
import com.twent.util.AppLogger
import com.twent.util.stream.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Executes an [AgentRun] by routing it through the right agent variant:
 * - [AgentType.AI_CHAT] (default): the existing [EnhancedAIService] — the very
 *   same runtime used by AI Chat. This is the load-bearing primitive for bots and
 *   subagents: the ONLY difference from chat is the initial user message comes
 *   from the bot config instead of the user's keyboard.
 * - [AgentType.OVERLAY]: the overlay AI agent the user drives via the home/power
 *   long-press — routed through the shared [AppGraph.voiceController] singleton
 *   (NEVER a fresh orchestrator), so a delegated run shows the exact same
 *   dynamic island, working pill, cursor pointer + shape highlighter, and TTS +
 *   text reply as a user-initiated one.
 *
 * On run completion the conversation is persisted as a [ChatHistory] via [ChatHistoryManager]
 * so the bot/subagent conversation appears as a clickable session in the AI Chat page's
 * session list with a "🤖 Bot: <name>" or "🧠 Subagent" title.
 */
class AgentRunExecutor(private val context: Context) {

    fun execute(run: AgentRun): Flow<AgentRunResult> = flow {
        // Local, reassignable shadow of the parameter: lets bot-time media-gen
        // tagging rewrite the initial message (prepending the @-tag) before the
        // run is persisted and executed.
        var run = run
        val startedAt = run.startedAt
        val repository = AgentRunRepository.getInstance(context)
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        val title = buildChatTitle(run)
        val source = if (run.botId != null) "bot_run" else "subagent_run"
        val group = when (source) {
            "bot_run" -> "Bots"
            "subagent_run" -> "Subagents"
            else -> null
        }

        // Persist the start of the run so the calendar page can show it as LIVE.
        repository.createRun(run)

        // Create the chat session with an initial user message and an empty AI message.
        // The user message gets timestamp = T, the AI message gets T+1 so it appears
        // BELOW the user prompt in the chat UI (messages sorted by timestamp ascending).
        // Note: per-chunk Room updates Do Not trigger UI refreshes because the chat UI
        // uses a StateFlow, not a room Flow. The final saveChatHistory below is what
        // makes the response user-visible after the run completes.
        val baseTimestamp = System.currentTimeMillis()
        runCatching {
            val initialMessages = mutableListOf(
                ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                ChatMessage(sender = "ai", content = "", timestamp = baseTimestamp + 1),
            )
            chatHistoryManager.saveChatHistory(
                ChatHistory(
                    id = run.chatId,
                    title = title,
                    messages = initialMessages,
                    source = source,
                    group = group,
                )
            )
            AppLogger.d(TAG, "Bot chat session registered: $title ($source)")
        }.onFailure { e ->
            AppLogger.w(TAG, "Failed to register bot chat at start: ${e.message}")
        }

        // Update the main service's processing state so the chat UI shows progress
        // (the bot's own EnhancedAIService is a separate instance whose state the UI
        // doesn't observe).
        val mainService = EnhancedAIService.getInstance(context)
        mainService.updateProcessingState(com.twent.data.model.InputProcessingState.Processing(
            context.getString(com.twent.R.string.enhanced_processing_message)
        ))

        // Which agent variant runs this run: explicit on the run (subagents,
        // chat-fired bots), else the owning bot's configured agent type
        // (scheduler/webhook/MCP firings), else AI_CHAT.
        val agentType = resolveAgentType(run)

        // MEDIA GENERATION (bot-time): OVERLAY media-gen bots fired by the
        // scheduler, webhook, MCP events or trigger_bot get their
        // user-configured generator @-tagged HERE by code at the start of the
        // task — same guarantee as SubagentTools.delegateSubagent: the model
        // never copies URLs/app names; the exact configured value is injected
        // at run time so the system pre-launches it.
        if (agentType == AgentType.OVERLAY) {
            val bot = run.botId?.let { BotRepository.getInstance(context).getBotById(it).getOrNull() }
            val mediaTypeRaw = bot?.mediaType?.takeIf { it.isNotBlank() }
            if (mediaTypeRaw != null) {
                val category = com.twent.core.media.MediaCategory.fromString(mediaTypeRaw)
                val configured = category?.let { c ->
                    kotlinx.coroutines.runBlocking { com.twent.core.media.MediaGenTools.resolve(context, c) }
                }
                if (!configured.isNullOrBlank()) {
                    val tag = "@" + com.twent.core.media.MediaGenTools.normalizeToolForPrompt(configured)
                    val withoutLeadingTag = run.initialMessage.trimStart()
                        .replaceFirst(Regex("""^@\S+\s*"""), "")
                    run = run.copy(initialMessage = "$tag ${withoutLeadingTag.trim()}")
                    AppLogger.d(TAG, "execute: media-gen bot ${run.botId} auto-tagged task with $tag")
                } else {
                    // Generator not configured for this category: keep the bot's
                    // prompt as-is. The OVERLAY agent still executes it; the
                    // parent/user gets the settings hint when the category is
                    // missing.
                    AppLogger.w(
                        TAG,
                        "execute: media-gen bot ${run.botId} has no configured " +
                            "${category?.key ?: mediaTypeRaw} generator"
                    )
                }
            }
        }

        var response = ""
        val responseBuilder = StringBuilder()
        var failed = false
        var cancelled = false
        try {
            response = if (agentType == AgentType.OVERLAY) {
                // OVERLAY agent: the EXACT same agent the user drives via the
                // home/power long-press — same dynamic island, working pill,
                // cursor pointer + shape highlighter, and TTS + text reply.
                // Runs through the shared AppGraph.voiceController singleton
                // (never a fresh orchestrator). The outcome carries the spoken
                // reply plus the agent's step report; the final message is the
                // reply followed by the report so the parent agent and the chat
                // session both see exactly what the subagent did.
                val outcome = runOverlay(run)
                val reply = outcome.reply
                if (reply == VoiceSessionController.STOPPED_REPLY) {
                    cancelled = true
                } else if (reply.startsWith(VoiceSessionController.DELEGATED_FAILURE_PREFIX) ||
                    reply.startsWith("Overlay agent is off") ||
                    reply.startsWith("No model configured") ||
                    // A genuine overlay run that HIT A STALL / FAILED ITS TASK
                    // (not a user stop) must be reported as a failure so the
                    // delegating chat agent does NOT mistake an incomplete result
                    // for success and re-delegate the exact same task. Wire the
                    // overlay agent's terminal status through the outcome.
                    (outcome.success == false && outcome.stoppedByUser != true)
                ) {
                    failed = true
                }
                outcome.stepReport.takeIf { it.isNotBlank() }
                    ?.let { "$reply\n\n$it" }
                    ?: reply
            } else {
                // AI_CHAT agent: existing path via EnhancedAIService.
                val service = EnhancedAIService.getChatInstance(context, run.chatId)
                val stream: Stream<String> = service.sendMessage(
                    message = "[Run context: runId=${run.runId} chatId=${run.chatId} botId=${run.botId ?: "(none)"}\nWhen calling request_approval, pass run_id and chat_id from this context.]\n\n${prepareMessage(run.initialMessage)}",
                    chatId = run.chatId,
                    chatHistory = emptyList(),
                    isSubTask = run.isSubTask,
                    maxTokens = 131072,
                    tokenUsageThreshold = 0.95,
                    onConversationUpdate = { history ->
                        val entries = history.map { (role, content) ->
                            TranscriptEntry(role, content)
                        }
                        repository.updateRun(run.copy(transcript = entries))
                    },
                )

                stream.collect { chunk ->
                    responseBuilder.append(chunk)
                    response = responseBuilder.toString()
                    // Stream each chunk to Room — the ChatHistoryDelegate observes
                    // chatUpdateEvents and reloads the StateFlow, making the bot's
                    // response appear in real-time in the chat UI.
                    val currentText = response
                    runCatching {
                        chatHistoryManager.saveChatHistory(
                            ChatHistory(
                                id = run.chatId,
                                title = title,
                                messages = listOf(
                                    ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                                    ChatMessage(sender = "ai", content = currentText, timestamp = baseTimestamp + 1),
                                ),
                                source = source,
                                group = group,
                            )
                        )
                    }.onFailure { e ->
                        AppLogger.w(TAG, "Failed to stream chunk to chat: ${e.message}")
                    }
                }
                response
            }
        } catch (c: CancellationException) {
            cancelled = true
            throw c
        } catch (e: Throwable) {
            failed = true
            AppLogger.e(TAG, "AgentRun ${run.runId} failed during collection", e)
            throw e
        } finally {
            val endedAt = System.currentTimeMillis()
            val finalStatus = when {
                cancelled -> AgentRunStatus.CANCELLED
                failed -> AgentRunStatus.FAILED
                else -> AgentRunStatus.COMPLETED
            }
            val finalRun = run.copy(
                status = finalStatus,
                endedAt = endedAt,
                finalMessage = response,
            )
            repository.updateRun(finalRun)

            // Reset the main service's processing state back to Idle
            mainService.updateProcessingState(com.twent.data.model.InputProcessingState.Idle)

            // Final save: persist the complete message content
            runCatching {
                val messages = mutableListOf(
                    ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                    ChatMessage(sender = "ai", content = response, timestamp = baseTimestamp + 1),
                )
                chatHistoryManager.saveChatHistory(
                    ChatHistory(
                        id = run.chatId,
                        title = title,
                        messages = messages,
                        source = source,
                        group = group,
                    )
                )
            }.onFailure { e ->
                AppLogger.w(TAG, "Failed to persist bot chat final snapshot: ${e.message}")
            }

            AppLogger.d(TAG, "AgentRun ${run.runId} ended with status=$finalStatus (${endedAt - startedAt}ms)")
        }

        val endedAt = run.endedAt ?: System.currentTimeMillis()
        emit(
            AgentRunResult(
                runId = run.runId,
                chatId = run.chatId,
                finalMessage = response,
                status = when {
                    cancelled -> AgentRunStatus.CANCELLED
                    failed -> AgentRunStatus.FAILED
                    else -> AgentRunStatus.COMPLETED
                },
                startedAt = startedAt,
                endedAt = endedAt,
                durationMs = endedAt - startedAt,
            )
        )
    }.flowOn(Dispatchers.IO)

    /**
     * Resolves which agent variant executes [run]: the run's explicit
     * [AgentRun.agentType] wins; otherwise the owning bot's configured
     * [AgentType]; otherwise [AgentType.AI_CHAT].
     */
    private suspend fun resolveAgentType(run: AgentRun): AgentType {
        run.agentType?.let { return it }
        val botId = run.botId ?: return AgentType.AI_CHAT
        return runCatching {
            BotRepository.getInstance(context).getBotById(botId).getOrNull()?.agentType
        }.getOrNull() ?: AgentType.AI_CHAT
    }

    /**
     * Executes an OVERLAY-type run through the SHARED overlay agent — the same
     * [com.twent.features.voice.VoiceSessionController] singleton the island
     * binds to. Returns the spoken reply plus a step report. ALL delegated
     * overlay runs — subagents (no owning bot) AND bots — pass
     * [VoiceSessionController.runDelegatedOverlayTask]'s
     * bringToForegroundOnFinish so the user is redirected to the Twent chat on
     * completion and never misses the report.
     */
    private suspend fun runOverlay(run: AgentRun): DelegatedOverlayOutcome {
        if (!AppGraph.isInitialized) AppGraph.init(context)
        return AppGraph.voiceController.runDelegatedOverlayTask(
            task = run.initialMessage,
            // Every delegated overlay execution (bot OR subagent) redirects to
            // the Twent app on completion so the user doesn't miss the result.
            bringToForegroundOnFinish = true,
        )
    }

    private suspend fun buildChatTitle(run: AgentRun): String {
        if (run.botId != null) {
            val botName = runCatching {
                BotRepository.getInstance(context).getBotById(run.botId!!).getOrNull()?.name
            }.getOrNull()
            if (!botName.isNullOrBlank()) return "🤖 Bot: $botName"
        }
        val preview = run.initialMessage.take(80).replace("\n", " ").trim()
        val prefix = if (run.botId != null) "🤖 Bot" else "🧠 Subagent"
        return "$prefix: $preview"
    }

    /**
     * AI_CHAT runs have no screen tools, so an @-tag at the start of a bot or
     * subagent prompt ("@gmail …", "@x.com …") is handled HERE instead of by the
     * agent: the target app or website is pre-launched by the system with a plain Intent (no
     * accessibility needed) and the tag is stripped from the prompt, so the
     * bot/subagent never wastes a step opening it — exactly like user-sent
     * @-tags. Returns the cleaned prompt (unchanged when there is no leading
     * tag or the target cannot be resolved).
     */
    private suspend fun prepareMessage(message: String): String {
        val trimmed = message.trimStart()
        val mention = MENTION_REGEX.find(trimmed) ?: return message
        if (mention.range.first != 0) return message
        val token = mention.groupValues.getOrNull(1) ?: return message

        val app = resolveApp(token)
        val url = if (app == null) extractUrlTag(trimmed) else null
        return when {
            app != null -> {
                launchApp(app.packageName)
                trimmed.replaceFirst(MENTION_REGEX, "").trim()
                    .ifEmpty { "Open ${app.label} and help me." }
            }
            url != null -> {
                launchUrl(url)
                trimmed.replaceFirst(URL_MENTION_REGEX, "").trim()
                    .ifEmpty { "Open $url and help me." }
            }
            else -> message
        }
    }

    /** Same app resolution as AgentOrchestrator: package, mention token, then label. */
    private suspend fun resolveApp(token: String): InstalledApp? {
        if (!AppGraph.isInitialized) AppGraph.init(context)
        val apps = runCatching { AppGraph.appsRepository.loadApps() }.getOrNull().orEmpty()
        val lower = token.lowercase()
        return apps.firstOrNull { it.packageName.equals(token, ignoreCase = true) }
            ?: apps.firstOrNull { it.mentionToken.equals(lower, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.replace(" ", "").equals(lower, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.contains(token, ignoreCase = true) }
    }

    /**
     * Extracts an @-tagged website/URL (e.g. @google.com, @https://example.com/x)
     * and normalizes it to a launchable http(s) address. Mirrors
     * AgentOrchestrator.extractUrlTag. Returns null when there is no URL tag.
     */
    private fun extractUrlTag(message: String): String? {
        val match = URL_MENTION_REGEX.find(message) ?: return null
        val raw = match.groupValues[1].trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        if (raw.isEmpty()) return null
        return if (raw.contains("://")) raw else "https://$raw"
    }

    /** Opens an installed app with its default launcher intent. */
    private fun launchApp(packageName: String) {
        runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (intent != null) context.startActivity(intent)
        }
    }

    /** Opens a website in the default browser. */
    private fun launchUrl(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private companion object {
        private const val TAG = "AgentRunExecutor"

        /** An @mention at the start of a prompt means "open that app" — matches AgentOrchestrator. */
        private val MENTION_REGEX = Regex("""@([\w.]+)""")

        /** Website/URL tag: '@' + scheme:// address or dotted host (google.com, x.com). */
        private val URL_MENTION_REGEX = Regex(
            """@((?:[a-zA-Z][a-zA-Z0-9+.-]*://[^\s@]+)|(?:[\w-]+\.)+[\w-]+[^\s@]*)(?=\s|$)""",
        )
    }
}
