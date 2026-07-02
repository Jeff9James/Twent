package com.twent.ui.floating.ui.ball

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

data class Vector3(val x: Float, val y: Float, val z: Float)

@Stable
class Particle(
    var angle: Float,          // currentinup (0-360)
    val speed: Float,          // 
    val orbitRadius: Float,    //  (pairat)
    val orbitTiltX: Float,     // X ()
    val orbitTiltY: Float,     // Y ()
    val color: Color,          // 
    val accentColor: Color,    // （used for）
    val baseSize: Float
) {
    val trail = ArrayDeque<Vector3>()
    val maxTrailLength = 100 // againlong
}

@Composable
fun rememberParticleSystem(count: Int = 2): ParticleSystem { // missingto2
    return remember { ParticleSystem(count) }
}

class ParticleSystem(count: Int) {
    private val particles = mutableStateListOf<Particle>()
    
    var isActive by mutableStateOf(false)
    val visibility = Animatable(0f)
    
    init {
        val palette = listOf(
            Color(0xFF0A84FF), // Blue
            Color(0xFFBF5AF2), // Purple
            Color(0xFFFF375F), // Pink
            Color(0xFF00D4FF), // Cyan
            Color(0xFF30D158), // Green
            Color(0xFFFF9F0A)  // Orange
        )
        
        repeat(count) { index ->
            val mainColor = palette.random()
            val accentColor = palette.filter { it != mainColor }.random()
            
            val fixedTiltX = if (index == 0) 60f else 150f
            val fixedTiltY = if (index == 0) 30f else 120f
            
            particles.add(
                Particle(
                    angle = Random.nextFloat() * 360f,
                    speed = (Random.nextFloat() * 1.2f + 1.2f) * (if(Random.nextBoolean()) 1 else -1),
                    orbitRadius = Random.nextFloat() * 0.1f + 1.4f, // 1.4 - 1.5
                    orbitTiltX = fixedTiltX * (PI.toFloat() / 180f),
                    orbitTiltY = fixedTiltY * (PI.toFloat() / 180f),
                    color = mainColor,
                    accentColor = accentColor,
                    baseSize = 20f
                )
            )
        }
    }
    
    @Composable
    fun UpdateEffect(isPressed: Boolean) {
        LaunchedEffect(isPressed) {
            if (isPressed) {
                isActive = true
                visibility.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(400, easing = LinearEasing)
                )
            } else {
                visibility.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(300, easing = LinearEasing)
                )
                isActive = false
                particles.forEach { it.trail.clear() }
            }
        }

        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { _ ->
                    if (visibility.value > 0f) {
                        updateParticles()
                    }
                }
            }
        }
    }

    private fun updateParticles() {
        particles.forEach { p ->
            p.angle = (p.angle + p.speed) % 360f
            
            val rad = p.angle * (PI.toFloat() / 180f)
            val rawX = cos(rad) * p.orbitRadius
            val rawZ = sin(rad) * p.orbitRadius // Z nowinlarge
            val rawY = 0f
            
            val y1 = rawY * cos(p.orbitTiltX) - rawZ * sin(p.orbitTiltX)
            val z1 = rawY * sin(p.orbitTiltX) + rawZ * cos(p.orbitTiltX)
            val x1 = rawX
            
            val x2 = x1 * cos(p.orbitTiltY) + z1 * sin(p.orbitTiltY)
            val z2 = -x1 * sin(p.orbitTiltY) + z1 * cos(p.orbitTiltY)
            val y2 = y1
            
            val pos = Vector3(x2, y2, z2)
            
            p.trail.addFirst(pos)
            if (p.trail.size > p.maxTrailLength) {
                p.trail.removeLast()
            }
        }
    }

    fun DrawScope.drawBackParticles(center: Offset, baseRadius: Float) {
        if (visibility.value <= 0.01f) return
        drawParticleTrails(center, baseRadius, true)
    }

    fun DrawScope.drawFrontParticles(center: Offset, baseRadius: Float) {
        if (visibility.value <= 0.01f) return
        drawParticleTrails(center, baseRadius, false)
    }

    private fun DrawScope.drawParticleTrails(center: Offset, baseRadius: Float, isBack: Boolean) {
        val currentVisibility = visibility.value
        val focalLength = 1000f 
        
        particles.forEach { p ->
            for (i in p.trail.lastIndex downTo 0) {
                val pos = p.trail[i]
                
                if (pos.z > 0) continue
                
                val zThreshold = -0.3f
                val edgeFade = if (pos.z > zThreshold) {
                    (pos.z / zThreshold).coerceIn(0f, 1f)
                } else {
                    1f
                }
                
                val isInBack = false 
                if (isBack != isInBack) continue
                
                val depth = pos.z * baseRadius + focalLength
                val scale = if (depth > 0) focalLength / depth else 1f
                
                val projX = center.x + pos.x * baseRadius * scale
                val projY = center.y + pos.y * baseRadius * scale
                
                val progress = i.toFloat() / p.maxTrailLength
                val sizeScale = scale * (1f - progress * 0.9f)
                val alphaFade = 1f - progress.pow(0.9f) 
                val alphaBase = p.color.alpha * currentVisibility * alphaFade * edgeFade
                
                if (alphaBase <= 0.01f) continue

                val tailAlpha = (alphaBase * 0.08f).coerceIn(0f, 1f) 
                val baseColor = if (i % 5 == 0) p.accentColor else p.color
                
                val beamColor = Color(
                    red = 0.85f + 0.15f * baseColor.red,   // 85% white
                    green = 0.85f + 0.15f * baseColor.green,
                    blue = 0.85f + 0.15f * baseColor.blue,
                    alpha = tailAlpha
                )
                
                drawCircle(
                    color = beamColor,
                    radius = p.baseSize * sizeScale,
                    center = Offset(projX, projY)
                )
            }
        }
    }
}
