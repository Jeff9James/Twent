package com.twent.core.tools.system.shell

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.core.tools.system.ShellIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf

/**
 *
 */
class AccessibilityShellExecutor(private val context: Context) : ShellExecutor {
    companion object {
        private const val TAG = "AccessibilityShellExecutor"
        private var accessibilityService: AccessibilityService? = null

        /**
         */
        fun setAccessibilityService(service: AccessibilityService?) {
            accessibilityService = service
        }
    }

    override fun getPermissionLevel(): AndroidPermissionLevel = AndroidPermissionLevel.ACCESSIBILITY

    override fun isAvailable(): Boolean {
        return true
    }
    override fun hasPermission(): ShellExecutor.PermissionStatus {
        return ShellExecutor.PermissionStatus.granted()
    }

    override fun initialize() {
    }

    override fun requestPermission(onResult: (Boolean) -> Unit) {
        if (isAvailable()) {
            onResult(true)
            return
        }

        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)

            onResult(false)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error opening accessibility settings", e)
            onResult(false)
        }
    }

    override suspend fun startProcess(command: String): ShellProcess {
        return AccessibilityShellProcess(command, this)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        // Must match the service name in AndroidManifest.xml: .services.automation.OperitAutomationService
        val serviceString = context.packageName + "/.services.automation.OperitAutomationService"
        val enabledServices =
                Settings.Secure.getString(
                        context.contentResolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
                        ?: return false

        return enabledServices.contains(serviceString)
    }

    override suspend fun executeCommand(
        command: String,
        identity: ShellIdentity
    ): ShellExecutor.CommandResult =
            withContext(Dispatchers.IO) {
                AppLogger.d(TAG, "Executing command: $command")

                try {
                    val process = Runtime.getRuntime().exec(arrayOf("sh", "-l", "-c", command))
                    process.waitFor()

                    val stdout = process.inputStream.bufferedReader().use { it.readText() }
                    val stderr = process.errorStream.bufferedReader().use { it.readText() }
                    val exitCode = process.exitValue()

                    AppLogger.d(TAG, "Done: $exitCode")

                    ShellExecutor.CommandResult(exitCode == 0, stdout, stderr, exitCode)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error", e)

                    ShellExecutor.CommandResult(false, "", "Error: ${e.message}", -1)
                }
            }
}

/**
 */
private class AccessibilityShellProcess(
    private val command: String, 
    private val executor: AccessibilityShellExecutor
) : ShellProcess {
    private var completed = false
    private var exitCode = -1
    
    override val stdout: Flow<String> = callbackFlow {
        trySend("Accessibility service cannot execute shell commands directly")
        completed = true
        close()
        awaitClose { }
    }

    override val stderr: Flow<String> = callbackFlow {
        trySend("Command: $command")
        trySend("Accessibility service requires UI automation conversion")
        close()
        awaitClose { }
    }

    override val isAlive: Boolean
        get() = !completed

    override fun destroy() {
        completed = true
    }

    override suspend fun waitFor(): Int = withContext(Dispatchers.IO) {
        while (!completed) {
            kotlinx.coroutines.delay(10)
        }
        exitCode
            }
}
