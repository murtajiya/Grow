package com.example.data.repository

import com.example.data.local.dao.GrowwScreenerDao
import com.example.data.local.entity.GrowwScreenerCacheEntity
import com.example.data.network.GrowwScreenerSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Repository providing Room-backed persistence for Groww Screener results.
 * Handles storing the last successful fetch into local SQLite, restoring the cached snapshot
 * on app launch or offline conditions, and observing cached updates.
 */
class GrowwScreenerCacheRepository(
  private val growwScreenerDao: GrowwScreenerDao
) {

  /**
   * Retrieves the last successful snapshot persisted in Room.
   * Returns null if no snapshot has been cached yet.
   */
  suspend fun getCachedSnapshot(): GrowwScreenerSnapshot? = withContext(Dispatchers.IO) {
    growwScreenerDao.getLatestSnapshot()?.toSnapshot()
  }

  /**
   * Observes the cached snapshot reactively from Room.
   */
  fun observeCachedSnapshot(): Flow<GrowwScreenerSnapshot?> {
    return growwScreenerDao.observeLatestSnapshot()
      .map { it?.toSnapshot() }
      .flowOn(Dispatchers.IO)
  }

  /**
   * Persists a newly fetched Groww screener snapshot to Room.
   */
  suspend fun saveSnapshot(snapshot: GrowwScreenerSnapshot) = withContext(Dispatchers.IO) {
    val entity = GrowwScreenerCacheEntity.fromSnapshot(snapshot)
    growwScreenerDao.insertOrUpdateSnapshot(entity)
  }

  /**
   * Clears the Room cache.
   */
  suspend fun clearCache() = withContext(Dispatchers.IO) {
    growwScreenerDao.clearAll()
  }
}
