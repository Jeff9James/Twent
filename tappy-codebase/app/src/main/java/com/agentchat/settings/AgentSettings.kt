package com.agentchat.settings

import com.agentchat.BuildConfig
import com.agentchat.agent.llm.ZenClient

/**
 * API key and model configuration, compiled into the app from the repo-root
 * .env at build time (see app/build.gradle.kts). There is no key-entry UI —
 * a build fails when the OpenCode Zen key is missing. Voice (STT/TTS) runs
 * fully on-device and needs no keys.
 */
class AgentSettings {

    /** OpenCode Zen API key powering the agent and the voice guide. */
    val apiKey: String? = BuildConfig.OPENCODE_ZEN_API_KEY.takeIf { it.isNotBlank() }

    val model: String = ZenClient.DEFAULT_MODEL

    val hasApiKey: Boolean get() = apiKey != null
}
