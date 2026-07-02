package com.twent.api.voice

/**
 * @param message exceptioninformation
 * @param cause originalexception
 */
class TtsException(
    message: String,
    val httpStatusCode: Int? = null,
    val errorBody: String? = null,
    cause: Throwable? = null
) : Exception(message, cause)
