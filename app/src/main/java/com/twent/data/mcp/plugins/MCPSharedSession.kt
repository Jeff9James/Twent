package com.twent.data.mcp.plugins

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.system.Terminal
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 
 */
object MCPSharedSession {
    
    private const val TAG = "MCPSharedSession"
    private const val SESSION_NAME = "mcp-shared"
    
    @Volatile
    private var sharedSessionId: String? = null
    private val mutex = Mutex()
    
    /**
     * 
     * @param context Androidcontext
     * @return sessionID，ifcreatefailedbacknull
     */
    suspend fun getOrCreateSharedSession(context: Context): String? {
        sharedSessionId?.let { return it }
        
        return mutex.withLock {
            sharedSessionId?.let { return@withLock it }
            
            val terminal = Terminal.getInstance(context)
            if (!terminal.isConnected()) {
                if (!terminal.initialize()) {
                    AppLogger.e(TAG, "Failed to initialize Terminal")
                    return@withLock null
                }
            }
            
            val sessionId = terminal.createSession(SESSION_NAME)
            if (sessionId == null) {
                AppLogger.e(TAG, "Failed to create shared session or session initialization timeout")
            } else {
                AppLogger.d(TAG, "Created shared MCP session: $sessionId")
                sharedSessionId = sessionId
            }
            
            sessionId
        }
    }
    
    /**
     */
    fun getCurrentSessionId(): String? = sharedSessionId
    
    /**
     */
    suspend fun clearSession() {
        mutex.withLock {
            AppLogger.d(TAG, "Clearing shared session reference: $sharedSessionId")
            sharedSessionId = null
        }
    }
    
    /**
     */
    fun hasActiveSession(): Boolean = sharedSessionId != null
} 