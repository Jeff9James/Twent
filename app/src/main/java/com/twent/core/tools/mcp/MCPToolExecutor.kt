package com.twent.core.tools.mcp

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolExecutor
import com.twent.data.mcp.plugins.MCPBridgeClient
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.data.model.ToolValidationResult
import com.twent.data.preferences.ApiPreferences
import com.twent.util.ImagePoolManager
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/**
 *
 */
class MCPToolExecutor(private val context: Context, private val mcpManager: MCPManager) :
        ToolExecutor {
    companion object {
        private const val TAG = "MCPToolExecutor"
    }

    // ApiPreferences instance，used fordynamicgetconfiguration
    private val apiPreferences: ApiPreferences by lazy {
        ApiPreferences.getInstance(context)
    }

    private suspend fun truncateResult(result: String): String {
        val maxResultLength = apiPreferences.getMaxTextResultLength()
        
        if (result.length <= maxResultLength) {
            return result
        }
        val truncated = result.substring(0, maxResultLength)
        val remainingLength = result.length - maxResultLength
        return "$truncated\n\n[... Result too long, truncated $remainingLength characters. Recommend using file operations or pagination.]"
    }

    /**
     * 
     * 
     */
    private fun extractContentFromResult(resultData: JSONObject?): String {
        if (resultData == null) {
            return "{}"
        }

        val contentArray = resultData.optJSONArray("content")
        val contentText =
                if (contentArray != null && contentArray.length() > 0) {
                    val extractedText = StringBuilder()
                    for (i in 0 until contentArray.length()) {
                        val contentItem = contentArray.optJSONObject(i) ?: continue
                        val contentType = contentItem.optString("type", "text")

                        when (contentType) {
                            "text" -> {
                                val text = contentItem.optString("text", "")
                                val processedText =
                                        if (isJsonString(text)) {
                                            try {
                                                formatJson(text)
                                            } catch (e: Exception) {
                                                text
                                            }
                                        } else {
                                            text
                                        }
                                extractedText.append(processedText)
                            }
                            "image" -> {
                                val mimeType = contentItem.optString("mimeType", "image/png")
                                val data = contentItem.optString("data", "")
                                if (data.isNotEmpty()) {
                                    val imageId = ImagePoolManager.addImageFromBase64(data, mimeType)
                                    if (imageId != "error") {
                                        extractedText.append("<link type=\"image\" id=\"$imageId\"></link>")
                                    } else {
                                        val dataSize = data.length
                                        extractedText.append("[Image: $mimeType, Size: $dataSize bytes]")
                                    }
                                } else {
                                    extractedText.append("[Image: $mimeType, Size: 0 bytes]")
                                }
                            }
                            "resource" -> {
                                val resource = contentItem.optJSONObject("resource")
                                if (resource != null) {
                                    val uri = resource.optString("uri", "")
                                    val text = resource.optString("text")
                                    val mimeType = resource.optString("mimeType", "")
                                    val blob = resource.optString("blob", "")
                                    val data = if (blob.isNotEmpty()) blob else resource.optString("data", "")
                                    val isImage = mimeType.startsWith("image/") && data.isNotEmpty()
                                    if (isImage) {
                                        val finalMimeType = if (mimeType.isNotEmpty()) mimeType else "image/png"
                                        val imageId = ImagePoolManager.addImageFromBase64(data, finalMimeType)
                                        if (imageId != "error") {
                                            extractedText.append("<link type=\"image\" id=\"$imageId\"></link>")
                                        } else if (text != null && text.isNotEmpty()) {
                                            extractedText.append(text)
                                        } else {
                                            extractedText.append("[Resource: $uri]")
                                        }
                                    } else if (text != null && text.isNotEmpty()) {
                                        extractedText.append(text)
                                    } else {
                                        extractedText.append("[Resource: $uri]")
                                    }
                                }
                            }
                            else -> {
                                extractedText.append("[Unknown content type '$contentType': ${contentItem}]")
                            }
                        }

                        if (i < contentArray.length() - 1) {
                            extractedText.append("\n")
                        }
                    }
                    extractedText.toString()
                } else {
                    ""
                }

        val metadata = JSONObject()
        val keys = resultData.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "content") {
                metadata.put(key, resultData.get(key))
            }
        }

        val metadataText = if (metadata.length() > 0) metadata.toString() else ""

        return when {
            metadataText.isNotEmpty() && contentText.isNotEmpty() -> {
                "$metadataText\n\n$contentText"
            }
            metadataText.isNotEmpty() -> metadataText
            contentText.isNotEmpty() -> contentText
            else -> resultData.toString() // fallback to original data if both are empty
        }
    }

    /**
     * 
     * @return ifyes JSON back true
     */
    private fun isJsonString(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        
        val isJsonObject = trimmed.startsWith("{") && trimmed.endsWith("}")
        val isJsonArray = trimmed.startsWith("[") && trimmed.endsWith("]")
        
        if (!isJsonObject && !isJsonArray) return false
        
        return try {
            if (isJsonObject) {
                JSONObject(trimmed)
            } else {
                org.json.JSONArray(trimmed)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 
     * @param jsonString JSON string
     */
    private fun formatJson(jsonString: String): String {
        val trimmed = jsonString.trim()
        
        return try {
            if (trimmed.startsWith("{")) {
                // JSON object
                val jsonObject = JSONObject(trimmed)
                jsonObject.toString()
            } else if (trimmed.startsWith("[")) {
                // JSON array
                val jsonArray = org.json.JSONArray(trimmed)
                jsonArray.toString()
            } else {
                jsonString
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "JSON formatfailed: ${e.message}")
            jsonString
        }
    }

    override fun invoke(tool: AITool): ToolResult {
        // Handle two calling formats:
        // 1. Direct: tool.name = "server_name:tool_name" with params in tool.parameters
        // 2. Via mcp_tool: tool.name = "mcp_tool" with server, tool, params in tool.parameters
        
        val serverName: String
        val actualToolName: String
        val parameters: Map<String, Any>
        
        if (tool.name == "mcp_tool") {
            // Format 2: Called via mcp_tool with server, tool, params parameters
            val serverParam = tool.parameters.find { it.name == "server" }?.value
            val toolParam = tool.parameters.find { it.name == "tool" }?.value
            val paramsParam = tool.parameters.find { it.name == "params" }?.value
            
            if (serverParam.isNullOrBlank() || toolParam.isNullOrBlank()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Missing required parameters: 'server' and 'tool' are required for mcp_tool"
                )
            }
            
            serverName = serverParam
            actualToolName = toolParam
            
            // Parse params - treat as JSON string
            parameters = if (paramsParam.isNullOrBlank()) {
                emptyMap()
            } else {
                try {
                    val jsonObj = org.json.JSONObject(paramsParam)
                    val map = mutableMapOf<String, Any>()
                    jsonObj.keys().forEach { key -> map[key] = jsonObj.get(key) }
                    map
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to parse params as JSON: ${e.message}")
                    emptyMap()
                }
            }
        } else {
            // Format 1: Direct call with server_name:tool_name format
            val toolNameParts = tool.name.split(":")
            if (toolNameParts.size < 2) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Invalid MCP tool name format. Use 'server_name:tool_name' or call mcp_tool with server and tool parameters."
                )
            }
            
            serverName = toolNameParts[0]
            actualToolName = toolNameParts.subList(1, toolNameParts.size).joinToString(":")
            parameters = tool.parameters.associate { it.name to it.value }
        }

        val mcpClient = mcpManager.getOrCreateClient(serverName)
        if (mcpClient == null) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Cannot connect to MCP server: $serverName"
            )
        }

        // Check if service is active
        val isActive = kotlinx.coroutines.runBlocking { mcpClient.isActive() }
        if (!isActive) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error =
                            "MCP service '$serverName' is not running. Go to Plugins > MCP tab and start the '$serverName' server using the Run button (▶)."
            )
        }

        AppLogger.d(TAG, "MCPtool: $serverName:$actualToolName")

        // gettoolparameterstypeinformation (if available)
        val toolInfo = getToolInfo(serverName, actualToolName)

        // autotypeconvertprocess
        val convertedParameters = convertParameterTypes(parameters, toolInfo)

        val result =
                try {
                    val response = mcpClient.callToolSync(actualToolName, convertedParameters)

                    if (response == null) {
                        AppLogger.e(TAG, "MCPtoolbacknullresponse: $serverName:$actualToolName")
                        ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Tool call returned empty response"
                        )
                    } else {
                        val success = response.optBoolean("success", false)
                        
                        if (success) {
                            val resultData = response.optJSONObject("result")
                            val extractedContent = extractContentFromResult(resultData)
                            val truncatedResult = kotlinx.coroutines.runBlocking { truncateResult(extractedContent) }
                            AppLogger.d(TAG, "MCPtoolsuccess: $serverName:$actualToolName")
                            ToolResult(
                                    toolName = tool.name,
                                    success = true,
                                    result = StringResultData(truncatedResult),
                                    error = null
                            )
                        } else {
                            val errorObj = response.optJSONObject("error")
                            val errorMessage = if (errorObj != null) {
                                val code = errorObj.optInt("code", -1)
                                val message = errorObj.optString("message", "Unknown error")
                                "[$code] $message"
                            } else {
                                "Tool call failed but no error message returned"
                            }
                            
                            AppLogger.w(TAG, "MCPtoolfailed: $serverName:$actualToolName - $errorMessage")
                            ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = errorMessage
                            )
                        }
                    }
                } catch (e: Exception) {
                    val errorMessage = "Exception occurred while calling tool: ${e.message}"
                    AppLogger.e(TAG, "MCPtoolwhenexception: $errorMessage", e)
                    ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = errorMessage
                    )
                }

        return result
    }

    private fun getToolInfo(serverName: String, toolName: String): JSONObject? {
        try {
            val client = mcpManager.getOrCreateClient(serverName) ?: return null
            val tools = kotlinx.coroutines.runBlocking { client.getTools() }

            return tools.find { it.optString("name") == toolName }
        } catch (e: Exception) {
            AppLogger.w(TAG, "gettoolinformationfailed: ${e.message}")
            return null
        }
    }

    /**
     * autoconvertparameterstype
     *
     */
    private fun convertParameterTypes(
            parameters: Map<String, Any>,
            toolInfo: JSONObject?
    ): Map<String, Any> {
        val result = mutableMapOf<String, Any>()

        parameters.forEach { (name, value) ->
            val expectedType =
                    toolInfo?.optJSONObject("inputSchema")?.optJSONObject("properties")?.let {
                                properties ->
                        properties.optJSONObject(name)?.optString("type")
                    }

            val convertedValue = MCPToolParameter.smartConvert(value, expectedType)

            if (convertedValue != value) {
                AppLogger.d(
                        TAG,
                        "parameters $name from ${value::class.java.simpleName} convertfor ${convertedValue::class.java.simpleName}: $value -> $convertedValue"
                )
            }

            result[name] = convertedValue
        }

        return result
    }

    override fun validateParameters(tool: AITool): ToolValidationResult {
        // verifytoolnameformat
        val toolNameParts = tool.name.split(":")
        if (toolNameParts.size < 2) {
            return ToolValidationResult(
                    valid = false,
                    errorMessage = "Invalid MCP tool name format, should be 'server_name:tool_name'"
            )
        }

        return ToolValidationResult(valid = true)
    }
}

/**
 * MCPmanager
 *
 */
class MCPManager(private val context: Context) {
    companion object {
        private const val TAG = "MCPManager"

        @Volatile private var INSTANCE: MCPManager? = null

        fun getInstance(context: Context): MCPManager {
            return INSTANCE
                    ?: synchronized(this) {
                        INSTANCE ?: MCPManager(context.applicationContext).also { INSTANCE = it }
                    }
        }
    }

    private val clientCache =
            ConcurrentHashMap<String, com.twent.data.mcp.plugins.MCPBridgeClient>()

    private val serverConfigCache = ConcurrentHashMap<String, MCPServerConfig>()

    /**
     *
     */
    fun isServerRegistered(serverName: String): Boolean {
        return serverConfigCache.containsKey(serverName)
    }

    /**
     *
     */
    fun getRegisteredServers(): Map<String, MCPServerConfig> {
        return serverConfigCache.toMap()
    }

    /**
     *
     */
    fun getOrCreateClient(
            serverName: String
    ): com.twent.data.mcp.plugins.MCPBridgeClient? {
        val cachedClient = clientCache[serverName]
        if (cachedClient != null) {
            if (cachedClient.isConnected()) {
                AppLogger.d(TAG, "usingalreadycache: $serverName")
                return cachedClient
            } else {
                AppLogger.d(TAG, "newcache: $serverName")
                val reconnected = kotlinx.coroutines.runBlocking { cachedClient.connect() }
                if (reconnected) {
                    AppLogger.d(TAG, "successnewtoservice: $serverName")
                    return cachedClient
                }
                AppLogger.w(TAG, "nonenewtoservice: $serverName，willcreatenew")
                clientCache.remove(serverName)
            }
        }

        val serverConfig = serverConfigCache[serverName] ?: return null

        try {
            // getMCPBridgeinstance
            val bridge = com.twent.data.mcp.plugins.MCPBridge.getInstance(context)

            if (serverConfig.transportType == MCSTransportType.STDIO) {
                AppLogger.d(TAG, "registerSTDIOservicetobridge: $serverName, command=${serverConfig.command}, args=${serverConfig.args}")
                kotlinx.coroutines.runBlocking {
                    bridge.registerMcpService(
                        name = serverName,
                        command = serverConfig.command,
                        args = serverConfig.args,
                        description = serverConfig.description
                    )
                }
            } else {
                AppLogger.d(TAG, "registerremoteservicetobridge: $serverName, endpoint=${serverConfig.endpoint}")
                kotlinx.coroutines.runBlocking {
                    bridge.registerMcpService(
                        name = serverName,
                        type = "remote",
                        endpoint = serverConfig.endpoint,
                        description = serverConfig.description
                    )
                }
            }

            val client =
                    com.twent.data.mcp.plugins.MCPBridgeClient(context, serverName)

            AppLogger.d(TAG, "currentlycreatenewtoservice: $serverName")
            val connectResult = kotlinx.coroutines.runBlocking { client.connect() }

            if (connectResult) {
                AppLogger.d(TAG, "successtoservice: $serverName，willinsessionduring")
                clientCache[serverName] = client
                return client
            } else {
                AppLogger.w(TAG, "nonetoservice: $serverName")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "createwhenoutwrong: ${e.message}", e)
        }

        return null
    }

    /**
     *
     */
    fun registerServer(serverName: String, serverConfig: MCPServerConfig) {
        serverConfigCache[serverName] = serverConfig

        if (clientCache.containsKey(serverName)) {
            val oldClient = clientCache.remove(serverName)
            oldClient?.disconnect()
        }
    }

    /**
     *
     */
    fun registerServer(serverName: String, endpoint: String, description: String = "") {
        val serverConfig =
                MCPServerConfig(
                        name = serverName,
                        endpoint = endpoint,
                        description = description,
                        capabilities = listOf("tools"),
                        extraData = emptyMap(),
                        transportType = MCSTransportType.REMOTE
                )
        registerServer(serverName, serverConfig)
    }

    /**
     *
     * @param args commandparameterslist
     */
    fun registerStdioServer(serverName: String, command: String, args: List<String>, description: String = "") {
        val serverConfig =
                MCPServerConfig(
                        name = serverName,
                        endpoint = "",
                        description = description,
                        capabilities = listOf("tools"),
                        extraData = emptyMap(),
                        transportType = MCSTransportType.STDIO,
                        command = command,
                        args = args
                )
        registerServer(serverName, serverConfig)
    }

    fun shutdown() {
        clientCache.values.forEach { it.disconnect() }
        clientCache.clear()
    }

    /**
     * Register MCP tools for a server with the AIToolHandler.
     * Call this after MCP server starts and tools are discovered.
     */
    suspend fun registerServerTools(serverName: String, context: android.content.Context) {
        try {
            val client = getOrCreateClient(serverName) ?: return
            val tools = client.getTools()
            
            if (tools.isEmpty()) {
                AppLogger.d(TAG, "No tools found for server: $serverName")
                return
            }
            
            val toolHandler = com.twent.core.tools.AIToolHandler.getInstance(context)
            val mcpExecutor = MCPToolExecutor(context, this)
            
            // Register each tool with format "server_name:tool_name"
            tools.forEach { toolJson ->
                val toolName = toolJson.optString("name", "")
                if (toolName.isNotBlank()) {
                    val fullName = "$serverName:$toolName"
                    val description = toolJson.optString("description", "MCP tool from $serverName")
                    
                    // Register the tool with AIToolHandler
                    toolHandler.registerTool(
                        name = fullName,
                        executor = mcpExecutor
                    )
                    AppLogger.d(TAG, "Registered MCP tool: $fullName - $description")
                }
            }
            
            AppLogger.i(TAG, "Registered ${tools.size} MCP tools for server: $serverName")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to register MCP tools for $serverName", e)
        }
    }

}
