package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep_sessions ORDER BY screenOffTime DESC")
    fun getAllSessions(): Flow<List<SleepSession>>

    @Query("SELECT COUNT(*) FROM sleep_sessions")
    suspend fun getSessionsCountSync(): Int

    @Query("SELECT * FROM sleep_sessions ORDER BY screenOffTime DESC LIMIT 1")
    fun getLatestSession(): Flow<SleepSession?>

    @Query("SELECT * FROM sleep_sessions ORDER BY screenOffTime DESC LIMIT 1")
    suspend fun getLatestSessionSync(): SleepSession?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SleepSession): Long

    @Update
    suspend fun updateSession(session: SleepSession)

    @Query("DELETE FROM sleep_sessions WHERE screenOffTime < :timestampThreshold")
    suspend fun deleteSessionsOlderThan(timestampThreshold: Long)

    @Query("SELECT * FROM model_weights WHERE id = 1")
    suspend fun getModelWeights(): ModelWeights?

    @Query("SELECT * FROM model_weights WHERE id = 1")
    fun getModelWeightsFlow(): Flow<ModelWeights?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeights(weights: ModelWeights)
}
