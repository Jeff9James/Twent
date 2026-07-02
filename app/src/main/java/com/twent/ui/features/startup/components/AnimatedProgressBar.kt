package com.twent.ui.features.startup.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 *
 *
 */
@Composable
fun SmoothLinearProgressIndicator(
        progress: Float,
        modifier: Modifier = Modifier,
        height: Dp = 8.dp,
        trackColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceVariant,
        progressColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
        intermediateSteps: Int = 8, // missingdefaultstep
        stepDuration: Int = 80, // missingeachstepwhenbetween
        minProgressDelta: Float = 0.05f // canconfigurationmostsmallvalue
) {
    var lastTargetProgress by remember { mutableFloatStateOf(0f) }

    val animatedProgress = remember { Animatable(0f) }

    var isFirstRender by remember { mutableStateOf(true) }

    val clampedProgress by remember(progress) { derivedStateOf { max(0f, min(1f, progress)) } }

    LaunchedEffect(clampedProgress) {
        if (isFirstRender) {
            animatedProgress.snapTo(clampedProgress)
            lastTargetProgress = clampedProgress
            isFirstRender = false
            return@LaunchedEffect
        }

        val progressDelta = clampedProgress - lastTargetProgress

        if (abs(progressDelta) < minProgressDelta) {
            animatedProgress.animateTo(
                    targetValue = clampedProgress,
                    animationSpec =
                            tween(durationMillis = stepDuration * 2, easing = FastOutSlowInEasing)
            )
        } else {
            val steps =
                    withContext(Dispatchers.Default) {
                        generateSteps(lastTargetProgress, clampedProgress, intermediateSteps)
                    }

            for (step in steps) {
                animatedProgress.animateTo(
                        targetValue = step,
                        animationSpec = tween(durationMillis = stepDuration, easing = LinearEasing)
                )
            }
        }

        lastTargetProgress = clampedProgress
    }

    LinearProgressIndicator(
            progress = { animatedProgress.value },
            modifier = modifier.fillMaxWidth().height(height),
            trackColor = trackColor,
            color = progressColor,
            strokeCap = StrokeCap.Round
    )
}

private fun generateSteps(start: Float, end: Float, steps: Int): List<Float> {
    if (steps <= 1) return listOf(end)

    return List(steps) { i ->
        val t = (i + 1).toFloat() / steps
        val easedT = easeInOutCubic(t)
        start + (end - start) * easedT
    }
}

private fun easeInOutCubic(t: Float): Float {
    return if (t < 0.5f) {
        4 * t * t * t
    } else {
        val p = 2 * t - 2
        1 + 0.5f * (p * p * p)
    }
}
