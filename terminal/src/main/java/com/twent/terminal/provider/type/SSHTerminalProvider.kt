package com.twent.terminal.provider.type

import android.content.Context
import android.util.Log
import com.twent.terminal.Pty
import com.twent.terminal.TerminalManager
import com.twent.terminal.TerminalSession
import com.twent.terminal.data.SSHAuthType
import com.twent.terminal.data.SSHConfig
import com.twent.terminal.provider.filesystem.FileSystemProvider
import com.twent.terminal.utils.SSHFileConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 
 */
class SSHTerminalProvider(
    private val context: Context,
    private val sshConfig: SSHConfig,
    private val terminalManager: TerminalManager
) : TerminalProvider {
    
    private val activeSessions = ConcurrentHashMap<String, TerminalSession>()
    
    private val sshFileManager = SSHFileConnectionManager.getInstance(context)
    
    private var sshConnectionId: String? = null
    
    companion object {
        private const val TAG = "SSHTerminalProvider"
    }
    
    override suspend fun isConnected(): Boolean {
        return sshConnectionId?.let { id ->
            sshFileManager.getFileSystemProvider(id) != null
        } ?: false
    }
    
    override suspend fun connect(): Result<Unit> {
        return withContext<Result<Unit>>(Dispatchers.IO) {
            try {
                Log.d(TAG, "Connecting to SSH via SSHFileConnectionManager")
                
                val params = SSHFileConnectionManager.ConnectionParams(
                    host = sshConfig.host,
                    port = sshConfig.port,
                    username = sshConfig.username,
                    password = sshConfig.password,
                    privateKeyPath = sshConfig.privateKeyPath,
                    passphrase = sshConfig.passphrase,
                    enableKeepAlive = sshConfig.enableKeepAlive,
                    keepAliveInterval = sshConfig.keepAliveInterval,
                    enablePortForwarding = sshConfig.enablePortForwarding,
                    localForwardPort = sshConfig.localForwardPort,
                    remoteForwardPort = sshConfig.remoteForwardPort,
                    enableReverseTunnel = sshConfig.enableReverseTunnel,
                    remoteTunnelPort = sshConfig.remoteTunnelPort,
                    localSshPort = sshConfig.localSshPort,
                    localSshUsername = sshConfig.localSshUsername,
                    localSshPassword = sshConfig.localSshPassword,
                    connectionId = "terminal_${sshConfig.host}_${sshConfig.port}"
                )
                
                val result = sshFileManager.connect(params)
                if (result.isSuccess) {
                    sshConnectionId = result.getOrThrow()
                    Log.d(TAG, "SSH connection established via manager: $sshConnectionId")
                    Result.success(Unit)
                } else {
                    Log.e(TAG, "Failed to connect SSH", result.exceptionOrNull())
                    Result.failure(result.exceptionOrNull() ?: Exception("Unknown SSH connection error"))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to connect to SSH server", e)
                Result.failure(e)
            }
        }
    }
    
    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            activeSessions.keys.toList().forEach { sessionId ->
                closeSession(sessionId)
            }
            
            sshConnectionId?.let { id ->
                sshFileManager.disconnect(id)
                sshConnectionId = null
            }
            
            Log.d(TAG, "SSH connection closed")
        }
    }
    
    override suspend fun startSession(sessionId: String): Result<Pair<TerminalSession, Pty>> {
        return withContext<Result<Pair<TerminalSession, Pty>>>(Dispatchers.IO) {
            try {
                if (!isConnected()) {
                    connect().getOrThrow()
                }

                val filesDir: File = context.filesDir
                val binDir: File = File(filesDir, "usr/bin")
                val bash = File(binDir, "bash").absolutePath
                val startScript = "source \$HOME/common.sh && ssh_shell"
                val command = arrayOf(bash, "-c", startScript)
                
                val env = buildEnvironment()
                
                Log.d(TAG, "Starting local terminal session for SSH with command: ${command.joinToString(" ")}")
                Log.d(TAG, "Environment: $env")
                
                val pty = Pty.start(command, env, filesDir)
                
                val terminalSession = TerminalSession(
                    process = pty.process,
                    stdout = pty.stdout,
                    stdin = pty.stdin
                )
                
                activeSessions[sessionId] = terminalSession
                
                if (sshConfig.enableReverseTunnel) {
                    sshConnectionId?.let { id ->
                        sshFileManager.mountStorage(id)
                    }
                }
                
                Log.d(TAG, "SSH terminal session started via local pty: $sessionId")
                Result.success(Pair(terminalSession, pty))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SSH terminal session", e)
                Result.failure(e)
            }
        }
    }
    
    override suspend fun closeSession(sessionId: String) {
        activeSessions[sessionId]?.let { session ->
            session.process.destroy()
            activeSessions.remove(sessionId)
            Log.d(TAG, "Closed SSH terminal session (process): $sessionId")
        }
    }
    
    override fun getFileSystemProvider(): FileSystemProvider {
        // frommanagergetfilesystemprovider
        return sshConnectionId?.let { id ->
            sshFileManager.getFileSystemProvider(id)
        } ?: throw IllegalStateException("SSH connection not established")
    }
    
    override suspend fun getWorkingDirectory(): String {
        return "~"
    }
    
    override fun getEnvironment(): Map<String, String> {
        return mapOf(
            "TERM" to "xterm-256color",
            "LANG" to "en_US.UTF-8"
        )
    }

    private fun buildSshCommand(): String {
        val cmd = StringBuilder()
        
        // ifyespasswordauthenticate，usingsshpassautoinputpassword
        if (sshConfig.authType == SSHAuthType.PASSWORD && sshConfig.password != null) {
            cmd.append("sshpass -p '${sshConfig.password}' ")
        }
        
        cmd.append("ssh")
        cmd.append(" -p ${sshConfig.port}")
        
        
        if (sshConfig.authType == SSHAuthType.PUBLIC_KEY && sshConfig.privateKeyPath != null) {
            cmd.append(" -i \"${sshConfig.privateKeyPath}\"")
        }
        
        cmd.append(" -o StrictHostKeyChecking=no") // nextwhenkeycheck
        
        if (sshConfig.enableKeepAlive) {
            cmd.append(" -o ServerAliveInterval=${sshConfig.keepAliveInterval}")
            cmd.append(" -o ServerAliveCountMax=3")
        }
        
        cmd.append(" ${sshConfig.username}@${sshConfig.host}")

        return cmd.toString()
    }

    private fun buildEnvironment(): Map<String, String> {
        val filesDir: File = context.filesDir
        val usrDir: File = File(filesDir, "usr")
        val binDir: File = File(usrDir, "bin")
        val nativeLibDir: String = context.applicationInfo.nativeLibraryDir
        
        val env = mutableMapOf<String, String>()
        env["PATH"] = "${binDir.absolutePath}:${System.getenv("PATH")}"
        env["HOME"] = filesDir.absolutePath
        env["PREFIX"] = usrDir.absolutePath
        env["TERMUX_PREFIX"] = usrDir.absolutePath
        env["LD_LIBRARY_PATH"] = "${nativeLibDir}:${binDir.absolutePath}"
        env["PROOT_LOADER"] = File(binDir, "loader").absolutePath
        env["TMPDIR"] = File(filesDir, "tmp").absolutePath
        env["PROOT_TMP_DIR"] = File(filesDir, "tmp").absolutePath
        env["TERM"] = "xterm-256color"
        env["LANG"] = "en_US.UTF-8"
        env["SSH_COMMAND"] = buildSshCommand()
        return env
    }
}
