package com.twent.terminal.utils

import android.content.Context
import android.util.Log
import com.twent.terminal.data.SSHAuthType
import com.twent.terminal.data.SSHConfig
import com.twent.terminal.provider.filesystem.SSHFileSystemProvider
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * 
 * 
 */
class SSHFileConnectionManager private constructor(private val context: Context) {
    
    companion object {
        private const val TAG = "SSHFileConnManager"
        
        @Volatile
        private var INSTANCE: SSHFileConnectionManager? = null
        
        fun getInstance(context: Context): SSHFileConnectionManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SSHFileConnectionManager(context.applicationContext).also { 
                    INSTANCE = it 
                }
            }
        }
    }
    
    private val jsch = JSch()
    
    private val connections = ConcurrentHashMap<String, SSHConnection>()
    
    @Volatile
    private var currentConnectionId: String? = null
    
    private val connectionMutex = Mutex()
    
    private val sshdServerManager = SSHDServerManager.getInstance(context)
    
    /**
     */
    private data class SSHConnection(
        val id: String,
        val session: Session,
        val config: SSHConfig,
        val fileSystemProvider: SSHFileSystemProvider,
        val portForwardingActive: Boolean = false,
        val reverseTunnelActive: Boolean = false,
        val mountedPaths: MutableSet<String> = mutableSetOf()
    )
    
    /**
     */
    data class ConnectionParams(
        val host: String,
        val port: Int = 22,
        val username: String,
        val password: String? = null,
        val privateKeyPath: String? = null,
        val passphrase: String? = null,
        val connectionId: String? = null,
        
        // optionalfeature
        val enableKeepAlive: Boolean = true,
        val keepAliveInterval: Int = 60,
        val enablePortForwarding: Boolean = false,
        val localForwardPort: Int = 8752,
        val remoteForwardPort: Int = 8752,
        val enableReverseTunnel: Boolean = false,
        val remoteTunnelPort: Int = 2222,
        val localSshPort: Int = 2222,
        val localSshUsername: String = "ubuntu",
        val localSshPassword: String = "ubuntu"
    ) {
        /**
         */
        fun toSSHConfig(): SSHConfig {
            val authType = if (privateKeyPath != null) {
                SSHAuthType.PUBLIC_KEY
            } else {
                SSHAuthType.PASSWORD
            }
            
            return SSHConfig(
                host = host,
                port = port,
                username = username,
                password = password,
                authType = authType,
                privateKeyPath = privateKeyPath,
                passphrase = passphrase,
                enableKeepAlive = enableKeepAlive,
                keepAliveInterval = keepAliveInterval,
                enablePortForwarding = enablePortForwarding,
                localForwardPort = localForwardPort,
                remoteForwardPort = remoteForwardPort,
                enableReverseTunnel = enableReverseTunnel,
                remoteTunnelPort = remoteTunnelPort,
                localSshPort = localSshPort,
                localSshUsername = localSshUsername,
                localSshPassword = localSshPassword
            )
        }
    }
    
    /**
     * 
     */
    suspend fun connect(params: ConnectionParams): Result<String> {
        return connectionMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val config = params.toSSHConfig()
                    
                    val connectionId = params.connectionId ?: generateConnectionId(params)
                    
                    connections[connectionId]?.let { disconnect(connectionId) }
                    
                    Log.d(TAG, "Connecting to SSH: ${params.username}@${params.host}:${params.port}")
                    
                    // configurationauthenticate
                    when (config.authType) {
                        SSHAuthType.PUBLIC_KEY -> {
                            config.privateKeyPath?.let { keyPath ->
                                if (config.passphrase != null) {
                                    jsch.addIdentity(keyPath, config.passphrase)
                                } else {
                                    jsch.addIdentity(keyPath)
                                }
                            }
                        }
                        SSHAuthType.PASSWORD -> {
                        }
                    }
                    
                    // createsession
                    val sshSession = jsch.getSession(config.username, config.host, config.port)
                    
                    // settingspassword（ifusingpasswordauthenticate）
                    if (config.authType == SSHAuthType.PASSWORD && config.password != null) {
                        sshSession.setPassword(config.password)
                    }
                    
                    // configurationsession
                    val sessionConfig = Properties()
                    sessionConfig["StrictHostKeyChecking"] = "no"

                    if (config.enableKeepAlive) {
                        Log.d(TAG, "Keep-Alive enabled: interval=${config.keepAliveInterval}s")
                    }
                    
                    sshSession.setConfig(sessionConfig)

                    if (config.enableKeepAlive) {
                        // JSch uses milliseconds for interval
                        sshSession.setServerAliveInterval(config.keepAliveInterval * 1000)
                        sshSession.setServerAliveCountMax(3)
                    }
                    
                    sshSession.connect(180000)
                    Log.d(TAG, "SSH session connected")
                    
                    // createSFTPfilesystemprovider
                    val fileSystemProvider = SSHFileSystemProvider(sshSession)
                    
                    var portForwardingActive = false
                    var reverseTunnelActive = false
                    
                    if (config.enablePortForwarding) {
                        portForwardingActive = setupPortForwarding(sshSession, config)
                    }
                    
                    if (config.enableReverseTunnel) {
                        reverseTunnelActive = setupReverseTunnel(sshSession, config)
                    }
                    
                    val connection = SSHConnection(
                        id = connectionId,
                        session = sshSession,
                        config = config,
                        fileSystemProvider = fileSystemProvider,
                        portForwardingActive = portForwardingActive,
                        reverseTunnelActive = reverseTunnelActive
                    )
                    
                    connections[connectionId] = connection
                    currentConnectionId = connectionId
                    
                    Log.d(TAG, "SSH connection established: $connectionId")
                    Result.success(connectionId)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to connect SSH", e)
                    Result.failure(e)
                }
            }
        }
    }
    
    /**
     */
    suspend fun disconnect(connectionId: String? = null): Result<Unit> {
        return connectionMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val id = connectionId ?: currentConnectionId
                    if (id == null) {
                        return@withContext Result.failure(Exception("No active SSH connection"))
                    }
                    
                    val connection = connections.remove(id)
                    if (connection != null) {
                        // uninstallstorage
                        unmountStorage(connection)
                        
                        if (connection.portForwardingActive) {
                            teardownPortForwarding(connection)
                        }
                        
                        if (connection.reverseTunnelActive) {
                            teardownReverseTunnel(connection)
                            sshdServerManager.stopServer()
                        }
                        
                        connection.fileSystemProvider.close()
                        
                        connection.session.disconnect()
                        
                        if (id == currentConnectionId) {
                            currentConnectionId = connections.keys.firstOrNull()
                        }
                        
                        Log.d(TAG, "SSH connection closed: $id")
                        Result.success(Unit)
                    } else {
                        Result.failure(Exception("Connection not found: $id"))
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to disconnect SSH", e)
                    Result.failure(e)
                }
            }
        }
    }
    
    /**
     */
    suspend fun disconnectAll() {
        connectionMutex.withLock {
            connections.keys.toList().forEach { disconnect(it) }
            currentConnectionId = null
            Log.d(TAG, "All SSH connections closed")
        }
    }
    
    /**
     */
    fun switchConnection(connectionId: String): Result<Unit> {
        return if (connections.containsKey(connectionId)) {
            currentConnectionId = connectionId
            Log.d(TAG, "Switched to connection: $connectionId")
            Result.success(Unit)
        } else {
            Result.failure(Exception("Connection not found: $connectionId"))
        }
    }
    
    /**
     * getfilesystemprovider
     */
    fun getFileSystemProvider(connectionId: String? = null): SSHFileSystemProvider? {
        val id = connectionId ?: currentConnectionId
        return if (id != null) connections[id]?.fileSystemProvider else null
    }
    
    /**
     */
    fun getCurrentConnectionId(): String? = currentConnectionId
    
    /**
     */
    fun listConnections(): Map<String, ConnectionInfo> {
        return connections.mapValues { (id, conn) ->
            ConnectionInfo(
                id = id,
                host = conn.config.host,
                port = conn.config.port,
                username = conn.config.username,
                isConnected = conn.session.isConnected,
                isCurrent = id == currentConnectionId,
                hasPortForwarding = conn.portForwardingActive,
                hasReverseTunnel = conn.reverseTunnelActive,
                mountedPaths = conn.mountedPaths.toList()
            )
        }
    }
    
    /**
     */
    data class ConnectionInfo(
        val id: String,
        val host: String,
        val port: Int,
        val username: String,
        val isConnected: Boolean,
        val isCurrent: Boolean,
        val hasPortForwarding: Boolean,
        val hasReverseTunnel: Boolean,
        val mountedPaths: List<String>
    )
    
    /**
     */
    suspend fun mountStorage(connectionId: String? = null): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val id = connectionId ?: currentConnectionId
                    ?: return@withContext Result.failure(Exception("No active connection"))
                
                val connection = connections[id]
                    ?: return@withContext Result.failure(Exception("Connection not found: $id"))
                
                if (!connection.config.enableReverseTunnel) {
                    return@withContext Result.failure(Exception("Reverse tunnel not enabled"))
                }
                
                if (connection.mountedPaths.isNotEmpty()) {
                    Log.d(TAG, "Storage already mounted for connection: $id")
                    return@withContext Result.success(Unit)
                }
                
                Log.d(TAG, "Mounting local storage for connection: $id")
                
                val config = connection.config
                val mountCommands = """
                    # check sshfs yesnoinstall
                    if ! command -v sshfs &> /dev/null; then
                        echo "sshfs not installed"
                        exit 1
                    fi
                    
                    mkdir -p ~/storage ~/sdcard 2>/dev/null || true
                    
                    if ! mountpoint -q ~/storage 2>/dev/null; then
                        sshfs -p ${config.remoteTunnelPort} \
                            ${config.localSshUsername}@localhost:/ \
                            ~/storage \
                            -o password_stdin \
                            -o StrictHostKeyChecking=no \
                            -o UserKnownHostsFile=/dev/null \
                            -o reconnect \
                            -o ServerAliveInterval=15 \
                            -o ServerAliveCountMax=3 <<< "${config.localSshPassword}"
                        echo "MOUNT_SUCCESS:~/storage"
                    fi
                    
                    if ! mountpoint -q ~/sdcard 2>/dev/null; then
                        sshfs -p ${config.remoteTunnelPort} \
                            ${config.localSshUsername}@localhost:/ \
                            ~/sdcard \
                            -o password_stdin \
                            -o StrictHostKeyChecking=no \
                            -o UserKnownHostsFile=/dev/null \
                            -o reconnect \
                            -o ServerAliveInterval=15 \
                            -o ServerAliveCountMax=3 <<< "${config.localSshPassword}"
                        echo "MOUNT_SUCCESS:~/sdcard"
                    fi
                """.trimIndent()
                
                val channel = connection.session.openChannel("exec") as com.jcraft.jsch.ChannelExec
                channel.setCommand(mountCommands)
                channel.connect()
                
                val output = channel.inputStream.bufferedReader().readText()
                val errorOutput = channel.errStream.bufferedReader().readText()
                channel.disconnect()
                
                Log.d(TAG, "Mount output: $output")
                if (errorOutput.isNotEmpty()) {
                    Log.d(TAG, "Mount errors: $errorOutput")
                }
                
                output.lines().forEach { line ->
                    if (line.startsWith("MOUNT_SUCCESS:")) {
                        val path = line.substringAfter("MOUNT_SUCCESS:")
                        connection.mountedPaths.add(path)
                        Log.d(TAG, "Mounted: $path")
                    }
                }
                
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to mount storage", e)
                Result.failure(e)
            }
        }
    }
    
    
    /**
     */
    private fun generateConnectionId(params: ConnectionParams): String {
        return "ssh_${params.username}@${params.host}:${params.port}"
    }
    
    /**
     */
    private fun setupPortForwarding(session: Session, config: SSHConfig): Boolean {
        return try {
            Log.d(TAG, "Setting up port forwarding: localhost:${config.localForwardPort} -> remote:${config.remoteForwardPort}")
            session.setPortForwardingL(config.localForwardPort, "localhost", config.remoteForwardPort)
            Log.d(TAG, "Port forwarding established")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to setup port forwarding", e)
            false
        }
    }
    
    /**
     */
    private suspend fun setupReverseTunnel(session: Session, config: SSHConfig): Boolean {
        return try {
            val started = sshdServerManager.startServer(config)
            if (!started) {
                Log.w(TAG, "Failed to start SSHD server")
                return false
            }
            
            Log.d(TAG, "Setting up reverse tunnel: remote:${config.remoteTunnelPort} -> localhost:${config.localSshPort}")
            session.setPortForwardingR(config.remoteTunnelPort, "localhost", config.localSshPort)
            Log.d(TAG, "Reverse tunnel established")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to setup reverse tunnel", e)
            false
        }
    }
    
    /**
     */
    private fun teardownPortForwarding(connection: SSHConnection) {
        try {
            connection.session.delPortForwardingL(connection.config.localForwardPort)
            Log.d(TAG, "Port forwarding closed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to teardown port forwarding", e)
        }
    }
    
    /**
     */
    private fun teardownReverseTunnel(connection: SSHConnection) {
        try {
            connection.session.delPortForwardingR(connection.config.remoteTunnelPort)
            Log.d(TAG, "Reverse tunnel closed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to teardown reverse tunnel", e)
        }
    }
    
    /**
     * uninstallstorage
     */
    private fun unmountStorage(connection: SSHConnection) {
        if (connection.mountedPaths.isEmpty()) return
        
        try {
            Log.d(TAG, "Unmounting storage paths: ${connection.mountedPaths}")
            
            val unmountCommands = connection.mountedPaths.joinToString("\n") { path ->
                """
                if mountpoint -q $path 2>/dev/null; then
                    fusermount -u $path 2>/dev/null || umount $path 2>/dev/null || true
                    echo "UNMOUNT_SUCCESS:$path"
                fi
                """.trimIndent()
            }
            
            val channel = connection.session.openChannel("exec") as com.jcraft.jsch.ChannelExec
            channel.setCommand(unmountCommands)
            channel.connect()
            
            val output = channel.inputStream.bufferedReader().readText()
            channel.disconnect()
            
            Log.d(TAG, "Unmount output: $output")
            connection.mountedPaths.clear()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unmount storage", e)
        }
    }
}
