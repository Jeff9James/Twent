package com.twent.core.tools.system

import android.content.Context
import android.os.Build
import com.twent.util.AppLogger
import androidx.annotation.RequiresApi
import com.twent.terminal.CommandExecutionEvent
import com.twent.terminal.SessionDirectoryEvent
import com.twent.terminal.TerminalManager
import com.twent.terminal.data.CommandHistoryItem
import com.twent.terminal.data.TerminalState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect

/**
 */
@RequiresApi(Build.VERSION_CODES.O)
class Terminal private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: Terminal? = null

        fun getInstance(context: Context): Terminal {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Terminal(context.applicationContext).also { INSTANCE = it }
            }
        }

        private const val TAG = "Terminal"
    }

    private val terminalManager = TerminalManager.getInstance(context)
    private val scope = CoroutineScope(Dispatchers.Main)

    val commandEvents: SharedFlow<CommandExecutionEvent> = terminalManager.commandExecutionEvents
    val directoryEvents: SharedFlow<SessionDirectoryEvent> = terminalManager.directoryChangeEvents
    val terminalState: StateFlow<TerminalState> = terminalManager.terminalState
    val sessions = terminalManager.sessions
    val currentSessionId = terminalManager.currentSessionId
    val currentDirectory = terminalManager.currentDirectory
    val isInteractiveMode = terminalManager.isInteractiveMode
    val interactivePrompt = terminalManager.interactivePrompt
    val isFullscreen = terminalManager.isFullscreen

    /**
     */
    suspend fun initialize(): Boolean {
        return terminalManager.initializeEnvironment()
    }

    /**
     */
    fun destroy() {
        terminalManager.cleanup()
    }

    /**
     */
    suspend fun createSession(title: String? = null): String {
        AppLogger.d(TAG, "Creating new terminal session and waiting for initialization")
        val newSession = terminalManager.createNewSession(title)
        AppLogger.d(TAG, "Session ${newSession.id} initialized successfully")
        return newSession.id
    }
    
    /**
     */
    suspend fun createSessionAndWait(title: String? = null): String? {
        return try {
            createSession(title)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Session creation failed", e)
            null
        }
    }
    
    /**
     */
    fun switchToSession(sessionId: String) {
        terminalManager.switchToSession(sessionId)
    }

    /**
     */
    fun closeSession(sessionId: String) {
        terminalManager.closeSession(sessionId)
    }

    /**
     */
    suspend fun executeCommand(sessionId: String, command: String): String? {
        val deferred = CompletableDeferred<String>()
        val output = StringBuilder()
        
        val commandId = java.util.UUID.randomUUID().toString()
        
        val collectorReady = CompletableDeferred<Unit>()
        
        val job = scope.launch {
            commandEvents
                .filter { it.sessionId == sessionId && it.commandId == commandId }
                .onStart { collectorReady.complete(Unit) } // out，already
                .collect { event ->
                    output.append(event.outputChunk)
                    if (event.isCompleted) {
                        deferred.complete(output.toString())
                    }
                }
        }

        collectorReady.await()
        
        terminalManager.sendCommandToSession(sessionId, command, commandId)

        val result = deferred.await()
        
        job.cancel()
        
        return result
    }

    /**
     */
    fun executeCommandFlow(sessionId: String, command: String): Flow<CommandExecutionEvent> {
        return channelFlow {
            val commandId = terminalManager.sendCommandToSession(sessionId, command)
            commandEvents
                .filter { it.sessionId == sessionId && it.commandId == commandId }
                .transformWhile { event ->
                    emit(event)
                    !event.isCompleted
                }
                .collect { sentEvent ->
                    send(sentEvent)
                }
        }
    }
    
    /**
     */
    fun sendInput(sessionId: String, input: String) {
        terminalManager.switchToSession(sessionId)
        terminalManager.sendInput(input)
    }

    /**
     */
    fun sendInterruptSignal(sessionId: String) {
        terminalManager.switchToSession(sessionId)
        terminalManager.sendInterruptSignal()
    }

    /**
     */
    fun isConnected(): Boolean {
        return true
    }
} 