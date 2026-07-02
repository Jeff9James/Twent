package com.twent.services.core

import android.content.Context
import com.twent.util.AppLogger
import com.twent.api.chat.EnhancedAIService
import com.twent.data.model.ApiProviderType
import com.twent.data.model.FunctionType
import com.twent.data.model.ModelConfigData
import com.twent.data.model.ModelConfigDefaults
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.FunctionalConfigManager
import com.twent.data.preferences.ModelConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ApiConfigDelegate(
        private val context: Context,
        private val coroutineScope: CoroutineScope,
        private val onConfigChanged: (EnhancedAIService) -> Unit
) {
    companion object {
        private const val TAG = "ApiConfigDelegate"
    }

    // Preferences
    private val apiPreferences = ApiPreferences.getInstance(context)
    private val modelConfigManager = ModelConfigManager(context)
    private val functionalConfigManager = FunctionalConfigManager(context)

    // State flows
    private val _isConfigured = MutableStateFlow(true) // defaultalreadyconfiguration
    val isConfigured: StateFlow<Boolean> = _isConfigured.asStateFlow()

    private val _enableAiPlanning = MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_AI_PLANNING)
    val enableAiPlanning: StateFlow<Boolean> = _enableAiPlanning.asStateFlow()

    private val _keepScreenOn = MutableStateFlow(ApiPreferences.DEFAULT_KEEP_SCREEN_ON)
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    private val _enableThinkingMode = MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_THINKING_MODE)
    val enableThinkingMode: StateFlow<Boolean> = _enableThinkingMode.asStateFlow()

    private val _enableThinkingGuidance =
            MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_THINKING_GUIDANCE)
    val enableThinkingGuidance: StateFlow<Boolean> = _enableThinkingGuidance.asStateFlow()

    private val _thinkingQualityLevel =
            MutableStateFlow(ApiPreferences.DEFAULT_THINKING_QUALITY_LEVEL)
    val thinkingQualityLevel: StateFlow<Int> = _thinkingQualityLevel.asStateFlow()

    private val _enableMemoryQuery =
            MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_MEMORY_QUERY)
    val enableMemoryQuery: StateFlow<Boolean> = _enableMemoryQuery.asStateFlow()

    private val _enableAutoRead =
            MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_AUTO_READ)
    val enableAutoRead: StateFlow<Boolean> = _enableAutoRead.asStateFlow()

    private val _contextLength = MutableStateFlow(ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH)
    val baseContextLength: StateFlow<Float> = _contextLength.asStateFlow()
    private val _maxContextLength =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_MAX_CONTEXT_LENGTH)
    val maxContextLengthSetting: StateFlow<Float> = _maxContextLength.asStateFlow()
    private val _enableMaxContextMode =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_MAX_CONTEXT_MODE)
    val enableMaxContextMode: StateFlow<Boolean> = _enableMaxContextMode.asStateFlow()

    val contextLength: StateFlow<Float> = combine(
        _enableMaxContextMode,
        _contextLength,
        _maxContextLength
    ) { isMaxMode, normalLength, maxLength ->
        if (isMaxMode) maxLength else normalLength
    }.stateIn(
            coroutineScope,
            kotlinx.coroutines.flow.SharingStarted.Eagerly,
            ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH
    )

    private val _summaryTokenThreshold =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_SUMMARY_TOKEN_THRESHOLD)
    val summaryTokenThreshold: StateFlow<Float> = _summaryTokenThreshold.asStateFlow()

    private val _enableSummary = MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY)
    val enableSummary: StateFlow<Boolean> = _enableSummary.asStateFlow()

    private val _enableSummaryByMessageCount =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT)
    val enableSummaryByMessageCount: StateFlow<Boolean> = _enableSummaryByMessageCount.asStateFlow()

    private val _summaryMessageCountThreshold =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD)
    val summaryMessageCountThreshold: StateFlow<Int> = _summaryMessageCountThreshold.asStateFlow()

    private val _enableTools = MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_TOOLS)
    val enableTools: StateFlow<Boolean> = _enableTools.asStateFlow()

    private val _disableStreamOutput = MutableStateFlow(ApiPreferences.DEFAULT_DISABLE_STREAM_OUTPUT)
    val disableStreamOutput: StateFlow<Boolean> = _disableStreamOutput.asStateFlow()

    private val _apiKey = MutableStateFlow("")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _apiEndpoint = MutableStateFlow("")
    val apiEndpoint: StateFlow<String> = _apiEndpoint.asStateFlow()

    private val _modelName = MutableStateFlow("")
    val modelName: StateFlow<String> = _modelName.asStateFlow()

    private val _apiProviderType = MutableStateFlow(ApiProviderType.KILO_GATEWAY)
    val apiProviderType: StateFlow<ApiProviderType> = _apiProviderType.asStateFlow()

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _activeConfigId =
            MutableStateFlow(FunctionalConfigManager.DEFAULT_CONFIG_ID)
    val activeConfigId: StateFlow<String> = _activeConfigId.asStateFlow()

    init {
        coroutineScope.launch {
            try {
                modelConfigManager.initializeIfNeeded()
                functionalConfigManager.initializeIfNeeded()

                functionalConfigManager.functionConfigMappingFlow.collect { mapping ->
                    val chatConfigId =
                            mapping[FunctionType.CHAT] ?: FunctionalConfigManager.DEFAULT_CONFIG_ID
                    _activeConfigId.value = chatConfigId
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "initializefeatureconfigurationmapwhenoutwrong", e)
            }
        }

        coroutineScope.launch {
            try {
                modelConfigManager.initializeIfNeeded()

                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                _activeConfigId
                        .flatMapLatest { configId ->
                            modelConfigManager.getModelConfigFlow(configId)
                        }
                        .collect { config ->
                            updateStateFromConfig(config)
                            _isInitialized.value = true
                        }
            } catch (e: Exception) {
                AppLogger.e(TAG, "modelconfigurationwhenoutwrong", e)
                _isInitialized.value = true
            }
        }

        initializeSettingsCollection()

        coroutineScope.launch(Dispatchers.IO) {
            AppLogger.d(TAG, "startinbackthreadcreateEnhancedAIService")
            val enhancedAiService = EnhancedAIService.getInstance(context)
            AppLogger.d(TAG, "EnhancedAIServicecreatedone")
            withContext(Dispatchers.Main) {
                onConfigChanged(enhancedAiService)
            }
        }
    }

    private fun updateStateFromConfig(config: ModelConfigData) {
        _apiKey.value = config.apiKey
        _apiEndpoint.value = config.apiEndpoint
        _modelName.value = config.modelName
        _apiProviderType.value = config.apiProviderType
        _contextLength.value = config.contextLength
        _maxContextLength.value = config.maxContextLength
        _enableMaxContextMode.value = config.enableMaxContextMode
        _summaryTokenThreshold.value = config.summaryTokenThreshold
        _enableSummary.value = config.enableSummary
        _enableSummaryByMessageCount.value = config.enableSummaryByMessageCount
        _summaryMessageCountThreshold.value = config.summaryMessageCountThreshold
    }

    private fun initializeSettingsCollection() {
        // Collect AI planning setting
        coroutineScope.launch {
            apiPreferences.enableAiPlanningFlow.collect { enableAiPlanningValue ->
                _enableAiPlanning.value = enableAiPlanningValue
            }
        }

        // Collect thinking mode setting
        coroutineScope.launch {
            apiPreferences.enableThinkingModeFlow.collect { enabled ->
                _enableThinkingMode.value = enabled
            }
        }

        // Collect thinking guidance setting
        coroutineScope.launch {
            apiPreferences.enableThinkingGuidanceFlow.collect { enabled ->
                _enableThinkingGuidance.value = enabled
            }
        }

        coroutineScope.launch {
            apiPreferences.thinkingQualityLevelFlow.collect { level ->
                _thinkingQualityLevel.value = level
            }
        }

        // Collect memory attachment setting
        coroutineScope.launch {
            apiPreferences.enableMemoryQueryFlow.collect { enabled ->
                _enableMemoryQuery.value = enabled
            }
        }

        // Collect auto read setting
        coroutineScope.launch {
            apiPreferences.enableAutoReadFlow.collect { enabled ->
                _enableAutoRead.value = enabled
            }
        }

        // Collect keep screen on setting
        coroutineScope.launch {
            apiPreferences.keepScreenOnFlow.collect { enabled ->
                _keepScreenOn.value = enabled
            }
        }

        // Collect enable tools setting
        coroutineScope.launch {
            apiPreferences.enableToolsFlow.collect { enabled ->
                _enableTools.value = enabled
            }
        }

        // Collect disable stream output setting
        coroutineScope.launch {
            apiPreferences.disableStreamOutputFlow.collect { disabled ->
                _disableStreamOutput.value = disabled
            }
        }
    }

    /**
     * usingdefaultconfigurationcontinue
     */
    fun useDefaultConfig(): Boolean {
        coroutineScope.launch(Dispatchers.IO) {
            AppLogger.d(TAG, "usingdefaultconfigurationinitializeservice")
            val enhancedAiService = EnhancedAIService.getInstance(context)
            withContext(Dispatchers.Main) {
                onConfigChanged(enhancedAiService)
            }
        }
        return true
    }

    /** updateAPIkey */
    fun updateApiKey(key: String) {
        _apiKey.value = key
    }

    /** updateAPIendpoint */
    fun updateApiEndpoint(endpoint: String) {
        _apiEndpoint.value = endpoint
    }

    /** updatemodelname */
    fun updateModelName(modelName: String) {
        _modelName.value = modelName
    }

    fun updateApiProviderType(providerType: ApiProviderType) {
        _apiProviderType.value = providerType
    }

    /** saveAPIsettings */
    fun saveApiSettings() {
        coroutineScope.launch {
            try {
                val configId = _activeConfigId.value

                modelConfigManager.updateModelConfig(
                        configId,
                        _apiKey.value,
                        _apiEndpoint.value,
                        _modelName.value,
                        _apiProviderType.value
                )

                AppLogger.d(TAG, "APIconfigurationalreadysavetoModelConfigManager")

                val enhancedAiService = withContext(Dispatchers.IO) {
                    EnhancedAIService.getInstance(context)
                }

                onConfigChanged(enhancedAiService)

                // updatealreadyconfigurationstate
                _isConfigured.value = true
            } catch (e: Exception) {
                AppLogger.e(TAG, "saveAPIkeyfailed: ${e.message}", e)
            }
        }
    }

    fun toggleAiPlanning() {
        coroutineScope.launch {
            val newValue = !_enableAiPlanning.value
            apiPreferences.saveEnableAiPlanning(newValue)
            _enableAiPlanning.value = newValue
        }
    }

    fun toggleThinkingMode() {
        coroutineScope.launch {
            val newValue = !_enableThinkingMode.value
            apiPreferences.updateThinkingSettings(
                enableThinkingMode = newValue,
                enableThinkingGuidance = if (newValue) false else null
            )
        }
    }

    fun toggleThinkingGuidance() {
        coroutineScope.launch {
            val newValue = !_enableThinkingGuidance.value
            apiPreferences.updateThinkingSettings(
                enableThinkingGuidance = newValue,
                enableThinkingMode = if (newValue) false else null
            )
        }
    }

    fun updateThinkingQualityLevel(level: Int) {
        coroutineScope.launch {
            apiPreferences.saveThinkingQualityLevel(level)
            _thinkingQualityLevel.value = level
        }
    }

    fun toggleMemoryQuery() {
        coroutineScope.launch {
            val newValue = !_enableMemoryQuery.value
            apiPreferences.saveEnableMemoryQuery(newValue)
            _enableMemoryQuery.value = newValue
        }
    }

    fun toggleAutoRead() {
        coroutineScope.launch {
            val newValue = !_enableAutoRead.value
            apiPreferences.saveEnableAutoRead(newValue)
            _enableAutoRead.value = newValue
        }
    }

    fun toggleDisableStreamOutput() {
        coroutineScope.launch {
            val newValue = !_disableStreamOutput.value
            apiPreferences.saveDisableStreamOutput(newValue)
            _disableStreamOutput.value = newValue
        }
    }

    fun updateContextLength(length: Float) {
        coroutineScope.launch {
            _contextLength.value = length
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateContextSettings(
                    configId = configId,
                    contextLength = length,
                    maxContextLength = current.maxContextLength,
                    enableMaxContextMode = current.enableMaxContextMode
            )
        }
    }
    fun updateSummaryTokenThreshold(threshold: Float) {
        coroutineScope.launch {
            _summaryTokenThreshold.value = threshold
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateSummarySettings(
                    configId = configId,
                    enableSummary = current.enableSummary,
                    summaryTokenThreshold = threshold,
                    enableSummaryByMessageCount = current.enableSummaryByMessageCount,
                    summaryMessageCountThreshold = current.summaryMessageCountThreshold
            )
        }
    }

    fun updateMaxContextLength(length: Float) {
        coroutineScope.launch {
            _maxContextLength.value = length
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateContextSettings(
                    configId = configId,
                    contextLength = current.contextLength,
                    maxContextLength = length,
                    enableMaxContextMode = current.enableMaxContextMode
            )
        }
    }

    fun toggleEnableMaxContextMode() {
        coroutineScope.launch {
            val newValue = !_enableMaxContextMode.value
            _enableMaxContextMode.value = newValue
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateContextSettings(
                    configId = configId,
                    contextLength = current.contextLength,
                    maxContextLength = current.maxContextLength,
                    enableMaxContextMode = newValue
            )
        }
    }
    fun toggleEnableSummary() {
        coroutineScope.launch {
            val newValue = !_enableSummary.value
            _enableSummary.value = newValue
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateSummarySettings(
                    configId = configId,
                    enableSummary = newValue,
                    summaryTokenThreshold = current.summaryTokenThreshold,
                    enableSummaryByMessageCount = current.enableSummaryByMessageCount,
                    summaryMessageCountThreshold = current.summaryMessageCountThreshold
            )
        }
    }

    fun toggleEnableSummaryByMessageCount() {
        coroutineScope.launch {
            val newValue = !_enableSummaryByMessageCount.value
            _enableSummaryByMessageCount.value = newValue
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateSummarySettings(
                    configId = configId,
                    enableSummary = current.enableSummary,
                    summaryTokenThreshold = current.summaryTokenThreshold,
                    enableSummaryByMessageCount = newValue,
                    summaryMessageCountThreshold = current.summaryMessageCountThreshold
            )
        }
    }

    fun updateSummaryMessageCountThreshold(threshold: Int) {
        coroutineScope.launch {
            _summaryMessageCountThreshold.value = threshold
            val configId = _activeConfigId.value
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            modelConfigManager.updateSummarySettings(
                    configId = configId,
                    enableSummary = current.enableSummary,
                    summaryTokenThreshold = current.summaryTokenThreshold,
                    enableSummaryByMessageCount = current.enableSummaryByMessageCount,
                    summaryMessageCountThreshold = threshold
            )
        }
    }

    fun toggleTools() {
        coroutineScope.launch {
            val newValue = !_enableTools.value
            apiPreferences.saveEnableTools(newValue)
            _enableTools.value = newValue
        }
    }
}
