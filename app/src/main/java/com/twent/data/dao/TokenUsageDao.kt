package com.twent.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.twent.data.model.TokenUsageRecord

/**
 * DAO for querying timestamped token usage records.
 * Supports aggregation by time buckets for the dashboard.
 */
@Dao
interface TokenUsageDao {

    @Insert
    suspend fun insert(record: TokenUsageRecord)

    /** Get all records in a time range */
    @Query(
        """
        SELECT * FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        ORDER BY timestamp ASC
        """
    )
    suspend fun getRecordsBetween(startMs: Long, endMs: Long): List<TokenUsageRecord>

    /** Get records for a specific model in a time range */
    @Query(
        """
        SELECT * FROM token_usage_records
        WHERE providerModel = :providerModel
          AND timestamp BETWEEN :startMs AND :endMs
        ORDER BY timestamp ASC
        """
    )
    suspend fun getRecordsForModelBetween(
        providerModel: String,
        startMs: Long,
        endMs: Long
    ): List<TokenUsageRecord>

    /** Get all distinct provider models that have records */
    @Query("SELECT DISTINCT providerModel FROM token_usage_records ORDER BY providerModel ASC")
    suspend fun getAllDistinctProviderModels(): List<String>

    /** Get total token counts in a time range */
    @Query(
        """
        SELECT
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        """
    )
    suspend fun getSummaryBetween(startMs: Long, endMs: Long): TokenSummary

    /** Get per-model summary in a time range */
    @Query(
        """
        SELECT
            providerModel,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY providerModel
        ORDER BY (SUM(inputTokens) + SUM(outputTokens)) DESC
        """
    )
    suspend fun getPerModelSummaryBetween(
        startMs: Long,
        endMs: Long
    ): List<ProviderModelSummary>

    /** Get hourly bucketed usage (each bucket = 1 hour) for charting */
    @Query(
        """
        SELECT
            (timestamp / 3600000) * 3600000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getHourlyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Get daily bucketed usage (each bucket = 1 day, aligned to UTC midnight) */
    @Query(
        """
        SELECT
            (timestamp / 86400000) * 86400000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getDailyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Get weekly bucketed usage (each bucket = 7 days, aligned to UTC midnight of epoch week) */
    @Query(
        """
        SELECT
            (timestamp / 604800000) * 604800000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getWeeklyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Get monthly bucketed usage (each bucket = ~30 days = 2592000000ms) */
    @Query(
        """
        SELECT
            (timestamp / 2592000000) * 2592000000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getMonthlyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Get quarterly bucketed usage (each bucket = ~91 days = 7862400000ms) */
    @Query(
        """
        SELECT
            (timestamp / 7862400000) * 7862400000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getQuarterlyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Get yearly bucketed usage (each bucket = 1 year = 31536000000ms) */
    @Query(
        """
        SELECT
            (timestamp / 31536000000) * 31536000000 AS bucketStart,
            COALESCE(SUM(inputTokens), 0) AS totalInput,
            COALESCE(SUM(outputTokens), 0) AS totalOutput,
            COALESCE(SUM(cachedInputTokens), 0) AS totalCached,
            COUNT(*) AS requestCount
        FROM token_usage_records
        WHERE timestamp BETWEEN :startMs AND :endMs
        GROUP BY bucketStart
        ORDER BY bucketStart ASC
        """
    )
    suspend fun getYearlyBuckets(startMs: Long, endMs: Long): List<TimeBucket>

    /** Delete all records (reset) */
    @Query("DELETE FROM token_usage_records")
    suspend fun deleteAll()

    /** Delete records for a specific model */
    @Query("DELETE FROM token_usage_records WHERE providerModel = :providerModel")
    suspend fun deleteForModel(providerModel: String)

    /** Get the oldest record timestamp (for "all time" range detection) */
    @Query("SELECT MIN(timestamp) FROM token_usage_records")
    suspend fun getOldestTimestamp(): Long?

    /** Get the newest record timestamp */
    @Query("SELECT MAX(timestamp) FROM token_usage_records")
    suspend fun getNewestTimestamp(): Long?
}

/** Summary result for getSummaryBetween */
data class TokenSummary(
    val totalInput: Int,
    val totalOutput: Int,
    val totalCached: Int,
    val requestCount: Int
)

/** Per-model summary result */
data class ProviderModelSummary(
    val providerModel: String,
    val totalInput: Int,
    val totalOutput: Int,
    val totalCached: Int,
    val requestCount: Int
)

/** A time-bucketed aggregation result */
data class TimeBucket(
    val bucketStart: Long,
    val totalInput: Int,
    val totalOutput: Int,
    val totalCached: Int,
    val requestCount: Int
)
