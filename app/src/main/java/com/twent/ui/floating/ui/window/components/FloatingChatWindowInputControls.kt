package com.twent.ui.floating.ui.window.components

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.twent.core.agent.UIAgentModeManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.api.chat.AIForegroundService
import com.twent.data.model.PromptFunctionType
import com.twent.ui.features.chat.components.AttachmentChip
import com.twent.ui.floating.FloatContext
import com.twent.ui.floating.FloatingMode
import com.twent.ui.floating.ui.window.viewmodel.FloatingChatWindowModeViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FloatingChatWindowInputControls(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    if (floatContext.showAttachmentPanel && !floatContext.showInputDialog) {
        AttachmentPanelOverlay(floatContext, viewModel)
    }
    if (!floatContext.showInputDialog && floatContext.onSendMessage != null) {
        BottomInputBar(floatContext, viewModel)
    }
}

@Composable
private fun BottomInputBar(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val hasContent = floatContext.userMessage.isNotBlank()
    var isInputFocused by remember { mutableStateOf(false) }
    
    val isProcessing = floatContext.chatService?.getChatCore()?.isLoading?.collectAsState()?.value ?: false
    
    LaunchedEffect(isInputFocused) {
        floatContext.onInputFocusRequest?.invoke(isInputFocused)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        if (floatContext.attachments.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(floatContext.attachments) { attachmentInfo ->
                    AttachmentChip(
                        attachmentInfo = attachmentInfo,
                        onInsert = {},
                        onRemove = { floatContext.onRemoveAttachment?.invoke(attachmentInfo.filePath) }
                    )
                }
            }
        }
        
        // UI Agent Mode toggle row
        val uiAgentEnabled by UIAgentModeManager.isEnabled.collectAsState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = uiAgentEnabled,
                onClick = { UIAgentModeManager.toggle() },
                label = { 
                    Text(
                        text = "UI Agent",
                        style = MaterialTheme.typography.labelSmall
                    ) 
                },
                leadingIcon = {
                    Icon(
                            imageVector = Icons.Default.TouchApp,
                        contentDescription = "UI Agent Mode",
                        modifier = Modifier.size(14.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = floatContext.userMessage,
                onValueChange = { floatContext.userMessage = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_input_hint),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focusState ->
                        isInputFocused = focusState.isFocused
                    },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                maxLines = 2,
                singleLine = false,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        when {
                            isProcessing -> {
                                floatContext.onCancelMessage?.invoke()
                            }
                            hasContent || floatContext.attachments.isNotEmpty() -> {
                                if (UIAgentModeManager.isEnabled.value) {
                                    // UI Agent mode - start automation
                                    val task = floatContext.userMessage
                                    viewModel.startUIAutomation(task)
                                    floatContext.userMessage = ""
                                    floatContext.showAttachmentPanel = false
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                } else {
                                    // Normal chat mode
                                    floatContext.onSendMessage?.invoke(
                                        floatContext.userMessage,
                                        PromptFunctionType.CHAT
                                    )
                                    floatContext.userMessage = ""
                                    floatContext.showAttachmentPanel = false
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            }
                        }
                    }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                shape = RoundedCornerShape(12.dp)
            )
            
            Spacer(modifier = Modifier.width(8.dp))
            
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (floatContext.showAttachmentPanel)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.surfaceVariant
                    )
                    .clickable { viewModel.toggleAttachmentPanel() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.floating_add_attachment),
                    tint = if (floatContext.showAttachmentPanel)
                        MaterialTheme.colorScheme.onPrimary
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            
            Spacer(modifier = Modifier.width(8.dp))
            
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isProcessing -> MaterialTheme.colorScheme.error
                            hasContent || floatContext.attachments.isNotEmpty() -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                    .clickable(
                        enabled = isProcessing || hasContent || floatContext.attachments.isNotEmpty()
                    ) {
                        when {
                            isProcessing -> {
                                // cancelcurrentmessageprocess
                                floatContext.onCancelMessage?.invoke()
                            }
                            else -> {
                                // sendmessage
                                floatContext.onSendMessage?.invoke(floatContext.userMessage, PromptFunctionType.CHAT)
                                floatContext.userMessage = ""
                                floatContext.showAttachmentPanel = false
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isProcessing) Icons.Default.Close else Icons.Default.Send,
                    contentDescription = if (isProcessing) stringResource(R.string.floating_cancel) else stringResource(R.string.floating_send),
                    tint = when {
                        isProcessing -> MaterialTheme.colorScheme.onError
                        hasContent || floatContext.attachments.isNotEmpty() -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@SuppressLint("SuspiciousIndentation")
@Composable
private fun AttachmentPanelOverlay(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    FloatingAttachmentPanel(
        visible = floatContext.showAttachmentPanel,
        onAttachScreenContent = {
            floatContext.coroutineScope.launch {
                floatContext.onAttachmentRequest?.invoke("screen_capture")
            delay(500)
                floatContext.showAttachmentPanel = false
            }
        },
        onAttachNotifications = {
            floatContext.coroutineScope.launch {
            floatContext.onAttachmentRequest?.invoke("notifications_capture")
            delay(500)
                floatContext.showAttachmentPanel = false
            }
        },
        onAttachLocation = {
            floatContext.coroutineScope.launch {
                floatContext.onAttachmentRequest?.invoke("location_capture")
            delay(500)
                floatContext.showAttachmentPanel = false
            }
        },
        onAttachScreenOcr = {
            floatContext.onModeChange(FloatingMode.SCREEN_OCR)
            floatContext.showAttachmentPanel = false
        },
        onDismiss = { floatContext.showAttachmentPanel = false }
    )
}

