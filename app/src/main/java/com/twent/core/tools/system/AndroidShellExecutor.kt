package com.twent.core.tools.system

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.system.shell.ShellExecutorFactory
import com.twent.core.tools.system.shell.ShellProcess
import com.twent.data.preferences.androidPermissionPreferences

class AndroidShellExecutor {
    companion object {
        private const val TAG = "AndroidShellExecutor"
        private var context: Context? = null

        /**
         * settingsglobalcontextreference
         * @param appContext appcontext
         */
        fun setContext(appContext: Context) {
            context = appContext.applicationContext
        }
        /**
         */
        suspend fun executeShellCommand(command: String): CommandResult {
            return executeShellCommand(command, null)
        }

        suspend fun executeShellCommand(command: String, identityOverride: ShellIdentity?): CommandResult {
            val ctx = context ?: return CommandResult(false, "", "Context not initialized")

            val identity = identityOverride ?: ShellIdentity.DEFAULT

            val preferredLevel = androidPermissionPreferences.getPreferredPermissionLevel()
            AppLogger.d(TAG, "Using preferred permission level: $preferredLevel, identity=$identity")

            val actualLevel = preferredLevel ?: AndroidPermissionLevel.ACCESSIBILITY

            val preferredExecutor = ShellExecutorFactory.getExecutor(ctx, actualLevel)
            val permStatus = preferredExecutor.hasPermission()

            if (preferredExecutor.isAvailable() && permStatus.granted) {
                val result = preferredExecutor.executeCommand(command, identity)
                return CommandResult(result.success, result.stdout, result.stderr, result.exitCode)
            }

            AppLogger.d(
                TAG,
                "Preferred executor not available (${permStatus.reason}), trying highest available executor"
            )

            val (executor, executorStatus) = ShellExecutorFactory.getHighestAvailableExecutor(ctx)

            if (!executorStatus.granted) {
                return CommandResult(
                    false,
                    "",
                    "No suitable shell executor available: ${executorStatus.reason}",
                    -1
                )
            }

            AppLogger.d(TAG, "Using executor with permission level: ${executor.getPermissionLevel()}")

            val result = executor.executeCommand(command, identity)
            return CommandResult(result.success, result.stdout, result.stderr, result.exitCode)
        }

        suspend fun startShellProcess(command: String): ShellProcess {
            val ctx = context ?: throw IllegalStateException("Context not initialized")

            val preferredLevel = androidPermissionPreferences.getPreferredPermissionLevel()
            AppLogger.d(TAG, "Starting process with preferred permission level: $preferredLevel")

            val actualLevel = preferredLevel ?: AndroidPermissionLevel.ACCESSIBILITY
            val preferredExecutor = ShellExecutorFactory.getExecutor(ctx, actualLevel)
            val permStatus = preferredExecutor.hasPermission()

            if (preferredExecutor.isAvailable() && permStatus.granted) {
                return preferredExecutor.startProcess(command)
            }

            AppLogger.d(
                TAG,
                "Preferred executor not available (${permStatus.reason}), trying highest available executor"
            )

            val (executor, executorStatus) = ShellExecutorFactory.getHighestAvailableExecutor(ctx)

            if (!executorStatus.granted) {
                throw SecurityException(
                    "No suitable shell executor available: ${executorStatus.reason}"
                )
            }

            AppLogger.d(TAG, "Starting process with permission level: ${executor.getPermissionLevel()}")
            return executor.startProcess(command)
        }
    }

    data class CommandResult(
            val success: Boolean,
            val stdout: String,
            val stderr: String = "",
            val exitCode: Int = -1
    )
}

enum class ShellIdentity {
    DEFAULT,
    APP,
    ROOT,
    SHELL
}
