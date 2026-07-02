package com.twent.terminal.utils

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.ftplet.Authority
import org.apache.ftpserver.ftplet.UserManager
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.listener.nio.NioListener
import org.apache.ftpserver.usermanager.PropertiesUserManagerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.apache.ftpserver.DataConnectionConfigurationFactory
import java.io.File
import java.net.NetworkInterface
import java.util.*

class FtpServerManager private constructor(private val context: Context) {
    
    companion object {
        private const val TAG = "FtpServerManager"
        private const val FTP_PORT = 2127
        private const val FTP_USERNAME = "ubuntu"
        private const val FTP_PASSWORD = "ubuntu123"
        
        @Volatile
        private var instance: FtpServerManager? = null
        
        fun getInstance(context: Context): FtpServerManager {
            return instance ?: synchronized(this) {
                instance ?: FtpServerManager(context.applicationContext).also { instance = it }
            }
        }
    }
    
    private var ftpServer: FtpServer? = null
    private val filesDir = context.filesDir
    private val usrDir = File(filesDir, "usr")
    
    private fun getUbuntuRootPath(): String {
        val prootDistroPath = File(usrDir, "var/lib/proot-distro")
        val ubuntuPath = File(prootDistroPath, "installed-rootfs/ubuntu")
        return ubuntuPath.absolutePath
    }
    
    suspend fun startFtpServer(): Boolean = withContext(Dispatchers.IO) {
        try {
            if (ftpServer?.isStopped == false) {
                Log.w(TAG, "FTPservicealreadyin")
                return@withContext true
            }
            
            val ubuntuRootPath = getUbuntuRootPath()
            val ubuntuRoot = File(ubuntuRootPath)
            
            if (!ubuntuRoot.exists()) {
                Log.e(TAG, "Ubuntuenvironmentnotinitialize，nonestartFTPservice")
                return@withContext false
            }
            
            val serverFactory = FtpServerFactory()
            val listenerFactory = ListenerFactory()
            
            // settingslistenport
            listenerFactory.port = FTP_PORT

            val dataConnectionConfigFactory = DataConnectionConfigurationFactory()
            dataConnectionConfigFactory.setPassivePorts("2128-2136")
            dataConnectionConfigFactory.setPassiveExternalAddress(getLocalIpAddress())
            listenerFactory.setDataConnectionConfiguration(dataConnectionConfigFactory.createDataConnectionConfiguration())

            // configurationlistener
            serverFactory.addListener("default", listenerFactory.createListener())
            
            // createusermanager
            val userManagerFactory = PropertiesUserManagerFactory()
            val userManager = userManagerFactory.createUserManager()
            
            // createuser
            val user = BaseUser().apply {
                name = FTP_USERNAME
                password = FTP_PASSWORD
                homeDirectory = ubuntuRootPath
                authorities = listOf<Authority>(WritePermission())
            }
            
            userManager.save(user)
            serverFactory.userManager = userManager
            
            ftpServer = serverFactory.createServer()
            ftpServer?.start()
            
            Log.i(TAG, "FTPservicealreadystart")
            Log.i(TAG, "serviceaddress: ${getLocalIpAddress()}:$FTP_PORT")
            Log.i(TAG, "username: $FTP_USERNAME")
            Log.i(TAG, "password: $FTP_PASSWORD")
            Log.i(TAG, "directory: $ubuntuRootPath")
            
            true
        } catch (e: Exception) {
            Log.e(TAG, "startFTPservicefailed", e)
            false
        }
    }
    
    suspend fun stopFtpServer(): Boolean = withContext(Dispatchers.IO) {
        try {
            ftpServer?.stop()
            ftpServer = null
            Log.i(TAG, "FTPservicealreadystop")
            true
        } catch (e: Exception) {
            Log.e(TAG, "stopFTPservicefailed", e)
            false
        }
    }
    
    fun isFtpServerRunning(): Boolean {
        return ftpServer?.isStopped == false
    }
    
    fun getFtpServerInfo(): String {
        return if (isFtpServerRunning()) {
            context.getString(
                com.twent.terminal.R.string.ftp_server_running_info,
                getLocalIpAddress(),
                FTP_PORT.toString(),
                FTP_USERNAME,
                FTP_PASSWORD
            )
        } else {
            context.getString(com.twent.terminal.R.string.ftp_server_not_running)
        }
    }
    
    private fun getLocalIpAddress(): String {
        return "127.0.0.1"
    }
} 