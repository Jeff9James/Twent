package com.twent.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.twent.util.AppLogger
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.core.tools.system.AndroidPermissionLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.androidPermissionDataStore: DataStore<Preferences> by
        preferencesDataStore(name = "android_permission_preferences")

lateinit var androidPermissionPreferences: AndroidPermissionPreferences
    private set

fun initAndroidPermissionPreferences(context: Context) {
    androidPermissionPreferences = AndroidPermissionPreferences(context)
}

class AndroidPermissionPreferences(private val context: Context) {
    companion object {
        private const val TAG = "AndroidPermissionPrefs"
        
        // SharedPreferences keys as backup
        private const val PREFS_NAME = "android_permission_prefs"
        private const val KEY_PERMISSION_LEVEL = "permission_level"

        // permissionrelatedkey (DataStore)
        private val PREFERRED_PERMISSION_LEVEL = stringPreferencesKey("preferred_permission_level")
    }
    
    // SharedPreferences for synchronous access
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    val preferredPermissionLevelFlow: Flow<AndroidPermissionLevel?> =
            context.androidPermissionDataStore.data.map { preferences ->
                val levelString = preferences[PREFERRED_PERMISSION_LEVEL]
                if (levelString != null) AndroidPermissionLevel.fromString(levelString) else null
            }

    /**
     */
    fun getPreferredPermissionLevel(): AndroidPermissionLevel? {
        // First try DataStore
        try {
            val level = runBlocking {
                try {
                    preferredPermissionLevelFlow.first()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "DataStore read failed, falling back to SharedPreferences", e)
                    null
                }
            }
            if (level != null) {
                AppLogger.d(TAG, "getPreferredPermissionLevel: from DataStore = $level")
                // Sync to SharedPreferences for backup
                prefs.edit().putString(KEY_PERMISSION_LEVEL, level.name).apply()
                return level
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error reading from DataStore", e)
        }

        // Fallback to SharedPreferences
        val savedLevel = prefs.getString(KEY_PERMISSION_LEVEL, null)
        if (savedLevel != null) {
            val level = AndroidPermissionLevel.fromString(savedLevel)
            AppLogger.d(TAG, "getPreferredPermissionLevel: from SharedPreferences = $level")
            return level
        }

        AppLogger.d(TAG, "getPreferredPermissionLevel: no value found, returning null")
        return null
    }

    /**
     */
    suspend fun savePreferredPermissionLevel(permissionLevel: AndroidPermissionLevel) {
        AppLogger.d(TAG, "Saving preferred permission level: $permissionLevel")
        
        // Save to SharedPreferences immediately (synchronous, for backup)
        prefs.edit().putString(KEY_PERMISSION_LEVEL, permissionLevel.name).apply()
        AppLogger.d(TAG, "Saved to SharedPreferences: ${permissionLevel.name}")
        
        // Also save to DataStore (async)
        try {
            context.androidPermissionDataStore.edit { preferences ->
                preferences[PREFERRED_PERMISSION_LEVEL] = permissionLevel.name
            }
            AppLogger.d(TAG, "Saved to DataStore: ${permissionLevel.name}")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to save to DataStore, SharedPreferences backup exists", e)
        }
    }

    /**
     * Synchronous preferred-level read (SharedPreferences backup only, no
     * DataStore blocking). Safe to call from the main thread / service startup.
     */
    fun getPreferredPermissionLevelSync(): AndroidPermissionLevel? {
        val savedLevel = prefs.getString(KEY_PERMISSION_LEVEL, null) ?: return null
        return AndroidPermissionLevel.fromString(savedLevel)
    }

    /**
     */
    fun savePreferredPermissionLevelSync(permissionLevel: AndroidPermissionLevel) {
        AppLogger.d(TAG, "Saving preferred permission level (sync): $permissionLevel")
        prefs.edit().putString(KEY_PERMISSION_LEVEL, permissionLevel.name).apply()
        AppLogger.d(TAG, "Saved to SharedPreferences (sync): ${permissionLevel.name}")
    }

    /**
     */
    fun isPermissionLevelSet(): Boolean {
        // Check SharedPreferences first (synchronous)
        val hasSharedPrefs = prefs.getString(KEY_PERMISSION_LEVEL, null) != null
        if (hasSharedPrefs) return true
        
        // Fallback to DataStore check
        return runBlocking {
            try {
                preferredPermissionLevelFlow.first() != null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error checking if permission level is set", e)
                false
            }
        }
    }

    suspend fun resetPermissionLevel() {
        AppLogger.d(TAG, "Resetting permission level")
        // Clear both DataStore and SharedPreferences
        prefs.edit().remove(KEY_PERMISSION_LEVEL).apply()
        try {
            context.androidPermissionDataStore.edit { preferences ->
                preferences.remove(PREFERRED_PERMISSION_LEVEL)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error resetting DataStore", e)
        }
    }
}
