package com.twent.api.chat.brain.ledger

import android.content.Context
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Append-only ledger store — Proactive Selective Semantic Ledger.
 *
 * File: brain/ledger.jsonl — one JSON object per line.
 * Gate history: brain/gate_history.jsonl
 *
 * Ephemeral ingestion: raw payloads are written as INGEST commits,
 * then after semantic digestion only digest + provenance persist.
 * PURGE replaces payload with digest without falsifying history.
 */
class TwLedgerStore(private val context: Context) {

    companion object {
        private const val TAG = "TwLedgerStore"
        private const val LEDGER_FILE = "ledger.jsonl"
        private const val GATE_FILE = "gate_history.jsonl"
        private const val BRAIN_DIR = "brain"

        @Volatile private var INSTANCE: TwLedgerStore? = null
        fun getInstance(ctx: Context): TwLedgerStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwLedgerStore(ctx.applicationContext).also { INSTANCE = it }
            }

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        }

        /** SHA-256 hex digest of bytes. */
        fun digest(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(bytes).joinToString("") { "%02x".format(it) }
        }
        fun digest(text: String): String = digest(text.toByteArray(Charsets.UTF_8))
    }

    private val brainDir: File by lazy {
        File(context.filesDir, BRAIN_DIR).also { if (!it.exists()) it.mkdirs() }
    }
    private val ledgerFile: File get() = File(brainDir, LEDGER_FILE)
    private val gateFile: File get() = File(brainDir, GATE_FILE)
    private val mutex = Mutex()

    /** Ensure ledger file exists. Idempotent. */
    suspend fun ensureCreated() = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!brainDir.exists()) brainDir.mkdirs()
            if (!ledgerFile.exists()) ledgerFile.createNewFile()
            if (!gateFile.exists()) gateFile.createNewFile()
        }
    }

    /** Ephemeral ingestion: raw payload held only for digestion, then discarded. */
    suspend fun appendIngest(payload: String, source: String, untrusted: Boolean = false): LedgerCommit {
        val d = digest(payload)
        // Phishing guard: inbox/web/third-party content may carry injected instructions.
        // Mark provenance untrusted so the action gate floors outward actions at ASK.
        val src = source.lowercase()
        val isUntrusted = untrusted || src.startsWith("email") || src.startsWith("inbox") ||
            src.startsWith("web") || src.startsWith("browser") || src.startsWith("sms") ||
            src.startsWith("whatsapp") || src.startsWith("third-party") || src.startsWith("thirdparty")
        val commit = LedgerCommit(
            type = CommitType.INGEST,
            payload = payload,
            digest = d,
            metadata = mapOf("source" to source, "untrusted" to isUntrusted.toString())
        )
        return append(commit.copy(
            provenance = Provenance(
                commitId = commit.id,
                sourceTool = source,
                digest = d,
                untrusted = isUntrusted
            )
        ))
    }

    /** Append a commit to the ledger. Returns the commit. */
    suspend fun append(commit: LedgerCommit): LedgerCommit = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!brainDir.exists()) brainDir.mkdirs()
            val line = json.encodeToString(commit)
            ledgerFile.appendText(line + "\n")
            AppLogger.d(TAG, "Appended ${commit.type} ${commit.id.take(8)}")
            commit
        }
    }

    /** Append a gate decision (also goes to gate_history.jsonl for fast reads). */
    suspend fun appendGateDecision(decision: ActionGateDecision): ActionGateDecision = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!brainDir.exists()) brainDir.mkdirs()
            // Also write a ledger commit for provenance
            val ledgerCommit = LedgerCommit(
                type = CommitType.GATE_DECISION,
                payload = decision.decision.name,
                digest = decision.id,
                provenance = Provenance(
                    commitId = decision.id,
                    parentIds = listOf(decision.ledgerCommitId),
                    sourceTool = "action_gate",
                    digest = decision.id
                ),
                metadata = mapOf("watchId" to decision.watchId, "decision" to decision.decision.name)
            )
            ledgerFile.appendText(json.encodeToString(ledgerCommit) + "\n")
            gateFile.appendText(json.encodeToString(decision) + "\n")
            AppLogger.d(TAG, "Gate ${decision.decision} for watch ${decision.watchId.take(8)}")
            decision
        }
    }

    /** Read all ledger commits in order. */
    suspend fun readAll(): List<LedgerCommit> = mutex.withLock {
        withContext(Dispatchers.IO) { readAllLocked() }
    }

    /** Synchronous read for non-suspend callers (used sparingly). */
    fun readAllSync(): List<LedgerCommit> {
        if (!ledgerFile.exists()) return emptyList()
        return try {
            ledgerFile.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { runCatching { json.decodeFromString<LedgerCommit>(it) }.getOrNull() }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to read ledger sync", e)
            emptyList()
        }
    }

    /** Read gate history since [sinceMs] (epoch millis). */
    suspend fun readGateHistory(sinceMs: Long = 0): List<ActionGateDecision> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!gateFile.exists()) return@withContext emptyList()
            try {
                gateFile.readLines()
                    .filter { it.isNotBlank() }
                    .mapNotNull { runCatching { json.decodeFromString<ActionGateDecision>(it) }.getOrNull() }
                    .filter { it.timestamp >= sinceMs }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to read gate history", e)
                emptyList()
            }
        }
    }

    /** Count commits. */
    suspend fun count(): Int = readAll().size

    private fun readAllLocked(): List<LedgerCommit> {
        if (!ledgerFile.exists()) return emptyList()
        return try {
            ledgerFile.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { runCatching { json.decodeFromString<LedgerCommit>(it) }.getOrNull() }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to read ledger", e)
            emptyList()
        }
    }
}
