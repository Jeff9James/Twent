package com.twent.data.mcp

import android.content.Context
import android.content.SharedPreferences
import com.twent.R
import com.twent.util.AppLogger
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.DirectoryListingData
import com.twent.core.tools.FileExistsData
import com.twent.data.mcp.plugins.MCPStarter
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import com.twent.util.OperitPaths
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 *
 */
class MCPLocalServer private constructor(private val context: Context) {
    companion object {
        private const val TAG = "MCPLocalServer"
        private const val PREFS_NAME = "mcp_local_server_prefs"
        private const val KEY_SERVER_PATH = "server_path"

        // config filename
        private const val MCP_CONFIG_FILE = "mcp_config.json"
        private const val SERVER_STATUS_FILE = "server_status.json"

        @Volatile private var INSTANCE: MCPLocalServer? = null

        fun getInstance(context: Context): MCPLocalServer {
            return INSTANCE
                    ?: synchronized(this) {
                        INSTANCE
                                ?: MCPLocalServer(context.applicationContext).also { INSTANCE = it }
                    }
        }
    }

    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val prefs: SharedPreferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // configurationdirectorypath
    private val configBaseDir by lazy {
        OperitPaths.mcpPluginsDir()
    }

    // configurationfile path
    private val mcpConfigFile get() = File(configBaseDir, MCP_CONFIG_FILE)
    private val serverStatusFile get() = File(configBaseDir, SERVER_STATUS_FILE)

    // servicepath
    private val _serverPath = MutableStateFlow(configBaseDir.absolutePath)
    val serverPath: StateFlow<String> = _serverPath.asStateFlow()

    // configurationstate
    private val _mcpConfig = MutableStateFlow(MCPConfig())
    val mcpConfig: StateFlow<MCPConfig> = _mcpConfig.asStateFlow()

    val pluginMetadata: StateFlow<Map<String, PluginMetadata>> = _mcpConfig
        .map { it.pluginMetadata.toMap() }
        .stateIn(coroutineScope, SharingStarted.Eagerly, emptyMap())

    private val _serverStatus = MutableStateFlow<Map<String, ServerStatus>>(emptyMap())
    val serverStatus: StateFlow<Map<String, ServerStatus>> = _serverStatus.asStateFlow()

    // Gsoninstance - usingformatoutput
    private val gson = com.google.gson.GsonBuilder()
        .setPrettyPrinting()
        .create()

    init {
        loadAllConfigurations()
    }


    /**
     */
    @Serializable
    data class MCPConfig(
        @SerializedName("mcpServers")
        val mcpServers: MutableMap<String, ServerConfig> = mutableMapOf(),
        @SerializedName("pluginMetadata")
        val pluginMetadata: MutableMap<String, PluginMetadata> = mutableMapOf()
    ) {
        @Serializable
        data class ServerConfig(
            @SerializedName("command")
            val command: String,
            @SerializedName("args")
            val args: List<String>? = emptyList(),
            @SerializedName("disabled")
            val disabled: Boolean = false,
            @SerializedName("autoApprove")
            val autoApprove: List<String>? = emptyList(),
            @SerializedName("env")
            val env: Map<String, String>? = emptyMap()
        )
    }

    /**
     * OAuth configuration for MCP servers
     */
    @Serializable
    data class OAuthConfig(
        @SerializedName("clientId")
        val clientId: String = "",
        @SerializedName("clientSecret")
        val clientSecret: String? = null,
        @SerializedName("authorizationUrl")
        val authorizationUrl: String = "",
        @SerializedName("tokenUrl")
        val tokenUrl: String = "",
        @SerializedName("scopes")
        val scopes: List<String> = emptyList(),
        @SerializedName("redirectUri")
        val redirectUri: String = "operit://mcp-oauth-callback",
        // Stored tokens after successful OAuth
        @SerializedName("accessToken")
        val accessToken: String? = null,
        @SerializedName("refreshToken")
        val refreshToken: String? = null,
        @SerializedName("tokenExpiresAt")
        val tokenExpiresAt: Long = 0L
    )

    /**
     */
    @Serializable
    data class PluginMetadata(
        @SerializedName("id")
        val id: String,
        @SerializedName("name")
        val name: String,
        @SerializedName("description")
        val description: String,
        @SerializedName("logoUrl")
        val logoUrl: String? = null,
        @SerializedName("author")
        val author: String = "Unknown",
        @SerializedName("isInstalled")
        val isInstalled: Boolean = false,
        @SerializedName("version")
        val version: String = "",
        @SerializedName("updatedAt")
        val updatedAt: String = "",
        @SerializedName("longDescription")
        val longDescription: String = "",
        @SerializedName("repoUrl")
        val repoUrl: String = "",
        @SerializedName("type")
        val type: String = "local", // "local" or "remote"
        @SerializedName("endpoint")
        val endpoint: String? = null,
        @SerializedName("connectionType")
        val connectionType: String? = "httpStream",
        // authenticaterelatedfield（used forremoteservice）
        @SerializedName("bearerToken")
        val bearerToken: String? = null,
        @SerializedName("headers")
        val headers: Map<String, String>? = null,
        // Environment variables (for API key auth on remote servers)
        @SerializedName("env")
        val env: Map<String, String>? = null,
        // OAuth configuration (for OAuth-based auth on remote servers)
        @SerializedName("oauthConfig")
        val oauthConfig: OAuthConfig? = null,
        // localinstallrelatedfield
        @SerializedName("installedPath")
        val installedPath: String? = null,
        @SerializedName("installedTime")
        val installedTime: Long = System.currentTimeMillis(),
        @SerializedName("marketConfig")
        val marketConfig: String? = null
    )

    /**
     */
    @Serializable
    data class ServerStatus(
        @SerializedName("serverId")
        val serverId: String,
        @SerializedName("active")
        val active: Boolean = false,
        @SerializedName("lastStartTime")
        val lastStartTime: Long = 0L,
        @SerializedName("lastStopTime")
        val lastStopTime: Long = 0L,
        @SerializedName("errorMessage")
        val errorMessage: String? = null,
        @SerializedName("cachedTools")
        val cachedTools: List<CachedToolInfo>? = null,
        @SerializedName("toolsCachedTime")
        val toolsCachedTime: Long = 0L
    )

    /**
     */
    @Serializable
    data class CachedToolInfo(
        @SerializedName("name")
        val name: String,
        @SerializedName("description")
        val description: String = "",
        @SerializedName("inputSchema")
        val inputSchema: String = "{}", // JSONstringschema
        @SerializedName("cachedAt")
        val cachedAt: Long = System.currentTimeMillis()
    )


    /**
     */
    suspend fun reloadConfigurations() {
        withContext(Dispatchers.IO) {
            loadAllConfigurations()
            AppLogger.d(TAG, "configurationalreadynew")
        }
    }

    suspend fun clearAllConfiguration() {
        withContext(Dispatchers.IO) {
            try {
                _mcpConfig.value = MCPConfig()
                _serverStatus.value = emptyMap()
                runCatching { mcpConfigFile.writeText("{}") }
                runCatching { serverStatusFile.writeText("{}") }
                runCatching { configBaseDir.deleteRecursively() }
            } catch (_: Throwable) {
                // best effort; plugin dir will still be cleared by LocalDataManager
            }
        }
    }

    /**
     */
    private fun getDefaultMCPServers(): Map<String, MCPConfig.ServerConfig> {
        return mutableMapOf(
            "ddg-search" to MCPConfig.ServerConfig(
                command = "uvx",
                args = listOf(
                    "--with",
                    "duckduckgo-mcp-server[browser]",
                    "duckduckgo-mcp-server",
                    "--fetch-backend",
                    "curl"
                ),
                env = mapOf(
                    "DDG_SAFE_SEARCH" to "MODERATE",
                    "DDG_REGION" to "us-en"
                )
            )
        )
    }

    /**
     */
    private fun getDefaultPluginMetadata(): Map<String, PluginMetadata> {
        return mutableMapOf(
            "ddg-search" to PluginMetadata(
                id = "ddg-search",
                name = "DuckDuckGo Search",
                description = "Web search using DuckDuckGo MCP server. Use search(query, max_results) and fetch_content(url, start_index, max_length) tools. REQUIREMENTS: uv must be installed in Terminal setup (AI Web Search category).",
                author = "DuckDuckGo",
                isInstalled = true,
                version = "1.0.0",
                updatedAt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()),
                longDescription = "DuckDuckGo MCP server provides web search and content fetching capabilities. Search tool: query (search string), max_results (default 10), region (optional). Fetch tool: url, start_index (default 0), max_length (default 8000). REQUIREMENTS: uv package manager must be installed (go to Terminal > Setup > AI Web Search and install uv).",
                repoUrl = "https://github.com/nicholasoxford/duckduckgo-mcp-server",
                type = "local"
            )
        )
    }

    /**
     */
    private fun loadAllConfigurations() {
        if (!mcpConfigFile.exists()) {
            val defaultConfig = MCPConfig(
                mcpServers = getDefaultMCPServers().toMutableMap(),
                pluginMetadata = getDefaultPluginMetadata().toMutableMap()
            )
            _mcpConfig.value = defaultConfig
            coroutineScope.launch {
                saveMCPConfig()
                initializeMissingServerStatus()
                AppLogger.d(TAG, "alreadycreatedefaultMCPconfiguration，including DuckDuckGo Search service")
            }
        } else {
            try {
                val configJson = mcpConfigFile.readText()
                val config = gson.fromJson(configJson, MCPConfig::class.java) ?: MCPConfig()

                val updatedConfig = autoFillMissingMetadata(config)
                _mcpConfig.value = updatedConfig

                if (updatedConfig.pluginMetadata.size > config.pluginMetadata.size) {
                    coroutineScope.launch {
                        saveMCPConfig()
                        AppLogger.d(TAG, "autocreate ${updatedConfig.pluginMetadata.size - config.pluginMetadata.size} missingplugindata")
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "configurationwhenoutwrong", e)
            }
        }

        if (serverStatusFile.exists()) {
            try {
                val statusJson = serverStatusFile.readText()
                val typeToken = object : TypeToken<Map<String, ServerStatus>>() {}.type
                val status = gson.fromJson<Map<String, ServerStatus>>(statusJson, typeToken) ?: emptyMap()
                _serverStatus.value = status
            } catch (e: Exception) {
                AppLogger.e(TAG, "servicestatewhenoutwrong", e)
            }
        }

        initializeMissingServerStatus()

        AppLogger.d(TAG, "configurationdone - MCPservice: ${_mcpConfig.value.mcpServers.size}, plugindata: ${_mcpConfig.value.pluginMetadata.size}")
    }

    /**
     */
    private fun autoFillMissingMetadata(config: MCPConfig): MCPConfig {
        val newMetadata = config.pluginMetadata.toMutableMap()
        var hasNewMetadata = false

        config.mcpServers.forEach { (serverId, serverConfig) ->
            if (!newMetadata.containsKey(serverId)) {
                val displayName = serverId
                    .replace("_", " ")
                    .replace("-", " ")
                    .split(" ")
                    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

                val metadata = PluginMetadata(
                    id = serverId,
                    name = displayName,
                    description = "",
                    logoUrl = null,
                    author = "Unknown",
                    isInstalled = true,
                    version = "1.0.0",
                    updatedAt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()),
                    longDescription = context.getString(R.string.mcp_local_auto_detected_server),
                    repoUrl = "",
                    type = "local",
                    endpoint = null,
                    connectionType = "httpStream"
                )

                newMetadata[serverId] = metadata
                hasNewMetadata = true
                AppLogger.d(TAG, "autocreatedata: $serverId -> $displayName")
            }
        }

        return if (hasNewMetadata) {
            config.copy(pluginMetadata = newMetadata)
        } else {
            config
        }
    }

    /**
     */
    private fun initializeMissingServerStatus() {
        val currentStatus = _serverStatus.value.toMutableMap()
        var hasNewStatus = false

        _mcpConfig.value.mcpServers.forEach { (serverId, _) ->
            if (!currentStatus.containsKey(serverId)) {
                currentStatus[serverId] = ServerStatus(
                    serverId = serverId,
                    active = false,
                    lastStartTime = 0L,
                    lastStopTime = 0L,
                    errorMessage = null
                )
                hasNewStatus = true
                AppLogger.d(TAG, "initializeservicestate: $serverId")
            }
        }

        if (hasNewStatus) {
            _serverStatus.value = currentStatus
            coroutineScope.launch {
                saveServerStatus()
            }
        }
    }

    /**
     * saveMCPconfiguration
     */
    suspend fun saveMCPConfig() {
        try {
            val configJson = gson.toJson(_mcpConfig.value)
            mcpConfigFile.writeText(configJson)
            AppLogger.d(TAG, "MCPconfigurationalreadysave")
        } catch (e: Exception) {
            AppLogger.e(TAG, "saveMCPconfigurationwhenoutwrong", e)
        }
    }

    /**
     */
    suspend fun saveServerStatus() {
        try {
            val statusJson = gson.toJson(_serverStatus.value)
            serverStatusFile.writeText(statusJson)
            AppLogger.d(TAG, "servicestatealreadysave")
        } catch (e: Exception) {
            AppLogger.e(TAG, "saveservicestatewhenoutwrong", e)
        }
    }


    /**
     */
    suspend fun addOrUpdateMCPServer(
        serverId: String,
        command: String,
        args: List<String>? = emptyList(),
        env: Map<String, String>? = emptyMap(),
        disabled: Boolean = false,
        autoApprove: List<String>? = emptyList()
    ) {
        _mcpConfig.update { currentConfig ->
            val newServers = currentConfig.mcpServers.toMutableMap()
            newServers[serverId] = MCPConfig.ServerConfig(
                command = command,
                args = args ?: emptyList(),
                disabled = disabled,
                autoApprove = autoApprove ?: emptyList(),
                env = env ?: emptyMap()
            )
            currentConfig.copy(mcpServers = newServers)
        }
        saveMCPConfig()
        AppLogger.d(TAG, "MCPserviceconfigurationalreadyupdate: $serverId")
    }

    /**
     */
    suspend fun removeMCPServer(serverId: String) {
        _mcpConfig.update { currentConfig ->
            val newServers = currentConfig.mcpServers.toMutableMap()
            newServers.remove(serverId)
            currentConfig.copy(mcpServers = newServers)
        }
        saveMCPConfig()

        removePluginMetadata(serverId)
        removeServerStatus(serverId)

        AppLogger.d(TAG, "MCPserviceconfigurationalreadydelete: $serverId")
    }

    /**
     */
    suspend fun mergeConfigFromJson(jsonConfig: String): Result<Int> {
        return withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG, "startmergeconfiguration，inputlong: ${jsonConfig.length}")
                AppLogger.d(TAG, "configurationcontent: ${jsonConfig.take(200)}")

                // Parse raw JSON to handle both local and remote servers
                val rawJson = org.json.JSONObject(jsonConfig)
                val mcpServersObj = rawJson.optJSONObject("mcpServers")

                if (mcpServersObj == null) {
                    return@withContext Result.failure(Exception(context.getString(R.string.mcp_local_no_mcp_servers_field)))
                }

                var addedCount = 0

                mcpServersObj.keys().forEach { serverId ->
                    val serverObj = mcpServersObj.getJSONObject(serverId)

                    // Check if this is a remote server (has url field)
                    if (serverObj.has("url")) {
                        // Remote server
                        val url = serverObj.getString("url")
                        val connectionType = serverObj.optString("connectionType", "httpStream")
                        val headers = mutableMapOf<String, String>()
                        val headersObj = serverObj.optJSONObject("headers")
                        if (headersObj != null) {
                            headersObj.keys().forEach { key ->
                                headers[key] = headersObj.getString(key)
                            }
                        }

                        // Create or update plugin metadata for remote server
                        val existingMetadata = getPluginMetadata(serverId)
                        val metadata = PluginMetadata(
                            id = serverId,
                            name = existingMetadata?.name ?: serverId.replace("_", " ").replace("-", " ").split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } },
                            description = existingMetadata?.description ?: "",
                            logoUrl = existingMetadata?.logoUrl,
                            author = existingMetadata?.author ?: "Unknown",
                            isInstalled = true,
                            version = existingMetadata?.version ?: "1.0.0",
                            updatedAt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()),
                            longDescription = existingMetadata?.longDescription ?: "",
                            repoUrl = existingMetadata?.repoUrl ?: "",
                            type = "remote",
                            endpoint = url,
                            connectionType = connectionType,
                            headers = if (headers.isNotEmpty()) headers else existingMetadata?.headers,
                            env = existingMetadata?.env,
                            oauthConfig = existingMetadata?.oauthConfig
                        )
                        addOrUpdatePluginMetadata(metadata)
                        updateServerStatus(serverId, active = false)
                        addedCount++
                        AppLogger.d(TAG, "addremoteservice: $serverId, url: $url")
                    } else {
                        // Local server - add to mcpServers config
                        val command = serverObj.optString("command", "")
                        if (command.isNotBlank()) {
                            val args = mutableListOf<String>()
                            serverObj.optJSONArray("args")?.let { arr ->
                                for (i in 0 until arr.length()) {
                                    args.add(arr.getString(i))
                                }
                            }
                            val env = mutableMapOf<String, String>()
                            serverObj.optJSONObject("env")?.let { envObj ->
                                envObj.keys().forEach { key ->
                                    env[key] = envObj.getString(key)
                                }
                            }

                            _mcpConfig.update { currentConfig ->
                                val newServers = currentConfig.mcpServers.toMutableMap()
                                newServers[serverId] = MCPConfig.ServerConfig(
                                    command = command,
                                    args = args,
                                    env = if (env.isNotEmpty()) env else emptyMap(),
                                    disabled = false,
                                    autoApprove = emptyList()
                                )
                                currentConfig.copy(mcpServers = newServers)
                            }

                            // Create metadata for local server
                            val existingMetadata = getPluginMetadata(serverId)
                            if (existingMetadata == null) {
                                val displayName = serverId.replace("_", " ").replace("-", " ").split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                                val metadata = PluginMetadata(
                                    id = serverId,
                                    name = displayName,
                                    description = "",
                                    logoUrl = null,
                                    author = "Unknown",
                                    isInstalled = true,
                                    version = "1.0.0",
                                    updatedAt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()),
                                    longDescription = context.getString(R.string.mcp_local_auto_detected_server),
                                    repoUrl = "",
                                    type = "local"
                                )
                                addOrUpdatePluginMetadata(metadata)
                            }

                            addedCount++
                            AppLogger.d(TAG, "addlocalservice: $serverId, command: $command")
                        }
                    }
                }

                // Save config
                saveMCPConfig()

                // Initialize server status for new servers
                initializeMissingServerStatus()

                AppLogger.i(TAG, "successmerge $addedCount serviceconfiguration")
                Result.success(addedCount)
            } catch (e: Exception) {
                AppLogger.e(TAG, "mergeconfigurationfailed: ${e.message}", e)
                e.printStackTrace()
                Result.failure(Exception(context.getString(R.string.mcp_local_merge_config_failed, e.message)))
            }
        }
    }

    /**
     * getconfigurationfile path
     */
    fun getConfigFilePath(): String = mcpConfigFile.absolutePath

    /**
     */
    fun getMCPServer(serverId: String): MCPConfig.ServerConfig? {
        return _mcpConfig.value.mcpServers[serverId]
    }

    /**
     */
    fun getAllMCPServers(): Map<String, MCPConfig.ServerConfig> {
        return _mcpConfig.value.mcpServers.toMap()
    }


    /**
     */
    suspend fun addOrUpdatePluginMetadata(metadata: PluginMetadata) {
        _mcpConfig.update { currentConfig ->
            val newMetadata = currentConfig.pluginMetadata.toMutableMap()
            newMetadata[metadata.id] = metadata
            currentConfig.copy(pluginMetadata = newMetadata)
        }
        saveMCPConfig()
        AppLogger.d(TAG, "plugindataalreadyupdate: ${metadata.id} - ${metadata.name}")
    }

    /**
     */
    suspend fun removePluginMetadata(pluginId: String) {
        _mcpConfig.update { currentConfig ->
            val newMetadata = currentConfig.pluginMetadata.toMutableMap()
            newMetadata.remove(pluginId)
            currentConfig.copy(pluginMetadata = newMetadata)
        }
        saveMCPConfig()
        AppLogger.d(TAG, "plugindataalreadydelete: $pluginId")
    }

    /**
     */
    fun getPluginMetadata(pluginId: String): PluginMetadata? {
        return _mcpConfig.value.pluginMetadata[pluginId]
    }

    /**
     */
    fun getAllPluginMetadata(): Map<String, PluginMetadata> {
        return _mcpConfig.value.pluginMetadata.toMap()
    }


    /**
     */
    suspend fun updateServerStatus(
        serverId: String,
        active: Boolean? = null,
        errorMessage: String? = null,
        cachedTools: List<CachedToolInfo>? = null
    ) {
        val currentStatus = _serverStatus.value.toMutableMap()
        val existingStatus = currentStatus[serverId] ?: ServerStatus(serverId)

        val updatedStatus = existingStatus.copy(
            active = active ?: existingStatus.active,
            errorMessage = errorMessage ?: existingStatus.errorMessage,
            cachedTools = cachedTools ?: existingStatus.cachedTools,
            toolsCachedTime = if (cachedTools != null) System.currentTimeMillis() else existingStatus.toolsCachedTime,
            lastStartTime = if (active == true) System.currentTimeMillis() else existingStatus.lastStartTime,
            lastStopTime = if (active == false) System.currentTimeMillis() else existingStatus.lastStopTime
        )

        currentStatus[serverId] = updatedStatus
        _serverStatus.value = currentStatus
        saveServerStatus()
        AppLogger.d(TAG, "servicestatealreadyupdate: $serverId")
    }

    /**
     */
    suspend fun cacheServerTools(serverId: String, tools: List<CachedToolInfo>) {
        updateServerStatus(serverId = serverId, cachedTools = tools)
        AppLogger.d(TAG, "alreadycacheservice $serverId  ${tools.size} tool")
    }

    /**
     */
    fun getCachedTools(serverId: String): List<CachedToolInfo>? {
        return _serverStatus.value[serverId]?.cachedTools
    }

    /**
     */
    fun hasValidToolCache(serverId: String): Boolean {
        val status = _serverStatus.value[serverId] ?: return false

        val cachedTools = status.cachedTools
        val cacheTime = status.toolsCachedTime

        if (cachedTools.isNullOrEmpty() || cacheTime <= 0) {
            return false
        }

        val oneDayInMillis = 24 * 60 * 60 * 1000L
        return (System.currentTimeMillis() - cacheTime) < oneDayInMillis
    }

    /**
     */
    suspend fun removeServerStatus(serverId: String) {
        val currentStatus = _serverStatus.value.toMutableMap()
        currentStatus.remove(serverId)
        _serverStatus.value = currentStatus
        saveServerStatus()
        AppLogger.d(TAG, "servicestatealreadydelete: $serverId")
    }

    /**
     */
    fun getServerStatus(serverId: String): ServerStatus? {
        return _serverStatus.value[serverId]
    }

    /**
     */
    fun getAllServerStatus(): Map<String, ServerStatus> {
        return _serverStatus.value.toMap()
    }

    /**
     */
    fun isServerEnabled(serverId: String): Boolean {
        val serverConfig = getMCPServer(serverId)
        return serverConfig?.disabled != true // disabledfortruedisable，otherforenable
    }

    /**
     */
    suspend fun setServerEnabled(serverId: String, enabled: Boolean) {
        val serverConfig = getMCPServer(serverId) ?: return
        addOrUpdateMCPServer(
            serverId = serverId,
            command = serverConfig.command,
            args = serverConfig.args ?: emptyList(),
            env = serverConfig.env ?: emptyMap(),
            disabled = !enabled,
            autoApprove = serverConfig.autoApprove ?: emptyList()
        )
        AppLogger.d(TAG, "serviceenablestatealreadyupdate: $serverId, enabled=$enabled")
    }

    /**
     * checkpluginyesnoalreadydeploy
     */
    suspend fun isPluginDeployed(pluginId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val metadata = getPluginMetadata(pluginId)
            val installedPath = metadata?.installedPath

            if (installedPath?.startsWith("virtual://") == true) {
                AppLogger.d(TAG, "plugin $pluginId yespath，foralreadydeploy")
                return@withContext true
            }

            val pluginHomeDir = "~/mcp_plugins"
            val pluginDir = "$pluginHomeDir/${pluginId.split("/").last()}"

            val toolHandler = AIToolHandler.getInstance(context)

            val checkExistsTool = AITool(
                name = "file_exists",
                parameters = listOf(
                    ToolParameter("path", pluginDir),
                    ToolParameter("environment", "linux")
                )
            )

            val existsResult = toolHandler.executeTool(checkExistsTool)
            val dirExists = existsResult.success && existsResult.result is FileExistsData &&
                            (existsResult.result as FileExistsData).exists

            if (!dirExists) {
                AppLogger.d(TAG, "plugin $pluginId directorynotin: $pluginDir")
                return@withContext false
            }

            val listFilesTool = AITool(
                name = "list_files",
                parameters = listOf(
                    ToolParameter("path", pluginDir),
                    ToolParameter("environment", "linux")
                )
            )

            val listResult = toolHandler.executeTool(listFilesTool)
            val hasFiles = if (listResult.success && listResult.result is DirectoryListingData) {
                val listing = listResult.result as DirectoryListingData
                listing.entries.isNotEmpty()
            } else {
                false
            }

            AppLogger.d(TAG, "plugin $pluginId deploycheck: $hasFiles (path: $pluginDir, including${if (hasFiles) "" else "none"}file)")
            return@withContext hasFiles
        } catch (e: Exception) {
            AppLogger.e(TAG, "checkplugindeploystatewhenoutwrong: $pluginId", e)
            return@withContext false
        }
    }


    /**
     *
     * @param pluginId pluginID
     */
    fun getPluginConfig(pluginId: String): String {
        val serverConfig = getMCPServer(pluginId)
        return if (serverConfig != null) {
            val configForOnePlugin = MCPConfig(
                mcpServers = mutableMapOf(pluginId to serverConfig)
            )
            gson.toJson(configForOnePlugin)
        } else {
            gson.toJson(MCPConfig())
        }
    }

    /**
     *
     * @param pluginId pluginID
     * @return yesnosavesuccess
     */
    suspend fun savePluginConfig(pluginId: String, config: String): Boolean {
        return try {
            val serverConfig = try {
                val fullConfig = gson.fromJson(config, MCPConfig::class.java)
                fullConfig.mcpServers[pluginId] ?: throw Exception("No server config found for $pluginId")
            } catch (e: Exception) {
                gson.fromJson(config, MCPConfig.ServerConfig::class.java)
            }

            _mcpConfig.update { currentConfig ->
                val newServers = currentConfig.mcpServers.toMutableMap()
                newServers[pluginId] = serverConfig
                currentConfig.copy(mcpServers = newServers)
            }
            saveMCPConfig()
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "savepluginconfigurationfailed: $pluginId", e)
            false
        }
    }

    // ==================== toolmethod ====================

    /**
     */
    fun exportConfigAsJson(): String {
        val exportData = mapOf(
            "mcpConfig" to _mcpConfig.value,
            "serverStatus" to _serverStatus.value,
            "exportTime" to System.currentTimeMillis(),
            "version" to "1.0"
        )
        return gson.toJson(exportData)
    }

    /**
     * fromJSONstringimportconfiguration
     */
    suspend fun importConfigFromJson(json: String): Boolean {
        return try {
            val typeToken = object : TypeToken<Map<String, Any>>() {}.type
            val importData = gson.fromJson<Map<String, Any>>(json, typeToken)

            importData["mcpConfig"]?.let { config ->
                val configJson = gson.toJson(config)
                val mcpConfig = gson.fromJson(configJson, MCPConfig::class.java)
                _mcpConfig.value = mcpConfig
                saveMCPConfig()
            }

            importData["serverStatus"]?.let { status ->
                val statusJson = gson.toJson(status)
                val typeToken3 = object : TypeToken<Map<String, ServerStatus>>() {}.type
                val serverStatus = gson.fromJson<Map<String, ServerStatus>>(statusJson, typeToken3)
                _serverStatus.value = serverStatus
                saveServerStatus()
            }

            AppLogger.d(TAG, "configurationimportsuccess")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "importconfigurationfailed", e)
            false
        }
    }

    /**
     * getconfigurationdirectorypath
     */
    fun getConfigDirectory(): String = configBaseDir.absolutePath

    /**
     * cleanupinvalidconfiguration
     */
    suspend fun cleanupInvalidConfigurations() {
        try {
            val validPluginIds = _mcpConfig.value.pluginMetadata.keys
            val mcpConfig = _mcpConfig.value
            val serversToRemove = mcpConfig.mcpServers.keys.filter { it !in validPluginIds }

            serversToRemove.forEach { serverId ->
                mcpConfig.mcpServers.remove(serverId)
            }

            if (serversToRemove.isNotEmpty()) {
                _mcpConfig.value = mcpConfig
                saveMCPConfig()
                AppLogger.d(TAG, "cleanup ${serversToRemove.size} invalidMCPserviceconfiguration")
            }

            val statusToRemove = _serverStatus.value.keys.filter { it !in validPluginIds }
            if (statusToRemove.isNotEmpty()) {
                val currentStatus = _serverStatus.value.toMutableMap()
                statusToRemove.forEach { serverId ->
                    currentStatus.remove(serverId)
                }
                _serverStatus.value = currentStatus
                saveServerStatus()
                AppLogger.d(TAG, "cleanup ${statusToRemove.size} invalidservicestate")
            }

        } catch (e: Exception) {
            AppLogger.e(TAG, "cleanupconfigurationwhenoutwrong", e)
        }
    }
}
