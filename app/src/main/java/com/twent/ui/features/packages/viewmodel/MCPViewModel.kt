package com.twent.ui.features.packages.screens.mcp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.twent.data.mcp.InstallProgress
import com.twent.data.mcp.InstallResult
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.MCPLocalServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.net.Uri
import android.content.Context
import com.twent.R

class MCPViewModel(
    private val repository: MCPRepository,
    private val context: Context
) : ViewModel() {

    private val _installProgress = MutableStateFlow<InstallProgress?>(null)
    val installProgress: StateFlow<InstallProgress?> = _installProgress.asStateFlow()

    // installresult
    private val _installResult = MutableStateFlow<InstallResult?>(null)
    val installResult: StateFlow<InstallResult?> = _installResult.asStateFlow()

    private val _currentServer = MutableStateFlow<MCPLocalServer.PluginMetadata?>(null)
    val currentServer: StateFlow<MCPLocalServer.PluginMetadata?> = _currentServer.asStateFlow()

    // plugininstalledpathcache
    private val installedPathsCache = mutableMapOf<String, String?>()
    
    private var selectedZipUri: Uri? = null

    init {
        // synchronousinstalledstate
        viewModelScope.launch { repository.syncInstalledStatus() }
    }

    fun installServer(server: MCPLocalServer.PluginMetadata) {
        viewModelScope.launch {
            _currentServer.value = server
            _installProgress.value = InstallProgress.Preparing
            _installResult.value = null

            val result =
                    repository.installMCPServer(server.id) { progress ->
                        _installProgress.value = progress
                    }

            _installResult.value = result

            installedPathsCache.remove(server.id)
        }
    }
    
    fun installServerWithObject(server: MCPLocalServer.PluginMetadata) {
        viewModelScope.launch {
            _currentServer.value = server
            _installProgress.value = InstallProgress.Preparing
            _installResult.value = null

            val result =
                    repository.installMCPServerWithObject(server) { progress ->
                        _installProgress.value = progress
                    }

            _installResult.value = result

            installedPathsCache.remove(server.id)
        }
    }
    
    fun installServerFromZip(server: MCPLocalServer.PluginMetadata, zipFilePath: String) {
        viewModelScope.launch {
            _currentServer.value = server
            _installProgress.value = InstallProgress.Preparing
            _installResult.value = null
            
            if (selectedZipUri == null) {
                _installResult.value = InstallResult.Error(context.getString(R.string.mcp_error_no_zip_selected))
                _installProgress.value = InstallProgress.Finished
                return@launch
            }

            val result = repository.installMCPServerFromZip(
                server.id,
                selectedZipUri!!,
                server.name,
                server.description,
                server.author
            ) { progress ->
                _installProgress.value = progress
            }

            _installResult.value = result
            
            selectedZipUri = null
            
            installedPathsCache.remove(server.id)
        }
    }
    
    fun setSelectedZipUri(uri: Uri) {
        selectedZipUri = uri
    }

    fun uninstallServer(server: MCPLocalServer.PluginMetadata) {
        viewModelScope.launch {
            _currentServer.value = server
            _installProgress.value = InstallProgress.Preparing
            _installResult.value = null

            val success = if (server.type == "remote") {
                repository.removeRemoteServer(server.id)
            } else {
                repository.uninstallMCPServer(server.id)
            }

            _installResult.value =
                    if (success) {
                        InstallResult.Success("")
                    } else {
                        InstallResult.Error(context.getString(R.string.mcp_uninstall_failed))
                    }

            _installProgress.value = InstallProgress.Finished

            installedPathsCache.remove(server.id)
        }
    }

    /** Adds a remote server to the repository */
    fun addRemoteServer(server: MCPLocalServer.PluginMetadata) {
        viewModelScope.launch {
            repository.addRemoteServer(server)
        }
    }

    /** Updates a remote server's metadata */
    fun updateRemoteServer(server: MCPLocalServer.PluginMetadata) {
        viewModelScope.launch {
            repository.updateRemoteServer(server)
        }
    }

    fun resetInstallState() {
        _installProgress.value = null
        _installResult.value = null
        _currentServer.value = null
    }

    fun getInstalledPath(serverId: String): String? {
        if (installedPathsCache.containsKey(serverId)) {
            return installedPathsCache[serverId]
        }

        val path = repository.getInstalledPluginPath(serverId)
        installedPathsCache[serverId] = path
        return path
    }

    fun getLocalPluginDetails(serverId: String): MCPLocalServer.PluginMetadata? {
        if (!repository.isPluginInstalled(serverId)) {
            return null
        }

        return repository.mcpServers.value.find { it.id == serverId }
    }

    /** refreshlocalpluginlist */
    fun refreshLocalPlugins() {
        viewModelScope.launch {
            repository.syncInstalledStatus()
            installedPathsCache.clear()
        }
    }

    /** refreshpluginlist */
    fun refreshPluginList() {
        viewModelScope.launch {
            repository.syncInstalledStatus()
        }
    }

    /** checkpluginyesnoinstalled */
    fun isPluginInstalled(serverId: String): Boolean {
        return repository.isPluginInstalled(serverId)
    }

    fun syncInstalledStatus() {
        viewModelScope.launch { repository.syncInstalledStatus() }
    }

    /** ViewModel Factory */
    class Factory(
        private val repository: MCPRepository,
        private val context: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MCPViewModel::class.java)) {
                return MCPViewModel(repository, context) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
