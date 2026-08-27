package com.twent.api.chat.brain

import android.content.Context
import com.twent.util.AppLogger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Persistence + CRUD for proactive follow-ups.
 *
 * File: {app brain dir}/follow_up_data.json
 */
class TwFollowUpManager(private val context: Context) {

    companion object {
        private const val TAG = "TwFollowUpManager"
        private const val FILE_NAME = "follow_up_data.json"

        @Volatile private var INSTANCE: TwFollowUpManager? = null

        fun getInstance(context: Context): TwFollowUpManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwFollowUpManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        internal val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val file: File by lazy {
        val dir = TwMemoryManager.getInstance(context).brainDir
        File(dir, FILE_NAME)
    }

    @Volatile private var cachedOpen: List<TwFollowUp> = emptyList()
    private val mutex = Mutex()

    suspend fun add(
        title: String,
        description: String,
        priority: Int = 5,
        dueAt: Long? = null,
        source: String = "chat",
        entities: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        extra: Map<String, String> = emptyMap()
    ): TwFollowUp = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val fu = TwFollowUp(
            title = title,
            description = description,
            priority = priority.coerceIn(1, 10),
            dueAt = dueAt,
            source = source,
            entities = entities,
            tags = tags,
            extra = extra
        )
        val list = loadAllLocked().toMutableList()
        list.add(fu)
        saveLocked(list)
        refreshCacheLocked(list)
        AppLogger.d(TAG, "Added follow-up: ${fu.title}")
        fu
    }

    suspend fun updateStatus(id: String, status: FollowUpStatus): TwFollowUp? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val list = loadAllLocked().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return@withContext null
        val old = list[idx]
        val updated = old.copy(
            status = status,
            updatedAt = System.currentTimeMillis(),
            snoozedUntil = if (status == FollowUpStatus.SNOOZED) old.snoozedUntil ?: System.currentTimeMillis() else null
        )
        list[idx] = updated
        saveLocked(list)
        refreshCacheLocked(list)
        AppLogger.d(TAG, "Updated follow-up $id -> $status")
        updated
    }

    suspend fun snooze(id: String, until: Long): TwFollowUp? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val list = loadAllLocked().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return@withContext null
        val updated = list[idx].copy(
            status = FollowUpStatus.SNOOZED,
            snoozedUntil = until,
            updatedAt = System.currentTimeMillis()
        )
        list[idx] = updated
        saveLocked(list)
        refreshCacheLocked(list)
        AppLogger.d(TAG, "Snoozed follow-up $id until $until")
        updated
    }

    suspend fun markNotified(id: String): TwFollowUp? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val list = loadAllLocked().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return@withContext null
        val updated = list[idx].copy(
            lastNotifiedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        list[idx] = updated
        saveLocked(list)
        refreshCacheLocked(list)
        updated
    }

    suspend fun delete(id: String): Boolean = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val list = loadAllLocked().toMutableList()
        val removed = list.removeAll { it.id == id }
        if (removed) {
            saveLocked(list)
            refreshCacheLocked(list)
        }
        AppLogger.d(TAG, "Deleted follow-up $id: $removed")
        removed
    }

    suspend fun getById(id: String): TwFollowUp? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        loadAllLocked().find { it.id == id }
    }

    fun getOpenSnapshot(): List<TwFollowUp> = cachedOpen

    suspend fun getDueNow(topK: Int = 10): List<TwFollowUp> = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val now = System.currentTimeMillis()
        loadAllLocked()
            .filter { fu ->
                val statusOk = fu.status == FollowUpStatus.OPEN
                val notSnoozed = (fu.snoozedUntil ?: 0L) <= now
                val notNotifiedRecently = (fu.lastNotifiedAt ?: 0L) == 0L ||
                        (now - (fu.lastNotifiedAt ?: 0L)) > 60 * 60 * 1000L
                val due = fu.dueAt == null || fu.dueAt <= now
                statusOk && notSnoozed && notNotifiedRecently && due
            }
            .sortedWith(compareByDescending<TwFollowUp> { it.priority }.thenBy { it.dueAt ?: Long.MAX_VALUE })
            .take(topK)
    }

    private fun loadAllLocked(): List<TwFollowUp> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) emptyList() else json.decodeFromString(fuListSerializer, text)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load follow-ups", e)
            emptyList()
        }
    }

    private fun saveLocked(list: List<TwFollowUp>) {
        file.writeText(json.encodeToString(fuListSerializer, list))
    }

    private fun refreshCacheLocked(list: List<TwFollowUp>) {
        val now = System.currentTimeMillis()
        cachedOpen = list.filter { it.status == FollowUpStatus.OPEN }
    }

    @Serializable
    private data class FuList(val items: List<TwFollowUp>)

    private val fuListSerializer = FuList.serializer()
}
