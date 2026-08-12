package com.twent.core.tools

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A pending clarification request from the AI agent to the user.
 */
data class ClarifyRequest(
    val id: String,
    val question: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Bridges the `clarify` tool (executed on a background coroutine) and the
 * in-chat [ClarifyCard] (Compose UI on the main thread).
 *
 * The tool executor calls [awaitAnswer]; it suspends until the user submits
 * an answer via [submitAnswer] (or dismisses via [skip]), then returns the
 * answer as the tool result so the AI can continue its response — the
 * response is NOT terminated.
 */
object ClarifyRequestManager {

    private val _activeRequest = MutableStateFlow<ClarifyRequest?>(null)

    /** The currently displayed clarify request, or null when none is pending. */
    val activeRequest: StateFlow<ClarifyRequest?> = _activeRequest.asStateFlow()

    private val pendingAnswers = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    /** Timeout after which a pending question is auto-dismissed (returns null). */
    private const val ANSWER_TIMEOUT_MS = 10 * 60 * 1000L

    /**
     * Publishes [question] as the active clarify request and suspends until the
     * user answers.
     *
     * @return the user's answer, or null if the user skipped it or it timed out.
     */
    suspend fun awaitAnswer(question: String): String? {
        val request = ClarifyRequest(id = UUID.randomUUID().toString(), question = question)
        val deferred = CompletableDeferred<String?>()
        pendingAnswers[request.id] = deferred
        _activeRequest.value = request
        return try {
            withTimeoutOrNull(ANSWER_TIMEOUT_MS) { deferred.await() }
        } finally {
            pendingAnswers.remove(request.id)
            if (_activeRequest.value?.id == request.id) {
                _activeRequest.value = null
            }
        }
    }

    /** Completes the pending request with the user's [answer]. */
    fun submitAnswer(requestId: String, answer: String) {
        pendingAnswers.remove(requestId)?.complete(answer)
    }

    /** Completes the pending request with null (the user skipped it). */
    fun skip(requestId: String) {
        pendingAnswers.remove(requestId)?.complete(null)
    }
}
