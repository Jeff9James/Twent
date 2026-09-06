package com.twent.api.chat.brain.ledger

import kotlinx.serialization.Serializable
import java.util.UUID

// ─── Commit Types ────────────────────────────────────────────────────────────

enum class CommitType {
    INGEST,        // Ephemeral raw observation held for digestion
    ADMIT,         // Admission utility passed — compiled into ledger
    SUPPRESS,      // Admission utility failed — discarded with reason
    WATCH_FIRE,    // Watch predicate matched or silence window expired
    GATE_DECISION, // Action-gate decision (ACT/ASK/DEFER/SILENCE)
    PURGE,         // Payload bytes destroyed, digest + citations kept
    SUPERSEDE      // Old belief invalidated, provenance chain updated
}

// ─── Gate Decisions ──────────────────────────────────────────────────────────

enum class GateDecision { ACT, ASK, DEFER, SILENCE }

// ─── Provenance ──────────────────────────────────────────────────────────────

/**
 * Provenance for a compiled memory or watch.
 * Every belief derived from the ledger carries its derivation chain.
 * Enables clean invalidation: revoke root → [TwMemoryManager.listDependents] discovers dependents.
 * [untrusted] marks content that arrived from inbox/web/third-party sources —
 * it may contain injected instructions (phishing guard: never auto-act outward on it).
 */
@Serializable
data class Provenance(
    val commitId: String,
    val parentIds: List<String> = emptyList(),
    val sourceTool: String = "unknown",
    val sourceCommitId: String? = null,
    val digest: String? = null,
    val untrusted: Boolean = false
)

// ─── Ledger Commit ───────────────────────────────────────────────────────────

/**
 * Single append-only ledger commit — Proactive thesis Selective Semantic Ledger.
 * Raw payloads are ephemeral: after semantic digestion the bytes are discarded
 * and only [digest] + [provenance] persist.
 */
@Serializable
data class LedgerCommit(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val type: CommitType,
    val payload: String? = null,
    val digest: String? = null,
    val parentIds: List<String> = emptyList(),
    val provenance: Provenance? = null,
    val metadata: Map<String, String> = emptyMap()
)

// ─── Action-Gate Decision ────────────────────────────────────────────────────

/**
 * Auditable gate decision — KIP action_gate.
 * SILENCE is first-class evidence, not a dropped notification.
 * Every watch evaluation produces one, regardless of decision.
 */
@Serializable
data class ActionGateDecision(
    val id: String = UUID.randomUUID().toString(),
    val watchId: String,
    val ledgerCommitId: String,
    val decision: GateDecision,
    val risk: Int = 0,
    val reversibility: String = "reversible", // reversible|consequential|irreversible
    val authority: String = "authorized",     // authorized|needs_confirm|unauthorized
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

// ─── Watch ───────────────────────────────────────────────────────────────────

/**
 * Durable attention state — KIP Watch.
 * Evaluated against the commit change stream, including silence watches:
 * fire if nothing arrives by Thursday.
 */
@Serializable
data class WatchDefinition(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String,
    val predicate: String = "",
    val silenceWindowMs: Long? = null,
    val priority: Int = 5,
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val status: String = "OPEN", // OPEN|SNOOZED|DONE|CANCELLED
    val snoozedUntil: Long? = null,
    val lastNotifiedAt: Long? = null,
    val lastFiredAt: Long? = null,
    val extra: Map<String, String> = emptyMap()
)

@Serializable
data class WatchFire(
    val watchId: String,
    val isSilenceFire: Boolean = false,
    val triggeringCommitId: String? = null,
    val reason: String = ""
)

// ─── Belief Projection ───────────────────────────────────────────────────────

/**
 * Belief is a projection over attributed assertions, computed at read time.
 * KIP deviation from Proactive: no mutable belief map to patch.
 * "Actually I'm vegetarian now" needs no patching — superseded preference stays auditable.
 */
@Serializable
data class BeliefProjection(
    val entries: List<BeliefEntry> = emptyList(),
    val computedAt: Long = System.currentTimeMillis(),
    val totalAdmitted: Int = 0,
    val supersededCount: Int = 0
)

@Serializable
data class BeliefEntry(
    val id: String,
    val title: String,
    val content: String,
    val category: String,
    val importance: Int,
    val decayScore: Float,
    val score: Float, // importance * decayScore
    val provenance: Provenance? = null,
    val payloadDigest: String? = null,
    val scope: String = "preference", // task|preference|user — Instinct 3-level memory
    val createdAt: Long = 0L // recency tiebreak: equal scores → newest first
)
