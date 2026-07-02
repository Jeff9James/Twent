package com.twent.core.tools.javascript

/**
 * 
 */
object JsTimeoutConfig {
    
    /**
     */
    const val MAIN_TIMEOUT_SECONDS = 1800L // 30
    
    /**
     */
    const val PRE_TIMEOUT_SECONDS = MAIN_TIMEOUT_SECONDS - 5L
    
    /**
     */
    const val ASYNC_PROMISE_TIMEOUT_SECONDS = MAIN_TIMEOUT_SECONDS - 10L
    
    /**
     */
    const val SCRIPT_TIMEOUT_MS = MAIN_TIMEOUT_SECONDS * 1000L
    
    /**
     */
    const val TOOL_CALL_TIMEOUT_MS = SCRIPT_TIMEOUT_MS
    
    val mainTimeoutMs: Long get() = MAIN_TIMEOUT_SECONDS * 1000L
    val preTimeoutMs: Long get() = PRE_TIMEOUT_SECONDS * 1000L
    val asyncPromiseTimeoutMs: Long get() = ASYNC_PROMISE_TIMEOUT_SECONDS * 1000L
    
    /**
     */
    fun setMainTimeout(_seconds: Long) {
        throw UnsupportedOperationException("Dynamic timeout modification not yet implemented")
    }
}
