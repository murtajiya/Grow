package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.GrowwScreenerCacheEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Room caching of Groww Screener snapshots.
 */
@Dao
interface GrowwScreenerDao {

  @Query("SELECT * FROM groww_screener_cache WHERE id = :id LIMIT 1")
  suspend fun getLatestSnapshot(id: String = "latest_snapshot"): GrowwScreenerCacheEntity?

  @Query("SELECT * FROM groww_screener_cache WHERE id = :id LIMIT 1")
  fun observeLatestSnapshot(id: String = "latest_snapshot"): Flow<GrowwScreenerCacheEntity?>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertOrUpdateSnapshot(entity: GrowwScreenerCacheEntity)

  @Query("DELETE FROM groww_screener_cache WHERE id = :id")
  suspend fun deleteSnapshot(id: String = "latest_snapshot")

  @Query("DELETE FROM groww_screener_cache")
  suspend fun clearAll()
}
