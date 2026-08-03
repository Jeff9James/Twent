package com.twent.features.settings

import android.content.Context
import com.twent.data.model.ModelConfigData
import com.twent.data.preferences.ModelConfigManager

/**
 * Agent-side access to the user's LLM configuration. The model, provider,
 * endpoint and API key all come from Twent's "Models & Parameters
 * Configuration" page (default config) — the agent never keeps its own key.
 */
class AgentSettings(private val context: Context) {

    private val manager = ModelConfigManager(context.applicationContext)

    suspend fun loadConfig(): ModelConfigData? {
        manager.initializeIfNeeded()
        return manager.getModelConfig(ModelConfigManager.DEFAULT_CONFIG_ID)
    }

    /** True when the user has configured a usable model + API key. */
    suspend fun isConfigured(): Boolean =
        loadConfig()?.let { it.apiKey.isNotBlank() } == true
}
