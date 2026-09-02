package com.twent.api.chat.brain

import android.content.Context
import com.twent.api.chat.brain.ledger.TwLedgerStore
import com.twent.util.AppLogger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * TwIngestionService — Proactive layer 1: Ephemeral ingestion (Task 6).
 * Wires conversation turns, tool receipts, and throttled screen observations
 * into the ledger as INGEST commits. Raw bytes are held only for digestion
 * then discarded — durable facts become ledger admits.
 */
class TwIngestionService private constructor(private val appContext: Context) {

    private val ledger: TwLedgerStore = TwLedgerStore.getInstance(appContext)
    private val mutex = Mutex()
    private var lastScreenIngestMs: Long = 0L

    companion object {
        private const val TAG = "TwIngestion"
        private const val SCREEN_THROTTLE_MS = 60_000L
        private const val MAX_INGEST_CHARS = 500

        @Volatile private var INSTANCE: TwIngestionService? = null
        fun getInstance(context: Context): TwIngestionService =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwIngestionService(context.applicationContext).also { INSTANCE = it }
            }
    }

    suspend fun onConversationTurn(role: String, content: String) {
        if (content.isBlank()) return
        try {
            ledger.appendIngest(content.take(MAX_INGEST_CHARS * 4), "chat:$role")
            AppLogger.d(TAG, "ingested chat:$role ${content.length} chars")
        } catch (e: Exception) {
            AppLogger.w(TAG, "ingest chat failed: ${e.message}")
        }
    }

    suspend fun onToolReceipt(toolName: String, result: String) {
        if (result.isBlank()) return
        try {
            ledger.appendIngest(result.take(MAX_INGEST_CHARS), "tool:$toolName")
            AppLogger.d(TAG, "ingested tool:$toolName")
        } catch (e: Exception) {
            AppLogger.w(TAG, "ingest tool failed: ${e.message}")
        }
    }

    suspend fun onScreenObservation(text: String) {
        val now = System.currentTimeMillis()
        if (now - lastScreenIngestMs < SCREEN_THROTTLE_MS) return
        if (text.isBlank()) return
        lastScreenIngestMs = now
        try {
            ledger.appendIngest(text.take(MAX_INGEST_CHARS), "screen")
            AppLogger.d(TAG, "ingested screen ${text.length} chars")
        } catch (e: Exception) {
            AppLogger.w(TAG, "ingest screen failed: ${e.message}")
        }
    }

    fun startObservation() {
        AppLogger.i(TAG, "ingestion observation ready (ledger-backed, throttled screen 1/min)")
    }
}
