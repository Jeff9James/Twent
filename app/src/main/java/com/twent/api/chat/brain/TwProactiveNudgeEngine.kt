package com.twent.api.chat.brain

import android.content.Context
import com.twent.api.chat.EnhancedAIService
import com.twent.api.chat.llmprovider.AIServiceFactory
import com.twent.api.chat.brain.ledger.GateDecision
import com.twent.api.chat.brain.ledger.WatchDefinition
import com.twent.data.model.FunctionType
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * REAL Instinct proactiveness — the autonomous utility-driven loop.
 *
 * Thesis: "Genuine proactivity emerges from the full stack: stateful memory +
 * continuous event observation + explicit commitment tracking + a risk-aware
 * action policy. It requires a dynamic sense of state differentials. So, while
 * you're asleep if an email arrives, the background engine digests it and
 * notices a delta against the notepad."
 *
 * Previous implementation was delivery-proactive but creation-reactive:
 * WatchEvaluator only fired watches the user seeded. This engine is
 * creation-proactive: it reads the full consolidated state (BeliefProjection
 * + recent Ledger delta + open Watches + gate_history) and asks the LLM,
 * without any user prompt, "what 0-2 things deserve interruption right now?"
 *
 * Every evaluation — including SILENCE — is recorded as a GATE_DECISION commit
 * + gate_history.jsonl line. "Silence you can't audit isn't evidence."
 */
object TwProactiveNudgeEngine {

    private const val TAG = "TwProactiveNudgeEngine"
    private const val MAX_NUDGES_PER_EVAL = 2
    private const val MAX_BELIEF_ENTRIES = 12
    private const val MAX_LEDGER_COMMITS = 30
    private const val MAX_WATCHES = 15
    private const val MAX_GATE_HISTORY = 10

    private val NUDGE_SYSTEM_PROMPT = buildString {
        appendLine("You are Instinct — a utility-driven memory compiler, not a database, not a graph.")
        appendLine("You run continuously over the episodic stream of a personal life while the user is not prompting you.")
        appendLine()
        appendLine("You have 4 tiers of state:")
        appendLine("  1. Ephemeral Ingestion — raw transcripts held only for digestion, then discarded")
        appendLine("  2. Selective Semantic Ledger — append-only log of admitted events with provenance")
        appendLine("  3. Belief & Preference Map — projection importance×decayScore where supersededBy==null, computed at read time")
        appendLine("  4. Commitment Scratchpad — durable Watches evaluated against the commit change stream (including silence watches)")
        appendLine()
        appendLine("On each background tick you ask the 3 Instinct questions:")
        appendLine("  1. What here changes our understanding of the user? (beliefs, preferences, habits)")
        appendLine("  2. What active task/commitment just moved forward or stalled? (delta vs scratchpad)")
        appendLine("  3. What can be safely discarded? (trivia, already-compiled facts)")
        appendLine()
        appendLine("Then you apply TWO utility functions:")
        appendLine("  Admission Utility — expected future value vs maintenance cost. Only durable facts justify storage.")
        appendLine("  Action Utility (Interruption Gate) — four-valued: ACT / ASK / DEFER / SILENCE. Evaluate risk, irreversibility, authority.")
        appendLine("    - ACT: high-value, authorized, reversible (update a hold) — notify silently")
        appendLine("    - ASK: consequential/irreversible (send email, payment, external message) — ask for confirmation")
        appendLine("    - DEFER: worth remembering but not now — create a Watch for later")
        appendLine("    - SILENCE: low EV — do nothing. Silence IS evidence; choose it when the bet is not worth waking the user.")
        appendLine()
        appendLine("Input: you receive consolidated state — Belief projection, recent Ledger commits (the delta), open Watches, recent Gate decisions, current time.")
        appendLine("Task: decide if ANY state differential deserves proactive interruption RIGHT NOW without the user asking.")
        appendLine("Rules:")
        appendLine("  - Return 0 nudges if nothing crosses the action threshold. Empty is correct and preferred. Do not invent tasks.")
        appendLine("  - At most 2 nudges. Each must cite which ledger commit or belief it derives from.")
        appendLine("  - Prefer forgetting: Borges' Funes — thinking is forgetting differences, generalizing.")
        appendLine("  - Data minimization: durable facts are the asset, raw exhaust is liability. Do not hoard.")
        appendLine()
        appendLine("OUTPUT — Return ONLY valid JSON, no other text:")
        appendLine("""{"nudges":[{"title":"Short title","description":"Why this delta matters now (cite belief/watch/ledger)","reason":"delta vs habit_map","risk":0,"reversibility":"reversible","authority":"authorized","expectedValue":0.5,"tags":["..."],"citations":["commitId"]}],"new_watches":[{"title":"...","description":"...","predicate":"keyword for ledger match","silence_after_ms":null,"priority":5,"tags":["..."]}]}""")
        appendLine("Field specs:")
        appendLine("  - risk 0-10, reversibility reversible|consequential|irreversible, authority authorized|needs_confirm|unauthorized, expectedValue 0.0-1.0")
        appendLine("""  - If nothing deserves interruption, return {"nudges":[],"new_watches":[]}""")
        appendLine("  - Be conservative. A well-timed silence proves you understand the user better than a needy ping.")
    }

    data class NudgeCandidate(
        val title: String,
        val description: String,
        val reason: String,
        val risk: Int,
        val reversibility: String,
        val authority: String,
        val expectedValue: Float,
        val tags: List<String>,
        val citations: List<String>
    )

    data class WatchCandidate(
        val title: String,
        val description: String,
        val predicate: String,
        val silenceAfterMs: Long?,
        val priority: Int,
        val tags: List<String>
    )

    /**
     * Autonomous tick — called by WorkManager without any user message.
     * Loads consolidated state, asks LLM, gates each proposal, notifies at most 1.
     * ALWAYS logs a GATE_DECISION for every proposal including SILENCE/DEFER.
     */
    suspend fun evaluate(context: Context): Int {
        // Respect user pref + foreground — same contract as TwProactiveEngine
        val prefs = com.twent.data.preferences.DisplayPreferencesManager.getInstance(context)
        val notificationsEnabled = runCatching { prefs.enableReplyNotification.first() }.getOrDefault(false)
        if (!notificationsEnabled) {
            AppLogger.d(TAG, "Nudge tick skipped: notifications disabled")
            return 0
        }
        val appInForeground = com.twent.core.application.ActivityLifecycleManager.getCurrentActivity() != null
        if (appInForeground) {
            AppLogger.d(TAG, "Nudge tick skipped: app in foreground (not while asleep)")
            return 0
        }

        // Cooldown: at most 1 proactive LLM nudge per 3h via gate history (avoid token burn + spam)
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        val recentGates = runCatching { ledger.readGateHistory(System.currentTimeMillis() - 3 * 60 * 60 * 1000L) }.getOrDefault(emptyList())
        val autonomousGates = recentGates.count { it.watchId.startsWith("nudge:") || it.watchId.startsWith("instinct:") }
        if (autonomousGates >= 1) {
            AppLogger.d(TAG, "Nudge tick throttled: $autonomousGates autonomous gates in last 3h")
            return 0
        }

        return withContext(Dispatchers.IO) {
            try {
                val memoryManager = TwMemoryManager.getInstance(context)
                val watchManager = TwWatchManager.getInstance(context)

                val projection = runCatching { memoryManager.buildBeliefProjection(topK = MAX_BELIEF_ENTRIES) }.getOrNull()
                val beliefLines = projection?.entries?.joinToString("\n") { e ->
                    "- [${e.category}] ${e.title}: ${e.content.take(140)} (score=${String.format(Locale.US, "%.2f", e.score)} decay=${String.format(Locale.US, "%.2f", e.decayScore)})"
                } ?: "(no beliefs yet)"

                val allCommits = runCatching { ledger.readAll() }.getOrDefault(emptyList())
                val recentCommits = allCommits.takeLast(MAX_LEDGER_COMMITS)
                val commitLines = if (recentCommits.isEmpty()) "(ledger empty)"
                else recentCommits.joinToString("\n") { c ->
                    val payload = c.payload?.take(140)?.replace("\n", " ") ?: c.type.name
                    "- [${c.type.name} ${c.id.take(8)} @${formatTime(c.timestamp)}] $payload digest=${c.digest?.take(8) ?: "-"}"
                }

                val openWatches = runCatching { watchManager.getOpen() }.getOrDefault(emptyList()).take(MAX_WATCHES)
                val watchLines = if (openWatches.isEmpty()) "(no open watches)"
                else openWatches.joinToString("\n") { w ->
                    "- [${w.status} p${w.priority}] ${w.title}: ${w.description.take(120)} predicate='${w.predicate}' silence=${w.silenceWindowMs} created=${formatTime(w.createdAt)}"
                }

                val gateLines = if (recentGates.isEmpty()) "(no recent gate decisions)"
                else recentGates.takeLast(MAX_GATE_HISTORY).joinToString("\n") { g ->
                    "- [${g.decision.name} ${g.watchId.take(16)}] risk=${g.risk} ${g.reason.take(100)}"
                }

                val nowStr = formatTime(System.currentTimeMillis())
                val timeZone = TimeZone.getDefault().id

                val stateBlock = buildString {
                    appendLine("=== CURRENT TIME ===")
                    appendLine("$nowStr ($timeZone)")
                    appendLine()
                    appendLine("=== BELIEF PROJECTION (importance×decay, superseded excluded) — ${projection?.totalAdmitted ?: 0} admitted, ${projection?.supersededCount ?: 0} superseded ===")
                    appendLine(beliefLines)
                    appendLine()
                    appendLine("=== RECENT LEDGER DELTA (last $MAX_LEDGER_COMMITS commits, oldest→newest) — total ${allCommits.size} ===")
                    appendLine(commitLines)
                    appendLine()
                    appendLine("=== OPEN WATCHES (commit scratchpad) — ${openWatches.size} open ===")
                    appendLine(watchLines)
                    appendLine()
                    appendLine("=== RECENT GATE HISTORY (last 3h) — proves prior silences are auditable ===")
                    appendLine(gateLines)
                }

                AppLogger.d(TAG, "Nudge tick: belief=${projection?.entries?.size ?: 0} commits=${recentCommits.size} watches=${openWatches.size}")

                val result = callModel(context, stateBlock)
                if (result == null) {
                    // LLM unavailable or empty — record auditable silence
                    val silenceGate = ActionGate.evaluate(
                        risk = 1, reversibility = "reversible", authority = "authorized",
                        expectedValue = 0.05f, watchId = "instinct:tick:${System.currentTimeMillis()}", ledgerCommitId = allCommits.lastOrNull()?.id ?: ""
                    ).copy(decision = GateDecision.SILENCE, reason = "LLM unavailable or no delta — auditable silence (EV 0.05)")
                    runCatching { ledger.appendGateDecision(silenceGate) }
                    AppLogger.d(TAG, "Nudge tick: no LLM result — SILENCE logged")
                    return@withContext 0
                }

                val (nudges, newWatches) = result

                // Persist any new watches the compiler proposes (DEFER path)
                for (nw in newWatches.take(2)) {
                    if (nw.title.isBlank()) continue
                    runCatching {
                        watchManager.addWatch(
                            WatchDefinition(
                                title = nw.title.trim(),
                                description = nw.description.trim(),
                                predicate = nw.predicate.trim(),
                                silenceWindowMs = nw.silenceAfterMs,
                                priority = nw.priority.coerceIn(1, 10),
                                tags = nw.tags,
                                extra = mapOf("origin" to "instinct_nudge")
                            )
                        )
                    }
                    AppLogger.d(TAG, "Instinct created watch: ${nw.title}")
                }

                if (nudges.isEmpty()) {
                    val silenceGate = ActionGate.evaluate(
                        risk = 1, reversibility = "reversible", authority = "authorized",
                        expectedValue = 0.08f, watchId = "instinct:tick:${System.currentTimeMillis()}", ledgerCommitId = allCommits.lastOrNull()?.id ?: ""
                    ).copy(decision = GateDecision.SILENCE, reason = "Compiler evaluated delta — no nudge crossed threshold (auditable silence)")
                    runCatching { ledger.appendGateDecision(silenceGate) }
                    AppLogger.d(TAG, "Nudge tick: 0 nudges — SILENCE logged (degrades gracefully, not needy)")
                    return@withContext 0
                }

                var notified = 0
                for (n in nudges.take(MAX_NUDGES_PER_EVAL)) {
                    if (n.title.isBlank()) continue
                    val gate = ActionGate.evaluate(
                        risk = n.risk.coerceIn(0, 10),
                        reversibility = n.reversibility.ifBlank { "reversible" },
                        authority = n.authority.ifBlank { "authorized" },
                        expectedValue = n.expectedValue.coerceIn(0f, 1f),
                        watchId = "instinct:${n.title.hashCode()}",
                        ledgerCommitId = n.citations.firstOrNull() ?: allCommits.lastOrNull()?.id ?: ""
                    )
                    // Always log — SILENCE is evidence
                    runCatching { ledger.appendGateDecision(gate) }

                    when (gate.decision) {
                        GateDecision.ACT, GateDecision.ASK -> {
                            if (notified == 0) {
                                TwProactiveEngine.sendInstinctNotification(
                                    context = context,
                                    title = n.title,
                                    description = n.description,
                                    reason = n.reason,
                                    needsAsk = gate.decision == GateDecision.ASK
                                )
                                notified++
                                AppLogger.i(TAG, "Instinct nudge notified: ${n.title} -> ${gate.decision} EV=${n.expectedValue}")
                            } else {
                                AppLogger.d(TAG, "Instinct nudge gated ${gate.decision} but throttled (1 per tick): ${n.title}")
                            }
                        }
                        GateDecision.DEFER -> {
                            // Turn DEFER into a watch for later firing
                            runCatching {
                                watchManager.addWatch(
                                    WatchDefinition(
                                        title = n.title,
                                        description = "${n.description} — ${n.reason}",
                                        predicate = n.tags.firstOrNull() ?: n.title,
                                        priority = (n.expectedValue * 10).toInt().coerceIn(1, 10),
                                        tags = n.tags + "deferred",
                                        extra = mapOf("origin" to "instinct_defer", "reason" to n.reason)
                                    )
                                )
                            }
                            AppLogger.d(TAG, "Instinct DEFER -> watch: ${n.title}")
                        }
                        GateDecision.SILENCE -> {
                            AppLogger.d(TAG, "Instinct SILENCE (auditable): ${n.title} EV=${n.expectedValue} -> ${gate.reason}")
                        }
                    }
                    if (notified >= 1) break // at most 1 notification per tick
                }
                notified
            } catch (e: Exception) {
                AppLogger.w(TAG, "Nudge tick failed: ${e.message}")
                0
            }
        }
    }

    private suspend fun callModel(context: Context, stateBlock: String): Pair<List<NudgeCandidate>, List<WatchCandidate>>? {
        val modelConfig = try { EnhancedAIService.getModelConfigForFunction(context, FunctionType.CHAT) } catch (_: Exception) { return null }
        val apiPrefs = ApiPreferences.getInstance(context)
        val customHeaders = try { apiPrefs.getCustomHeaders() } catch (_: Exception) { "{}" }
        val manager = ModelConfigManager(context)
        val service = try {
            AIServiceFactory.createService(config = modelConfig, customHeadersJson = customHeaders, modelConfigManager = manager, context = context)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Cannot create service: ${e.message}")
            return null
        }
        val fullPrompt = "$NUDGE_SYSTEM_PROMPT\n\n$stateBlock"
        val raw = try {
            val stream = service.sendMessage(
                context = context, message = fullPrompt, chatHistory = emptyList(),
                modelParameters = emptyList(), enableThinking = false, stream = false,
                availableTools = null, preserveThinkInHistory = false
            )
            val sb = StringBuilder()
            stream.collect { chunk -> sb.append(chunk) }
            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.w(TAG, "Nudge LLM call failed: ${e.message}")
            return null
        }
        if (raw.isBlank()) return null
        return parseResult(raw)
    }

    private fun parseResult(raw: String): Pair<List<NudgeCandidate>, List<WatchCandidate>>? {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.substringAfter('\n')
            s = s.substringBeforeLast("```").trim()
        }
        return try {
            val root = JSONObject(s)
            val nudgesArr = root.optJSONArray("nudges") ?: JSONArray()
            val watchesArr = root.optJSONArray("new_watches") ?: JSONArray()
            val nudges = buildList {
                for (i in 0 until nudgesArr.length()) {
                    val o = nudgesArr.getJSONObject(i)
                    val title = o.optString("title", "").trim()
                    if (title.isBlank()) continue
                    add(NudgeCandidate(
                        title = title,
                        description = o.optString("description", "").trim(),
                        reason = o.optString("reason", "").trim(),
                        risk = o.optInt("risk", 3),
                        reversibility = o.optString("reversibility", "reversible").trim(),
                        authority = o.optString("authority", "authorized").trim(),
                        expectedValue = o.optDouble("expectedValue", o.optDouble("expected_value", 0.5)).toFloat(),
                        tags = jsonStringList(o.optJSONArray("tags")),
                        citations = jsonStringList(o.optJSONArray("citations"))
                    ))
                }
            }
            val watches = buildList {
                for (i in 0 until watchesArr.length()) {
                    val o = watchesArr.getJSONObject(i)
                    val title = o.optString("title", "").trim()
                    if (title.isBlank()) continue
                    add(WatchCandidate(
                        title = title,
                        description = o.optString("description", "").trim(),
                        predicate = o.optString("predicate", "").trim(),
                        silenceAfterMs = o.optLong("silence_after_ms", o.optLong("silenceAfterMs", -1L)).takeIf { it > 0 },
                        priority = o.optInt("priority", 5),
                        tags = jsonStringList(o.optJSONArray("tags"))
                    ))
                }
            }
            nudges to watches
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to parse nudge JSON: ${e.message} raw=${raw.take(400)}")
            null
        }
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList { for (i in 0 until arr.length()) arr.optString(i, "")?.takeIf { it.isNotBlank() }?.let { add(it.trim()) } }
    }

    private fun formatTime(ms: Long): String {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            sdf.timeZone = TimeZone.getDefault()
            sdf.format(Date(ms))
        } catch (_: Exception) { ms.toString() }
    }
}
