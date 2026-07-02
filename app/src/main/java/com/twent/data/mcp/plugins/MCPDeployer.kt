package com.twent.data.mcp.plugins

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.data.mcp.MCPLocalServer
import com.twent.core.tools.system.Terminal
import com.twent.core.tools.AIToolHandler
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import com.google.gson.JsonParser
import java.io.File

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/**
 * MCP plugindeploytoolclass
 *
 */
class MCPDeployer(private val context: Context) {

    private val deployerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    companion object {
        private const val TAG = "MCPDeployer"
    }

    /** Get or create shared session */
    private suspend fun getOrCreateSharedSession(): String? {
        return MCPSharedSession.getOrCreateSharedSession(context)
    }

    // deploystate
    sealed class DeploymentStatus {
        object NotStarted : DeploymentStatus()
        data class InProgress(val message: String) : DeploymentStatus()
        data class Success(val message: String) : DeploymentStatus()
        data class Error(val message: String) : DeploymentStatus()
    }

    private fun emitCommandOutput(output: String, statusCallback: (DeploymentStatus) -> Unit) {
        if (output.isBlank()) return

        val maxChunkSize = 3500
        var start = 0
        val prefix = context.getString(R.string.mcp_deployment_output_prefix)
        while (start < output.length) {
            val end = kotlin.math.min(start + maxChunkSize, output.length)
            val chunk = output.substring(start, end)
            statusCallback(DeploymentStatus.InProgress("$prefix$chunk"))
            start = end
        }
    }
    /**
     * deployMCPplugin（usingcustomcommand）
     *
     * @param pluginId pluginID
     * @param pluginPath plugininstallpath
     * @param customCommands customdeploycommandlist
     * @param environmentVariables environmentvariableskeyvaluepair
     * @param statusCallback deploystatecallback
     */
    suspend fun deployPluginWithCommands(
            pluginId: String,
            pluginPath: String,
            customCommands: List<String>,
            environmentVariables: Map<String, String> = emptyMap(),
            statusCallback: (DeploymentStatus) -> Unit
    ): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_start, pluginId)))
                    AppLogger.d(TAG, "startdeployplugin(customcommand): $pluginId, path: $pluginPath")

                    val mcpLocalServer = MCPLocalServer.getInstance(context)

                    if (pluginPath.startsWith("virtual://")) {
                        val serverConfig = mcpLocalServer.getMCPServer(pluginId)
                        val command = serverConfig?.command?.lowercase() ?: "npx/uvx/uv"

                        AppLogger.d(TAG, "plugin $pluginId using $command command（path），startminimizedeploy...")
                        statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_virtual_plugin_detected, command)))

                        val terminal = Terminal.getInstance(context)
                        val pluginShortName = pluginId.split("/").last()
                        val sessionId = terminal.createSession("deploy-$pluginShortName")
                        if (sessionId == null) {
                            statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_cannot_create_terminal)))
                            return@withContext false
                        }

                        try {
                            val pluginHomeDir = "~/mcp_plugins"
                            val pluginDir = "$pluginHomeDir/${pluginId.split("/").last()}"
                            statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_creating_directory, pluginDir)))

                            val mkdirExecuted = terminal.executeCommand(sessionId, "mkdir -p $pluginDir")
                            if (mkdirExecuted == null) {
                                statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_create_directory_failed)))
                                return@withContext false
                            }

                            AppLogger.d(TAG, "pathplugin $pluginId minimizedeploydone")
                            statusCallback(DeploymentStatus.Success(context.getString(R.string.mcp_deployment_minimal_complete, command)))
                            return@withContext true
                        } finally {
                            kotlinx.coroutines.delay(2000L)
                            terminal.closeSession(sessionId)
                            AppLogger.d(TAG, "plugindeploydone, alreadyoffwill: $sessionId")
                        }
                    }

                    val pluginDir = File(pluginPath)
                    if (!pluginDir.exists() || !pluginDir.isDirectory) {
                        AppLogger.e(TAG, "plugindirectorynotin: $pluginPath")
                        statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_plugin_not_exist, pluginPath)))
                        return@withContext false
                    }

                    val pluginMetadata = mcpLocalServer.getPluginMetadata(pluginId)
                    val marketConfig = pluginMetadata?.marketConfig
                    
                    val configGenerator = MCPConfigGenerator()
                    
                    val mcpConfig: String
                    
                    if (!marketConfig.isNullOrBlank()) {
                        AppLogger.d(TAG, "usingconfigurationdeployplugin: $pluginId")
                        statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_using_market_config)))
                        mcpConfig = marketConfig
                    } else {
                        AppLogger.d(TAG, "configuration，itemdoneconfiguration: $pluginId")
                        
                        val projectAnalyzer = MCPProjectAnalyzer()
                        val readmeFile = projectAnalyzer.findReadmeFile(pluginDir)
                        val readmeContent = readmeFile?.readText() ?: ""

                        statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_analyzing_structure)))
                        val projectStructure = projectAnalyzer.analyzeProjectStructure(pluginDir, readmeContent)

                        val pluginHomeDir = "~/mcp_plugins"
                        val pluginDirPath = "$pluginHomeDir/${pluginId.split("/").last()}"

                        mcpConfig = configGenerator.generateMcpConfig(
                            pluginId,
                            projectStructure,
                            environmentVariables,
                            pluginDirPath
                        )
                    }

                    // saveMCPconfiguration
                    statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_saving_config)))

                    val configSaveResult = saveMCPConfigToLocalServer(mcpLocalServer, pluginId, mcpConfig)

                    if (!configSaveResult) {
                        AppLogger.e(TAG, "saveMCPconfigurationfailed: $pluginId")
                        statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_save_config_failed)))
                        return@withContext false
                    }

                    AppLogger.d(TAG, "usingcustomcommand: $customCommands")

                    return@withContext executeDeployCommands(
                            pluginId,
                            pluginPath,
                            customCommands,
                            statusCallback,
                            configGenerator.extractServerNameFromConfig(mcpConfig)
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "usingcustomcommanddeploypluginwhenoutwrong", e)
                    statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_error, e.message ?: "")))
                    return@withContext false
                }
            }

    /**
     *
     * @param pluginId pluginID
     * @param pluginPath pluginpath
     */
    suspend fun getDeployCommands(pluginId: String, pluginPath: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val pluginDir = File(pluginPath)
            if (!pluginDir.exists() || !pluginDir.isDirectory) {
                AppLogger.e(TAG, "plugindirectorynotin: $pluginPath")
                return@withContext emptyList()
            }

            val projectAnalyzer = MCPProjectAnalyzer()

            val readmeFile = projectAnalyzer.findReadmeFile(pluginDir)
            val readmeContent = readmeFile?.readText() ?: ""

            val projectStructure = projectAnalyzer.analyzeProjectStructure(pluginDir, readmeContent)

            val commandGenerator = MCPCommandGenerator()

            val deployCommands = commandGenerator.generateDeployCommands(projectStructure, readmeContent)
            if (deployCommands.isEmpty()) {
                AppLogger.e(TAG, "noneconfirme.g.deploythisplugin: $pluginId")
                return@withContext emptyList()
            }

            return@withContext deployCommands
        } catch (e: Exception) {
            AppLogger.e(TAG, "pluginwhenoutwrong: ${e.message}", e)
            return@withContext emptyList()
        }
    }

    /**
     */
    private suspend fun executeDeployCommands(
            pluginId: String,
            pluginPath: String,
            deployCommands: List<String>,
            statusCallback: (DeploymentStatus) -> Unit,
            serverName: String?
    ): Boolean = withContext(Dispatchers.IO) {
        var sessionId: String? = null
        var deploySuccess = false
        try {
            val terminal = Terminal.getInstance(context)
            val pluginShortName = pluginId.split("/").last()
            sessionId = terminal.createSession("deploy-$pluginShortName")
            if (sessionId == null) {
                statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_cannot_create_terminal)))
                return@withContext false
            }

            AppLogger.d(TAG, "forplugin $pluginId createindependentdeploysession: $sessionId")

            val pluginHomeDir = "~/mcp_plugins"
            val pluginDir = "$pluginHomeDir/${pluginId.split("/").last()}"

            // firstcreateplugindirectory
            statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_creating_directory, pluginDir)))

            val mkdirExecuted = terminal.executeCommand(sessionId, "mkdir -p $pluginDir")
            if (mkdirExecuted == null) {
                statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_create_directory_failed)))
                return@withContext false
            }

            statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_copying_files)))

            val terminalPluginPath = if (pluginPath.startsWith("/storage/")) {
                pluginPath.replace("/storage/emulated/0", "/sdcard")
            } else if (pluginPath.startsWith("/sdcard")) {
                pluginPath
            } else {
                pluginPath
            }

            val toolHandler = AIToolHandler.getInstance(context)
            val copyTool = AITool(
                name = "copy_file",
                parameters = listOf(
                    ToolParameter("source", terminalPluginPath),
                    ToolParameter("destination", pluginDir),
                    ToolParameter("source_environment", "android"),
                    ToolParameter("dest_environment", "linux"),
                    ToolParameter("recursive", "true")
                )
            )
            
            val copyResult = toolHandler.executeTool(copyTool)
            if (!copyResult.success) {
                statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_copy_failed, copyResult.error ?: "")))
                return@withContext false
            }
            AppLogger.d(TAG, "successcopyplugindirectory: $terminalPluginPath -> $pluginDir")

            statusCallback(DeploymentStatus.InProgress(context.getString(R.string.mcp_deployment_switching_directory)))

            val cdExecuted = terminal.executeCommand(sessionId, "cd $pluginDir")
            if (cdExecuted == null) {
                statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_switch_failed)))
                return@withContext false
            }

            for ((index, command) in deployCommands.withIndex()) {
                if (command.contains("python -m") ||
                                (command.contains("node ") &&
                                        !command.contains(
                                                "node ./node_modules/typescript"
                                        )) ||
                                command.contains("npm start") ||
                                command.startsWith("#")
                ) {
                    continue
                }

                val cleanCommand = command.trim()
                if (cleanCommand.isBlank()) continue

                val isNonCriticalCommand =
                        cleanCommand.contains("pnpm config set") ||
                                cleanCommand.contains("|| true") ||
                                cleanCommand.contains("pnpm install -g") ||
                                cleanCommand.startsWith("pnpm config")

                statusCallback(
                        DeploymentStatus.InProgress(
                                context.getString(R.string.mcp_deployment_executing_command, index + 1, deployCommands.size, cleanCommand)
                        )
                )
                AppLogger.d(TAG, "command (${index + 1}/${deployCommands.size}): $cleanCommand")

                val commandExecuted = terminal.executeCommand(sessionId, cleanCommand)

                if (commandExecuted != null) {
                    emitCommandOutput(commandExecuted, statusCallback)
                }

                // ifcommandfailed
                if (commandExecuted == null) {
                    if (isNonCriticalCommand) {
                        AppLogger.w(TAG, "offkeycommandfailed，willcontinuedeploy: $cleanCommand")
                        statusCallback(
                                DeploymentStatus.InProgress(
                                        context.getString(R.string.mcp_deployment_non_critical_failed, cleanCommand)
                                )
                        )
                    } else {
                        AppLogger.e(TAG, "commandfailed: $cleanCommand")
                        statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_command_failed, cleanCommand)))
                        return@withContext false
                    }
                }
            }

            // builddeploysuccessmessage
            val finalServerName = serverName ?: pluginId.split("/").last().lowercase()
            val currentTime = System.currentTimeMillis()
            val deployTime = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(currentTime))

            val successMessage = context.getString(
                R.string.mcp_deployment_success,
                pluginId,
                pluginDir,
                finalServerName,
                deployTime
            )

            AppLogger.d(TAG, "plugin $pluginId deploydone")
            statusCallback(DeploymentStatus.Success(successMessage))
            deploySuccess = true
            return@withContext true
        } catch (e: Exception) {
            AppLogger.e(TAG, "deploycommandwhenoutwrong", e)
            statusCallback(DeploymentStatus.Error(context.getString(R.string.mcp_deployment_error, e.message ?: "")))
            return@withContext false
        } finally {
            sessionId?.let {
                try {
                    val delayTime = if (deploySuccess) 2000L else 3000L
                    kotlinx.coroutines.delay(delayTime)
                    Terminal.getInstance(context).closeSession(it)
                    AppLogger.d(TAG, "deploy${if (deploySuccess) "done" else "failed"}，alreadyoffsession: $it")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "offdeploysessionwhenoutwrong: ${e.message}")
                }
            }
        }
    }

    /**
     */
    private suspend fun saveMCPConfigToLocalServer(
        mcpLocalServer: MCPLocalServer,
        pluginId: String,
        mcpConfigJson: String
    ): Boolean {
        return try {
            val jsonObject = JsonParser.parseString(mcpConfigJson).asJsonObject
            val mcpServers = jsonObject.getAsJsonObject("mcpServers")

            if (mcpServers != null && mcpServers.size() > 0) {
                val serverName = mcpServers.keySet().first()
                val serverConfig = mcpServers.getAsJsonObject(serverName)

                val command = serverConfig.get("command")?.asString ?: "python"
                val args = serverConfig.getAsJsonArray("args")?.map { it.asString } ?: emptyList()
                val disabled = serverConfig.get("disabled")?.asBoolean ?: false
                val autoApprove = serverConfig.getAsJsonArray("autoApprove")?.map { it.asString } ?: emptyList()

                val env = mutableMapOf<String, String>()
                serverConfig.getAsJsonObject("env")?.let { envObject ->
                    envObject.keySet().forEach { key ->
                        env[key] = envObject.get(key).asString
                    }
                }

                AppLogger.d(TAG, "parseMCPconfiguration - service: $serverName, command: $command, parameters: $args")

                mcpLocalServer.addOrUpdateMCPServer(
                    serverId = pluginId,
                    command = command,
                    args = args,
                    env = env,
                    disabled = disabled,
                    autoApprove = autoApprove
                )

                true
            } else {
                AppLogger.e(TAG, "MCPconfigurationmediumtoserviceconfiguration")
                false
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "parseandsaveMCPconfigurationfailed", e)
            false
        }
    }
}
