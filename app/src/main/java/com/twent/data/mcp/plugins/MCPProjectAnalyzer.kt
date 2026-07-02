package com.twent.data.mcp.plugins

import com.twent.util.AppLogger
import java.io.File
import org.json.JSONObject

/**
 *
 */
class MCPProjectAnalyzer {

    companion object {
        private const val TAG = "MCPProjectAnalyzer"

        private val CODE_BLOCK_REGEX = "```(?:bash|shell|cmd|sh|json)?([\\s\\S]*?)```".toRegex()

        private val JSON_CONFIG_REGEX = "\\{[\\s\\S]*?\"mcpServers\"[\\s\\S]*?\\}".toRegex()
    }

    /**
     *
     * @param pluginDir plugindirectory
     * @param readmeContent READMEcontent
     */
    fun analyzeProjectStructure(pluginDir: File, readmeContent: String): ProjectStructure {
        val hasRequirementsTxt = File(pluginDir, "requirements.txt").exists()
        val hasPyprojectToml = File(pluginDir, "pyproject.toml").exists()
        val hasSetupPy = File(pluginDir, "setup.py").exists()
        val hasPackageJson = File(pluginDir, "package.json").exists()
        val hasTsConfig = File(pluginDir, "tsconfig.json").exists()

        val pythonFiles =
                pluginDir.listFiles { file -> file.extension.equals("py", ignoreCase = true) }
        val jsFiles = pluginDir.listFiles { file -> file.extension.equals("js", ignoreCase = true) }
        val tsFiles =
                pluginDir.listFiles { file ->
                    file.extension.equals("ts", ignoreCase = true) ||
                            file.extension.equals("tsx", ignoreCase = true)
                }
        val hasTsFiles = tsFiles != null && tsFiles.isNotEmpty()

        val mainPythonModule = findMainPythonModule(pluginDir, pythonFiles)
        val mainJsFile = findMainJsFile(pluginDir, jsFiles)
        val mainTsFile = findMainTsFile(pluginDir, tsFiles)

        var hasTypeScriptDependency = false
        var packageJsonContent: String? = null
        var packageJsonScripts: JSONObject? = null

        if (hasPackageJson) {
            val packageJsonFile = File(pluginDir, "package.json")
            try {
                packageJsonContent = packageJsonFile.readText()
                val packageJson = JSONObject(packageJsonContent)

                val dependencies = packageJson.optJSONObject("dependencies")
                val devDependencies = packageJson.optJSONObject("devDependencies")

                if (dependencies != null &&
                                (dependencies.has("typescript") || dependencies.has("ts-node"))
                ) {
                    hasTypeScriptDependency = true
                } else if (devDependencies != null &&
                                (devDependencies.has("typescript") ||
                                        devDependencies.has("ts-node"))
                ) {
                    hasTypeScriptDependency = true
                }

                val scripts = packageJson.optJSONObject("scripts")
                if (scripts != null) {
                    packageJsonScripts = scripts
                    for (key in scripts.keys()) {
                        val value = scripts.optString(key)
                        if (value.contains("tsc") ||
                                        value.contains("ts-node") ||
                                        value.contains("typescript")
                        ) {
                            hasTypeScriptDependency = true
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "parsepackage.jsonfailed", e)
            }
        }

        var tsConfigOutDir: String? = null
        var tsConfigRootDir: String? = null
        var tsConfigContent: String? = null

        if (hasTsConfig) {
            val tsConfigInfo = parseTsConfig(pluginDir)
            tsConfigOutDir = tsConfigInfo.first
            tsConfigRootDir = tsConfigInfo.second
            tsConfigContent = tsConfigInfo.third
        }

        val pythonPackageName = if (hasPyprojectToml) {
            parsePyprojectToml(pluginDir)
        } else {
            null
        }

        val configExample = extractConfigExample(readmeContent)

        val projectType =
                when {
                    hasTsConfig || hasTsFiles || hasTypeScriptDependency -> ProjectType.TYPESCRIPT
                    hasPackageJson || (jsFiles != null && jsFiles.isNotEmpty()) ->
                            ProjectType.NODEJS
                    hasRequirementsTxt ||
                            hasPyprojectToml ||
                            hasSetupPy ||
                            (pythonFiles != null && pythonFiles.isNotEmpty()) -> ProjectType.PYTHON
                    else -> ProjectType.UNKNOWN
                }

        val validatedConfigExample = validateConfigExample(configExample, projectType)

        return ProjectStructure(
                type = projectType,
                hasRequirementsTxt = hasRequirementsTxt,
                hasPyprojectToml = hasPyprojectToml,
                hasSetupPy = hasSetupPy,
                hasPackageJson = hasPackageJson,
                hasTsConfig = hasTsConfig,
                mainPythonModule = mainPythonModule,
                mainJsFile = mainJsFile,
                mainTsFile = mainTsFile,
                hasTsFiles = hasTsFiles,
                configExample = validatedConfigExample,
                moduleNameFromConfig = null,  // already，nowinusing pythonPackageName
                hasTypeScriptDependency = hasTypeScriptDependency,
                packageJsonScripts = packageJsonScripts,
                packageJsonContent = packageJsonContent,
                tsConfigOutDir = tsConfigOutDir,
                tsConfigRootDir = tsConfigRootDir,
                tsConfigContent = tsConfigContent,
                pythonPackageName = pythonPackageName
        )
    }

    private fun parseTsConfig(pluginDir: File): Triple<String?, String?, String?> {
        val tsConfigFile = File(pluginDir, "tsconfig.json")
        if (!tsConfigFile.exists()) {
            return Triple(null, null, null)
        }

        try {
            val tsConfigContent = tsConfigFile.readText()

            val contentWithoutComments =
                    tsConfigContent
                            .replace(Regex("//.*"), "") // simple
                            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "") // many

            val tsConfig = JSONObject(contentWithoutComments)
            val compilerOptions = tsConfig.optJSONObject("compilerOptions")

            // getoriginalpath
            val rawOutDir = compilerOptions?.optString("outDir")
            val rawRootDir = compilerOptions?.optString("rootDir")
            
            val outDir = rawOutDir?.removePrefix("./")?.removeSuffix("/")?.ifEmpty { null }
            val rootDir = rawRootDir?.removePrefix("./")?.removeSuffix("/")?.ifEmpty { null }

            AppLogger.d(
                    TAG,
                    "parsetsconfig.json - outDir: $outDir (original: $rawOutDir), rootDir: $rootDir (original: $rawRootDir)"
            )

            return Triple(outDir, rootDir, tsConfigContent)
        } catch (e: Exception) {
            AppLogger.e(TAG, "parsetsconfig.jsonfailed", e)
            return Triple(null, null, null)
        }
    }

    private fun parsePyprojectToml(pluginDir: File): String? {
        val pyprojectFile = File(pluginDir, "pyproject.toml")
        if (!pyprojectFile.exists()) {
            return null
        }

        try {
            val content = pyprojectFile.readText()
            AppLogger.d(TAG, "startparse pyproject.toml")

            // e.g.: word_mcp_server = "word_document_server.main:run_server"
            val scriptsSection = """\[project\.scripts\]([\s\S]*?)(?=\n\[|$)""".toRegex().find(content)
            if (scriptsSection != null) {
                val scriptsSectionContent = scriptsSection.groupValues[1]
                val scriptPattern = """^\s*[\w-]+\s*=\s*"([^:"]+)""".toRegex(RegexOption.MULTILINE)
                scriptPattern.find(scriptsSectionContent)?.let { match ->
                    val modulePath = match.groupValues[1].trim()
                    if (modulePath.isNotBlank() && !modulePath.contains("/")) {
                        AppLogger.d(TAG, "from [project.scripts] tomodulepath: $modulePath")
                        return modulePath
                    }
                }
            }

            // e.g.: packages = ["src/excel_mcp"]
            val packagesPattern = """packages\s*=\s*\["([^"]+)"\]""".toRegex()
            packagesPattern.find(content)?.let { match ->
                val packagePath = match.groupValues[1]
                val packageName = packagePath.split('/').last()
                if (packageName.isNotBlank()) {
                    AppLogger.d(TAG, "from packages to: $packageName")
                    return packageName
                }
            }

            val namePattern = """^\s*name\s*=\s*"([^"]+)"\s*$""".toRegex(RegexOption.MULTILINE)
            namePattern.find(content)?.let { match ->
                val projectName = match.groupValues[1]
                val packageName = projectName.replace("-", "_")
                if (packageName.isNotBlank()) {
                    AppLogger.d(TAG, "from [project] name to: $packageName")
                    return packageName
                }
            }

            AppLogger.w(TAG, "nonefrom pyproject.toml ")
            return null
        } catch (e: Exception) {
            AppLogger.e(TAG, "parse pyproject.toml failed", e)
            return null
        }
    }

    private fun findMainPythonModule(pluginDir: File, pythonFiles: Array<File>?): String? {
        val commonEntryFiles = listOf("main.py", "__main__.py", "app.py", "server.py")

        val srcDir = File(pluginDir, "src")
        if (srcDir.exists() && srcDir.isDirectory) {
            val packages = srcDir.listFiles { file -> file.isDirectory }
            packages?.forEach { pkg ->
                val initFile = File(pkg, "__init__.py")
                if (initFile.exists()) {
                    return pkg.name
                }
            }
        }

        commonEntryFiles.forEach { filename ->
            val file = File(pluginDir, filename)
            if (file.exists()) {
                val moduleName = filename.removeSuffix(".py")
                if (moduleName != "__main__") {
                    return moduleName
                } else {
                    return pluginDir.name.replace("-", "_").lowercase()
                }
            }
        }

        val initFile = File(pluginDir, "__init__.py")
        if (initFile.exists()) {
            return pluginDir.name.replace("-", "_").lowercase()
        }

        val dirNameModule = pluginDir.name.replace("-", "_").lowercase()
        val dirNameModuleFile = File(pluginDir, "${dirNameModule}.py")
        if (dirNameModuleFile.exists()) {
            return dirNameModule
        }

        return null
    }

    private fun findMainJsFile(pluginDir: File, jsFiles: Array<File>?): String? {
        val packageJsonFile = File(pluginDir, "package.json")
        if (packageJsonFile.exists()) {
            try {
                val packageJson = JSONObject(packageJsonFile.readText())
                if (packageJson.has("main")) {
                    return packageJson.getString("main")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "parsepackage.jsonfailed", e)
            }
        }

        val commonEntryFiles = listOf("index.js", "server.js", "app.js", "main.js")
        commonEntryFiles.forEach { filename ->
            val file = File(pluginDir, filename)
            if (file.exists()) {
                return filename
            }
        }

        return null
    }

    private fun findMainTsFile(pluginDir: File, tsFiles: Array<File>?): String? {
        val packageJsonFile = File(pluginDir, "package.json")
        if (packageJsonFile.exists()) {
            try {
                val packageJson = JSONObject(packageJsonFile.readText())

                if (packageJson.has("bin")) {
                    val binField = packageJson.get("bin")
                    val binPath = when {
                        binField is String -> binField
                        binField is JSONObject -> binField.keys().asSequence().firstOrNull()?.let { binField.getString(it) }
                        else -> null
                    }
                    if (binPath != null && binPath.endsWith(".js")) {
                        val jsFileName = binPath.substringAfterLast('/')
                        val tsFileName = jsFileName.replace(".js", ".ts")
                        listOf("src/$tsFileName", tsFileName, binPath.replace(".js", ".ts")).forEach { 
                            if (File(pluginDir, it).exists()) return it
                        }
                    } else if (binPath != null && binPath.endsWith(".ts")) {
                        return binPath
                    }
                }

                // checkmainfield
                if (packageJson.has("main")) {
                    val mainField = packageJson.getString("main")
                    if (mainField.endsWith(".ts") || !mainField.contains(".")) {
                        return mainField
                    }
                }

                if (packageJson.has("source") && packageJson.getString("source").endsWith(".ts")) {
                    return packageJson.getString("source")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "parsepackage.jsonfailed", e)
            }
        }

        val srcDir = File(pluginDir, "src")
        if (srcDir.exists() && srcDir.isDirectory) {
            val srcIndexTs = File(srcDir, "index.ts")
            if (srcIndexTs.exists()) {
                return "src/index.ts"
            }

            val srcMainTs = File(srcDir, "main.ts")
            if (srcMainTs.exists()) {
                return "src/main.ts"
            }

            val srcAppTs = File(srcDir, "app.ts")
            if (srcAppTs.exists()) {
                return "src/app.ts"
            }

            val srcServerTs = File(srcDir, "server.ts")
            if (srcServerTs.exists()) {
                return "src/server.ts"
            }
        }

        val commonEntryFiles = listOf("index.ts", "server.ts", "app.ts", "main.ts")
        commonEntryFiles.forEach { filename ->
            val file = File(pluginDir, filename)
            if (file.exists()) {
                return filename
            }
        }

        if (tsFiles != null && tsFiles.isNotEmpty()) {
            return tsFiles[0].name
        }

        return null
    }

    private fun extractConfigExample(readmeContent: String): String? {
        val codeBlocks = CODE_BLOCK_REGEX.findAll(readmeContent)
        for (match in codeBlocks) {
            val codeContent = match.groupValues[1].trim()
            if (codeContent.contains("\"mcpServers\"") ||
                            codeContent.contains("\"command\"") ||
                            codeContent.contains("\"args\"")
            ) {
                return codeContent
            }
        }

        val jsonMatches = JSON_CONFIG_REGEX.findAll(readmeContent)
        jsonMatches.forEach { match ->
            return match.value
        }

        return null
    }

    private fun validateConfigExample(configExample: String?, projectType: ProjectType): String? {
        if (configExample == null) return null

        val lowerCaseConfig = configExample.lowercase()

        if (projectType == ProjectType.TYPESCRIPT || projectType == ProjectType.NODEJS) {
            if (!configExample.contains("@")) {
                AppLogger.w(TAG, "JS/Node/TSitemconfigurationmediumnotto@，thisconfigurationnotcan，alreadythrough")
                return null
            }
        }

        if (projectType == ProjectType.PYTHON) {
            if (lowerCaseConfig.contains("path/to") || lowerCaseConfig.contains("pathto/")) {
                AppLogger.w(TAG, "Pythonitemconfigurationmediumincludingpath(path/toorpathto/)，thisconfigurationnotcan，alreadythrough")
                return null
            }
        }

        return configExample
    }

    fun findReadmeFile(pluginDir: File): File? {
        var readmeFile = File(pluginDir, "README.md")
        if (readmeFile.exists() && readmeFile.isFile) {
            return readmeFile
        }

        readmeFile = File(pluginDir, "readme.md")
        if (readmeFile.exists() && readmeFile.isFile) {
            return readmeFile
        }

        readmeFile = File(pluginDir, "INSTALL.md")
        if (readmeFile.exists() && readmeFile.isFile) {
            return readmeFile
        }

        val docsDir = File(pluginDir, "docs")
        if (docsDir.exists() && docsDir.isDirectory) {
            readmeFile = File(docsDir, "README.md")
            if (readmeFile.exists() && readmeFile.isFile) {
                return readmeFile
            }

            readmeFile = File(docsDir, "readme.md")
            if (readmeFile.exists() && readmeFile.isFile) {
                return readmeFile
            }
        }

        val mdFiles = pluginDir.listFiles { file -> file.extension.equals("md", ignoreCase = true) }
        if (mdFiles != null && mdFiles.isNotEmpty()) {
            return mdFiles.first()
        }

        return null
    }
}
