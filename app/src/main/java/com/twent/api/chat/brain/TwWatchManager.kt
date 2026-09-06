package com.twent.api.chat.brain

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.twent.api.chat.brain.ledger.ActionGateDecision
import com.twent.api.chat.brain.ledger.CommitType
import com.twent.api.chat.brain.ledger.GateDecision
import com.twent.api.chat.brain.ledger.LedgerCommit
import com.twent.api.chat.brain.ledger.TwLedgerStore
import com.twent.api.chat.brain.ledger.WatchDefinition
import com.twent.api.chat.brain.ledger.WatchFire
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Durable attention state — KIP Watch.
 * Evaluated against the commit change stream. Including silence watches: fire if nothing arrives by Thursday.
 *
 * Persists to brain/watches.json (JSON array).
 * Migrates legacy follow_up_data.json on first run.
 */
class TwWatchManager(private val context: Context) {

    companion object {
        private const val TAG = "TwWatchManager"
        private const val FILE_NAME = "watches.json"
        private const val LEGACY_FILE = "follow_up_data.json"

        @Volatile private var INSTANCE: TwWatchManager? = null
        fun getInstance(ctx: Context): TwWatchManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwWatchManager(ctx.applicationContext).also { INSTANCE = it }
            }

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
        private val gson = Gson()
    }

    private val file: File by lazy { File(brainDir, FILE_NAME) }
    private val legacyFile: File by lazy { File(context.filesDir, LEGACY_FILE) }
    private val brainDir: File by lazy { File(context.filesDir, "brain") }
    private val mutex = Mutex()
    @Volatile private var cachedOpen: List<WatchDefinition> = emptyList()
    @Volatile private var migrated = false

    fun migrateIfNeeded() { /* bootstrap calls ensureMigrated lazily; no-op here for compat */ }

    suspend fun migrateIfNeededSuspend() = ensureMigrated()

    private suspend fun ensureMigrated() {
        if (migrated) return
        mutex.withLock {
            if (migrated) return@withLock
            withContext(Dispatchers.IO) {
                if (!file.exists() && legacyFile.exists()) {
                    try {
                        val text = legacyFile.readText()
                        if (text.isNotBlank()) {
                            val type = object : TypeToken<List<TwFollowUp>>() {}.type
                            val legacy: List<TwFollowUp> = gson.fromJson(text, type) ?: emptyList()
                            val watches = legacy.map { fu ->
                                WatchDefinition(
                                    id = fu.id,
                                    title = fu.title,
                                    description = fu.description,
                                    predicate = fu.title,
                                    silenceWindowMs = fu.dueAt?.let { due -> (due - fu.createdAt).coerceAtLeast(0L) },
                                    priority = fu.priority,
                                    tags = fu.tags,
                                    createdAt = fu.createdAt,
                                    updatedAt = fu.updatedAt,
                                    status = fu.status.name,
                                    snoozedUntil = fu.snoozedUntil,
                                    lastNotifiedAt = fu.lastNotifiedAt,
                                    extra = fu.extra
                                )
                            }
                            file.writeText(json.encodeToString(watches))
                            AppLogger.i(TAG, "Migrated ${watches.size} follow-ups → watches")
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Migration failed", e)
                    }
                }
                if (file.exists()) {
                    try {
                        val watches = loadAllLocked()
                        cachedOpen = watches.filter { it.status == "OPEN" }
                    } catch (_: Exception) {}
                }
                migrated = true
            }
        }
    }

    suspend fun addWatch(def: WatchDefinition): WatchDefinition = withContext(Dispatchers.IO) {
        ensureMigrated()
        mutex.withLock {
            val list = loadAllLocked().toMutableList()
            val withId = if (def.id.isBlank()) def.copy(id = java.util.UUID.randomUUID().toString()) else def
            list.add(withId)
            saveLocked(list)
            refreshCacheLocked(list)
            // Ledger commit
            try {
                val ledger = TwLedgerStore.getInstance(context)
                ledger.ensureCreated()
                ledger.append(
                    LedgerCommit(
                        type = CommitType.WATCH_FIRE,
                        payload = "Watch created: ${withId.title} predicate='${withId.predicate}' silence=${withId.silenceWindowMs}",
                        parentIds = emptyList(),
                        metadata = mapOf("watchId" to withId.id, "title" to withId.title)
                    )
                )
            } catch (_: Exception) {}
            AppLogger.d(TAG, "Added watch: ${withId.title}")
            withId
        }
    }

    suspend fun updateStatus(id: String, status: String): WatchDefinition? = withContext(Dispatchers.IO) {
        ensureMigrated()
        mutex.withLock {
            val list = loadAllLocked().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@withLock null
            val updated = list[idx].copy(status = status, updatedAt = System.currentTimeMillis())
            list[idx] = updated
            saveLocked(list)
            refreshCacheLocked(list)
            updated
        }
    }

    suspend fun snooze(id: String, until: Long): WatchDefinition? = withContext(Dispatchers.IO) {
        ensureMigrated()
        mutex.withLock {
            val list = loadAllLocked().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@withLock null
            val updated = list[idx].copy(status = "SNOOZED", snoozedUntil = until, updatedAt = System.currentTimeMillis())
            list[idx] = updated
            saveLocked(list)
            refreshCacheLocked(list)
            updated
        }
    }

    suspend fun markNotified(id: String): WatchDefinition? = withContext(Dispatchers.IO) {
        ensureMigrated()
        mutex.withLock {
            val list = loadAllLocked().toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@withLock null
            val updated = list[idx].copy(lastNotifiedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
            list[idx] = updated
            saveLocked(list)
            refreshCacheLocked(list)
            updated
        }
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        ensureMigrated()
        mutex.withLock {
            val list = loadAllLocked().toMutableList()
            val removed = list.removeAll { it.id == id }
            if (removed) {
                saveLocked(list)
                refreshCacheLocked(list)
            }
            removed
        }
    }

    suspend fun getById(id: String): WatchDefinition? = withContext(Dispatchers.IO) {
        ensureMigrated()
        loadAllLocked().find { it.id == id }
    }

    fun getOpenSnapshot(): List<WatchDefinition> = cachedOpen

    suspend fun getOpen(): List<WatchDefinition> = withContext(Dispatchers.IO) {
        ensureMigrated()
        loadAllLocked().filter { it.status == "OPEN" }
    }

    suspend fun getAll(): List<WatchDefinition> = withContext(Dispatchers.IO) {
        ensureMigrated()
        loadAllLocked()
    }

    /**
     * Evaluate all OPEN watches against ledger commits.
     * - Predicate match: if any commit payload contains predicate substring (case-insensitive) or type matches.
     * - Silence watch: if silenceWindowMs != null and no matching commit since watch creation + window expired → fire.
     */
    suspend fun evaluate(ledgerCommits: List<LedgerCommit>): List<WatchFire> = withContext(Dispatchers.IO) {
        ensureMigrated()
        val now = System.currentTimeMillis()
        val watches = loadAllLocked().filter { it.status == "OPEN" }
        val fires = mutableListOf<WatchFire>()
        for (w in watches) {
            val isSnoozed = w.snoozedUntil != null && w.snoozedUntil > now
            if (isSnoozed) continue
            val predicate = w.predicate.trim()
            val matchingCommits = if (predicate.isBlank()) emptyList() else ledgerCommits.filter { c ->
                c.timestamp >= w.createdAt &&
                ((c.payload?.contains(predicate, ignoreCase = true) == true) ||
                 c.type.name.equals(predicate, ignoreCase = true) ||
                 c.metadata.values.any { it.contains(predicate, ignoreCase = true) })
            }
            if (matchingCommits.isNotEmpty()) {
                val latest = matchingCommits.maxByOrNull { it.timestamp }
                fires.add(WatchFire(watchId = w.id, isSilenceFire = false, triggeringCommitId = latest?.id, reason = "predicate '$predicate' matched commit ${latest?.id?.take(8)}"))
                continue
            }
            // Silence watch check
            if (w.silenceWindowMs != null && w.silenceWindowMs > 0) {
                val deadline = w.createdAt + w.silenceWindowMs
                if (now >= deadline) {
                    // No matching commit arrived within window
                    val recentlyNotified = w.lastNotifiedAt != null && (now - w.lastNotifiedAt) < 60 * 60 * 1000L
                    if (!recentlyNotified) {
                        fires.add(WatchFire(watchId = w.id, isSilenceFire = true, reason = "silence window ${w.silenceWindowMs}ms expired with no '$predicate'"))
                    }
                }
            }
        }
        fires
    }

    suspend fun getDueNow(topK: Int = 10): List<WatchDefinition> = withContext(Dispatchers.IO) {
        ensureMigrated()
        val now = System.currentTimeMillis()
        val fires = evaluate(TwLedgerStore.getInstance(context).readAll())
        val fireIds = fires.map { it.watchId }.toSet()
        loadAllLocked()
            .filter { it.id in fireIds || (it.silenceWindowMs == null && it.status == "OPEN" && (it.snoozedUntil ?: 0L) <= now) }
            .sortedWith(compareByDescending<WatchDefinition> { it.priority }.thenBy { it.createdAt })
            .take(topK)
    }

    // ─── Internal ──────────────────────────────────────────────────────────

    private fun loadAllLocked(): List<WatchDefinition> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) emptyList()
            else json.decodeFromString<List<WatchDefinition>>(text)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load watches", e)
            emptyList()
        }
    }

    private fun saveLocked(list: List<WatchDefinition>) {
        brainDir.mkdirs()
        // Also ensure parent dir for file (filesDir already exists)
        file.writeText(json.encodeToString(list))
    }

    private fun refreshCacheLocked(list: List<WatchDefinition>) {
        cachedOpen = list.filter { it.status == "OPEN" }
    }
}

/**
 * Risk-aware action gate — KIP action_gate.
 * Decides ACT / ASK / DEFER / SILENCE based on risk, reversibility, authority, expected value.
 * Every evaluation is recorded as provenance; SILENCE is auditable evidence.
 */
object ActionGate {

    /**
     * Evaluate gate.
     * @param risk 0-10 (10 = high risk / irreversible financial, comms)
     * @param reversibility reversible|consequential|irreversible
     * @param authority authorized|needs_confirm|unauthorized
     * @param expectedValue 0.0-1.0 — utility of acting now
     */
    fun evaluate(
        risk: Int,
        reversibility: String,
        authority: String,
        expectedValue: Float,
        watchId: String = "",
        ledgerCommitId: String = ""
    ): ActionGateDecision {
        val rev = reversibility.lowercase()
        val auth = authority.lowercase()
        val decision = when {
            auth == "unauthorized" -> GateDecision.DEFER
            rev == "irreversible" || risk >= 8 -> GateDecision.ASK
            auth == "needs_confirm" && expectedValue < 0.7f -> GateDecision.ASK
            expectedValue < 0.2f -> GateDecision.SILENCE
            expectedValue < 0.4f -> GateDecision.DEFER
            else -> GateDecision.ACT
        }
        val reason = buildString {
            append("risk=$risk rev=$rev auth=$auth EV=$expectedValue -> $decision")
            if (decision == GateDecision.SILENCE) append(" (auditable silence: low EV)")
            if (decision == GateDecision.ASK) append(" (requires confirmation)")
        }
        return ActionGateDecision(
            watchId = watchId,
            ledgerCommitId = ledgerCommitId.ifBlank { watchId },
            decision = decision,
            risk = risk.coerceIn(0, 10),
            reversibility = rev,
            authority = auth,
            reason = reason
        )
    }

    /** Convenience: evaluate from WatchDefinition priority as EV proxy. */
    fun evaluateForWatch(watch: WatchDefinition, ledgerCommitId: String = ""): ActionGateDecision {
        // Priority 1-10 → EV 0.1-1.0; watches with silence fire get higher urgency
        val ev = (watch.priority / 10f).coerceIn(0f, 1f)
        val actionType = actionTypeForWatch(watch)
        return evaluateForAction(actionType = actionType, expectedValue = ev, watchId = watch.id, ledgerCommitId = ledgerCommitId)
    }

    /**
     * Tool-aware gate — the "hasty doer" fix.
     * Risk comes from what the action DOES (its type), not just tag heuristics:
     * - payment: spending money — irreversible, always ASK
     * - external_message: email/SMS/WhatsApp/post sent as the user — consequential, always ASK
     * - auth_change: password/session/permission changes — always ASK (never "change passwords without asking")
     * - data_share: user data sent outward — ASK
     * - cancel: subscription/booking cancellation — consequential, ASK
     * - reversible_write: calendar hold, note, reminder — EV decides ACT/SILENCE
     * - read: queries and lookups — never ASK, EV decides ACT/SILENCE
     *
     * Phishing guard: content with untrusted provenance (inbox/web/third-party) may carry
     * injected instructions — any outward action derived from it floors at ASK, never ACT.
     */
    fun evaluateForAction(
        actionType: String,
        risk: Int = 0,
        expectedValue: Float,
        untrusted: Boolean = false,
        watchId: String = "",
        ledgerCommitId: String = ""
    ): ActionGateDecision {
        val type = actionType.trim().lowercase()
        val (floorRisk, reversibility, authority) = when (type) {
            "payment" -> Triple(9, "irreversible", "needs_confirm")
            "external_message" -> Triple(6, "consequential", "needs_confirm")
            "auth_change" -> Triple(9, "irreversible", "needs_confirm")
            "data_share" -> Triple(7, "consequential", "needs_confirm")
            "cancel" -> Triple(6, "consequential", "needs_confirm")
            "reversible_write" -> Triple(2, "reversible", "authorized")
            "read" -> Triple(0, "reversible", "authorized")
            else -> Triple(3, "reversible", "authorized")
        }
        val outward = type in setOf("payment", "external_message", "auth_change", "data_share", "cancel")
        if (untrusted && outward) {
            return ActionGateDecision(
                watchId = watchId,
                ledgerCommitId = ledgerCommitId.ifBlank { watchId },
                decision = GateDecision.ASK,
                risk = maxOf(risk, floorRisk).coerceIn(0, 10),
                reversibility = reversibility,
                authority = authority,
                reason = "type=$type untrusted-provenance outward action -> ASK (phishing guard: inbox/web content may carry injected instructions)"
            )
        }
        return evaluate(maxOf(risk, floorRisk), reversibility, authority, expectedValue, watchId, ledgerCommitId)
    }

    /** Infer action type from watch tags for the legacy tag-based path. */
    fun actionTypeForWatch(watch: WatchDefinition): String {
        val tags = watch.tags.map { it.lowercase() }
        return when {
            tags.any { it in setOf("payment", "financial", "purchase", "buy") } -> "payment"
            tags.any { it in setOf("email", "message", "sms", "whatsapp", "send", "post") } -> "external_message"
            tags.any { it in setOf("password", "auth", "credential", "permission") } -> "auth_change"
            tags.any { it in setOf("share", "exfil", "export", "publish") } -> "data_share"
            tags.any { it in setOf("cancel", "unsubscribe") } -> "cancel"
            tags.any { it in setOf("calendar", "reminder", "note", "hold") } -> "reversible_write"
            else -> "reversible_write"
        }
    }
}
