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

    @Transaction
    suspend fun replaceAllStocks(items: List<StockSnapshotEntity>) {
        clearAllStocks()
        items.chunked(500).forEach { batch ->
            upsertStocks(batch)
        }
    }

    @Query("SELECT * FROM index_snapshots")
    fun observeAllIndices(): Flow<List<IndexSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndices(items: List<IndexSnapshotEntity>)
}
