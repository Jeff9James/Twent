package com.twent.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.twent.data.model.FunctionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.functionalConfigDataStore: DataStore<Preferences> by
        preferencesDataStore(name = "functional_configs")

@Serializable
data class FunctionConfigMapping(
    val configId: String = FunctionalConfigManager.DEFAULT_CONFIG_ID,
    val modelIndex: Int = 0
)

class FunctionalConfigManager(private val context: Context) {

    companion object {
        // featureconfigurationmapkey
        val FUNCTION_CONFIG_MAPPING = stringPreferencesKey("function_config_mapping")

        // defaultmapvalue
        const val DEFAULT_CONFIG_ID = "default"
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val modelConfigManager = ModelConfigManager(context)

    val functionConfigMappingFlow: Flow<Map<FunctionType, String>> =
            context.functionalConfigDataStore.data.map { preferences ->
                val mappingJson = preferences[FUNCTION_CONFIG_MAPPING] ?: "{}"
                if (mappingJson == "{}") {
                    FunctionType.values().associateWith { DEFAULT_CONFIG_ID }
                } else {
                    try {
                        val rawMap = json.decodeFromString<Map<String, FunctionConfigMapping>>(mappingJson)
                        rawMap.entries.associate { FunctionType.valueOf(it.key) to it.value.configId }
                    } catch (e: Exception) {
                        try {
                            val rawMap = json.decodeFromString<Map<String, String>>(mappingJson)
                            rawMap.entries.associate { FunctionType.valueOf(it.key) to it.value }
                        } catch (e2: Exception) {
                            FunctionType.values().associateWith { DEFAULT_CONFIG_ID }
                        }
                    }
                }
            }

    val functionConfigMappingWithIndexFlow: Flow<Map<FunctionType, FunctionConfigMapping>> =
            context.functionalConfigDataStore.data.map { preferences ->
                val mappingJson = preferences[FUNCTION_CONFIG_MAPPING] ?: "{}"
                if (mappingJson == "{}") {
                    FunctionType.values().associateWith { FunctionConfigMapping(DEFAULT_CONFIG_ID, 0) }
                } else {
                    try {
                        val rawMap = json.decodeFromString<Map<String, FunctionConfigMapping>>(mappingJson)
                        rawMap.entries.associate { FunctionType.valueOf(it.key) to it.value }
                    } catch (e: Exception) {
                        try {
                            val rawMap = json.decodeFromString<Map<String, String>>(mappingJson)
                            rawMap.entries.associate { 
                                FunctionType.valueOf(it.key) to FunctionConfigMapping(it.value, 0) 
                            }
                        } catch (e2: Exception) {
                            FunctionType.values().associateWith { FunctionConfigMapping(DEFAULT_CONFIG_ID, 0) }
                        }
                    }
                }
            }

    suspend fun initializeIfNeeded() {
        val mapping = functionConfigMappingWithIndexFlow.first()

        if (mapping.isEmpty()) {
            val defaultMapping = FunctionType.values().associateWith { FunctionConfigMapping(DEFAULT_CONFIG_ID, 0) }
            saveFunctionConfigMappingWithIndex(defaultMapping)
        }

        modelConfigManager.initializeIfNeeded()
    }

    suspend fun saveFunctionConfigMapping(mapping: Map<FunctionType, String>) {
        val mappingWithIndex = mapping.entries.associate { 
            it.key to FunctionConfigMapping(it.value, 0) 
        }
        saveFunctionConfigMappingWithIndex(mappingWithIndex)
    }

    // savefeatureconfigurationmap（includingmodelIndex）
    suspend fun saveFunctionConfigMappingWithIndex(mapping: Map<FunctionType, FunctionConfigMapping>) {
        val stringMapping = mapping.entries.associate { it.key.name to it.value }
        context.functionalConfigDataStore.edit { preferences ->
            preferences[FUNCTION_CONFIG_MAPPING] = json.encodeToString(stringMapping)
        }
    }

    suspend fun getConfigIdForFunction(functionType: FunctionType): String {
        val mapping = functionConfigMappingFlow.first()
        return mapping[functionType] ?: DEFAULT_CONFIG_ID
    }

    suspend fun getConfigMappingForFunction(functionType: FunctionType): FunctionConfigMapping {
        val mapping = functionConfigMappingWithIndexFlow.first()
        return mapping[functionType] ?: FunctionConfigMapping(DEFAULT_CONFIG_ID, 0)
    }

    suspend fun setConfigForFunction(functionType: FunctionType, configId: String) {
        setConfigForFunction(functionType, configId, 0)
    }

    suspend fun setConfigForFunction(functionType: FunctionType, configId: String, modelIndex: Int) {
        val mapping = functionConfigMappingWithIndexFlow.first().toMutableMap()
        mapping[functionType] = FunctionConfigMapping(configId, modelIndex)
        saveFunctionConfigMappingWithIndex(mapping)
    }

    suspend fun resetFunctionConfig(functionType: FunctionType) {
        setConfigForFunction(functionType, DEFAULT_CONFIG_ID)
    }

    suspend fun resetAllFunctionConfigs() {
        val defaultMapping = FunctionType.values().associateWith { FunctionConfigMapping(DEFAULT_CONFIG_ID, 0) }
        saveFunctionConfigMappingWithIndex(defaultMapping)
    }
}
