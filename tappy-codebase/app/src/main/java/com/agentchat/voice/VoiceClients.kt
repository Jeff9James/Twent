package com.agentchat.voice

/**
 * One provider-agnostic speech-to-text session. Implementations open the
 * microphone themselves, listen for a single utterance, and return the
 * transcript once their endpointing decides the user stopped speaking.
 */
interface SttClient {
    /**
     * Listens for one utterance and returns its transcript.
     * [onInterim] receives the rolling transcript for live display.
     * Returns "" when nothing intelligible was said (the caller keeps listening).
     * Throws on capture/recognition failure.
     */
    suspend fun transcribeUtterance(onInterim: (String) -> Unit): String
}

/** Provider-agnostic text-to-speech: synthesize and play through the speaker. */
interface TtsClient {
    /** Synthesizes and plays [text]; suspends until playback finishes or the caller is cancelled. */
    suspend fun speak(text: String)
}
