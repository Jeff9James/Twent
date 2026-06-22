package com.ai.assistance.operit.core.approvals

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
 * Persistence for [ApprovalRequest] records. JSON file per request, same convention as
 * [com.ai.assistance.operit.core.bots.BotRepository] and
 * [com.ai.assistance.operit.core.agentrun.AgentRunRepository].
 *
 * Storage:
 * ```
 *   /sdcard/Download/Twent/approvals/{id}.json
 * ```
 */
class ApprovalRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "ApprovalRepository"
        private const val APPROVALS_DIR = "Twent/approvals"
        private const val FILE_EXT = ".json"

        @Volatile
        private var INSTANCE: ApprovalRepository? = null

        fun getInstance(context: Context): ApprovalRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: ApprovalRepository(context.applicationContext).also { INSTANCE = it }
            }
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events.asSharedFlow()

    private fun dir(): File {
        val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), APPROVALS_DIR)
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun file(id: String): File = File(dir(), "$id$FILE_EXT")

    suspend fun create(request: ApprovalRequest): Result<ApprovalRequest> = withContext(Dispatchers.IO) {
        try {
            writeAtomically(file(request.id), json.encodeToString(request))
            _events.tryEmit(Unit)
            AppLogger.d(TAG, "Approval created: ${request.id} run=${request.runId}")
            Result.success(request)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to create approval ${request.id}", e)
            Result.failure(e)
        }
    }

    suspend fun update(request: ApprovalRequest): Result<ApprovalRequest> = withContext(Dispatchers.IO) {
        try {
            writeAtomically(file(request.id), json.encodeToString(request))
            _events.tryEmit(Unit)
            Result.success(request)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update approval ${request.id}", e)
            Result.failure(e)
        }
    }

    suspend fun get(id: String): Result<ApprovalRequest?> = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(id)
            if (f.exists()) json.decodeFromString<ApprovalRequest>(f.readText()) else null
        }
    }

    suspend fun listPending(): Result<List<ApprovalRequest>> = withContext(Dispatchers.IO) {
        runCatching {
            dir().listFiles { f -> f.isFile && f.name.endsWith(FILE_EXT) }
                ?.mapNotNull { f ->
                    try {
                        json.decodeFromString<ApprovalRequest>(f.readText())
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Skipping unreadable approval file ${f.name}: ${e.message}")
                        null
                    }
                }
                ?.filter { it.status == ApprovalStatus.PENDING }
                ?.sortedBy { it.createdAt }
                ?: emptyList()
        }
    }

    suspend fun listByRunId(runId: String): Result<List<ApprovalRequest>> = withContext(Dispatchers.IO) {
        runCatching {
            dir().listFiles { f -> f.isFile && f.name.endsWith(FILE_EXT) }
                ?.mapNotNull { f ->
                    try {
                        json.decodeFromString<ApprovalRequest>(f.readText())
                    } catch (e: Exception) {
                        null
                    }
                }
                ?.filter { it.runId == runId }
                ?: emptyList()
        }
    }

    private fun writeAtomically(target: File, contents: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(contents)
        if (!tmp.renameTo(target)) {
            target.writeText(contents)
            tmp.delete()
        }
    }

    private class NoSuchFileException(file: File, reason: String) :
        IOException("$reason: ${file.absolutePath}")
}
