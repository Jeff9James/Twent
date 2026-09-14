package com.twent.features.settings

import android.content.Context
import com.twent.data.model.ApiProviderType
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

    /**
     * True when the user has configured a usable model.
     *
     * Keyless providers (OpenCode Zen/Go free tier, or an OpenAI-generic
     * endpoint pointed at a keyless relay) intentionally have a BLANK key —
     * the wire layer omits Authorization entirely for them (OpenAIProvider,
     * commit "add keyless provider support"). Requiring a non-blank key here
     * broke every voice-session entry point for keyless configs: the long-press
     * AssistActivity start() returned false → openApp() (the app "hijacking"
     * the long-press), and delegated overlay runs failed with
     * "the voice session could not start".
     */
    suspend fun isConfigured(): Boolean =
        loadConfig()?.let { config ->
            config.apiKey.isNotBlank() || isKeylessProvider(config)
        } == true

    /** Blank-key configs that are deliberately keyless, mirroring the wire layer. */
    private fun isKeylessProvider(config: ModelConfigData): Boolean =
        config.apiProviderType == ApiProviderType.OPENCODE_ZEN ||
            config.apiProviderType == ApiProviderType.OPENCODE_GO ||
            ((config.apiProviderType == ApiProviderType.OPENAI_GENERIC ||
                config.apiProviderType == ApiProviderType.OPENAI_RESPONSES) &&
                config.apiEndpoint.contains("opencode.ai", ignoreCase = true))
}
