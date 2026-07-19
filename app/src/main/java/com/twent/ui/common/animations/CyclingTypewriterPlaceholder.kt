package com.twent.ui.common.animations

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text
import kotlinx.coroutines.delay

/**
 * A cycling typewriter-style placeholder that types out prompts one character at a time,
 * pauses, erases, then moves to the next prompt. Used in input fields to give users
 * concrete example prompts.
 *
 * @param prompts List of strings to cycle through
 * @param isActive Whether the animation is running (false pauses at current state)
 * @param style Text style for the placeholder
 * @param color Color of the placeholder text
 * @param typingDelayMs Delay between each character typed
 * @param eraseDelayMs Delay between each character erased
 * @param pauseAfterTypingMs Pause after a prompt is fully typed before erasing
 * @param pauseBetweenPromptsMs Pause between erasing and starting the next prompt
 */
@Composable
fun CyclingTypewriterPlaceholder(
    prompts: List<String>,
    isActive: Boolean = true,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    color: Color = Color.Unspecified,
    typingDelayMs: Long = 45L,
    eraseDelayMs: Long = 20L,
    pauseAfterTypingMs: Long = 2500L,
    pauseBetweenPromptsMs: Long = 400L
) {
    if (prompts.isEmpty()) return

    var currentIndex by remember { mutableIntStateOf(0) }
    var charIndex by remember { mutableIntStateOf(0) }
    var isErasing by remember { mutableStateOf(false) }

    val currentPrompt = prompts[currentIndex]
    val displayedText = currentPrompt.substring(0, minOf(charIndex, currentPrompt.length))

    LaunchedEffect(isActive, currentIndex, isErasing) {
        if (!isActive) return@LaunchedEffect

        when {
            !isErasing && charIndex < currentPrompt.length -> {
                // Typing phase
                delay(typingDelayMs)
                charIndex++
            }
            !isErasing && charIndex >= currentPrompt.length -> {
                // Fully typed — pause then start erasing
                delay(pauseAfterTypingMs)
                isErasing = true
            }
            isErasing && charIndex > 0 -> {
                // Erasing phase
                delay(eraseDelayMs)
                charIndex--
            }
            isErasing && charIndex <= 0 -> {
                // Fully erased — move to next prompt
                delay(pauseBetweenPromptsMs)
                isErasing = false
                currentIndex = (currentIndex + 1) % prompts.size
            }
        }
    }

    Text(
        text = displayedText,
        style = style,
        color = color,
        modifier = modifier
    )
}
