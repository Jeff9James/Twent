package com.twent.data.preferences

import android.content.Context
import com.twent.util.AppLogger
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.data.model.FunctionType
import com.twent.data.model.ModelParameter
import com.twent.data.model.ParameterCategory
import com.twent.data.model.ParameterValueType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Define the DataStore at the module level
private val Context.apiDataStore: DataStore<Preferences> by
        preferencesDataStore(name = "api_settings")

class ApiPreferences private constructor(private val context: Context) {

    // Define our preferences keys
    companion object {
        @Volatile
        private var INSTANCE: ApiPreferences? = null

        fun getInstance(context: Context): ApiPreferences {
            return INSTANCE ?: synchronized(this) {
                val instance = ApiPreferences(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
        fun getTokenInputKey(providerModel: String) =
                intPreferencesKey("token_input_${providerModel.replace(":", "_")}")

        fun getTokenCachedInputKey(providerModel: String) =
                intPreferencesKey("token_cached_input_${providerModel.replace(":", "_")}")

        fun getTokenOutputKey(providerModel: String) =
                intPreferencesKey("token_output_${providerModel.replace(":", "_")}")

        fun getModelInputPriceKey(providerModel: String) =
                floatPreferencesKey("model_input_price_${providerModel.replace(":", "_")}")

        fun getModelCachedInputPriceKey(providerModel: String) =
                floatPreferencesKey("model_cached_input_price_${providerModel.replace(":", "_")}")

        fun getModelOutputPriceKey(providerModel: String) =
                floatPreferencesKey("model_output_price_${providerModel.replace(":", "_")}")

        fun getRequestCountKey(providerModel: String) =
                intPreferencesKey("request_count_${providerModel.replace(":", "_")}")

        fun getBillingModeKey(providerModel: String) =
                stringPreferencesKey("billing_mode_${providerModel.replace(":", "_")}")

        fun getPricePerRequestKey(providerModel: String) =
                floatPreferencesKey("price_per_request_${providerModel.replace(":", "_")}")

        val ENABLE_AI_PLANNING = booleanPreferencesKey("enable_ai_planning")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        // Default values
        const val DEFAULT_ENABLE_AI_PLANNING = false
        const val DEFAULT_KEEP_SCREEN_ON = true
        // Keys for Thinking Mode and Thinking Guidance
        val ENABLE_THINKING_MODE = booleanPreferencesKey("enable_thinking_mode")
        val ENABLE_THINKING_GUIDANCE = booleanPreferencesKey("enable_thinking_guidance")
        val THINKING_QUALITY_LEVEL = intPreferencesKey("thinking_quality_level")

        // Key for Memory Attachment
        val ENABLE_MEMORY_QUERY = booleanPreferencesKey("enable_memory_query")

        // Key for Auto Read
        val ENABLE_AUTO_READ = booleanPreferencesKey("enable_auto_read")

        // Key for Tools Enable/Disable
        val ENABLE_TOOLS = booleanPreferencesKey("enable_tools")

        // Key for Disable Stream Output
        val DISABLE_STREAM_OUTPUT = booleanPreferencesKey("disable_stream_output")

        // API Key for voice agent
        val API_KEY = stringPreferencesKey("voice_agent_api_key")

        // Custom System Prompt Template (Advanced Configuration)
        val CUSTOM_SYSTEM_PROMPT_TEMPLATE = stringPreferencesKey("custom_system_prompt_template")

        val MAX_FILE_SIZE_BYTES = intPreferencesKey("max_file_size_bytes")
        val PART_SIZE = intPreferencesKey("part_size")
        val MAX_TEXT_RESULT_LENGTH = intPreferencesKey("max_text_result_length")
        val MAX_IMAGE_HISTORY_USER_TURNS = intPreferencesKey("max_image_history_user_turns")
        val MAX_MEDIA_HISTORY_USER_TURNS = intPreferencesKey("max_media_history_user_turns")

        // Default values for Thinking Mode and Thinking Guidance
        const val DEFAULT_ENABLE_THINKING_MODE = false
        const val DEFAULT_ENABLE_THINKING_GUIDANCE = false
        const val DEFAULT_THINKING_QUALITY_LEVEL = 2

        // Default value for Memory Attachment
        const val DEFAULT_ENABLE_MEMORY_QUERY = true

        // Default value for Auto Read
        const val DEFAULT_ENABLE_AUTO_READ = false

        // Default value for Tools Enable/Disable
        const val DEFAULT_ENABLE_TOOLS = true

        // Default value for Disable Stream Output (default false, meaning stream is enabled by default)
        const val DEFAULT_DISABLE_STREAM_OUTPUT = false

        // Default system prompt template (empty means use built-in template)
        const val DEFAULT_SYSTEM_PROMPT_TEMPLATE = ""

        const val DEFAULT_MAX_FILE_SIZE_BYTES = 32000  // filemostlargesection
        const val DEFAULT_PART_SIZE = 200  // segmentfilewhen，eachpartial
        const val DEFAULT_MAX_TEXT_RESULT_LENGTH = 5000  // universaltextresultmostlarge
        const val DEFAULT_MAX_IMAGE_HISTORY_USER_TURNS = 2
        const val DEFAULT_MAX_MEDIA_HISTORY_USER_TURNS = 1

        // customparametersstoragekey
        val CUSTOM_PARAMETERS = stringPreferencesKey("custom_parameters")

        val CUSTOM_HEADERS = stringPreferencesKey("custom_headers")

        private val SAF_BOOKMARKS_JSON = stringPreferencesKey("saf_bookmarks_json")

        const val DEFAULT_CUSTOM_PARAMETERS = "[]"
        const val DEFAULT_CUSTOM_HEADERS = "{}"

        // API configurationdefaultvalue
        const val DEFAULT_API_ENDPOINT = "https://api.deepseek.com/v1/chat/completions"
        const val DEFAULT_MODEL_NAME = "deepseek-chat"
        private const val ENCODED_API_KEY = "c2stNmI4NTYyMjUzNmFjNDhjMDgwYzUwNDhhYjVmNWQxYmQ="
        val DEFAULT_API_KEY: String by lazy { decodeApiKey(ENCODED_API_KEY) }

        private fun decodeApiKey(encodedKey: String): String {
            return try {
                android.util.Base64.decode(encodedKey, android.util.Base64.NO_WRAP)
                    .toString(Charsets.UTF_8)
            } catch (e: Exception) {
                com.twent.util.AppLogger.e("ApiPreferences", "Failed to decode API key", e)
                ""
            }
        }
    }

    @Serializable
    data class SafBookmark(
        val uri: String,
        val name: String
    )

    val safBookmarksFlow: Flow<List<SafBookmark>> =
        context.apiDataStore.data.map { preferences ->
            val json = preferences[SAF_BOOKMARKS_JSON] ?: "[]"
            runCatching { Json.decodeFromString<List<SafBookmark>>(json) }.getOrElse { emptyList() }
        }

    suspend fun addSafBookmark(uri: String, name: String) {
        context.apiDataStore.edit { preferences ->
            val existing =
                runCatching {
                    val json = preferences[SAF_BOOKMARKS_JSON] ?: "[]"
                    Json.decodeFromString<List<SafBookmark>>(json)
                }.getOrElse { emptyList() }

            val updated = (existing.filterNot { it.uri == uri } + SafBookmark(uri = uri, name = name))
                .sortedBy { it.name.lowercase() }
            preferences[SAF_BOOKMARKS_JSON] = Json.encodeToString(updated)
        }
    }

    suspend fun removeSafBookmark(uri: String) {
        context.apiDataStore.edit { preferences ->
            val existing =
                runCatching {
                    val json = preferences[SAF_BOOKMARKS_JSON] ?: "[]"
                    Json.decodeFromString<List<SafBookmark>>(json)
                }.getOrElse { emptyList() }
            val updated = existing.filterNot { it.uri == uri }
            preferences[SAF_BOOKMARKS_JSON] = Json.encodeToString(updated)
        }
    }

    // Get AI Planning setting as Flow
    val enableAiPlanningFlow: Flow<Boolean> =
            context.apiDataStore.data.map { preferences ->
                preferences[ENABLE_AI_PLANNING] ?: DEFAULT_ENABLE_AI_PLANNING
            }

    // Get Keep Screen On setting as Flow
    val keepScreenOnFlow: Flow<Boolean> =
            context.apiDataStore.data.map { preferences ->
                preferences[KEEP_SCREEN_ON] ?: DEFAULT_KEEP_SCREEN_ON
            }

    // Flow for Thinking Mode
    val enableThinkingModeFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[ENABLE_THINKING_MODE] ?: DEFAULT_ENABLE_THINKING_MODE
        }

    // Flow for Thinking Guidance
    val enableThinkingGuidanceFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[ENABLE_THINKING_GUIDANCE] ?: DEFAULT_ENABLE_THINKING_GUIDANCE
            }

    val thinkingQualityLevelFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[THINKING_QUALITY_LEVEL] ?: DEFAULT_THINKING_QUALITY_LEVEL
        }

    // Flow for Memory Attachment
    val enableMemoryQueryFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[ENABLE_MEMORY_QUERY] ?: DEFAULT_ENABLE_MEMORY_QUERY
        }

    // Flow for Auto Read
    val enableAutoReadFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[ENABLE_AUTO_READ] ?: DEFAULT_ENABLE_AUTO_READ
        }

    // Flow for Tools Enable/Disable
    val enableToolsFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[ENABLE_TOOLS] ?: DEFAULT_ENABLE_TOOLS
        }

    // Flow for Disable Stream Output
    val disableStreamOutputFlow: Flow<Boolean> =
        context.apiDataStore.data.map { preferences ->
            preferences[DISABLE_STREAM_OUTPUT] ?: DEFAULT_DISABLE_STREAM_OUTPUT
        }

    // Flow for API Key
    val apiKeyFlow: Flow<String> =
        context.apiDataStore.data.map { preferences ->
            preferences[API_KEY] ?: DEFAULT_API_KEY
        }

    // Custom System Prompt Template Flow
    val customSystemPromptTemplateFlow: Flow<String> =
            context.apiDataStore.data.map { preferences ->
                preferences[CUSTOM_SYSTEM_PROMPT_TEMPLATE] ?: DEFAULT_SYSTEM_PROMPT_TEMPLATE
            }

    // Flow for Custom Headers
    val customHeadersFlow: Flow<String> =
        context.apiDataStore.data.map { preferences ->
            preferences[CUSTOM_HEADERS] ?: DEFAULT_CUSTOM_HEADERS
        }

    val maxFileSizeBytesFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[MAX_FILE_SIZE_BYTES] ?: DEFAULT_MAX_FILE_SIZE_BYTES
        }

    val partSizeFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[PART_SIZE] ?: DEFAULT_PART_SIZE
        }

    val maxTextResultLengthFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[MAX_TEXT_RESULT_LENGTH] ?: DEFAULT_MAX_TEXT_RESULT_LENGTH
        }

    val maxImageHistoryUserTurnsFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[MAX_IMAGE_HISTORY_USER_TURNS] ?: DEFAULT_MAX_IMAGE_HISTORY_USER_TURNS
        }

    val maxMediaHistoryUserTurnsFlow: Flow<Int> =
        context.apiDataStore.data.map { preferences ->
            preferences[MAX_MEDIA_HISTORY_USER_TURNS] ?: DEFAULT_MAX_MEDIA_HISTORY_USER_TURNS
        }

    // Save AI Planning setting
    suspend fun saveEnableAiPlanning(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_AI_PLANNING] = isEnabled }
    }

    // Save Keep Screen On setting
    suspend fun saveKeepScreenOn(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[KEEP_SCREEN_ON] = isEnabled }
    }

    // Save Thinking Mode setting
    suspend fun saveEnableThinkingMode(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_THINKING_MODE] = isEnabled }
    }

    // Save Thinking Guidance setting
    suspend fun saveEnableThinkingGuidance(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_THINKING_GUIDANCE] = isEnabled }
    }

    suspend fun saveThinkingQualityLevel(level: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[THINKING_QUALITY_LEVEL] = level
        }
    }

    suspend fun updateThinkingSettings(
        enableThinkingMode: Boolean? = null,
        enableThinkingGuidance: Boolean? = null,
        thinkingQualityLevel: Int? = null
    ) {
        context.apiDataStore.edit { preferences ->
            val prevMode = preferences[ENABLE_THINKING_MODE] ?: DEFAULT_ENABLE_THINKING_MODE
            val prevGuidance = preferences[ENABLE_THINKING_GUIDANCE] ?: DEFAULT_ENABLE_THINKING_GUIDANCE

            var newMode = enableThinkingMode ?: prevMode
            var newGuidance = enableThinkingGuidance ?: prevGuidance

            // Enforce mutual exclusivity.
            if (enableThinkingMode == true) {
                newGuidance = false
            } else if (enableThinkingGuidance == true) {
                newMode = false
            } else if (newMode && newGuidance) {
                newGuidance = false
            }

            preferences[ENABLE_THINKING_MODE] = newMode
            preferences[ENABLE_THINKING_GUIDANCE] = newGuidance

            thinkingQualityLevel?.let { preferences[THINKING_QUALITY_LEVEL] = it.coerceIn(1, 3) }
        }
    }

    // Save Memory Attachment setting
    suspend fun saveEnableMemoryQuery(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_MEMORY_QUERY] = isEnabled }
    }

    // Save Auto Read setting
    suspend fun saveEnableAutoRead(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_AUTO_READ] = isEnabled }
    }

    // Save Tools Enable/Disable setting
    suspend fun saveEnableTools(isEnabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[ENABLE_TOOLS] = isEnabled }
    }

    // Save Disable Stream Output setting
    suspend fun saveDisableStreamOutput(isDisabled: Boolean) {
        context.apiDataStore.edit { preferences -> preferences[DISABLE_STREAM_OUTPUT] = isDisabled }
    }

    suspend fun saveCustomHeaders(headersJson: String) {
        context.apiDataStore.edit { preferences ->
            preferences[CUSTOM_HEADERS] = headersJson
        }
    }

    suspend fun getCustomHeaders(): String {
        val preferences = context.apiDataStore.data.first()
        return preferences[CUSTOM_HEADERS] ?: DEFAULT_CUSTOM_HEADERS
    }

    /**
     */
    suspend fun updateTokensForProviderModel(
            providerModel: String,
            inputTokens: Int,
            outputTokens: Int,
            cachedInputTokens: Int = 0
    ) {
        context.apiDataStore.edit { preferences ->
            val inputKey = getTokenInputKey(providerModel)
            val cachedInputKey = getTokenCachedInputKey(providerModel)
            val outputKey = getTokenOutputKey(providerModel)

            val currentInputTokens = preferences[inputKey] ?: 0
            val currentCachedInputTokens = preferences[cachedInputKey] ?: 0
            val currentOutputTokens = preferences[outputKey] ?: 0

            preferences[inputKey] = currentInputTokens + inputTokens
            preferences[cachedInputKey] = currentCachedInputTokens + cachedInputTokens
            preferences[outputKey] = currentOutputTokens + outputTokens
        }
    }

    /**
     */
    suspend fun getInputTokensForProviderModel(providerModel: String): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[getTokenInputKey(providerModel)] ?: 0
    }

    /**
     */
    suspend fun getCachedInputTokensForProviderModel(providerModel: String): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[getTokenCachedInputKey(providerModel)] ?: 0
    }

    /**
     */
    suspend fun getOutputTokensForProviderModel(providerModel: String): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[getTokenOutputKey(providerModel)] ?: 0
    }

    /**
     */
    suspend fun getAllProviderModelTokens(): Map<String, Triple<Int, Int, Int>> {
        val preferences = context.apiDataStore.data.first()
        val result = mutableMapOf<String, Triple<Int, Int, Int>>()
        
        preferences.asMap().forEach { (key, value) ->
            val keyName = key.name
            if (keyName.startsWith("token_input_")) {
                val providerModel = keyName.removePrefix("token_input_").replace("_", ":")
                val inputTokens = value as? Int ?: 0
                val outputTokens = preferences[getTokenOutputKey(providerModel)] ?: 0
                val cachedInputTokens = preferences[getTokenCachedInputKey(providerModel)] ?: 0
                if (inputTokens > 0 || outputTokens > 0 || cachedInputTokens > 0) {
                    result[providerModel] = Triple(inputTokens, outputTokens, cachedInputTokens)
                }
            }
        }
        
        return result
    }

    /**
     */
    val allProviderModelTokensFlow: Flow<Map<String, Triple<Int, Int, Int>>> =
        context.apiDataStore.data.map { preferences ->
            val result = mutableMapOf<String, Triple<Int, Int, Int>>()
            
            preferences.asMap().forEach { (key, value) ->
                val keyName = key.name
                if (keyName.startsWith("token_input_")) {
                    val providerModel = keyName.removePrefix("token_input_").replace("_", ":")
                    val inputTokens = value as? Int ?: 0
                    val outputTokens = preferences[getTokenOutputKey(providerModel)] ?: 0
                    val cachedInputTokens = preferences[getTokenCachedInputKey(providerModel)] ?: 0
                    if (inputTokens > 0 || outputTokens > 0 || cachedInputTokens > 0) {
                        result[providerModel] = Triple(inputTokens, outputTokens, cachedInputTokens)
                    }
                }
            }
            
            result
        }

    // Save custom system prompt template
    suspend fun saveCustomSystemPromptTemplate(template: String) {
        context.apiDataStore.edit { preferences ->
            preferences[CUSTOM_SYSTEM_PROMPT_TEMPLATE] = template
        }
    }

    // Reset custom system prompt template to default
    suspend fun resetCustomSystemPromptTemplate() {
        context.apiDataStore.edit { preferences ->
            preferences[CUSTOM_SYSTEM_PROMPT_TEMPLATE] = DEFAULT_SYSTEM_PROMPT_TEMPLATE
        }
    }

    suspend fun resetAllProviderModelTokenCounts() {
        context.apiDataStore.edit { preferences ->
            val keysToRemove = mutableListOf<Preferences.Key<*>>()
            preferences.asMap().forEach { (key, _) ->
                val keyName = key.name
                if (keyName.startsWith("token_input_") || keyName.startsWith("token_output_") || keyName.startsWith("token_cached_input_") || keyName.startsWith("request_count_")) {
                    keysToRemove.add(key)
                }
            }
            keysToRemove.forEach { key ->
                preferences.remove(key)
            }
        }
    }

    suspend fun resetProviderModelTokenCounts(providerModel: String) {
        context.apiDataStore.edit { preferences ->
            preferences[getTokenInputKey(providerModel)] = 0
            preferences[getTokenCachedInputKey(providerModel)] = 0
            preferences[getTokenOutputKey(providerModel)] = 0
            preferences[getRequestCountKey(providerModel)] = 0
        }
    }

    suspend fun getModelInputPrice(providerModel: String): Double {
        val preferences = context.apiDataStore.data.first()
        return preferences[getModelInputPriceKey(providerModel)]?.toDouble() ?: 0.0
    }

    suspend fun getModelCachedInputPrice(providerModel: String): Double {
        val preferences = context.apiDataStore.data.first()
        return preferences[getModelCachedInputPriceKey(providerModel)]?.toDouble() ?: 0.0
    }

    suspend fun getModelOutputPrice(providerModel: String): Double {
        val preferences = context.apiDataStore.data.first()
        return preferences[getModelOutputPriceKey(providerModel)]?.toDouble() ?: 0.0
    }

    suspend fun setModelInputPrice(providerModel: String, price: Double) {
        context.apiDataStore.edit { preferences ->
            preferences[getModelInputPriceKey(providerModel)] = price.toFloat()
        }
    }

    suspend fun setModelCachedInputPrice(providerModel: String, price: Double) {
        context.apiDataStore.edit { preferences ->
            preferences[getModelCachedInputPriceKey(providerModel)] = price.toFloat()
        }
    }

    suspend fun setModelOutputPrice(providerModel: String, price: Double) {
        context.apiDataStore.edit { preferences ->
            preferences[getModelOutputPriceKey(providerModel)] = price.toFloat()
        }
    }


    /**
     */
    suspend fun incrementRequestCountForProviderModel(providerModel: String) {
        context.apiDataStore.edit { preferences ->
            val countKey = getRequestCountKey(providerModel)
            val currentCount = preferences[countKey] ?: 0
            preferences[countKey] = currentCount + 1
        }
    }

    /**
     */
    suspend fun getRequestCountForProviderModel(providerModel: String): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[getRequestCountKey(providerModel)] ?: 0
    }

    /**
     */
    suspend fun getAllProviderModelRequestCounts(): Map<String, Int> {
        val preferences = context.apiDataStore.data.first()
        val result = mutableMapOf<String, Int>()
        
        preferences.asMap().forEach { (key, value) ->
            val keyName = key.name
            if (keyName.startsWith("request_count_")) {
                val providerModel = keyName.removePrefix("request_count_").replace("_", ":")
                val count = value as? Int ?: 0
                if (count > 0) {
                    result[providerModel] = count
                }
            }
        }
        
        return result
    }

    /**
     */
    suspend fun resetProviderModelRequestCount(providerModel: String) {
        context.apiDataStore.edit { preferences ->
            preferences[getRequestCountKey(providerModel)] = 0
        }
    }


    /**
     */
    suspend fun getBillingModeForProviderModel(providerModel: String): com.twent.data.model.BillingMode {
        val preferences = context.apiDataStore.data.first()
        val modeString = preferences[getBillingModeKey(providerModel)]
        return com.twent.data.model.BillingMode.fromString(modeString)
    }

    /**
     */
    suspend fun setBillingModeForProviderModel(providerModel: String, mode: com.twent.data.model.BillingMode) {
        context.apiDataStore.edit { preferences ->
            preferences[getBillingModeKey(providerModel)] = mode.name
        }
    }


    /**
     */
    suspend fun getPricePerRequestForProviderModel(providerModel: String): Double {
        val preferences = context.apiDataStore.data.first()
        return preferences[getPricePerRequestKey(providerModel)]?.toDouble() ?: 0.01
    }

    /**
     */
    suspend fun setPricePerRequestForProviderModel(providerModel: String, price: Double) {
        context.apiDataStore.edit { preferences ->
            preferences[getPricePerRequestKey(providerModel)] = price.toFloat()
        }
    }


    suspend fun saveMaxFileSizeBytes(sizeBytes: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_FILE_SIZE_BYTES] = sizeBytes
        }
    }

    suspend fun savePartSize(size: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[PART_SIZE] = size
        }
    }

    suspend fun saveMaxTextResultLength(length: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_TEXT_RESULT_LENGTH] = length
        }
    }

    suspend fun saveMaxImageHistoryUserTurns(turns: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_IMAGE_HISTORY_USER_TURNS] = turns
        }
    }

    suspend fun saveMaxMediaHistoryUserTurns(turns: Int) {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_MEDIA_HISTORY_USER_TURNS] = turns
        }
    }

    suspend fun getMaxFileSizeBytes(): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[MAX_FILE_SIZE_BYTES] ?: DEFAULT_MAX_FILE_SIZE_BYTES
    }

    suspend fun getPartSize(): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[PART_SIZE] ?: DEFAULT_PART_SIZE
    }

    suspend fun getMaxTextResultLength(): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[MAX_TEXT_RESULT_LENGTH] ?: DEFAULT_MAX_TEXT_RESULT_LENGTH
    }

    suspend fun getMaxImageHistoryUserTurns(): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[MAX_IMAGE_HISTORY_USER_TURNS] ?: DEFAULT_MAX_IMAGE_HISTORY_USER_TURNS
    }

    suspend fun getMaxMediaHistoryUserTurns(): Int {
        val preferences = context.apiDataStore.data.first()
        return preferences[MAX_MEDIA_HISTORY_USER_TURNS] ?: DEFAULT_MAX_MEDIA_HISTORY_USER_TURNS
    }

    suspend fun resetTruncationSettings() {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_FILE_SIZE_BYTES] = DEFAULT_MAX_FILE_SIZE_BYTES
            preferences[PART_SIZE] = DEFAULT_PART_SIZE
            preferences[MAX_TEXT_RESULT_LENGTH] = DEFAULT_MAX_TEXT_RESULT_LENGTH
            preferences[MAX_IMAGE_HISTORY_USER_TURNS] = DEFAULT_MAX_IMAGE_HISTORY_USER_TURNS
            preferences[MAX_MEDIA_HISTORY_USER_TURNS] = DEFAULT_MAX_MEDIA_HISTORY_USER_TURNS
        }
    }

    suspend fun saveTruncationSettings(
        maxFileSizeBytes: Int,
        partSize: Int,
        maxTextResultLength: Int
    ) {
        context.apiDataStore.edit { preferences ->
            preferences[MAX_FILE_SIZE_BYTES] = maxFileSizeBytes
            preferences[PART_SIZE] = partSize
            preferences[MAX_TEXT_RESULT_LENGTH] = maxTextResultLength
        }
    }

    /**
     * Record a timestamped token usage entry in the Room database.
     * Called after each API request to enable the dashboard's time-based analytics.
     */
    suspend fun recordTokenUsage(
        providerModel: String,
        inputTokens: Int,
        outputTokens: Int,
        cachedInputTokens: Int = 0
    ) {
        val record = com.twent.data.model.TokenUsageRecord(
            timestamp = System.currentTimeMillis(),
            providerModel = providerModel,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedInputTokens
        )
        com.twent.data.db.AppDatabase.getDatabase(context).tokenUsageDao().insert(record)
    }
}