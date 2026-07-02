package com.twent.core.tools.mcp

import android.content.Context
import com.twent.core.tools.LocalizedText
import com.twent.core.tools.PackageTool
import com.twent.core.tools.PackageToolParameter
import com.twent.core.tools.ToolPackage
import com.twent.data.mcp.plugins.MCPBridgeClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

/**
 *
 */
@Serializable
data class MCPPackage(
        val serverConfig: MCPServerConfig,
        val mcpTools: List<MCPTool> = emptyList()
) {
    companion object {
        private const val TAG = "MCPPackage"

        /**
         *
         * @param context appcontext
         */
        fun fromServer(context: Context, serverConfig: MCPServerConfig): MCPPackage? {
            val bridgeClient = MCPBridgeClient(context, serverConfig.name)
            com.twent.util.AppLogger.d(TAG, "currentlytoMCPservice: ${serverConfig.name}")

            try {
                val connected = runBlocking { bridgeClient.connect() }
                if (!connected) {
                    com.twent.util.AppLogger.w(TAG, "nonetoMCPservice: ${serverConfig.name}")
                    return null
                }

                com.twent.util.AppLogger.d(TAG, "successtoMCPservice: ${serverConfig.name}，startgettoollist")

                // gettoollist
                val jsonTools = runBlocking { bridgeClient.getTools() }
                if (jsonTools.isEmpty()) {
                    com.twent.util.AppLogger.w(TAG, "MCPservice ${serverConfig.name} tool")
                    com.twent.util.AppLogger.d(TAG, "createnotincludingtoolMCP - serviceconnectedtool")
                    return MCPPackage(serverConfig, emptyList())
                }

                com.twent.util.AppLogger.d(TAG, "successfromMCPserviceget ${jsonTools.size} tool")

                val mcpTools =
                        jsonTools.mapNotNull { jsonTool ->
                            try {
                                val name = jsonTool.optString("name", "")

                                val description = jsonTool.optString("description", "")

                                if (name.isEmpty()) return@mapNotNull null

                                val params = mutableListOf<MCPToolParameter>()
                                val inputSchema = jsonTool.optJSONObject("inputSchema")
                                val propertiesObj = inputSchema?.optJSONObject("properties")
                                val requiredArray = inputSchema?.optJSONArray("required")

                                propertiesObj?.keys()?.forEach { paramName ->
                                    val paramObj = propertiesObj.optJSONObject(paramName)
                                    if (paramObj != null) {
                                        val paramDescription = paramObj.optString("description", "")
                                        val paramType = paramObj.optString("type", "string")
                                        val paramRequired =
                                                requiredArray?.let { required ->
                                                    (0 until required.length()).any {
                                                        required.optString(it) == paramName
                                                    }
                                                }
                                                        ?: false

                                        params.add(
                                                MCPToolParameter(
                                                        name = paramName,
                                                        description = paramDescription,
                                                        type = paramType,
                                                        required = paramRequired
                                                )
                                        )
                                    }
                                }

                                MCPTool(name, description, params)
                            } catch (e: Exception) {
                                com.twent.util.AppLogger.e(TAG, "parseMCPtoolwhenoutwrong: ${e.message}")
                                null
                            }
                        }

                com.twent.util.AppLogger.d(TAG, "successcreateMCP，including ${mcpTools.size} tool，")
                return MCPPackage(serverConfig, mcpTools)
            } catch (e: Exception) {
                com.twent.util.AppLogger.e(TAG, "createMCPwhenoutwrong: ${e.message}", e)
                bridgeClient.disconnect()
                return null
            }
        }
    }

    fun toToolPackage(): ToolPackage {
        val tools =
                mcpTools.map { mcpTool ->
                    val params =
                            mcpTool.parameters.map { mcpParam ->
                                PackageToolParameter(
                                        name = mcpParam.name,
                                        description = LocalizedText.of(mcpParam.description),
                                        required = mcpParam.required,
                                        type = mcpParam.type
                                )
                            }

                    PackageTool(
                            name = mcpTool.name, // onlyusingtool
                            description = LocalizedText.of(mcpTool.description),
                            parameters = params,
                            script = generateScriptPlaceholder(serverConfig.name, mcpTool.name)
                    )
                }

        return ToolPackage(
                name = serverConfig.name, // usingservicename，notaddmcp:front
                description = LocalizedText.of(serverConfig.description),
                tools = tools
        )
    }

    private fun generateScriptPlaceholder(serverName: String, toolName: String): String {
        return """
            /* MCPJS
            {
                "serverName": "$serverName",
                "toolName": "$toolName",
                "endpoint": "${serverConfig.endpoint}"
            }
            */
        """.trimIndent()
    }
}
