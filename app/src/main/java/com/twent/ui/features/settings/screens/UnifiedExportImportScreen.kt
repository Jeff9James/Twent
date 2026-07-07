package com.twent.ui.features.settings.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.data.exporter.ImportExportManager
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.repository.ChatHistoryManager
import com.twent.data.repository.MemoryRepository
import com.twent.data.skill.SkillRepository
import com.twent.data.preferences.UserPreferencesManager
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twent.ui.common.SubscriptionGate
import com.twent.auth.AuthViewModel

/**
 * Unified Export/Import Screen
 *
 * Allows users to selectively export and import:
 * - Chat history + session messages (with bot/subagent filtering)
 * - MCP server configurations
 * - Installed skills (SKILL.MDs)
 * - AI Memory
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedExportImportScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val authViewModel: AuthViewModel = viewModel()
    val authUiState by authViewModel.uiState.collectAsState()
    val isPro = authUiState.isPro

    // --- State ---
    var exportChatHistory by remember { mutableStateOf(true) }
    var exportBotSessions by remember { mutableStateOf(true) }
    var exportSubagentSessions by remember { mutableStateOf(true) }
    var exportMcpServers by remember { mutableStateOf(true) }
    var exportSkills by remember { mutableStateOf(true) }
    var exportMemory by remember { mutableStateOf(true) }

    var isExporting by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    // Count info
    var chatCount by remember { mutableIntStateOf(0) }
    var skillCount by remember { mutableIntStateOf(0) }
    var mcpCount by remember { mutableIntStateOf(0) }
    var memoryCount by remember { mutableLongStateOf(0L) }

    // Import file URI
    var importUri by remember { mutableStateOf<Uri?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            importUri = it
            isImporting = true
            statusMessage = null
            scope.launch {
                try {
                    val result = performImport(context, it)
                    statusMessage = result
                    statusIsError = false
                } catch (e: Exception) {
                    statusMessage = "Import failed: ${e.message}"
                    statusIsError = true
                    AppLogger.e("UnifiedExportImport", "Import failed", e)
                } finally {
                    isImporting = false
                }
            }
        }
    }

    // Load counts on first composition
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                val db = com.twent.data.db.AppDatabase.getDatabase(context)
                chatCount = db.chatDao().getTotalChatCount()
                val skillRepo = SkillRepository.getInstance(context)
                val skillsDir = File(skillRepo.getSkillsDirectoryPath())
                skillCount = skillsDir.listFiles()?.filter { it.isDirectory }?.size ?: 0
                val mcpServer = MCPLocalServer.getInstance(context)
                mcpCount = mcpServer.mcpConfig.value.mcpServers.size
                val profileId = UserPreferencesManager.getInstance(context).activeProfileIdFlow.first()
                val memRepo = MemoryRepository(context, profileId)
                memoryCount = memRepo.getMemoryCount()
            } catch (e: Exception) {
                AppLogger.e("UnifiedExportImport", "Failed to load counts", e)
            }
        }
    }

    SubscriptionGate(
        isPro = isPro,
        featureName = "Import & Export",
    ) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Export & Import",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // === EXPORT SECTION ===
            SectionHeader(
                icon = Icons.Outlined.Upload,
                title = "Export",
                subtitle = "Save data to file"
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Chat History
            ExportOptionCard(
                title = "Chat History",
                subtitle = "$chatCount sessions",
                checked = exportChatHistory,
                onCheckedChange = { exportChatHistory = it },
                icon = Icons.Outlined.Chat,
                content = {
                    AnimatedVisibility(visible = exportChatHistory) {
                        Column(modifier = Modifier.padding(start = 48.dp, top = 4.dp, bottom = 8.dp)) {
                            CheckboxOption(
                                title = "Include bot sessions",
                                subtitle = "Sessions created by bot runs",
                                checked = exportBotSessions,
                                onCheckedChange = { exportBotSessions = it }
                            )
                            CheckboxOption(
                                title = "Include subagent sessions",
                                subtitle = "Sessions created by delegated subagents",
                                checked = exportSubagentSessions,
                                onCheckedChange = { exportSubagentSessions = it }
                            )
                        }
                    }
                }
            )

            ExportOptionCard(
                title = "MCP Servers",
                subtitle = "$mcpCount servers configured",
                checked = exportMcpServers,
                onCheckedChange = { exportMcpServers = it },
                icon = Icons.Outlined.Dns
            )

            ExportOptionCard(
                title = "Skills",
                subtitle = "$skillCount installed",
                checked = exportSkills,
                onCheckedChange = { exportSkills = it },
                icon = Icons.Outlined.Extension
            )

            ExportOptionCard(
                title = "AI Memory",
                subtitle = "$memoryCount memories",
                checked = exportMemory,
                onCheckedChange = { exportMemory = it },
                icon = Icons.Outlined.Memory
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Export button
            Button(
                onClick = {
                    isExporting = true
                    statusMessage = null
                    scope.launch {
                        try {
                            val result = performExport(
                                context = context,
                                exportChats = exportChatHistory,
                                exportBots = exportBotSessions,
                                exportSubagents = exportSubagentSessions,
                                exportMcp = exportMcpServers,
                                exportSkills = exportSkills,
                                exportMemory = exportMemory
                            )
                            statusMessage = result
                            statusIsError = false
                        } catch (e: Exception) {
                            statusMessage = "Export failed: ${e.message}"
                            statusIsError = true
                            AppLogger.e("UnifiedExportImport", "Export failed", e)
                        } finally {
                            isExporting = false
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                enabled = !isExporting && !isImporting,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                if (isExporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Exporting...")
                } else {
                    Icon(Icons.Outlined.Upload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export Selected Data")
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // === IMPORT SECTION ===
            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
            )
            Spacer(modifier = Modifier.height(24.dp))

            SectionHeader(
                icon = Icons.Outlined.Download,
                title = "Import",
                subtitle = "Restore data from file"
            )
            Spacer(modifier = Modifier.height(12.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Import a previously exported backup file (.zip). The import will detect and restore all data types found in the archive.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        enabled = !isExporting && !isImporting,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Importing...")
                        } else {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Select Backup File")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Status message
            statusMessage?.let { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (statusIsError)
                            MaterialTheme.colorScheme.errorContainer
                        else
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (statusIsError) Icons.Filled.Error else Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
    }
}

// ==================== EXPORT LOGIC ====================

private suspend fun performExport(
    context: android.content.Context,
    exportChats: Boolean,
    exportBots: Boolean,
    exportSubagents: Boolean,
    exportMcp: Boolean,
    exportSkills: Boolean,
    exportMemory: Boolean
): String = withContext(Dispatchers.IO) {
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
    val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(
        android.os.Environment.DIRECTORY_DOWNLOADS
    )
    val exportDir = File(downloadsDir, "Twent").apply { mkdirs() }
    val zipFile = File(exportDir, "twent_backup_$timestamp.zip")

    var chatExported = 0
    var mcpExported = 0
    var skillExported = 0
    var memoryExported = 0

    ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
        // 1. Write manifest
        val manifest = mapOf(
            "version" to "2.0",
            "exportDate" to timestamp,
            "app" to "Twent",
            "hasChats" to exportChats,
            "hasBotFilter" to exportBots,
            "hasSubagentFilter" to exportSubagents,
            "hasMcp" to exportMcp,
            "hasSkills" to exportSkills,
            "hasMemory" to exportMemory
        )
        val manifestJson = com.google.gson.Gson().toJson(manifest)
        zos.putNextEntry(ZipEntry("manifest.json"))
        zos.write(manifestJson.toByteArray())
        zos.closeEntry()

        // 2. Export chats
        if (exportChats) {
            chatExported = exportChatsToZip(zos, context, exportBots, exportSubagents)
        }

        // 3. Export MCP
        if (exportMcp) {
            mcpExported = exportMcpToZip(zos, context)
        }

        // 4. Export skills
        if (exportSkills) {
            skillExported = exportSkillsToZip(zos, context)
        }

        // 5. Export memory
        if (exportMemory) {
            memoryExported = exportMemoryToZip(zos, context)
        }
    }

    buildString {
        append("Exported to: ${zipFile.name}\n")
        if (exportChats) append("• $chatExported chat sessions\n")
        if (exportMcp) append("• $mcpExported MCP servers\n")
        if (exportSkills) append("• $skillExported skills\n")
        if (exportMemory) append("• $memoryExported memories\n")
        if (!exportChats && !exportMcp && !exportSkills && !exportMemory) {
            append("No data selected for export")
        }
    }.trim()
}

private suspend fun exportChatsToZip(
    zos: ZipOutputStream,
    context: android.content.Context,
    includeBots: Boolean,
    includeSubagents: Boolean
): Int = withContext(Dispatchers.IO) {
    val db = com.twent.data.db.AppDatabase.getDatabase(context)
    val chatDao = db.chatDao()
    val messageDao = db.messageDao()
    val json = kotlinx.serialization.json.Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Get all chats
    val allChats = chatDao.getAllChatsDirectly()

    // Build set of bot/subagent chat IDs from AgentRun records
    val botChatIds = mutableSetOf<String>()
    val subagentChatIds = mutableSetOf<String>()
    try {
        val agentRunRepo = com.twent.core.agentrun.AgentRunRepository.getInstance(context)
        val runsResult = agentRunRepo.listRuns(limit = 10000)
        runsResult.getOrNull()?.forEach { run ->
            if (run.botId != null) {
                botChatIds.add(run.chatId)
            }
            if (run.isSubTask) {
                subagentChatIds.add(run.chatId)
            }
        }
    } catch (e: Exception) {
        AppLogger.w("UnifiedExportImport", "Could not load AgentRun records: ${e.message}")
    }

    // Filter chats
    val filteredChats = allChats.filter { chat ->
        val isBot = chat.id in botChatIds
        val isSubagent = chat.id in subagentChatIds

        when {
            isBot && !includeBots -> false
            isSubagent && !includeSubagents -> false
            else -> true
        }
    }

    var count = 0
    filteredChats.forEach { chatEntity ->
        val messages = messageDao.getMessagesForChat(chatEntity.id)
        val chatHistory = chatEntity.toChatHistory(
            messages.map { it.toChatMessage() }
        )
        val chatJson = json.encodeToString(
            com.twent.data.model.ChatHistory.serializer(),
            chatHistory
        )
        val entry = ZipEntry("chats/${chatEntity.id}.json")
        zos.putNextEntry(entry)
        zos.write(chatJson.toByteArray())
        zos.closeEntry()
        count++
    }

    count
}

private suspend fun exportMcpToZip(
    zos: ZipOutputStream,
    context: android.content.Context
): Int = withContext(Dispatchers.IO) {
    val mcpServer = MCPLocalServer.getInstance(context)
    val mcpConfig = mcpServer.mcpConfig.value
    val gson = com.google.gson.GsonBuilder().setPrettyPrinting().create()

    if (mcpConfig.mcpServers.isEmpty()) return@withContext 0

    // Export full config
    val configJson = gson.toJson(mcpConfig)
    zos.putNextEntry(ZipEntry("mcp/mcp_config.json"))
    zos.write(configJson.toByteArray())
    zos.closeEntry()

    // Export each server separately
    mcpConfig.mcpServers.forEach { (serverId, serverConfig) ->
        val serverJson = gson.toJson(serverConfig)
        zos.putNextEntry(ZipEntry("mcp/servers/$serverId.json"))
        zos.write(serverJson.toByteArray())
        zos.closeEntry()
    }

    // Export plugin metadata
    if (mcpConfig.pluginMetadata.isNotEmpty()) {
        val metadataJson = gson.toJson(mcpConfig.pluginMetadata)
        zos.putNextEntry(ZipEntry("mcp/plugin_metadata.json"))
        zos.write(metadataJson.toByteArray())
        zos.closeEntry()
    }

    mcpConfig.mcpServers.size
}

private suspend fun exportSkillsToZip(
    zos: ZipOutputStream,
    context: android.content.Context
): Int = withContext(Dispatchers.IO) {
    val skillRepo = SkillRepository.getInstance(context)
    val skillsDir = File(skillRepo.getSkillsDirectoryPath())
    if (!skillsDir.exists()) return@withContext 0

    var count = 0
    skillsDir.listFiles()?.filter { it.isDirectory }?.forEach { skillDir ->
        addDirectoryToZip(zos, skillDir, "skills/${skillDir.name}")
        count++
    }
    count
}

private suspend fun exportMemoryToZip(
    zos: ZipOutputStream,
    context: android.content.Context
): Int = withContext(Dispatchers.IO) {
    val profileId = UserPreferencesManager.getInstance(context).activeProfileIdFlow.first()
    val memRepo = MemoryRepository(context, profileId)
    val memoryJson = memRepo.exportMemoriesToJson()
    if (memoryJson.isBlank()) return@withContext 0

    zos.putNextEntry(ZipEntry("memory/memories.json"))
    zos.write(memoryJson.toByteArray())
    zos.closeEntry()

    // Count memories from JSON
    try {
        val exportData = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
        }.decodeFromString<com.twent.data.model.MemoryExportData>(memoryJson)
        exportData.memories.size
    } catch (_: Exception) {
        1
    }
}

private fun addDirectoryToZip(zos: ZipOutputStream, sourceDir: File, basePath: String) {
    sourceDir.listFiles()?.forEach { file ->
        val entryPath = "$basePath/${file.name}"
        if (file.isDirectory) {
            zos.putNextEntry(ZipEntry("$entryPath/"))
            zos.closeEntry()
            addDirectoryToZip(zos, file, entryPath)
        } else {
            zos.putNextEntry(ZipEntry(entryPath))
            FileInputStream(file).use { fis ->
                fis.copyTo(zos)
            }
            zos.closeEntry()
        }
    }
}

// ==================== IMPORT LOGIC ====================

private suspend fun performImport(
    context: android.content.Context,
    uri: Uri
): String = withContext(Dispatchers.IO) {
    var chatImported = 0
    var mcpImported = 0
    var skillImported = 0
    var memoryImported = 0

    // Copy URI to temp file
    val tempFile = File(context.cacheDir, "twent_import_temp.zip")
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(tempFile).use { output ->
            input.copyTo(output)
        }
    }

    try {
        ZipInputStream(FileInputStream(tempFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when {
                    // Chat files
                    entry.name.startsWith("chats/") && entry.name.endsWith(".json") -> {
                        try {
                            val content = zis.bufferedReader().readText()
                            val chatHistory = kotlinx.serialization.json.Json {
                                ignoreUnknownKeys = true
                            }.decodeFromString<com.twent.data.model.ChatHistory>(content)
                            val db = com.twent.data.db.AppDatabase.getDatabase(context)
                            val chatDao = db.chatDao()
                            val messageDao = db.messageDao()

                            // Check if chat already exists
                            val existing = chatDao.getChatById(chatHistory.id)
                            if (existing == null) {
                                chatDao.insertChat(
                                    com.twent.data.model.ChatEntity.fromChatHistory(chatHistory)
                                )
                                chatHistory.messages.forEachIndexed { index, message ->
                                    messageDao.insertMessage(
                                        com.twent.data.model.MessageEntity.fromChatMessage(
                                            chatHistory.id, message, index
                                        )
                                    )
                                }
                                chatImported++
                            }
                        } catch (e: Exception) {
                            AppLogger.w("UnifiedExportImport", "Failed to import chat ${entry.name}: ${e.message}")
                        }
                    }

                    // MCP config
                    entry.name == "mcp/mcp_config.json" || entry.name == "mcp_config.json" -> {
                        try {
                            val content = zis.bufferedReader().readText()
                            val mcpServer = MCPLocalServer.getInstance(context)
                            val gson = com.google.gson.Gson()
                            val importedConfig = gson.fromJson(
                                content,
                                MCPLocalServer.MCPConfig::class.java
                            )
                            val currentConfig = mcpServer.mcpConfig.value

                            importedConfig.mcpServers.forEach { (serverId, serverConfig) ->
                                if (!currentConfig.mcpServers.containsKey(serverId)) {
                                    mcpServer.addOrUpdateMCPServer(
                                        serverId = serverId,
                                        command = serverConfig.command,
                                        args = serverConfig.args,
                                        env = serverConfig.env,
                                        disabled = serverConfig.disabled,
                                        autoApprove = serverConfig.autoApprove
                                    )
                                    mcpImported++
                                }
                            }
                        } catch (e: Exception) {
                            AppLogger.w("UnifiedExportImport", "Failed to import MCP config: ${e.message}")
                        }
                    }

                    // MCP individual servers
                    entry.name.startsWith("mcp/servers/") && entry.name.endsWith(".json") -> {
                        try {
                            val content = zis.bufferedReader().readText()
                            val serverId = entry.name.substringAfter("mcp/servers/").substringBefore(".json")
                            val mcpServer = MCPLocalServer.getInstance(context)
                            val currentConfig = mcpServer.mcpConfig.value

                            if (!currentConfig.mcpServers.containsKey(serverId)) {
                                val gson = com.google.gson.Gson()
                                val serverConfig = gson.fromJson(
                                    content,
                                    MCPLocalServer.MCPConfig.ServerConfig::class.java
                                )
                                mcpServer.addOrUpdateMCPServer(
                                    serverId = serverId,
                                    command = serverConfig.command,
                                    args = serverConfig.args,
                                    env = serverConfig.env,
                                    disabled = serverConfig.disabled,
                                    autoApprove = serverConfig.autoApprove
                                )
                                mcpImported++
                            }
                        } catch (e: Exception) {
                            AppLogger.w("UnifiedExportImport", "Failed to import MCP server ${entry.name}: ${e.message}")
                        }
                    }

                    // Skills
                    entry.name.startsWith("skills/") -> {
                        try {
                            val skillRepo = SkillRepository.getInstance(context)
                            val skillsDir = File(skillRepo.getSkillsDirectoryPath())
                            val relativePath = entry.name.removePrefix("skills/")
                            val targetFile = File(skillsDir, relativePath)

                            if (entry.isDirectory) {
                                targetFile.mkdirs()
                            } else {
                                targetFile.parentFile?.mkdirs()
                                FileOutputStream(targetFile).use { fos ->
                                    zis.copyTo(fos)
                                }
                                if (relativePath.endsWith("SKILL.md") || relativePath.endsWith("skill.md")) {
                                    skillImported++
                                }
                            }
                        } catch (e: Exception) {
                            AppLogger.w("UnifiedExportImport", "Failed to import skill ${entry.name}: ${e.message}")
                        }
                    }

                    // Memory
                    entry.name == "memory/memories.json" -> {
                        try {
                            val content = zis.bufferedReader().readText()
                            val profileId = UserPreferencesManager.getInstance(context).activeProfileIdFlow.first()
                            val memRepo = MemoryRepository(context, profileId)
                            val result = memRepo.importMemoriesFromJson(content)
                            memoryImported = result.newMemories + result.updatedMemories
                        } catch (e: Exception) {
                            AppLogger.w("UnifiedExportImport", "Failed to import memory: ${e.message}")
                        }
                    }
                }
                entry = zis.nextEntry
            }
        }
    } finally {
        tempFile.delete()
    }

    buildString {
        append("Import complete:\n")
        if (chatImported > 0) append("• $chatImported chat sessions\n")
        if (mcpImported > 0) append("• $mcpImported MCP servers\n")
        if (skillImported > 0) append("• $skillImported skills\n")
        if (memoryImported > 0) append("• $memoryImported memories\n")
        if (chatImported == 0 && mcpImported == 0 && skillImported == 0 && memoryImported == 0) {
            append("No new data imported (all items may already exist)")
        }
    }.trim()
}

// ==================== COMPOSABLE HELPERS ====================

@Composable
private fun SectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
        }
    }
}

@Composable
private fun ExportOptionCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    content: @Composable (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (checked)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
            else
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCheckedChange(!checked) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                }
                Checkbox(
                    checked = checked,
                    onCheckedChange = onCheckedChange
                )
            }
            content?.invoke()
        }
    }
}

@Composable
private fun CheckboxOption(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.size(32.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
        }
    }
}
