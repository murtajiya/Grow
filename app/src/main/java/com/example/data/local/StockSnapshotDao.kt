package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface StockSnapshotDao {

    @Query("SELECT * FROM stock_snapshots")
    fun observeAllStocks(): Flow<List<StockSnapshotEntity>>

    @Query("SELECT * FROM stock_snapshots")
    suspend fun getAllStocksOnce(): List<StockSnapshotEntity>

    @Query("SELECT * FROM stock_snapshots WHERE symbol = :symbol LIMIT 1")
    fun observeStock(symbol: String): Flow<StockSnapshotEntity?>

    @Query("SELECT * FROM stock_snapshots WHERE symbol IN (:symbols)")
    suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStocks(items: List<StockSnapshotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStock(item: StockSnapshotEntity)

    @Query("DELETE FROM stock_snapshots")
    suspend fun clearAllStocks()

    @Query("UPDATE stock_snapshots SET perf3yPct = :perf3y WHERE symbol = :symbol AND (perf3yPct IS NULL OR perf3yPct != :perf3y)")
    suspend fun updatePerf3y(symbol: String, perf3y: Double)

    @Query("UPDATE stock_snapshots SET candlesJson = '[]', intradayCandlesJson = '[]', dailyCandlesJson = '[]'")
    suspend fun clearAllCandleBlobs()

    @Transaction
    suspend fun replaceAllStocks(items: List<StockSnapshotEntity>) {
        clearAllStocks()
        items.chunked(250).forEach { batch ->
            upsertStocks(batch)
        }
    }

    @Query("SELECT * FROM index_snapshots")
    fun observeAllIndices(): Flow<List<IndexSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndices(items: List<IndexSnapshotEntity>)
}
