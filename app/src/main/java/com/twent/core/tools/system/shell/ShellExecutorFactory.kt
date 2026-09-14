package com.twent.core.tools.system.shell

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.preferences.androidPermissionPreferences

class ShellExecutorFactory {
    companion object {
        private const val TAG = "ShellExecutorFactory"

        // Executors keyed by level so a mode change never serves a stale backend.
        private val executors = mutableMapOf<AndroidPermissionLevel, ShellExecutor>()

        /**
         * @param context Androidcontext
         */
        fun getExecutor(context: Context, permissionLevel: AndroidPermissionLevel): ShellExecutor {
            executors[permissionLevel]?.let {
                return it
            }

            val newExecutor =
                    when (permissionLevel) {
                        AndroidPermissionLevel.SHIZUKU -> ShizukuShellExecutor(context.applicationContext)
                        AndroidPermissionLevel.ACCESSIBILITY -> AccessibilityShellExecutor(context.applicationContext)
                    }
            newExecutor.initialize()
            executors[permissionLevel] = newExecutor

            return newExecutor
        }

        /**
         * Highest-privilege executor whose permission is actually granted.
         * SHIZUKU is preferred when live; otherwise falls back to ACCESSIBILITY.
         * @param context Androidcontext
         */
        fun getHighestAvailableExecutor(
                context: Context
        ): Pair<ShellExecutor, ShellExecutor.PermissionStatus> {
            val levels =
                    listOf(
                            AndroidPermissionLevel.SHIZUKU,
                            AndroidPermissionLevel.ACCESSIBILITY
                    )

            for (level in levels) {
                val executor = getExecutor(context, level)
                val permStatus = executor.hasPermission()

                if (executor.isAvailable() && permStatus.granted) {
                    AppLogger.d(TAG, "Found highest available executor: ${executor.getPermissionLevel()}")
                    return Pair(executor, permStatus)
                }
            }

            AppLogger.d(TAG, "No available executor found, falling back to ACCESSIBILITY")
            val fallback = getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
            return Pair(fallback, fallback.hasPermission())
        }

        /**
         * @param context Androidcontext
         */
        fun getUserPreferredExecutor(context: Context): ShellExecutor {
            try {
                val preferredLevel = androidPermissionPreferences.getPreferredPermissionLevel()
                val actualLevel = preferredLevel ?: AndroidPermissionLevel.ACCESSIBILITY
                return getExecutor(context, actualLevel)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error getting preferred permission level, falling back to ACCESSIBILITY", e)
                return getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
            }
        }

        /**
         * @param context Androidcontext
         */
        fun getHighestAvailableExecutorLegacy(context: Context): ShellExecutor {
            val (executor, _) = getHighestAvailableExecutor(context)
            return executor
        }

        /**
         * Clears cached executors so a mode change takes effect.
         * @param permissionLevel level to evict, or null for all.
         */
        fun clearCache(permissionLevel: AndroidPermissionLevel? = null) {
            if (permissionLevel != null) {
                executors.remove(permissionLevel)
                AppLogger.d(TAG, "Cleared executor cache for level: $permissionLevel")
            } else {
                executors.clear()
                AppLogger.d(TAG, "Cleared all cached executors")
            }
            // ShellUiDriver keeps a process-wide elevated executor handle for
            // fast dispatch; a mode change must drop it too or the next action
            // would still run through the old (e.g. Shizuku) route.
            com.twent.features.agent.ShellUiDriver.invalidateExecutorCache()
        }

        /**
         * @param context Androidcontext
         */
        fun getAvailableExecutors(
                context: Context
        ): Map<AndroidPermissionLevel, Pair<ShellExecutor, ShellExecutor.PermissionStatus>> {
            val result = mutableMapOf<AndroidPermissionLevel, Pair<ShellExecutor, ShellExecutor.PermissionStatus>>()
            for (level in AndroidPermissionLevel.entries) {
                val exec = getExecutor(context, level)
                result[level] = Pair(exec, exec.hasPermission())
            }
            return result
        }
    }
}
