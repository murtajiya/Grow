package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room-persisted snapshot row for [com.example.data.repository.UnifiedVolumeGainerEngine].
 * Stores all 8 timeframes (`1m`, `5m`, `10m`, `15m`, `30m`, `1H`, `D`, `W`) in compact JSON
 * keyed by normalized symbol so every tab hydrates instantaneously across restarts with
 * zero extra network calls.
 */
@Entity(tableName = "unified_volume_gainer_cache")
data class UnifiedVolumeGainerEntity(
    @androidx.room.PrimaryKey val symbol: String,
    val payloadJson: String,
    val updatedAtMillis: Long
)

@Dao
interface UnifiedVolumeGainerDao {
    @Query("SELECT * FROM unified_volume_gainer_cache")
    fun observeAll(): Flow<List<UnifiedVolumeGainerEntity>>

    @Query("SELECT * FROM unified_volume_gainer_cache")
    suspend fun getAllOnce(): List<UnifiedVolumeGainerEntity>

    @Query("SELECT * FROM unified_volume_gainer_cache WHERE symbol = :symbol LIMIT 1")
    suspend fun getBySymbol(symbol: String): UnifiedVolumeGainerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UnifiedVolumeGainerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<UnifiedVolumeGainerEntity>)

    @Query("DELETE FROM unified_volume_gainer_cache WHERE updatedAtMillis < :olderThanMillis")
    suspend fun pruneOlderThan(olderThanMillis: Long)
}
