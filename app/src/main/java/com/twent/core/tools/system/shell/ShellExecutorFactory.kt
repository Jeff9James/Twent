package com.twent.core.tools.system.shell

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.preferences.androidPermissionPreferences

class ShellExecutorFactory {
    companion object {
        private const val TAG = "ShellExecutorFactory"

        private var executor: ShellExecutor? = null

        /**
         * @param context Androidcontext
         */
        fun getExecutor(context: Context, permissionLevel: AndroidPermissionLevel): ShellExecutor {
            executor?.let {
                return it
            }

            val newExecutor = AccessibilityShellExecutor(context)
            newExecutor.initialize()
            executor = newExecutor

            return newExecutor
        }

        /**
         * @param context Androidcontext
         */
        fun getHighestAvailableExecutor(
                context: Context
        ): Pair<ShellExecutor, ShellExecutor.PermissionStatus> {
            val exec = getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
            val permStatus = exec.hasPermission()
            return Pair(exec, permStatus)
        }

        /**
         * @param context Androidcontext
         */
        fun getUserPreferredExecutor(context: Context): ShellExecutor {
            return getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
        }

        /**
         * @param context Androidcontext
         */
        fun getHighestAvailableExecutorLegacy(context: Context): ShellExecutor {
            return getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
        }

        /**
         */
        fun clearCache(permissionLevel: AndroidPermissionLevel? = null) {
            AppLogger.d(TAG, "Cleared executor cache")
        }

        /**
         * @param context Androidcontext
         */
        fun getAvailableExecutors(
                context: Context
        ): Map<AndroidPermissionLevel, Pair<ShellExecutor, ShellExecutor.PermissionStatus>> {
            val result = mutableMapOf<AndroidPermissionLevel, Pair<ShellExecutor, ShellExecutor.PermissionStatus>>()
            val exec = getExecutor(context, AndroidPermissionLevel.ACCESSIBILITY)
            val status = exec.hasPermission()
            result[AndroidPermissionLevel.ACCESSIBILITY] = Pair(exec, status)
            return result
        }
    }
}
