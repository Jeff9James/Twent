package com.twent.ui.features.packages.screens

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.twent.ui.components.CustomScaffold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.plugins.MCPDeployer
import com.twent.ui.features.packages.components.dialogs.MCPServerDetailsDialog
import com.twent.ui.features.packages.screens.mcp.components.MCPCommandsEditDialog
import com.twent.ui.features.packages.screens.mcp.components.MCPDeployConfirmDialog
import com.twent.ui.features.packages.screens.mcp.components.MCPDeployProgressDialog
import com.twent.ui.features.packages.screens.mcp.components.MCPInstallProgressDialog
import com.twent.ui.features.packages.screens.mcp.viewmodel.MCPDeployViewModel
import com.twent.ui.features.packages.screens.mcp.viewmodel.MCPViewModel
import com.twent.data.mcp.plugins.MCPBridge
import com.twent.data.mcp.plugins.MCPBridgeClient
import com.twent.data.mcp.plugins.ServiceInfo
import com.google.gson.JsonParser
import com.twent.util.AppLogger
import android.widget.Toast
import androidx.compose.ui.res.stringResource
import com.twent.R

import java.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.twent.data.mcp.InstallResult
import com.twent.data.mcp.InstallProgress
import com.twent.ui.features.startup.screens.LocalPluginLoadingState
import com.twent.data.mcp.plugins.MCPStarter
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import android.content.Intent
import android.net.Uri
import com.twent.ui.features.packages.screens.mcp.viewmodel.MCPMarketViewModel

/** MCP配置屏幕 - 极简风格界面，专注于插件快速部署 */
@SuppressLint("StateFlowValueCalledInComposition")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MCPConfigScreen(
    onNavigateToMCPMarket: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? androidx.activity.ComponentActivity
    val mcpLocalServer = remember { MCPLocalServer.getInstance(context) }
    val mcpRepository = remember { MCPRepository(context) }

    val scope = rememberCoroutineScope()

    val pluginLoadingState = LocalPluginLoadingState.current

    // 实例化ViewModel
    val viewModel = remember {
        MCPViewModel.Factory(mcpRepository, context).create(MCPViewModel::class.java)
    }
    val deployViewModel = remember {
        MCPDeployViewModel.Factory(context, mcpRepository).create(MCPDeployViewModel::class.java)
    }


    // 状态收集
    val serverStatusMap = mcpLocalServer.serverStatus.collectAsState().value
    val installProgress by viewModel.installProgress.collectAsState()
    val installResult by viewModel.installResult.collectAsState()
    val currentInstallingPlugin by viewModel.currentServer.collectAsState()
    val installedPlugins =
            mcpRepository.installedPluginIds.collectAsState(initial = emptySet()).value

    val mcpConfigSnapshot = mcpLocalServer.mcpConfig.collectAsState().value

    // 部署状态
    val deploymentStatus by deployViewModel.deploymentStatus.collectAsState()
    val outputMessages by deployViewModel.outputMessages.collectAsState()
    val currentDeployingPlugin by deployViewModel.currentDeployingPlugin.collectAsState()
    val environmentVariables by deployViewModel.environmentVariables.collectAsState()
    


    // 标记是否已经执行过初始化时的自动启动
    var initialAutoStartPerformed = remember { mutableStateOf(false) }

    var isRefreshing by remember { mutableStateOf(false) }
    var isToolsLoading by remember { mutableStateOf(false) }
    var pendingPluginId by remember { mutableStateOf<String?>(null) }

    // Freeze list order within this screen session (avoid jumping when status changes)
    var lockedPluginOrder by remember { mutableStateOf<List<String>?>(null) }

    // Main tab state: 0 = My Servers, 1 = Browse
    var mainTabIndex by remember { mutableStateOf(0) }
    
    // Browse tab state
    val marketViewModel: MCPMarketViewModel = remember {
        MCPMarketViewModel.Factory(context, mcpRepository).create(MCPMarketViewModel::class.java)
    }
    val browseServers by marketViewModel.mcpIssues.collectAsState()
    val isBrowseLoading by marketViewModel.isLoading.collectAsState()
    val browseSearchQuery by marketViewModel.searchQuery.collectAsState()
    var selectedBrowseServer by remember { mutableStateOf<com.twent.data.api.GitHubIssue?>(null) }
    
    // Load browse data on first view
    LaunchedEffect(Unit) {
        marketViewModel.loadMCPMarketData()
    }

    suspend fun refreshMcpScreen() {
        if (isRefreshing) return
        isRefreshing = true
        try {
            mcpRepository.syncBridgeStatus()
            mcpRepository.refreshPluginList()
            lockedPluginOrder = null
        } finally {
            isRefreshing = false
        }
    }

    fun awaitPluginVisible(pluginId: String, onDone: () -> Unit) {
        pendingPluginId = pluginId
        scope.launch {
            try {
                refreshMcpScreen()
                withTimeoutOrNull(20_000) {
                    mcpRepository.installedPluginIds.first { it.contains(pluginId) }
                }
            } finally {
                pendingPluginId = null
                onDone()
            }
        }
    }

    // 在应用启动时检查自动启动设置，而不是等待UI完全加载
    LaunchedEffect(Unit) {
        // 仅在首次加载时执行一次
        if (!initialAutoStartPerformed.value) {
            com.twent.util.AppLogger.d("MCPConfigScreen", "初始化 - 检查服务器状态")

            refreshMcpScreen()

            // 只记录服务器状态，不再重复启动服务器(已由 Application 中的 initAndAutoStartPlugins 控制)
            val anyServerRunning = serverStatusMap.values.any { it.active }
            if (anyServerRunning) {
                com.twent.util.AppLogger.d("MCPConfigScreen", "MCP服务器已在运行")
            } else {
                com.twent.util.AppLogger.d("MCPConfigScreen", "MCP服务器未运行")
            }

            // 读取并记录已安装的MCP插件列表，但不执行任何操作
            com.twent.util.AppLogger.d("MCPConfigScreen", "已安装的MCP插件列表:")
            installedPlugins.forEach { pluginId ->
                try {
                    val isEnabled = mcpLocalServer.isServerEnabled(pluginId) // 从配置读取
                    com.twent.util.AppLogger.d("MCPConfigScreen", "插件ID: $pluginId, 已启用: $isEnabled")
                } catch (e: Exception) {
                    com.twent.util.AppLogger.e("MCPConfigScreen", "无法读取插件 $pluginId 的启用状态: ${e.message}")
                }
            }

            initialAutoStartPerformed.value = true
        }
    }

    // 界面状态
    var selectedPluginId by remember { mutableStateOf<String?>(null) }
    var pluginConfigJson by remember { mutableStateOf("") }
    var selectedPluginForDetails by remember {
        mutableStateOf<MCPLocalServer.PluginMetadata?>(
                null
        )
    }
    var pluginToDeploy by remember { mutableStateOf<String?>(null) }

    // 添加新的状态变量来跟踪对话框展示
    var showConfirmDialog by remember { mutableStateOf(false) }
    var showCustomCommandsDialog by remember { mutableStateOf(false) }

    // 添加导入对话框状态
    var showImportDialog by remember { mutableStateOf(false) }
    var repoUrlInput by remember { mutableStateOf("") }
    var pluginNameInput by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    // 新增：导入方式选择和压缩包路径
    var importTabIndex by remember { mutableStateOf(3) } // 0: 仓库导入, 1: 压缩包导入, 2: 远程服务, 3: 配置导入
    var zipFilePath by remember { mutableStateOf("") }
    var showFilePickerDialog by remember { mutableStateOf(false) }

    // 新增：远程服务相关状态
    var remoteEndpointInput by remember { mutableStateOf("") }
    var remoteConnectionType by remember { mutableStateOf("httpStream") }
    var remoteConnectionTypeExpanded by remember { mutableStateOf(false) }
    var remoteBearerToken by remember { mutableStateOf("") }
    var remoteEnvVars by remember { mutableStateOf(emptyMap<String, String>()) }
    var remoteHeaders by remember { mutableStateOf(emptyMap<String, String>()) }
    var showRemoteEnvDialog by remember { mutableStateOf(false) }
    var showRemoteHeadersDialog by remember { mutableStateOf(false) }
    
    // 新增：配置导入相关状态
    var configJsonInput by remember { mutableStateOf("") }

    // 新增：远程服务编辑对话框状态
    var showRemoteEditDialog by remember { mutableStateOf(false) }
    var editingRemoteServer by remember { mutableStateOf<MCPLocalServer.PluginMetadata?>(null) }




    // Effect to fetch and display tools when MCP servers start
    val isPluginLoading by pluginLoadingState.isVisible.collectAsState()
    val wasPluginLoading = remember { mutableStateOf(isPluginLoading) }
    var toolRefreshTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(isPluginLoading) {
        if (wasPluginLoading.value && !isPluginLoading) {
            // Loading has just finished, trigger a refresh.
            toolRefreshTrigger++
        }
        wasPluginLoading.value = isPluginLoading
    }
    
    // 存储每个插件的工具信息
    var pluginToolsMap by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    // 计算插件启动统计 - 只统计已启用的插件
    val totalEnabledPlugins = remember(installedPlugins) {
        installedPlugins.count { pluginId -> mcpLocalServer.isServerEnabled(pluginId) }
    }
    val successfulToolRequests = remember { mutableStateOf(0) }
    
    // 更新成功请求工具的插件数量
    LaunchedEffect(pluginToolsMap) {
        successfulToolRequests.value = pluginToolsMap.filter { it.value.isNotEmpty() }.size
    }

    val computedSortedPluginIds = remember(
        installedPlugins,
        pluginToolsMap,
        serverStatusMap,
        mcpConfigSnapshot
    ) {
        installedPlugins
            .toList()
            .sortedWith(
                compareBy<String> { pluginId ->
                    val enabled = mcpLocalServer.isServerEnabled(pluginId)
                    val loaded = pluginToolsMap[pluginId]?.isNotEmpty() == true
                    when {
                        enabled && loaded -> 0
                        enabled -> 1
                        else -> 2
                    }
                }.thenBy { pluginId ->
                    getPluginDisplayName(pluginId, mcpRepository).lowercase(Locale.getDefault())
                }
            )
    }

    // Lock order once tools are loaded (so the initial "good" sort is applied, then frozen)
    LaunchedEffect(isToolsLoading, installedPlugins, toolRefreshTrigger) {
        if (lockedPluginOrder == null && installedPlugins.isNotEmpty() && !isToolsLoading) {
            lockedPluginOrder = computedSortedPluginIds
        }
    }

    val sortedPluginIds = remember(lockedPluginOrder, installedPlugins, computedSortedPluginIds) {
        val installedSet = installedPlugins.toSet()
        val base = (lockedPluginOrder ?: computedSortedPluginIds)
        val kept = base.filter { installedSet.contains(it) }
        val missing = installedSet - kept.toSet()
        if (missing.isEmpty()) {
            kept
        } else {
            kept + missing.sortedBy { pluginId ->
                getPluginDisplayName(pluginId, mcpRepository).lowercase(Locale.getDefault())
            }
        }
    }

    LaunchedEffect(installedPlugins, toolRefreshTrigger) {
        isToolsLoading = true
        // 只有在安装了插件后才运行
        if (installedPlugins.isEmpty()) {
            AppLogger.d("MCPConfigScreen", "No installed plugins, clearing tool list.")
            pluginToolsMap = emptyMap()
            isToolsLoading = false
            return@LaunchedEffect
        }

        // Give services a moment to initialize after starting
        delay(1000)

        AppLogger.d("MCPConfigScreen", "Fetching tools for installed services...")

        val toolsMap = mutableMapOf<String, List<String>>()

        try {
            // 遍历已安装的插件，获取每个插件的工具信息
            for (pluginId in installedPlugins) {
                try {
                    val client = MCPBridgeClient(context, pluginId)
                    val serviceInfo = client.getServiceInfo()

                    if (serviceInfo != null && serviceInfo.toolNames.isNotEmpty()) {
                        toolsMap[pluginId] = serviceInfo.toolNames
                        AppLogger.d("MCPConfigScreen", "Plugin $pluginId has ${serviceInfo.toolNames.size} tools: ${serviceInfo.toolNames.joinToString(", ")}")
                    } else {
                        AppLogger.d("MCPConfigScreen", "Plugin $pluginId: no cached tools found.")
                    }
                } catch (e: Exception) {
                    AppLogger.e("MCPConfigScreen", "Error getting tools for plugin $pluginId: ${e.message}")
                }
            }

            // 更新工具映射
            pluginToolsMap = toolsMap

            if (toolsMap.isNotEmpty()) {
                val totalTools = toolsMap.values.sumOf { it.size }
                AppLogger.i("MCPConfigScreen", "Loaded $totalTools tools from ${toolsMap.size} plugins")
            } else {
                AppLogger.i("MCPConfigScreen", "No tools found for any installed plugins.")
            }
        } catch (e: Exception) {
            AppLogger.e("MCPConfigScreen", "Error fetching tools", e)
            Toast.makeText(context, context.getString(R.string.tools_load_error, e.message), Toast.LENGTH_SHORT).show()
        } finally {
            isToolsLoading = false
        }
    }


    // 获取选中插件的配置
    LaunchedEffect(selectedPluginId) {
        selectedPluginId?.let { pluginConfigJson = mcpLocalServer.getPluginConfig(it) }
    }

    // 监听部署状态变化，当成功时显示提示
    LaunchedEffect(deploymentStatus) {
        if (deploymentStatus is MCPDeployer.DeploymentStatus.Success) {
            currentDeployingPlugin?.let { pluginId ->
                Toast.makeText(context, context.getString(R.string.plugin_deployed_success, getPluginDisplayName(pluginId, mcpRepository)), Toast.LENGTH_SHORT).show()
            }
        }
    }


    // Browse server detail dialog
    if (selectedBrowseServer != null) {
        BrowseServerDetailDialog(
            issue = selectedBrowseServer!!,
            viewModel = marketViewModel,
            context = context,
            onDismiss = { selectedBrowseServer = null }
        )
    }
    

    // 插件详情对话框
    if (selectedPluginForDetails != null) {
        val installedPath = viewModel.getInstalledPath(selectedPluginForDetails!!.id)
        MCPServerDetailsDialog(
                server = selectedPluginForDetails!!,
                onDismiss = { selectedPluginForDetails = null },
                onInstall = { /* 不需要安装功能 */},
                onUninstall = { server ->
                    viewModel.uninstallServer(server)
                    selectedPluginForDetails = null
                },
                installedPath = installedPath,
                pluginConfig = pluginConfigJson,
                onSaveConfig = {
                    selectedPluginId?.let { pluginId ->
                        scope.launch {
                        mcpLocalServer.savePluginConfig(pluginId, pluginConfigJson)
                            Toast.makeText(context, context.getString(R.string.config_saved), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onUpdateConfig = { newConfig -> pluginConfigJson = newConfig }
        )
    }

    // 部署确认对话框 - 新增
    if (showConfirmDialog && pluginToDeploy != null) {
        com.twent.ui.features.packages.screens.mcp.components.MCPDeployConfirmDialog(
                pluginName = getPluginDisplayName(pluginToDeploy!!, mcpRepository),
                onDismissRequest = {
                    showConfirmDialog = false
                    pluginToDeploy = null
                },
                onConfirm = {
                    // 在协程内部复制当前的pluginId避免外部状态变化导致空指针异常
                    val pluginId = pluginToDeploy!!
                    
                    // 使用默认命令部署（会自动获取命令）
                    deployViewModel.deployPlugin(pluginId)

                    // 重置状态
                    showConfirmDialog = false
                    pluginToDeploy = null
                },
                onCustomize = {
                    // 先关闭确认对话框，然后显示命令编辑对话框
                    showConfirmDialog = false
                    showCustomCommandsDialog = true

                    // 立即尝试获取命令，不要等到命令编辑对话框渲染后再获取
                    scope.launch {
                        val pluginId = pluginToDeploy
                        if (pluginId != null && deployViewModel.generatedCommands.value.isEmpty()) {
                            deployViewModel.getDeployCommands(pluginId)
                        }
                    }
                }
        )
    }

    // 命令编辑对话框 - 修改为只在选择自定义后显示
    if (showCustomCommandsDialog && pluginToDeploy != null) {
        // 检查命令是否已生成
        val commandsAvailable =
                deployViewModel.generatedCommands.collectAsState().value.isNotEmpty()

        // 显示命令编辑对话框，暂时移除isLoading参数
        com.twent.ui.features.packages.screens.mcp.components.MCPCommandsEditDialog(
                pluginName = getPluginDisplayName(pluginToDeploy!!, mcpRepository),
                commands = deployViewModel.generatedCommands.value,
                // 注释掉isLoading参数直到MCPCommandsEditDialog.kt的修改生效
                // isLoading = !commandsAvailable,
                onDismissRequest = {
                    showCustomCommandsDialog = false
                    pluginToDeploy = null
                },
                onConfirm = { customCommands ->
                    // 在协程内部复制插件ID以避免空指针异常
                    val pluginId = pluginToDeploy!!
                    deployViewModel.deployPluginWithCommands(pluginId, customCommands)

                    // 重置状态
                    showCustomCommandsDialog = false
                    pluginToDeploy = null
                }
        )

        // 如果还没有获取命令，异步获取
        LaunchedEffect(pluginToDeploy) {
            if (!commandsAvailable) {
                deployViewModel.getDeployCommands(pluginToDeploy!!)
            }
        }
    }

    // 新增：远程服务编辑对话框
    if (showRemoteEditDialog && editingRemoteServer != null) {
        RemoteServerEditDialog(
            server = editingRemoteServer!!,
            onDismiss = {
                showRemoteEditDialog = false
                editingRemoteServer = null
            },
            onSave = { updatedServer ->
                viewModel.updateRemoteServer(updatedServer)
                showRemoteEditDialog = false
                editingRemoteServer = null
                Toast.makeText(context, context.getString(R.string.remote_service_updated, updatedServer.name), Toast.LENGTH_SHORT).show()
            }
        )
    }


    // 部署进度对话框
    if (currentDeployingPlugin != null) {
        MCPDeployProgressDialog(
                deploymentStatus = deploymentStatus,
                onDismissRequest = { deployViewModel.resetDeploymentState() },
                onRetry = {
                    currentDeployingPlugin?.let { pluginId ->
                        deployViewModel.deployPlugin(pluginId)
                    }
                },
                pluginName = currentDeployingPlugin?.let { getPluginDisplayName(it, mcpRepository) } ?: "",
                outputMessages = outputMessages,
                environmentVariables = environmentVariables,
                onEnvironmentVariablesChange = { newEnvVars ->
                    deployViewModel.setEnvironmentVariables(newEnvVars)
                }
        )
    }

    // 安装进度对话框
    if (installProgress != null && currentInstallingPlugin != null) {
        // 将值存储在本地变量中以避免智能转换问题
        val currentInstallResult = installResult
        // 判断当前是否是卸载操作
        val isUninstallOperation = 
            if (currentInstallResult is InstallResult.Success) {
                currentInstallResult.pluginPath.isEmpty()
            } else {
                false
            }
        
        MCPInstallProgressDialog(
                installProgress = installProgress,
                onDismissRequest = { viewModel.resetInstallState() },
                result = installResult,
                                        serverName = currentInstallingPlugin?.name ?: stringResource(R.string.mcp_plugin),
                // 添加操作类型参数：卸载/安装
                operationType = if (isUninstallOperation) stringResource(R.string.uninstall) else stringResource(R.string.install)
        )
    }

    // 导入插件对话框
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.import_or_connect_mcp_service)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 添加顶部导入方式选择
                    Column {
                        ScrollableTabRow(
                            selectedTabIndex = importTabIndex,
                            edgePadding = 8.dp,
                            divider = {},
                            indicator = { tabPositions ->
                                if (importTabIndex < tabPositions.size) {
                                    TabRowDefaults.SecondaryIndicator(
                                        Modifier.tabIndicatorOffset(tabPositions[importTabIndex])
                                    )
                                }
                            }
                        ) {
                        Tab(
                            selected = importTabIndex == 0,
                            onClick = { importTabIndex = 0 },
                            text = { 
                                Text(
                                    stringResource(R.string.import_from_repo),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                ) 
                            }
                        )
                        Tab(
                            selected = importTabIndex == 1,
                            onClick = { importTabIndex = 1 },
                            text = { 
                                Text(
                                    stringResource(R.string.import_from_zip),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                ) 
                            }
                        )
                        Tab(
                            selected = importTabIndex == 2,
                            onClick = { importTabIndex = 2 },
                            text = { 
                                Text(
                                    stringResource(R.string.connect_remote_service),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                ) 
                            }
                        )
                        Tab(
                            selected = importTabIndex == 3,
                            onClick = { importTabIndex = 3 },
                            text = {
                                Text(
                                    stringResource(R.string.mcp_config_import),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                        
                        // 滚动提示
                        if (importTabIndex < 2) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = stringResource(R.string.mcp_more_options),
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    stringResource(R.string.mcp_swipe_for_more),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    when (importTabIndex) {
                        0 -> {
                            // 从仓库导入
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.enter_repo_info), 
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        showImportDialog = false
                                        onNavigateToMCPMarket()
                                    }
                                ) {
                                    Text(stringResource(R.string.get_mcp))
                                }
                            }
                            
                            OutlinedTextField(
                                value = repoUrlInput,
                                onValueChange = { repoUrlInput = it },
                                label = { Text(stringResource(R.string.repo_link)) },
                                placeholder = { Text("https://github.com/username/repo") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                            )
                        }
                        1 -> {
                            // 从压缩包导入
                            Text(stringResource(R.string.select_mcp_plugin_zip), style = MaterialTheme.typography.bodyMedium)
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = zipFilePath,
                                    onValueChange = { /* 只读 */ },
                                    label = { Text(stringResource(R.string.plugin_zip_file)) },
                                    placeholder = { Text(stringResource(R.string.select_zip_file)) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    readOnly = true
                                )
                                
                                IconButton(onClick = { showFilePickerDialog = true }) {
                                    Icon(Icons.Default.Folder, contentDescription = stringResource(R.string.select_file))
                                }
                            }
                        }
                        2 -> {
                            // 连接远程服务
                            Text(stringResource(R.string.enter_remote_service_info), style = MaterialTheme.typography.bodyMedium)

                            OutlinedTextField(
                                value = remoteEndpointInput,
                                onValueChange = { remoteEndpointInput = it },
                                label = { Text(stringResource(R.string.host_address)) },
                                placeholder = { Text("http://127.0.0.1:8752") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                            )
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            val connectionTypes = listOf("httpStream", "sse")
                            ExposedDropdownMenuBox(
                                expanded = remoteConnectionTypeExpanded,
                                onExpandedChange = { remoteConnectionTypeExpanded = !remoteConnectionTypeExpanded },
                            ) {
                                OutlinedTextField(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(),
                                    value = remoteConnectionType,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(stringResource(R.string.connection_type)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = remoteConnectionTypeExpanded) },
                                )
                                ExposedDropdownMenu(
                                    expanded = remoteConnectionTypeExpanded,
                                    onDismissRequest = { remoteConnectionTypeExpanded = false },
                                ) {
                                    connectionTypes.forEach { selectionOption ->
                                        DropdownMenuItem(
                                            text = { Text(selectionOption) },
                                            onClick = {
                                                remoteConnectionType = selectionOption
                                                remoteConnectionTypeExpanded = false
                                            },
                                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                        )
                                    }
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            OutlinedTextField(
                                value = remoteBearerToken,
                                onValueChange = { remoteBearerToken = it },
                                label = { Text(stringResource(R.string.mcp_bearer_token_optional)) },
                                placeholder = { Text(stringResource(R.string.mcp_bearer_token_hint)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            // Environment Variables button
                            OutlinedButton(
                                onClick = { showRemoteEnvDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.mcp_env_variables_count, remoteEnvVars.size))
                            }
                            
                            // Custom Headers button
                            OutlinedButton(
                                onClick = { showRemoteHeadersDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.List, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.mcp_custom_headers_count, remoteHeaders.size))
                            }
                        }
                        3 -> {
                            // 配置导入
                            Text(stringResource(R.string.mcp_paste_config_json), style = MaterialTheme.typography.bodyMedium)

                            OutlinedTextField(
                                value = configJsonInput,
                                onValueChange = { configJsonInput = it },
                                label = { Text(stringResource(R.string.mcp_config_content)) },
                                placeholder = { Text("{\n  \"mcpServers\": {\n    \"playwright\": {\n      \"command\": \"npx\",\n      \"args\": [\"@playwright/mcp@latest\"]\n    }\n  }\n}") },
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                maxLines = 8
                            )
                            
                            Spacer(modifier = Modifier.height(8.dp))
                            
                            TextButton(
                                onClick = {
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                    intent.setDataAndType(android.net.Uri.parse(mcpLocalServer.getConfigFilePath()), "application/json")
                                    intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    try {
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        val fileIntent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                        fileIntent.setDataAndType(android.net.Uri.parse("file://${mcpLocalServer.getConfigFilePath()}"), "*/*")
                                        fileIntent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                        try {
                                            context.startActivity(android.content.Intent.createChooser(fileIntent, context.getString(R.string.mcp_open_config_file)))
                                        } catch (e2: Exception) {
                                            Toast.makeText(context, context.getString(R.string.mcp_config_file_location, mcpLocalServer.getConfigFilePath()), Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.mcp_open_config_file), fontSize = 12.sp)
                            }
                        }
                    }
                    
                    if (importTabIndex != 3) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(stringResource(R.string.service_metadata), style = MaterialTheme.typography.titleSmall)
                        
                        OutlinedTextField(
                            value = pluginNameInput,
                            onValueChange = { newValue ->
                                // 只允许英文字母、数字和下划线
                                val filtered = newValue.filter { it.isLetterOrDigit() || it == '_' }
                                pluginNameInput = filtered
                            },
                            label = { Text(stringResource(R.string.plugin_name)) },
                            placeholder = { Text(stringResource(R.string.my_mcp_plugin)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            supportingText = { 
                                Text(
                                    stringResource(R.string.plugin_name_description),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val isRemote = importTabIndex == 2
                        val isConfigImport = importTabIndex == 3
                        val isRepoImport = importTabIndex == 0 && repoUrlInput.isNotBlank() && pluginNameInput.isNotBlank()
                        val isZipImport = importTabIndex == 1 && zipFilePath.isNotBlank() && pluginNameInput.isNotBlank()
                        val isRemoteConnect = isRemote && remoteEndpointInput.isNotBlank() && pluginNameInput.isNotBlank()

                        if (isConfigImport) {
                            if (configJsonInput.isNotBlank()) {
                                isImporting = true
                                scope.launch {
                                    AppLogger.d("MCPConfigScreen", "开始导入配置，内容长度: ${configJsonInput.length}")
                                    try {
                                        val result = mcpLocalServer.mergeConfigFromJson(configJsonInput)
                                        result.onSuccess { count ->
                                            AppLogger.i("MCPConfigScreen", "配置导入成功，合并了 $count 个服务器")
                                            Toast.makeText(context, context.getString(R.string.mcp_merged_servers, count), Toast.LENGTH_SHORT).show()
                                            refreshMcpScreen()
                                            configJsonInput = ""
                                            showImportDialog = false
                                        }.onFailure { error ->
                                            AppLogger.e("MCPConfigScreen", "配置导入失败: ${error.message}", error)
                                            Toast.makeText(context, context.getString(R.string.mcp_merge_failed, error.message ?: "Unknown error"), Toast.LENGTH_LONG).show()
                                        }
                                    } catch (e: Exception) {
                                        AppLogger.e("MCPConfigScreen", "配置导入异常", e)
                                        Toast.makeText(context, context.getString(R.string.mcp_import_exception, e.message ?: "Unknown error"), Toast.LENGTH_LONG).show()
                                    } finally {
                                        isImporting = false
                                    }
                                }
                            } else {
                                Toast.makeText(context, context.getString(R.string.mcp_please_enter_config), Toast.LENGTH_SHORT).show()
                            }
                        } else if (isRepoImport || isZipImport || isRemoteConnect) {
                            // 检查插件ID是否冲突
                            val proposedId = pluginNameInput.replace(" ", "_").lowercase()
                            if (mcpRepository.isPluginInstalled(proposedId)) {
                                Toast.makeText(context, context.getString(R.string.plugin_already_exists, pluginNameInput), Toast.LENGTH_SHORT).show()
                                return@Button
                            }

                            isImporting = true
                            // 生成一个唯一的ID，移除 "import_" 前缀
                            val importId = proposedId
                            
                            // 创建服务器对象（描述将由自动生成功能填充）
                            val server = MCPLocalServer.PluginMetadata(
                                id = importId,
                                name = pluginNameInput,
                                description = "", // 将由自动生成功能填充
                                logoUrl = "",
                                author = "",
                                isInstalled = isRemote, // 远程服务视为"已安装"
                                version = "1.0.0",
                                updatedAt = "",
                                longDescription = "", // 将由自动生成功能填充
                                repoUrl = if (importTabIndex == 0) repoUrlInput else "",
                                type = if(isRemote) "remote" else "local",
                                endpoint = if(isRemote) remoteEndpointInput else null,
                                connectionType = if(isRemote) remoteConnectionType else "httpStream",
                                bearerToken = if(isRemote && remoteBearerToken.isNotBlank()) remoteBearerToken else null,
                                env = if(isRemote && remoteEnvVars.isNotEmpty()) remoteEnvVars else null,
                                headers = if(isRemote && remoteHeaders.isNotEmpty()) remoteHeaders else null
                            )
                            
                            if(isRemote){
                                // 对于远程服务，直接保存到仓库
                                viewModel.addRemoteServer(server)
                                Toast.makeText(context, context.getString(R.string.remote_service_added, server.name), Toast.LENGTH_SHORT).show()
                            } else {
                                // 本地插件走安装流程
                            if (importTabIndex == 0) {
                                viewModel.installServerWithObject(server)
                            } else {
                                viewModel.installServerFromZip(server, zipFilePath)
                                }
                            }
                            
                            // 清空输入并关闭对话框
                            repoUrlInput = ""
                            pluginNameInput = ""
                            zipFilePath = ""
                            remoteEndpointInput = ""
                            remoteConnectionType = "httpStream"
                            remoteConnectionTypeExpanded = false
                            remoteBearerToken = ""
                            remoteEnvVars = emptyMap()
                            remoteHeaders = emptyMap()
                            showImportDialog = false

                            awaitPluginVisible(importId) {
                                isImporting = false
                            }
                        } else {
                            val errorMessage = when (importTabIndex) {
                                0 -> context.getString(R.string.enter_repo_link_and_name)
                                1 -> context.getString(R.string.select_zip_and_enter_name)
                                else -> context.getString(R.string.enter_complete_remote_info)
                            }
                            Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isImporting && 
                             ((importTabIndex == 0 && repoUrlInput.isNotBlank() && pluginNameInput.isNotBlank()) ||
                              (importTabIndex == 1 && zipFilePath.isNotBlank() && pluginNameInput.isNotBlank()) ||
                              (importTabIndex == 2 && remoteEndpointInput.isNotBlank() && pluginNameInput.isNotBlank()) ||
                              (importTabIndex == 3 && configJsonInput.isNotBlank()))
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(when(importTabIndex) {
                        2 -> stringResource(R.string.connect)
                        3 -> stringResource(R.string.mcp_merge_config)
                        else -> stringResource(R.string.import_action)
                    })
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    repoUrlInput = ""
                    pluginNameInput = ""
                    zipFilePath = ""
                    remoteEndpointInput = ""
                            remoteConnectionType = "httpStream"
                            remoteConnectionTypeExpanded = false
                            remoteBearerToken = ""
                            remoteEnvVars = emptyMap()
                            remoteHeaders = emptyMap()
                            configJsonInput = ""
                            showImportDialog = false
                        }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    
    // Remote server env vars dialog (for add remote server flow)
    if (showRemoteEnvDialog) {
        AlertDialog(
            onDismissRequest = { showRemoteEnvDialog = false },
            title = { Text(stringResource(R.string.mcp_env_variables)) },
            text = {
                Column {
                    // List existing env vars
                    remoteEnvVars.forEach { (key, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(key, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { remoteEnvVars = remoteEnvVars - key }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    // Add new env var
                    var tempEnvKey by remember { mutableStateOf("") }
                    var tempEnvValue by remember { mutableStateOf("") }
                    
                    OutlinedTextField(
                        value = tempEnvKey,
                        onValueChange = { tempEnvKey = it },
                        label = { Text(stringResource(R.string.mcp_var_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("API_KEY") }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = tempEnvValue,
                        onValueChange = { tempEnvValue = it },
                        label = { Text(stringResource(R.string.mcp_var_value)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (tempEnvKey.isNotBlank()) {
                                remoteEnvVars = remoteEnvVars + (tempEnvKey to tempEnvValue)
                                tempEnvKey = ""
                                tempEnvValue = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.mcp_add_var))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRemoteEnvDialog = false }) { Text(stringResource(R.string.mcp_confirm)) }
            }
        )
    }
    
    // Remote server headers dialog (for add remote server flow)
    if (showRemoteHeadersDialog) {
        AlertDialog(
            onDismissRequest = { showRemoteHeadersDialog = false },
            title = { Text(stringResource(R.string.mcp_custom_headers)) },
            text = {
                Column {
                    remoteHeaders.forEach { (key, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(key, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { remoteHeaders = remoteHeaders - key }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    var tempHeaderKey by remember { mutableStateOf("") }
                    var tempHeaderValue by remember { mutableStateOf("") }
                    
                    OutlinedTextField(
                        value = tempHeaderKey,
                        onValueChange = { tempHeaderKey = it },
                        label = { Text(stringResource(R.string.mcp_header_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("X-API-Key") }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = tempHeaderValue,
                        onValueChange = { tempHeaderValue = it },
                        label = { Text(stringResource(R.string.mcp_var_value)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (tempHeaderKey.isNotBlank()) {
                                remoteHeaders = remoteHeaders + (tempHeaderKey to tempHeaderValue)
                                tempHeaderKey = ""
                                tempHeaderValue = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.mcp_add_header))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRemoteHeadersDialog = false }) { Text(stringResource(R.string.mcp_confirm)) }
            }
        )
    }
    
    // 文件选择对话框
    if (showFilePickerDialog) {
        AlertDialog(
            onDismissRequest = { showFilePickerDialog = false },
            title = { Text(stringResource(R.string.select_mcp_plugin_zip_title)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.use_system_file_picker))
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            // 触发系统文件选择器
                            val intent = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
                            intent.type = "application/zip"
                            val chooser = android.content.Intent.createChooser(intent, context.getString(R.string.choose_mcp_plugin_zip))
                            
                            // 使用Activity启动选择器
                            val activity = context as? android.app.Activity
                            activity?.startActivityForResult(chooser, 1001)
                            
                            // 设置监听器接收选择结果
                            val activityResultCallback = object : androidx.activity.result.ActivityResultCallback<androidx.activity.result.ActivityResult> {
                                override fun onActivityResult(result: androidx.activity.result.ActivityResult) {
                                    if (result.resultCode == android.app.Activity.RESULT_OK) {
                                        result.data?.data?.let { uri ->
                                            // 获取文件路径
                                            val cursor = context.contentResolver.query(uri, null, null, null, null)
                                            cursor?.use {
                                                if (it.moveToFirst()) {
                                                    val displayName = it.getString(it.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME))
                                                    zipFilePath = displayName
                                                    
                                                    // 保存URI以便后续处理
                                                    viewModel.setSelectedZipUri(uri)
                                                }
                                            }
                                        }
                                    }
                                    showFilePickerDialog = false
                                }
                            }
                            
                            // 注册回调
                            val registry = (context as androidx.activity.ComponentActivity).activityResultRegistry
                            val launcher = registry.register("zip_picker", androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), activityResultCallback)
                            launcher.launch(chooser)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.open_file_picker))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showFilePickerDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val isAnyLoading =
        isRefreshing || isToolsLoading || isImporting || isPluginLoading || pendingPluginId != null

    val isEmptyLoading = installedPlugins.isEmpty() && (isAnyLoading || !initialAutoStartPerformed.value)
    
    CustomScaffold(
            floatingActionButton = {
                if (!isEmptyLoading) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 启动插件按钮
                        FloatingActionButton(
                            onClick = {
                                if (!isAnyLoading) {
                                    val lifecycleScope = activity?.lifecycleScope
                                    if (lifecycleScope != null) {
                                        pluginLoadingState.reset() // 确保每次都重置状态
                                        pluginLoadingState.show()
                                        pluginLoadingState.initializeMCPServer(context, lifecycleScope)
                                    } else {
                                        Toast.makeText(context, "Failed to start plugin loading", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(56.dp)
                        ) {
                            if (isAnyLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            } else {
                                Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.start_plugin))
                            }
                        }
                        
                        // Import button (Plus icon)
                        FloatingActionButton(
                            onClick = {
                                showImportDialog = true
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.import_action))
                        }
                    }
                }
            }
    ) { padding ->
        if (isEmptyLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                // Main tabs: My Servers | Browse
                TabRow(
                    selectedTabIndex = mainTabIndex,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Tab(
                        selected = mainTabIndex == 0,
                        onClick = { mainTabIndex = 0 },
                        text = { Text("My Servers") },
                        icon = { Icon(Icons.Default.Storage, contentDescription = null) }
                    )
                    Tab(
                        selected = mainTabIndex == 1,
                        onClick = { mainTabIndex = 1 },
                        text = { Text("Browse") },
                        icon = { Icon(Icons.Default.Explore, contentDescription = null) }
                    )
                }
                
                // Tab content
                when (mainTabIndex) {
                    0 -> MyServersTab(
                        installedPlugins = installedPlugins,
                        sortedPluginIds = sortedPluginIds,
                        mcpRepository = mcpRepository,
                        mcpLocalServer = mcpLocalServer,
                        viewModel = viewModel,
                        totalEnabledPlugins = totalEnabledPlugins,
                        successfulToolRequests = successfulToolRequests,
                        pluginToolsMap = pluginToolsMap,
                        isRefreshing = isRefreshing,
                        scope = scope,
                        context = context,
                        onPluginSelected = { pluginInfo ->
                            selectedPluginForDetails = pluginInfo
                        },
                        onRefresh = {
                            scope.launch {
                                refreshMcpScreen()
                            }
                        }
                    )
                    1 -> BrowseServersTab(
                        servers = browseServers,
                        isLoading = isBrowseLoading,
                        searchQuery = browseSearchQuery,
                        onSearchQueryChange = { marketViewModel.setSearchQuery(it) },
                        onServerClick = { selectedBrowseServer = it }
                    )
                }
            }
        }
    }
    
    // Browse server detail dialog
    if (selectedBrowseServer != null) {
        BrowseServerDetailDialog(
            issue = selectedBrowseServer!!,
            viewModel = marketViewModel,
            context = context,
            onDismiss = { selectedBrowseServer = null }
        )
    }
    
    // 插件详情对话框
    if (selectedPluginForDetails != null) {
        val installedPath = viewModel.getInstalledPath(selectedPluginForDetails!!.id)
        MCPServerDetailsDialog(
            server = selectedPluginForDetails!!,
            onDismiss = { selectedPluginForDetails = null },
            onInstall = { /* No-op */ },
            onUninstall = { server ->
                viewModel.uninstallServer(server)
                selectedPluginForDetails = null
            },
            installedPath = installedPath,
            pluginConfig = pluginConfigJson,
            onSaveConfig = {
                selectedPluginId?.let { pluginId ->
                    scope.launch {
                        mcpLocalServer.savePluginConfig(pluginId, pluginConfigJson)
                        Toast.makeText(context, context.getString(R.string.config_saved), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onUpdateConfig = { newConfig -> pluginConfigJson = newConfig }
        )
    }

    // Remote server edit dialog
    if (showRemoteEditDialog && editingRemoteServer != null) {
        RemoteServerEditDialog(
            server = editingRemoteServer!!,
            onDismiss = {
                showRemoteEditDialog = false
                editingRemoteServer = null
            },
            onSave = { updatedServer ->
                viewModel.updateRemoteServer(updatedServer)
                showRemoteEditDialog = false
                editingRemoteServer = null
                Toast.makeText(context, context.getString(R.string.remote_service_updated, updatedServer.name), Toast.LENGTH_SHORT).show()
            }
        )
    }
}

// Utility functions
private fun getPluginDisplayName(pluginId: String, mcpRepository: MCPRepository): String {
    val pluginInfo = mcpRepository.getInstalledPluginInfo(pluginId)
    val originalName = pluginInfo?.name

    if (originalName != null && originalName.isNotBlank()) {
        return originalName
    }

    return when {
        pluginId.contains("/") -> pluginId.split("/").last().replace("-", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        pluginId.startsWith("official_") ->
            pluginId.removePrefix("official_").replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        else -> pluginId
    }
}

// 获取插件元数据
private fun getPluginAsServer(
    pluginId: String,
    mcpRepository: MCPRepository,
    context: Context
): MCPLocalServer.PluginMetadata? {
    val pluginInfo = mcpRepository.getInstalledPluginInfo(pluginId)

    // 尝试从内存中的服务器列表查找
    val existingServer = mcpRepository.mcpServers.value.find { it.id == pluginId }

    // 如果在列表中找到，直接使用
    if (existingServer != null) {
        return existingServer.copy(isInstalled = true)
    }

    val displayName = getPluginDisplayName(pluginId, mcpRepository)

    return MCPLocalServer.PluginMetadata(
        id = pluginId,
        name = displayName,
        description = pluginInfo?.description ?: context.getString(R.string.local_installed_plugin),
        logoUrl = "",
        author = pluginInfo?.author ?: context.getString(R.string.local_installation),
        isInstalled = true,
        version = pluginInfo?.version ?: context.getString(R.string.local_version),
        updatedAt = "",
        longDescription = pluginInfo?.longDescription
            ?: (pluginInfo?.description ?: context.getString(R.string.local_installed_plugin)),
        repoUrl = pluginInfo?.repoUrl ?: "",
        type = pluginInfo?.type ?: "local",
        endpoint = pluginInfo?.endpoint,
        connectionType = pluginInfo?.connectionType
    )
}

@Composable
private fun PluginListItem(
    pluginId: String,
    displayName: String,
    isOfficial: Boolean,
    isRemote: Boolean,
    toolNames: List<String>,
    onClick: () -> Unit,
    onDeploy: () -> Unit,
    onEdit: () -> Unit,
    isEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    isRunning: Boolean = false,
    isDeployed: Boolean = false
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            // 主要信息行：图标 + 名称 + 开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 紧凑的插件图标
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )

                    // 运行状态指示点
                    if (isRunning) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .background(
                                    color = Color(0xFF4CAF50),
                                    shape = RoundedCornerShape(3.dp)
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                // 插件名称和状态
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        
                        // 状态标签
                        if (isOfficial) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.official),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 9.sp
                                )
                            }
                        }
                        
                        if (isRemote) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.remote),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 9.sp
                                )
                            }
                        }
                        
                        if (isDeployed && !isRemote) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.deployed),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                }

                // 紧凑的开关
                Switch(
                    checked = isEnabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                        uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }

            // 工具标签区域（如果有）
            if (toolNames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(toolNames.take(5)) { toolName ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = toolName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    
                    // 如果工具数量超过5个，显示"更多"
                    if (toolNames.size > 5) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.more) + "${toolNames.size - 5}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                }
            }

            // 操作按钮区域 
            if (!isRemote || isRemote) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 主要操作按钮
                    if (!isRemote) {
                        OutlinedButton(
                            onClick = onDeploy,
                            modifier = Modifier.weight(1f).height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (isDeployed) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text(
                                text = if (isDeployed) stringResource(R.string.redeploy) else stringResource(R.string.deploy),
                                style = MaterialTheme.typography.labelMedium,
                                fontSize = 12.sp
                            )
                        }
                    }
                    
                    // 编辑按钮
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.edit),
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteServerEditDialog(
    server: MCPLocalServer.PluginMetadata,
    onDismiss: () -> Unit,
    onSave: (MCPLocalServer.PluginMetadata) -> Unit
) {
    var name by remember { mutableStateOf(server.name) }
    var description by remember { mutableStateOf(server.description) }
    var endpoint by remember { mutableStateOf(server.endpoint ?: "") }
    var connectionType by remember { mutableStateOf(server.connectionType ?: "httpStream") }
    var bearerToken by remember { mutableStateOf(server.bearerToken ?: "") }
    val connectionTypes = listOf("httpStream", "sse")
    var expanded by remember { mutableStateOf(false) }
    val isRemote = server.type == "remote"
    
    // Environment variables state
    var envVars by remember { mutableStateOf(server.env ?: emptyMap()) }
    var showEnvDialog by remember { mutableStateOf(false) }
    var newEnvKey by remember { mutableStateOf("") }
    var newEnvValue by remember { mutableStateOf("") }
    
    // Headers state
    var headers by remember { mutableStateOf(server.headers ?: emptyMap()) }
    var showHeadersDialog by remember { mutableStateOf(false) }
    var newHeaderKey by remember { mutableStateOf("") }
    var newHeaderValue by remember { mutableStateOf("") }
    
    // OAuth config state
    var oauthConfig by remember { mutableStateOf(server.oauthConfig) }
    var showOAuthDialog by remember { mutableStateOf(false) }
    var oauthClientId by remember { mutableStateOf(server.oauthConfig?.clientId ?: "") }
    var oauthClientSecret by remember { mutableStateOf(server.oauthConfig?.clientSecret ?: "") }
    var oauthAuthUrl by remember { mutableStateOf(server.oauthConfig?.authorizationUrl ?: "") }
    var oauthTokenUrl by remember { mutableStateOf(server.oauthConfig?.tokenUrl ?: "") }
    var oauthScopes by remember { mutableStateOf(server.oauthConfig?.scopes?.joinToString(" ") ?: "") }
    var oauthRedirectUri by remember { mutableStateOf(server.oauthConfig?.redirectUri ?: "operit://mcp-oauth-callback") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if(isRemote) stringResource(R.string.edit_remote_service) else stringResource(R.string.edit_plugin_info)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.description)) },
                    modifier = Modifier.fillMaxWidth()
                )
                if(isRemote) {
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text(stringResource(R.string.host_address)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )

                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = !expanded },
                    ) {
                        OutlinedTextField(
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(),
                            value = connectionType,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.connection_type)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                        ) {
                            connectionTypes.forEach { selectionOption ->
                                DropdownMenuItem(
                                    text = { Text(selectionOption) },
                                    onClick = {
                                        connectionType = selectionOption
                                        expanded = false
                                    },
                                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                )
                            }
                        }
                    }
                    
                    OutlinedTextField(
                        value = bearerToken,
                        onValueChange = { bearerToken = it },
                        label = { Text("Bearer Token (Optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Enter bearer token for authentication") }
                    )
                    
                    // Environment Variables Button
                    OutlinedButton(
                        onClick = { showEnvDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.mcp_env_variables_count, envVars.size))
                    }
                    
                    // Headers Button
                    OutlinedButton(
                        onClick = { showHeadersDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.List, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.mcp_custom_headers_count, headers.size))
                    }
                    
                    // OAuth Config Button
                    OutlinedButton(
                        onClick = { showOAuthDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (oauthConfig != null) "OAuth Configured ✓" else "Configure OAuth")
                    }
                    
                    // Start OAuth Flow Button (only shown when OAuth is configured)
                    if (oauthConfig != null && oauthConfig?.authorizationUrl?.isNotEmpty() == true) {
                        val contextForOAuth = LocalContext.current
                        Button(
                            onClick = {
                                // Build OAuth authorization URL and open browser
                                val authUrl = buildOAuthAuthorizationUrl(oauthConfig!!)
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl))
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                try {
                                    contextForOAuth.startActivity(intent)
                                } catch (e: Exception) {
                                    Toast.makeText(contextForOAuth, contextForOAuth.getString(R.string.mcp_cannot_open_browser, e.message ?: ""), Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.mcp_oauth_start_flow))
                        }
                        
                        // Show OAuth status
                        if (oauthConfig?.accessToken != null) {
                            Text(
                                "✓ Authenticated (token expires: ${if (oauthConfig?.tokenExpiresAt ?: 0 > 0) "yes" else "never"})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updatedServer = server.copy(
                        name = name,
                        description = description,
                        endpoint = if(isRemote) endpoint else server.endpoint,
                        connectionType = if(isRemote) connectionType else server.connectionType,
                        bearerToken = if(isRemote && bearerToken.isNotBlank()) bearerToken else null,
                        env = if(isRemote && envVars.isNotEmpty()) envVars else null,
                        headers = if(isRemote && headers.isNotEmpty()) headers else null,
                        oauthConfig = if(isRemote) oauthConfig else null
                    )
                    onSave(updatedServer)
                },
                enabled = name.isNotBlank() && if(isRemote) endpoint.isNotBlank() else true
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
    
    // Environment Variables Dialog
    if (showEnvDialog) {
        AlertDialog(
            onDismissRequest = { showEnvDialog = false },
            title = { Text("Environment Variables") },
            text = {
                Column {
                    // List existing env vars
                    envVars.forEach { (key, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(key, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { envVars = envVars - key }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    // Add new env var
                    OutlinedTextField(
                        value = newEnvKey,
                        onValueChange = { newEnvKey = it },
                        label = { Text(stringResource(R.string.mcp_variable_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("API_KEY") }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = newEnvValue,
                        onValueChange = { newEnvValue = it },
                        label = { Text(stringResource(R.string.mcp_value)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (newEnvKey.isNotBlank()) {
                                envVars = envVars + (newEnvKey to newEnvValue)
                                newEnvKey = ""
                                newEnvValue = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEnvDialog = false }) { Text(stringResource(R.string.mcp_done)) }
            }
        )
    }
    
    // Headers Dialog
    if (showHeadersDialog) {
        AlertDialog(
            onDismissRequest = { showHeadersDialog = false },
            title = { Text("Custom Headers") },
            text = {
                Column {
                    headers.forEach { (key, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(key, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { headers = headers - key }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = newHeaderKey,
                        onValueChange = { newHeaderKey = it },
                        label = { Text("Header Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("X-API-Key") }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = newHeaderValue,
                        onValueChange = { newHeaderValue = it },
                        label = { Text("Value") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (newHeaderKey.isNotBlank()) {
                                headers = headers + (newHeaderKey to newHeaderValue)
                                newHeaderKey = ""
                                newHeaderValue = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHeadersDialog = false }) { Text(stringResource(R.string.mcp_done)) }
            }
        )
    }
    
    // OAuth Config Dialog
    if (showOAuthDialog) {
        AlertDialog(
            onDismissRequest = { showOAuthDialog = false },
            title = { Text(stringResource(R.string.mcp_oauth_configuration)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = oauthClientId,
                        onValueChange = { oauthClientId = it },
                        label = { Text(stringResource(R.string.mcp_oauth_client_id)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = oauthClientSecret,
                        onValueChange = { oauthClientSecret = it },
                        label = { Text(stringResource(R.string.mcp_oauth_client_secret)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = oauthAuthUrl,
                        onValueChange = { oauthAuthUrl = it },
                        label = { Text(stringResource(R.string.mcp_oauth_auth_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("https://auth.example.com/authorize") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    OutlinedTextField(
                        value = oauthTokenUrl,
                        onValueChange = { oauthTokenUrl = it },
                        label = { Text(stringResource(R.string.mcp_oauth_token_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("https://auth.example.com/token") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    OutlinedTextField(
                        value = oauthScopes,
                        onValueChange = { oauthScopes = it },
                        label = { Text(stringResource(R.string.mcp_oauth_scopes)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("read write profile") }
                    )
                    OutlinedTextField(
                        value = oauthRedirectUri,
                        onValueChange = { oauthRedirectUri = it },
                        label = { Text(stringResource(R.string.mcp_oauth_redirect_uri)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = {
                            oauthConfig = null
                            showOAuthDialog = false
                        }
                    ) { Text(stringResource(R.string.mcp_clear)) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (oauthClientId.isNotBlank() && oauthAuthUrl.isNotBlank() && oauthTokenUrl.isNotBlank()) {
                                oauthConfig = MCPLocalServer.OAuthConfig(
                                    clientId = oauthClientId,
                                    clientSecret = oauthClientSecret.ifBlank { null },
                                    authorizationUrl = oauthAuthUrl,
                                    tokenUrl = oauthTokenUrl,
                                    scopes = oauthScopes.split(" ").filter { it.isNotBlank() },
                                    redirectUri = oauthRedirectUri,
                                    accessToken = server.oauthConfig?.accessToken,
                                    refreshToken = server.oauthConfig?.refreshToken,
                                    tokenExpiresAt = server.oauthConfig?.tokenExpiresAt ?: 0L
                                )
                            }
                            showOAuthDialog = false
                        },
                        enabled = oauthClientId.isNotBlank() && oauthAuthUrl.isNotBlank() && oauthTokenUrl.isNotBlank()
                    ) { Text("Save") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showOAuthDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Build OAuth authorization URL with required parameters
 */
private fun buildOAuthAuthorizationUrl(config: MCPLocalServer.OAuthConfig): String {
    val state = config.clientId // Use client ID as state for simplicity
    val scope = config.scopes.joinToString(" ")
    
    return buildString {
        append(config.authorizationUrl)
        if (!contains("?")) append("?") else append("&")
        append("client_id=${Uri.encode(config.clientId)}")
        append("&redirect_uri=${Uri.encode(config.redirectUri)}")
        append("&response_type=code")
        append("&state=${Uri.encode(state)}")
        if (scope.isNotEmpty()) {
            append("&scope=${Uri.encode(scope)}")
        }
    }
}

@Composable
private fun MyServersTab(
    installedPlugins: Set<String>,
    sortedPluginIds: List<String>,
    mcpRepository: MCPRepository,
    mcpLocalServer: MCPLocalServer,
    viewModel: MCPViewModel,
    totalEnabledPlugins: Int,
    successfulToolRequests: androidx.compose.runtime.MutableState<Int>,
    pluginToolsMap: Map<String, List<String>>,
    isRefreshing: Boolean,
    scope: kotlinx.coroutines.CoroutineScope,
    context: android.content.Context,
    onPluginSelected: (MCPLocalServer.PluginMetadata) -> Unit,
    onRefresh: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 200.dp)
    ) {
        // Status indicator with refresh button
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.mcp_management),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Refresh button
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(32.dp)
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh",
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // Status indicator
                        Box(
                            modifier = Modifier.size(8.dp).background(
                                color = when {
                                    totalEnabledPlugins == 0 -> Color.Gray
                                    successfulToolRequests.value == totalEnabledPlugins -> Color.Green
                                    successfulToolRequests.value > 0 -> Color(0xFFFFA500)
                                    else -> Color.Red
                                },
                                shape = RoundedCornerShape(4.dp)
                            )
                        )
                        Text(
                            text = "${successfulToolRequests.value}/$totalEnabledPlugins",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        
        if (installedPlugins.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Extension,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.no_mcp_plugins_installed),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.browse_and_install_mcp_plugins),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(sortedPluginIds) { pluginId ->
                val pluginInfo = mcpRepository.getInstalledPluginInfo(pluginId)
                val isRemote = pluginInfo?.type == "remote"
                val isEnabled = mcpLocalServer.isServerEnabled(pluginId)
                val isActive = mcpLocalServer.getServerStatus(pluginId)?.active == true
                val tools = pluginToolsMap[pluginId] ?: emptyList()
                
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) 
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                        else 
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pluginInfo?.name ?: pluginId,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (isRemote) "Remote" else "Local",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (tools.isNotEmpty()) {
                                Text(
                                    text = "${"$"}{tools.size} tools",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        
                        IconButton(onClick = {
                            pluginInfo?.let { onPluginSelected(it) }
                        }) {
                            Icon(Icons.Default.Settings, contentDescription = "Configure")
                        }
                        
                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    mcpLocalServer.setServerEnabled(pluginId, checked)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseServersTab(
    servers: List<com.twent.data.api.GitHubIssue>,
    isLoading: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onServerClick: (com.twent.data.api.GitHubIssue) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Search MCP servers...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 200.dp)
            ) {
                items(servers) { server ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onServerClick(server) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = server.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = server.body?.take(100) ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseServerDetailDialog(
    issue: com.twent.data.api.GitHubIssue,
    viewModel: MCPMarketViewModel,
    context: android.content.Context,
    onDismiss: () -> Unit
) {
    var configDisplay by remember { mutableStateOf<MCPMarketViewModel.McpConfigDisplay?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    
    LaunchedEffect(issue.number) {
        configDisplay = viewModel.getMcpConfigForDisplay(issue)
        isLoading = false
    }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(issue.title) },
        text = {
            Column {
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (configDisplay != null) {
                    Text("mcp.json Config:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = configDisplay!!.configJson,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        )
                    }
                    if (configDisplay!!.authFields.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Required auth:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        configDisplay!!.authFields.forEach { field ->
                            Text("• ${"$"}{field.name}: ${"$"}{field.description}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("Could not generate config")
                }
            }
        },
        confirmButton = {
            if (configDisplay != null) {
                Button(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("mcp.json", configDisplay!!.configJson)
                    clipboard.setPrimaryClip(clip)
                    android.widget.Toast.makeText(context, "Copied!", android.widget.Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Copy")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

