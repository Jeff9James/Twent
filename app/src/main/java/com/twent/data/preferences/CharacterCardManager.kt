package com.twent.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.twent.data.backup.OperitBackupDirs
import com.twent.data.model.CharacterCard
import com.twent.data.model.PromptTag
import com.twent.data.model.TagType
import com.twent.data.model.TavernCharacterCard
import com.twent.data.model.TavernCharacterData
import com.twent.R
import com.twent.data.model.TavernExtensions
import com.twent.data.model.OperitTavernExtension
import com.twent.data.model.OperitCharacterCardPayload
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

import java.util.UUID
import com.twent.util.AppLogger
import android.util.Base64
import java.io.InputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.characterCardDataStore by preferencesDataStore(
    name = "character_cards"
)

/**
 */
class CharacterCardManager private constructor(private val context: Context) {

    private val dataStore = context.characterCardDataStore
    private val tagManager = PromptTagManager.getInstance(context)
    private val userPreferencesManager = UserPreferencesManager.getInstance(context)
    private val waifuPreferences = WaifuPreferences.getInstance(context)

    companion object {
        private val CHARACTER_CARD_LIST = stringSetPreferencesKey("character_card_list")
        private val ACTIVE_CHARACTER_CARD_ID = stringPreferencesKey("active_character_card_id")

        const val SYSTEM_CHAT_TAG_ID = "system_chat_tag"
        const val SYSTEM_VOICE_TAG_ID = "system_voice_tag"
        const val SYSTEM_DESKTOP_PET_TAG_ID = "system_desktop_pet_tag"

        const val DEFAULT_CHARACTER_CARD_ID = "default_character"

        const val DEFAULT_CHARACTER_NAME = "Twent"

        @Volatile
        private var INSTANCE: CharacterCardManager? = null

        /**
         */
        fun getInstance(context: Context): CharacterCardManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CharacterCardManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    val characterCardListFlow: Flow<List<String>> = dataStore.data.map { preferences ->
        preferences[CHARACTER_CARD_LIST]?.toList() ?: listOf(DEFAULT_CHARACTER_CARD_ID)
    }

    val activeCharacterCardIdFlow: Flow<String> = dataStore.data.map { preferences ->
        preferences[ACTIVE_CHARACTER_CARD_ID] ?: DEFAULT_CHARACTER_CARD_ID
    }

    fun getCharacterCardFlow(id: String): Flow<CharacterCard> = dataStore.data.map { preferences ->
        getCharacterCardFromPreferences(preferences, id)
    }

    val activeCharacterCardFlow: Flow<CharacterCard> = dataStore.data.map { preferences ->
        val activeId = preferences[ACTIVE_CHARACTER_CARD_ID] ?: DEFAULT_CHARACTER_CARD_ID
        getCharacterCardFromPreferences(preferences, activeId)
    }

    private fun getCharacterCardFromPreferences(preferences: Preferences, id: String): CharacterCard {
        val nameKey = stringPreferencesKey("character_card_${id}_name")
        val descriptionKey = stringPreferencesKey("character_card_${id}_description")
        val characterSettingKey = stringPreferencesKey("character_card_${id}_character_setting")
        val openingStatementKey = stringPreferencesKey("character_card_${id}_opening_statement") // new
        val otherContentKey = stringPreferencesKey("character_card_${id}_other_content")
        val attachedTagIdsKey = stringSetPreferencesKey("character_card_${id}_attached_tag_ids")
        val advancedCustomPromptKey = stringPreferencesKey("character_card_${id}_advanced_custom_prompt")
        val marksKey = stringPreferencesKey("character_card_${id}_marks")
        val isDefaultKey = booleanPreferencesKey("character_card_${id}_is_default")
        val createdAtKey = longPreferencesKey("character_card_${id}_created_at")
        val updatedAtKey = longPreferencesKey("character_card_${id}_updated_at")

        return CharacterCard(
            id = id,
            name = preferences[nameKey] ?: context.getString(R.string.default_character_card),
            description = preferences[descriptionKey] ?: "",
            characterSetting = preferences[characterSettingKey] ?: "",
            openingStatement = preferences[openingStatementKey] ?: "", // new
            otherContent = preferences[otherContentKey] ?: "",
            attachedTagIds = preferences[attachedTagIdsKey]?.toList() ?: emptyList(),
            advancedCustomPrompt = preferences[advancedCustomPromptKey] ?: "",
            marks = preferences[marksKey] ?: "",
            isDefault = preferences[isDefaultKey] ?: (id == DEFAULT_CHARACTER_CARD_ID),
            createdAt = preferences[createdAtKey] ?: System.currentTimeMillis(),
            updatedAt = preferences[updatedAtKey] ?: System.currentTimeMillis()
        )
    }

    suspend fun getCharacterCard(id: String): CharacterCard {
        val preferences = dataStore.data.first()
        return getCharacterCardFromPreferences(preferences, id)
    }

    /**
     */
    private suspend fun createDefaultThemeForCharacterCard(characterCardId: String) {
        userPreferencesManager.copyCurrentThemeToCharacterCard(characterCardId)
        waifuPreferences.copyCurrentWaifuSettingsToCharacterCard(characterCardId)
    }


    suspend fun cloneBindingsFromCharacterCard(sourceCharacterCardId: String, targetCharacterCardId: String) {
        try {
            userPreferencesManager.cloneThemeBetweenCharacterCards(sourceCharacterCardId, targetCharacterCardId)
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "roleconfigurationfailed", e)
        }

        try {
            waifuPreferences.cloneWaifuSettingsBetweenCharacterCards(sourceCharacterCardId, targetCharacterCardId)
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "roleWaifuconfigurationfailed", e)
        }
    }

    suspend fun createCharacterCard(card: CharacterCard): String {
        val id = if (card.isDefault) DEFAULT_CHARACTER_CARD_ID else UUID.randomUUID().toString()
        val newCard = card.copy(id = id)

        dataStore.edit { preferences ->
            val currentList = preferences[CHARACTER_CARD_LIST]?.toMutableSet() ?: mutableSetOf(DEFAULT_CHARACTER_CARD_ID)
            if (!currentList.contains(id)) {
                currentList.add(id)
                preferences[CHARACTER_CARD_LIST] = currentList
            }

            preferences[stringPreferencesKey("character_card_${id}_name")] = newCard.name
            preferences[stringPreferencesKey("character_card_${id}_description")] = newCard.description
            preferences[stringPreferencesKey("character_card_${id}_character_setting")] = newCard.characterSetting
            preferences[stringPreferencesKey("character_card_${id}_opening_statement")] = newCard.openingStatement // new
            preferences[stringPreferencesKey("character_card_${id}_other_content")] = newCard.otherContent
            preferences[stringSetPreferencesKey("character_card_${id}_attached_tag_ids")] = newCard.attachedTagIds.toSet()
            preferences[stringPreferencesKey("character_card_${id}_advanced_custom_prompt")] = newCard.advancedCustomPrompt
            preferences[stringPreferencesKey("character_card_${id}_marks")] = newCard.marks
            preferences[booleanPreferencesKey("character_card_${id}_is_default")] = newCard.isDefault
            preferences[longPreferencesKey("character_card_${id}_created_at")] = newCard.createdAt
            preferences[longPreferencesKey("character_card_${id}_updated_at")] = newCard.updatedAt

            if (newCard.isDefault || preferences[ACTIVE_CHARACTER_CARD_ID] == null) {
                preferences[ACTIVE_CHARACTER_CARD_ID] = id
            }
        }

        if (!newCard.isDefault) {
            createDefaultThemeForCharacterCard(id)
        }

        return id
    }

    suspend fun updateCharacterCard(card: CharacterCard) {
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("character_card_${card.id}_name")] = card.name
            preferences[stringPreferencesKey("character_card_${card.id}_description")] = card.description
            preferences[stringPreferencesKey("character_card_${card.id}_character_setting")] = card.characterSetting
            preferences[stringPreferencesKey("character_card_${card.id}_opening_statement")] = card.openingStatement // new
            preferences[stringPreferencesKey("character_card_${card.id}_other_content")] = card.otherContent
            preferences[stringSetPreferencesKey("character_card_${card.id}_attached_tag_ids")] = card.attachedTagIds.toSet()
            preferences[stringPreferencesKey("character_card_${card.id}_advanced_custom_prompt")] = card.advancedCustomPrompt
            preferences[stringPreferencesKey("character_card_${card.id}_marks")] = card.marks

            preferences[longPreferencesKey("character_card_${card.id}_updated_at")] = System.currentTimeMillis()
        }
    }

    suspend fun deleteCharacterCard(id: String) {
        if (id == DEFAULT_CHARACTER_CARD_ID) return

        dataStore.edit { preferences ->
            val currentList = preferences[CHARACTER_CARD_LIST]?.toMutableSet() ?: mutableSetOf(DEFAULT_CHARACTER_CARD_ID)
            currentList.remove(id)
            preferences[CHARACTER_CARD_LIST] = currentList

            val keysToRemove = listOf(
                "character_card_${id}_name",
                "character_card_${id}_description",
                "character_card_${id}_character_setting",
                "character_card_${id}_opening_statement", // new
                "character_card_${id}_other_content",
                "character_card_${id}_attached_tag_ids",
                "character_card_${id}_advanced_custom_prompt",
                "character_card_${id}_marks",
                "character_card_${id}_is_default",
                "character_card_${id}_created_at",
                "character_card_${id}_updated_at"
            )

            keysToRemove.forEach { key ->
                when {
                    key.endsWith("_attached_tag_ids") -> preferences.remove(stringSetPreferencesKey(key))
                    key.endsWith("_is_default") -> preferences.remove(booleanPreferencesKey(key))
                    key.endsWith("_created_at") || key.endsWith("_updated_at") -> preferences.remove(longPreferencesKey(key))
                    else -> preferences.remove(stringPreferencesKey(key))
                }
            }

            if (preferences[ACTIVE_CHARACTER_CARD_ID] == id) {
                preferences[ACTIVE_CHARACTER_CARD_ID] = DEFAULT_CHARACTER_CARD_ID
            }
        }

        userPreferencesManager.deleteCharacterCardTheme(id)
        waifuPreferences.deleteCharacterCardWaifuSettings(id)

    }

    suspend fun setActiveCharacterCard(id: String) {
        dataStore.edit { preferences ->
            preferences[ACTIVE_CHARACTER_CARD_ID] = id
        }

        switchToCharacterCardTheme(id)
        switchToCharacterCardWaifuSettings(id)
    }

    suspend fun combinePrompts(
        characterCardId: String,
        additionalTagIds: List<String> = emptyList()
    ): String {
        val characterCard = getCharacterCardFlow(characterCardId).first()
        val allTagIds = (characterCard.attachedTagIds + additionalTagIds).distinct()
        val attachedTags = allTagIds.mapNotNull { tagId ->
            try {
                tagManager.getPromptTagFlow(tagId).first()
            } catch (e: Exception) {
                // Log or handle error if a tag ID is invalid
                null
            }
        }

        val combinedPrompt = buildString {
            if (characterCard.characterSetting.isNotBlank()) {
                append(characterCard.characterSetting)
                append("\n\n")
            }

            if (characterCard.otherContent.isNotBlank()) {
                append(characterCard.otherContent)
                append("\n\n")
            }

            attachedTags.forEach { tag ->
                if (tag.promptContent.isNotBlank()) {
                    append(tag.promptContent)
                    append("\n\n")
                }
            }

            if (characterCard.advancedCustomPrompt.isNotBlank()) {
                append(characterCard.advancedCustomPrompt)
                append("\n\n")
            }
        }

        return combinedPrompt.trim()
    }

    suspend fun initializeIfNeeded() {
        var isInitialized = false
        dataStore.edit { preferences ->
            val cardListKey = CHARACTER_CARD_LIST
            val currentList = preferences[cardListKey]?.toMutableSet()

            if (currentList == null || currentList.isEmpty()) {
                isInitialized = true
                val defaultCardId = DEFAULT_CHARACTER_CARD_ID
                preferences[cardListKey] = setOf(defaultCardId)
                preferences[ACTIVE_CHARACTER_CARD_ID] = defaultCardId

                setupDefaultCharacterCard(preferences, defaultCardId)
            }
        }

        if (isInitialized) {
            // This is a new installation or an old user updating.
            // We should migrate their existing theme settings to the default character card.
            AppLogger.d("CharacterCardManager", "First initialization detected. Migrating current theme to default character card.")
            userPreferencesManager.copyCurrentThemeToCharacterCard(DEFAULT_CHARACTER_CARD_ID)
            userPreferencesManager.saveAiAvatarForCharacterCard(DEFAULT_CHARACTER_CARD_ID, "file:///android_asset/operit.png")
        }

        tagManager.initializeSystemTags()
    }

    suspend fun resetDefaultCharacterCard() {
        dataStore.edit { preferences ->
            setupDefaultCharacterCard(preferences, DEFAULT_CHARACTER_CARD_ID)
        }
        userPreferencesManager.saveAiAvatarForCharacterCard(DEFAULT_CHARACTER_CARD_ID, "file:///android_asset/operit.png")
    }

    private fun setupDefaultCharacterCard(preferences: MutablePreferences, id: String) {
        val nameKey = stringPreferencesKey("character_card_${id}_name")
        val descriptionKey = stringPreferencesKey("character_card_${id}_description")
        val characterSettingKey = stringPreferencesKey("character_card_${id}_character_setting")
        val openingStatementKey = stringPreferencesKey("character_card_${id}_opening_statement")
        val otherContentKey = stringPreferencesKey("character_card_${id}_other_content")
        val attachedTagIdsKey = stringSetPreferencesKey("character_card_${id}_attached_tag_ids")
        val advancedCustomPromptKey = stringPreferencesKey("character_card_${id}_advanced_custom_prompt")
        val marksKey = stringPreferencesKey("character_card_${id}_marks")
        val isDefaultKey = booleanPreferencesKey("character_card_${id}_is_default")
        val createdAtKey = longPreferencesKey("character_card_${id}_created_at")
        val updatedAtKey = longPreferencesKey("character_card_${id}_updated_at")

        preferences[nameKey] = DEFAULT_CHARACTER_NAME
        preferences[descriptionKey] = CharacterCardBilingualData.getDefaultDescription(context)
        preferences[characterSettingKey] = CharacterCardBilingualData.getDefaultCharacterSetting(context)
        preferences[openingStatementKey] = ""
        preferences[otherContentKey] = CharacterCardBilingualData.getDefaultOtherContent(context)
        preferences[attachedTagIdsKey] = setOf<String>()
        preferences[advancedCustomPromptKey] = ""
        preferences[marksKey] = ""
        preferences[isDefaultKey] = true
        preferences[createdAtKey] = System.currentTimeMillis()
        preferences[updatedAtKey] = System.currentTimeMillis()
    }

    suspend fun getAllCharacterCards(): List<CharacterCard> {
        val cardIds = characterCardListFlow.first()
        return cardIds.mapNotNull { id ->
            try {
                getCharacterCardFlow(id).first()
            } catch (e: Exception) {
                null
            }
        }
    }

    data class CharacterCardsBackupFile(
        val schema: String = "operit_character_cards_backup_v1",
        val version: Int = 1,
        val exportedAt: Long = System.currentTimeMillis(),
        val characterCards: List<CharacterCard> = emptyList()
    )

    data class CharacterCardImportResult(
        val new: Int,
        val updated: Int,
        val skipped: Int
    ) {
        val total: Int
            get() = new + updated
    }

    suspend fun exportAllCharacterCardsToBackupFile(): String? {
        return try {
            val cards = getAllCharacterCards()
            val exportDir = OperitBackupDirs.characterCardsDir()
            val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
            val timestamp = dateFormat.format(Date())
            val exportFile = File(exportDir, "character_cards_backup_$timestamp.json")

            val gson = GsonBuilder().setPrettyPrinting().create()
            val wrapper = CharacterCardsBackupFile(characterCards = cards)
            exportFile.writeText(gson.toJson(wrapper))
            exportFile.absolutePath
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "exportrolebackupfailed", e)
            null
        }
    }

    suspend fun importAllCharacterCardsFromBackupContent(jsonContent: String): CharacterCardImportResult {
        if (jsonContent.isBlank()) {
            throw Exception(context.getString(R.string.charactercard_import_file_empty))
        }

        val gson = Gson()
        val root: JsonElement = try {
            JsonParser.parseString(jsonContent)
        } catch (e: Exception) {
            throw Exception(context.getString(R.string.charactercard_json_format_error, e.message ?: ""))
        }

        val cards: List<CharacterCard> = try {
            if (root.isJsonObject && root.asJsonObject.has("characterCards")) {
                val arr = root.asJsonObject.get("characterCards")
                gson.fromJson(arr, Array<CharacterCard>::class.java)?.toList() ?: emptyList()
            } else if (root.isJsonArray) {
                gson.fromJson(root, Array<CharacterCard>::class.java)?.toList() ?: emptyList()
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            throw Exception(context.getString(R.string.charactercard_parse_failed, e.message ?: ""))
        }

        if (cards.isEmpty()) {
            return CharacterCardImportResult(0, 0, 0)
        }

        var newCount = 0
        var updatedCount = 0
        var skippedCount = 0

        val existingIds = characterCardListFlow.first().toSet()

        for (card in cards) {
            if (card.id.isBlank() || card.name.isBlank()) {
                skippedCount++
                continue
            }

            val finalCard = if (card.id == DEFAULT_CHARACTER_CARD_ID) {
                card.copy(isDefault = true)
            } else {
                card.copy(isDefault = false)
            }

            if (existingIds.contains(finalCard.id)) {
                updatedCount++
            } else {
                newCount++
            }

            upsertCharacterCardWithId(finalCard)
        }

        return CharacterCardImportResult(newCount, updatedCount, skippedCount)
    }

    private suspend fun upsertCharacterCardWithId(card: CharacterCard) {
        dataStore.edit { preferences ->
            val id = card.id
            val currentList = preferences[CHARACTER_CARD_LIST]?.toMutableSet() ?: mutableSetOf(DEFAULT_CHARACTER_CARD_ID)
            if (!currentList.contains(id)) {
                currentList.add(id)
                preferences[CHARACTER_CARD_LIST] = currentList
            }

            preferences[stringPreferencesKey("character_card_${id}_name")] = card.name
            preferences[stringPreferencesKey("character_card_${id}_description")] = card.description
            preferences[stringPreferencesKey("character_card_${id}_character_setting")] = card.characterSetting
            preferences[stringPreferencesKey("character_card_${id}_opening_statement")] = card.openingStatement
            preferences[stringPreferencesKey("character_card_${id}_other_content")] = card.otherContent
            preferences[stringSetPreferencesKey("character_card_${id}_attached_tag_ids")] = card.attachedTagIds.toSet()
            preferences[stringPreferencesKey("character_card_${id}_advanced_custom_prompt")] = card.advancedCustomPrompt
            preferences[stringPreferencesKey("character_card_${id}_marks")] = card.marks
            preferences[booleanPreferencesKey("character_card_${id}_is_default")] = card.isDefault
            preferences[longPreferencesKey("character_card_${id}_created_at")] = card.createdAt
            preferences[longPreferencesKey("character_card_${id}_updated_at")] = card.updatedAt

            if (preferences[ACTIVE_CHARACTER_CARD_ID] == null) {
                preferences[ACTIVE_CHARACTER_CARD_ID] = DEFAULT_CHARACTER_CARD_ID
            }
        }

        if (card.id != DEFAULT_CHARACTER_CARD_ID) {
            if (!userPreferencesManager.hasCharacterCardTheme(card.id)) {
                createDefaultThemeForCharacterCard(card.id)
            }
        }
    }

    suspend fun findCharacterCardByName(name: String): CharacterCard? {
        val allCards = getAllCharacterCards()
        return allCards.find { it.name == name }
    }

    /**
     */
    suspend fun createCharacterCardFromTavernJson(jsonString: String): Result<String> {
        return try {
            val gson = Gson()
            val tavernCard = gson.fromJson(jsonString, TavernCharacterCard::class.java)

            if (tavernCard.data.name.isBlank()) {
                return Result.failure(Exception(context.getString(R.string.charactercard_name_empty)))
            }

            // --- New logic for Character Book ---
            var worldBookTagId: String? = null
            tavernCard.data.character_book?.let { book ->
                if (book.entries.isNotEmpty()) {
                    val worldBookContent = buildString {
                        book.entries.forEach { entry ->
                            if (entry.content.isNotBlank()) {
                                append("[${entry.name}]\n${entry.content}\n\n")
                            }
                        }
                    }.trim()

                    if (worldBookContent.isNotBlank()) {
                        worldBookTagId = tagManager.createOrReusePromptTag(
                            name = CharacterCardBilingualData.getWorldBookTagName(context, tavernCard.data.name),
                            description = CharacterCardBilingualData.getWorldBookTagDescription(context, tavernCard.data.name),
                            promptContent = worldBookContent,
                            tagType = TagType.FUNCTION
                        )
                    }
                }
            }

            val operitPayload = tavernCard.data.extensions?.operit
                ?.takeIf { it.schema == "operit_character_card_v1" }
                ?.character_card

            val characterCard = if (operitPayload != null) {
                CharacterCard(
                    id = "",
                    name = operitPayload.name,
                    description = operitPayload.description,
                    characterSetting = operitPayload.characterSetting,
                    openingStatement = operitPayload.openingStatement,
                    otherContent = operitPayload.otherContent,
                    attachedTagIds = operitPayload.attachedTagIds,
                    advancedCustomPrompt = operitPayload.advancedCustomPrompt,
                    marks = operitPayload.marks,
                    isDefault = false,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                convertTavernCardToCharacterCard(tavernCard)
            }

            val finalCard = worldBookTagId?.let {
                characterCard.copy(attachedTagIds = characterCard.attachedTagIds + it)
            } ?: characterCard

            val id = createCharacterCard(finalCard)
            Result.success(id)
        } catch (e: JsonSyntaxException) {
            Result.failure(Exception(context.getString(R.string.charactercard_json_format_error, e.message ?: "")))
        } catch (e: Exception) {
            Result.failure(Exception(context.getString(R.string.charactercard_parse_failed, e.message ?: "")))
        }
    }

    /**
     */
    suspend fun createCharacterCardFromTavernPng(inputStream: InputStream): Result<String> {
        return try {
            val jsonString = extractJsonFromPng(inputStream)
            createCharacterCardFromTavernJson(jsonString)
        } catch (e: Exception) {
            Result.failure(Exception(context.getString(R.string.charactercard_png_parse_failed, e.message ?: "")))
        }
    }

    suspend fun exportCharacterCardToTavernJson(characterCardId: String): Result<String> {
        return try {
            val card = getCharacterCard(characterCardId)
            val tagNames = card.attachedTagIds.mapNotNull { tagId ->
                runCatching { tagManager.getPromptTagFlow(tagId).first().name }.getOrNull()
            }

            val operitExt = OperitTavernExtension(
                character_card = OperitCharacterCardPayload(
                    name = card.name,
                    description = card.description,
                    characterSetting = card.characterSetting,
                    openingStatement = card.openingStatement,
                    otherContent = card.otherContent,
                    attachedTagIds = card.attachedTagIds,
                    advancedCustomPrompt = card.advancedCustomPrompt,
                    marks = card.marks
                )
            )

            val tavernCard = TavernCharacterCard(
                spec = "chara_card_v2",
                spec_version = "2.0",
                data = TavernCharacterData(
                    name = card.name,
                    description = card.description,
                    personality = "",
                    first_mes = card.openingStatement,
                    avatar = "",
                    mes_example = card.otherContent,
                    scenario = "",
                    creator_notes = card.marks,
                    system_prompt = card.characterSetting,
                    post_history_instructions = card.advancedCustomPrompt,
                    alternate_greetings = emptyList(),
                    tags = tagNames,
                    creator = "",
                    character_version = "",
                    extensions = TavernExtensions(operit = operitExt),
                    character_book = null
                )
            )

            val gson = Gson()
            Result.success(gson.toJson(tavernCard))
        } catch (e: Exception) {
            Result.failure(Exception(context.getString(R.string.charactercard_export_failed, e.message ?: "")))
        }
    }

    /**
     */
    private fun extractJsonFromPng(inputStream: InputStream): String {
        val bytes = inputStream.readBytes()

        if (bytes.size < 8 || !isPngHeader(bytes)) {
            throw Exception(context.getString(R.string.charactercard_invalid_png))
        }

        var offset = 8 // skipPNG

        while (offset < bytes.size - 12) { // correctsectionblock
            val chunkLength = readUInt32BigEndian(bytes, offset)
            offset += 4

            val chunkType = String(bytes.sliceArray(offset until offset + 4), Charsets.ISO_8859_1)
            offset += 4

            if (chunkType == "tEXt") {
                val chunkData = bytes.sliceArray(offset until offset + chunkLength.toInt())
                val textData = String(chunkData, Charsets.ISO_8859_1)

                val nullIndex = textData.indexOf('\u0000')
                if (nullIndex > 0) {
                    val keyword = textData.substring(0, nullIndex)
                    if (keyword == "chara") {
                        val base64Data = textData.substring(nullIndex + 1)
                        return decodeBase64ToJson(base64Data)
                    }
                }
            }

            offset += chunkLength.toInt() + 4
        }

        throw Exception(context.getString(R.string.charactercard_no_data_in_png))
    }

    /**
     */
    private fun isPngHeader(bytes: ByteArray): Boolean {
        val pngSignature = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        return bytes.size >= 8 && bytes.sliceArray(0..7).contentEquals(pngSignature)
    }

    /**
     */
    private fun readUInt32BigEndian(bytes: ByteArray, offset: Int): Long {
        return (((bytes[offset].toInt() and 0xFF) shl 24) or
               ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
               ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
               (bytes[offset + 3].toInt() and 0xFF)).toLong()
    }

    /**
     */
    private fun decodeBase64ToJson(base64Data: String): String {
        try {
            val decodedBytes = Base64.decode(base64Data, Base64.DEFAULT)
            return String(decodedBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            throw Exception(context.getString(R.string.charactercard_base64_decode_failed, e.message ?: ""))
        }
    }

    /**
     */
    private suspend fun convertTavernCardToCharacterCard(tavernCard: TavernCharacterCard): CharacterCard {
        val data = tavernCard.data

        val characterSetting = buildString {
            if (data.description.isNotBlank()) {
                append(CharacterCardBilingualData.getCharacterDescriptionLabel(context))
                append("\n${data.description}\n\n")
            }
            if (data.personality.isNotBlank()) {
                append(CharacterCardBilingualData.getPersonalityLabel(context))
                append("\n${data.personality}\n\n")
            }
            if (data.scenario.isNotBlank()) {
                append(CharacterCardBilingualData.getScenarioLabel(context))
                append("\n${data.scenario}\n\n")
            }
        }.trim()

        val otherContent = buildString {
            if (data.mes_example.isNotBlank()) {
                append(CharacterCardBilingualData.getDialogueExampleLabel(context))
                append("\n${data.mes_example}\n\n")
            }
            if (data.system_prompt.isNotBlank()) {
                append(CharacterCardBilingualData.getSystemPromptLabel(context))
                append("\n${data.system_prompt}\n\n")
            }
            if (data.post_history_instructions.isNotBlank()) {
                append(CharacterCardBilingualData.getPostHistoryInstructionsLabel(context))
                append("\n${data.post_history_instructions}\n\n")
            }

            if (data.alternate_greetings.isNotEmpty()) {
                append(CharacterCardBilingualData.getAlternateGreetingsLabel(context))
                data.alternate_greetings.forEachIndexed { index, greeting ->
                    append("${index + 1}. $greeting\n")
                }
                append("\n")
            }
        }.trim()

        val advancedCustomPrompt = buildString {


            data.extensions?.depth_prompt?.let { depthPrompt ->
                if (depthPrompt.prompt.isNotBlank()) {
                    append(CharacterCardBilingualData.getDepthPromptLabel(context))
                    append("\n${depthPrompt.prompt}\n\n")
                }
            }
        }.trim()

        val description = if (data.tags.isNotEmpty()) {
            CharacterCardBilingualData.getTagsLabel(context) + data.tags.take(5).joinToString(", ") +
            if (data.tags.size > 5) CharacterCardBilingualData.getEtAlLabel(context) + "${data.tags.size}" else ""
        } else ""

        val marks = buildString {
            append(CharacterCardBilingualData.getSourceLabel(context))
            if (data.creator.isNotBlank()) {
                append(CharacterCardBilingualData.getAuthorLabel(context))
                append("${data.creator}\n")
            }
            if (data.creator_notes.isNotBlank()) {
                append(CharacterCardBilingualData.getAuthorNotesLabel(context))
                append("${data.creator_notes}\n\n")
            }
            if (data.character_version.isNotBlank()) {
                append(CharacterCardBilingualData.getVersionLabel(context))
                append("${data.character_version}\n")
            }
            if (data.tags.isNotEmpty()) {
                append(CharacterCardBilingualData.getOriginalTagsLabel(context))
                append("${data.tags.joinToString(", ")}\n")
            }
            if (tavernCard.spec.isNotBlank()) {
                append(CharacterCardBilingualData.getFormatLabel(context))
                append("${tavernCard.spec}")
                if (tavernCard.spec_version.isNotBlank()) {
                    append(" v${tavernCard.spec_version}")
                }
                append("\n")
            }
        }.trim()

        return CharacterCard(
            id = "", // willincreateCharacterCardmediumdone
            name = data.name,
            description = description,
            characterSetting = characterSetting,
            openingStatement = data.first_mes, // fromfirst_mesgetonwhite
            otherContent = otherContent,
            attachedTagIds = emptyList(), // canwithbackaccording totagscreatetag
            advancedCustomPrompt = advancedCustomPrompt,
            marks = marks,
            isDefault = false,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
    }


    /**
     */
    private suspend fun switchToCharacterCardTheme(characterCardId: String) {
        try {
            if (userPreferencesManager.hasCharacterCardTheme(characterCardId)) {
                userPreferencesManager.switchToCharacterCardTheme(characterCardId)
                AppLogger.d("CharacterCardManager", "alreadytorole $characterCardId ")
            } else {
                AppLogger.d("CharacterCardManager", "role $characterCardId configuration，current")
            }
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "rolefailed", e)
        }
    }

    /**
     */
    suspend fun saveThemeForActiveCharacterCard() {
        try {
            val activeCardId = activeCharacterCardFlow.first().id
            userPreferencesManager.saveCurrentThemeToCharacterCard(activeCardId)
            AppLogger.d("CharacterCardManager", "alreadyforrole $activeCardId saveconfiguration")
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "forrolesavefailed", e)
        }
    }

    /**
     */
    suspend fun deleteThemeForCharacterCard(characterCardId: String) {
        try {
            userPreferencesManager.deleteCharacterCardTheme(characterCardId)
            AppLogger.d("CharacterCardManager", "alreadydeleterole $characterCardId configuration")
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "deleteroleconfigurationfailed", e)
        }
    }

    /**
     */
    suspend fun hasThemeForCharacterCard(characterCardId: String): Boolean {
        return try {
            userPreferencesManager.hasCharacterCardTheme(characterCardId)
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "checkroleconfigurationfailed", e)
            false
        }
    }

    /**
     */
    private suspend fun switchToCharacterCardWaifuSettings(characterCardId: String) {
        try {
            waifuPreferences.switchToCharacterCardWaifuSettings(characterCardId)

            if (waifuPreferences.hasCharacterCardWaifuSettings(characterCardId)) {
                AppLogger.d("CharacterCardManager", "alreadytorole $characterCardId Waifumodeconfiguration")
            } else {
                AppLogger.d("CharacterCardManager", "role $characterCardId Waifumodeconfiguration，alreadyclearnullcurrentconfiguration")
            }
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "roleWaifumodeconfigurationfailed", e)
        }
    }

    /**
     */
    suspend fun saveWaifuSettingsForActiveCharacterCard() {
        try {
            val activeCardId = activeCharacterCardFlow.first().id
            waifuPreferences.saveCurrentWaifuSettingsToCharacterCard(activeCardId)
            AppLogger.d("CharacterCardManager", "alreadyforrole $activeCardId saveWaifumodeconfiguration")
        } catch (e: Exception) {
            AppLogger.e("CharacterCardManager", "forrolesaveWaifuconfigurationfailed", e)
        }
    }
}
