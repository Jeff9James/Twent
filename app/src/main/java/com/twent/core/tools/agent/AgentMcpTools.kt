package com.twent.core.tools.agent

import android.content.Context
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolResult
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.plugins.MCPStarter
import com.twent.ui.features.packages.utils.MCPPluginParser
import com.twent.util.AppLogger
import kotlinx.coroutines.runBlocking

/**
 * Agent-facing MCP tools for the AI Chat page.
 *
 * Mirrors the same backend used by the Plugins page:
 * - browse_mcps -> GitHub Issues-based public registry, same as MCPMarketViewModel
 * - install_mcp -> MCPRepository.installMCPServer*() / MCPLocalServer.mergeConfigFromJson()
 * - run_mcp    -> MCPStarter.startPlugin()
 */
object AgentMcpTools {

    fun register(handler: com.twent.core.tools.AIToolHandler, context: Context) {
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
                    val issues = AgentMarketFetchers.fetchMcpIssues(context.applicationContext, query)

                    val installedRepoIds = if (installedOnly) {
                        val local = MCPLocalServer.getInstance(context.applicationContext)
                        local.getAllPluginMetadata().values.map { it.repoUrl }.toSet()
                    } else emptySet()

                    val lines = issues.mapNotNull { issue ->
                        val parsed = MCPPluginParser.parsePluginInfo(issue)
                        val matchesInstalled = !installedOnly || installedRepoIds.any { it.equals(parsed.repositoryUrl, true) }
                        if (!matchesInstalled) return@mapNotNull null
                        buildString {
                            append("title=").append(parsed.title)
                            append(" | description=").append(parsed.description)
                            append(" | repo=").append(parsed.repositoryUrl.ifBlank { "none" })
                            append(" | install=").append(parsed.installConfig.ifBlank { "n/a" })
                            append(" | version=").append(parsed.version.ifBlank { "n/a" })
                            append(" | installed=").append(installedRepoIds.any { it.equals(parsed.repositoryUrl, true) })
                        }
                    }

                    val prefix = if (lines.isEmpty()) "No MCP servers found." else "Found ${lines.size} MCP server(s)."
                    val body = if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")
                    ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = StringResultData("$prefix$body")
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentMcpTools", "browse_mcps failed", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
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
                val repoUrl = tool.parameters.find { it.name == "repo_url" }?.value
                val zipUri = tool.parameters.find { it.name == "zip_uri" }?.value

                try {
                    if (source == "json" && !configJson.isNullOrBlank()) {
                        val local = MCPLocalServer.getInstance(context.applicationContext)
                        val merged = local.mergeConfigFromJson(configJson)
                        return@executor if (merged.isSuccess) {
                            val count = merged.getOrNull() ?: 0
                            ToolResult(
                                toolName = tool.name,
                                success = true,
                                result = StringResultData("Merged $count MCP server config(s) from JSON.")
                            )
                        } else {
                            ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Config merge failed: ${merged.exceptionOrNull()?.message}"
                            )
                        }
                    }

                    val targetServerId = serverId ?: extractServerIdFromConfig(configJson)
                    if (targetServerId == null) {
                        return@executor ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "install_mcp needs server_id or valid config_json."
                        )
                    }

                    val toolResult = runBlocking {
                        val repo = MCPRepository(context.applicationContext)
                        val installResult = repo.installMCPServer(targetServerId) {}
                        repo.refreshPluginList()
                        when (installResult) {
                            is com.twent.data.mcp.InstallResult.Success -> ToolResult(
                                toolName = tool.name,
                                success = true,
                                result = StringResultData("Installed MCP server '$targetServerId'.")
                            )
                            is com.twent.data.mcp.InstallResult.Error -> ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = installResult.message
                            )
                            else -> ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Unknown install result for '$targetServerId'."
                            )
                        }
                    }

                    toolResult
                } catch (e: Exception) {
                    AppLogger.e("AgentMcpTools", "install_mcp failed", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "install_mcp failed: ${e.message}"
                    )
                }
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
                if (serverId.isNullOrBlank()) {
                    return@executor ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "run_mcp needs server_id."
                    )
                }

                try {
                    val starter = MCPStarter(context.applicationContext)
                    val started = runBlocking {
                        starter.startPlugin(serverId) { status ->
                            AppLogger.d("AgentMcpTools", "run_mcp status=$status")
                        }
                    }

                    ToolResult(
                        toolName = tool.name,
                        success = started,
                        result = StringResultData(
                            if (started) "Started MCP server '$serverId'."
                            else "Failed to start MCP server '$serverId'. Check logs for auth/runtime errors."
                        ),
                        error = if (started) null else "startPlugin returned false for $serverId"
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentMcpTools", "run_mcp failed", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "run_mcp failed: ${e.message}"
                    )
                }
            }
        )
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
}
