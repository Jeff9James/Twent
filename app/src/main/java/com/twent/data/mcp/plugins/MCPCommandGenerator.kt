package com.twent.data.mcp.plugins

import com.twent.util.AppLogger
import java.io.File

/**
 *
 */
class MCPCommandGenerator {

    companion object {
        private const val TAG = "MCPCommandGenerator"
    }

    /**
     *
     * @return deploycommandlist
     */
    fun generateDeployCommands(
            projectStructure: ProjectStructure,
            readmeContent: String = ""
    ): List<String> {
        val commands = mutableListOf<String>()

        when (projectStructure.type) {
            ProjectType.PYTHON -> {
                commands.add("python3 -m venv venv")
                commands.add("source venv/bin/activate")
                val pipInstallCommand = findSpecificPipInstallCommand(readmeContent)

                if (pipInstallCommand != null) {
                    AppLogger.d(TAG, "usingREADMEmediumpipinstallcommand: $pipInstallCommand")
                    commands.add(pipInstallCommand)
                } else {
                    if (projectStructure.hasRequirementsTxt) {
                    commands.add("pip install -r requirements.txt")
                    }
                    
                    if (projectStructure.hasPyprojectToml || projectStructure.hasSetupPy) {
                        commands.add("pip install -e .")
                    } else if (projectStructure.hasRequirementsTxt) {
                        commands.add("pip install -e . || echo 'Package install skipped'")
                } else {
                    val packageName = extractPackageNameFromDirectory(projectStructure)
                    if (packageName != null) {
                        commands.add("pip install $packageName")
                        }
                    }
                }
            }
            ProjectType.TYPESCRIPT -> {
                if (projectStructure.hasPackageJson) {
                    // Use official npm registry
                    commands.add("pnpm config set registry https://registry.npmjs.org")
                    commands.add("# iffailed，willcontinueusingdefault")

                    commands.add("pnpm install --ignore-scripts")

                    if (projectStructure.packageJsonScripts != null) {
                        val scripts = projectStructure.packageJsonScripts

                        if (scripts.has("prepare")) {
                            val prepareScript = scripts.getString("prepare")

                            if (prepareScript.startsWith("pnpm run ")) {
                                val targetScript = prepareScript.substring(9).trim()
                                if (scripts.has(targetScript)) {
                                    val actualScript = scripts.getString(targetScript)

                                    val command = convertNpmScriptToDirectCommand(actualScript)
                                    commands.add(command)
                                }
                            } else {
                                val command = convertNpmScriptToDirectCommand(prepareScript)
                                commands.add(command)
                            }
                        }
                        else if (scripts.has("build")) {
                            val buildScript = scripts.getString("build")

                            val command = convertNpmScriptToDirectCommand(buildScript)
                            commands.add(command)
                        }
                        else if (scripts.has("compile")) {
                            val compileScript = scripts.getString("compile")

                            val command = convertNpmScriptToDirectCommand(compileScript)
                            commands.add(command)
                        }
                        // finallychecktscscript
                        else if (scripts.has("tsc")) {
                            val tscScript = scripts.getString("tsc")

                            val command = convertNpmScriptToDirectCommand(tscScript)
                            commands.add(command)
                        } else {
                            commands.add(
                                    "node ./node_modules/typescript/bin/tsc -p ./tsconfig.json"
                            )
                        }
                    } else if (projectStructure.hasTypeScriptDependency) {
                        commands.add("pnpm exec tsc -p ./tsconfig.json")
                    } else if (projectStructure.hasTsConfig) {
                        commands.add("pnpm add typescript --save-dev || true")
                        commands.add("pnpm exec tsc -p ./tsconfig.json")
                    }

                    val mainTsFile = projectStructure.mainTsFile
                    if (mainTsFile != null) {
                        if (projectStructure.configExample != null) {
                        } else {
                            commands.add("# TypeScriptcompilebackcancanneedwant: node dist/index.js orsimilarcommand")
                        }
                    }
                }
            }
            ProjectType.NODEJS -> {
                if (projectStructure.hasPackageJson) {
                    // Use official npm registry
                    commands.add("pnpm config set registry https://registry.npmjs.org")
                    commands.add("pnpm install")
                }

                val mainFile = projectStructure.mainJsFile
                if (mainFile != null) {
                    commands.add("node $mainFile")
                } else {
                    commands.add("pnpm start")
                }
            }
            ProjectType.UNKNOWN -> {
                AppLogger.w(TAG, "noneconfirmitemtype，universalcommand")
            }
        }

        return commands
    }

    private fun findSpecificPipInstallCommand(readmeContent: String): String? {
        if (readmeContent.isBlank()) return null

        val pipInstallRegex =
                "(?:```[\\s\\S]*?)?pip install\\s+[\\w\\-_\\.]+(?:[\\s\\S]*?```)?".toRegex()
        val pipMatches = pipInstallRegex.findAll(readmeContent)

        for (match in pipMatches) {
            val command = match.value
            val cleanCommand = command.replace("```", "").replace("`", "").trim()

            if (cleanCommand.startsWith("pip install") &&
                            !cleanCommand.contains("pip install .") &&
                            !cleanCommand.contains("pip install -r") &&
                            !cleanCommand.contains("pip install -e")
            ) {
                return cleanCommand
            }
        }

        return null
    }

    private fun extractPackageNameFromDirectory(projectStructure: ProjectStructure): String? {
        val pluginDir = File(projectStructure.mainPythonModule ?: "").parentFile?.parentFile
        val dirName = pluginDir?.name ?: return null

        return when {
            dirName.startsWith("mcp-server-") -> dirName
            dirName.startsWith("mcp_server_") -> dirName
            dirName.contains("mcp") && dirName.contains("server") -> {
                "mcp-server-" +
                        dirName.replace("mcp-server-", "")
                                .replace("mcp_server_", "")
                                .replace("mcp-", "")
                                .replace("mcp_", "")
                                .replace("_server", "")
                                .replace("-server", "")
                                .lowercase()
            }
            else -> null
        }
    }

    private fun convertNpmScriptToDirectCommand(scriptContent: String): String {
        if (scriptContent.contains("&&")) {
            val commands = scriptContent.split("&&").map { it.trim() }
            return commands
                    .map { command -> processIndividualCommand(command) }
                    .joinToString(" && ")
        }

        return processIndividualCommand(scriptContent)
    }

    private fun processIndividualCommand(command: String): String {
        var result = command

        val pnpmRunRegex = "pnpm\\s+run\\s+([\\w\\-]+)".toRegex()
        val pnpmRunMatch = pnpmRunRegex.find(result)
        if (pnpmRunMatch != null) {
            val scriptName = pnpmRunMatch.groupValues[1]
            return "##PNPM_RUN_SCRIPT:$scriptName##"
        }

        if (result.contains("tsc ") || result == "tsc") {
            result = result.replace("tsc", "pnpm exec tsc")

            if (!result.contains("-p ") && !result.contains("--project ")) {
                result += " -p ./tsconfig.json"
            }
        }

        if (result.contains("npx tsc")) {
            result = result.replace("npx tsc", "pnpm exec tsc")

            if (!result.contains("-p ") && !result.contains("--project ")) {
                result += " -p ./tsconfig.json"
            }
        }

        if (result.contains("shx ")) {
            result = result.replace("shx ", "pnpm exec shx ")
        }

        val npxRegex = "npx\\s+([\\w\\-]+)".toRegex()
        result =
                npxRegex.replace(result) { matchResult ->
                    val packageName = matchResult.groupValues[1]
                    "pnpm exec $packageName"
                }

        return result
    }
}
