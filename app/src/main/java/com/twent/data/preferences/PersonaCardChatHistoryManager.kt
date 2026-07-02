package com.twent.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.personaCardChatDataStore by preferencesDataStore(
    name = "persona_card_chat_history"
)

/**
 */
class PersonaCardChatHistoryManager private constructor(private val context: Context) {
    
    private val dataStore = context.personaCardChatDataStore
    private val gson = Gson()
    
    companion object {
        @Volatile
        private var INSTANCE: PersonaCardChatHistoryManager? = null
        
        fun getInstance(context: Context): PersonaCardChatHistoryManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PersonaCardChatHistoryManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
    
    /**
     * chatmessagedataclass
     */
    data class ChatMessage(
        val role: String, // "user" | "assistant"
        val content: String,
        val timestamp: Long = System.currentTimeMillis()
    )
    
    /**
     */
    private fun getChatHistoryKey(characterCardId: String): Preferences.Key<String> {
        return stringPreferencesKey("chat_history_$characterCardId")
    }
    
    /**
     * savechathistory
     */
    suspend fun saveChatHistory(characterCardId: String, messages: List<ChatMessage>) {
        dataStore.edit { preferences ->
            val json = gson.toJson(messages)
            preferences[getChatHistoryKey(characterCardId)] = json
        }
    }
    
    /**
     */
    suspend fun loadChatHistory(characterCardId: String): List<ChatMessage> {
        val preferences = dataStore.data.first()
        val json = preferences[getChatHistoryKey(characterCardId)] ?: return emptyList()
        return try {
            val type = object : TypeToken<List<ChatMessage>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
    
    /**
     * getchathistoryFlow
     */
    fun getChatHistoryFlow(characterCardId: String): Flow<List<ChatMessage>> {
        return dataStore.data.map { preferences ->
            val json = preferences[getChatHistoryKey(characterCardId)] ?: return@map emptyList()
            try {
                val type = object : TypeToken<List<ChatMessage>>() {}.type
                gson.fromJson<List<ChatMessage>>(json, type) ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
    
    /**
     */
    suspend fun clearChatHistory(characterCardId: String) {
        dataStore.edit { preferences ->
            preferences.remove(getChatHistoryKey(characterCardId))
        }
    }
    
    /**
     */
    suspend fun clearAllChatHistory() {
        dataStore.edit { preferences ->
            preferences.clear()
        }
    }
}
