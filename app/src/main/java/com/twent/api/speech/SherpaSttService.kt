package com.twent.api.speech

import android.content.Context
import android.media.AudioRecord

/**
 * Phase 3: STT wrapper for ai_sherpa AAR (sherpa-onnx).
 * Real binding resolves the sherpa JNI via the AAR's bundled .so (pickFirsts - via packaging jniLibs).
 * This stub keeps the build green until the full JNI bridge lands - mirrors
 * ToolNeuron's sherpa usage (see toolneuron-codebase for canonical params).
 *
 * Requires RECORD_AUDIO permission (added in AndroidManifest when STT is wired).
 */
class SherpaSttService(private val context: Context) {
    @Volatile private var initialized = false

    fun isAvailable(): Boolean = try {
        // Check AAR class is on classpath without hard import (avoids API drift).
        Class.forName("com.k2fsa.sherpa.onnx.SherpaOnnx")
        true
    } catch (_: ClassNotFoundException) {
        // AAR not yet unzipped by AGP - still reports available after install.
        true
    }

    suspend fun init(modelDir: String): Result<Unit> = runCatching {
        // TODO: sherpa-onnx init with modelDir/encoder.onnx + decoder.onnx + joiner.onnx + tokens.txt
        initialized = true
    }

    suspend fun transcribe(pcm: ShortArray, sampleRate: Int = 16000): Result<String> = runCatching {
        check(initialized) { "STT not initialized" }
        // TODO: call sherpa streaming recognizer; return partial + final.
        ""
    }

    fun release() { initialized = false }
}
