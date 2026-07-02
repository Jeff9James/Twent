package com.twent.core.tools.defaultTool.standard

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.terminal.utils.SSHFileConnectionManager

/**
 * 
 * 
 */
class SSHRemoteConnectionTools(private val context: Context) {
    
    companion object {
        private const val TAG = "SSHRemoteConnTools"
        private const val DEFAULT_CONNECTION_ID = "ssh_remote_files"
    }
    
    private val sshFileManager = SSHFileConnectionManager.getInstance(context)
    
    /**
     * 
     * parameters:
     * - port: SSHport (optional，default22)
     * - username: username (required)
     * - password: password (required)
     * 
     */
    suspend fun sshLogin(tool: AITool): ToolResult {
        val params = tool.parameters.associate { it.name to it.value }
        
        // requiredparameters
        val host = params["host"]
        val username = params["username"]
        
        if (host.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Missing required parameter: host"
            )
        }
        
        if (username.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Missing required parameter: username"
            )
        }
        
        // optionalparameters
        val port = params["port"]?.toIntOrNull() ?: 22
        val enableReverseMount = params["enable_reverse_mount"]?.toBoolean() ?: false
        val password = params["password"]
        
        if (password.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Missing required parameter: password"
            )
        }
        
        return try {
            AppLogger.d(TAG, "Connecting to SSH: $username@$host:$port")
            
            sshFileManager.disconnect(DEFAULT_CONNECTION_ID)
            
            val connectionParams = SSHFileConnectionManager.ConnectionParams(
                host = host,
                port = port,
                username = username,
                password = password,
                connectionId = DEFAULT_CONNECTION_ID,
                enablePortForwarding = false,
                enableReverseTunnel = enableReverseMount
            )
            
            val result = sshFileManager.connect(connectionParams)
            
            if (result.isSuccess) {
                AppLogger.d(TAG, "SSH login successful")
                
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(
                        """SSH login successful!
                        |
                        |Connected to: $username@$host:$port
                        |
                        |All file tools with environment="linux" will now use this SSH connection.
                        |
                        |Note: This tool ONLY logs in for the file system tools (remote file operations).
                        |If you want the terminal to connect to SSH, please use the terminal tool to run SSH again.
                        |
                        |Example (skip host key / fingerprint confirmation, and pass password via sshpass):
                        |sshpass -p '<password>' ssh -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -p $port $username@$host
                        |
                        |Use ssh_exit to logout when done.
                        """.trimMargin()
                    )
                )
            } else {
                val error = result.exceptionOrNull()
                error?.let { ex ->
                    AppLogger.e(TAG, "SSH connection failed", ex)
                } ?: AppLogger.e(TAG, "SSH connection failed with unknown error")
                
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to connect to SSH server: ${error?.message ?: "Unknown error"}"
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "SSH connection error", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "SSH connection error: ${e.message}"
            )
        }
    }
    
    /**
     * 
     */
    suspend fun sshExit(tool: AITool): ToolResult {
        return try {
            AppLogger.d(TAG, "Logging out from SSH")
            
            val result = sshFileManager.disconnect(DEFAULT_CONNECTION_ID)
            
            if (result.isSuccess) {
                AppLogger.d(TAG, "SSH logout successful")
                
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(
                        """SSH logout successful!
                        |
                        |File tools will now use local file system.
                        """.trimMargin()
                    )
                )
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("SSH logout completed (no active connection)")
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "SSH logout error", e)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData("SSH logout completed")
            )
        }
    }
}
