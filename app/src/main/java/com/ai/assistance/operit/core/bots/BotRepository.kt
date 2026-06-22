package com.ai.assistance.operit.core.bots

import android.content.Context
import android.os.Environment
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * CRUD persistence for [Bot] configs.
 *
 * Storage layout mirrors the deleted WorkflowRepository for predictability and parity with
 * the user's existing mental model (the user is migrating from the workflows page, not from
 * scratch):
 *
 * ```
 *   /sdcard/Download/Twent/bots/
 *     ├─ <uuid-1>.json   # one file per bot
 *     ├─ <uuid-2>.json
 *     └─ ...
 * ```
 *
 * Why JSON files (not Room / ObjectBox) at this stage:
 * 1. Bots are user-authored, low-volume config objects (dozens, not thousands). JSON keeps
 *    the storage human-inspectable and lets users back up / share bot configs by copying a
 *    single folder.
 * 2. No schema migrations to manage while we're iterating on the data model during Step 2/3.
 *    If a bot file fails to deserialize (e.g. an old `triggerSpec` variant was renamed), the
 *    file is skipped rather than blocking the entire bot list — see [getAllBots].
 * 3. Atomic write via temp-file + rename so a crash mid-write doesn't corrupt the file.
 *
 * What this is NOT: a place to store [com.ai.assistance.operit.core.agentrun.AgentRun]
 * records. Run history is a separate concern (see future RunRepository). Bots are persistent
 * configuration; runs are ephemeral execution artifacts.
 *
 * Thread-safety: singleton via double-checked locking. All public mutation methods are
 * `suspend` and switch to [Dispatchers.IO]. Reads are also `suspend` for consistency with
 * the previous WorkflowRepository pattern, even though the in-memory read path is fast.
 */
class BotRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "BotRepository"
        private const val BOTS_DIR = "Twent/bots"
        private const val BOT_FILE_EXT = ".json"

        @Volatile
        private var INSTANCE: BotRepository? = null

        fun getInstance(context: Context): BotRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: BotRepository(context.applicationContext).also { INSTANCE = it }
            }
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Emits whenever the bot list changes (create / update / delete). UI surfaces (the
     * calendar page, the bot creation form) collect this and reload. Mirrors the deleted
     * `WorkflowRepository.workflowUpdateEvents`.
     */
    private val _botUpdateEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val botUpdateEvents: SharedFlow<Unit> = _botUpdateEvents.asSharedFlow()

    private fun botsDirectory(): File {
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val botsDir = File(downloadDir, BOTS_DIR)
        if (!botsDir.exists()) botsDir.mkdirs()
        return botsDir
    }

    private fun botFile(botId: String): File =
        File(botsDirectory(), "$botId$BOT_FILE_EXT")

    /**
     * Validates that [Bot.triggerSpec] matches [Bot.triggerType]. Mismatches are rejected at
     * the data boundary so we never persist an inconsistent bot that the trigger dispatchers
     * can't interpret.
     */
    private fun validateTriggerConsistency(bot: Bot): Result<Unit> {
        val ok = when (bot.triggerType) {
            TriggerType.MANUAL -> bot.triggerSpec is TriggerSpec.None
            TriggerType.SCHEDULED -> bot.triggerSpec is TriggerSpec.Schedule
            TriggerType.WEBHOOK -> bot.triggerSpec is TriggerSpec.Webhook
            TriggerType.MCP_EVENT -> bot.triggerSpec is TriggerSpec.McpEvent
            TriggerType.COMPOSIO_EVENT -> bot.triggerSpec is TriggerSpec.ComposioEvent
        }
        return if (ok) Result.success(Unit)
        else Result.failure(IllegalStateException(
            "Bot ${bot.id} triggerType=${bot.triggerType} does not match triggerSpec=${bot.triggerSpec::class.simpleName}"
        ))
    }

    suspend fun getAllBots(): Result<List<Bot>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = botsDirectory()
            dir.listFiles { f -> f.isFile && f.name.endsWith(BOT_FILE_EXT) }
                ?.mapNotNull { file ->
                    try {
                        json.decodeFromString<Bot>(file.readText())
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Skipping unreadable bot file ${file.name}: ${e.message}")
                        null
                    }
                }
                ?.sortedBy { it.createdAt }
                ?: emptyList()
        }
    }

    suspend fun getBotById(id: String): Result<Bot?> = withContext(Dispatchers.IO) {
        runCatching {
            val file = botFile(id)
            if (!file.exists()) return@withContext Result.success(null)
            val bot = json.decodeFromString<Bot>(file.readText())
            Result.success(bot)
        }.recoverCatching { e ->
            AppLogger.w(TAG, "Failed to read bot $id: ${e.message}")
            Result.success(null)
        }
    }

    /**
     * Persist a new bot. Rejects if [validateTriggerConsistency] fails or if a bot with the
     * same id already exists (callers should generate a fresh UUID for new bots).
     */
    suspend fun createBot(bot: Bot): Result<Bot> = withContext(Dispatchers.IO) {
        try {
            validateTriggerConsistency(bot).getOrThrow()
            val file = botFile(bot.id)
            if (file.exists()) {
                return@withContext Result.failure(IllegalStateException("Bot ${bot.id} already exists"))
            }
            writeAtomically(file, json.encodeToString(bot))
            _botUpdateEvents.tryEmit(Unit)
            AppLogger.d(TAG, "Bot created: ${bot.id} (${bot.name})")
            Result.success(bot)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to create bot ${bot.id}", e)
            Result.failure(e)
        }
    }

    suspend fun updateBot(bot: Bot): Result<Bot> = withContext(Dispatchers.IO) {
        try {
            validateTriggerConsistency(bot).getOrThrow()
            val updated = bot.copy(updatedAt = System.currentTimeMillis())
            val file = botFile(bot.id)
            if (!file.exists()) {
                return@withContext Result.failure(NoSuchFileException(file, reason = "bot does not exist"))
            }
            writeAtomically(file, json.encodeToString(updated))
            _botUpdateEvents.tryEmit(Unit)
            AppLogger.d(TAG, "Bot updated: ${updated.id}")
            Result.success(updated)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update bot ${bot.id}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteBot(id: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val file = botFile(id)
            val deleted = file.exists() && file.delete()
            if (deleted) {
                _botUpdateEvents.tryEmit(Unit)
                AppLogger.d(TAG, "Bot deleted: $id")
            }
            Result.success(deleted)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to delete bot $id", e)
            Result.failure(e)
        }
    }

    /**
     * Atomic write: serialize to a sibling `.tmp` file, then rename over the destination.
     * Prevents partially-written JSON if the process is killed mid-write.
     */
    private fun writeAtomically(target: File, contents: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(contents)
        if (!tmp.renameTo(target)) {
            // renameTo can fail across some filesystems; fall back to copy+delete.
            target.writeText(contents)
            tmp.delete()
        }
    }

    /** Internal helper for tests + bootstrap code that needs to ensure the directory exists. */
    fun ensureBotsDirectoryExists(): File = botsDirectory()

    /** Marker for [NoSuchFileException] constructor compatibility — Android API 26+. */
    private class NoSuchFileException(file: File, reason: String) :
        IOException("$reason: ${file.absolutePath}")
}
