package com.twent.api.chat.enhance

import android.content.Context
import com.twent.util.AppLogger
import com.twent.api.chat.llmprovider.AIService
import com.twent.api.chat.llmprovider.AIServiceFactory
import com.twent.data.model.FunctionType
import com.twent.data.model.ModelConfigData
import com.twent.data.model.getModelByIndex
import com.twent.data.model.getValidModelIndex
import com.twent.data.preferences.FunctionalConfigManager
import com.twent.data.preferences.ModelConfigManager
import com.twent.data.preferences.ApiPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MultiServiceManager(private val context: Context) {
    companion object {
        private const val TAG = "MultiServiceManager"

        // ─── Power Toggle: /fast ────────────────────────────────────────────────
        // When fastMode is true, getServiceForFunction returns a service configured
        // with the fast/cheap model instead of the primary one.
        // fastModelOverride takes precedence: if set, use that exact "provider:model".
        // ───────────────────────────────────────────────────────────────────────

        @Volatile
        private var fastMode: Boolean = false

        @Volatile
        private var fastModelOverride: String? = null

        @JvmStatic
        fun setFastMode(enabled: Boolean, modelOverride: String? = null) {
            fastMode = enabled
            fastModelOverride = modelOverride
            AppLogger.d(TAG, "FAST mode: $enabled, override: $modelOverride")
        }
    }

    // Configuration managers
    private val functionalConfigManager = FunctionalConfigManager(context)
    private val modelConfigManager = ModelConfigManager(context)

    // serviceinstancecache
    private val serviceInstances = mutableMapOf<FunctionType, AIService>()
    private val serviceMutex = Mutex()
    // Fast-mode service cache — separate from primary cache so toggling /fast
    // doesn't evict the user's primary service instance
    private val fastServiceInstances = mutableMapOf<FunctionType, AIService>()

    private val initMutex = Mutex()
    @Volatile private var isInitialized = false

    private var defaultService: AIService? = null

    suspend fun initialize() {
        ensureInitialized()
    }

    private suspend fun ensureInitialized() {
        if (isInitialized) return
        initMutex.withLock {
            if (isInitialized) return
            functionalConfigManager.initializeIfNeeded()
            isInitialized = true
        }
    }

    suspend fun getServiceForFunction(functionType: FunctionType): AIService {
        ensureInitialized()

        // ─── /fast toggle: return from fast cache if active ─────────────────────
        if (fastMode) {
            return serviceMutex.withLock {
                // Return cached fast service if exists
                fastServiceInstances[functionType]?.let {
                    AppLogger.d(TAG, "Returning cached fast service for $functionType")
                    return@withLock it
                }
                // Create a new fast service
                val configMapping = functionalConfigManager.getConfigMappingForFunction(functionType)
                val config = modelConfigManager.getModelConfigFlow(configMapping.configId).first()

                val service = if (fastModelOverride != null) {
                    // Use exact model from override (format: "provider:model")
                    val (provider, model) = fastModelOverride!!.split(":", limit = 2)
                    createFastServiceFromConfig(config, configMapping.modelIndex, provider, model)
                } else {
                    // Auto-select second model as the fast option
                    createFastServiceFromConfig(config, configMapping.modelIndex, null, null)
                }

                fastServiceInstances[functionType] = service
                AppLogger.d(TAG, "Created fast service for $functionType")
                service
            }
        }
        // ─────────────────────────────────────────────────────────────────────────

        return serviceMutex.withLock {
            serviceInstances[functionType]?.let {
                return@withLock it
            }

            val configMapping = functionalConfigManager.getConfigMappingForFunction(functionType)
            val config = modelConfigManager.getModelConfigFlow(configMapping.configId).first()

            val service = createServiceFromConfig(config, configMapping.modelIndex)
            serviceInstances[functionType] = service

            if (functionType == FunctionType.CHAT) {
                defaultService = service
            }

            AppLogger.d(TAG, "alreadyforfeature${functionType}createserviceinstance，usingconfiguration${config.name}，model${configMapping.modelIndex}")
            service
        }
    }

    suspend fun getDefaultService(): AIService {
        ensureInitialized()
        return serviceMutex.withLock {
            defaultService ?: getServiceForFunction(FunctionType.CHAT).also { defaultService = it }
        }
    }

    suspend fun cancelAllStreaming() {
        serviceMutex.withLock {
            val services = mutableSetOf<AIService>()
            services.addAll(serviceInstances.values)
            services.addAll(fastServiceInstances.values)
            defaultService?.let { services.add(it) }

            services.forEach { service ->
                try {
                    service.cancelStreaming()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "cancelservicestreamwhenoutwrong", e)
                }
            }
        }
    }

    suspend fun resetAllTokenCounters() {
        serviceMutex.withLock {
            val services = mutableSetOf<AIService>()
            services.addAll(serviceInstances.values)
            defaultService?.let { services.add(it) }

            services.forEach { service ->
                try {
                    service.resetTokenCounts()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "servicetokenwhenoutwrong", e)
                }
            }
        }
    }

    suspend fun resetTokenCountersForFunction(functionType: FunctionType) {
        val service = getServiceForFunction(functionType)
        try {
            service.resetTokenCounts()
        } catch (e: Exception) {
            AppLogger.e(TAG, "feature${functionType}tokenwhenoutwrong", e)
        }
    }

    suspend fun refreshServiceForFunction(functionType: FunctionType) {
        ensureInitialized()
        serviceMutex.withLock {
            serviceInstances[functionType]?.let { oldService ->
                try {
                    oldService.cancelStreaming()
                    oldService.release()
                    AppLogger.d(TAG, "alreadyreleasefeature${functionType}service")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "releaseservicewhenoutwrong", e)
                }
            }

            serviceInstances.remove(functionType)

            if (functionType == FunctionType.CHAT) {
                defaultService = null
            }

            AppLogger.d(TAG, "alreadyfeature${functionType}serviceinstancecache")
        }
    }

    suspend fun refreshAllServices() {
        ensureInitialized()
        serviceMutex.withLock {
            serviceInstances.values.forEach { service ->
                try {
                    service.cancelStreaming()
                    service.release()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "releaseservicewhenoutwrong", e)
                }
            }

            serviceInstances.clear()
            fastServiceInstances.clear()
            defaultService = null
            AppLogger.d(TAG, "alreadyclearserviceinstancecacherelease")
        }
    }

    /**
     * Creates a service with the fast/second model instead of the primary.
     * Used when /fast is active.
     * @param forcedProvider if non-null, use this provider
     * @param forcedModel    if non-null, use this model name
     */
    private suspend fun createFastServiceFromConfig(
        config: ModelConfigData,
        modelIndex: Int,
        forcedProvider: String?,
        forcedModel: String?
    ): AIService {
        val apiPreferences = ApiPreferences.getInstance(context)
        val customHeadersJson = apiPreferences.getCustomHeaders()

        val modelName = if (forcedModel != null && forcedProvider != null) {
            "$forcedProvider:$forcedModel"
        } else {
            // Auto: pick second model in the list as the fast option
            val models = config.modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            models.getOrElse(1) { models.firstOrNull() ?: config.modelName }
        }

        val fastConfig = config.copy(modelName = modelName)
        AppLogger.d(TAG, "Creating FAST service with model: $modelName (was: ${config.modelName})")

        return AIServiceFactory.createService(
            config = fastConfig,
            customHeadersJson = customHeadersJson,
            modelConfigManager = modelConfigManager,
            context = context
        )
    }

    /** according toconfigurationcreateAIServiceinstance */
    private suspend fun createServiceFromConfig(config: ModelConfigData, modelIndex: Int): AIService {
        val apiPreferences = ApiPreferences.getInstance(context)
        val customHeadersJson = apiPreferences.getCustomHeaders()

        val actualIndex = getValidModelIndex(config.modelName, modelIndex)
        
        if (actualIndex != modelIndex && modelIndex != 0) {
            val modelList = config.modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            AppLogger.w(TAG, "model $modelIndex out(0-${modelList.size - 1})，autousingmodel")
        }
        
        val selectedModelName = getModelByIndex(config.modelName, actualIndex)
        
        val configWithSelectedModel = config.copy(modelName = selectedModelName)
        
        AppLogger.d(TAG, "createservice: originalmodel='${config.modelName}', mediummodel='$selectedModelName' (request=$modelIndex, actually=$actualIndex)")

        return AIServiceFactory.createService(
            config = configWithSelectedModel,
            customHeadersJson = customHeadersJson,
            modelConfigManager = modelConfigManager,
            context = context
        )
    }

    /**
     * @param functionType featuretype
     * @return modelparameterslist
     */
    suspend fun getModelParametersForFunction(
            functionType: FunctionType
    ): List<com.twent.data.model.ModelParameter<*>> {
        ensureInitialized()
        val configMapping = functionalConfigManager.getConfigMappingForFunction(functionType)
        return modelConfigManager.getModelParametersForConfig(configMapping.configId)
    }

    /**
     * @param functionType featuretype
     * @return modelconfigurationdata
     */
    suspend fun getModelConfigForFunction(functionType: FunctionType): ModelConfigData {
        ensureInitialized()
        val configMapping = functionalConfigManager.getConfigMappingForFunction(functionType)
        return modelConfigManager.getModelConfigFlow(configMapping.configId).first()
    }

    /**
     */
    suspend fun hasImageRecognitionConfigured(): Boolean {
        ensureInitialized()
        val configMapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.IMAGE_RECOGNITION)
        val config = modelConfigManager.getModelConfigFlow(configMapping.configId).first()
        
        return config.enableDirectImageProcessing
    }

    suspend fun hasAudioRecognitionConfigured(): Boolean {
        ensureInitialized()
        val configMapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.AUDIO_RECOGNITION)
        val config = modelConfigManager.getModelConfigFlow(configMapping.configId).first()
        return config.enableDirectAudioProcessing
    }

    suspend fun hasVideoRecognitionConfigured(): Boolean {
        ensureInitialized()
        val configMapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.VIDEO_RECOGNITION)
        val config = modelConfigManager.getModelConfigFlow(configMapping.configId).first()
        return config.enableDirectVideoProcessing
    }

}
