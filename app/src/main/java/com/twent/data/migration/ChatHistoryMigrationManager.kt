package com.twent.data.migration

import android.content.Context
import com.twent.util.AppLogger
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.data.model.ChatHistory
import com.twent.data.repository.ChatHistoryManager
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.chatHistoryDataStore by preferencesDataStore(name = "chat_histories")

private val Context.migrationVersionDataStore by preferencesDataStore(name = "migration_version")

class ChatHistoryMigrationManager(private val context: Context) {
    private val TAG = "ChatHistoryMigration"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val CURRENT_MIGRATION_VERSION = 1

    private object OldPreferencesKeys {
        val CHAT_HISTORIES = stringPreferencesKey("chat_histories")
    }

    private object MigrationKeys {
        val VERSION = stringPreferencesKey("version")
    }

    /**
     */
    suspend fun needsMigration(): Boolean {
        val migrationVersion = getMigrationVersion()
        if (migrationVersion != null &&
                        migrationVersion.toIntOrNull() ?: 0 >= CURRENT_MIGRATION_VERSION
        ) {
            AppLogger.d(TAG, "dataalreadytoversion $migrationVersion，notneedwant")
            return false
        }

        val hasOldData = checkOldDataExists()
        AppLogger.d(TAG, "olddatain: $hasOldData")

        return hasOldData
    }

    private suspend fun checkOldDataExists(): Boolean {
        val historiesJson =
                context.chatHistoryDataStore
                        .data
                        .catch { exception ->
                            if (exception is IOException) {
                                emit(emptyPreferences())
                            } else {
                                throw exception
                            }
                        }
                        .map { preferences ->
                            preferences[OldPreferencesKeys.CHAT_HISTORIES] ?: "[]"
                        }
                        .first()

        if (historiesJson == "[]") {
            return false
        }

        try {
            val histories = json.decodeFromString<List<ChatHistory>>(historiesJson)
            return histories.isNotEmpty()
        } catch (e: Exception) {
            AppLogger.e(TAG, "checkolddatafailed", e)
            return false
        }
    }

    private suspend fun getMigrationVersion(): String? {
        return context.migrationVersionDataStore
                .data
                .catch { exception ->
                    if (exception is IOException) {
                        emit(emptyPreferences())
                    } else {
                        throw exception
                    }
                }
                .map { preferences -> preferences[MigrationKeys.VERSION] }
                .first()
    }

    /**
     */
    suspend fun migrateData(): Int {
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        var migratedCount = 0

        try {
            val historiesJson =
                    context.chatHistoryDataStore
                            .data
                            .map { preferences ->
                                preferences[OldPreferencesKeys.CHAT_HISTORIES] ?: "[]"
                            }
                            .first()

            // parseJSON
            val histories = json.decodeFromString<List<ChatHistory>>(historiesJson)

            if (histories.isEmpty()) {
                AppLogger.d(TAG, "toneedwantchat")
                return 0
            }

            AppLogger.d(TAG, "start ${histories.size} itemchat")

            for (history in histories) {
                chatHistoryManager.saveChatHistory(history)
                migratedCount++
            }

            updateMigrationVersion(CURRENT_MIGRATION_VERSION)

            createMigrationCompletedFile(migratedCount)

            AppLogger.d(TAG, "success $migratedCount itemchat")
            return migratedCount
        } catch (e: Exception) {
            AppLogger.e(TAG, "chathistoryfailed", e)
            return -1
        }
    }

    /**
     */
    suspend fun exportOldChatHistory(): String? {
        try {
            val historiesJson =
                    context.chatHistoryDataStore
                            .data
                            .map { preferences ->
                                preferences[OldPreferencesKeys.CHAT_HISTORIES] ?: "[]"
                            }
                            .first()

            if (historiesJson == "[]") {
                AppLogger.d(TAG, "toneedwantexportchat")
                return null
            }

            // createbackupdirectory
            val backupDir = File(context.getExternalFilesDir(null), "backup")
            if (!backupDir.exists()) {
                backupDir.mkdirs()
            }

            val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
            val timestamp = dateFormat.format(Date())
            val backupFile = File(backupDir, "chat_backup_$timestamp.json")

            backupFile.writeText(historiesJson)

            AppLogger.d(TAG, "successexportchatto: ${backupFile.absolutePath}")
            return backupFile.absolutePath
        } catch (e: Exception) {
            AppLogger.e(TAG, "exportchatfailed", e)
            return null
        }
    }

    /**
     * @param filePath backupfile path
     */
    suspend fun importChatHistoryFromBackup(filePath: String): Int {
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        var importedCount = 0

        try {
            val file = File(filePath)
            if (!file.exists() || !file.canRead()) {
                AppLogger.e(TAG, "backupfilenotinornone: $filePath")
                return -1
            }

            val historiesJson = file.readText()

            // parseJSON
            val histories = json.decodeFromString<List<ChatHistory>>(historiesJson)

            if (histories.isEmpty()) {
                AppLogger.d(TAG, "backupfilemediumchat")
                return 0
            }

            AppLogger.d(TAG, "startimport ${histories.size} itemchat")

            for (history in histories) {
                chatHistoryManager.saveChatHistory(history)
                importedCount++
            }

            updateMigrationVersion(CURRENT_MIGRATION_VERSION)

            val migrationDir = File(context.filesDir, "migration")
            if (!migrationDir.exists()) {
                migrationDir.mkdirs()
            }

            val importFile = File(migrationDir, "import_info.txt")
            importFile.writeText(
                    """
                chatimportinformation
                importwhenbetween：${System.currentTimeMillis()}
                import：$importedCount
                importfile：$filePath
            """.trimIndent()
            )

            AppLogger.d(TAG, "successimport $importedCount itemchat")
            return importedCount
        } catch (e: Exception) {
            AppLogger.e(TAG, "importchatfailed", e)
            return -1
        }
    }

    private suspend fun updateMigrationVersion(version: Int) {
        context.migrationVersionDataStore.edit { preferences ->
            preferences[MigrationKeys.VERSION] = version.toString()
        }
    }

    private fun createMigrationCompletedFile(migratedCount: Int) {
        try {
            val migrationDir = File(context.filesDir, "migration")
            if (!migrationDir.exists()) {
                migrationDir.mkdirs()
            }

            val migrationFile = File(migrationDir, "migration_info.txt")
            migrationFile.writeText(
                    """
                chatinformation
                version：$CURRENT_MIGRATION_VERSION
                whenbetween：${System.currentTimeMillis()}
                ：$migratedCount
            """.trimIndent()
            )

            AppLogger.d(TAG, "alreadycreatedonefile: ${migrationFile.absolutePath}")
        } catch (e: Exception) {
            AppLogger.e(TAG, "createfilefailed", e)
        }
    }
}
