package com.twent.ui.features.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.data.model.AiReference
import com.twent.data.model.ChatMessage

import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material.icons.filled.AutoFixHigh

import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.alpha
import com.twent.ui.features.chat.components.style.cursor.CursorStyleChatMessage
import com.twent.ui.features.chat.components.style.bubble.BubbleStyleChatMessage
import com.twent.util.ChatMarkupRegex
import com.twent.util.WaifuMessageProcessor

/**
 */
private fun cleanXmlTags(content: String): String {
    return content
        .replace(ChatMarkupRegex.statusTag, "")
        .replace(ChatMarkupRegex.statusSelfClosingTag, "")
        .replace(ChatMarkupRegex.thinkTag, "")
        .replace(ChatMarkupRegex.thinkSelfClosingTag, "")
        .replace(ChatMarkupRegex.searchTag, "")
        .replace(ChatMarkupRegex.searchSelfClosingTag, "")
        .replace(ChatMarkupRegex.toolTag, "")
        .replace(ChatMarkupRegex.toolSelfClosingTag, "")
        .replace(ChatMarkupRegex.toolResultTag, "")
        .replace(ChatMarkupRegex.toolResultSelfClosingTag, "")
        .replace(ChatMarkupRegex.emotionTag, "")
        // .replace(Regex("<[^>]*>"), "")
        .trim()
}

enum class ChatStyle {
    CURSOR,
    BUBBLE
}

@Composable
fun ChatArea(
    chatHistory: List<ChatMessage>,
    scrollState: ScrollState,
    aiReferences: List<AiReference> = emptyList(),
    isLoading: Boolean,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    hasBackgroundImage: Boolean = false,
    modifier: Modifier = Modifier,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)? = null,
    onCopyMessage: ((ChatMessage) -> Unit)? = null,
    onDeleteMessage: ((Int) -> Unit)? = null,
    onDeleteMessagesFrom: ((Int) -> Unit)? = null,
    onRollbackToMessage: ((Int) -> Unit)? = null, // timetomessagecallback
    onSpeakMessage: ((String) -> Unit)? = null, // addcallbackparameters
    onAutoReadMessage: ((String) -> Unit)? = null, // addautocallbackparameters
    onReplyToMessage: ((ChatMessage) -> Unit)? = null, // addtimecomplexcallbackparameters
    onCreateBranch: ((Long) -> Unit)? = null, // addcreatebranchcallbackparameters
    onInsertSummary: ((Int, ChatMessage) -> Unit)? = null, // addendcallbackparameters
    messagesPerPage: Int = 10, // eachshowmessage
    topPadding: Dp = 0.dp,
    chatStyle: ChatStyle = ChatStyle.CURSOR, // newparameters，defaults toCURSOR
    isMultiSelectMode: Boolean = false, // yesnoplaceatmanymode
    selectedMessageIndices: Set<Int> = emptySet(), // alreadymediummessageset
    onToggleMultiSelectMode: ((Int?) -> Unit)? = null, // manymodecallback，canwantstartmediummessage
    onToggleMessageSelection: ((Int) -> Unit)? = null, // messagemediumstatecallback
    horizontalPadding: Dp = 16.dp // inneredge，cancustom
) {
    var currentDepth = remember(chatHistory) { mutableStateOf(1) }

    Column(modifier = modifier) {

        // Plan display removed

        Column(
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding)
                .verticalScroll(scrollState) // usingfromexternalscrollState
                .background(Color.Transparent)
                .padding(top = topPadding),
        ) {
            val lastMessage = chatHistory.lastOrNull()
            val showLoadingIndicator =
                isLoading && (lastMessage?.sender == "user" || (lastMessage?.sender == "ai" && lastMessage.content.isBlank()))
            val shouldHideLastAiMessage =
                showLoadingIndicator && chatStyle == ChatStyle.BUBBLE && lastMessage?.sender == "ai"

            val messagesCount = chatHistory.size
            val maxVisibleIndex = messagesCount - 1
            val minVisibleIndex =
                maxOf(0, maxVisibleIndex - currentDepth.value * messagesPerPage + 1)
            val hasMoreMessages = minVisibleIndex > 0

            if (hasMoreMessages) {
                Text(
                    text = stringResource(id = R.string.load_more_history),
                    modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { currentDepth.value += 1 }
                        .padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            // ── Q&A turn focus mode ──
            // Visible messages are grouped into user-question-led turns. In focus
            // mode only the current turn renders full messages; earlier turns
            // collapse to a uniform one-line Q/A preview (tap to expand, the
            // others collapse automatically) so long AI answers stay findable.
            val visibleIndices = remember(chatHistory, minVisibleIndex, messagesCount) {
                if (messagesCount <= minVisibleIndex) emptyList()
                else (minVisibleIndex until messagesCount).toList()
            }
            val turns = remember(chatHistory, minVisibleIndex, messagesCount) {
                buildChatTurns(chatHistory, visibleIndices)
            }
            var focusMode by rememberSaveable { mutableStateOf(true) }
            var expandedTurn by remember { mutableStateOf<Int?>(null) }
            val firstTimestamp = chatHistory.firstOrNull()?.timestamp
            LaunchedEffect(turns.size, focusMode, firstTimestamp) {
                if (focusMode) expandedTurn = turns.lastIndex.takeIf { turns.isNotEmpty() }
            }
            val safeExpandedTurn =
                if (expandedTurn != null && expandedTurn !in turns.indices) {
                    turns.lastIndex.takeIf { turns.isNotEmpty() }
                } else {
                    expandedTurn
                }
            val useFocusMode = focusMode && !isMultiSelectMode && turns.size > 1
            val showFocusToggle = !isMultiSelectMode && turns.size > 1

            if (showFocusToggle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { focusMode = !focusMode }) {
                        Text(
                            text = stringResource(
                                id = if (focusMode) R.string.chat_turn_show_all else R.string.chat_turn_focus
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            val turnItems: List<TurnListItem> = remember(
                chatHistory, minVisibleIndex, messagesCount, useFocusMode, safeExpandedTurn
            ) {
                if (!useFocusMode) {
                    visibleIndices.map { TurnListItem.Message(it) }
                } else {
                    buildList {
                        turns.forEachIndexed { turnIndex, turn ->
                            if (turnIndex == safeExpandedTurn) {
                                add(TurnListItem.ExpandedTurnHeader(turnIndex, turn))
                                turn.forEach { add(TurnListItem.Message(it)) }
                            } else {
                                add(TurnListItem.CollapsedTurn(turnIndex, turn))
                            }
                        }
                    }
                }
            }

            turnItems.forEach { item ->
                when (item) {
                    is TurnListItem.Message -> {
                val actualIndex = item.index
                val message = chatHistory[actualIndex]
                val isLastAiMessage = actualIndex == messagesCount - 1 && message.sender == "ai"
                val shouldHide = shouldHideLastAiMessage && isLastAiMessage

                key(message.timestamp) {
                    MessageItem(
                        index = actualIndex,
                        message = message,
                        userMessageColor = userMessageColor,
                        aiMessageColor = aiMessageColor,
                        userTextColor = userTextColor,
                        aiTextColor = aiTextColor,
                        systemMessageColor = systemMessageColor,
                        systemTextColor = systemTextColor,
                        thinkingBackgroundColor = thinkingBackgroundColor,
                        thinkingTextColor = thinkingTextColor,
                        onSelectMessageToEdit = onSelectMessageToEdit,
                        onCopyMessage = onCopyMessage,
                        onDeleteMessage = onDeleteMessage,
                        onDeleteMessagesFrom = onDeleteMessagesFrom,
                        onRollbackToMessage = onRollbackToMessage,
                        onSpeakMessage = onSpeakMessage, // callback
                        onReplyToMessage = onReplyToMessage, // timecomplexcallback
                        onCreateBranch = onCreateBranch, // createbranchcallback
                        onInsertSummary = onInsertSummary, // endcallback
                        chatStyle = chatStyle, // 
                        isHidden = shouldHide, // newparametershide
                        isMultiSelectMode = isMultiSelectMode, // manymodestate
                        isSelected = selectedMessageIndices.contains(actualIndex), // mediumstate
                        onToggleSelection = { onToggleMessageSelection?.invoke(actualIndex) }, // mediumcallback
                        onToggleMultiSelectMode = onToggleMultiSelectMode, // manymodecallback
                        messageIndex = actualIndex // message
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                    }
                    is TurnListItem.CollapsedTurn -> {
                        val turnMessages = item.indices.map { chatHistory[it] }
                        CollapsedTurnCard(
                            question = turnQuestion(turnMessages),
                            answerPreview = turnAnswerPreview(turnMessages),
                            messageCount = item.indices.size,
                            textColor = aiTextColor,
                            onExpand = { expandedTurn = item.turnIndex }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    is TurnListItem.ExpandedTurnHeader -> {
                        val turnMessages = item.indices.map { chatHistory[it] }
                        ExpandedTurnHeader(
                            question = turnQuestion(turnMessages),
                            messageCount = item.indices.size,
                            textColor = aiTextColor,
                            onCollapse = { expandedTurn = null }
                        )
                    }
                }
            }

            // Interactive clarify card — shown when the AI agent calls the
            // `clarify` tool to ask the user a question mid-response.
            ClarifyCard(textColor = aiTextColor)

            if (showLoadingIndicator) {
                when (chatStyle) {
                    ChatStyle.BUBBLE -> {
                        Column(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 0.dp)
                            .offset(y = (-24).dp)) {
                            Box(modifier = Modifier.padding(start = 16.dp)) {
                                LoadingDotsIndicator(aiTextColor)
                            }
                        }
                    }

                    ChatStyle.CURSOR -> {
                        Column(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 0.dp)) {
                            Box(modifier = Modifier.padding(start = 16.dp)) {
                                LoadingDotsIndicator(aiTextColor)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageItem(
    index: Int,
    message: ChatMessage,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)?,
    onCopyMessage: ((ChatMessage) -> Unit)?,
    onDeleteMessage: ((Int) -> Unit)?,
    onDeleteMessagesFrom: ((Int) -> Unit)?,
    onRollbackToMessage: ((Int) -> Unit)? = null, // timetomessagecallback
    onSpeakMessage: ((String) -> Unit)? = null, // addcallback
    onReplyToMessage: ((ChatMessage) -> Unit)? = null, // addtimecomplexcallback
    onCreateBranch: ((Long) -> Unit)? = null, // addcreatebranchcallback
    onInsertSummary: ((Int, ChatMessage) -> Unit)? = null, // addendcallback
    chatStyle: ChatStyle, // newparameters
    isHidden: Boolean = false, // newparametershide
    isMultiSelectMode: Boolean = false, // yesnoplaceatmanymode
    isSelected: Boolean = false, // yesnobymedium
    onToggleSelection: (() -> Unit)? = null, // mediumstatecallback
    onToggleMultiSelectMode: ((Int?) -> Unit)? = null, // manymodecallback，canwantstartmediummessage
    messageIndex: Int // message，used forintomanywhenautomedium
) {
    val context = LocalContext.current
    var showContextMenu by remember { mutableStateOf(false) }


    val isActionable = message.sender == "user" || message.sender == "ai"

    Box(
        modifier =
        Modifier
            .alpha(if (isHidden) 0f else 1f)
            .then(
                if (isSelected) {
                    Modifier.background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                } else Modifier
            )
            .combinedClickable(
                onClick = {
                    if (isMultiSelectMode && isActionable) {
                        onToggleSelection?.invoke()
                    }
                },
                onLongClick = { 
                    if (!isMultiSelectMode && isActionable) {
                        showContextMenu = true
                    }
                },
            ),
    ) {
        when (chatStyle) {
            ChatStyle.CURSOR -> {
                CursorStyleChatMessage(
                    message = message,
                    userMessageColor = userMessageColor,
                    aiMessageColor = aiMessageColor,
                    userTextColor = userTextColor,
                    aiTextColor = aiTextColor,
                    systemMessageColor = systemMessageColor,
                    systemTextColor = systemTextColor,
                    thinkingBackgroundColor = thinkingBackgroundColor,
                    thinkingTextColor = thinkingTextColor,
                    supportToolMarkup = true,
                    initialThinkingExpanded = true,
                    onDeleteMessage = onDeleteMessage,
                    index = index,
                    onEditSummary = { summaryMessage ->
                        onSelectMessageToEdit?.invoke(index, summaryMessage, "summary")
                    }
                )
            }

            ChatStyle.BUBBLE -> {
                BubbleStyleChatMessage(
                    message = message,
                    userMessageColor = userMessageColor,
                    aiMessageColor = aiMessageColor,
                    userTextColor = userTextColor,
                    aiTextColor = aiTextColor,
                    systemMessageColor = systemMessageColor,
                    systemTextColor = systemTextColor,
                    isHidden = isHidden
                )
            }
        }

        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false },
            modifier = Modifier
                .width(140.dp)
                .background(MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(6.dp)),
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            // copyoptions
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(id = R.string.copy_message),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    val clipboardManager =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val cleanContent = cleanXmlTags(message.content)
                    val clipData =
                        ClipData.newPlainText(
                            context.getString(R.string.chat_clipboard_label_message),
                            cleanContent
                        )
                    clipboardManager.setPrimaryClip(clipData)
                    Toast.makeText(context, context.getString(R.string.message_copied), Toast.LENGTH_SHORT).show()
                    onCopyMessage?.invoke(message)
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(id = R.string.copy_message),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )



            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.read_message),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    onSpeakMessage?.invoke(message.content)
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.read_message),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )

            if (message.sender == "user") {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(id = R.string.edit_and_resend),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onSelectMessageToEdit?.invoke(index, message, "user")
                        showContextMenu = false
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(id = R.string.edit_and_resend),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.height(36.dp)
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(id = R.string.rollback_to_here),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onRollbackToMessage?.invoke(index)
                        showContextMenu = false
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = stringResource(id = R.string.rollback_to_here),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.height(36.dp)
                )
            } else if (message.sender == "ai") {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(id = R.string.modify_memory),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onSelectMessageToEdit?.invoke(index, message, "ai")
                        showContextMenu = false
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AutoFixHigh,
                            contentDescription = stringResource(id = R.string.modify_memory),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.height(36.dp)
                )
            }

            // delete
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(id = R.string.delete),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    onDeleteMessage?.invoke(index)
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(id = R.string.delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )

            if (message.sender == "ai") {
                DropdownMenuItem(
                text = {
                        Text(
                            stringResource(R.string.reply_message),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                       )
                },
                onClick = {
                        onReplyToMessage?.invoke(message)
                        showContextMenu = false
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Reply,
                            contentDescription = stringResource(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.height(36.dp)
                )
            }

            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(id = R.string.insert_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    onInsertSummary?.invoke(index, message)
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Summarize,
                        contentDescription = stringResource(id = R.string.insert_summary),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )

            // createbranch
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(id = R.string.create_branch),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    onCreateBranch?.invoke(message.timestamp)
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.AccountTree,
                        contentDescription = stringResource(id = R.string.create_branch),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )

            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(id = R.string.multi_select),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp
                    )
                },
                onClick = {
                    onToggleMultiSelectMode?.invoke(messageIndex) // message
                    showContextMenu = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = stringResource(id = R.string.multi_select),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.height(36.dp)
            )
        }
    }
}



/**
 * One Q&A turn: a user question plus every message that follows it until the
 * next user message. Indices are positions in the full [chatHistory] list.
 */
private sealed interface TurnListItem {
    data class Message(val index: Int) : TurnListItem
    data class CollapsedTurn(val turnIndex: Int, val indices: List<Int>) : TurnListItem
    data class ExpandedTurnHeader(val turnIndex: Int, val indices: List<Int>) : TurnListItem
}

private fun buildChatTurns(
    chatHistory: List<ChatMessage>,
    visibleIndices: List<Int>
): List<List<Int>> {
    val turns = mutableListOf<MutableList<Int>>()
    var current = mutableListOf<Int>()
    for (index in visibleIndices) {
        if (chatHistory[index].sender == "user" && current.isNotEmpty()) {
            turns.add(current)
            current = mutableListOf()
        }
        current.add(index)
    }
    if (current.isNotEmpty()) turns.add(current)
    return turns
}

private fun turnPreviewText(content: String, maxLength: Int = 120): String {
    val clean = cleanXmlTags(content).replace(Regex("\\s+"), " ").trim()
    if (clean.length <= maxLength) return clean
    return clean.take(maxLength).trimEnd() + "…"
}

private fun turnQuestion(turnMessages: List<ChatMessage>): String {
    val question = turnMessages.firstOrNull { it.sender == "user" }?.content
        ?: turnMessages.firstOrNull()?.content.orEmpty()
    return turnPreviewText(question)
}

private fun turnAnswerPreview(turnMessages: List<ChatMessage>): String {
    val answer = turnMessages.firstOrNull { it.sender == "ai" }?.content.orEmpty()
    return turnPreviewText(answer)
}

@Composable
private fun CollapsedTurnCard(
    question: String,
    answerPreview: String,
    messageCount: Int,
    textColor: Color,
    onExpand: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = question.ifBlank { "…" },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (answerPreview.isNotBlank()) {
                    Text(
                        text = answerPreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(
                        id = R.string.chat_turn_message_count,
                        messageCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.45f)
                )
            }
            Icon(
                imageVector = Icons.Filled.ExpandMore,
                contentDescription = stringResource(id = R.string.expand),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ExpandedTurnHeader(
    question: String,
    messageCount: Int,
    textColor: Color,
    onCollapse: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCollapse)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = question.ifBlank { "…" },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(
                    id = R.string.chat_turn_message_count,
                    messageCount
                ),
                style = MaterialTheme.typography.labelSmall,
                color = textColor.copy(alpha = 0.45f)
            )
        }
        Icon(
            imageVector = Icons.Filled.ExpandLess,
            contentDescription = stringResource(id = R.string.collapse),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}


@Composable
private fun LoadingDotsIndicator(textColor: Color) {
    val infiniteTransition = rememberInfiniteTransition()

    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val jumpHeight = -5f
        val animationDelay = 160

        (0..2).forEach { index ->
            val offsetY by
            infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = jumpHeight,
                animationSpec =
                infiniteRepeatable(
                    animation =
                    keyframes {
                        durationMillis = 600
                        0f at 0
                        jumpHeight * 0.4f at 100
                        jumpHeight * 0.8f at 200
                        jumpHeight at 300
                        jumpHeight * 0.8f at 400
                        jumpHeight * 0.4f at 500
                        0f at 600
                    },
                    repeatMode = RepeatMode.Restart,
                    initialStartOffset = StartOffset(index * animationDelay),
                ),
                label = "",
            )

            Box(
                modifier =
                Modifier
                    .size(6.dp)
                    .offset(y = offsetY.dp)
                    .background(
                        color = textColor.copy(alpha = 0.6f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}
