package com.ai.assistance.operit.ui.features.chat.components

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.ai.assistance.operit.api.petdex.PetDexStates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A composable that renders a PetDex pet from its spritesheet.
 *
 * The spritesheet is an 8-column × 9-row grid:
 * Row 0: idle
 * Row 1: running-right
 * Row 2: running-left
 * Row 3: waving
 * Row 4: jumping
 * Row 5: failed
 * Row 6: waiting
 * Row 7: running
 * Row 8: review
 */
@Composable
fun PetSprite(
    spritesheetUrl: String,
    modifier: Modifier = Modifier,
    displaySize: Int = 120,
    columns: Int = 8,
    rows: Int = 9,
    state: String = PetDexStates.IDLE,
    frameDurationMs: Int = 100,
    onPetTapped: (() -> Unit)? = null
) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current

    // Load the spritesheet bitmap
    LaunchedEffect(spritesheetUrl) {
        withContext(Dispatchers.IO) {
            try {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(spritesheetUrl)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request)
                if (result is SuccessResult) {
                    bitmap = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                }
            } catch (e: Exception) {
                android.util.Log.e("PetSprite", "Failed to load spritesheet: $spritesheetUrl", e)
            }
        }
    }

    val bmp = bitmap ?: return

    // Get the row index for the current state
    val rowIndex = remember(state) {
        when (state) {
            PetDexStates.IDLE -> 0
            PetDexStates.RUNNING_RIGHT -> 1
            PetDexStates.RUNNING_LEFT -> 2
            PetDexStates.WAVING -> 3
            PetDexStates.JUMPING -> 4
            PetDexStates.FAILED -> 5
            PetDexStates.WAITING -> 6
            PetDexStates.RUNNING -> 7
            PetDexStates.REVIEW -> 8
            else -> 0
        }
    }

    // Animation
    val infiniteTransition = rememberInfiniteTransition(label = "pet_sprite")
    val frameProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = columns.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMs = frameDurationMs * columns,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "pet_frame"
    )

    val sheetWidth = bmp.width.toFloat()
    val sheetHeight = bmp.height.toFloat()
    val frameWidth = sheetWidth / columns
    val frameHeight = sheetHeight / rows

    Canvas(
        modifier = modifier
            .size(displaySize.dp)
            .then(
                if (onPetTapped != null) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures { onPetTapped() }
                    }
                } else Modifier
            )
    ) {
        val currentFrame = frameProgress.toInt() % columns
        val srcLeft = currentFrame * frameWidth
        val srcTop = rowIndex * frameHeight

        drawImage(
            bitmap = bmp,
            srcOffset = IntOffset(srcLeft.toInt(), srcTop.toInt()),
            srcSize = IntSize(frameWidth.toInt(), frameHeight.toInt()),
            dstSize = IntSize(size.width.toInt(), size.height.toInt())
        )
    }
}

/**
 * Extension to draw a bitmap section onto the canvas
 */
private fun DrawScope.drawImage(
    bitmap: Bitmap,
    srcOffset: IntOffset,
    srcSize: IntSize,
    dstSize: IntSize
) {
    drawContext.canvas.nativeCanvas.apply {
        val srcRect = Rect(
            srcOffset.x, srcOffset.y,
            srcOffset.x + srcSize.width, srcOffset.y + srcSize.height
        )
        val dstRect = Rect(0, 0, dstSize.width, dstSize.height)
        drawBitmap(bitmap, srcRect, dstRect, null)
    }
}
