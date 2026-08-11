package com.twent.core.tools.defaultTool.standard

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.ADBResultData
import com.twent.core.tools.StringResultData
import com.twent.core.tools.system.AndroidShellExecutor
import com.twent.core.tools.system.Terminal
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.data.model.ToolValidationResult
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Tool for executing ADB commands directly. This provides direct access to ADB shell commands for
 * system operations. Note: This requires Shizuku service to be running with proper permissions.
 */
open class StandardShellToolExecutor(private val context: Context) {

    companion object {
        private const val TAG = "ADBToolExecutor"
        private const val DEFAULT_TIMEOUT = 30000L // 30 seconds
        private const val MAX_TIMEOUT = 300000L // 5 minutes
    }

    fun invoke(tool: AITool): ToolResult {
        // Validate parameters
        val validationResult = validateParameters(tool)
        if (!validationResult.valid) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = validationResult.errorMessage
            )
        }

        val command = tool.parameters.find { it.name == "command" }?.value ?: ""
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value

        // Honor the timeout_ms parameter (default 30s, capped at 5 min) so
        // slow commands (npm install, apt install, builds) can opt into a
        // longer bound without blocking the agent turn forever.
        val timeoutMs = tool.parameters
                .find { it.name == "timeout_ms" }
                ?.value
                ?.toLongOrNull()
                ?.coerceIn(1000L, MAX_TIMEOUT)
                ?: DEFAULT_TIMEOUT

        // Default behavior: always try to use terminal session first
        // This provides access to user-installed tools (googlesearch, node, python, etc.)
        val actualSessionId = if (!sessionId.isNullOrBlank()) {
            sessionId
        } else {
            getOrCreateDefaultTerminalSession()
        }

        if (actualSessionId != null) {
            return executeInTerminalSession(actualSessionId, command, timeoutMs = timeoutMs)
        }

        // Fall back to Android shell if terminal not available

        return try {
            // Use AdbCommandExecutor to execute the command
            val result = runBlocking { AndroidShellExecutor.executeShellCommand(command) }

            if (result.success) {
                ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                ADBResultData(
                                        command = command,
                                        output = result.stdout,
                                        exitCode = result.exitCode
                                )
                )
            } else {
                // Combine stdout and stderr for error reporting
                val errorOutput =
                        if (result.stderr.isNotEmpty()) {
                            "${result.stderr.trim()}\n${result.stdout.trim()}"
                        } else {
                            result.stdout.trim()
                        }

                ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error =
                                "ADB command execution failed (exit code: ${result.exitCode}): $errorOutput"
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error executing ADB command", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "ADB command execution failed: ${e.message}"
            )
        }
    }

    /** Validates the parameters for the ADB tool. */
    fun validateParameters(tool: AITool): ToolValidationResult {
        val command = tool.parameters.find { it.name == "command" }?.value
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value

        return when {
            command.isNullOrBlank() && sessionId.isNullOrBlank() -> {
                ToolValidationResult(valid = false, errorMessage = "Command parameter is required")
            }
            command.isNullOrBlank() && !sessionId.isNullOrBlank() -> {
                ToolValidationResult(valid = false, errorMessage = "Command parameter is required when session_id is provided")
            }
            command?.contains("rm -rf") == true || command?.contains("format") == true -> {
                ToolValidationResult(
                        valid = false,
                        errorMessage = "Potentially dangerous command detected"
                )
            }
            else -> {
                ToolValidationResult(valid = true)
            }
        }
    }

    /** Execute command in terminal session */
    private fun executeInTerminalSession(sessionId: String, command: String, toolName: String = "execute_shell", timeoutMs: Long = DEFAULT_TIMEOUT): ToolResult {
        return try {
            val terminal = Terminal.getInstance(context)
            val state = terminal.terminalState.value
            if (state.sessions.none { it.id == sessionId }) {
                return ToolResult(
                        toolName = toolName,
                        success = false,
                        result = StringResultData(""),
                        error = "Terminal session not found: $sessionId"
                )
            }

            val outputFlow = terminal.executeCommandFlow(sessionId, command)
            if (outputFlow == null) {
                return ToolResult(
                        toolName = toolName,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to start command execution"
                )
            }

            val events = mutableListOf<String>()
            var hasCompleted = false

            try {
                runBlocking {
                    withTimeout(timeoutMs) {
                        outputFlow.collect { event ->
                            if (event.outputChunk.isNotEmpty()) {
                                events.add(event.outputChunk)
                            }
                            if (event.isCompleted) {
                                hasCompleted = true
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                AppLogger.w(TAG, "Command execution timed out after ${timeoutMs}ms")
                hasCompleted = true
            }

            val fullOutput = events.joinToString("")
            ToolResult(
                    toolName = toolName,
                    success = hasCompleted,
                    result = ADBResultData(command = command, output = fullOutput, exitCode = if (hasCompleted) 0 else -1)
            )
        } catch (e: Exception) {
            ToolResult(
                    toolName = toolName,
                    success = false,
                    result = StringResultData(""),
                    error = "Terminal execution failed: ${e.message}"
            )
        }
    }

    /** Get or create a default terminal session */
    private fun getOrCreateDefaultTerminalSession(): String? {
        return try {
            val terminal = Terminal.getInstance(context)
            val state = terminal.terminalState.value
            // Return existing session
            state.sessions.firstOrNull()?.id
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get or create terminal session", e)
            null
        }
    }
}
