package com.twent.ui.common.displays

import android.view.Choreographer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 */
@Composable
fun FpsCounter(
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (!enabled) return
    
    // FPSstate
    var fps by remember { mutableStateOf(0) }
    var frameCount by remember { mutableStateOf(0) }
    var lastFrameTimeNanos by remember { mutableStateOf(0L) }
    
    val fpsColor by remember(fps) {
        derivedStateOf {
            when {
                fps >= 55 -> Color(0xFF4CAF50) // green - 
                fps >= 30 -> Color(0xFFFF9800) // orange - 
                else -> Color(0xFFE53935)      // red - 
            }
        }
    }
    
    DisposableEffect(Unit) {
        val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (lastFrameTimeNanos == 0L) {
                    lastFrameTimeNanos = frameTimeNanos
                } else {
                    val timeDiffNanos = frameTimeNanos - lastFrameTimeNanos
                    frameCount++
                    
                    if (timeDiffNanos >= TimeUnit.SECONDS.toNanos(1)) {
                        fps = (frameCount * TimeUnit.SECONDS.toNanos(1) / timeDiffNanos).toInt()
                        frameCount = 0
                        lastFrameTimeNanos = frameTimeNanos
                    }
                }
                
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        
        Choreographer.getInstance().postFrameCallback(frameCallback)
        
        // cleanup
        onDispose {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
    }
    
    LaunchedEffect(Unit) {
        while (true) {
            delay(500) // each500refreshnext
        }
    }
    
    // FPSshowUI
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x88000000))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .alpha(0.8f)
    ) {
        Text(
            text = "$fps FPS",
            color = fpsColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
} 