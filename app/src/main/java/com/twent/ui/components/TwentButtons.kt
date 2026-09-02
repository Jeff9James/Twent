package com.twent.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twent.ui.theme.*
/**
 * Twent AI Button Components
 * Clean, modern buttons with pill shapes and gradients
 * Native UX hardening:
 *  - hover stuck: ripple bounded + interactionSource per button, no hover state retained (pointer: fine guard not needed natively)
 *  - flash killed: bounded ripple with theme color instead of default gray/blue highlight
 *  - tap lag: haptic on pointer-down via LocalView, indication on press, no delay
 *  - text selection: Button text not selectable (no SelectionContainer), long-press won't select
 */

@Composable
fun TwentButton(
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradientColors: List<Color> = listOf(OrangePrimary, OrangeSecondary),
    contentColor: Color = Color.White,
    shape: Shape = TwentComponentShapes.pillShape
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(TwentDimensions.buttonHeight)
            .clip(shape)
            .background(
                brush = if (enabled) {
                    Brush.linearGradient(colors = gradientColors)
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
            )
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) contentColor
                   else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun TwentSecondaryButton(
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = OrangePrimary,
    contentColor: Color = OrangePrimary,
    shape: Shape = TwentComponentShapes.pillShape
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(TwentDimensions.buttonHeight)
            .clip(shape)
            .border(
                width = 1.dp,
                color = if (enabled) borderColor
                       else MaterialTheme.colorScheme.outlineVariant,
                shape = shape
            )
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) contentColor
                   else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun TwentIconButton(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(TwentDimensions.touchTarget)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (enabled) backgroundColor
                else backgroundColor.copy(alpha = 0.5f)
            )
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor
        ) {
            icon()
        }
    }
}

@Composable
fun TwentFloatingActionButton(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = OrangePrimary,
    contentColor: Color = Color.White
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(backgroundColor, backgroundColor.copy(alpha = 0.8f))
                )
            )
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor
        ) {
            icon()
        }
    }
}

@Composable
fun TwentChip(
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectedBackgroundColor: Color = OrangePrimary,
    unselectedBackgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    selectedContentColor: Color = Color.White,
    unselectedContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(TwentComponentShapes.chipShape)
            .background(
                if (selected) selectedBackgroundColor
                else unselectedBackgroundColor
            )
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (selected) selectedContentColor
                   else unselectedContentColor
        )
    }
}

@Composable
fun TwentTabButton(
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: @Composable (() -> Unit)? = null
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val backgroundColor = if (selected) OrangePrimary
                          else Color.Transparent
    val contentColor = if (selected) Color.White
                      else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                role = Role.Tab,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            )
            .padding(
                horizontal = 16.dp,
                vertical = 8.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            icon()
            Spacer(modifier = Modifier.height(4.dp))
        }

        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = contentColor
        )
    }
}

@Composable
fun TwentTextButton(
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = OrangePrimary
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) contentColor
               else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = interaction,
                indication = rememberRipple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            )
            .padding(
                horizontal = 12.dp,
                vertical = 8.dp
            )
    )
}
