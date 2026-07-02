package com.twent.data.local

import android.content.Context
import com.twent.data.db.ObjectBoxManager
import com.twent.data.integration.preferences.IntegrationPreferences
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.mcp.MCPLocalServer.MCPConfig
import com.twent.data.preferences.GitHubAuthPreferences
import com.twent.data.preferences.UserPreferencesManager
import com.twent.data.repository.ChatHistoryManager
import com.twent.data.repository.MemoryManager
import com.twent.R
import com.twent.util.AppLogger
import com.twent.util.OperitPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

object LocalDataManager {

    private const val TAG = "LocalDataManager"

    suspend fun clearAllLocalData(context: Context, onProgress: ((String) -> Unit)? = null) {
        withContext(Dispatchers.IO) {
            try {
                onProgress?.invoke(context.getString(R.string.data_deletion_status_chats))
                ChatHistoryManager.getInstance(context).clearAllChatMessages()

                onProgress?.invoke(context.getString(R.string.data_deletion_status_memory))
                MemoryManager.getInstance(context).clearAllMemories()
                ObjectBoxManager.closeAll()
                ObjectBoxManager.delete(context, "default")
                clearAllProfileObjectBoxStores(context)

                onProgress?.invoke(context.getString(R.string.data_deletion_status_preferences))
                UserPreferencesManager.getInstance(context).resetPreferences()

                onProgress?.invoke(context.getString(R.string.data_deletion_status_tokens))
                runCatching { IntegrationPreferences.getInstance(context).clearAll() }
                runCatching { GitHubAuthPreferences.getInstance(context).logout() }
                runCatching { MCPLocalServer.getInstance(context).clearAllConfiguration() }

                onProgress?.invoke(context.getString(R.string.data_deletion_status_files))
                clearOperitRoot(context)

                onProgress?.invoke(context.getString(R.string.data_deletion_status_terminal_state))
                SubagentRunTracker.reset()
            } catch (e: Exception) {
                AppLogger.e(TAG, "clearAllLocalData failed", e)
                throw e
            }
        }
    }

    private fun clearAllProfileObjectBoxStores(context: Context) {
        val storesDir = File(context.filesDir, "objectbox")
        if (!storesDir.exists() || !storesDir.isDirectory) return
        storesDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name.startsWith("objectbox")) {
                val profileId = dir.name.removePrefix("objectbox").removePrefix("_").ifBlank { "default" }
                runCatching { ObjectBoxManager.delete(context, profileId) }
            }
        }
    }

    private fun clearOperitRoot(context: Context) {
        val root = OperitPaths.operitRootDir()
        if (!root.exists() || !root.isDirectory) return

        val managed = listOf(
            OperitPaths.mcpPluginsDir(),
            File(root, "skills"),
            OperitPaths.workspaceDir(),
            OperitPaths.bridgeDir(),
            OperitPaths.exportsDir(),
            OperitPaths.testDir(),
            OperitPaths.cleanOnExitDir(),
            File(root, "image_pool"),
            File(root, "media_pool"),
            File(root, "skill_repo_zip_pool"),
            File(root, "bots"),
            File(root, "agent_runs"),
            File(root, "subagents")
        )

        for (dir in managed) {
            try {
                if (dir.exists() && dir.isDirectory) {
                    dir.deleteRecursively()
                }
            } catch (_: Exception) {
                // best-effort per managed subtree
            }
        }

        runCatching { File(context.cacheDir.parentFile, "cache").deleteRecursively() }
        runCatching { context.cacheDir.deleteRecursively() }
        runCatching { context.filesDir.deleteRecursively() }
    }
}

private fun SubagentRunTracker.reset() {
    try {
        val field = SubagentRunTracker::class.java.getDeclaredField("_activeRuns")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val stateFlow = field.get(this) as MutableStateFlow<Map<String, com.twent.core.agents.SubagentRunTracker.RunningSubagent>>
        stateFlow.value = emptyMap()
    } catch (_: Throwable) {
        // transient tracker; best effort
    }
}

private fun MCPLocalServer.clearAllConfiguration() {
    try {
        _mcpConfig.value = MCPConfig()
        _serverStatus.value = emptyMap()
        runCatching { mcpConfigFile.writeText("{}") }
        runCatching { serverStatusFile.writeText("{}") }
        runCatching { configBaseDir.deleteRecursively() }
    } catch (_: Throwable) {
        // continue to plugin dir wipe in `clearOperitRoot`
    }
}
