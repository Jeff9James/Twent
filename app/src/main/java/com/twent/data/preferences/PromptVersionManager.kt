package com.twent.data.preferences

import androidx.datastore.preferences.core.*

/**
 * universalversionmanager
 */
class PromptVersionManager<T : PromptVersionManager.VersionSpec> {

    interface VersionSpec {
        /**
         */
        val key: String

        /**
         */
        val defaultsByVersion: Map<Int, String>
    }

    private var specs: Map<String, T> = emptyMap()

    fun setVersions(newSpecs: Map<String, T>) {
        specs = newSpecs
    }

    /**
     */
    fun isNeededUpdate(preferences: Preferences): Boolean {
        return specs.any { (_, spec) ->
            shouldUpdate(preferences, spec)
        }
    }

    /**
     */
    fun autoUpdate(
        preferences: MutablePreferences,
        updater: (MutablePreferences, String, T) -> Unit
    ) {
        specs.forEach { (id, spec) ->
            if (shouldUpdate(preferences, spec)) {
                updater(preferences, id, spec)
                
                applyLatest(preferences, spec)
            }
        }
    }

    private fun shouldUpdate(preferences: Preferences, spec: VersionSpec): Boolean {
        val valueKey = stringPreferencesKey("${spec.key}_prompt_content")
        val defaultVersionKey = intPreferencesKey("${spec.key}_default_version")

        val currentContent = preferences[valueKey] ?: ""
        val storedVersion = preferences[defaultVersionKey]
        
        val latestVersion = spec.defaultsByVersion.keys.maxOrNull() ?: return false
        val latestContent = spec.defaultsByVersion[latestVersion] ?: return false
        
        val knownDefaults = spec.defaultsByVersion.values
        val isUsingKnownDefault = currentContent.isBlank() || knownDefaults.contains(currentContent)
        
        return isUsingKnownDefault && (currentContent != latestContent || storedVersion != latestVersion)
    }

    private fun applyLatest(preferences: MutablePreferences, spec: VersionSpec) {
        val valueKey = stringPreferencesKey("${spec.key}_prompt_content")
        val defaultVersionKey = intPreferencesKey("${spec.key}_default_version")
        
        val latestVersion = spec.defaultsByVersion.keys.maxOrNull() ?: return
        val latestContent = spec.defaultsByVersion[latestVersion] ?: return
        
        preferences[valueKey] = latestContent
        preferences[defaultVersionKey] = latestVersion
    }
    
    companion object {
        fun defaults(vararg values: String): Map<Int, String> {
            if (values.isEmpty()) throw IllegalArgumentException("defaults values is empty")
            return values.mapIndexed { index, value -> (index + 1) to value }.toMap()
        }
    }
}
