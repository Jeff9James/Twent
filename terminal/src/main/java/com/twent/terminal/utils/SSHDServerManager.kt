package com.twent.terminal.utils

import android.content.Context
import android.util.Log
import com.twent.terminal.data.SSHConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.nio.file.Paths
import java.security.Security

/**
 * 
 */
class SSHDServerManager private constructor(private val context: Context) {
    
    companion object {
        private const val TAG = "SSHDServerManager"
        
        @Volatile
        private var instance: SSHDServerManager? = null
        
        fun getInstance(context: Context): SSHDServerManager {
            return instance ?: synchronized(this) {
                instance ?: SSHDServerManager(context.applicationContext).also { 
                    instance = it
                    initializeForAndroid(context.applicationContext)
                }
            }
        }
        
        /**
         * Initialize system properties and security providers for Android compatibility
         */
        private fun initializeForAndroid(context: Context) {
            // Set system properties for Android compatibility
            // SSHD tries to access user.home which doesn't exist on Android
            System.setProperty("user.home", context.filesDir.absolutePath)
            System.setProperty("user.dir", context.filesDir.absolutePath)
            
            // Register BouncyCastle provider to avoid JMX issues on Android
            // see: https://issues.apache.org/jira/browse/SSHD-1236
            Security.removeProvider("BC")
            Security.addProvider(BouncyCastleProvider())
        }
    }
    
    private var sshServer: SshServer? = null
    private var currentConfig: SSHConfig? = null
    
    /**
     * 
     * @return yesnosuccessstart
     */
    suspend fun startServer(sshConfig: SSHConfig): Boolean = withContext(Dispatchers.IO) {
        try {
            if (sshServer?.isStarted == true) {
                Log.w(TAG, "SSHDservicealreadyin")
                return@withContext true
            }
            
            val sshDir = File(context.filesDir, ".ssh")
            if (!sshDir.exists()) {
                sshDir.mkdirs()
            }
            
            val server = SshServer.setUpDefaultServer()
            
            // configurationport
            server.port = sshConfig.localSshPort
            Log.d(TAG, "Setting SSHD port to: ${sshConfig.localSshPort}")
            
            val hostKeyPath = File(context.filesDir, "hostkey.ser")
            server.keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyPath.toPath())
            
            // configurationpasswordauthenticate
            server.passwordAuthenticator = PasswordAuthenticator { username, password, session ->
                val authenticated = username == sshConfig.localSshUsername && 
                                  password == sshConfig.localSshPassword
                Log.d(TAG, "Authentication attempt - username: $username, success: $authenticated")
                authenticated
            }
            
            server.subsystemFactories = listOf(SftpSubsystemFactory())
            
            val sdcardPath = Paths.get("/storage/emulated/0")
            server.fileSystemFactory = VirtualFileSystemFactory(sdcardPath)
            
            server.start()
            sshServer = server
            currentConfig = sshConfig
            
            Log.i(TAG, "SSHDservicealreadystart")
            Log.i(TAG, "port: ${sshConfig.localSshPort}")
            Log.i(TAG, "username: ${sshConfig.localSshUsername}")
            Log.i(TAG, "directory: /storage/emulated/0 (/sdcard)")
            
            true
        } catch (e: Exception) {
            Log.e(TAG, "startSSHDservicefailed", e)
            false
        }
    }
    
    /**
     * 
     * @return yesnosuccessstop
     */
    suspend fun stopServer(): Boolean = withContext(Dispatchers.IO) {
        try {
            sshServer?.stop()
            sshServer = null
            currentConfig = null
            Log.i(TAG, "SSHDservicealreadystop")
            true
        } catch (e: Exception) {
            Log.e(TAG, "stopSSHDservicefailed", e)
            false
        }
    }
    
    /**
     * 
     */
    fun isServerRunning(): Boolean {
        return sshServer?.isStarted == true
    }
    
    /**
     * 
     */
    fun getServerInfo(): String {
        return if (isServerRunning() && currentConfig != null) {
            """
            SSHDservicemedium
            port: ${currentConfig!!.localSshPort}
            username: ${currentConfig!!.localSshUsername}
            directory: /storage/emulated/0 (/sdcard)
            """.trimIndent()
        } else {
            "SSHDservicenot"
        }
    }
}

