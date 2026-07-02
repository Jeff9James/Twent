package com.twent.voice.api

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.twent.voice.MyApplication
import com.twent.voice.utilities.NetworkConnectivityManager
import com.twent.voice.utilities.NetworkNotifier

/**
 * A stub memory service. Mem0 API integration has been removed.
 */
class MemoryService {

    suspend fun addMemory(instruction: String, userId: String) {
        Log.d("MemoryService", "Memory storage disabled")
    }

    suspend fun getMemories(userId: String): List<String> {
        return emptyList()
    }

    suspend fun deleteAllMemories(userId: String) {
        Log.d("MemoryService", "Memory deletion disabled")
    }
}
