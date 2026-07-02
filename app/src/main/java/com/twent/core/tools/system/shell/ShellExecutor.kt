package com.twent.core.tools.system.shell

import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.core.tools.system.ShellIdentity

interface ShellExecutor {
    /**
     */
    suspend fun executeCommand(command: String, identity: ShellIdentity = ShellIdentity.DEFAULT): CommandResult

    /**
     */
    fun getPermissionLevel(): AndroidPermissionLevel

    /**
     */
    fun isAvailable(): Boolean

    /**
     * @param onResult permissionrequestresultcallback
     */
    fun requestPermission(onResult: (Boolean) -> Unit)

    /**
     */
    fun hasPermission(): PermissionStatus

    fun initialize()

    /**
     *
     */
    suspend fun startProcess(command: String): ShellProcess

    data class CommandResult(
            val success: Boolean,
            val stdout: String,
            val stderr: String = "",
            val exitCode: Int = -1
    )

    data class PermissionStatus(
            val granted: Boolean,
            val reason: String = if (granted) "Permission granted" else "Permission denied"
    ) {
        companion object {
            fun granted() = PermissionStatus(true)
            fun denied(reason: String) = PermissionStatus(false, reason)
        }
    }
}

/**
 */
interface ShellProcess {
    val stdout: kotlinx.coroutines.flow.Flow<String>

    val stderr: kotlinx.coroutines.flow.Flow<String>

    /**
     */
    fun destroy()

    /**
     */
    suspend fun waitFor(): Int

    /**
     */
    val isAlive: Boolean
}
