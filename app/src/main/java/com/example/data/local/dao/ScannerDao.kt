package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.local.entity.CachedScannerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScannerDao {
  @Query("SELECT * FROM cached_scanners ORDER BY cachedAtMillis DESC")
  fun getAllScannersFlow(): Flow<List<CachedScannerEntity>>

  @Query("SELECT * FROM cached_scanners ORDER BY cachedAtMillis DESC")
  suspend fun getAllScannersOnce(): List<CachedScannerEntity>

  @Query("SELECT * FROM cached_scanners WHERE dashboardId = :dashboardId ORDER BY cachedAtMillis DESC")
  fun getScannersForDashboardFlow(dashboardId: String): Flow<List<CachedScannerEntity>>

  @Query("SELECT * FROM cached_scanners WHERE dashboardId = :dashboardId ORDER BY cachedAtMillis DESC")
  suspend fun getScannersForDashboardOnce(dashboardId: String): List<CachedScannerEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertScanner(scanner: CachedScannerEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertScanners(scanners: List<CachedScannerEntity>)

  @Query("DELETE FROM cached_scanners WHERE dashboardId = :dashboardId")
  suspend fun deleteScannersForDashboard(dashboardId: String)

  @Query("DELETE FROM cached_scanners WHERE id = :id")
  suspend fun deleteScannerById(id: String)

  @Query("DELETE FROM cached_scanners")
  suspend fun clearAllScanners()

  @Transaction
  suspend fun replaceDashboardScanners(dashboardId: String, scanners: List<CachedScannerEntity>) {
    deleteScannersForDashboard(dashboardId)
    insertScanners(scanners)
  }

  @Query("SELECT COUNT(*) FROM cached_scanners")
  suspend fun getScannerCount(): Int
}
