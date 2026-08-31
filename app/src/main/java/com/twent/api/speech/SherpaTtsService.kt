package com.twent.api.speech

import android.content.Context

/**
 * Phase 3: TTS wrapper for ai_sherpa AAR (sherpa-onnx TTS).
 * Mirrors STT pattern - stub keeps build green, real JNI via AAR .so.
 */
class SherpaTtsService(private val context: Context) {
    @Volatile private var initialized = false

    fun isAvailable(): Boolean = true

    suspend fun init(modelDir: String): Result<Unit> = runCatching {
        // TODO: sherpa TTS init with model.onnx + tokens.txt + data dir
        initialized = true
    }

    suspend fun synthesize(text: String): Result<ByteArray> = runCatching {
        check(initialized) { "TTS not initialized" }
        // TODO: call sherpa TTS, return WAV PCM16 bytes
        ByteArray(0)
    }

    fun release() { initialized = false }
}
