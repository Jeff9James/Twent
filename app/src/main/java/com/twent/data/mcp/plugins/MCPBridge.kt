package com.twent.data.mcp.plugins

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.util.OperitPaths
import com.twent.core.tools.system.Terminal
import com.twent.core.tools.AIToolHandler
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import com.twent.services.WebhookService
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket
import java.util.UUID

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import com.twent.data.mcp.MCPLocalServer

/**
 * - unregister: cancelregisterMCPservice
 */
class MCPBridge private constructor(private val context: Context) {
    companion object {
        private const val TAG = "MCPBridge"
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val BRIDGE_PORT = 8752  // remotebridgelistenport
        private const val CLIENT_PORT = 8751  // Androidport（SSH）
        private const val TERMUX_BRIDGE_PATH = "~/bridge"
        private const val START_COMMAND_THROTTLE_MS = 4000L
        private const val COMMAND_CONNECTION_KEEP_MS = 3500L
        private const val DETECT_PORT_CACHE_MS = 3500L
        private var appContext: Context? = null

        private val startBridgeMutex = Mutex()

        private val commandConnectionMutex = Mutex()
        private val commandConnectionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var commandSocket: Socket? = null

        @Volatile
        private var commandWriter: PrintWriter? = null

        @Volatile
        private var commandReader: BufferedReader? = null

        @Volatile
        private var commandHost: String? = null

        @Volatile
        private var commandPort: Int? = null

        @Volatile
        private var commandLastUsedAtMs: Long = 0L

        @Volatile
        private var commandCloseJob: Job? = null

        private val detectPortMutex = Mutex()

        @Volatile
        private var cachedDetectedPort: Int? = null

        @Volatile
        private var cachedDetectedPortAtMs: Long = 0L

        @Volatile
        private var startBridgeDeferred: CompletableDeferred<Boolean>? = null

        @Volatile
        private var lastStartCommandAtMs: Long = 0L
        
        @Volatile
        private var INSTANCE: MCPBridge? = null
        
        fun getInstance(context: Context): MCPBridge {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MCPBridge(context.applicationContext).also { 
                    INSTANCE = it
                    appContext = context.applicationContext
                }
            }
        }
        
        /**
         */
        private suspend fun detectPort(): Int = withContext(Dispatchers.IO) {
            val nowMs = System.currentTimeMillis()
            val cached = cachedDetectedPort
            if (cached != null && nowMs - cachedDetectedPortAtMs <= DETECT_PORT_CACHE_MS) {
                return@withContext cached
            }

            return@withContext detectPortMutex.withLock {
                val lockNowMs = System.currentTimeMillis()
                val lockCached = cachedDetectedPort
                if (lockCached != null && lockNowMs - cachedDetectedPortAtMs <= DETECT_PORT_CACHE_MS) {
                    return@withLock lockCached
                }

                val detectedPort =
                    if (isPortAvailable(DEFAULT_HOST, BRIDGE_PORT)) {
                        AppLogger.d(TAG, "tolocalenvironment，usingport $BRIDGE_PORT")
                        BRIDGE_PORT
                    } else {
                        AppLogger.d(TAG, "localfailed，SSHport $CLIENT_PORT")
                        CLIENT_PORT
                    }

                cachedDetectedPort = detectedPort
                cachedDetectedPortAtMs = lockNowMs
                return@withLock detectedPort
            }
        }
        
        /**
         */
        private fun isPortAvailable(host: String, port: Int): Boolean {
            var socket: Socket? = null
            return try {
                socket = Socket()
                socket.reuseAddress = true
                socket.connect(java.net.InetSocketAddress(host, port), 500) // 500msfast
                socket.isConnected
            } catch (e: Exception) {
                false // silentfailed，notlog
            } finally {
                try {
                    socket?.close()
                } catch (e: Exception) {
                }
            }
        }

        private fun closeCommandConnectionLocked() {
            try { commandWriter?.close() } catch (e: Exception) { }
            try { commandReader?.close() } catch (e: Exception) { }
            try { commandSocket?.close() } catch (e: Exception) { }
            commandWriter = null
            commandReader = null
            commandSocket = null
            commandHost = null
            commandPort = null
            commandLastUsedAtMs = 0L
            commandCloseJob?.cancel()
            commandCloseJob = null
        }

        private fun isCommandSocketReusable(host: String, port: Int, nowMs: Long): Boolean {
            val socket = commandSocket ?: return false
            val writer = commandWriter ?: return false
            val reader = commandReader ?: return false
            if (commandHost != host) return false
            if (commandPort != port) return false
            if (nowMs - commandLastUsedAtMs > COMMAND_CONNECTION_KEEP_MS) return false
            if (!socket.isConnected) return false
            if (socket.isClosed) return false
            if (socket.isInputShutdown || socket.isOutputShutdown) return false
            if (writer.checkError()) return false
            return true
        }

        private fun scheduleCommandConnectionCloseLocked() {
            commandCloseJob?.cancel()
            val expectedLastUsed = commandLastUsedAtMs
            commandCloseJob = commandConnectionScope.launch {
                delay(COMMAND_CONNECTION_KEEP_MS)
                commandConnectionMutex.withLock {
                    if (commandLastUsedAtMs == expectedLastUsed &&
                        System.currentTimeMillis() - commandLastUsedAtMs >= COMMAND_CONNECTION_KEEP_MS
                    ) {
                        closeCommandConnectionLocked()
                    }
                }
            }
        }

        suspend fun deployBridge(context: Context, sessionId: String? = null): Boolean {
            appContext = context.applicationContext
            return withContext(Dispatchers.IO) {
                try {
                    val publicBridgeDir = OperitPaths.bridgeDir()

                    val inputStream = context.assets.open("bridge/index.js")
                    val indexJsContent = inputStream.bufferedReader().use { it.readText() }
                    val outputFile = File(publicBridgeDir, "index.js")
                    outputFile.writeText(indexJsContent)
                    inputStream.close()

                    val spawnHelperInputStream = context.assets.open("bridge/spawn-helper.js")
                    val spawnHelperJsContent = spawnHelperInputStream.bufferedReader().use { it.readText() }
                    val spawnHelperOutputFile = File(publicBridgeDir, "spawn-helper.js")
                    spawnHelperOutputFile.writeText(spawnHelperJsContent)
                    spawnHelperInputStream.close()

                    AppLogger.d(TAG, "filealreadycopytodirectory: ${publicBridgeDir.absolutePath}")

                    val terminal = Terminal.getInstance(context)
                    
                    if (!terminal.isConnected()) {
                        val connected = terminal.initialize()
                        if (!connected) {
                            AppLogger.e(TAG, "nonetoservice")
                            return@withContext false
                        }
                    }

                    val actualSessionId = sessionId ?: run {
                        val newSessionId = terminal.createSession("mcp-bridge-deploy")
                        if (newSessionId == null) {
                            AppLogger.e(TAG, "nonecreatesessionorsessioninitializetimeout")
                            return@withContext false
                        }
                        newSessionId
                    }

                    val sdcardBridgePath = OperitPaths.bridgePathSdcard()
                    
                    // get AIToolHandler instance
                    val toolHandler = AIToolHandler.getInstance(context)
                    
                    val mkdirCommand = "mkdir -p $TERMUX_BRIDGE_PATH"
                    terminal.executeCommand(actualSessionId, mkdirCommand)
                    delay(100) // waitdirectorycreate
                    
                    val filesToCopy = listOf("index.js", "spawn-helper.js")
                    
                    for (fileName in filesToCopy) {
                        val copyTool = AITool(
                            name = "copy_file",
                            parameters = listOf(
                                ToolParameter("source", "$sdcardBridgePath/$fileName"),
                                ToolParameter("destination", "$TERMUX_BRIDGE_PATH/$fileName"),
                                ToolParameter("source_environment", "android"),
                                ToolParameter("dest_environment", "linux"),
                                ToolParameter("recursive", "false")
                            )
                        )
                        
                        val result = toolHandler.executeTool(copyTool)
                        if (!result.success) {
                            AppLogger.e(TAG, "copyfile $fileName failed: ${result.error}")
                            return@withContext false
                        }
                        AppLogger.d(TAG, "successcopyfile: $fileName")
                    }
                    

                    AppLogger.d(TAG, "successdeployto")
                    return@withContext true
                } catch (e: Exception) {
                    AppLogger.e(TAG, "deployexception", e)
                    return@withContext false
                }
            }
        }

        suspend fun startBridge(
                context: Context? = null,
                port: Int = BRIDGE_PORT,
                mcpCommand: String? = null,
                mcpArgs: List<String>? = null,
                sessionId: String? = null
        ): Boolean =
                withContext(Dispatchers.IO) {
                    val ctx = context ?: appContext
                    if (ctx == null) {
                        AppLogger.e(TAG, "availablecontext，nonecommand")
                        return@withContext false
                    }

                    var isLeader = false
                    val deferred = startBridgeMutex.withLock {
                        val inFlight = startBridgeDeferred
                        if (inFlight != null && !inFlight.isCompleted) {
                            inFlight
                        } else {
                            val newDeferred = CompletableDeferred<Boolean>()
                            startBridgeDeferred = newDeferred
                            isLeader = true
                            newDeferred
                        }
                    }

                    if (!isLeader) {
                        return@withContext deferred.await()
                    }

                    try {
                        val listResult = getInstance(ctx).listMcpServices()
                        if (listResult != null && listResult.optBoolean("success", false)) {
                            AppLogger.d(TAG, "alreadyviain，noneneednewstart")
                            deferred.complete(true)
                            return@withContext true
                        }

                        val terminal = Terminal.getInstance(ctx)
                        
                        if (!terminal.isConnected()) {
                            val connected = terminal.initialize()
                            if (!connected) {
                                AppLogger.e(TAG, "nonetoservice")
                                deferred.complete(false)
                                return@withContext false
                            }
                        }

                        val actualSessionId = sessionId ?: run {
                            val newSessionId = terminal.createSession("mcp-bridge-daemon")
                            if (newSessionId == null) {
                                AppLogger.e(TAG, "nonecreatesessionorsessioninitializetimeout")
                                deferred.complete(false)
                                return@withContext false
                            }
                            newSessionId
                        }

                        val command = StringBuilder("cd $TERMUX_BRIDGE_PATH && node index.js $port")
                        if (mcpCommand != null) {
                            command.append(" $mcpCommand")
                            if (mcpArgs != null && mcpArgs.isNotEmpty()) {
                                command.append(" ${mcpArgs.joinToString(" ")}")
                            }
                        }
                        command.append(" &")

                        val now = System.currentTimeMillis()
                        val shouldSendStartCommand = startBridgeMutex.withLock {
                            val last = lastStartCommandAtMs
                            if (now - last < START_COMMAND_THROTTLE_MS) {
                                false
                            } else {
                                lastStartCommandAtMs = now
                                true
                            }
                        }

                        if (shouldSendStartCommand) {
                            AppLogger.d(TAG, "sendstartcommand: $command")
                            AppLogger.d(TAG, "intostart...")
                            terminal.executeCommand(actualSessionId, command.toString())
                        } else {
                            AppLogger.w(TAG, "startcommandsendthroughat，skipnextsend")
                        }

                        AppLogger.d(TAG, "waitstart...")
                        delay(2000)

                        var isRunning = false
                        for (i in 1..3) {
                            val checkResult = getInstance(ctx).listMcpServices()
                            if (checkResult != null && checkResult.optBoolean("success", false)) {
                                AppLogger.d(TAG, "successstart，listresponse: $checkResult")
                                isRunning = true
                                break
                            }
                            AppLogger.d(TAG, "${i}nextfailed，wait1backretry")
                            delay(1000)
                        }

                        if (!isRunning) {
                            AppLogger.e(TAG, "cancannotsuccessstart。checksession 'mcp-bridge-daemon' output。")
                        }

                        deferred.complete(isRunning)
                        return@withContext isRunning
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "startexception", e)
                        deferred.complete(false)
                        return@withContext false
                    } finally {
                        startBridgeMutex.withLock {
                            if (startBridgeDeferred === deferred) {
                                startBridgeDeferred = null
                            }
                        }
                    }
                }

        suspend fun reset(context: Context? = null): JSONObject? =
                withContext(Dispatchers.IO) {
                    try {
                        AppLogger.d(TAG, " - offserviceclearnullregister...")
                        val ctx = context ?: appContext
                        if (ctx == null) {
                            AppLogger.e(TAG, "Cannot reset bridge: context is null")
                            return@withContext null
                        }
                        val response = sendCommand(ctx, MCPBridgeClient.buildResetCommand())
                        if (response?.optBoolean("success", false) == true) {
                            AppLogger.i(TAG, "success")
                        } else {
                            AppLogger.w(TAG, "failed")
                        }
                        return@withContext response
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "exception", e)
                        return@withContext null
                    }
                }

        suspend fun sendCommand(
            command: JSONObject,
            host: String = DEFAULT_HOST,
            port: Int? = null
        ): JSONObject? {
            val ctx = appContext
            if (ctx == null) {
                AppLogger.e(TAG, "Cannot send command: appContext is null")
                return null
            }
            return sendCommand(ctx, command, host, port)
        }

        suspend fun sendCommand(
                context: Context,
                command: JSONObject,
                host: String = DEFAULT_HOST,
                port: Int? = null
        ): JSONObject? =
                withContext(Dispatchers.IO) {
                    try {
                        val actualPort = port ?: detectPort()
                        val nowMs = System.currentTimeMillis()
                        
                        // Extract command details for better logging
                        val cmdType = command.optString("command", "unknown")
                        val cmdId = command.optString("id", "no-id")
                        val params = command.optJSONObject("params")

                        // Enhanced logging with special handling for commands with service names
                        val serviceName = params?.optString("name")
                        val logMessage =
                                if (serviceName != null && serviceName.isNotEmpty()) {
                                    "${context.getString(R.string.mcp_send_command)}[$cmdId]: $cmdType ${context.getString(R.string.mcp_service_label)}: $serviceName ${context.getString(R.string.mcp_other_params)}: ${params.toString()}"
                                } else {
                                    "${context.getString(R.string.mcp_send_command)}[$cmdId]: $cmdType ${if (params != null) "parameters: $params" else ""}"
                                }

                        AppLogger.d(TAG, logMessage)

                        return@withContext commandConnectionMutex.withLock {
                            val canReuse = isCommandSocketReusable(host, actualPort, nowMs)
                            if (!canReuse) {
                                closeCommandConnectionLocked()

                                val newSocket = Socket()
                                newSocket.reuseAddress = true
                                newSocket.soTimeout = 180000
                                newSocket.connect(
                                    java.net.InetSocketAddress(host, actualPort),
                                    5000
                                )

                                commandSocket = newSocket
                                commandWriter = PrintWriter(newSocket.getOutputStream(), true)
                                commandReader = BufferedReader(InputStreamReader(newSocket.getInputStream()))
                                commandHost = host
                                commandPort = actualPort
                            }

                            commandLastUsedAtMs = nowMs
                            scheduleCommandConnectionCloseLocked()

                            val writer = commandWriter
                            val reader = commandReader
                            if (writer == null || reader == null) {
                                closeCommandConnectionLocked()
                                return@withLock null
                            }

                            try {
                                writer.println(command.toString())
                                writer.flush()

                                val response = reader.readLine()
                                if (response != null) {
                                    try {
                                        val jsonResponse = JSONObject(response)
                                        val success = jsonResponse.optBoolean("success", false)
                                        val result = jsonResponse.optJSONObject("result")
                                        val error = jsonResponse.optJSONObject("error")

                                        AppLogger.d(TAG, "command[$cmdId: $cmdType]originalJSONresponse: $response")

                                        val responseLog = StringBuilder()
                                        responseLog.append("${context.getString(R.string.mcp_send_command)}[$cmdId: $cmdType")
                                        if (serviceName != null) responseLog.append(" ${context.getString(R.string.mcp_service_label)}: $serviceName")
                                        responseLog.append("]${context.getString(R.string.mcp_command_response)}: ${if (success) context.getString(R.string.mcp_success) else context.getString(R.string.mcp_failed)} ")

                                        if (result != null) {
                                            if (cmdType == "listtools" && result.has("tools")) {
                                                val tools = result.optJSONArray("tools")
                                                val toolCount = tools?.length() ?: 0
                                                responseLog.append(context.getString(R.string.mcp_tools_count, toolCount))
                                                if (toolCount > 0) {
                                                    responseLog.append(" [")
                                                    for (i in 0 until toolCount) {
                                                        val tool = tools?.optJSONObject(i)
                                                        val toolName = tool?.optString("name", context.getString(R.string.mcp_unnamed_tool))
                                                        if (i > 0) responseLog.append(", ")
                                                        responseLog.append(toolName)
                                                        if (i >= 2 && toolCount > 3) {
                                                            responseLog.append("... (${context.getString(R.string.mcp_tools_total, toolCount)})")
                                                            break
                                                        }
                                                    }
                                                    responseLog.append("]")
                                                }
                                            } else {
                                                responseLog.append("${context.getString(R.string.mcp_result)}: $result")
                                            }
                                        }

                                        if (error != null) responseLog.append(" ${context.getString(R.string.mcp_error)}: $error")

                                        AppLogger.d(TAG, responseLog.toString())

                                        commandLastUsedAtMs = System.currentTimeMillis()
                                        scheduleCommandConnectionCloseLocked()

                                        return@withLock jsonResponse
                                    } catch (e: Exception) {
                                        AppLogger.e(TAG, "parseresponsefailed: $response", e)
                                        closeCommandConnectionLocked()
                                        return@withLock null
                                    }
                                } else {
                                    AppLogger.e(TAG, "command[$cmdId: $cmdType]toresponse")
                                    closeCommandConnectionLocked()
                                    return@withLock null
                                }
                            } catch (e: Exception) {
                                val errorCmdType = command.optString("command", "unknown")
                                AppLogger.e(TAG, "sendcommandfailed[$errorCmdType]: ${e.message}")
                                closeCommandConnectionLocked()
                                return@withLock null
                            }
                        }
                    } catch (e: Exception) {
                        val cmdType = command.optString("command", "unknown")
                        AppLogger.e(TAG, "sendcommandfailed[$cmdType]: ${e.message}")
                        return@withContext null
                    }
                }
    }

    suspend fun registerMcpService(
        name: String,
        command: String,
        args: List<String> = emptyList(),
        description: String? = null,
        env: Map<String, String> = emptyMap(),
        cwd: String? = null
    ): JSONObject? {
        return sendCommand(
            MCPBridgeClient.buildRegisterLocalCommand(
                name = name,
                command = command,
                args = args,
                description = description,
                env = env,
                cwd = cwd
            )
        )
    }

    // Overload for remote services
    suspend fun registerMcpService(
        name: String,
        type: String,
        endpoint: String,
        connectionType: String? = null,
        description: String? = null,
        bearerToken: String? = null,
        headers: Map<String, String>? = null,
        env: Map<String, String>? = null,
        oauthConfig: MCPLocalServer.OAuthConfig? = null
    ): JSONObject? {
        return sendCommand(
            MCPBridgeClient.buildRegisterRemoteCommand(
                name = name,
                type = type,
                endpoint = endpoint,
                connectionType = connectionType,
                description = description,
                bearerToken = bearerToken,
                headers = headers,
                env = env,
                oauthConfig = oauthConfig
            )
        )
    }

    // cancelregisterMCPservice
    suspend fun unregisterMcpService(name: String): JSONObject? {
        val result = sendCommand(MCPBridgeClient.buildUnregisterCommand(name))
        // Send webhook notification for MCP server stop
        try {
            val webhookService = WebhookService.getInstance(context)
            webhookService.sendMcpServerStop(name, name)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error sending webhook for MCP server stop", e)
        }
        return result
    }

    suspend fun listMcpServices(serviceName: String? = null): JSONObject? {
        return sendCommand(MCPBridgeClient.buildListServicesCommand(serviceName))
    }

    // startMCPservice
    suspend fun spawnMcpService(
        name: String? = null,
        command: String? = null,
        args: List<String>? = null,
        env: Map<String, String>? = null,
        cwd: String? = null,
        timeoutMs: Long? = null
    ): JSONObject? {
        return sendCommand(
            MCPBridgeClient.buildSpawnCommand(
                name = name,
                command = command,
                args = args,
                env = env,
                cwd = cwd,
                timeoutMs = timeoutMs
            )
        )
    }

    suspend fun unspawnMcpService(name: String): JSONObject? {
        return sendCommand(MCPBridgeClient.buildUnspawnCommand(name))
    }

    // gettoollist
    suspend fun listTools(serviceName: String? = null): JSONObject? {
        AppLogger.d(TAG, "gettoollist${if (serviceName != null) " service: $serviceName" else " (defaultservice)"}")
        return sendCommand(MCPBridgeClient.buildListToolsCommand(serviceName))
    }

    suspend fun cacheTools(serviceName: String, tools: List<JSONObject>): JSONObject? {
        AppLogger.d(TAG, "cachetoollisttobridge service: $serviceName tool: ${tools.size}")
        return sendCommand(MCPBridgeClient.buildCacheToolsCommand(serviceName, tools))
    }

    suspend fun callTool(method: String, params: JSONObject): JSONObject? {
        return sendCommand(MCPBridgeClient.buildToolCallCommand(name = null, method = method, params = params))
    }

    suspend fun toolcall(method: String, params: Map<String, Any>): JSONObject? {
        val paramsJson = JSONObject()
        params.forEach { (key, value) -> paramsJson.put(key, value) }
        return callTool(method, paramsJson)
    }

    /**
     *
     */
    suspend fun getServiceStatus(serviceName: String): JSONObject? =
        withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG, "service $serviceName state")
                return@withContext listMcpServices(serviceName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "servicestatewhenoutwrong: ${e.message}")
                return@withContext null
            }
        }

    suspend fun getServiceLogs(serviceName: String): JSONObject? {
        return sendCommand(MCPBridgeClient.buildLogsCommand(serviceName))
    }

    /**
     *
     */
    suspend fun resetBridge(): JSONObject? =
        withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG, "start，offserviceclearnullregister...")
                val response = sendCommand(MCPBridgeClient.buildResetCommand())

                if (response?.optBoolean("success", false) == true) {
                    AppLogger.i(TAG, "success")
                    return@withContext response
                } else {
                    AppLogger.w(TAG, "failed")
                    return@withContext null
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "whenoutwrong: ${e.message}")
                return@withContext null
            }
        }
}
