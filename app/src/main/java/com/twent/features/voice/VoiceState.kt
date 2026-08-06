package com.twent.features.voice

/** UI state of the dynamic-island assistant, driven by [VoiceSessionController]. */
sealed interface VoiceState {
    /** No session running. */
    data object Idle : VoiceState

    /**
     * The island is shown for input. [listening] is true while the mic is live
     * (real-time transcription lands in the field); it becomes false the moment
     * the user focuses/types in the field or the island is in follow-up mode.
     */
    data class Input(
        val hint: String = HINT_WAKE,
        val text: String = "",
        val listening: Boolean = true,
    ) : VoiceState

    /** Agent is executing — the island is hidden, a small working pill is shown (tap it to stop). */
    data class Working(val task: String) : VoiceState

    /** Agent finished; the reply is shown briefly (and spoken aloud). */
    data class Result(val text: String) : VoiceState

    companion object {
        const val HINT_WAKE = "Wanna get something done?"
        const val HINT_FOLLOW_UP = "Ask Follow Up"
    }
}