package com.twent.terminal.provider.type

import com.twent.terminal.Pty
import com.twent.terminal.TerminalSession
import com.twent.terminal.provider.filesystem.FileSystemProvider

/**
 * 
 */
interface TerminalProvider {
    
    /**
     * yesnoconnected/available
     */
    suspend fun isConnected(): Boolean
    
    /**
     */
    suspend fun connect(): Result<Unit>
    
    /**
     */
    suspend fun disconnect()
    
    /**
     * 
     * @param sessionId sessionID
     */
    suspend fun startSession(sessionId: String): Result<Pair<TerminalSession, Pty>>
    
    /**
     * 
     * @param sessionId sessionID
     */
    suspend fun closeSession(sessionId: String)
    
    /**
     * getfilesystemprovider
     * 
     */
    fun getFileSystemProvider(): FileSystemProvider
    
    /**
     * 
     */
    suspend fun getWorkingDirectory(): String
    
    /**
     * getenvironmentvariables
     * 
     * @return environmentvariablesmap
     */
    fun getEnvironment(): Map<String, String>
}

/**
 */
enum class TerminalType {
    /**
     */
    LOCAL,
    
    /**
     */
    SSH,
    
    /**
     */
    ADB
}

