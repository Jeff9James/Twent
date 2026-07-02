package com.twent.data.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * 
 * 
 */
@Serializable
data class CustomEmoji(
    val id: String = UUID.randomUUID().toString(),
    val emotionCategory: String,
    val fileName: String,
    val isBuiltInCategory: Boolean,
    val createdAt: Long = System.currentTimeMillis()
)

