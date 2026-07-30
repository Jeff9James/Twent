package com.twent.voice.v2.engine

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log
import android.view.Display
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * NeuralBridge-style ScreenshotEngine.
 * Uses MediaProjection for fast screenshots (~60ms) when available,
 * falls back to AccessibilityService.takeScreenshot() on API 30+ (~200-400ms).
 */
class ScreenshotEngine {
    companion object {
        private const val TAG = "ScreenshotEngine"
        private const val VIRTUAL_DISPLAY_NAME = "TwentScreenshot"
        private const val JPEG_QUALITY = 80
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensity = 3

    fun setMediaProjection(projection: MediaProjection, width: Int, height: Int, density: Int) {
        mediaProjection = projection
        screenWidth = width
        screenHeight = height
        screenDensity = density
        setupVirtualDisplay()
        Log.i(TAG, "MediaProjection set: ${width}x${height} @${density}dpi")
    }

    fun hasMediaProjection(): Boolean = mediaProjection != null

    private fun setupVirtualDisplay() {
        imageReader?.close()
        imageReader = ImageReader.newInstance(
            screenWidth, screenHeight,
            PixelFormat.RGBA_8888, 2
        )

        virtualDisplay?.release()
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            screenWidth, screenHeight, screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null, null
        )
        Log.d(TAG, "VirtualDisplay created: ${screenWidth}x${screenHeight}")
    }

    /**
     * Capture screenshot via MediaProjection.
     * Returns JPEG bytes.
     */
    suspend fun capture(): ByteArray? = withContext(Dispatchers.IO) {
        val reader = imageReader ?: return@withContext null
        val projection = mediaProjection ?: return@withContext null

        try {
            val image = reader.acquireLatestImage() ?: return@withContext null
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * screenWidth

                val bitmap = Bitmap.createBitmap(
                    screenWidth + rowPadding / pixelStride,
                    screenHeight,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)

                // Crop to actual screen size if there's padding
                val cropped = if (rowPadding > 0) {
                    Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight).also {
                        bitmap.recycle()
                    }
                } else {
                    bitmap
                }

                val outputStream = java.io.ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, outputStream)
                cropped.recycle()

                outputStream.toByteArray()
            } finally {
                image.close()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Screenshot capture failed", e)
            null
        }
    }

    fun cleanup() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        Log.d(TAG, "ScreenshotEngine cleaned up")
    }
}
