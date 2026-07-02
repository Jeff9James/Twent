package com.twent.ui.floating

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.ChatMessage
import com.twent.data.model.InputProcessingState
import com.twent.data.model.PromptFunctionType
import com.twent.services.FloatingChatService
import com.twent.services.floating.FloatingWindowState
import com.twent.ui.floating.ui.ball.FloatingResultDisplay
// import com.twent.ui.floating.ui.ball.FloatingChatBallMode — deleted (pebble UI removed; BALL/VOICE_BALL now expand to the full window)
// import com.twent.ui.floating.ui.ball.FloatingVoiceBallMode — deleted with the in-app FULLSCREEN voice overlay (rendered as plain FloatingChatBallMode)
// import com.twent.ui.floating.ui.fullscreen.FloatingFullscreenMode — removed with the in-app FULLSCREEN voice overlay
import com.twent.ui.floating.ui.screenocr.FloatingScreenOcrMode
import com.twent.ui.floating.ui.window.screen.FloatingChatWindowMode
import com.twent.ui.floating.ui.window.components.DynamicIslandInputBar
import com.twent.ui.floating.ui.window.viewmodel.rememberFloatingChatWindowModeViewModel

/**
 *
 */
@Composable
fun FloatingChatWindow(
        messages: List<ChatMessage>,
        width: Dp,
        height: Dp,
        onClose: () -> Unit,
        onResize: (Dp, Dp) -> Unit,
        ballSize: Dp = 48.dp,
        windowScale: Float = 1.0f,
        onScaleChange: (Float) -> Unit = {},
        currentMode: FloatingMode = FloatingMode.WINDOW,
        previousMode: FloatingMode = FloatingMode.WINDOW,
        onModeChange: (FloatingMode) -> Unit = {},
        onMove: (Float, Float, Float) -> Unit = { _, _, _ -> },
        snapToEdge: (Boolean) -> Unit = { _ -> },
        isAtEdge: Boolean = false,
        screenWidth: Dp = 1080.dp,
        screenHeight: Dp = 2340.dp,
        currentX: Float = 0f,
        currentY: Float = 0f,
        saveWindowState: (() -> Unit)? = null,
        onSendMessage: ((String, PromptFunctionType) -> Unit)? = null,
        onCancelMessage: (() -> Unit)? = null,
        onAttachmentRequest: ((String) -> Unit)? = null,
        attachments: List<AttachmentInfo> = emptyList(),
        onRemoveAttachment: ((String) -> Unit)? = null,
        onInputFocusRequest: ((Boolean) -> Unit)? = null,
        chatService: FloatingChatService? = null,
        windowState: FloatingWindowState? = null,
        inputProcessingState: State<InputProcessingState> = mutableStateOf(InputProcessingState.Idle),
        // Dynamic Island cutout parameters
        cutoutWidthPx: Int = 0,
        cutoutCenterXPx: Int = 0,
        screenWidthPx: Int = 1080
) {
    val floatContext =
            rememberFloatContext(
                    messages = messages,
                    width = width,
                    height = height,
                    onClose = onClose,
                    onResize = onResize,
                    ballSize = ballSize,
                    windowScale = windowScale,
                    onScaleChange = onScaleChange,
                    currentMode = currentMode,
                    previousMode = previousMode,
                    onModeChange = onModeChange,
                    onMove = onMove,
                    snapToEdge = snapToEdge,
                    isAtEdge = isAtEdge,
                    screenWidth = screenWidth,
                    screenHeight = screenHeight,
                    currentX = currentX,
                    currentY = currentY,
                    saveWindowState = saveWindowState,
                    onSendMessage = onSendMessage,
                    onCancelMessage = onCancelMessage,
                    onAttachmentRequest = onAttachmentRequest,
                    attachments = attachments,
                    onRemoveAttachment = onRemoveAttachment,
                    onInputFocusRequest = onInputFocusRequest,
                    chatService = chatService,
                    windowState = windowState,
                    inputProcessingState = inputProcessingState
            )

    // LaunchedEffect(initialWindowScale) {
    //     floatContext.windowScale = initialWindowScale.coerceIn(0.5f, 1.0f)
    // }

    LaunchedEffect(floatContext.showInputDialog) {
        floatContext.onInputFocusRequest?.invoke(floatContext.showInputDialog)

        if (!floatContext.showInputDialog) {
            floatContext.userMessage = ""
        }
    }

    AnimatedContent(
        targetState = currentMode, // onlylisten currentMode，messageupdatewhentrigger
        transitionSpec = {
            val targetMode = targetState
            val initialMode = initialState

            val isToBall = targetMode == FloatingMode.BALL || targetMode == FloatingMode.VOICE_BALL
            val isFromBall = initialMode == FloatingMode.BALL || initialMode == FloatingMode.VOICE_BALL

            // FULLSCREEN mode has been removed — its overlay was the buggy "purple-pink
            // nightmare" AI agent the user replaced with the system-level voice agent
            // (home/power long-press). Any code path that still requests FULLSCREEN will
            // fall through to the WINDOW renderer below (no overlay is ever drawn).

            if (isToBall && !isFromBall) {
                (fadeIn(animationSpec = tween(350, delayMillis = 150, easing = FastOutSlowInEasing)) +
                 scaleIn(initialScale = 0.0f, animationSpec = tween(350, delayMillis = 150, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        fadeOut(animationSpec = tween(150)) +
                        scaleOut(targetScale = 0.0f, animationSpec = tween(150))
                    )
            } else if (isFromBall && !isToBall) {
                (fadeIn(animationSpec = tween(400, delayMillis = 100, easing = FastOutSlowInEasing)) +
                 scaleIn(initialScale = 0.0f, animationSpec = tween(400, delayMillis = 100, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        fadeOut(animationSpec = tween(100)) +
                        scaleOut(targetScale = 0.0f, animationSpec = tween(100))
                    )
            } else {
                fadeIn(animationSpec = tween(250, delayMillis = 100))
                    .togetherWith(fadeOut(animationSpec = tween(100)))
            }
        },
        label = "mode_transition"
    ) { mode -> // only currentMode，notyes context
        when (mode) {
            FloatingMode.WINDOW -> FloatingChatWindowMode(floatContext = floatContext)
            // BALL and VOICE_BALL used to render the pebble SiriBall. Both the ball
            // Composable (FloatingChatBallMode) and SiriBall.kt itself are now deleted.
            // Pebble minimize is gone — both modes expand to the full chat window.
            FloatingMode.BALL -> FloatingChatWindowMode(floatContext = floatContext)
            FloatingMode.VOICE_BALL -> FloatingChatWindowMode(floatContext = floatContext)
            // FULLSCREEN mode no longer renders — fall back to the WINDOW renderer so any
            // stale FULLSCREEN requests degrade gracefully instead of crashing.
            FloatingMode.FULLSCREEN -> FloatingChatWindowMode(floatContext = floatContext)
            FloatingMode.RESULT_DISPLAY -> FloatingResultDisplay(floatContext = floatContext)
            FloatingMode.SCREEN_OCR -> FloatingScreenOcrMode(floatContext = floatContext)
            FloatingMode.DYNAMIC_ISLAND -> {
                // Dynamic Island: compact pill input bar at the camera cutout
                DynamicIslandInputBar(
                    floatContext = floatContext,
                    viewModel = rememberFloatingChatWindowModeViewModel(floatContext),
                    cutoutWidthPx = cutoutWidthPx,
                    cutoutCenterXPx = cutoutCenterXPx,
                    screenWidthPx = screenWidthPx
                )
            }
        }
    }
}
