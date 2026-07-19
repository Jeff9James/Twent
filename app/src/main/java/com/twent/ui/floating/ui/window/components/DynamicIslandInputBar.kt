package com.twent.ui.floating.ui.window.components

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.data.model.PromptFunctionType
import com.twent.ui.common.animations.CyclingTypewriterPlaceholder
import com.twent.ui.floating.FloatContext
import com.twent.ui.floating.ui.window.viewmodel.FloatingChatWindowModeViewModel

/**
 * Dynamic Island-style input bar that wraps around the camera cutout.
 *
 * This component renders a compact pill-shaped input bar at the top of the screen,
 * positioned around the device's camera cutout (punch-hole / notch). It provides:
 * - A text input field for sending messages
 * - Send/cancel button
 * - Attachment button
 * - Expandable attachment panel
 * - Smooth expand/collapse animations
 *
 * @param floatContext The floating window context
 * @param viewModel The view model for chat window operations
 * @param cutoutWidthPx The width of the camera cutout in pixels (0 if no cutout)
 * @param cutoutCenterXPx The horizontal center of the cutout in screen pixels
 * @param screenWidthPx The total screen width in pixels
 */
@Composable
fun DynamicIslandInputBar(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    cutoutWidthPx: Int = 0,
    cutoutCenterXPx: Int = 0,
    screenWidthPx: Int = 1080
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val hasContent = floatContext.userMessage.isNotBlank()
    var isInputFocused by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }

    // Detect AI processing state
    val isProcessing = floatContext.chatService?.getChatCore()?.isLoading?.collectAsState()?.value ?: false

    // Notify service of focus changes
    LaunchedEffect(isInputFocused) {
        floatContext.onInputFocusRequest?.invoke(isInputFocused)
        if (isInputFocused) isExpanded = true
    }

    // Calculate dimensions
    val cutoutWidthDp = with(density) { cutoutWidthPx.toDp() }
    // Pill should be wider than cutout for aesthetic balance
    val pillWidthDp = if (cutoutWidthDp > 0.dp) {
        (cutoutWidthDp + 80.dp).coerceAtMost(280.dp)
    } else {
        260.dp
    }
    val pillHeight = if (isExpanded || hasContent || isProcessing) 48.dp else 36.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        // Pill container
        Box(
            modifier = Modifier
                .width(pillWidthDp)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                )
                .shadow(
                    elevation = 8.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = Color.Black.copy(alpha = 0.15f),
                    spotColor = Color.Black.copy(alpha = 0.25f)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                .border(
                    width = 2.dp,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFFFF8C00),  // orange
                            Color(0xFF4A90D9)   // blue
                        )
                    ),
                    shape = RoundedCornerShape(24.dp)
                )
                .pointerInput(Unit) {
                    detectDragGestures { _, _ ->
                        // Allow drag to reposition (future enhancement)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // AI processing indicator or attachment button
                if (isProcessing) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    // Attachment button (+)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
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
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // Text input field
                OutlinedTextField(
                    value = floatContext.userMessage,
                    onValueChange = { floatContext.userMessage = it },
                    placeholder = {
                        val notchPrompts = listOf(
                            "check my notifications for 𝕩/twitter",
                            "fill up this form on the screen",
                            "where is the search bar here?",
                            "what is this blog on screen about?"
                        )
                        CyclingTypewriterPlaceholder(
                            prompts = notchPrompts,
                            isActive = floatContext.userMessage.isEmpty() && !isProcessing,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(pillHeight)
                        .focusRequester(focusRequester)
                        .onFocusChanged { focusState ->
                            isInputFocused = focusState.isFocused
                        },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    maxLines = 1,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            when {
                                isProcessing -> {
                                    floatContext.onCancelMessage?.invoke()
                                }
                                hasContent || floatContext.attachments.isNotEmpty() -> {
                                    if (com.twent.core.agent.UIAgentModeManager.isEnabled.value) {
                                        val task = floatContext.userMessage
                                        viewModel.startUIAutomation(task)
                                        floatContext.userMessage = ""
                                        floatContext.showAttachmentPanel = false
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    } else {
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
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(20.dp)
                )

                // Send / Cancel button
                Box(
                    modifier = Modifier
                        .size(28.dp)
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
                                    floatContext.onCancelMessage?.invoke()
                                }
                                else -> {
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
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isProcessing) Icons.Default.Close else Icons.Default.Send,
                        contentDescription = if (isProcessing)
                            stringResource(R.string.floating_cancel)
                        else
                            stringResource(R.string.floating_send),
                        tint = when {
                            isProcessing -> MaterialTheme.colorScheme.onError
                            hasContent || floatContext.attachments.isNotEmpty() -> MaterialTheme.colorScheme.onPrimary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
