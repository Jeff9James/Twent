package com.twent.core.agentrun

import com.twent.core.bots.AgentType
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A single execution of an agent — the shared primitive underlying bots and subagents.
 *
 * Conceptually: an `AgentRun` is what you get when you take the chat AI Agent and feed it a
 * pre-configured initial user message instead of a user-typed one. The runtime, system prompts,
 * tools, and LLM config are all identical to chat — only the first user message is fixed by
 * configuration.
 *
 * Lifecycle:
 * ```
 *   DORMANT  ──trigger──▶  LIVE  ──run completes──▶  COMPLETED
 *                             │
 *                             ├──▶ WAITING_APPROVAL ──approval resolved──▶ LIVE
 *                             │
 *                             └──▶ FAILED / CANCELLED
 * ```
 *
 * Run identity:
 * - [runId] is unique per run (UUID). Different runs of the same bot get different IDs.
 * - [chatId] isolates the run's conversation history from other runs and from the user's main
 *   chat sessions. Two concurrent runs of the same bot use different chatIds.
 *
 * Bots: every fire of a bot creates a new [AgentRun]. Run history persists for viewing on the
 * calendar page; per spec, no run context flows into the next run by default.
 *
 * Subagents: when the chat AI Agent delegates via `delegate_subagent`, the chat agent creates
 * an [AgentRun] with [isSubTask] = true (so it does not contend for the foreground AI service),
 * awaits it synchronously, and returns the [finalMessage] as the delegation result.
 */
@Serializable
data class AgentRun(
    val runId: String = UUID.randomUUID().toString(),
    val chatId: String = UUID.randomUUID().toString(),

    /** Bot this run belongs to, or null if this is a subagent or chat-side ephemeral run. */
    val botId: String? = null,

    /** Parent run if this is a subagent spawned from a chat or another subagent. */
    val parentRunId: String? = null,

    /** Nesting depth: 1 for chat-spawned subagent, 2 for subagent-of-subagent, etc. */
    val depth: Int = 1,

    /** Pre-configured initial user message — the only thing that varies from chat. */
    val initialMessage: String,

    /**
     * Which agent variant executes this run. Null = resolve from [botId] (the
     * owning bot's [AgentType], falling back to [AgentType.AI_CHAT]) — that keeps
     * scheduler/webhook/MCP/Composio firings correct without them having to set it.
     * [AgentType.OVERLAY] routes through the shared overlay voice controller
     * ([com.twent.features.voice.VoiceSessionController]) — the exact same agent
     * the user gets from a home/power long-press.
     */
    val agentType: AgentType? = null,

    /**
     * True for subagent delegations: the run does NOT claim the foreground AI service
     * notification slot (that remains with the chat agent / top-level bot).
     */
    val isSubTask: Boolean = false,

    /**
     * Live state — mutated by the executor as the run progresses. Not persisted here;
     * the run record store (ObjectBox / Room) holds the durable status.
     */
    val status: AgentRunStatus = AgentRunStatus.LIVE,

    /**
     * Final assistant message — null while LIVE, populated by AgentRunExecutor on
     * completion (success OR failure). The Tasks page surfaces a preview of this string
     * under each completed run row.
     */
    val finalMessage: String? = null,

    /**
     * Full multi-turn conversation transcript (system prompt + every user / assistant /
     * tool message in order). Null while LIVE; populated by AgentRunExecutor when the
     * underlying EnhancedAIService stream completes. The Run detail dialog iterates
     * this list to render every turn of the conversation.
     *
     * Stored as a list of [TranscriptEntry] rather than raw `Pair<String, String>` because
     * Pair's serialized JSON key names ("first"/"second") are opaque to the UI; the
     * dedicated data class gives meaningful field names in the JSON file.
     */
    val transcript: List<TranscriptEntry> = emptyList(),

    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
)

/**
 * One turn of an [AgentRun]'s conversation. [role] is the message sender ("system",
 * "user", "assistant", "tool"). [content] is the message body. Some assistant
 * turns have tool calls attached — those are NOT represented here yet; capturing
 * the tool-calls-as-messages structure is a follow-on.
 */
@Serializable
data class TranscriptEntry(
    val role: String,
    val content: String,
)

@Serializable
enum class AgentRunStatus {
    /** Created but not yet triggered (only valid for bots; subagents start LIVE). */
    DORMANT,

    /** Run is executing — messages are streaming back from the model. */
    LIVE,

    /**
     * Run has paused because the AI called `request_approval(question)`. The run will not
     * resume until either the user or the head chat agent responds. See requirements doc
     * section "Approval routing".
     */
    WAITING_APPROVAL,

    /** Run completed normally — final assistant message captured. */
    COMPLETED,

    /** Run terminated due to an unrecoverable error. */
    FAILED,

    /** Run cancelled by the user or head agent. */
    CANCELLED,
}
