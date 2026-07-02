package com.twent.ui.features.token.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.R
import com.twent.ui.features.token.model.TabConfig
import com.twent.ui.features.token.model.UrlConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.urlConfigDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "url_config")

class UrlConfigManager(private val context: Context) {
    companion object {
        private val URL_CONFIG_KEY = stringPreferencesKey("url_config")
        
        // presetconfiguration
        val PRESET_CONFIGS = listOf(
            UrlConfig(
                name = "Claude",
                signInUrl = "https://claude.ai/login",
                tabs = listOf(
                    TabConfig("Chat", "https://claude.ai/chats"),
                    TabConfig("Projects", "https://claude.ai/projects"),
                    TabConfig("Artifacts", "https://claude.ai/artifacts"),
                    TabConfig("Settings", "https://claude.ai/settings")
                )
            ),
            UrlConfig(
                name = "ChatGPT",
                signInUrl = "https://chat.openai.com/auth/login",
                tabs = listOf(
                    TabConfig("Chat", "https://chat.openai.com/"),
                    TabConfig("GPTs", "https://chat.openai.com/gpts"),
                    TabConfig("Settings", "https://chat.openai.com/settings"),
                    TabConfig("Account", "https://platform.openai.com/account")
                )
            ),
            UrlConfig(
                name = "Gemini",
                signInUrl = "https://gemini.google.com/",
                tabs = listOf(
                    TabConfig("Chat", "https://gemini.google.com/app"),
                    TabConfig("History", "https://gemini.google.com/history"),
                    TabConfig("Settings", "https://gemini.google.com/settings"),
                    TabConfig("Help", "https://support.google.com/gemini")
                )
            ),
            UrlConfig(
                name = "Poe",
                signInUrl = "https://poe.com/login",
                tabs = listOf(
                    TabConfig("Chat", "https://poe.com/"),
                    TabConfig("Explore", "https://poe.com/explore"),
                    TabConfig("Create", "https://poe.com/create"),
                    TabConfig("Settings", "https://poe.com/settings")
                )
            )
        )
    }

    private val json = Json { ignoreUnknownKeys = true }

    val urlConfigFlow: Flow<UrlConfig> = context.urlConfigDataStore.data.map { preferences ->
        val configJson = preferences[URL_CONFIG_KEY]
        if (configJson != null) {
            try {
                json.decodeFromString<UrlConfig>(configJson)
            } catch (e: Exception) {
                UrlConfig().localizePresetTabNames(context)
            }
        } else {
            UrlConfig().localizePresetTabNames(context)
        }
    }

    // saveURLconfiguration
    suspend fun saveUrlConfig(urlConfig: UrlConfig) {
        context.urlConfigDataStore.edit { preferences ->
            preferences[URL_CONFIG_KEY] = json.encodeToString(urlConfig)
        }
    }

    suspend fun resetToDefault() {
        saveUrlConfig(UrlConfig().localizePresetTabNames(context))
    }
}

private fun UrlConfig.localizePresetTabNames(context: Context): UrlConfig {
    if (tabs.isEmpty()) return this

    val mappedTabs = tabs.map { tab ->
        val localizedTitle = when (tab.title) {
            "Chat", "chat" -> context.getString(R.string.url_tab_chat)
            "Projects", "item" -> context.getString(R.string.url_tab_projects)
            "Artifacts", "item" -> context.getString(R.string.url_tab_artifacts)
            "Settings", "settings" -> context.getString(R.string.url_tab_settings)
            "Account", "account" -> context.getString(R.string.url_tab_account)
            "History", "history" -> context.getString(R.string.url_tab_history)
            "Help", "" -> context.getString(R.string.url_tab_help)
            "Explore", "" -> context.getString(R.string.url_tab_explore)
            "Create", "create" -> context.getString(R.string.url_tab_create)
            else -> tab.title
        }

        if (localizedTitle == tab.title) tab else TabConfig(title = localizedTitle, url = tab.url)
    }

    return copy(tabs = mappedTabs)
}