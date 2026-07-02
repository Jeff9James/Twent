package com.twent.api.chat.llmprovider

import com.twent.util.AppLogger
import com.twent.data.model.ApiKeyAvailabilityStatus
import com.twent.data.preferences.ModelConfigManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 */
interface ApiKeyProvider {
    suspend fun getApiKey(): String
}

/**
 */
class SingleApiKeyProvider(private val apiKey: String) : ApiKeyProvider {
    override suspend fun getApiKey(): String {
        AppLogger.d("ApiKeyProvider", "Using single API key: ${apiKey.take(4)}...${apiKey.takeLast(4)}")
        return apiKey
    }
}

/**
 * @param configId configurationID
 */
class MultiApiKeyProvider(
    private val configId: String,
    private val modelConfigManager: ModelConfigManager
) : ApiKeyProvider {
    private val mutex = Mutex()

    override suspend fun getApiKey(): String {
        return mutex.withLock {
            val config = modelConfigManager.getModelConfig(configId)
                ?: throw IllegalStateException("Config with ID $configId not found")
            
            val enabledKeys = config.apiKeyPool.filter { it.isEnabled }
            AppLogger.d("ApiKeyProvider", "Config ${config.name}: Found ${enabledKeys.size} enabled keys out of ${config.apiKeyPool.size} total keys")

            val hasAnyAvailabilityMark = enabledKeys.any { it.availabilityStatus != ApiKeyAvailabilityStatus.UNTESTED }
            val candidateKeys =
                if (hasAnyAvailabilityMark) {
                    enabledKeys.filter { it.availabilityStatus == ApiKeyAvailabilityStatus.AVAILABLE }
                } else {
                    enabledKeys
                }
            
            if (candidateKeys.isEmpty()) {
                if (hasAnyAvailabilityMark) {
                    AppLogger.e(
                        "ApiKeyProvider",
                        "Config ${config.name}: No AVAILABLE keys found in pool. Please test keys or clear availability marks."
                    )
                    throw IllegalStateException(
                        "No AVAILABLE API keys in pool for ${config.name}. Please test keys or clear availability marks."
                    )
                }
                if (config.apiKey.isNotBlank()) {
                    AppLogger.d("ApiKeyProvider", "Config ${config.name}: No enabled keys in pool, falling back to single API key: sk-...${config.apiKey.takeLast(4)}")
                    return@withLock config.apiKey
                }
                AppLogger.e("ApiKeyProvider", "Config ${config.name}: API key pool is empty or all keys are disabled, and no fallback API key is available")
                throw IllegalStateException("API key pool for ${config.name} is empty or all keys are disabled, and no fallback API key is available.")
            }

            val startIndex = config.currentKeyIndex % candidateKeys.size
            val selectedKey = candidateKeys[startIndex]
            
            AppLogger.d("ApiKeyProvider", "Config ${config.name}: Using key ${startIndex + 1}/${candidateKeys.size} - '${selectedKey.name}' (sk-...${selectedKey.key.takeLast(4)})")

            val nextIndex = (startIndex + 1) % candidateKeys.size
            modelConfigManager.updateConfigKeyIndex(configId, nextIndex)

            selectedKey.key
        }
    }
}