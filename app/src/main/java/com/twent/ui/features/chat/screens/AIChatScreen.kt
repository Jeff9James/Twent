package com.twent.ui.features.chat.screens

import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import com.twent.util.AppLogger
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.twent.ui.components.CustomScaffold
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twent.R
import com.twent.core.tools.AIToolHandler
import com.twent.data.model.AITool
import com.twent.data.model.ApiProviderType
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.ToolParameter
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.UserPreferencesManager
import com.twent.ui.components.ErrorDialog
import com.twent.ui.features.chat.components.*
import com.twent.ui.features.chat.components.AndroidExportDialog
import com.twent.ui.features.chat.components.ExportCompleteDialog
import com.twent.ui.features.chat.components.ExportPlatformDialog
import com.twent.ui.features.chat.components.ExportProgressDialog
import com.twent.ui.features.chat.components.WindowsExportDialog
import com.twent.ui.features.chat.webview.workspace.WorkspaceScreen
import com.twent.ui.features.chat.webview.WorkspaceFileSelector
import com.twent.ui.features.chat.webview.computer.ComputerScreen
import com.twent.ui.features.chat.util.ConfigurationStateHolder
import com.twent.ui.features.chat.viewmodel.ChatViewModel
import com.twent.core.agent.UIAgentModeManager
import com.twent.ui.main.LocalTopBarActions
import com.twent.ui.main.components.LocalAppBarContentColor
import com.twent.ui.main.screens.GestureStateHolder
import com.twent.ui.main.SharedFileHandler
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import com.twent.data.preferences.CharacterCardManager
import com.twent.ui.main.components.LocalIsCurrentScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints


@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Preview(showBackground = true)
fun AIChatScreen(
        padding: PaddingValues = PaddingValues(),
        viewModel: ChatViewModel? = null,
        isFloatingMode: Boolean = false,
        onLoading: (Boolean) -> Unit = {},
        onError: (String) -> Unit = {},
        hasBackgroundImage: Boolean = false,
        onNavigateToTokenConfig: () -> Unit = {},
        onNavigateToSettings: () -> Unit = {},
        onNavigateToUserPreferences: () -> Unit = {},
        onNavigateToModelConfig: () -> Unit = {},
        onNavigateToModelPrompts: () -> Unit = {},
        onGestureConsumed: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colorScheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
// Correctly initialize ViewModel using the viewModel() composable function
val actualViewModel: ChatViewModel = viewModel ?: viewModel { ChatViewModel(context.applicationContext) }

    LaunchedEffect(colorScheme) { actualViewModel.setPermissionSystemColorScheme(colorScheme) }

    // Monitor shared files from external apps
    val sharedFiles by SharedFileHandler.sharedFiles.collectAsState()
    val sharedLinks by SharedFileHandler.sharedLinks.collectAsState()
    LaunchedEffect(sharedFiles) {
        sharedFiles?.let { uris ->
            if (uris.isNotEmpty()) {
                // Process the shared files
                actualViewModel.handleSharedFiles(uris)
                // Clear the shared files
                SharedFileHandler.clearSharedFiles()
            }
        }
    }

    LaunchedEffect(sharedLinks) {
        sharedLinks?.let { urls ->
            if (urls.isNotEmpty()) {
                actualViewModel.handleSharedLinks(urls)
                SharedFileHandler.clearSharedLinks()
            }
        }
    }

    val requestMicrophonePermissionLauncher =
            rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
            ) { isGranted ->
                if (isGranted) {
                    // This launcher is now used inside the ViewModel's permission check flow
                    // It's kept here because it's tied to the composable lifecycle.
                    // The actual logic is now triggered from within the ViewModel after the check.
                } else {
                    android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.microphone_permission_denied),
                                    android.widget.Toast.LENGTH_SHORT
                            )
                            .show()
                }
            }

    // Get background image state
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val useBackgroundImage by preferencesManager.useBackgroundImage.collectAsState(initial = false)
    val backgroundImageUri by preferencesManager.backgroundImageUri.collectAsState(initial = null)
    val chatHeaderTransparent by preferencesManager.chatHeaderTransparent.collectAsState(initial = false)
    val chatInputTransparent by preferencesManager.chatInputTransparent.collectAsState(initial = false)
    val chatHeaderHistoryIconColor by preferencesManager.chatHeaderHistoryIconColor.collectAsState(
            initial = null
    )
    val chatHeaderPipIconColor by preferencesManager.chatHeaderPipIconColor.collectAsState(initial = null)
    val chatHeaderOverlayMode by preferencesManager.chatHeaderOverlayMode.collectAsState(initial = false)
    val showInputProcessingStatus by preferencesManager.showInputProcessingStatus.collectAsState(initial = true)
    val hasBackgroundImage = useBackgroundImage && backgroundImageUri != null

    // Chat page wallpaper preferences
    val useChatPageWallpaper by preferencesManager.useChatPageWallpaper.collectAsState(initial = false)
    val chatPageWallpaperUri by preferencesManager.chatPageWallpaperUri.collectAsState(initial = null)
    val chatPageWallpaperOpacity by preferencesManager.chatPageWallpaperOpacity.collectAsState(initial = 0.3f)
    val hasChatPageWallpaper = useChatPageWallpaper && chatPageWallpaperUri != null

    // Collect chat style from preferences
    val chatStyleSetting by preferencesManager.chatStyle.collectAsState(initial = UserPreferencesManager.CHAT_STYLE_CURSOR)
    val chatStyle = remember(chatStyleSetting) {
        when (chatStyleSetting) {
            UserPreferencesManager.CHAT_STYLE_BUBBLE -> ChatStyle.BUBBLE
            else -> ChatStyle.CURSOR
        }
    }

    // Collect chat area horizontal padding from preferences
    val chatAreaHorizontalPadding by preferencesManager.chatAreaHorizontalPadding.collectAsState(initial = 16f)

    // PetDex pet state
    val petdexEnabled by preferencesManager.petdexEnabled.collectAsState(initial = false)
    val petdexPetSlug by preferencesManager.petdexPetSlug.collectAsState(initial = null)
    val petdexSpritesheetUrl by preferencesManager.petdexSpritesheetUrl.collectAsState(initial = null)
    val petdexPetDisplayName by preferencesManager.petdexPetDisplayName.collectAsState(initial = null)
    var showPetdexPicker by remember { mutableStateOf(false) }

    val editingMessageIndex = remember { mutableStateOf<Int?>(null) }
    val editingMessageContent = remember { mutableStateOf("") }

    // Collect state from ViewModel
    val apiKey by actualViewModel.apiKey.collectAsState()
    val apiEndpoint by actualViewModel.apiEndpoint.collectAsState()
    val modelName by actualViewModel.modelName.collectAsState()
    val apiProviderType by actualViewModel.apiProviderType.collectAsState()
    val isConfigured by actualViewModel.isConfigured.collectAsState()
    val chatHistory by actualViewModel.chatHistory.collectAsState()
    val userMessage by actualViewModel.userMessage.collectAsState()

    // Slash command autocomplete state.
    // The popup shows when the input text starts with "/" — same as before.
    // `slashSuggestions` keeps the original MutableState<List<Pair>> shape so
    // the call site still does `slashSuggestions.value` (changes here broke the
    // popup when I tried a non-State remember).
    val showSlashAutocomplete = remember(userMessage.text) {
        mutableStateOf(userMessage.text.startsWith("/"))
    }
    val slashSuggestionsRaw = remember(userMessage.text, showSlashAutocomplete.value) {
        mutableStateOf(
            if (showSlashAutocomplete.value) {
                actualViewModel.getSlashCommandSuggestions(userMessage.text)
            } else emptyList()
        )
    }
    // Pair form: (command, description). Used by ChatInputSection for rendering.
    // We keep the FULL list (with type) accessible as `slashSuggestionsRaw.value`
    // so the onSlashCommandSelected handler can decide SKILL vs BUILTIN behavior.
    val slashSuggestions = remember(slashSuggestionsRaw.value) {
        mutableStateOf(slashSuggestionsRaw.value.map { it.command to it.description })
    }
    // Update suggestions when show state changes
    LaunchedEffect(showSlashAutocomplete.value) {
        if (showSlashAutocomplete.value) {
            slashSuggestionsRaw.value = actualViewModel.getSlashCommandSuggestions(userMessage.text)
            slashSuggestions.value = slashSuggestionsRaw.value.map { it.command to it.description }
        }
    }

    val isLoading by actualViewModel.currentChatIsLoading.collectAsState()
    val errorMessage by actualViewModel.errorMessage.collectAsState()
    val inputProcessingState by actualViewModel.currentChatInputProcessingState.collectAsState()

    // ── On-the-fly Composio auth ────────────────────────────────────────────
    val composioAuthUrl by actualViewModel.composioAuthUrl.collectAsState()
    val composioAuthToolkit by actualViewModel.composioAuthToolkit.collectAsState()
    var showComposioAuthDialog by remember { mutableStateOf(false) }
    var composioAuthPending by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    // Auto-trigger auth flow when NeedsAuth state appears
    LaunchedEffect(inputProcessingState) {
        if (inputProcessingState is com.twent.data.model.InputProcessingState.NeedsAuth) {
            val toolkitSlug = (inputProcessingState as com.twent.data.model.InputProcessingState.NeedsAuth).toolkitSlug
            showComposioAuthDialog = true
            composioAuthPending = true
            actualViewModel.startComposioAuthFlow(toolkitSlug)
        }
    }

    // Open browser when auth URL is ready
    LaunchedEffect(composioAuthUrl) {
        val url = composioAuthUrl
        if (url != null && showComposioAuthDialog) {
            try {
                val customTabsIntent = androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                customTabsIntent.launchUrl(context, android.net.Uri.parse(url))
            } catch (_: Exception) {
                // Fallback to regular browser
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                context.startActivity(intent)
            }
        }
    }

    // Detect when user returns from browser auth (app resumes) and poll for connection
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && composioAuthPending) {
                composioAuthPending = false
                showComposioAuthDialog = false
                actualViewModel.completeComposioAuthFlow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val enableAiPlanning by actualViewModel.enableAiPlanning.collectAsState()
    val enableThinkingMode by actualViewModel.enableThinkingMode.collectAsState() // modestate
    val enableThinkingGuidance by
            actualViewModel.enableThinkingGuidance.collectAsState() // state
    val thinkingQualityLevel by actualViewModel.thinkingQualityLevel.collectAsState()
    val enableMemoryQuery by actualViewModel.enableMemoryQuery.collectAsState()
    val enableMaxContextMode by actualViewModel.enableMaxContextMode.collectAsState()
    val enableTools by actualViewModel.enableTools.collectAsState()
    val disableStreamOutput by actualViewModel.disableStreamOutput.collectAsState()
    val summaryTokenThreshold by actualViewModel.summaryTokenThreshold.collectAsState()
    val isAutoReadEnabled by actualViewModel.isAutoReadEnabled.collectAsState()
    val showChatHistorySelector by actualViewModel.showChatHistorySelector.collectAsState()
    val chatHistories by actualViewModel.chatHistories.collectAsState()
    val currentChatId by actualViewModel.currentChatId.collectAsState()
    val popupMessage by actualViewModel.popupMessage.collectAsState()
    val attachments by actualViewModel.attachments.collectAsState()

    // Live list of skills currently loaded in the active chat's brain.
    // Driven by TwAgentChatBrain.loadedSkillsFlow. The brain is per-chat,
    // so when currentChatId changes we get a new brain and re-collect.
    // Capture in a local val first — `by`-delegated properties can't be
    // smart-cast across a null check.
    val activeChatId = currentChatId
    val loadedSkillsFlow = remember(activeChatId) {
        val chatId = activeChatId
        if (chatId != null) {
            try {
                val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                    context, handler, chatId
                )

                brain.registerBrainTools(handler)

                brain.loadedSkillsFlow
            } catch (e: Exception) {
                android.util.Log.e("AIChatScreen", "Failed to get loaded skills flow", e)
                null
            }
        } else null
    }
    val loadedSkills by (loadedSkillsFlow?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList<com.twent.api.chat.brain.TwLoadedSkill>()) })
    val attachmentPanelState by actualViewModel.attachmentPanelState.collectAsState()
    val scrollToBottomEvent = actualViewModel.scrollToBottomEvent
    val shouldShowConfigDialog by actualViewModel.shouldShowConfigDialog.collectAsState()
    val isWorkspaceOpen by actualViewModel.isWorkspaceOpen.collectAsState()
    val showWorkspaceFileSelector by actualViewModel.showWorkspaceFileSelector.collectAsState()

    var showModelSuggestionDialog by remember { mutableStateOf(false) }

    var showMemoryFolderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(modelName) {
        if (modelName.isNotBlank() && modelName.contains("deepseek-r1-0528-qwen3-8b:free", ignoreCase = true)) {
            showModelSuggestionDialog = true
        }
    }

    if (showModelSuggestionDialog) {
        AlertDialog(
            onDismissRequest = { showModelSuggestionDialog = false },
            title = { Text(stringResource(R.string.model_suggestion_title)) },
            text = { Text(stringResource(R.string.model_suggestion_message)) },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        showModelSuggestionDialog = false
                        actualViewModel.updateApiKey(ApiPreferences.DEFAULT_API_KEY)
                        actualViewModel.updateApiEndpoint(ApiPreferences.DEFAULT_API_ENDPOINT)
                        actualViewModel.updateModelName(ApiPreferences.DEFAULT_MODEL_NAME)
                        actualViewModel.updateApiProviderType(ApiProviderType.DEEPSEEK)
                        actualViewModel.saveApiSettings()

                        ConfigurationStateHolder.hasConfirmedDefaultInSession = false
                        actualViewModel.showConfigurationScreen()

                    }) {
                        Text(stringResource(R.string.change_model))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showModelSuggestionDialog = false }) {
                    Text(stringResource(R.string.ignore))
                }
            }
        )
    }


    // addWebViewrefreshrelatedstate
    val webViewRefreshCounter by actualViewModel.webViewRefreshCounter.collectAsState()

    // Collect reply state
    val replyToMessage by actualViewModel.replyToMessage.collectAsState()

    // Floating window mode state
    val isFloatingMode by actualViewModel.isFloatingMode.collectAsState()
    val canDrawOverlays = remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    // UI state
    val scrollState = rememberScrollState()
    val historyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }



    LaunchedEffect(apiKey) {
        if (apiKey.isNotBlank()) {
            if (apiKey != ApiPreferences.DEFAULT_API_KEY) {
                ConfigurationStateHolder.hasConfirmedDefaultInSession = true
            }
        }
    }

    val backgroundColor =
            if (hasBackgroundImage || hasChatPageWallpaper) Color.Transparent else MaterialTheme.colorScheme.background
    val userMessageColor = MaterialTheme.colorScheme.primaryContainer
    val aiMessageColor = MaterialTheme.colorScheme.surface
    val userTextColor = MaterialTheme.colorScheme.onPrimaryContainer
    val aiTextColor = MaterialTheme.colorScheme.onSurface
    val systemMessageColor = MaterialTheme.colorScheme.surfaceVariant
    val systemTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val thinkingBackgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val thinkingTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    var autoScrollToBottom by remember { mutableStateOf(true) }
    val onAutoScrollToBottomChange = remember { { it: Boolean -> autoScrollToBottom = it } }

    LaunchedEffect(Unit) {
        scrollToBottomEvent.collect {
            if (autoScrollToBottom) {
                try {
                    scrollState.animateScrollTo(scrollState.maxValue)
                } catch (e: Exception) {
                }
            }
        }
    }

    LaunchedEffect(chatHistory.size, scrollState.maxValue) {
        if (autoScrollToBottom) {
            try {
                scrollState.animateScrollTo(scrollState.maxValue)
            } catch (e: Exception) {
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    errorMessage?.let { message ->
        ErrorDialog(errorMessage = message, onDismiss = { actualViewModel.dismissErrorDialog() })
    }

    val toastEvent by actualViewModel.toastEvent.collectAsState()

    toastEvent?.let { message ->
        LaunchedEffect(message) {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG)
                    .show()
            actualViewModel.clearToastEvent()
        }
    }

    // Save chat on app exit
    DisposableEffect(Unit) {
        onDispose {
            // This is handled by the ViewModel
        }
    }
    val hasDefaultConfig = apiKey.isNotBlank()

    val showConfig = shouldShowConfigDialog && !ConfigurationStateHolder.hasConfirmedDefaultInSession

    var chatScreenGestureConsumed by remember { mutableStateOf(false) }
    val onChatScreenGestureConsumedChange = remember {
        { it: Boolean -> chatScreenGestureConsumed = it }
    }

    var currentDrag by remember { mutableStateOf(0f) }
    val onCurrentDragChange = remember { { it: Float -> currentDrag = it } }
    var verticalDrag by remember { mutableStateOf(0f) }
    val onVerticalDragChange = remember { { it: Float -> verticalDrag = it } }
    val dragThreshold = 40f // andPhoneLayout

    val showWebView by actualViewModel.showWebView.collectAsState()
    val showAiComputer by actualViewModel.showAiComputer.collectAsState()
    var hasEverShownWebView by remember { mutableStateOf(false) }
    LaunchedEffect(showWebView) {
        if (showWebView) {
            hasEverShownWebView = true
        }
    }
    var hasEverShownAiComputer by remember { mutableStateOf(false) }
    LaunchedEffect(showAiComputer) {
        if (showAiComputer) {
            hasEverShownAiComputer = true
        }
    }
    val view = LocalView.current

    LaunchedEffect(chatScreenGestureConsumed, showWebView) {
        val finalGestureState = chatScreenGestureConsumed
        GestureStateHolder.isChatScreenGestureConsumed = finalGestureState
        onGestureConsumed(finalGestureState)
    }

    val fileChooserRequest by actualViewModel.uiStateDelegate.fileChooserRequest.collectAsState()
    val fileChooserLauncher =
            rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                // processfileselectresult
                actualViewModel.handleFileChooserResult(result.resultCode, result.data)
                actualViewModel.uiStateDelegate.clearFileChooserRequest()
            }

    LaunchedEffect(fileChooserRequest) {
        fileChooserRequest?.let { fileChooserLauncher.launch(it) }
    }

    val setTopBarActions = LocalTopBarActions.current
    val appBarContentColor = LocalAppBarContentColor.current
    val isCurrentScreen = LocalIsCurrentScreen.current


    LaunchedEffect(isCurrentScreen, showWebView, showAiComputer, appBarContentColor) {
        if (isCurrentScreen) {
            setTopBarActions {
                IconButton(
                        onClick = {
                            actualViewModel.onWorkspaceButtonClick()
                        }
                ) {
                    Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = stringResource(R.string.code_editor),
                            tint =
                            if (showWebView) MaterialTheme.colorScheme.primaryContainer
                            else appBarContentColor
                    )
                }
            }
        }
    }

    // exportrelatedstate
    var showExportPlatformDialog by remember { mutableStateOf(false) }
    var showAndroidExportDialog by remember { mutableStateOf(false) }
    var showWindowsExportDialog by remember { mutableStateOf(false) }
    var showExportProgressDialog by remember { mutableStateOf(false) }
    var showExportCompleteDialog by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf(0f) }
    var exportStatus by remember { mutableStateOf("") }
    var exportSuccess by remember { mutableStateOf(false) }
    var exportFilePath by remember { mutableStateOf<String?>(null) }
    var exportErrorMessage by remember { mutableStateOf<String?>(null) }
    var webContentDir by remember { mutableStateOf<File?>(null) }

    var bottomBarHeightPx by remember { mutableStateOf(0) }
    val inputSurfaceColor = when {
        chatInputTransparent -> colorScheme.surface.copy(alpha = 0f)
        hasBackgroundImage || hasChatPageWallpaper -> colorScheme.surface.copy(alpha = 0.85f)
        else -> colorScheme.surface
    }
    Box(modifier = Modifier.fillMaxSize()) {
        CustomScaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!showConfig) {
                        // ChatInputSection is back in the bottomBar to reserve space
                        Box(
                                modifier = Modifier.onGloballyPositioned {
                                    bottomBarHeightPx = it.size.height
                                }
                        ) {
                            ChatInputSection(
                                    actualViewModel = actualViewModel,
                                    userMessage = userMessage,
                                    onUserMessageChange = { actualViewModel.updateUserMessage(it) },
                                    onSendMessage = {
                                        // Check if UI Agent mode is enabled
                                        if (UIAgentModeManager.isEnabled.value) {
                                            val message = userMessage.text
                                            // Clear focus and hide keyboard
                                            focusManager.clearFocus()
                                            // Start UI automation
                                            actualViewModel.startUIAutomation(message)
                                            // Reset attachment panel state
                                            actualViewModel.resetAttachmentPanelState()
                                            // Auto scroll to bottom
                                            autoScrollToBottom = true
} else {
                                            // Normal chat mode — enable Twent AI Agent Brain for all AI Chat sends
                                            focusManager.clearFocus()
                                            actualViewModel.sendUserMessage(isTwentAgent = true)
                                            actualViewModel.resetAttachmentPanelState()
                                            autoScrollToBottom = true
                                        }
                                    },
                                    onCancelMessage = { actualViewModel.cancelCurrentMessage() },
                                    isLoading = isLoading,
                                    inputState = inputProcessingState,
                                    allowTextInputWhileProcessing = true,
                                    onAttachmentRequest = { filePath ->
                                        actualViewModel.handleAttachment(filePath)
                                    },
                                    attachments = attachments,
                                    onRemoveAttachment = { filePath ->
                                        actualViewModel.removeAttachment(filePath)
                                    },
                                    onInsertAttachment = { attachment: AttachmentInfo ->
                                        actualViewModel.insertAttachmentReference(attachment)
                                    },
                                    onTakePhoto = { uri ->
                                        actualViewModel.handleTakenPhoto(uri)
                                    },
                                    hasBackgroundImage = hasBackgroundImage,
                                    chatInputTransparent = chatInputTransparent,
                                    externalAttachmentPanelState = attachmentPanelState,
                                    onAttachmentPanelStateChange = { newState ->
                                        actualViewModel.updateAttachmentPanelState(newState)
                                    },
                                    showInputProcessingStatus = showInputProcessingStatus,
                                    enableTools = enableTools,
                                    replyToMessage = replyToMessage,
                                    onClearReply = { actualViewModel.clearReplyToMessage() },
                                    isWorkspaceOpen = isWorkspaceOpen,
                                    // Loaded skills chip row (visible indicator above the input)
                                    loadedSkills = loadedSkills,
                                    onUnloadSkill = { skillId ->
                                        val chatId = currentChatId
                                        if (chatId != null) {
                                            try {
                                                val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                                                val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                                                    context, handler, chatId
                                                )
                                                brain.removeLoadedSkill(skillId)
                                            } catch (e: Exception) {
                                                android.util.Log.e("AIChatScreen", "Unload failed", e)
                                            }
                                        }
                                    },
                                    // Slash command autocomplete
                                    showSlashAutocomplete = showSlashAutocomplete.value,
                                    slashSuggestions = slashSuggestions.value,
                                    onSlashCommandSelected = { command ->
                                        // Slash command selection now behaves the same way
                                        // for SKILLs and BUILTINs: replace the input text
                                        // with the command and let the user press send.
                                        // The slash command processor in sendUserMessage
                                        // loads the skill (or runs the builtin) on send,
                                        // so /brainstorm stays visible in the input box
                                        // until the user actually sends.
                                        actualViewModel.updateUserMessage(
                                            androidx.compose.ui.text.input.TextFieldValue(text = command)
                                        )
                                        showSlashAutocomplete.value = false
                                    }
                            )
                        }
                    }
                }
        ) { paddingValues ->
            if (showConfig) {
                ConfigurationScreen(
                        apiEndpoint = apiEndpoint,
                        apiKey = apiKey,
                        modelName = modelName,
                        onApiEndpointChange = { actualViewModel.updateApiEndpoint(it) },
                        onApiKeyChange = { actualViewModel.updateApiKey(it) },
                        onModelNameChange = { actualViewModel.updateModelName(it) },
                        onApiProviderTypeChange = { actualViewModel.updateApiProviderType(it) },
                        onSaveConfig = {
                            actualViewModel.saveApiSettings()
                            ConfigurationStateHolder.hasConfirmedDefaultInSession = true
                            actualViewModel.onConfigDialogConfirmed()
                        },
                        onError = { error -> actualViewModel.showErrorMessage(error) },
                        coroutineScope = coroutineScope,
                        onUseDefault = {
                            actualViewModel.useDefaultConfig()
                            ConfigurationStateHolder.hasConfirmedDefaultInSession = true
                            actualViewModel.onConfigDialogConfirmed()
                        },
                        isUsingDefault = true, // whenshowthiswhen，yesbecauseusingdefaultvalue
                        onNavigateToChat = {
                            actualViewModel.saveApiSettings()
                            ConfigurationStateHolder.hasConfirmedDefaultInSession = true
                            actualViewModel.onConfigDialogConfirmed()
                        },
                        onNavigateToTokenConfig = onNavigateToTokenConfig,
                        onNavigateToSettings = onNavigateToSettings,
                        onNavigateToModelConfig = onNavigateToModelConfig
                )
            } else {
                // The main content area is now a Box to allow overlaying.
                // It respects the padding from the Scaffold's bottomBar.
                Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                    Box(modifier = Modifier.weight(1f)) {
                        ChatScreenContent(
                                // modifier = Modifier.weight(1f), // This is no longer needed here
                                paddingValues =
                                        PaddingValues(), // Padding is already handled by the parent Box
                                actualViewModel = actualViewModel,
                                showChatHistorySelector = showChatHistorySelector,
                                chatHistory = chatHistory,
                                enableAiPlanning = enableAiPlanning,
                                isLoading = isLoading,
                                userMessageColor = userMessageColor,
                                aiMessageColor = aiMessageColor,
                                userTextColor = userTextColor,
                                aiTextColor = aiTextColor,
                                systemMessageColor = systemMessageColor,
                                systemTextColor = systemTextColor,
                                thinkingBackgroundColor = thinkingBackgroundColor,
                                thinkingTextColor = thinkingTextColor,
                                hasBackgroundImage = hasBackgroundImage,
                                editingMessageIndex = editingMessageIndex,
                                editingMessageContent = editingMessageContent,
                                chatScreenGestureConsumed = chatScreenGestureConsumed,
                                onChatScreenGestureConsumed = onChatScreenGestureConsumedChange,
                                currentDrag = currentDrag,
                                onCurrentDragChange = onCurrentDragChange,
                                verticalDrag = verticalDrag,
                                onVerticalDragChange = onVerticalDragChange,
                                dragThreshold = dragThreshold,
                                scrollState = scrollState,
                                autoScrollToBottom = autoScrollToBottom,
                                onAutoScrollToBottomChange = onAutoScrollToBottomChange,
                                coroutineScope = coroutineScope,
                                chatHistories = chatHistories,
                                currentChatId = currentChatId ?: "",
                                chatHeaderTransparent = chatHeaderTransparent,
                                chatHeaderHistoryIconColor = chatHeaderHistoryIconColor,
                                chatHeaderPipIconColor = chatHeaderPipIconColor,
                                chatHeaderOverlayMode = chatHeaderOverlayMode,
                                chatStyle = chatStyle, // Pass chat style
                                historyListState = historyListState,
                                onSwitchCharacter = { characterId ->
                                    coroutineScope.launch {
                                        characterCardManager.setActiveCharacterCard(characterId)
                                    }
                                },
                                chatAreaHorizontalPadding = chatAreaHorizontalPadding
                        )

                        ChatSettingsBar(
                                modifier = Modifier.align(Alignment.BottomEnd),
                                enableAiPlanning = enableAiPlanning,
                                onToggleAiPlanning = { actualViewModel.toggleAiPlanning() },
                                permissionLevel =
                                        actualViewModel.masterPermissionLevel
                                                .collectAsState()
                                                .value,
                                onTogglePermission = { actualViewModel.toggleMasterPermission() },
                                enableThinkingMode = enableThinkingMode,
                                onToggleThinkingMode = { actualViewModel.toggleThinkingMode() },
                                enableThinkingGuidance = enableThinkingGuidance,
                                onToggleThinkingGuidance = {
                                    actualViewModel.toggleThinkingGuidance()
                                },
                                thinkingQualityLevel = thinkingQualityLevel,
                                onThinkingQualityLevelChange = {
                                    actualViewModel.updateThinkingQualityLevel(it)
                                },
                                maxWindowSizeInK =
                                        actualViewModel.maxWindowSizeInK.collectAsState().value,
                                baseContextLengthInK =
                                        actualViewModel.baseContextLengthInK.collectAsState().value,
                                maxContextLengthInK =
                                        actualViewModel.maxContextLengthInK.collectAsState().value,
                                onContextLengthChange = {
                                    actualViewModel.updateContextLength(it)
                                },
                                enableMemoryQuery = enableMemoryQuery,
                                onToggleMemoryQuery = {
                                    actualViewModel.toggleMemoryQuery()
                                },
                                enableMaxContextMode = enableMaxContextMode,
                                onToggleEnableMaxContextMode = {
                                    actualViewModel.toggleEnableMaxContextMode()
                                },
                                summaryTokenThreshold = summaryTokenThreshold,
                                onSummaryTokenThresholdChange = {
                                    actualViewModel.updateSummaryTokenThreshold(it)
                                },
                                onNavigateToUserPreferences = onNavigateToUserPreferences,
                                onNavigateToModelConfig = onNavigateToModelConfig,
                                onNavigateToModelPrompts = onNavigateToModelPrompts,
                                isAutoReadEnabled = isAutoReadEnabled,
                                onToggleAutoRead = { actualViewModel.toggleAutoRead() },
                                enableTools = enableTools,
                                onToggleTools = { actualViewModel.toggleTools() },
                                disableStreamOutput = disableStreamOutput,
                                onToggleDisableStreamOutput = { actualViewModel.toggleDisableStreamOutput() },
                                onManualMemoryUpdate = { actualViewModel.manuallyUpdateMemory() },
                                onManualSummarizeConversation = { actualViewModel.manuallySummarizeConversation() },
                                // PetDex picker (paw button moved from floating overlay)
                                petdexEnabled = petdexEnabled,
                                petdexSpritesheetUrl = petdexSpritesheetUrl,
                                onPetdexPickerToggle = { showPetdexPicker = true }
                        )

                        // PetDex pet mascot overlay (position stays bottom-left)
                        if (petdexEnabled && petdexSpritesheetUrl != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 16.dp, bottom = 8.dp)
                            ) {
                                PetSprite(
                                    spritesheetUrl = petdexSpritesheetUrl!!,
                                    displaySize = 80,
                                    state = if (isLoading) "running" else "idle",
                                    frameDurationMs = 150,
                                    onPetTapped = { showPetdexPicker = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        val bottomPaddingForSelector = with(density) { bottomBarHeightPx.toDp() }
        AnimatedVisibility(
            visible = showWorkspaceFileSelector,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150))
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = 0.2f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { actualViewModel.hideWorkspaceFileSelector() }
                        )
                )
                WorkspaceFileSelector(
                    modifier = Modifier
                        .padding(bottom = bottomPaddingForSelector)
                        .animateEnterExit(
                            enter = slideInVertically(
                                animationSpec = tween(durationMillis = 240)
                            ) { it },
                            exit = slideOutVertically(
                                animationSpec = tween(durationMillis = 200)
                            ) { it }
                        ),
                    viewModel = actualViewModel,
                    onFileSelected = { filePath ->
                        val currentChat = actualViewModel.chatHistories.value.find { it.id == actualViewModel.currentChatId.value }
                        val workspacePath = currentChat?.workspace
                        val relativePath = if (workspacePath != null) {
                            File(filePath).relativeTo(File(workspacePath)).path
                        } else {
                            filePath
                        }
                        val currentText = userMessage.text
                        val newText = currentText.replaceAfterLast('@', "$relativePath ")
                        val newTextFieldValue = TextFieldValue(
                            text = newText,
                            selection = TextRange(newText.length)
                        )
                        actualViewModel.updateUserMessage(newTextFieldValue)
                        actualViewModel.hideWorkspaceFileSelector()
                    },
                    onShouldHide = {
                        actualViewModel.hideWorkspaceFileSelector()
                    },
                    backgroundColor = inputSurfaceColor
                )
            }
        }

        Layout(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(alpha = if (showWebView) 1f else 0f)
                .clipToBounds(),
            content = {
                // The content is composed unconditionally, keeping it "alive"
                val currentChat = chatHistories.find { it.id == currentChatId }
                if (hasEverShownWebView && currentChat != null) {
                    WorkspaceScreen(
                        actualViewModel = actualViewModel,
                        currentChat = currentChat,
                        isVisible = showWebView, // Pass visibility state
                        onExportClick = { workDir ->
                            webContentDir = workDir
                            AppLogger.d(
                                "AIChatScreen",
                                "currentlyexport: ${workDir.absolutePath}, chatID: $currentChatId"
                            )
                            showExportPlatformDialog = true
                        }
                    )
                }
            }
        ) { measurables, constraints ->
            if (measurables.isEmpty()) {
                layout(0, 0) {}
            } else {
                if (showWebView) {
                    val placeable = measurables.first().measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                } else {
                    layout(0, 0) {}
                }
            }
        }

        Layout(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(alpha = if (showAiComputer) 1f else 0f)
                .clipToBounds(),
            content = {
                // The content is composed unconditionally, keeping it "alive"
                if (hasEverShownAiComputer) {
                    ComputerScreen()
                }
            }
        ) { measurables, constraints ->
            if (measurables.isEmpty()) {
                layout(0, 0) {}
            } else {
                if (showAiComputer) {
                    val placeable = measurables.first().measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                } else {
                    val placeable = measurables.first().measure(Constraints.fixed(0, 0))
                    layout(0, 0) {
                        placeable.placeRelative(0, 0)
                    }
                }
            }
        }

        if (showExportPlatformDialog) {
            ExportPlatformDialog(
                    onDismiss = { showExportPlatformDialog = false },
                    onSelectAndroid = {
                        showExportPlatformDialog = false
                        showAndroidExportDialog = true
                    },
                    onSelectWindows = {
                        showExportPlatformDialog = false
                        showWindowsExportDialog = true
                    }
            )
        }

        if (showAndroidExportDialog && webContentDir != null) {
            AndroidExportDialog(
                    workDir = webContentDir!!,
                    onDismiss = { showAndroidExportDialog = false },
                    onExport = { packageName, appName, iconUri, versionName, versionCode ->
                        showAndroidExportDialog = false
                        showExportProgressDialog = true
                        exportProgress = 0f
                        exportStatus = context.getString(R.string.export_starting)

                        coroutineScope.launch {
                            exportAndroidApp(
                                    context = context,
                                    packageName = packageName,
                                    appName = appName,
                                    versionName = versionName,
                                    versionCode = versionCode,
                                    iconUri = iconUri,
                                    webContentDir = webContentDir!!,
                                    onProgress = { progress, status ->
                                        exportProgress = progress
                                        exportStatus = status
                                    },
                                    onComplete = { success, filePath, errorMessage ->
                                        showExportProgressDialog = false
                                        exportSuccess = success
                                        exportFilePath = filePath
                                        exportErrorMessage = errorMessage
                                        showExportCompleteDialog = true
                                    }
                            )
                        }
                    }
            )
        }

        if (showWindowsExportDialog && webContentDir != null) {
            WindowsExportDialog(
                    workDir = webContentDir!!,
                    onDismiss = { showWindowsExportDialog = false },
                    onExport = { appName, iconUri ->
                        showWindowsExportDialog = false
                        showExportProgressDialog = true
                        exportProgress = 0f
                        exportStatus = context.getString(R.string.export_starting)

                        coroutineScope.launch {
                            exportWindowsApp(
                                    context = context,
                                    appName = appName,
                                    iconUri = iconUri,
                                    webContentDir = webContentDir!!,
                                    onProgress = { progress, status ->
                                        exportProgress = progress
                                        exportStatus = status
                                    },
                                    onComplete = { success, filePath, errorMessage ->
                                        showExportProgressDialog = false
                                        exportSuccess = success
                                        exportFilePath = filePath
                                        exportErrorMessage = errorMessage
                                        showExportCompleteDialog = true
                                    }
                            )
                        }
                    }
            )
        }

        if (showExportProgressDialog) {
            ExportProgressDialog(
                    progress = exportProgress,
                    status = exportStatus,
                    onCancel = {
                        showExportProgressDialog = false
                    }
            )
        }

        if (showExportCompleteDialog) {
            ExportCompleteDialog(
                    success = exportSuccess,
                    filePath = exportFilePath,
                    errorMessage = exportErrorMessage,
                    onDismiss = { showExportCompleteDialog = false },
                    onOpenFile = { path ->
                        val tool = AITool(
                            name = "open_file",
                            parameters = listOf(ToolParameter("path", path))
                        )
                        AIToolHandler.getInstance(context).executeTool(tool)
                    }
            )
        }
    }

    // Show popup message dialog when needed
    popupMessage?.let { message ->
        AlertDialog(
                onDismissRequest = { actualViewModel.clearPopupMessage() },
                title = { Text(stringResource(R.string.dialog_title_prompt)) },
                text = { Text(message ?: "") },
                confirmButton = {
                    TextButton(onClick = { actualViewModel.clearPopupMessage() }) { Text(stringResource(R.string.ok)) }
                }
        )
    }

    // Check for overlay permission on resume
    LaunchedEffect(Unit) {
        canDrawOverlays.value = Settings.canDrawOverlays(context)

        // If floating mode is on but no permission, turn it off
        if (isFloatingMode && !canDrawOverlays.value) {
            actualViewModel.toggleFloatingMode()
            Toast.makeText(
                            context,
                            context.getString(R.string.floating_window_permission_denied),
                            Toast.LENGTH_SHORT
                    )
                    .show()
        }
    }

    MemoryFolderSelectionDialog(
        visible = showMemoryFolderDialog,
        onDismiss = { showMemoryFolderDialog = false },
        onConfirm = { selectedFolders ->
            actualViewModel.captureMemoryFolders(selectedFolders)
        }
    )

    // PetDex pet picker dialog
    if (showPetdexPicker) {
        PetdexPickerDialog(
            onDismiss = { showPetdexPicker = false },
            onPetSelected = { slug, displayName, spritesheetUrl ->
                coroutineScope.launch {
                    preferencesManager.savePetdexSettings(
                        enabled = true,
                        petSlug = slug,
                        spritesheetUrl = spritesheetUrl,
                        petDisplayName = displayName
                    )
                }
                showPetdexPicker = false
            },
            onPetDisabled = {
                coroutineScope.launch {
                    preferencesManager.savePetdexSettings(
                        enabled = false,
                        petSlug = null,
                        spritesheetUrl = null,
                        petDisplayName = null
                    )
                }
            },
            currentPetSlug = petdexPetSlug
        )
    }

    // ── Composio on-the-fly auth dialog ─────────────────────────────────────
    if (showComposioAuthDialog) {
        val toolkit = composioAuthToolkit ?: "this service"
        val displayName = toolkit.replaceFirstChar { it.uppercase() }
        AlertDialog(
            onDismissRequest = {
                showComposioAuthDialog = false
                composioAuthPending = false
                actualViewModel.cancelComposioAuthFlow()
            },
            title = {
                Text(stringResource(R.string.composio_auth_connect_title, displayName))
            },
            text = {
                Text(stringResource(R.string.composio_auth_connect_message, displayName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        // The LaunchedEffect(composioAuthUrl) will open the browser
                        // once the URL is generated. If it's already available, open now.
                        val url = composioAuthUrl
                        if (url != null) {
                            try {
                                val ct = androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                                ct.launchUrl(context, android.net.Uri.parse(url))
                            } catch (_: Exception) {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(url)
                                )
                                context.startActivity(intent)
                            }
                        }
                        // If URL not ready yet, LaunchedEffect(composioAuthUrl) handles it
                    },
                    enabled = composioAuthUrl != null
                ) {
                    Text(stringResource(R.string.composio_auth_connect_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showComposioAuthDialog = false
                        composioAuthPending = false
                        actualViewModel.cancelComposioAuthFlow()
                    }
                ) {
                    Text(stringResource(R.string.composio_auth_cancel_button))
                }
            }
        )
    }
}
