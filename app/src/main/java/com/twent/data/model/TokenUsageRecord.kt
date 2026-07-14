package com.twent.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A single timestamped record of API token usage for one request.
 * Used by the Token Usage Dashboard to show usage over time.
 */
@Entity(
    tableName = "token_usage_records",
    indices = [
        Index("timestamp"),
        Index("providerModel"),
        Index("timestamp", "providerModel")
    ]
)
data class TokenUsageRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val providerModel: String,  // e.g. "openai:gpt-4", "deepseek:deepseek-chat"
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedInputTokens: Int = 0
)
