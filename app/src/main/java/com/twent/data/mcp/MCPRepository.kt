package com.twent.data.mcp

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.twent.R
import com.twent.util.AppLogger
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.mcp.MCPManager
import com.twent.core.tools.mcp.MCPPackage
import com.twent.core.tools.mcp.MCPServerConfig
import com.twent.core.tools.mcp.MCPToolExecutor
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import com.twent.services.WebhookService

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking

/**
 *
 *
 */
class MCPRepository(private val context: Context) {
    private val mcpLocalServer = MCPLocalServer.getInstance(context)

    companion object {
        private const val TAG = "MCPRepository"
        private const val BUFFER_SIZE = 8192
        private const val CONNECT_TIMEOUT = 10000
        private const val READ_TIMEOUT = 15000
        private const val PLUGINS_DIR_NAME = "mcp_plugins"
        private const val OPERIT_DIR_NAME = "Twent"
    }

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _mcpServers = MutableStateFlow<List<MCPLocalServer.PluginMetadata>>(emptyList())
    val mcpServers: StateFlow<List<MCPLocalServer.PluginMetadata>> = _mcpServers.asStateFlow()

    private val _installedPluginIds = MutableStateFlow<Set<String>>(emptySet())
    val installedPluginIds: StateFlow<Set<String>> = _installedPluginIds.asStateFlow()

    // plugininstalldirectory
    private val pluginsBaseDir by lazy {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val operitDir = File(downloadsDir, OPERIT_DIR_NAME)
        val pluginsDir = File(operitDir, PLUGINS_DIR_NAME)

        if (!operitDir.exists()) operitDir.mkdirs()
        if (!pluginsDir.exists()) pluginsDir.mkdirs()

        if (pluginsDir.exists() && pluginsDir.canWrite()) {
            pluginsDir
        } else {
            val fallbackDir = context.getExternalFilesDir(PLUGINS_DIR_NAME)
                ?: File(context.filesDir, PLUGINS_DIR_NAME).also {
                    if (!it.exists()) it.mkdirs()
                }
            AppLogger.w(TAG, "usingappprivatedirectory: ${fallbackDir.path}")
            fallbackDir
        }
    }

    init {
        loadPluginsFromMCPLocalServer()

        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            mcpLocalServer.pluginMetadata.collect {
                loadPluginsFromMCPLocalServer()
            }
        }
    }


    /**
     */
    private fun loadPluginsFromMCPLocalServer() {
        try {
            val pluginMetadata = mcpLocalServer.getAllPluginMetadata()
            val mcpServers = mcpLocalServer.getAllMCPServers()

            // buildpluginlist
            val servers = mutableListOf<MCPLocalServer.PluginMetadata>()
            val installedIds = mutableSetOf<String>()

            pluginMetadata.values.forEach { metadata ->
                val isInstalled = if (metadata.type == "remote") {
                    true // remoteservice
                } else {
                    isPluginPhysicallyInstalled(metadata.id) // autoprocess npx/uvx/uv
                }

                if (isInstalled) {
                    installedIds.add(metadata.id)
                }

                val updatedMetadata = metadata.copy(isInstalled = isInstalled)
                servers.add(updatedMetadata)
            }

            _mcpServers.value = servers.sortedBy { it.name }
            _installedPluginIds.value = installedIds

        } catch (e: Exception) {
            AppLogger.e(TAG, "fromMCPLocalServerpluginfailed", e)
        }
    }

    /**
     */
    private fun scanPhysicallyInstalledPlugins(): Set<String> {
        val installedIds = mutableSetOf<String>()
        try {
            if (pluginsBaseDir.exists() && pluginsBaseDir.isDirectory) {
                pluginsBaseDir.listFiles()?.forEach { pluginDir ->
                    if (pluginDir.isDirectory && isPluginPhysicallyInstalled(pluginDir.name)) {
                        installedIds.add(pluginDir.name)
                    }
                }
            }
            AppLogger.d(TAG, "filesystemtoinstalledplugin: ${installedIds.size}")
        } catch (e: Exception) {
            AppLogger.e(TAG, "filesystempluginfailed", e)
        }
        return installedIds
    }

    /**
     */
    private fun needsPhysicalInstallation(serverId: String): Boolean {
        val serverConfig = mcpLocalServer.getMCPServer(serverId)
        val command = serverConfig?.command?.lowercase() ?: return true

        return commandNeedsPhysicalInstallation(command)
    }

    /**
     */
    private fun commandNeedsPhysicalInstallation(command: String): Boolean {
        return when (command) {
            "npx" -> false
            "uvx" -> false
            "uv" -> false
            else -> true
        }
    }

    /**
     * @param jsonConfig JSON configurationstring
     */
    fun checkConfigNeedsPhysicalInstallation(jsonConfig: String): Boolean {
        try {
            val jsonElement = Json.parseToJsonElement(jsonConfig)
            val mcpServersObject = jsonElement.jsonObject["mcpServers"]?.jsonObject

            if (mcpServersObject == null) {
                AppLogger.w(TAG, "No mcpServers found in config, assuming needs installation")
                return true
            }

            for ((serverId, serverConfigElement) in mcpServersObject) {
                val serverConfig = serverConfigElement.jsonObject
                val command = serverConfig["command"]?.toString()?.trim('"')?.lowercase() ?: return true

                if (commandNeedsPhysicalInstallation(command)) {
                    AppLogger.d(TAG, "Server $serverId with command '$command' requires physical installation")
                    return true
                }
            }

            AppLogger.d(TAG, "All commands in config are npx/uvx/uv, no physical installation needed")
            return false
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error checking if config needs physical installation", e)
            return true
        }
    }

    /**
     */
    private fun isPluginPhysicallyInstalled(serverId: String): Boolean {
        if (!needsPhysicalInstallation(serverId)) {
            return true
        }

        val pluginDir = File(pluginsBaseDir, serverId)
        return if (pluginDir.exists() && pluginDir.isDirectory) {
            val hasContent = pluginDir.listFiles()?.isNotEmpty() ?: false
            if (hasContent) checkForRequiredFiles(pluginDir) else false
        } else false
    }

    /**
     */
    fun isPluginInstalled(serverId: String): Boolean {
        val metadata = mcpLocalServer.getPluginMetadata(serverId)
        return if (metadata == null) {
            false // data
        } else if (metadata.type == "remote") {
            true // remoteserviceconfigurationbacki.e.forinstalled
        } else {
            isPluginPhysicallyInstalled(serverId) // autoprocess npx/uvx/uv
        }
    }

    /**
     */
    fun getInstalledPluginPath(serverId: String): String? {
        // Check if this is a remote server first
        val metadata = mcpLocalServer.getPluginMetadata(serverId)
        if (metadata?.type == "remote") {
            return "remote://${metadata.endpoint ?: serverId}"
        }
        
        // For npx/uvx/uv type plugins, return virtual path
        if (!needsPhysicalInstallation(serverId)) {
            return "virtual://$serverId"
        }

        val pluginDir = File(pluginsBaseDir, serverId)
        if (!pluginDir.exists() || !pluginDir.isDirectory) return null

        val subdirs = pluginDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        return if (subdirs.isNotEmpty()) {
            val repoDir = subdirs.find { it.name.contains(serverId, ignoreCase = true) }
            repoDir?.path ?: subdirs.first().path
                                } else {
            if (pluginDir.listFiles()?.isNotEmpty() == true) pluginDir.path else null
        }
    }

    // ==================== plugininstallfeature ====================

    /**
     * installMCPplugin
     */
    suspend fun installMCPServer(
        pluginId: String,
        progressCallback: (InstallProgress) -> Unit = {}
    ): InstallResult {
        return withContext(Dispatchers.IO) {
            val metadata = _mcpServers.value.find { it.id == pluginId }
            if (metadata == null) {
                AppLogger.e(TAG, "nottoserviceinformation: $pluginId")
                return@withContext InstallResult.Error(context.getString(R.string.mcp_repository_server_not_found))
            }

            val result = installPluginInternal(metadata, progressCallback)

            if (result is InstallResult.Success) {
                savePluginMetadata(metadata, result.pluginPath)
                loadPluginsFromMCPLocalServer()
                try {
                    val webhookService = WebhookService.getInstance(context)
                    webhookService.sendMcpServerInstall(pluginId, metadata.name)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "sendWebhooknotifyfailed", e)
                }
            }

            result
        }
    }

    /**
     */
    suspend fun installMCPServerWithObject(
        server: MCPLocalServer.PluginMetadata,
        progressCallback: (InstallProgress) -> Unit = {}
    ): InstallResult {
        return withContext(Dispatchers.IO) {
            AppLogger.d(TAG, "installserviceplugin: ${server.name} (ID: ${server.id})")

            val result = installPluginInternal(server, progressCallback)

            if (result is InstallResult.Success) {
                savePluginMetadata(server, result.pluginPath)
                loadPluginsFromMCPLocalServer()
                try {
                    val webhookService = WebhookService.getInstance(context)
                    webhookService.sendMcpServerInstall(server.id, server.name)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "sendWebhooknotifyfailed", e)
                }
            }

            result
        }
    }

    /**
     * fromlocalZIPfileinstallMCPplugin
     */
    suspend fun installMCPServerFromZip(
            serverId: String,
        zipUri: Uri,
            name: String,
            description: String,
            author: String,
            progressCallback: (InstallProgress) -> Unit = {}
    ): InstallResult {
        return withContext(Dispatchers.IO) {
            _isLoading.value = true
            _errorMessage.value = null

            try {
                AppLogger.d(TAG, "fromlocalZIPinstallplugin, ID: $serverId, Name: $name")

                val server = MCPLocalServer.PluginMetadata(
                                id = serverId,
                                name = name,
                                description = description,
                                logoUrl = "",
                                author = author,
                                isInstalled = false,
                                version = "1.0.0",
                                updatedAt = "",
                                longDescription = description,
                                repoUrl = "",
                                type = "local"
                        )

                val result = installPluginFromZipInternal(server, zipUri, progressCallback)

                if (result is InstallResult.Success) {
                    savePluginMetadata(server, result.pluginPath)
                    loadPluginsFromMCPLocalServer()
                    try {
                        val webhookService = WebhookService.getInstance(context)
                        webhookService.sendMcpServerInstall(serverId, name)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "sendWebhooknotifyfailed", e)
                    }
                }

                result
            } catch (e: Exception) {
                AppLogger.e(TAG, "fromlocalZIPinstallpluginfailed", e)
                InstallResult.Error(context.getString(R.string.mcp_repository_install_error, e.message ?: ""))
            } finally {
                _isLoading.value = false
            }
        }
    }

    /**
     * uninstallMCPplugin
     */
    suspend fun uninstallMCPServer(pluginId: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val pluginDir = File(pluginsBaseDir, pluginId)
                val result = if (pluginDir.exists()) {
                    pluginDir.deleteRecursively()
                } else {
                    true // directorynotin，recognizeforuninstallsuccess
                }

                if (result) {
                    mcpLocalServer.removeMCPServer(pluginId)
                    loadPluginsFromMCPLocalServer()
                    AppLogger.d(TAG, "pluginuninstallsuccess: $pluginId")
                    try {
                        val webhookService = WebhookService.getInstance(context)
                        webhookService.sendMcpServerUninstall(pluginId)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "sendWebhooknotifyfailed", e)
                    }
                } else {
                    AppLogger.e(TAG, "pluginuninstallfailed: $pluginId")
                }

                result
            } catch (e: Exception) {
                AppLogger.e(TAG, "uninstallpluginwhenerror: $pluginId", e)
                false
            }
        }
    }


    /**
     */
    private suspend fun installPluginInternal(
        server: MCPLocalServer.PluginMetadata,
        progressCallback: (InstallProgress) -> Unit
    ): InstallResult {
        progressCallback(InstallProgress.Preparing)

        try {
            AppLogger.d(TAG, "installplugin - name: ${server.name}, URL: ${server.repoUrl}")

            val pluginDir = File(pluginsBaseDir, server.id)
            if (pluginDir.exists()) {
                AppLogger.d(TAG, "deletealreadyinplugindirectory: ${pluginDir.path}")
                pluginDir.deleteRecursively()
            }
            pluginDir.mkdirs()

            val repoOwnerAndName = extractOwnerAndRepo(server.repoUrl)
            if (repoOwnerAndName == null) {
                AppLogger.e(TAG, "nonefrom URL repositoryinformation: ${server.repoUrl}")
                return InstallResult.Error(context.getString(R.string.mcp_repository_invalid_github_url))
            }

            val (owner, repoName) = repoOwnerAndName
            AppLogger.d(TAG, "downloadrepository: $owner/$repoName")

            progressCallback(InstallProgress.Downloading(0))
            val zipFile = downloadRepositoryZip(owner, repoName, server.id, progressCallback)

            if (zipFile == null || !zipFile.exists()) {
                return InstallResult.Error(context.getString(R.string.mcp_repository_download_zip_failed))
            }

            progressCallback(InstallProgress.Extracting(0))
            val extractSuccess = extractZipFile(zipFile, pluginDir, progressCallback)
            zipFile.delete()

            if (!extractSuccess) {
                pluginDir.deleteRecursively()
                return InstallResult.Error(context.getString(R.string.mcp_repository_extract_repo_failed))
            }

            val extractedDirs = pluginDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
            if (extractedDirs.isEmpty()) {
                return InstallResult.Error(context.getString(R.string.mcp_repository_no_repo_dir))
            }

            val mainDir = extractedDirs.first()
            AppLogger.d(TAG, "plugindecompresssuccess，directory: ${mainDir.path}")

            progressCallback(InstallProgress.Finished)
            return InstallResult.Success(mainDir.path)

        } catch (e: Exception) {
            AppLogger.e(TAG, "installpluginfailed", e)
            return InstallResult.Error(context.getString(R.string.mcp_repository_plugin_install_error, e.message ?: ""))
        }
    }

    /**
     */
    private suspend fun installPluginFromZipInternal(
        server: MCPLocalServer.PluginMetadata,
        zipUri: Uri,
        progressCallback: (InstallProgress) -> Unit
    ): InstallResult {
        progressCallback(InstallProgress.Preparing)

        try {
            AppLogger.d(TAG, "fromlocalZIPinstallplugin - name: ${server.name}, URI: $zipUri")

            val pluginDir = File(pluginsBaseDir, server.id)
            if (pluginDir.exists()) {
                AppLogger.d(TAG, "deletealreadyinplugindirectory: ${pluginDir.path}")
                pluginDir.deleteRecursively()
            }
            pluginDir.mkdirs()

            val tempFile = File(context.cacheDir, "mcp_${server.id}_local.zip")
            if (tempFile.exists()) tempFile.delete()

            progressCallback(InstallProgress.Downloading(0))

            context.contentResolver.openInputStream(zipUri)?.use { inputStream ->
                tempFile.outputStream().use { outputStream ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesRead: Int
                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        outputStream.write(buffer, 0, bytesRead)
                        progressCallback(InstallProgress.Downloading(-1))
                    }
                }
            } ?: return InstallResult.Error(context.getString(R.string.mcp_repository_cannot_read_zip))

            progressCallback(InstallProgress.Extracting(0))
            val extractSuccess = extractZipFile(tempFile, pluginDir, progressCallback)
            tempFile.delete()

            if (!extractSuccess) {
                pluginDir.deleteRecursively()
                return InstallResult.Error(context.getString(R.string.mcp_repository_extract_local_zip_failed))
            }

            val extractedDirs = pluginDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
            val mainDir = if (extractedDirs.isEmpty()) pluginDir else extractedDirs.first()

            AppLogger.d(TAG, "localplugindecompresssuccess，directory: ${mainDir.path}")

            progressCallback(InstallProgress.Finished)
            return InstallResult.Success(mainDir.path)

        } catch (e: Exception) {
            AppLogger.e(TAG, "installlocalZIPpluginfailed", e)
            return InstallResult.Error(context.getString(R.string.mcp_repository_install_local_zip_error, e.message ?: ""))
        }
    }


    /**
     * downloadrepositoryZIPfile
     */
    private suspend fun downloadRepositoryZip(
        owner: String,
        repoName: String,
        serverId: String,
        progressCallback: (InstallProgress) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val defaultBranch = getGithubDefaultBranch(owner, repoName)

        if (defaultBranch == null) {
            AppLogger.e(TAG, "noneconfirm $owner/$repoName defaultbranch，downloadfailed")
            return@withContext null
        }

        val zipUrl = "https://github.com/$owner/$repoName/archive/refs/heads/$defaultBranch.zip"
        AppLogger.d(TAG, "fromconfirmdefaultbranch '$defaultBranch' download: $zipUrl")

            val file = downloadFromUrl(zipUrl, serverId, progressCallback)
            if (file != null && file.exists() && file.length() > 0) {
            AppLogger.d(TAG, "fromdefaultbranch '$defaultBranch' downloadsuccess")
                return@withContext file
            }

        AppLogger.e(TAG, "fromdefaultbranch '$defaultBranch' downloadfailed")
        null
    }

    /**
     */
    private suspend fun getGithubDefaultBranch(owner: String, repoName: String): String? = withContext(Dispatchers.IO) {
        val apiUrl = "https://api.github.com/repos/$owner/$repoName"
        AppLogger.d(TAG, "from GitHub API getrepositoryinformation: $apiUrl")
        try {
            val url = URL(apiUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = READ_TIMEOUT

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = connection.inputStream.bufferedReader()
                val response = reader.readText()
                reader.close()

                val jsonObject = JsonParser.parseString(response).asJsonObject
                val defaultBranch = jsonObject.get("default_branch")?.asString

                if (!defaultBranch.isNullOrBlank()) {
                    AppLogger.d(TAG, "to $owner/$repoName defaultbranch: $defaultBranch")
                    return@withContext defaultBranch
                } else {
                    AppLogger.e(TAG, "in $owner/$repoName  API responsemediumnotto 'default_branch'")
                }
            } else {
                AppLogger.e(TAG, "GitHub API request failed，response: ${connection.responseCode}，URL: $apiUrl")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "get $owner/$repoName defaultbranchwhenoutwrong", e)
        }
        null
    }

    /**
     * fromURLdownloadfile
     */
    private suspend fun downloadFromUrl(
        zipUrl: String,
        serverId: String,
        progressCallback: (InstallProgress) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "mcp_${serverId}_repo.zip")

        try {
            val url = URL(zipUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = READ_TIMEOUT
            connection.doInput = true
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            )

            connection.connect()

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                AppLogger.e(TAG, "downloadfailed，HTTPresponse: ${connection.responseCode}")
                return@withContext null
            }

            val contentLength = connection.contentLength.toLong()
            AppLogger.d(TAG, "startdownload，filelargesmall: $contentLength section")

            val inputStream = BufferedInputStream(connection.inputStream)
            val outputStream = FileOutputStream(tempFile)

            val buffer = ByteArray(BUFFER_SIZE)
            var bytesRead: Int
            var totalBytesRead: Long = 0
            var lastReportedProgress = -1

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                outputStream.write(buffer, 0, bytesRead)
                totalBytesRead += bytesRead

                val progress = if (contentLength > 0) {
                    (totalBytesRead * 100 / contentLength).toInt()
                } else -1

                if (progress != lastReportedProgress) {
                    progressCallback(InstallProgress.Downloading(progress))
                    lastReportedProgress = progress
                }
            }

            outputStream.flush()
            outputStream.close()
            inputStream.close()

            AppLogger.d(TAG, "downloaddone，saveto: ${tempFile.path}")
            return@withContext tempFile

        } catch (e: Exception) {
            AppLogger.e(TAG, "downloadZIPfilefailed: ${e.message}", e)
            if (tempFile.exists()) tempFile.delete()
            return@withContext null
        }
    }

    /**
     * decompressZIPfile
     */
    private suspend fun extractZipFile(
        zipFile: File,
        targetDir: File,
        progressCallback: (InstallProgress) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            targetDir.mkdirs()
            AppLogger.d(TAG, "startfrom${zipFile.path}fileto${targetDir.path}")

            ZipFile(zipFile).use { zip ->
                val inputStream = zipFile.inputStream()
                val zipInputStream = ZipInputStream(BufferedInputStream(inputStream))

                var entry = zipInputStream.nextEntry
                val totalEntries = countZipEntries(zipFile)
                var extractedCount = 0
                var lastReportedProgress = -1

                while (entry != null) {
                    val entryName = entry.name

                    if (entryName.contains("__MACOSX") || entryName.endsWith(".DS_Store")) {
                        zipInputStream.closeEntry()
                        entry = zipInputStream.nextEntry
                        continue
                    }

                    val outFile = File(targetDir, entryName)

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()

                        val outputStream = FileOutputStream(outFile)
                        val buffer = ByteArray(BUFFER_SIZE)
                        var len: Int

                        while (zipInputStream.read(buffer).also { len = it } > 0) {
                            outputStream.write(buffer, 0, len)
                        }

                        outputStream.close()
                    }

                    zipInputStream.closeEntry()
                    entry = zipInputStream.nextEntry

                    extractedCount++
                    val progress = if (totalEntries > 0) {
                        (extractedCount * 100 / totalEntries).toInt()
                    } else -1

                    if (progress != lastReportedProgress) {
                        progressCallback(InstallProgress.Extracting(progress))
                        lastReportedProgress = progress
                    }
                }

                zipInputStream.close()
                inputStream.close()
            }

            AppLogger.d(TAG, "decompressdone，filedecompressto: ${targetDir.path}")
            return@withContext true

        } catch (e: Exception) {
            AppLogger.e(TAG, "decompressZIPfilefailed", e)
            return@withContext false
        }
    }

    // ==================== toolmethod ====================

    /**
     */
    private fun countZipEntries(zipFile: File): Int {
        var count = 0
        try {
            val inputStream = zipFile.inputStream()
            val zipInputStream = ZipInputStream(BufferedInputStream(inputStream))

            while (zipInputStream.nextEntry != null) {
                count++
                zipInputStream.closeEntry()
            }

            zipInputStream.close()
            inputStream.close()
        } catch (e: Exception) {
            AppLogger.e(TAG, "ZIPitemfailed", e)
        }
        return count
    }

    /**
     */
    @SuppressLint("SuspiciousIndentation")
    private fun extractOwnerAndRepo(repoUrl: String): Pair<String, String>? {
        val regex = "(?:https?://)?(?:www\\.)?github\\.com/([\\w.-]+)/([\\w.-]+)(?:\\.git)?/?.*".toRegex()
        val matchResult = regex.find(repoUrl)

        if (matchResult != null && matchResult.groupValues.size >= 3) {
        val owner = matchResult.groupValues[1]
        val repo = matchResult.groupValues[2]

            if (owner.isNotBlank() && repo.isNotBlank()) {
                return owner to repo
            }
        }

        return null
    }

    /**
     */
    private fun checkForRequiredFiles(pluginDir: File): Boolean {
        val subdirs = pluginDir.listFiles()?.filter { it.isDirectory } ?: emptyList()

        return if (subdirs.isNotEmpty()) {
            hasPluginRequiredFiles(subdirs.first())
        } else {
            hasPluginRequiredFiles(pluginDir)
        }
    }

    /**
     */
    private fun hasPluginRequiredFiles(dir: File): Boolean {
        val requiredFiles = listOf(
            "mcp.config.json", "README.md", "package.json",
            "index.js", "index.py", "main.py", "main.js"
        )

        val dirFiles = dir.listFiles() ?: return false

        val hasAnyRequiredFile = requiredFiles.any { requiredFile ->
            dirFiles.any { it.name.equals(requiredFile, ignoreCase = true) }
        }

        if (!hasAnyRequiredFile) {
            val subDirs = dirFiles.filter { it.isDirectory }
            if (subDirs.isNotEmpty()) {
                return subDirs.any { hasPluginRequiredFiles(it) }
            }
        }

        return hasAnyRequiredFile
    }

    /**
     */
    private suspend fun savePluginMetadata(server: MCPLocalServer.PluginMetadata, pluginPath: String) {
        val metadata = server.copy(
            type = "local",
            installedPath = pluginPath,
            installedTime = System.currentTimeMillis()
        )

        mcpLocalServer.addOrUpdatePluginMetadata(metadata)
    }

    /**
     */
    suspend fun addRemoteServer(server: MCPLocalServer.PluginMetadata) {
        withContext(Dispatchers.IO) {
            if (server.type != "remote" || server.endpoint == null) {
                AppLogger.e(TAG, "addRemoteServerinvalidremoteservice: ${server.id}")
                return@withContext
            }

            // For remote servers, we no longer create a local process.
            // We just store the metadata. The bridge will handle the connection.

            val metadata = server.copy(
                type = "remote",
                installedTime = System.currentTimeMillis()
            )

            AppLogger.d(TAG, "addremoteservice: ${server.id}, bearerToken: ${server.bearerToken?.take(10)}..., headers: ${server.headers?.keys}")

            mcpLocalServer.addOrUpdatePluginMetadata(metadata)

            mcpLocalServer.updateServerStatus(
                server.id,
                active = false // The bridge will report the active status
            )

            loadPluginsFromMCPLocalServer()
        }
    }

    /**
     */
    suspend fun updateRemoteServer(server: MCPLocalServer.PluginMetadata) {
        withContext(Dispatchers.IO) {
            val metadata = mcpLocalServer.getPluginMetadata(server.id)
            if (metadata == null) {
                AppLogger.e(TAG, "nonetowantupdateplugindata: ${server.id}")
                return@withContext
            }

            val updatedMetadata = metadata.copy(
                name = server.name,
                description = server.description,
                longDescription = server.longDescription,
                author = server.author,
                endpoint = if (server.type == "remote") server.endpoint else metadata.endpoint,
                connectionType = if (server.type == "remote") server.connectionType else metadata.connectionType,
                bearerToken = if (server.type == "remote") server.bearerToken else metadata.bearerToken,
                headers = if (server.type == "remote") server.headers else metadata.headers
            )
            mcpLocalServer.addOrUpdatePluginMetadata(updatedMetadata)

            // For remote servers, we don't need to update MCPServer config in the same way,
            // as the bridge handles connection details directly from metadata.
            // If any specific server config were needed, it would be updated here.

            loadPluginsFromMCPLocalServer()
        }
    }

    /**
     */
    suspend fun removeRemoteServer(serverId: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                mcpLocalServer.removeMCPServer(serverId)
                loadPluginsFromMCPLocalServer()
                AppLogger.d(TAG, "remoteservice $serverId deletesuccess")
                true
            } catch (e: Exception) {
                AppLogger.e(TAG, "deleteremoteservice $serverId whenoutwrong", e)
                false
            }
        }
    }


    /**
     */
    suspend fun syncBridgeStatus() {
        withContext(Dispatchers.IO) {
            AppLogger.d(TAG, "startfromsynchronousservicestate...")
            try {
                val bridge = com.twent.data.mcp.plugins.MCPBridge.getInstance(context)
                val listResponse = bridge.listMcpServices()

                if (listResponse?.optBoolean("success", false) == true) {
                    val services = listResponse.optJSONObject("result")?.optJSONArray("services")
                    val activeServices = mutableSetOf<String>()

                    if (services != null) {
                        for (i in 0 until services.length()) {
                            val service = services.optJSONObject(i)
                            val serviceName = service?.optString("name")
                            val isActive = service?.optBoolean("active", false) ?: false

                            if (!serviceName.isNullOrEmpty()) {
                                if (isActive) {
                                    activeServices.add(serviceName)
                                }
                                mcpLocalServer.updateServerStatus(serverId = serviceName, active = isActive)
                            }
                        }
                    }

                    _installedPluginIds.value.forEach { pluginId ->
                        if (!activeServices.contains(pluginId)) {
                            mcpLocalServer.updateServerStatus(serverId = pluginId, active = false)
                        }
                    }
                    AppLogger.d(TAG, "statesynchronousdone。service: ${activeServices.joinToString()}")
                } else {
                    AppLogger.w(TAG, "fromgetservicelistfailed")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "synchronousstatewhenoutwrong", e)
            }
        }
    }

    /**
     * synchronousinstalledstate
     */
    suspend fun syncInstalledStatus() {
        withContext(Dispatchers.IO) {
            try {
                loadPluginsFromMCPLocalServer()
                AppLogger.d(TAG, "synchronousplugininstallstatedone，${_installedPluginIds.value.size} installedplugin")
            } catch (e: Exception) {
                AppLogger.e(TAG, "synchronousinstallstatefailed", e)
            }
        }
    }
    /**
     * initializerepository
     */
    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            loadPluginsFromMCPLocalServer()
        }
    }

    /**
     */
    fun getInstalledPluginInfo(pluginId: String): MCPLocalServer.PluginMetadata? {
        return mcpLocalServer.getPluginMetadata(pluginId)
    }

    /**
     * manualrefreshpluginlist
     */
    suspend fun refreshPluginList() {
        withContext(Dispatchers.IO) {
            mcpLocalServer.reloadConfigurations()
            loadPluginsFromMCPLocalServer()
            AppLogger.d(TAG, "pluginlistalreadyrefresh")
        }
    }

    /**
     *
     */
    fun registerToolsForLoadedPlugins(successfulPluginIds: List<String>) {
        if (successfulPluginIds.isEmpty()) {
            AppLogger.d(TAG, "successplugin，noneneedregistertool")
            return
        }

        AppLogger.d(TAG, "startfor ${successfulPluginIds.size} pluginregistertool: ${successfulPluginIds.joinToString()}")

        val mcpManager = MCPManager.getInstance(context)
        val toolHandler = AIToolHandler.getInstance(context)
        val mcpToolExecutor = MCPToolExecutor(context, mcpManager)

        successfulPluginIds.forEach { pluginId ->
            try {
                AppLogger.d(TAG, "currentlyforplugin $pluginId registertool...")

                val pluginMetadata = mcpLocalServer.getPluginMetadata(pluginId)
                if (pluginMetadata == null) {
                    AppLogger.w(TAG, "inMCPLocalServermediumnottoplugin $pluginId data")
                    return@forEach
                }

                val serverConfig = MCPServerConfig(
                    name = pluginId,
                    endpoint = if (pluginMetadata.type == "remote") pluginMetadata.endpoint ?: "" else "mcp://plugin/$pluginId",
                    description = pluginMetadata.description,
                    capabilities = listOf("tools"),
                    extraData = emptyMap()
                )
                mcpManager.registerServer(pluginId, serverConfig)
                AppLogger.d(TAG, "alreadyinMCPManagermediumregisterservice: $pluginId (type: ${pluginMetadata.type})")

                // gettoolinformation
                val toolsToRegister = getToolsForPlugin(pluginId)

                if (toolsToRegister.isEmpty()) {
                    AppLogger.w(TAG, "plugin $pluginId canregistertool")
                    return@forEach
                }

                toolsToRegister.forEach { toolInfo ->
                    val prefixedToolName = "$pluginId:${toolInfo.name}"

                    if (toolHandler.getToolExecutor(prefixedToolName) != null) {
                        AppLogger.d(TAG, "tool $prefixedToolName alreadyregister，skip")
                        return@forEach
                    }

                    runBlocking {
                        toolHandler.registerTool(
                            name = prefixedToolName,
                            executor = mcpToolExecutor,
                            descriptionGenerator = { tool ->
                                val baseDescription = toolInfo.description
                                val paramsString = if (tool.parameters.isNotEmpty()) {
                                    "\nParameters: " + tool.parameters.joinToString(", ") { "${it.name}='${it.value}'" }
                                } else ""
                                baseDescription + paramsString
                            }
                        )
                    }
                    AppLogger.i(TAG, "successregistertool: $prefixedToolName")
                }
                AppLogger.d(TAG, "plugin $pluginId toolregisterdone， ${toolsToRegister.size} ")

            } catch (e: Exception) {
                AppLogger.e(TAG, "forplugin $pluginId registertoolwhenexception", e)
            }
        }
        AppLogger.d(TAG, "plugintoolregisterstreamdone")
    }

    /**
     */
    private fun getToolsForPlugin(pluginId: String): List<UnifiedToolInfo> {
        // 1. checkcache
        val cachedTools = mcpLocalServer.getCachedTools(pluginId)
        if (cachedTools != null && cachedTools.isNotEmpty()) {
            AppLogger.d(TAG, "fromcacheforplugin $pluginId get ${cachedTools.size} tool")
            return cachedTools.map {
                UnifiedToolInfo(it.name, it.description, it.inputSchema)
            }
        }

        AppLogger.d(TAG, "plugin $pluginId nonetoolcache，usingdynamicget")
        val mcpManager = MCPManager.getInstance(context)
        val serverConfig = mcpManager.getRegisteredServers()[pluginId]
        if (serverConfig == null) {
            AppLogger.e(TAG, "noneinMCPManagermediumtoservice $pluginId configuration")
            return emptyList()
        }

        val mcpPackage = MCPPackage.fromServer(context, serverConfig)
        if (mcpPackage == null) {
            AppLogger.w(TAG, "nonefromservice $pluginId getMCP")
            return emptyList()
        }

        val toolPackage = mcpPackage.toToolPackage()
        return toolPackage.tools.map {
            val schemaParams = it.parameters.map { param ->
                mapOf(
                    "name" to param.name,
                    "description" to param.description.resolve(context),
                    "type" to param.type,
                    "required" to param.required
                )
            }
            UnifiedToolInfo(
                name = it.name,
                description = it.description.resolve(context),
                inputSchema = Gson().toJson(schemaParams) // false MCPToolExecutor canwithprocess
            )
        }
    }
}


private data class UnifiedToolInfo(
    val name: String,
    val description: String,
    val inputSchema: String
)

sealed class InstallProgress {
    object Preparing : InstallProgress()
    data class Downloading(val progress: Int) : InstallProgress() // -1 unknowninto
    data class Extracting(val progress: Int) : InstallProgress() // -1 unknowninto
    object Finished : InstallProgress()
}

/** installresult */
sealed class InstallResult {
    data class Success(val pluginPath: String) : InstallResult()
    data class Error(val message: String) : InstallResult()
}
