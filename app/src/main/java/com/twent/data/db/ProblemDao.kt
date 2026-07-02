package com.twent.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 */
@Dao
interface ProblemDao {
    /**
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProblem(problem: ProblemEntity)

    /**
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProblems(problems: List<ProblemEntity>)

    /**
     */
    @Query("SELECT * FROM problem_records ORDER BY timestamp DESC")
    suspend fun getAllProblems(): List<ProblemEntity>

    /**
     */
    @Query("SELECT * FROM problem_records ORDER BY timestamp DESC")
    fun getAllProblemsFlow(): Flow<List<ProblemEntity>>

    /**
     */
    @Query("SELECT * FROM problem_records WHERE uuid = :uuid")
    suspend fun getProblemById(uuid: String): ProblemEntity?

    /**
     */
    @Query("SELECT * FROM problem_records WHERE uuid IN (:uuids) ORDER BY timestamp DESC")
    suspend fun getProblemsByIds(uuids: List<String>): List<ProblemEntity>

    /**
     */
    @Query("DELETE FROM problem_records WHERE uuid = :uuid")
    suspend fun deleteProblem(uuid: String)

    /**
     */
    @Query("SELECT * FROM problem_records WHERE query LIKE '%' || :searchText || '%' OR summary LIKE '%' || :searchText || '%' ORDER BY timestamp DESC")
    suspend fun searchByText(searchText: String): List<ProblemEntity>

    /**
     */
    @Query("SELECT COUNT(*) FROM problem_records")
    suspend fun getProblemCount(): Int

    /**
     */
    @Query("UPDATE problem_records SET vectorData = :vectorData WHERE uuid = :uuid")
    suspend fun updateVectorData(uuid: String, vectorData: ByteArray?)

    /**
     */
    @Query("SELECT * FROM problem_records WHERE vectorData IS NULL")
    suspend fun getProblemsWithoutVectorData(): List<ProblemEntity>

    /**
     */
    @Query("DELETE FROM problem_records")
    suspend fun clearAll()
} 