package com.agentchat.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

/**
 * On-device text-to-speech via Android's built-in [TextToSpeech] engine
 * (Google TTS on most devices, or the vendor's engine). No API key, no network,
 * works offline once the voice for the selected language is installed.
 *
 * [speak] suspends until the utterance has finished playing (or the caller is
 * cancelled, which cuts playback) so the guide can pace its spoken segments
 * against the on-screen annotations.
 */
class AndroidTts(private val context: Context) : TtsClient {

    /** Engine + init signal. Created lazily on the main thread (requires a Looper). */
    private var engine: TextToSpeech? = null
    private val engineReady = CompletableDeferred<Boolean>()

    /** In-flight utterances by id; callbacks land on the main thread. */
    private val pending = mutableMapOf<String, Continuation<Unit>>()

    override suspend fun speak(text: String) = withContext(Dispatchers.Main) {
        val trimmed = text.trim().take(MAX_CHARS)
        if (trimmed.isEmpty()) return@withContext

        val tts = engine ?: createEngine()
        val ready = withTimeoutOrNull(INIT_TIMEOUT_MS) { engineReady.await() } ?: false
        if (!ready) throw IllegalStateException("TextToSpeech engine failed to initialize.")

        val language = tts.setLanguage(Locale.getDefault())
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US)
        }

        val utteranceId = UUID.randomUUID().toString()
        val played = withTimeoutOrNull(PLAYBACK_CAP_MS) {
            suspendCancellableCoroutine { cont ->
                pending[utteranceId] = cont
                val params = Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                }
                val result = tts.speak(trimmed, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    pending.remove(utteranceId)
                    cont.resume(Unit)
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation {
                    // Cut playback; the engine's onStop/onError then clears the entry.
                    runCatching { tts.stop() }
                }
            }
        }
        // Watchdog fired (engine never reported done): stop so the voice loop
        // never stalls, and clear any leftover pending entry.
        if (played == null) {
            pending.remove(utteranceId)
            runCatching { tts.stop() }
        }
    }

    private fun createEngine(): TextToSpeech {
        val tts = TextToSpeech(context.applicationContext) { status ->
            engineReady.complete(status == TextToSpeech.SUCCESS)
        }
        engine = tts
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) = finish(utteranceId)

            // Deprecated in the framework but still abstract — must be overridden.
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finish(utteranceId)

            override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId)

            override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId)
        })
        return tts
    }

    private fun finish(utteranceId: String?) {
        val id = utteranceId ?: return
        val continuation = pending.remove(id) ?: return
        continuation.resume(Unit)
    }

    private companion object {
        private const val MAX_CHARS = 1_900
        private const val INIT_TIMEOUT_MS = 10_000L

        /** Generous cap so a stuck engine can't hang the voice session. */
        private const val PLAYBACK_CAP_MS = 60_000L
    }
}
