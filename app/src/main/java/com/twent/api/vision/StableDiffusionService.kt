package com.twent.api.vision

import android.content.Context
import android.graphics.Bitmap

/**
 * Phase 3: image-gen wrapper for ai_sd AAR (Stable Diffusion).
 * Stub keeps build green; real path uses AAR's diffusion pipeline.
 */
class StableDiffusionService(private val context: Context) {
    @Volatile private var initialized = false

    fun isAvailable(): Boolean = true

    suspend fun init(modelDir: String): Result<Unit> = runCatching {
        // TODO: sd AAR init with stable-diffusion model dir
        initialized = true
    }

    suspend fun generate(prompt: String, width: Int = 512, height: Int = 512, steps: Int = 20): Result<Bitmap> = runCatching {
        check(initialized) { "SD not initialized" }
        // TODO: call AAR diffusion generate
        error("SD generate not yet wired to AAR JNI")
    }

    fun release() { initialized = false }
}
