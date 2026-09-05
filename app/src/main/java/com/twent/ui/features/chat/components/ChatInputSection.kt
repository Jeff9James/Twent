package com.twent.ui.features.chat.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.InputProcessingState
import com.twent.data.model.ChatMessage
import com.twent.core.tools.ToolProgressBus
import com.twent.ui.common.animations.SimpleAnimatedVisibility
import com.twent.ui.features.chat.viewmodel.ChatViewModel
import com.twent.util.ChatUtils
import androidx.compose.ui.res.stringResource
import android.net.Uri
import kotlinx.coroutines.delay

@Composable
fun ChatInputSection(
    actualViewModel: ChatViewModel,
    userMessage: TextFieldValue,
    onUserMessageChange: (TextFieldValue) -> Unit,
    onSendMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    isLoading: Boolean,
    inputState: InputProcessingState = InputProcessingState.Idle,
    allowTextInputWhileProcessing: Boolean = false,
    onAttachmentRequest: (String) -> Unit = {},
    attachments: List<AttachmentInfo> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    onInsertAttachment: (AttachmentInfo) -> Unit = {},
    onTakePhoto: (Uri) -> Unit,
    hasBackgroundImage: Boolean = false,
    chatInputTransparent: Boolean = false,
    modifier: Modifier = Modifier,
    externalAttachmentPanelState: Boolean? = null,
    onAttachmentPanelStateChange: ((Boolean) -> Unit)? = null,
    showInputProcessingStatus: Boolean = true,
    enableTools: Boolean = true,
    replyToMessage: ChatMessage? = null, // timecomplexmessage
    onClearReply: (() -> Unit)? = null, // cleartimecomplexstatecallback
    isWorkspaceOpen: Boolean = false,
    showSlashAutocomplete: Boolean = false, // yesnoshowcommandautoall
    slashSuggestions: List<Pair<String, String>> = emptyList(), // suggestedlist (command, description)
    onSlashCommandSelected: (String) -> Unit = {}, // mediumcommand
    // ── Loaded skills chip row (visible indicator above the input) ──
    loadedSkills: List<com.twent.api.chat.brain.TwLoadedSkill> = emptyList(),
    onUnloadSkill: (String) -> Unit = {} // skillId → unload
) {
    val showTokenLimitDialog = remember { mutableStateOf(false) }
    val showFullscreenInput = remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (showTokenLimitDialog.value) {
        AlertDialog(
            onDismissRequest = { showTokenLimitDialog.value = false },
            title = { Text(context.getString(R.string.token_limit_warning)) },
            text = { Text(context.getString(R.string.token_limit_warning_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                        onSendMessage()
                    }
                ) { Text(context.getString(R.string.continue_send)) }
            },
            dismissButton = {
                TextButton(onClick = { showTokenLimitDialog.value = false }) {
                    Text(context.getString(R.string.cancel))
                }
            }
        )
    }
    val modernTextStyle = TextStyle(fontSize = 13.sp, lineHeight = 16.sp)
    val scope = rememberCoroutineScope()
    val inputFocusRequester = remember { FocusRequester() }

    // Rotating "try these" placeholder prompts — cycles through the example
    // prompts one after the other. The hint still auto-hides as soon as any
    // text is typed (standard TextField placeholder behavior).
    val rotatingPrompts = remember {
        context.resources.getStringArray(R.array.chat_input_rotating_prompts).toList()
            .ifEmpty { listOf(context.getString(R.string.chat_input_placeholder)) }
    }
    var currentPromptIndex by remember { mutableStateOf(0) }
    LaunchedEffect(rotatingPrompts) {
        while (rotatingPrompts.size > 1) {
            delay(4000)
            currentPromptIndex = (currentPromptIndex + 1) % rotatingPrompts.size
        }
    }
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    val toolProgressEvent by ToolProgressBus.progress.collectAsState()

    val isProcessing =
        isLoading ||
            inputState is InputProcessingState.Connecting ||
            inputState is InputProcessingState.ExecutingTool ||
            inputState is InputProcessingState.ToolProgress ||
            inputState is InputProcessingState.Processing ||
            inputState is InputProcessingState.ProcessingToolResult ||
            inputState is InputProcessingState.Summarizing ||
            inputState is InputProcessingState.Receiving

    // Token limit calculation
    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val maxTokens = (maxWindowSizeInK * 1024).toInt()
    val userMessageTokens = remember(userMessage.text) { ChatUtils.estimateTokenCount(userMessage.text) }

    val isOverTokenLimit =
        if (maxTokens > 0) {
            (userMessageTokens + currentWindowSize) > maxTokens
        } else {
            false
        }

    val canSendMessage = userMessage.text.isNotBlank() || attachments.isNotEmpty()
    val sendButtonEnabled =
        when {
            isProcessing -> true // Cancel button
            canSendMessage -> true // Send button is always enabled if there's content
            else -> false // Mic voice button removed — no action when input is empty
        }

    val (showAttachmentPanel, setShowAttachmentPanel) =
        androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(
                externalAttachmentPanelState ?: false
            )
        }

    androidx.compose.runtime.LaunchedEffect(externalAttachmentPanelState) {
        externalAttachmentPanelState?.let { setShowAttachmentPanel(it) }
    }

    androidx.compose.runtime.LaunchedEffect(showAttachmentPanel) {
        onAttachmentPanelStateChange?.invoke(showAttachmentPanel)
    }

    val surfaceColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
        hasBackgroundImage -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.surface
    }

    Surface(color = surfaceColor) {
        Column {
            // Reply preview section
            replyToMessage?.let { message ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = context.getString(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        
                        Spacer(modifier = Modifier.width(8.dp))
                        
                        val previewText = message.content
                            .replace(Regex("<[^>]*>"), "") // XMLtag
                            .trim()
                            .let { if (it.length > 50) it.take(50) + "..." else it }
                        Text(
                            text = "${stringResource(R.string.reply_message)}: $previewText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        
                        IconButton(
                            onClick = { onClearReply?.invoke() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = context.getString(R.string.cancel_reply),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Input processing indicator
            SimpleAnimatedVisibility(
                visible =
                    showInputProcessingStatus &&
                        inputState !is InputProcessingState.Idle &&
                        inputState !is InputProcessingState.Completed &&
                        inputState !is InputProcessingState.Error
            ) {
                val (progressColor, baseMessage) = when (inputState) {
                    is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.ExecutingTool -> MaterialTheme.colorScheme.secondary to context.getString(R.string.executing_tool, inputState.toolName)
                    is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                    is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                    is InputProcessingState.ProcessingToolResult -> MaterialTheme.colorScheme.tertiary.copy(
                        alpha = 0.8f
                    ) to context.getString(R.string.processing_tool_result, inputState.toolName)
                    is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                    else -> MaterialTheme.colorScheme.primary to ""
                }

                var message = baseMessage
                var progressValue = when (inputState) {
                    is InputProcessingState.Processing -> 0.3f
                    is InputProcessingState.Connecting -> 0.6f
                    is InputProcessingState.Summarizing -> 0.05f
                    is InputProcessingState.ToolProgress -> inputState.progress
                    else -> 1f
                }

                if (inputState is InputProcessingState.ExecutingTool) {
                    val event = toolProgressEvent
                    if (event != null && inputState.toolName.contains(event.toolName)) {
                        progressValue = event.progress
                        if (event.message.isNotBlank()) {
                            message = event.message
                        }
                    }
                }

                if (inputState is InputProcessingState.Summarizing) {
                    val event = toolProgressEvent
                    if (event != null && event.toolName == ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME) {
                        progressValue = event.progress
                        if (event.message.isNotBlank()) {
                            message = event.message
                        }
                    }
                }

                SimpleLinearProgressIndicator(
                    progress = progressValue,
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                )

                if (message.isNotBlank()) {
                    Row(
                        modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = 4.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color =
                            MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.8f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }


            // Attachment preview - show previews above the text input
            if (attachments.isNotEmpty()) {
                AttachmentPreview(
                    attachments = attachments,
                    onRemoveAttachment = onRemoveAttachment,
                    onInsertAttachment = onInsertAttachment,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }


            // ── Loaded skills chip row ─────────────────────────────────────
            // Persistent visible indicator: every skill currently in the
            // brain's loaded-skills list (loaded via /skill-name OR
            // auto-activated by keyword match) shows as a chip with its
            // name + an "×" to unload.
            if (loadedSkills.isNotEmpty()) {
                LoadedSkillsChipRow(
                    skills = loadedSkills,
                    onUnload = onUnloadSkill,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }


            // Slash Command Autocomplete UI
            if (showSlashAutocomplete && slashSuggestions.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // Banner: hint about what selecting a suggestion does
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.slash_autocomplete_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        slashSuggestions.take(6).forEach { (command, description) ->
                            // Skills get a star/badge so users know they auto-load on tap.
                            val isSkill = command.startsWith("/") &&
                                command.removePrefix("/").isNotBlank() &&
                                !isBuiltInCommand(command.removePrefix("/").substringBefore(" "))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSlashCommandSelected(command) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = command,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(0.4f)
                                )
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(0.5f)
                                )
                                // Small "SKILL" tag — indicates click auto-loads the skill
                                if (isSkill) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = "SKILL",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 8.dp)
                    .wrapContentHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {

                OutlinedTextField(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    placeholder = {
                        Crossfade(
                            targetState = rotatingPrompts[currentPromptIndex],
                            animationSpec = tween(durationMillis = 500),
                            label = "chatInputPlaceholder"
                        ) { prompt ->
                            key(prompt) {
                                MarqueeHintPlaceholder(
                                    prompt = prompt,
                                    textStyle = modernTextStyle,
                                    onSingleTap = { inputFocusRequester.requestFocus() },
                                    onDoubleTap = {
                                        onUserMessageChange(
                                            TextFieldValue(
                                                text = prompt,
                                                selection = TextRange(prompt.length)
                                            )
                                        )
                                        inputFocusRequester.requestFocus()
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .focusRequester(inputFocusRequester),
                    textStyle = modernTextStyle,
                    maxLines = 5,
                    minLines = 1,
                    singleLine = false,
                    keyboardOptions =
                    KeyboardOptions(imeAction = ImeAction.Default),
                    keyboardActions = KeyboardActions(),
                    colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedBorderColor =
                        MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor =
                        MaterialTheme.colorScheme.outline
                    ),
                    shape = RoundedCornerShape(16.dp),
                    trailingIcon = {
                        if (userMessage.text.contains("\n")) {
                            IconButton(onClick = { showFullscreenInput.value = true }) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = "Fullscreen input",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    enabled = !isProcessing || allowTextInputWhileProcessing
                )

                Spacer(modifier = Modifier.width(12.dp))

                val inputView = LocalView.current
                val attachmentInter = remember { MutableInteractionSource() }
                val sendInter = remember { MutableInteractionSource() }

                Box(
                    modifier =
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (showAttachmentPanel)
                                MaterialTheme.colorScheme
                                    .primary
                            else
                                MaterialTheme.colorScheme
                                    .surfaceVariant
                        )
                        .clickable(
                            interactionSource = attachmentInter,
                            indication = androidx.compose.material.ripple.rememberRipple(bounded = true),
                            role = Role.Button,
                            enabled = !isProcessing,
                            onClick = {
                                inputView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                setShowAttachmentPanel(
                                    !showAttachmentPanel
                                )
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = context.getString(R.string.add_attachment),
                        tint =
                        if (showAttachmentPanel)
                            MaterialTheme.colorScheme.onPrimary
                        else
                            MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Send / Cancel button (only shown when there's text/attachments to send
                // or a message is being processed). The Mic voice button has been removed —
                // its FULLSCREEN overlay was the "purple-pink nightmare" the user replaced
                // with the system-level voice agent (home/power long-press).
                if (isProcessing || canSendMessage) {
                    Spacer(modifier = Modifier.width(12.dp))

                    Box(
                        modifier =
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isProcessing ->
                                        MaterialTheme
                                            .colorScheme
                                            .error

                                    canSendMessage ->
                                        if (isOverTokenLimit)
                                            MaterialTheme.colorScheme.secondary // Warning color
                                        else
                                            MaterialTheme.colorScheme.primary

                                    else ->
                                        MaterialTheme
                                            .colorScheme
                                            .primary
                                }
                            )
                            .clickable(
                                interactionSource = sendInter,
                                indication = androidx.compose.material.ripple.rememberRipple(bounded = true),
                                role = Role.Button,
                                enabled = sendButtonEnabled,
                                onClick = {
                                    inputView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                    when {
                                        isProcessing ->
                                            onCancelMessage()

                                        canSendMessage -> {
                                            if (isOverTokenLimit) {
                                                showTokenLimitDialog.value = true
                                            } else {
                                                onSendMessage()
                                                setShowAttachmentPanel(
                                                    false
                                                )
                                            }
                                        }
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconTint =
                            when {
                                isProcessing -> MaterialTheme.colorScheme.onError
                                canSendMessage ->
                                    if (isOverTokenLimit)
                                        MaterialTheme.colorScheme.onSecondary
                                    else
                                        MaterialTheme.colorScheme.onPrimary

                                else -> MaterialTheme.colorScheme.onPrimary
                            }
                        Icon(
                            imageVector =
                            when {
                                isProcessing -> Icons.Default.Close
                                canSendMessage -> Icons.AutoMirrored.Filled.Send
                                // Unreachable: the entire Button is hidden when neither
                                // isProcessing nor canSendMessage (see `if (isProcessing
                                // || canSendMessage)` wrap above). The Mic icon was removed
                                // with the orange voice button; this fallback only exists to
                                // satisfy Kotlin's exhaustive `when` requirement.
                                else -> Icons.AutoMirrored.Filled.Send
                            },
                            contentDescription =
                            when {
                                isProcessing -> context.getString(R.string.cancel)
                                canSendMessage -> context.getString(R.string.send)
                                // Same unreachable fallback as imageVector above.
                                else -> context.getString(R.string.send)
                            },
                            tint = iconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Token limit warning
            if (isOverTokenLimit && canSendMessage) {
                Text(
                    text =
                    context.getString(R.string.token_limit_exceeded_message, userMessageTokens + currentWindowSize, maxTokens),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp)
                )
            }


            AttachmentSelectorPanel(
                visible = showAttachmentPanel,
                onAttachImage = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onAttachFile = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onTakePhoto = onTakePhoto,
                userQuery = userMessage.text,
                onDismiss = { setShowAttachmentPanel(false) }
            )

            if (showFullscreenInput.value) {
                FullscreenInputDialog(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    onDismiss = { showFullscreenInput.value = false },
                    onConfirm = { showFullscreenInput.value = false }
                )
            }

        }
    }
}

/**
 * Single-line marquee hint for the chat input placeholder.
 *
 * Long prompts scroll horizontally (auto-marquee) instead of wrapping and
 * occupying several lines. Short prompts that fit stay static.
 * Double-tapping the visible hint fills the input with that exact prompt.
 * Single taps explicitly re-focus the TextField (the tap detector consumes
 * the press, so focus must be requested manually).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MarqueeHintPlaceholder(
    prompt: String,
    textStyle: TextStyle,
    onSingleTap: () -> Unit,
    onDoubleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Text(
        text = prompt,
        style = textStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        modifier = modifier
            .fillMaxWidth()
            .basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 1200,
                repeatDelayMillis = 1200,
                velocity = 40.dp
            )
            .pointerInput(prompt) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { onDoubleTap() }
                )
            }
    )
}

@Composable
fun AttachmentChip(attachmentInfo: AttachmentInfo, onRemove: () -> Unit, onInsert: () -> Unit) {
    val context = LocalContext.current
    val isImage = attachmentInfo.mimeType.startsWith("image/")
    val icon: ImageVector = if (isImage) Icons.Default.Image else Icons.Default.Description

    Surface(
        modifier =
        Modifier
            .height(26.dp)
            .border(
                width = 1.dp,
                color =
                MaterialTheme.colorScheme.outline.copy(
                    alpha = 0.5f
                ),
                shape = RoundedCornerShape(13.dp)
            ),
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.width(4.dp))

            Text(
                text = attachmentInfo.fileName,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 80.dp)
            )

            Spacer(modifier = Modifier.width(2.dp))

            IconButton(onClick = onInsert, modifier = Modifier.size(14.dp)) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = context.getString(R.string.insert_attachment),
                    modifier = Modifier.size(10.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            IconButton(onClick = onRemove, modifier = Modifier.size(14.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = context.getString(R.string.remove_attachment),
                    modifier = Modifier.size(10.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Returns true if the slash command is a built-in (one of /help, /skills,
 * /snapshot, …) and not an installed skill. Used by the slash-autocomplete
 * UI to render a "SKILL" badge on user-installed skills so users know
 * tapping a skill suggestion auto-loads it for the session.
 */
private fun isBuiltInCommand(name: String): Boolean {
    val lower = name.lowercase()
    return lower in setOf(
        "help", "?", "skills", "skill",
        "snapshot", "rollback", "branch", "btw", "steer", "queue",
        "yolo", "fast", "reasoning", "loaded", "unload", "unload-skill",
        "remember", "recall", "forget", "insights",
        "persona", "personality", "active-skills"
    ) || lower.startsWith("persona ") || lower.startsWith("personality ")
}

/**
 * Persistent chip row showing every skill currently loaded in the brain.
 * Renders above the text input so the user always sees what skills are
 * active. Each chip has an "×" to unload.
 */
@Composable
private fun LoadedSkillsChipRow(
    skills: List<com.twent.api.chat.brain.TwLoadedSkill>,
    onUnload: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            // Tiny header
            Text(
                text = stringResource(R.string.loaded_skills_header),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                modifier = Modifier.padding(start = 2.dp, bottom = 4.dp)
            )
            // Chips flow horizontally with horizontal scroll
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(skills, key = { it.id }) { skill ->
                    LoadedSkillChip(
                        name = skill.displayName,
                        category = skill.category,
                        onUnload = { onUnload(skill.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadedSkillChip(
    name: String,
    category: String,
    onUnload: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primary,
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(2.dp))
            IconButton(
                onClick = onUnload,
                modifier = Modifier.size(18.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.unload_skill, name),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
