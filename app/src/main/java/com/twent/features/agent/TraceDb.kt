package com.twent.features.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Trace store (Artemis DataEngine, on-device edition). Every agent run lands
 * here: run row + one row per executed action with the validator verdict.
 * Powers replay, dogfood analysis, and any future AndroidWorld-style eval —
 * the flat AgentLog files remain the human-readable mirror.
 *
 * Deliberately NOT part of the app's Room database: separate file, no
 * migrations, writes never block the agent loop (they go to a single
 * background thread; failures are swallowed after one log line).
 */
object TraceDb {

    private const val DB_NAME = "agent_traces.db"
    private const val DB_VERSION = 1

    @Volatile
    private var helper: Helper? = null

    private val io = Executors.newSingleThreadExecutor()

    private fun helper(ctx: Context): Helper {
        helper?.let { return it }
        synchronized(this) {
            helper?.let { return it }
            val h = Helper(ctx.applicationContext)
            helper = h
            return h
        }
    }

    /** Opens a run row. Suspends on IO; returns -1 when tracing is down. */
    suspend fun startRun(ctx: Context, task: String, profile: String): Long =
        withContext(Dispatchers.IO) {
            runCatching {
                val db = helper(ctx).writableDatabase
                val values = android.content.ContentValues().apply {
                    put("task", task.take(500))
                    put("profile", profile)
                    put("started_at", System.currentTimeMillis())
                }
                db.insert("runs", null, values)
            }.getOrDefault(-1L)
        }

    /** Fire-and-forget step row. Never blocks the caller. */
    fun logStep(
        ctx: Context,
        runId: Long,
        step: Int,
        action: String,
        params: String,
        changed: Boolean,
        profile: String,
    ) {
        if (runId < 0) return
        io.execute {
            runCatching {
                val db = helper(ctx).writableDatabase
                val values = android.content.ContentValues().apply {
                    put("run_id", runId)
                    put("step", step)
                    put("action", action.take(64))
                    put("params", params.take(300))
                    put("changed", if (changed) 1 else 0)
                    put("profile", profile)
                    put("ts", System.currentTimeMillis())
                }
                db.insert("steps", null, values)
            }.onFailure {
                AgentLog.log("TRACE", "step write failed: ${it.message}")
            }
        }
    }

    /** Fire-and-forget terminal update. Never blocks the caller. */
    fun finishRun(ctx: Context, runId: Long, result: String) {
        if (runId < 0) return
        io.execute {
            runCatching {
                val db = helper(ctx).writableDatabase
                val values = android.content.ContentValues().apply {
                    put("result", result.take(300))
                    put("ended_at", System.currentTimeMillis())
                }
                db.update("runs", values, "_id=?", arrayOf(runId.toString()))
            }.onFailure {
                AgentLog.log("TRACE", "finish write failed: ${it.message}")
            }
        }
    }

    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE runs(_id INTEGER PRIMARY KEY AUTOINCREMENT, task TEXT, " +
                    "profile TEXT, started_at INTEGER, ended_at INTEGER, result TEXT)",
            )
            db.execSQL(
                "CREATE TABLE steps(_id INTEGER PRIMARY KEY AUTOINCREMENT, run_id INTEGER, " +
                    "step INTEGER, action TEXT, params TEXT, changed INTEGER, profile TEXT, ts INTEGER)",
            )
            db.execSQL("CREATE INDEX idx_steps_run ON steps(run_id)")
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }
}
