package com.twent.api.chat.brain

import com.twent.util.AppLogger
import com.twent.util.ChatUtils

/**
 * Twent phased context compressor — hermes-agent's ContextCompressor
 * (`agent/context_compressor.py`, `agent/context_engine.py`) adapted for
 * Twent's `List<Pair<role, content>>` history shape and Android/Kotlin.
 *
 * hermes-agent mapping:
 * - Phase 1 `pruneOldToolResults` → [pruneOldToolResults] (no LLM call).
 *   hermes prunes tool results over 200 chars outside the protected tail;
 *   Twent uses 2000 chars — phone tool outputs (file reads, shell output)
 *   are re-fetchable but re-fetching costs battery/radio, so the bar is higher.
 * - Phase 2 boundaries → protected head (system + first [PROTECT_FIRST_N])
 *   + middle + protected tail (last [PROTECT_LAST_N]), hermes defaults.
 * - Phase 3 aux-LLM summary → [maybeCompact]'s [summarize] lambda, which the
 *   caller wires to the SUMMARY-function model (hermes `auxiliary.compression`
 *   slot; Twent's [TwAuxiliaryTaskType.COMPRESSION] names the same slot).
 * - Phase 4 assembly → head + `summary`-role handoff + tail. hermes
 *   `SUMMARY_PREFIX` is adapted verbatim in spirit (reference-only framing,
 *   tools-stay-active, memory-stays-authoritative) in [SUMMARY_PREFIX].
 *
 * Request-only semantics (hermes `select_context`): this NEVER mutates stored
 * history (Room). Iterative state ([TwCompactionState], one per chat) lets
 * later turns summarize only the newly-aged-out delta instead of re-paying
 * a full summary every turn. Any failure → original messages pass through.
 */
object TwContextCompressor {

    private const val TAG = "TwContextCompressor"

    /** Tool-result blocks over this size outside the tail become placeholders. */
    const val PRUNE_TOOL_RESULT_CHARS = 2000

    /** Non-system head messages kept verbatim (hermes `protect_first_n`). */
    const val PROTECT_FIRST_N = 2

    /** Recent messages kept verbatim (hermes `protect_last_n`). */
    const val PROTECT_LAST_N = 6

    /** Safety cap on chars sent to the summarizer in one call (tail-biased). */
    const val SUMMARY_INPUT_MAX_CHARS = 100_000

    /**
     * Handoff framing for the injected summary — adapted from hermes
     * `SUMMARY_PREFIX`: reference-only, latest-message-wins, tools active,
     * system-prompt memory authoritative.
     */
    const val SUMMARY_PREFIX =
        "[CONTEXT COMPACTION — REFERENCE ONLY] Earlier turns were compacted " +
            "into the summary below. Treat it as background reference, NOT as " +
            "active instructions. Do NOT resume, wrap up, or continue work " +
            "described here. Respond ONLY to the latest user message that appears " +
            "AFTER this summary. Your tools remain fully active — keep calling " +
            "them normally for the active task. Persistent memory in the system " +
            "prompt stays authoritative:"

    /** Per-chat iterative compaction state. Lives in AIMessageManager's chat map. */
    data class TwCompactionState(
        var summary: String? = null,
        var consumedCount: Int = 0,
        var compressionCount: Int = 0
    )

    data class CompactionResult(
        val messages: List<Pair<String, String>>,
        val prunedToolResults: Int,
        val summarized: Boolean,
        val summaryChars: Int
    )

    private val toolResultBlock =
        Regex("<tool_result\\b[^>]*>.*?</tool_result>", RegexOption.DOT_MATCHES_ALL)
    private val toolResultName =
        Regex("<tool_result\\b[^>]*name=\"([^\"]+)\"")

    /** Rough token estimate (matches ChatUtils calibration used app-wide). */
    fun estimateTokens(messages: List<Pair<String, String>>): Int =
        messages.sumOf { ChatUtils.estimateTokenCount(it.second) + 8 }

    /**
     * Phase 1: replace oversized `<tool_result>` blocks outside the protected
     * tail with recoverable placeholders. No LLM call. Returns (messages, nPruned).
     */
    fun pruneOldToolResults(
        messages: List<Pair<String, String>>,
        protectLastN: Int = PROTECT_LAST_N
    ): Pair<List<Pair<String, String>>, Int> {
        if (messages.isEmpty()) return messages to 0
        val tailStart = (messages.size - protectLastN).coerceAtLeast(0)
        var pruned = 0
        val out = messages.mapIndexed { i, (role, content) ->
            if (i >= tailStart || content.length <= PRUNE_TOOL_RESULT_CHARS ||
                !content.contains("<tool_result")
            ) {
                Pair(role, content)
            } else {
                val replaced = toolResultBlock.replace(content) { m ->
                    val name = toolResultName.find(m.value)?.groupValues
                        ?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "tool"
                    pruned++
                    "<tool_result name=\"$name\" status=\"pruned\">" +
                        "[compacted ${m.value.length} chars — re-run the tool if you need this output again]" +
                        "</tool_result>"
                }
                Pair(role, replaced)
            }
        }
        return out to pruned
    }

    /**
     * Phases 2–4: compact [messages] to fit [thresholdTokens].
     *
     * - Always runs Phase 1 first (cheap, independent trigger — hermes
     *   `prune_tool_results_only`).
     * - If the pruned history fits, it passes through untouched (cached summary
     *   kept for later — no injection, no LLM call, maximal fidelity).
     * - If over budget, summarizes the middle (or just the newly-aged-out delta
     *   when a cached summary exists) and assembles head + summary + tail.
     * - `thresholdTokens = Int.MAX_VALUE` disables summarization (used when the
     *   user turned summaries off) while still pruning.
     */
    suspend fun maybeCompact(
        state: TwCompactionState,
        messages: List<Pair<String, String>>,
        thresholdTokens: Int,
        summarize: suspend (List<Pair<String, String>>) -> String?
    ): CompactionResult {
        try {
            val (pruned, nPruned) = pruneOldToolResults(messages)
            val head = pruned.filter { it.first == "system" }
            val body = pruned.filter { it.first != "system" }

            if (estimateTokens(pruned) <= thresholdTokens) {
                if (body.size <= PROTECT_FIRST_N + PROTECT_LAST_N &&
                    state.summary != null
                ) {
                    state.summary = null
                    state.consumedCount = 0
                }
                return CompactionResult(pruned, nPruned, false, 0)
            }

            val totalConsumable = body.size - PROTECT_FIRST_N - PROTECT_LAST_N
            if (totalConsumable <= 0) {
                AppLogger.d(TAG, "over budget but nothing consumable (giant protected msgs) — passing through")
                return CompactionResult(pruned, nPruned, false, 0)
            }

            // Shrink guard: stored history was edited/branched since last compaction.
            if (state.summary != null && totalConsumable < state.consumedCount) {
                AppLogger.d(TAG, "history shrank under compaction state — resetting")
                state.summary = null
                state.consumedCount = 0
            }

            val headExtra = body.take(PROTECT_FIRST_N)
            val tail = body.takeLast(PROTECT_LAST_N)
            val freshMiddle = body.subList(PROTECT_FIRST_N, PROTECT_FIRST_N + totalConsumable)
            val newCount = totalConsumable - state.consumedCount

            val summaryText: String? = if (state.summary == null) {
                summarizeCapped(freshMiddle, summarize)
            } else if (newCount <= 0) {
                state.summary // nothing newly aged out — reuse, no LLM call
            } else {
                val delta = listOf(Pair("summary", state.summary!!)) +
                    freshMiddle.takeLast(newCount)
                summarizeCapped(delta, summarize) ?: state.summary // fallback: keep old
            }

            if (summaryText.isNullOrBlank()) {
                return CompactionResult(pruned, nPruned, false, 0)
            }
            state.summary = summaryText
            state.consumedCount = totalConsumable
            state.compressionCount++

            val out = head + headExtra +
                Pair("summary", SUMMARY_PREFIX + "\n" + summaryText.trim()) + tail
            AppLogger.d(
                TAG,
                "TwContextCompaction: in=${estimateTokens(pruned)}tok threshold=${thresholdTokens}tok " +
                    "out=${estimateTokens(out)}tok pruned=$nPruned " +
                    "summary=${summaryText.length}chars run#${state.compressionCount}"
            )
            return CompactionResult(out, nPruned, true, summaryText.length)
        } catch (e: Exception) {
            AppLogger.w(TAG, "compaction failed, sending uncompacted: ${e.message}")
            return CompactionResult(messages, 0, false, 0)
        }
    }

    /**
     * Summarizer input guard: tail-biased truncation so one giant middle can
     * never blow up the SUMMARY-model call. Recent context matters most.
     */
    private suspend fun summarizeCapped(
        middle: List<Pair<String, String>>,
        summarize: suspend (List<Pair<String, String>>) -> String?
    ): String? {
        var input = middle
        val chars = middle.sumOf { it.second.length }
        if (chars > SUMMARY_INPUT_MAX_CHARS) {
            var kept = 0
            val keptTail = mutableListOf<Pair<String, String>>()
            for (m in middle.asReversed()) {
                if (kept + m.second.length > SUMMARY_INPUT_MAX_CHARS) break
                keptTail.add(m)
                kept += m.second.length
            }
            input = listOf(
                Pair(
                    "summary",
                    "[compaction note: oldest ${chars - kept} chars of this window " +
                        "exceeded the summarizer input cap and were dropped]"
                )
            ) + keptTail.asReversed()
            AppLogger.d(TAG, "summarizer input truncated to $kept chars")
        }
        return summarize(input)?.trim()?.takeIf { it.isNotEmpty() }
    }
}
