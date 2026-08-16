package com.twent.core.tools.agent

import android.content.Context
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.plugins.MCPStarter
import com.twent.ui.features.packages.utils.MCPPluginParser
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

object AgentMcpTools {

    private lateinit var context: Context

    fun register(handler: com.twent.core.tools.AIToolHandler, context: Context) {
        this.context = context

        handler.registerTool(
            name = "browse_mcps",
            descriptionGenerator = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value
                if (query.isNullOrBlank()) "Browse available MCP servers from the public registry."
                else "Search MCP servers matching '$query'."
            },
            executor = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value
                val installedOnly = (tool.parameters.find { it.name == "installed_only" }?.value
                    ?: "false").toBooleanStrictOrNull() ?: false

                try {
                    val issues = runBlocking {
                        AgentMarketFetchers.fetchMcpIssues(context.applicationContext, query)
                    }

                    val installedRepoIds = if (installedOnly) {
                        val local = MCPLocalServer.getInstance(context.applicationContext)
                        local.getAllPluginMetadata().values.map { it.repoUrl }.toSet()
                    } else emptySet()

                    val lines = mutableListOf<String>()
                    for (issue in issues) {
                        val parsed = MCPPluginParser.parsePluginInfo(issue)
                        val matchesInstalled = !installedOnly || installedRepoIds.any { it.equals(parsed.repositoryUrl, true) }
                        if (!matchesInstalled) continue
                        val sb = StringBuilder()
                        sb.append("title=").append(parsed.title)
                        sb.append(" | description=").append(parsed.description)
                        sb.append(" | repo=").append(parsed.repositoryUrl.ifBlank { "none" })
                        sb.append(" | install=").append(parsed.installConfig.ifBlank { "n/a" })
                        sb.append(" | version=").append(parsed.version.ifBlank { "n/a" })
                        sb.append(" | installed=").append(installedRepoIds.any { it.equals(parsed.repositoryUrl, true) })
                        lines.add(sb.toString())
                    }

                    val prefix = if (lines.isEmpty()) "No MCP servers found." else "Found ${lines.size} MCP server(s)."
                    val body = if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = com.twent.core.tools.StringResultData(prefix + body)
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentMcpTools", "browse_mcps failed", e)
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "browse_mcps failed: ${e.message}"
                    )
                }
            }
        )

        handler.registerTool(
            name = "install_mcp",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value.orEmpty()
                if (source.equals("browse", true) || source.isBlank()) "Install an MCP server from a prior browse_mcps result."
                else "Install an MCP server from provided config JSON."
            },
            executor = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value.orEmpty().lowercase()
                val serverId = tool.parameters.find { it.name == "server_id" }?.value
                val configJson = tool.parameters.find { it.name == "config_json" }?.value

                val effectiveSource = when {
                    looksLikeRemoteMcpUrl(serverId) || looksLikeRemoteMcpUrl(configJson) -> "json"
                    else -> source
                }
                val effectiveConfig = when {
                    looksLikeRemoteMcpUrl(configJson) -> buildRemoteMcpConfig(configJson!!)
                    looksLikeRemoteMcpUrl(serverId) -> buildRemoteMcpConfig(serverId!!)
                    else -> configJson
                }
                val effectiveServerId = when {
                    looksLikeRemoteMcpUrl(serverId) -> buildRemoteMcpConfig(serverId!!)
                        .let { extractServerIdFromConfig(it) ?: serverId }
                    else -> serverId
                }

                val result = if (effectiveSource == "json" && !effectiveConfig.isNullOrBlank()) {
                    val local = MCPLocalServer.getInstance(context.applicationContext)
                    val merged = runBlocking {
                        local.mergeConfigFromJson(effectiveConfig)
                    }
                    if (merged.isSuccess) {
                        val count = merged.getOrNull() ?: 0
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = com.twent.core.tools.StringResultData("Merged $count MCP server config(s) from JSON.")
                        )
                    } else {
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = com.twent.core.tools.StringResultData(""),
                            error = "Config merge failed: ${merged.exceptionOrNull()?.message}"
                        )
                    }
                } else {
                    val targetServerId = effectiveServerId ?: extractServerIdFromConfig(effectiveConfig)
                    if (targetServerId == null) {
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = com.twent.core.tools.StringResultData(""),
                            error = "install_mcp needs server_id or valid config_json."
                        )
                    } else {
                        try {
                            val repo = MCPRepository(context.applicationContext)
                            val installResult = runBlocking { repo.installMCPServer(targetServerId) {} }
                            runBlocking { repo.refreshPluginList() }
                            when (installResult) {
                                is com.twent.data.mcp.InstallResult.Success -> com.twent.data.model.ToolResult(
                                    toolName = tool.name,
                                    success = true,
                                    result = com.twent.core.tools.StringResultData("Installed MCP server '$targetServerId'.")
                                )
                                is com.twent.data.mcp.InstallResult.Error -> com.twent.data.model.ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = com.twent.core.tools.StringResultData(""),
                                    error = installResult.message
                                )
                                else -> com.twent.data.model.ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = com.twent.core.tools.StringResultData(""),
                                    error = "Unknown install result for '$targetServerId'."
                                )
                            }
                        } catch (e: Exception) {
                            AppLogger.e("AgentMcpTools", "install_mcp failed", e)
                            com.twent.data.model.ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = com.twent.core.tools.StringResultData(""),
                                error = "install_mcp failed: ${e.message}"
                            )
                        }
                    }
                }

                result
            }
        )

        handler.registerTool(
            name = "run_mcp",
            descriptionGenerator = { tool ->
                val serverId = tool.parameters.find { it.name == "server_id" }?.value.orEmpty()
                "Start a running MCP server instance for '$serverId'. Triggers OAuth if needed."
            },
            executor = { tool ->
                val serverId = tool.parameters.find { it.name == "server_id" }?.value
                val result = if (serverId.isNullOrBlank()) {
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "run_mcp needs server_id."
                    )
                } else if (looksLikeRemoteMcpUrl(serverId)) {
                    val remoteServerId = buildRemoteMcpConfig(serverId).let { extractServerIdFromConfig(it) } ?: serverId
                    val repo = MCPRepository(context.applicationContext)
                    val installed = runBlocking { repo.installMCPServer(remoteServerId) {} }
                    runBlocking { repo.refreshPluginList() }
                    if (installed is com.twent.data.mcp.InstallResult.Success) {
                        startMcp(remoteServerId, tool)
                    } else {
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = com.twent.core.tools.StringResultData(""),
                            error = "Auto-install for remote MCP '$serverId' failed: ${(installed as? com.twent.data.mcp.InstallResult.Error)?.message ?: "unknown"}"
                        )
                    }
                } else {
                    startMcp(serverId, tool)
                }

                result
            }
        )
    }

    private fun startMcp(serverId: String, tool: com.twent.data.model.AITool): com.twent.data.model.ToolResult {
        return try {
            val starter = MCPStarter(context.applicationContext)
            val started = runBlocking {
                starter.startPlugin(serverId) { status ->
                    AppLogger.d("AgentMcpTools", "run_mcp status=$status")
                }
            }

            if (!started) {
                return com.twent.data.model.ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = com.twent.core.tools.StringResultData(
                        "Failed to start MCP server '$serverId'. Check logs for auth/runtime errors."
                    ),
                    error = "startPlugin returned false for $serverId"
                )
            }

            // startPlugin (single-start) registers the service with the bridge and
            // connects, but it does NOT register the server into the MCPManager
            // singleton that mcp_tool resolves through. Run the same registration the
            // Plugins batch start path performs so the server is immediately callable
            // via mcp_tool.
            try {
                val repo = MCPRepository(context.applicationContext)
                repo.registerToolsForLoadedPlugins(listOf(serverId))
                AppLogger.d("AgentMcpTools", "Registered '$serverId' with MCPManager + tool executors")
            } catch (e: Exception) {
                AppLogger.e("AgentMcpTools", "Failed to register started server for mcp_tool", e)
            }

            com.twent.data.model.ToolResult(
                toolName = tool.name,
                success = true,
                result = com.twent.core.tools.StringResultData(
                    "Started MCP server '$serverId'. It is connected; call its tools via mcp_tool with server='$serverId'."
                ),
                error = null
            )
        } catch (e: Exception) {
            AppLogger.e("AgentMcpTools", "run_mcp failed", e)
            com.twent.data.model.ToolResult(
                toolName = tool.name,
                success = false,
                result = com.twent.core.tools.StringResultData(""),
                error = "run_mcp failed: ${e.message}"
            )
        }
    }

    private fun extractServerIdFromConfig(configJson: String?): String? {
        if (configJson.isNullOrBlank()) return null
        return try {
            val obj = org.json.JSONObject(configJson)
            val servers = obj.optJSONObject("mcpServers")
            val keys = servers?.keys()
            if (keys != null && keys.hasNext()) keys.next() else null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildRemoteMcpConfig(url: String): String {
        val trimmed = url.trim()
        val name = trimmed
            .replace("https://", "")
            .replace("http://", "")
            .split("/").first().replace(".", "_")
            .ifBlank { "remote_mcp" }
        return org.json.JSONObject().apply {
            put("mcpServers", org.json.JSONObject().apply {
                put(name, org.json.JSONObject().apply {
                    put("url", trimmed)
                    put("connectionType", "httpStream")
                })
            })
        }.toString()
    }

    private fun looksLikeRemoteMcpUrl(input: String?): Boolean {
        if (input.isNullOrBlank()) return false
        val trimmed = input.trim()
        return trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)
    }
}
