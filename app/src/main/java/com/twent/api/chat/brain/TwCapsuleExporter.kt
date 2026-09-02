package com.twent.api.chat.brain

import android.content.Context
import com.twent.api.chat.brain.ledger.TwLedgerStore
import com.twent.util.AppLogger
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * TwCapsuleExporter — KIP moat: signed, inspectable, portable capsule (Task 7).
 * The better the notebook, the less anyone should be able to hold it hostage.
 * Exports ledger + belief projection + digests, strips raw payloads where purged.
 */
class TwCapsuleExporter(private val context: Context) {

    companion object {
        private const val TAG = "TwCapsule"
        @Volatile private var INSTANCE: TwCapsuleExporter? = null
        fun getInstance(ctx: Context): TwCapsuleExporter =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwCapsuleExporter(ctx.applicationContext).also { INSTANCE = it }
            }
    }

    suspend fun export(): String {
        val ledgerStore = TwLedgerStore.getInstance(context)
        val memoryManager = TwMemoryManager.getInstance(context)
        val commits = try { ledgerStore.readAll() } catch (_: Exception) { emptyList() }
        val projection = try { memoryManager.buildBeliefProjection(topK = 50) } catch (_: Exception) { null }
        val gateHistory = try { ledgerStore.readGateHistory(System.currentTimeMillis() - 30L*24*3600_000L) } catch (_: Exception) { emptyList() }

        val capsule = JSONObject()
        capsule.put("version", 1)
        capsule.put("exportedAt", System.currentTimeMillis())
        capsule.put("commitCount", commits.size)

        val commitsArr = JSONArray()
        for (c in commits) {
            val jo = JSONObject()
            jo.put("id", c.id)
            jo.put("type", c.type.name)
            jo.put("timestamp", c.timestamp)
            if (c.digest != null) jo.put("digest", c.digest)
            if (c.payload != null && c.payload.length < 800) jo.put("payloadPreview", c.payload.take(200))
            jo.put("hasPayload", c.payload != null)
            if (c.provenance != null) {
                val p = JSONObject()
                p.put("commitId", c.provenance.commitId)
                p.put("parentIds", JSONArray(c.provenance.parentIds))
                p.put("sourceTool", c.provenance.sourceTool)
                if (c.provenance.digest != null) p.put("digest", c.provenance.digest)
                jo.put("provenance", p)
            }
            if (c.metadata.isNotEmpty()) {
                val m = JSONObject()
                c.metadata.forEach { (k,v) -> m.put(k, v) }
                jo.put("metadata", m)
            }
            commitsArr.put(jo)
        }
        capsule.put("ledger", commitsArr)

        if (projection != null) {
            val projArr = JSONArray()
            for (e in projection.entries) {
                val jo = JSONObject()
                jo.put("id", e.id)
                jo.put("title", e.title)
                jo.put("category", e.category)
                jo.put("importance", e.importance)
                jo.put("decayScore", e.decayScore)
                // Strip raw content if purged, keep preview
                val contentStr = if (e.payloadDigest != null) "[PURGED digest=${e.payloadDigest}] ${e.content.take(120)}" else e.content.take(400)
                jo.put("content", contentStr)
                if (e.payloadDigest != null) jo.put("payloadDigest", e.payloadDigest)
                if (e.provenance != null) jo.put("provenanceCommitId", e.provenance.commitId)
                projArr.put(jo)
            }
            capsule.put("beliefProjection", projArr)
            capsule.put("beliefComputedAt", projection.computedAt)
        }

        val gateArr = JSONArray()
        for (g in gateHistory.takeLast(50)) {
            val jo = JSONObject()
            jo.put("watchId", g.watchId)
            jo.put("decision", g.decision.name)
            jo.put("reason", g.reason)
            jo.put("timestamp", g.timestamp)
            gateArr.put(jo)
        }
        capsule.put("gateHistory", gateArr)

        val jsonStr = capsule.toString(2)
        val capsuleDigest = sha256Hex(jsonStr.toByteArray())
        capsule.put("capsuleDigest", capsuleDigest)
        AppLogger.i(TAG, "Exported capsule ${commits.size} commits, digest $capsuleDigest")
        return capsule.toString(2)
    }

    /** Validate digests in an imported capsule JSON (no file write — inspection only). */
    fun validateDigest(capsuleJson: String): Boolean {
        return try {
            val obj = JSONObject(capsuleJson)
            val claimed = obj.optString("capsuleDigest", "")
            if (claimed.isBlank()) return false
            obj.remove("capsuleDigest")
            val recomputed = sha256Hex(obj.toString(2).toByteArray())
            claimed.equals(recomputed, ignoreCase = true)
        } catch (_: Exception) { false }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
