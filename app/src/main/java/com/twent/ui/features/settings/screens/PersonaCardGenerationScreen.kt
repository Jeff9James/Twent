package com.twent.ui.features.settings.screens

import android.annotation.SuppressLint
import com.twent.util.AppLogger
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twent.R
import com.twent.api.chat.EnhancedAIService
import com.twent.api.chat.llmprovider.AIService
import com.twent.core.tools.StringResultData
import com.twent.data.model.CharacterCard
import com.twent.data.model.FunctionType
import com.twent.data.model.PromptTag
import com.twent.data.model.ToolResult
import com.twent.data.preferences.CharacterCardManager
import com.twent.data.preferences.FunctionalConfigManager
import com.twent.data.preferences.PromptTagManager
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.PersonaCardChatHistoryManager
import com.twent.data.preferences.CharacterCardBilingualData
import com.twent.core.config.FunctionalPrompts
import com.twent.util.stream.Stream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

private object LocalCharacterToolExecutor {
    const val TOOL_NAME = "save_character_info"

    fun extractInvocations(raw: String): List<Pair<String, Map<String, String>>> {
        val list = mutableListOf<Pair<String, Map<String, String>>>()
        val toolRegex = Regex("(?s)<tool\\s+name=\"([^\"]+)\">([\\s\\S]*?)</tool>")
        val paramRegex = Regex("(?s)<param\\s+name=\"([^\"]+)\">([\\s\\S]*?)</param>")
        toolRegex.findAll(raw).forEach { m ->
            val name = m.groupValues.getOrNull(1)?.trim().orEmpty()
            val body = m.groupValues.getOrNull(2) ?: ""
            val params = mutableMapOf<String, String>()
            paramRegex.findAll(body).forEach { pm ->
                val pName = pm.groupValues.getOrNull(1)?.trim().orEmpty()
                val pVal = pm.groupValues.getOrNull(2)?.trim().orEmpty()
                params[pName] = pVal
            }
            list.add(name to params)
        }
        return list
    }

    suspend fun executeSaveCharacterInfo(
        context: android.content.Context,
        characterCardId: String,
        field: String,
        content: String
    ): ToolResult {
        return try {
            val manager = CharacterCardManager.getInstance(context)
            
            val currentCard = manager.getCharacterCard(characterCardId)
            if (currentCard == null) {
                return ToolResult(
                    toolName = TOOL_NAME,
                    success = false,
                    result = StringResultData(""),
                    error = context.getString(R.string.error_character_card_not_exist)
                )
            }
            
            val updatedCard = when (field) {
                "name" -> currentCard.copy(name = content)
                "description" -> currentCard.copy(description = content)
                "characterSetting" -> currentCard.copy(characterSetting = content)
                "openingStatement" -> currentCard.copy(openingStatement = content)
                "otherContent" -> currentCard.copy(otherContent = content)
                "advancedCustomPrompt" -> currentCard.copy(advancedCustomPrompt = content)
                "marks" -> currentCard.copy(marks = content)
                else -> {
                    return ToolResult(
                        toolName = TOOL_NAME,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.error_unsupported_field, field)
                    )
                }
            }
            
            withContext(Dispatchers.IO) { 
                manager.updateCharacterCard(updatedCard)
            }
            
            ToolResult(
                toolName = TOOL_NAME,
                success = true,
                result = StringResultData("ok"),
                error = null
            )
        } catch (e: Exception) {
            ToolResult(
                toolName = TOOL_NAME,
                success = false,
                result = StringResultData(""),
                error = e.message
            )
        }
    }
}

private data class CharacterChatMessage(
    val role: String, // "user" | "assistant"
    var content: String,
    val timestamp: Long = System.currentTimeMillis()
)

@SuppressLint("LocalContextGetResourceValueCall")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaCardGenerationScreen(
    onNavigateToSettings: () -> Unit = {},
    onNavigateToUserPreferences: () -> Unit = {},
    onNavigateToModelConfig: () -> Unit = {},
    onNavigateToModelPrompts: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val TAG = "CharacterCardGeneration"

    val characterAssistantIntro = remember {
        val locale = Locale.getDefault().language
        if (locale == "zh" || locale == "zh-CN" || locale == "zh-TW") {
            """
            ～insideyesyourolesmallassistant(｡･ω･｡)ﾉ♡ Iwillyoustartroleslowslowout～
            Iperjust：Iyou，againyouwantrolelarge，：
            - roleandlargeyes？
            - canoffkey？
            - long///want？
            - smallorcapability？
            - otherroleoffwantnotwant？

            nextIwillstepstepyouoffkeyissue，yousection～
            """.trimIndent()
        } else {
            """
            Hi there~ This is your character card assistant (｡･ω･｡)ﾉ♡ I\'ll help you create your unique character step by step~
            Let\'s take it step by step: first tell me your name, then tell me what kind of character you want, for example:
            - What should the character\'s name and identity be?
            - What are some cute personality keywords?
            - What kind of look/hairstyle/eye color/outfit do you want?
            - Any special settings or abilities?
            - Should we arrange some relationships with other characters?

            Next, I\'ll ask you some key questions step by step to help you fill in the details~
            """.trimIndent()
        }
    }

    val listState = rememberLazyListState()
    val chatMessages = remember { mutableStateListOf<CharacterChatMessage>() }
    var userInput by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }

    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val tagManager = remember { PromptTagManager.getInstance(context) }
    val chatHistoryManager = remember { PersonaCardChatHistoryManager.getInstance(context) }
    var allCharacterCards by remember { mutableStateOf(listOf<CharacterCard>()) }
    var allTags by remember { mutableStateOf(listOf<PromptTag>()) }
    var activeCardId by remember { mutableStateOf("") }
    var activeCard by remember { mutableStateOf<CharacterCard?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showMessageLimitWarning by remember { mutableStateOf(false) }
    var newCardName by remember { mutableStateOf("") }
    
    val MESSAGE_LIMIT = 40

    var editName by remember { mutableStateOf("") }
    var editDescription by remember { mutableStateOf("") }
    var editCharacterSetting by remember { mutableStateOf("") }
    var editOpeningStatement by remember { mutableStateOf("") }
    var editOtherContent by remember { mutableStateOf("") }
    var editAdvancedCustomPrompt by remember { mutableStateOf("") }
    var editMarks by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val initResult = withContext(Dispatchers.IO) {
            characterCardManager.initializeIfNeeded()
            val cards = characterCardManager.getAllCharacterCards()
            val tags = tagManager.getAllTags()

            var currentId = characterCardManager.activeCharacterCardIdFlow.first()

            if (characterCardManager.getCharacterCard(currentId) == null && cards.isNotEmpty()) {
                val firstCardId = cards.first().id
                characterCardManager.setActiveCharacterCard(firstCardId)
                currentId = firstCardId
            }

            Triple(cards, tags, currentId)
        }

        withContext(Dispatchers.Main) {
            allCharacterCards = initResult.first
            allTags = initResult.second
            activeCardId = initResult.third
        }
    }

    LaunchedEffect(activeCardId) {
        if (activeCardId.isBlank()) {
            activeCard = null
            editName = ""; editDescription = ""; editCharacterSetting = ""; editOpeningStatement = ""
            editOtherContent = ""; editAdvancedCustomPrompt = ""; editMarks = ""
            chatMessages.clear()
            chatMessages.add(CharacterChatMessage("assistant", context.getString(R.string.please_select_or_create_card)))
            return@LaunchedEffect
        }

        val loadResult = withContext(Dispatchers.IO) {
            val card = characterCardManager.getCharacterCard(activeCardId)
            val savedHistory = chatHistoryManager.loadChatHistory(activeCardId)
            Pair(card, savedHistory)
        }
        val cardResult = loadResult.first
        val savedHistory = loadResult.second

        withContext(Dispatchers.Main) {
            activeCard = cardResult

            cardResult?.let {
                editName = it.name
                editDescription = it.description
                editCharacterSetting = it.characterSetting
                editOpeningStatement = it.openingStatement
                editOtherContent = it.otherContent
                editAdvancedCustomPrompt = it.advancedCustomPrompt
                editMarks = it.marks
            } ?: run {
                editName = ""; editDescription = ""; editCharacterSetting = ""; editOpeningStatement = ""
                editOtherContent = ""; editAdvancedCustomPrompt = ""; editMarks = ""
            }

            chatMessages.clear()
            if (savedHistory.isNotEmpty()) {
                savedHistory.forEach { msg ->
                    chatMessages.add(CharacterChatMessage(msg.role, msg.content, msg.timestamp))
                }
            } else {
                chatMessages.add(CharacterChatMessage("assistant",
                    context.getString(R.string.persona_generation_welcome, 
                    cardResult?.name ?: context.getString(R.string.new_character))
                ))
            }
        }
    }

    fun refreshData() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                characterCardManager.initializeIfNeeded()
                val cards = characterCardManager.getAllCharacterCards()
                var id = characterCardManager.activeCharacterCardIdFlow.first()

                if (characterCardManager.getCharacterCard(id) == null && cards.isNotEmpty()) {
                    val firstCardId = cards.first().id
                    characterCardManager.setActiveCharacterCard(firstCardId)
                    id = firstCardId
                }

                Triple(cards, id, characterCardManager.getCharacterCard(id))
            }

            withContext(Dispatchers.Main) {
                allCharacterCards = result.first
                activeCardId = result.second
                activeCard = result.third

                activeCard?.let { card ->
                    editName = card.name
                    editDescription = card.description
                    editCharacterSetting = card.characterSetting
                    editOpeningStatement = card.openingStatement
                    editOtherContent = card.otherContent
                    editAdvancedCustomPrompt = card.advancedCustomPrompt
                    editMarks = card.marks
                }
            }
        }
    }

    fun buildSystemPrompt(): String {
        val useEnglish = !Locale.getDefault().language.lowercase().startsWith("zh")
        return FunctionalPrompts.personaCardGenerationSystemPrompt(useEnglish)
    }
    
    fun isCharacterCardComplete(): Boolean {
        return activeCard?.let { card ->
            listOf(
                card.name,
                card.description, 
                card.characterSetting,
                card.openingStatement,
                card.otherContent,
                card.advancedCustomPrompt,
                card.marks
            ).all { it.isNotBlank() }
        } ?: false
    }

    suspend fun requestFromDefaultService(
        prompt: String,
        historyPairs: List<Pair<String, String>>,
        systemPrompt: String? = null
    ): Pair<Stream<String>, AIService> = withContext(Dispatchers.IO) {
        val aiService = EnhancedAIService
            .getInstance(context)
            .getAIServiceForFunction(FunctionType.CHAT)
        val functionalConfigManager = FunctionalConfigManager(context)
        functionalConfigManager.initializeIfNeeded()

        val fullHistory = mutableListOf<Pair<String, String>>()
        if (systemPrompt != null) {
            fullHistory.add("system" to systemPrompt)
        }
        fullHistory.addAll(historyPairs)

        val stream = aiService.sendMessage(
            context = context,
            message = prompt,
            chatHistory = fullHistory
        )
        Pair(stream, aiService)
    }

    suspend fun processToolInvocations(rawContent: String, assistantIndex: Int) {
        try {
            val invList = LocalCharacterToolExecutor.extractInvocations(rawContent)
            if (invList.isEmpty()) return

            AppLogger.d(TAG, "Found ${invList.size} tool invocation(s).")
            invList.forEach { (name, params) ->
                AppLogger.d(TAG, "Tool invocation: name='$name', params=$params")

                if (name != LocalCharacterToolExecutor.TOOL_NAME) {
                    AppLogger.w(TAG, "Skipping unknown tool: '$name'")
                    return@forEach
                }
                val field = params["field"].orEmpty().trim()
                val content = params["content"].orEmpty().trim()
                val cardId = activeCardId

                if (field.isBlank() || content.isBlank()) {
                    AppLogger.w(TAG, "Skipping tool call with blank field or content.")
                    return@forEach
                }

                val result = LocalCharacterToolExecutor.executeSaveCharacterInfo(context, cardId, field, content)
                if (result.success) {
                    AppLogger.d(TAG, "Tool '$name' executed successfully for field '$field'.")
                } else {
                    AppLogger.e(TAG, "Tool '$name' execution failed for field '$field': ${result.error}")
                }

                // refreshdata
                withContext(Dispatchers.Main) {
                    refreshData()
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Local tool processing failed: ${e.message}", e)
        }
    }

    // savechathistory
    fun saveChatHistory() {
        scope.launch {
            val cardId = activeCardId
            val chatSnapshot = withContext(Dispatchers.Main.immediate) {
                chatMessages.toList()
            }
            val messages = chatSnapshot.map { msg ->
                PersonaCardChatHistoryManager.ChatMessage(msg.role, msg.content, msg.timestamp)
            }
            withContext(Dispatchers.IO) {
                chatHistoryManager.saveChatHistory(cardId, messages)
            }
        }
    }

    fun sendMessage() {
        if (userInput.isBlank() || isGenerating) return
        
        if (chatMessages.size >= MESSAGE_LIMIT) {
            showMessageLimitWarning = true
            return
        }
        
        val input = userInput
        userInput = ""

        scope.launch(Dispatchers.Main) {
            chatMessages.add(CharacterChatMessage("user", input))
            saveChatHistory() // saveusermessage
            isGenerating = true

            if (isCharacterCardComplete()) {
                chatMessages.add(CharacterChatMessage("assistant", context.getString(R.string.character_card_complete)))
                saveChatHistory() // savedonemessage
                isGenerating = false
                scope.launch { listState.animateScrollToItem(chatMessages.lastIndex) }
                return@launch
            }

            val systemPrompt = buildSystemPrompt()
            
            val historySnapshot = chatMessages.toList()
            val historyPairs = withContext(Dispatchers.Default) {
                historySnapshot.map { it.role to it.content }
            }

            val (stream, aiService) = requestFromDefaultService(input, historyPairs, systemPrompt)

            val generatingText = context.getString(R.string.generating)
            chatMessages.add(CharacterChatMessage("assistant", generatingText))
            val assistantIndex = chatMessages.lastIndex

            val toolTagRegex = Regex("(?s)\\s*<tool\\b[\\s\\S]*?</tool>\\s*")
            val toolResultRegex = Regex("(?s)\\s*<tool_result\\s+name=\"[^\"]+\"\\s+status=\"[^\"]+\"[^>]*>[\\s\\S]*?</tool_result>\\s*")
            val statusRegex = Regex("(?s)\\s*<status\\b[^>]*>[\\s\\S]*?</status>\\s*")

            val rawBuffer = StringBuilder()
            var firstChunkReceived = false

            try {
                withContext(Dispatchers.IO) {
                    stream.collect { chunk ->
                        rawBuffer.append(chunk)
                        withContext(Dispatchers.Main) {
                            if (!firstChunkReceived) {
                                firstChunkReceived = true
                                isGenerating = false
                            }
                            val sanitized = (chatMessages[assistantIndex].content.replace(generatingText, "") + chunk)
                                .replace(toolTagRegex, "")
                                .replace(toolResultRegex, "")
                                .replace(statusRegex, "")
                                .replace(Regex("(\\r?\\n){2,}"), "\n")
                            chatMessages[assistantIndex] = chatMessages[assistantIndex].copy(content = sanitized)
                            scope.launch { listState.animateScrollToItem(chatMessages.lastIndex) }
                        }
                    }
                }

                // Update token and request count statistics
                withContext(Dispatchers.IO) {
                    val apiPreferences = ApiPreferences.getInstance(context)
                    apiPreferences.updateTokensForProviderModel(
                        aiService.providerModel,
                        aiService.inputTokenCount,
                        aiService.outputTokenCount,
                        aiService.cachedInputTokenCount
                    )
                    apiPreferences.incrementRequestCountForProviderModel(aiService.providerModel)
                }

                withContext(Dispatchers.IO) {
                    processToolInvocations(rawBuffer.toString(), assistantIndex)
                }
                
                saveChatHistory()
            } catch (e: Exception) {
                chatMessages.add(
                    CharacterChatMessage(
                        role = "assistant",
                        content = context.getString(R.string.send_failed, e.message ?: "Unknown error")
                    )
                )
                saveChatHistory() // saveerrormessage
            } finally {
                isGenerating = false
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(windowInsets = WindowInsets(0, 0, 0, 0)) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.close() } }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = context.getString(R.string.close)
                            )
                        }
                    }

                    Text(context.getString(R.string.character_card_config), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                        OutlinedTextField(
                            value = activeCard?.name ?: context.getString(R.string.no_character_card),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(context.getString(R.string.current_character_card)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor()
                        )
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            allCharacterCards.forEach { card ->
                                DropdownMenuItem(
                                    text = { Text(card.name) },
                                    onClick = {
                                        expanded = false
                                        scope.launch {
                                            characterCardManager.setActiveCharacterCard(card.id)
                                            activeCardId = card.id // updateIDwithtriggerEffect
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(context.getString(R.string.create_new_character_card)) },
                                onClick = {
                                    expanded = false
                                    showCreateDialog = true
                                }
                            )
                        }
                    }

                    if (activeCard?.isDefault == false) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { showDeleteConfirm = true }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(context.getString(R.string.delete_current_character_card))
                            }
                        }
                    }

                    if (showCreateDialog) {
                        AlertDialog(
                            onDismissRequest = { showCreateDialog = false },
                            title = { Text(context.getString(R.string.new_character_card)) },
                            text = {
                                Column {
                                    OutlinedTextField(
                                        value = newCardName,
                                        onValueChange = { newCardName = it },
                                        singleLine = true,
                                        label = { Text(context.getString(R.string.character_card_name)) },
                                        placeholder = { Text(context.getString(R.string.character_card_name_example)) }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val name = newCardName.trim().ifBlank { context.getString(R.string.new_character) }
                                    showCreateDialog = false
                                    newCardName = ""
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            val newCard = CharacterCard(
                                                id = "",
                                                name = name,
                                                description = "",
                                                characterSetting = CharacterCardBilingualData.getDefaultCharacterSetting(context),
                                                otherContent = CharacterCardBilingualData.getDefaultOtherContent(context),
                                                attachedTagIds = emptyList(),
                                                advancedCustomPrompt = "",
                                                isDefault = false
                                            )
                                            val newId = characterCardManager.createCharacterCard(newCard)
                                            characterCardManager.setActiveCharacterCard(newId)
                                        }
                                        refreshData()
                                    }
                                }) { Text(context.getString(R.string.create)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { showCreateDialog = false }) { Text(context.getString(R.string.cancel)) }
                            }
                        )
                    }

                    if (showDeleteConfirm) {
                        AlertDialog(
                            onDismissRequest = { showDeleteConfirm = false },
                            title = { Text(context.getString(R.string.delete_character_card)) },
                            text = { Text(context.getString(R.string.confirm_delete_character_card)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    showDeleteConfirm = false
                                    scope.launch {
                                        activeCard?.let { card ->
                                            withContext(Dispatchers.IO) {
                                                characterCardManager.deleteCharacterCard(card.id)
                                            }
                                            refreshData()
                                        }
                                    }
                                }) { Text(context.getString(R.string.delete)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { showDeleteConfirm = false }) { Text(context.getString(R.string.cancel)) }
                            }
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(context.getString(R.string.current_character_card_content), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    
                    // rolename
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { newValue ->
                            editName = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(name = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.character_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 1
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // roledescription
                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { newValue ->
                            editDescription = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(description = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.character_description)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = editCharacterSetting,
                        onValueChange = { newValue ->
                            editCharacterSetting = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(characterSetting = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.character_setting)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = editOpeningStatement,
                        onValueChange = { newValue ->
                            editOpeningStatement = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(openingStatement = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.opening_statement)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // othercontent
                    OutlinedTextField(
                        value = editOtherContent,
                        onValueChange = { newValue ->
                            editOtherContent = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(otherContent = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.other_content)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = editAdvancedCustomPrompt,
                        onValueChange = { newValue ->
                            editAdvancedCustomPrompt = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(advancedCustomPrompt = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.advanced_custom_prompt)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6
                    )
                    
                    Spacer(Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = editMarks,
                        onValueChange = { newValue ->
                            editMarks = newValue
                            scope.launch {
                                activeCard?.let { card ->
                                    withContext(Dispatchers.IO) {
                                        characterCardManager.updateCharacterCard(card.copy(marks = newValue))
                                    }
                                }
                            }
                        },
                        label = { Text(context.getString(R.string.character_marks)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4
                    )
                }
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), 
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = context.getString(R.string.persona_card_generation_title), 
                    style = MaterialTheme.typography.titleMedium, 
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { showClearHistoryConfirm = true }) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = context.getString(R.string.clear_chat_history)
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { scope.launch { drawerState.open() } }) {
                    Text(activeCard?.name ?: context.getString(R.string.no_character_card))
                }
            }

            // chatlist
            val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
            LaunchedEffect(chatMessages.size) {
                if (chatMessages.isNotEmpty()) {
                    listState.animateScrollToItem(chatMessages.lastIndex)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                items(chatMessages) { msg ->
                    val isUser = msg.role == "user"
                    val bubbleContainer = if (isUser) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                    val bubbleTextColor = if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (!isUser) {
                            Card(colors = CardDefaults.cardColors(containerColor = bubbleContainer)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    SelectionContainer {
                                        Text(msg.content, color = bubbleTextColor)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        timeFormatter.format(Date(msg.timestamp)),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                        } else {
                            Spacer(Modifier.weight(1f))
                            Card(colors = CardDefaults.cardColors(containerColor = bubbleContainer)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    SelectionContainer {
                                        Text(msg.content, color = bubbleTextColor)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        timeFormatter.format(Date(msg.timestamp)),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                item { Spacer(Modifier.height(80.dp)) }
            }

            Surface(color = Color.Transparent) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = userInput,
                            onValueChange = { userInput = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            placeholder = { Text(if (isGenerating) context.getString(R.string.currently_generating) else context.getString(R.string.describe_character_hint)) },
                            enabled = !isGenerating && chatMessages.size < MESSAGE_LIMIT,
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                errorContainerColor = Color.Transparent
                            )
                        )
                        Text(
                            text = "${chatMessages.size}/$MESSAGE_LIMIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (chatMessages.size >= MESSAGE_LIMIT) 
                                MaterialTheme.colorScheme.error 
                            else 
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 12.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = { if (!isGenerating) sendMessage() },
                        enabled = !isGenerating && chatMessages.size < MESSAGE_LIMIT
                    ) {
                        Icon(
                            imageVector = if (isGenerating) Icons.Filled.HourglassBottom else Icons.Filled.Send,
                            contentDescription = if (isGenerating) context.getString(R.string.generating) else context.getString(R.string.send)
                        )
                    }
                }
            }
        }
    }
    
    if (showMessageLimitWarning) {
        AlertDialog(
            onDismissRequest = { showMessageLimitWarning = false },
            title = { Text(context.getString(R.string.message_limit_reached_title)) },
            text = { 
                Text(context.getString(R.string.message_limit_reached_message, MESSAGE_LIMIT))
            },
            confirmButton = {
                TextButton(onClick = {
                    showMessageLimitWarning = false
                    showClearHistoryConfirm = true
                }) { Text(context.getString(R.string.go_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showMessageLimitWarning = false }) { Text(context.getString(R.string.cancel)) }
            }
        )
    }
    
    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            title = { Text(context.getString(R.string.clear_chat_history)) },
            text = { Text(context.getString(R.string.confirm_clear_chat_history)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearHistoryConfirm = false
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            chatHistoryManager.clearChatHistory(activeCardId)
                        }
                        chatMessages.clear()
                        chatMessages.add(CharacterChatMessage("assistant",
                            context.getString(R.string.persona_generation_welcome, 
                            activeCard?.name ?: context.getString(R.string.new_character))
                        ))
                        saveChatHistory()
                    }
                }) { Text(context.getString(R.string.clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) { Text(context.getString(R.string.cancel)) }
            }
        )
    }
} 