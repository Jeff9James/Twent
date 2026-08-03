package com.twent.features.overlay

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The dynamic-island pill: a dark rounded notch at the top of the screen with
 * the user's prompt as text (real-time transcription), a paper-plane send
 * button, and — while the mic is live — an animated voice-sound bar row at the
 * bottom of the island. Also renders the finished-result summary.
 */
@Composable
fun DynamicIslandContent(
    state: OverlayUiState,
    voiceLevel: Float,
    onTextChanged: (String) -> Unit,
    onTextFocused: () -> Unit,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    MaterialTheme {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(PillBackground)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            when (state) {
                is OverlayUiState.Input -> InputColumn(state, voiceLevel, onTextChanged, onTextFocused, onSend)
                is OverlayUiState.FollowUp -> InputColumn(
                    OverlayUiState.Input(hint = state.hint, text = state.text, listening = false),
                    voiceLevel = 0f,
                    onTextChanged = onTextChanged,
                    onTextFocused = onTextFocused,
                    onSend = onSend,
                )
                is OverlayUiState.Result -> Text(
                    text = state.text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
                is OverlayUiState.Working, is OverlayUiState.Hidden -> Unit
            }
        }
    }
}

@Composable
private fun InputColumn(
    state: OverlayUiState.Input,
    voiceLevel: Float,
    onTextChanged: (String) -> Unit,
    onTextFocused: () -> Unit,
    onSend: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = state.text,
                onValueChange = onTextChanged,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focusState -> if (focusState.isFocused) onTextFocused() },
                maxLines = 3,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                cursorBrush = SolidColor(AccentBlue),
                decorationBox = { innerTextField ->
                    Box {
                        if (state.text.isEmpty()) {
                            Text(
                                text = state.hint,
                                color = HintGray,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            IconButton(
                onClick = { onSend(state.text) },
                enabled = state.text.isNotBlank(),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (state.text.isNotBlank()) AccentBlue else DisabledGray,
                )
            }
        }
        if (state.listening) {
            VoiceBars(level = voiceLevel, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Animated voice-sound bars (the "voice-sound animation at the bottom"). */
@Composable
private fun VoiceBars(level: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 1100, easing = LinearEasing)),
    )
    val barCount = 26
    Canvas(modifier = modifier.height(18.dp)) {
        val gap = size.width / barCount
        val barWidth = gap * 0.55f
        val maxH = size.height
        for (i in 0 until barCount) {
            val wave = sin(phase + i * 0.55f)
            val amp = (0.25f + 0.75f * abs(wave)) * (0.3f + 0.7f * level)
            val h = (4.dp.toPx() + maxH * amp).toFloat().coerceAtMost(maxH)
            val cx = gap * i + gap / 2f
            drawRoundRect(
                color = if (amp > 0.55f) Color(0xFF0A84FF) else Color(0xFF6E6E73),
                topLeft = Offset(cx - barWidth / 2f, (maxH - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

private val PillBackground = Color(0xFF1C1C1E)
private val HintGray = Color(0xFF8E8E93)
private val DisabledGray = Color(0xFF48484A)
private val AccentBlue = Color(0xFF0A84FF)
