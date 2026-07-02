package com.twent.data.local

import android.content.Context
import com.twent.data.db.ObjectBoxManager
import com.twent.data.integration.preferences.IntegrationPreferences
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.preferences.GitHubAuthPreferences
import com.twent.data.preferences.UserPreferencesManager
import com.twent.data.repository.ChatHistoryManager
import com.twent.R
import com.twent.util.AppLogger
import com.twent.util.OperitPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object LocalDataManager {

    private const val TAG = "LocalDataManager"

    suspend fun clearAllLocalData(context: Context, onProgress: ((String) -> Unit)? = null) {
        withContext(Dispatchers.IO) {
            try {
                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_chats))
                    }
                }
                ChatHistoryManager.getInstance(context).clearAllChatMessages()

                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_memory))
                    }
                }
                com.twent.voice.data.MemoryManager.getInstance(context).clearAllMemories()
                ObjectBoxManager.closeAll()
                ObjectBoxManager.delete(context, "default")
                clearAllProfileObjectBoxStores(context)

                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_preferences))
                    }
                }
                UserPreferencesManager.getInstance(context).resetPreferences()

                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_tokens))
                    }
                }
                runCatching { IntegrationPreferences.getInstance(context).clearAll() }
                runCatching { GitHubAuthPreferences.getInstance(context).logout() }
                runCatching { MCPLocalServer.getInstance(context).clearAllConfiguration() }

                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_files))
                    }
                }
                clearOperitRoot(context)

                if (onProgress != null) {
                    withContext(Dispatchers.Main) {
                        onProgress(context.getString(R.string.data_deletion_status_terminal_state))
                    }
                }
                com.twent.core.agents.SubagentRunTracker.reset()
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
