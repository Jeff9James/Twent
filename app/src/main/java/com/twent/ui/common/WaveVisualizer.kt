package com.twent.ui.common

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlin.math.sin

/**
 */
@Composable
fun WaveVisualizer(
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    volumeFlow: Flow<Float>? = null,
    waveColor: Color = Color.White,
    activeWaveColor: Color = Color(0xFF00B0FF),
    onToggleActive: () -> Unit = {}
) {
    var currentVolume by remember { mutableStateOf(0f) }
    // isExpanded is no longer used, remove it.
    
    LaunchedEffect(volumeFlow) {
        volumeFlow?.collect { volume ->
            currentVolume = volume
        }
    }
    
    val animatedVolume by animateFloatAsState(
        targetValue = currentVolume,
        animationSpec = tween(durationMillis = 100, easing = LinearEasing), // fastresponsebetween
        label = "animated_volume"
    )
    
    val infiniteTransition = rememberInfiniteTransition(label = "wave_animation")
    val animatedProgress = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_progress"
    )
    
    val pulseAnimation = infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_animation"
    )
    
    val glowAnimation = infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.6f, 
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_animation"
    )
    
    // For the active state rotation
    val rotation = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "rotation"
    )
    
    val waves = listOf(0.2f, 0.6f, 1.0f)
    val animatedScales = waves.map { initialScale ->
        val animSpec = infiniteRepeatable<Float>(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
            initialStartOffset = StartOffset((initialScale * 1000).toInt())
        )
        infiniteTransition.animateFloat(
            initialValue = 0.1f,
            targetValue = 1f,
            animationSpec = animSpec,
            label = "wave_scale_$initialScale"
        )
    }
    
    Box(
        modifier = modifier
            .size(if (isActive) 200.dp else 120.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, // Disable the ripple effect to prevent visual artifacts
                onClick = { onToggleActive() }
            )
    ) {
        if (isActive) {
            // New Active State: Rotating Arcs
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerX = size.width / 2
                val centerY = size.height / 2
                val maxRadius = size.width.coerceAtMost(size.height) / 2

                val radius = maxRadius * (0.4f + animatedVolume * 0.6f)

                // Center circle
                drawCircle(
                    color = activeWaveColor,
                    radius = radius * 0.4f, // A bit smaller central circle
                    center = Offset(centerX, centerY),
                    alpha = 0.8f
                )

                // Two rotating arcs, their thickness also pulses with volume.
                // Increase the impact of volume for a more noticeable effect.
                val strokeWidth = (2f + animatedVolume * 12f).dp.toPx()
                drawArc(
                    color = activeWaveColor,
                    startAngle = rotation.value,
                    sweepAngle = 120f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth),
                    size = Size(radius * 2, radius * 2),
                    topLeft = Offset(centerX - radius, centerY - radius)
                )
                drawArc(
                    color = activeWaveColor,
                    startAngle = rotation.value + 180f,
                    sweepAngle = 120f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth),
                    size = Size(radius * 2, radius * 2),
                    topLeft = Offset(centerX - radius, centerY - radius)
                )
            }
        } else {
            
            Canvas(
                modifier = Modifier.fillMaxSize()
            ) {
                val center = Offset(size.width / 2, size.height / 2)
                val outerRadius = size.minDimension * 0.5f * pulseAnimation.value
                
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeWaveColor.copy(alpha = glowAnimation.value * 0.3f),
                            activeWaveColor.copy(alpha = 0f)
                        ),
                        center = center,
                        radius = outerRadius * 1.2f
                    ),
                    center = center,
                    radius = outerRadius
                )
            }

            animatedScales.forEach { animatedScale ->
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha((1f - animatedScale.value) * 0.4f)
                ) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val radius = size.minDimension / 2 * animatedScale.value
                    
                    drawCircle(
                        color = activeWaveColor.copy(alpha = 0.7f), // usingnotyesgray
                        center = center,
                        radius = radius,
                        style = Stroke(width = (1.5f + animatedScale.value * 1.5f).dp.toPx()) // dynamicwide
                    )
                }
            }
            
            Canvas(
                modifier = Modifier.fillMaxSize()
            ) {
                val center = Offset(size.width / 2, size.height / 2)
                val innerRadius = size.minDimension * 0.18f * pulseAnimation.value
                
                drawCircle(
                    color = activeWaveColor.copy(alpha = 0.9f),
                    style = Stroke(width = 2.dp.toPx()),
                    center = center,
                    radius = innerRadius
                )
                
                // The highlight is removed as it doesn't fit the wireframe style.
            }
        }
    }
} 