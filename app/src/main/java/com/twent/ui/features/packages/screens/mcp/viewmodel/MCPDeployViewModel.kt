package com.twent.ui.features.packages.screens.mcp.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.twent.R
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.plugins.MCPDeployer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * MCPdeployViewModel
 *
 */
class MCPDeployViewModel(private val context: Context, private val mcpRepository: MCPRepository) :
        ViewModel() {

    private val mcpDeployer = MCPDeployer(context)

    // deploystate
    private val _deploymentStatus =
            MutableStateFlow<MCPDeployer.DeploymentStatus>(MCPDeployer.DeploymentStatus.NotStarted)
    val deploymentStatus: StateFlow<MCPDeployer.DeploymentStatus> = _deploymentStatus.asStateFlow()

    private val _currentDeployingPlugin = MutableStateFlow<String?>(null)
    val currentDeployingPlugin: StateFlow<String?> = _currentDeployingPlugin.asStateFlow()

    // deployoutputmessage
    private val _outputMessages = MutableStateFlow<List<String>>(emptyList())
    val outputMessages: StateFlow<List<String>> = _outputMessages.asStateFlow()

    private val _generatedCommands = MutableStateFlow<List<String>>(emptyList())
    val generatedCommands: StateFlow<List<String>> = _generatedCommands.asStateFlow()

    // environmentvariables
    private val _environmentVariables = MutableStateFlow<Map<String, String>>(emptyMap())
    val environmentVariables: StateFlow<Map<String, String>> = _environmentVariables.asStateFlow()

    /**
     *
     * @param pluginId pluginID
     * @return yesnosuccessgetcommand
     */
    fun getDeployCommands(pluginId: String): Boolean {
        // getpluginpath
        val pluginPath = mcpRepository.getInstalledPluginPath(pluginId)
        if (pluginPath == null) {
            _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_cannot_get_path, pluginId))
            return false
        }

        if (pluginPath.startsWith("virtual://")) {
            _generatedCommands.value = emptyList()
            return true
        }

        viewModelScope.launch {
            try {
                val deployCommands = mcpDeployer.getDeployCommands(pluginId, pluginPath)

                if (deployCommands.isEmpty()) {
                    _deploymentStatus.value =
                            MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_cannot_determine))
                } else {
                    _generatedCommands.value = deployCommands
                }
            } catch (e: Exception) {
                _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_analysis_failed, e.message ?: ""))
            }
        }

        return true
    }

    /**
     * settingsenvironmentvariables
     *
     * @param envVars environmentvariableskeyvaluepair
     */
    fun setEnvironmentVariables(envVars: Map<String, String>) {
        _environmentVariables.value = envVars
    }

    /**
     *
     * @param value variablesvalue
     */
    fun addEnvironmentVariable(key: String, value: String) {
        val currentVars = _environmentVariables.value.toMutableMap()
        currentVars[key] = value
        _environmentVariables.value = currentVars
    }

    /**
     *
     */
    fun removeEnvironmentVariable(key: String) {
        val currentVars = _environmentVariables.value.toMutableMap()
        currentVars.remove(key)
        _environmentVariables.value = currentVars
    }

    fun clearEnvironmentVariables() {
        _environmentVariables.value = emptyMap()
    }

    /**
     *
     */
    fun deployPlugin(pluginId: String) {
        viewModelScope.launch {
            val pluginPath = mcpRepository.getInstalledPluginPath(pluginId)
            if (pluginPath == null) {
                _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_cannot_get_path, pluginId))
                return@launch
            }

            if (pluginPath.startsWith("virtual://")) {
                deployPluginWithCommands(pluginId, emptyList())
                return@launch
            }

            if (_generatedCommands.value.isEmpty()) {
                val deployCommands = try {
                    mcpDeployer.getDeployCommands(pluginId, pluginPath)
                } catch (e: Exception) {
                    _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_analysis_failed, e.message ?: ""))
                    return@launch
                }

                if (deployCommands.isEmpty()) {
                    _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_cannot_determine))
                    return@launch
                }

                _generatedCommands.value = deployCommands
            }

            deployPluginWithCommands(pluginId, _generatedCommands.value)
        }
    }

    /**
     * usingcustomcommanddeployplugin
     *
     * @param customCommands customcommandlist
     */
    fun deployPluginWithCommands(pluginId: String, customCommands: List<String>) {
        // getpluginpath
        val pluginPath = mcpRepository.getInstalledPluginPath(pluginId)
        if (pluginPath == null) {
            _deploymentStatus.value = MCPDeployer.DeploymentStatus.Error(context.getString(R.string.mcp_deploy_error_cannot_get_path, pluginId))
            return
        }

        _outputMessages.value = emptyList()

        _currentDeployingPlugin.value = pluginId

        // startdeploy
        viewModelScope.launch {
            // updatestate
            _deploymentStatus.value = MCPDeployer.DeploymentStatus.InProgress(context.getString(R.string.mcp_deploy_status_preparing))

            mcpDeployer.deployPluginWithCommands(
                    pluginId = pluginId,
                    pluginPath = pluginPath,
                    customCommands = customCommands,
                    environmentVariables = _environmentVariables.value,
                    statusCallback = { status ->
                        _deploymentStatus.value = status

                        if (status is MCPDeployer.DeploymentStatus.InProgress) {
                            if (status.message.startsWith(context.getString(R.string.mcp_deploy_output_prefix))) {
                                val newMessage = status.message.removePrefix(context.getString(R.string.mcp_deploy_output_prefix)).trim()
                                if (newMessage.isNotEmpty()) {
                                    _outputMessages.value = _outputMessages.value + newMessage
                                }
                            }
                        }
                    }
            )
        }
    }

    fun resetDeploymentState() {
        _deploymentStatus.value = MCPDeployer.DeploymentStatus.NotStarted
        _currentDeployingPlugin.value = null
        _outputMessages.value = emptyList()
        _generatedCommands.value = emptyList()
    }

    /** factoryclass */
    class Factory(private val context: Context, private val mcpRepository: MCPRepository) :
            ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MCPDeployViewModel::class.java)) {
                return MCPDeployViewModel(context, mcpRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
