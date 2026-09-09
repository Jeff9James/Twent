package com.twent.core.tools.system.shell

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.core.tools.system.ShizukuAuthorizer
import com.twent.core.tools.system.ShellIdentity
import java.io.BufferedReader
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.server.IShizukuService

/**
 * ADB-level shell executor backed by the Shizuku service.
 *
 * Commands run through IShizukuService.newProcess (the stable binder route;
 * Shizuku.newProcess() is deprecated upstream and is not used here).
 * SUI is deliberately not supported.
 *
 * Ported from the Operit pattern (AASwordman/Operit DebuggerShellExecutor).
 */
class ShizukuShellExecutor(private val context: Context) : ShellExecutor {
    companion object {
        private const val TAG = "ShizukuShellExecutor"
        private val serviceCache = ConcurrentHashMap<Int, IShizukuService>()

        fun addStateChangeListener(listener: () -> Unit) {
            ShizukuAuthorizer.addStateChangeListener(listener)
        }

        fun removeStateChangeListener(listener: () -> Unit) {
            ShizukuAuthorizer.removeStateChangeListener(listener)
        }
    }

    override fun getPermissionLevel(): AndroidPermissionLevel = AndroidPermissionLevel.SHIZUKU

    override fun isAvailable(): Boolean {
        return ShizukuAuthorizer.isShizukuServiceRunning()
    }

    override fun hasPermission(): ShellExecutor.PermissionStatus {
        val hasPermission = ShizukuAuthorizer.hasShizukuPermission()
        return if (hasPermission) {
            ShellExecutor.PermissionStatus.granted()
        } else {
            ShellExecutor.PermissionStatus.denied(ShizukuAuthorizer.getPermissionErrorMessage())
        }
    }

    override fun initialize() {
        ShizukuAuthorizer.initialize()
    }

    override fun requestPermission(onResult: (Boolean) -> Unit) {
        ShizukuAuthorizer.requestShizukuPermission(onResult)
    }

    fun isShizukuInstalled(): Boolean {
        return ShizukuAuthorizer.isShizukuInstalled(context)
    }

    override suspend fun executeCommand(
        command: String,
        identity: ShellIdentity
    ): ShellExecutor.CommandResult =
            withContext(Dispatchers.IO) {
                val permStatus = hasPermission()
                if (!permStatus.granted) {
                    return@withContext ShellExecutor.CommandResult(false, "", permStatus.reason)
                }

                if (containsShellOperators(command)) {
                    AppLogger.d(TAG, "Executing command via shell: $command")
                    return@withContext executeWithShell(command)
                }

                AppLogger.d(TAG, "Executing command: $command")
                return@withContext executeCommandDirect(command)
            }

    /**
     * Detects shell operators outside quotes that require a shell interpreter.
     */
    private fun containsShellOperators(command: String): Boolean {
        var inSingleQuotes = false
        var inDoubleQuotes = false
        var escaped = false
        var i = 0

        while (i < command.length) {
            val c = command[i]

            if (c == '\\' && !escaped) {
                escaped = true
                i++
                continue
            }

            if (c == '\'' && !escaped && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes
            } else if (c == '"' && !escaped && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes
            } else if (!inSingleQuotes && !inDoubleQuotes && !escaped) {
                if (c == '|' || c == '>' || c == '<' || c == ';') {
                    return true
                }
                if (c == '&') {
                    return true
                }
            }

            escaped = false
            i++
        }

        return false
    }

    private suspend fun <T> retryOperation(
            maxRetries: Int = 3,
            delayMs: Long = 500,
            operation: suspend () -> T
    ): T {
        var lastException: Exception? = null
        for (attempt in 0 until maxRetries) {
            try {
                return operation()
            } catch (e: Exception) {
                val isInterruptedRead =
                        e is InterruptedIOException &&
                                e.message?.contains("read interrupted") == true

                if (isInterruptedRead) {
                    lastException = e
                    AppLogger.w(
                            TAG,
                            "Read interrupted on attempt ${attempt + 1}/$maxRetries, retrying in $delayMs ms",
                            e
                    )
                    delay(delayMs)
                    continue
                } else {
                    throw e
                }
            }
        }
        throw lastException ?: IllegalStateException("Unknown error in retry operation")
    }

    /** Executes a plain argv command without a shell interpreter. */
    private suspend fun executeCommandDirect(command: String): ShellExecutor.CommandResult =
            withContext(Dispatchers.IO) {
                var process: Any? = null

                try {
                    val service =
                            getShizukuService()
                                    ?: return@withContext ShellExecutor.CommandResult(
                                            false,
                                            "",
                                            "Shizuku service not available"
                                    )

                    val commandParts = parseCommand(command)

                    process = service.newProcess(commandParts, null, null)

                    if (process == null) {
                        return@withContext ShellExecutor.CommandResult(
                                false,
                                "",
                                "Failed to create process"
                        )
                    }

                    val processClass = process::class.java
                    val inputStream =
                            processClass.getMethod("getInputStream").invoke(process) as
                                    ParcelFileDescriptor?
                    val errorStream =
                            processClass.getMethod("getErrorStream").invoke(process) as
                                    ParcelFileDescriptor?

                    val stdout =
                            if (inputStream != null) {
                                retryOperation {
                                    val stdoutStream = FileInputStream(inputStream.fileDescriptor)
                                    BufferedReader(InputStreamReader(stdoutStream)).use {
                                        it.readText()
                                    }
                                }
                            } else ""

                    val stderr =
                            if (errorStream != null) {
                                retryOperation {
                                    val stderrStream = FileInputStream(errorStream.fileDescriptor)
                                    BufferedReader(InputStreamReader(stderrStream)).use {
                                        it.readText()
                                    }
                                }
                            } else ""

                    val exitCode = processClass.getMethod("waitFor").invoke(process) as Int

                    return@withContext ShellExecutor.CommandResult(
                            exitCode == 0,
                            stdout,
                            stderr,
                            exitCode
                    )
                } catch (e: RemoteException) {
                    AppLogger.e(TAG, "Remote exception while executing command", e)
                    return@withContext ShellExecutor.CommandResult(
                            false,
                            "",
                            "Remote exception: ${e.message}"
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing command", e)
                    return@withContext ShellExecutor.CommandResult(false, "", "Error: ${e.message}")
                } finally {
                    try {
                        if (process != null) {
                            val processClass = process::class.java
                            try {
                                val inputStream =
                                        processClass.getMethod("getInputStream").invoke(process) as
                                                ParcelFileDescriptor?
                                inputStream?.close()
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "Error closing input stream", e)
                            }

                            try {
                                val errorStream =
                                        processClass.getMethod("getErrorStream").invoke(process) as
                                                ParcelFileDescriptor?
                                errorStream?.close()
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "Error closing error stream", e)
                            }
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error in cleanup", e)
                    }
                }
            }

    /** Executes through `sh -c` with a sane PATH for operators/pipes/redirection. */
    private suspend fun executeWithShell(command: String): ShellExecutor.CommandResult =
            withContext(Dispatchers.IO) {
                try {
                    val service =
                            getShizukuService()
                                    ?: return@withContext ShellExecutor.CommandResult(
                                            false,
                                            "",
                                            "Shizuku service not available"
                                    )

                    val enhancedCommand =
                            "PATH=\$PATH:/system/bin:/system/xbin:/vendor/bin:/vendor/xbin && $command"
                    val shellArgs = arrayOf("sh", "-c", enhancedCommand)

                    val process =
                            service.newProcess(shellArgs, null, null)
                                    ?: return@withContext ShellExecutor.CommandResult(
                                            false,
                                            "",
                                            "Failed to create process"
                                    )
                    val processClass = process::class.java
                    val inputStream =
                            processClass.getMethod("getInputStream").invoke(process) as
                                    ParcelFileDescriptor?
                    val errorStream =
                            processClass.getMethod("getErrorStream").invoke(process) as
                                    ParcelFileDescriptor?

                    val stdout =
                            if (inputStream != null) {
                                retryOperation {
                                    val stdoutStream = FileInputStream(inputStream.fileDescriptor)
                                    BufferedReader(InputStreamReader(stdoutStream)).use {
                                        it.readText()
                                    }
                                }
                            } else ""

                    val stderr =
                            if (errorStream != null) {
                                retryOperation {
                                    val stderrStream = FileInputStream(errorStream.fileDescriptor)
                                    BufferedReader(InputStreamReader(stderrStream)).use {
                                        it.readText()
                                    }
                                }
                            } else ""

                    val exitCode = processClass.getMethod("waitFor").invoke(process) as Int

                    try {
                        inputStream?.close()
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error closing input stream in shell execution", e)
                    }

                    try {
                        errorStream?.close()
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error closing error stream in shell execution", e)
                    }

                    return@withContext ShellExecutor.CommandResult(
                            exitCode == 0,
                            stdout,
                            stderr,
                            exitCode
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing shell command", e)
                    return@withContext ShellExecutor.CommandResult(false, "", "Error: ${e.message}")
                }
            }

    /** Resolves the Shizuku binder service, reusing a liveness-checked cached handle. */
    private fun getShizukuService(): IShizukuService? {
        try {
            val connection = ShizukuAuthorizer.getOrResolveShizukuConnection() ?: return null

            val cached = serviceCache[connection.uid]
            if (cached != null) {
                val isCachedAlive =
                        try {
                            cached.asBinder().pingBinder()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Error pinging cached binder", e)
                            false
                        }

                if (isCachedAlive) {
                    return cached
                } else {
                    AppLogger.d(TAG, "Cached Shizuku service is dead, removing from cache")
                    serviceCache.remove(connection.uid)
                }
            }

            val service = IShizukuService.Stub.asInterface(connection.binder)
            if (service == null) {
                AppLogger.d(TAG, "Failed to create Shizuku service interface")
                return null
            }

            AppLogger.d(TAG, "Creating new Shizuku service interface")
            serviceCache[connection.uid] = service
            return service
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error getting Shizuku service", e)
            return null
        }
    }

    /**
     * Quote-aware argv splitter.
     */
    private fun parseCommand(command: String): Array<String> {
        val result = mutableListOf<String>()
        val currentArg = StringBuilder()
        var i = 0
        var inSingleQuotes = false
        var inDoubleQuotes = false

        while (i < command.length) {
            val c = command[i]

            if (i < command.length - 1 && c == '\\') {
                val nextChar = command[i + 1]
                if (nextChar == '\'' || nextChar == '"') {
                    currentArg.append(nextChar)
                    i += 2
                    continue
                }
            }

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes
                i++
                continue
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes
                i++
                continue
            }

            if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                if (currentArg.isNotEmpty()) {
                    result.add(currentArg.toString())
                    currentArg.clear()
                }
                i++
                continue
            }

            currentArg.append(c)
            i++
        }

        if (currentArg.isNotEmpty()) {
            result.add(currentArg.toString())
        }

        if (inSingleQuotes || inDoubleQuotes) {
            AppLogger.w(TAG, "Warning: Unclosed quotes in command: $command")
        }

        return result.toTypedArray()
    }

    override suspend fun startProcess(command: String): ShellProcess {
        if (!hasPermission().granted) {
            throw SecurityException("Shizuku permission not granted.")
        }
        val service = getShizukuService() ?: throw IOException("Shizuku service not available")
        return ShizukuShellProcess(service, command)
    }
}

/**
 * Streaming process backed by a Shizuku-spawned remote process.
 */
private class ShizukuShellProcess(
    private val service: IShizukuService,
    private val command: String
) : ShellProcess {
    private val process: Any
    private val processClass: Class<*>

    init {
        val shellArgs = arrayOf("sh", "-c", command)
        process = service.newProcess(shellArgs, null, null)
            ?: throw IOException("Failed to create Shizuku process")
        processClass = process.javaClass
    }

    private val inputStream: ParcelFileDescriptor by lazy {
        processClass.getMethod("getInputStream").invoke(process) as ParcelFileDescriptor
    }

    private val errorStream: ParcelFileDescriptor by lazy {
        processClass.getMethod("getErrorStream").invoke(process) as ParcelFileDescriptor
    }

    override val stdout: Flow<String> by lazy {
        flowFromStream(FileInputStream(inputStream.fileDescriptor))
    }

    override val stderr: Flow<String> by lazy {
        flowFromStream(FileInputStream(errorStream.fileDescriptor))
    }

    override val isAlive: Boolean
        get() = try {
            processClass.getMethod("exitValue").invoke(process)
            false
        } catch (e: Exception) {
            // IllegalThreadStateException means it is still running
            true
        }

    override fun destroy() {
        try {
            processClass.getMethod("destroy").invoke(process)
        } finally {
            inputStream.close()
            errorStream.close()
        }
    }

    override suspend fun waitFor(): Int = withContext(Dispatchers.IO) {
        processClass.getMethod("waitFor").invoke(process) as Int
    }
}

private fun flowFromStream(inputStream: InputStream): Flow<String> = callbackFlow {
    val job = CoroutineScope(Dispatchers.IO).launch {
        try {
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                reader.lineSequence().forEach { line ->
                    if (isActive) {
                        trySend(line)
                    }
                }
            }
        } catch (e: IOException) {
            // Expected when the process is destroyed
        } finally {
            close()
        }
    }
    awaitClose { job.cancel() }
}
