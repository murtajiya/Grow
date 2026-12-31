package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalystRatingDao {
    @Query("SELECT * FROM analyst_rating_cache")
    fun observeAll(): Flow<List<AnalystRatingEntity>>

    @Query("SELECT * FROM analyst_rating_cache")
    suspend fun getAllOnce(): List<AnalystRatingEntity>

    @Query("SELECT * FROM analyst_rating_cache WHERE symbol = :symbol LIMIT 1")
    suspend fun getBySymbol(symbol: String): AnalystRatingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnalystRatingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AnalystRatingEntity>)

    @Query("DELETE FROM analyst_rating_cache WHERE updatedAtMillis < :cutoffMillis AND lastAttemptedAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)
}
