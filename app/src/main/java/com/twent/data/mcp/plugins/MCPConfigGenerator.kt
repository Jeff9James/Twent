package com.twent.data.mcp.plugins

import com.twent.util.AppLogger
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 *
 */
class MCPConfigGenerator {

    companion object {
        private const val TAG = "MCPConfigGenerator"
    }

    /**
     *
     * @param pluginId pluginID
     * @param environmentVariables environmentvariableskeyvaluepair
     * @return MCPconfigurationJSON
     */
    fun generateMcpConfig(
            pluginId: String,
            projectStructure: ProjectStructure,
            environmentVariables: Map<String, String> = emptyMap(),
            pluginDirPath: String? = null
    ): String {
        var finalConfigJson: JsonObject? = null
        var existingServerName: String? = null

        if (projectStructure.configExample != null) {
            try {
                // verifyJSONyesnovalid
                val jsonObject = JsonParser.parseString(projectStructure.configExample).asJsonObject
                if (jsonObject.has("mcpServers")) {
                    finalConfigJson = jsonObject
                    AppLogger.d(TAG, "fromconfigurationtovalidconfigurationJSON")

                    val mcpServers = jsonObject.getAsJsonObject("mcpServers")
                    if (mcpServers.size() > 0) {
                        existingServerName = mcpServers.keySet().firstOrNull()
                        AppLogger.d(TAG, "fromconfigurationtoservicename: $existingServerName")
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "parseconfigurationfailed，willusingdoneconfiguration", e)
            }
        }

        val serverName = pluginId
        AppLogger.d(TAG, "usingservicename: $serverName")

        if (finalConfigJson == null || projectStructure.type == ProjectType.TYPESCRIPT) {
            val configJson = finalConfigJson ?: JsonObject()
            var mcpServersJson: JsonObject

            if (configJson.has("mcpServers")) {
                mcpServersJson = configJson.getAsJsonObject("mcpServers")
            } else {
                mcpServersJson = JsonObject()
                configJson.add("mcpServers", mcpServersJson)
            }

            var serverJson: JsonObject

            if (mcpServersJson.has(serverName)) {
                serverJson = mcpServersJson.getAsJsonObject(serverName)
            } else {
                serverJson = JsonObject()
                mcpServersJson.add(serverName, serverJson)
            }

            when (projectStructure.type) {
                ProjectType.PYTHON -> {
                    if (!serverJson.has("command")) {
                        val pythonCommand = if (pluginDirPath != null) {
                            "$pluginDirPath/venv/bin/python"
                        } else {
                            "python"
                        }
                        serverJson.addProperty("command", pythonCommand)
                        AppLogger.d(TAG, "Python itemusingcommand: $pythonCommand")
                    }

                    if (!serverJson.has("args")) {
                        val argsArray = com.google.gson.JsonArray()
                        argsArray.add("-m")
                        val moduleName =
                                projectStructure.pythonPackageName
                                        ?: projectStructure.mainPythonModule
                                                ?: pluginId.replace("-", "_").lowercase()
                        argsArray.add(moduleName)
                        AppLogger.d(TAG, "Python itemusingmodule: $moduleName (: ${when {
                            projectStructure.pythonPackageName != null -> "pyproject.toml"
                            projectStructure.mainPythonModule != null -> "mainPythonModule"
                            else -> "pluginId"
                        }})")
                        serverJson.add("args", argsArray)
                    }
                }
                ProjectType.TYPESCRIPT -> {
                    serverJson.addProperty("command", "node")

                    if (!serverJson.has("args") || finalConfigJson != null) {
                        val argsArray = com.google.gson.JsonArray()

                        val outDir = projectStructure.tsConfigOutDir ?: "dist"
                        val rootDir = projectStructure.tsConfigRootDir ?: "src"

                        AppLogger.d(TAG, "TypeScriptcompileconfiguration - outDir: $outDir, rootDir: $rootDir")

                        val mainTsFile = projectStructure.mainTsFile
                        if (mainTsFile != null) {
                            val normalizedRootDir = if (rootDir.isNullOrEmpty()) "" else rootDir
                            
                            val compiledPath = when {
                                normalizedRootDir.isEmpty() -> {
                                    val relativePath = mainTsFile.removePrefix("src/")
                                    val jsFile = relativePath.replace(".ts", ".js")
                                    "$outDir/$jsFile"
                                }
                                mainTsFile.startsWith("$normalizedRootDir/") -> {
                                    mainTsFile
                                        .removePrefix("$normalizedRootDir/")
                                        .replace(".ts", ".js")
                                        .let { "$outDir/$it" }
                                }
                                mainTsFile.startsWith("src/") && normalizedRootDir == "src" -> {
                                    mainTsFile
                                        .removePrefix("src/")
                                        .replace(".ts", ".js")
                                        .let { "$outDir/$it" }
                                }
                                else -> {
                                    val jsFile = mainTsFile.replace(".ts", ".js")
                                    "$outDir/$jsFile"
                                }
                            }
                            
                            argsArray.add(compiledPath)
                            AppLogger.d(TAG, "TypeScriptcompilepath: $mainTsFile (rootDir=$normalizedRootDir) -> $compiledPath")
                        } else {
                            argsArray.add("$outDir/index.js")
                            AppLogger.d(TAG, "usingdefaultcompilepath: $outDir/index.js")
                        }

                        serverJson.add("args", argsArray)
                    }
                }
                ProjectType.NODEJS -> {
                    if (!serverJson.has("command")) {
                        serverJson.addProperty("command", "node")
                    }

                    if (!serverJson.has("args")) {
                        val argsArray = com.google.gson.JsonArray()
                        val mainFile = projectStructure.mainJsFile ?: "index.js"
                        argsArray.add(mainFile)
                        serverJson.add("args", argsArray)
                    }
                }
                else -> {
                    if (!serverJson.has("command")) {
                        val pythonCommand = if (pluginDirPath != null) {
                            "$pluginDirPath/venv/bin/python"
                        } else {
                            "python"
                        }
                        serverJson.addProperty("command", pythonCommand)
                        AppLogger.d(TAG, "UNKNOWN itemtypeusingcommand: $pythonCommand")
                    }

                    if (!serverJson.has("args")) {
                        val argsArray = com.google.gson.JsonArray()
                        argsArray.add("-m")
                        argsArray.add(pluginId.replace("-", "_").lowercase())
                        serverJson.add("args", argsArray)
                    }
                }
            }


            if (!serverJson.has("autoApprove")) {
                val autoApproveArray = com.google.gson.JsonArray()
                serverJson.add("autoApprove", autoApproveArray)
            }

            // addenvironmentvariablesconfiguration
            if (environmentVariables.isNotEmpty()) {
                val envJson = JsonObject()
                for ((key, value) in environmentVariables) {
                    envJson.addProperty(key, value)
                }
                serverJson.add("env", envJson)
                AppLogger.d(TAG, "alreadyaddenvironmentvariablesconfiguration: ${environmentVariables.keys}")
            } else if (!serverJson.has("env")) {
                serverJson.add("env", JsonObject())
            }

            finalConfigJson = configJson
        }

        if (finalConfigJson == null) {
            finalConfigJson = JsonObject()
            val mcpServersJson = JsonObject()
            finalConfigJson.add("mcpServers", mcpServersJson)
        }

        val gson = GsonBuilder().setPrettyPrinting().create()
        return gson.toJson(finalConfigJson)
    }

    /**
     *
     * @param pluginId pluginID
     * @param config configurationcontent
     * @return saveresult
     */
    fun saveMcpConfig(pluginId: String, config: String, serverPath: String): Boolean {
        try {
            val pluginDir = File(serverPath, "plugins/$pluginId")
            if (!pluginDir.exists()) {
                pluginDir.mkdirs()
            }

            val configFile = File(pluginDir, "config.json")
            configFile.writeText(config)

            AppLogger.d(TAG, "alreadysaveconfigurationto: ${configFile.absolutePath}")
            return true
        } catch (e: Exception) {
            AppLogger.e(TAG, "saveconfigurationfailed: $pluginId", e)
            return false
        }
    }

    /**
     *
     * @param configJson configurationJSON
     */
    fun extractServerNameFromConfig(configJson: String): String? {
        if (configJson.isBlank()) return null

        try {
            val jsonObject = JsonParser.parseString(configJson).asJsonObject
            val mcpServers = jsonObject.getAsJsonObject("mcpServers")
            return mcpServers?.keySet()?.firstOrNull()
        } catch (e: Exception) {
            AppLogger.e(TAG, "parseconfigurationJSONfailed", e)
            return null
        }
    }

    /**
     *
     * @param configJson configurationJSON
     */
    fun extractEnvironmentVariables(configJson: String): Map<String, String> {
        try {
            val jsonObject = JsonParser.parseString(configJson).asJsonObject
            if (jsonObject.has("mcpServers")) {
                val mcpServers = jsonObject.getAsJsonObject("mcpServers")
                if (mcpServers.size() > 0) {
                    val serverName = mcpServers.keySet().firstOrNull() ?: return emptyMap()
                    val server = mcpServers.getAsJsonObject(serverName)

                    if (server.has("env")) {
                        val envObject = server.getAsJsonObject("env")
                        val result = mutableMapOf<String, String>()

                        envObject.keySet().forEach { key ->
                            result[key] = envObject.get(key).asString
                        }

                        return result
                    }
                }
            }
            return emptyMap()
        } catch (e: Exception) {
            AppLogger.e(TAG, "environmentvariablesfailed", e)
            return emptyMap()
        }
    }
}
