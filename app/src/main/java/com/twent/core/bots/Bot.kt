package com.twent.core.bots

import com.twent.core.agentrun.AgentRunStatus
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Which AI Agent variant a bot (or subagent) runs through.
 *
 * - [AI_CHAT]: the standard AI Chat page agent — tool-rich, text-in/text-out, runs
 *   through [com.twent.api.chat.EnhancedAIService] and [AgentRunExecutor].
 * - [OVERLAY]: the overlay AI agent the user drives via the home/power button
 *   long-press — UI automation + screen explanation with the dynamic island
 *   notch, cursor pointer, shape highlighter, and TTS + text final reply. Runs
 *   through [com.twent.features.voice.VoiceSessionController] /
 *   [com.twent.features.agent.AgentOrchestrator] (the SAME singleton the
 *   long-press uses — a delegated OVERLAY run is indistinguishable from a
 *   user-initiated one).
 */
enum class AgentType {
    /** Standard AI Chat page agent. */
    AI_CHAT,

    /** Overlay AI agent (home/power long-press): UI automation + screen explanation. */
    OVERLAY,
}

/**
 * A bot — persistent, pre-configured AI Agent instance.
 *
 * Per the user's spec:
 * - A bot is "technically the very same AI Agent as the AI Chat page AI Agent,
 *   with the very same system prompts, and very same available tools"
 * - "the ONLY AND ONLY ONE Difference is that these 'bots' have their initial user
 *   message (prompt) sent (determined) by the bot's config (pre-configured)"
 * - "the main metadata of the config of a bot comprises of just a detailed prompt
 *   (instructions for the task at hand for the bot), trigger type, and details about
 *   trigger type"
 *
 * [triggerType] selects which variant of [triggerSpec] is meaningful. The data layer
 * rejects mismatches (e.g. SCHEDULED bot with an MCP_EVENT spec).
 *
 * [agentType] selects which agent runs the bot's prompt. [AgentType.AI_CHAT] runs via
 * [com.twent.core.agentrun.AgentRunExecutor]; [AgentType.OVERLAY] runs through the
 * shared overlay voice controller ([com.twent.features.voice.VoiceSessionController]),
 * the exact same agent the user gets from a home/power long-press — same island,
 * same working pill, same cursor pointer / shape highlighter, same TTS + text reply.
 *
 * Any bot — regardless of [triggerType] — can be fired manually by the user (calendar
 * page button) or by the chat AI Agent (`trigger_bot(id)` tool call). This is per the
 * user's spec: "regardless of whether or not a 'bot' is manull-trigger-based or not,
 * if the user or the AI Agent want to trigger a specific bot at any given time, they
 * BOTH are free to do so".
 *
 * [status] is the bot's *own* status (not the status of its current run). A bot with
 * SCHEDULED trigger is DORMANT between firings. A bot becomes LIVE for the duration of
 * each run; if the run hits `request_approval`, the bot moves to WAITING_APPROVAL.
 */
@Serializable
data class Bot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val prompt: String,

    /**
     * Which agent variant runs this bot's prompt. Defaults to [AgentType.AI_CHAT] for
     * backward compatibility with existing bots.
     */
    val agentType: AgentType = AgentType.AI_CHAT,

    /**
     * Optional media-generation category (image/video/audio/music/3d) this bot
     * produces. When set (with [agentType] OVERLAY), the user-configured generator
     * for that category is @-tagged at the START of the bot's task by code at run
     * time, so the overlay agent auto-opens it. Null = not a media-gen bot.
     */
    val mediaType: String? = null,

    /**
     * What causes the bot to fire automatically. MANUAL means "no automatic firing —
     * only fired by user button or chat agent `trigger_bot` tool".
     */
    val triggerType: TriggerType,

    /**
     * Trigger-specific config. The variant must match [triggerType]:
     * - [TriggerType.MANUAL]        → may be [TriggerSpec.None]
     * - [TriggerType.SCHEDULED]     → [TriggerSpec.Schedule]
     * - [TriggerType.WEBHOOK]       → [TriggerSpec.Webhook]
     * - [TriggerType.MCP_EVENT]     → [TriggerSpec.McpEvent]
     * - [TriggerType.COMPOSIO_EVENT] → [TriggerSpec.ComposioEvent]
     */
    val triggerSpec: TriggerSpec,

    /** Who created this bot. Affects default editability UI affordances. */
    val createdBy: CreatedBy = CreatedBy.USER,

    /**
     * Whether prior-run summary is prepended to the next run as a single system message.
     * Default false — per user's first-clarification answer: "each bot run is a fresh chat
     * session that DOES NOT need context AT ALL from previous sessions of the same bot's
     * previous runs."
     */
    val memoryEnabled: Boolean = false,

    val status: AgentRunStatus = AgentRunStatus.DORMANT,
    val lastRunAt: Long? = null,
    val nextRunAt: Long? = null,

    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

enum class TriggerType {
    /** No automatic firing. Manual trigger via UI or `trigger_bot` tool only. */
    MANUAL,

    /** Fires on a cron schedule. */
    SCHEDULED,

    /** Fires when the local HTTP server receives a matching POST. */
    WEBHOOK,

    /** Fires when a subscribed MCP server emits a matching event. */
    MCP_EVENT,

    /** Fires when a subscribed Composio trigger emits a matching event. */
    COMPOSIO_EVENT,
}

enum class CreatedBy {
    /** Created by a human directly via the calendar-page bot form. */
    USER,

    /** Created by the chat AI Agent via the `create_bot` tool call. */
    AGENT,
}

/**
 * Discriminated union of trigger-specific configuration. Each variant carries exactly the
 * fields its trigger type needs. The data layer enforces that [Bot.triggerSpec] matches
 * [Bot.triggerType].
 *
 * Why a sealed hierarchy: webhook config (path/secret/CIDR allowlist) is structurally
 * different from schedule config (cron + timezone), and Kotlin's exhaustive `when` over
 * the sealed hierarchy gives us compile-time correctness at every consumer.
 *
 * @Serializable on the sealed class itself (not just each variant) so kotlinx-serialization
 * can find a polymorphic serializer when [Bot] serializes its `triggerSpec: TriggerSpec`
 * field. Without this annotation on the sealed class, the compiler reports 'Serializer has
 * not been found for type TriggerSpec' at the property declaration site.
 */
@Serializable
sealed class TriggerSpec {

    /** Used by [TriggerType.MANUAL]. Carries no data. */
    @Serializable
    data object None : TriggerSpec()

    /**
     * Used by [TriggerType.SCHEDULED]. Cron expression in the user's local timezone.
     * [startDate] / [endDate] are optional bounds (epoch millis).
     */
    @Serializable
    data class Schedule(
        val cronExpression: String,
        val timezone: String,
        val startDate: Long? = null,
        val endDate: Long? = null,
    ) : TriggerSpec()

    /**
     * Used by [TriggerType.WEBHOOK]. The local HTTP server (registered while the app is
     * alive; queued when offline) listens on [path]. Requests are accepted only if they
     * carry [secret] in a header and originate from one of [allowedSourceCidrs].
     */
    @Serializable
    data class Webhook(
        val path: String,
        val secret: String,
        val allowedMethods: List<String> = listOf("POST"),
        val allowedSourceCidrs: List<String> = emptyList(),
    ) : TriggerSpec()

    /**
     * Used by [TriggerType.MCP_EVENT]. Subscribes to events from a connected MCP server
     * identified by [mcpServerId]. Fires when an event with name [eventName] arrives and
     * (optionally) matches [payloadFilter].
     */
    @Serializable
    data class McpEvent(
        val mcpServerId: String,
        val eventName: String,
        val payloadFilter: String? = null,
    ) : TriggerSpec()

    /**
     * Used by [TriggerType.COMPOSIO_EVENT]. Subscribes to a Composio trigger in the named
     * [toolkit]. Fires when the trigger fires and (optionally) matches [payloadFilter].
     */
    @Serializable
    data class ComposioEvent(
        val toolkit: String,
        val triggerName: String,
        val payloadFilter: String? = null,
    ) : TriggerSpec()
}
