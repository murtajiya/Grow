package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.CachedStockEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StockDao {
  @Query("SELECT * FROM cached_stocks ORDER BY changePercent DESC")
  fun getAllStocksFlow(): Flow<List<CachedStockEntity>>

  @Query("SELECT * FROM cached_stocks ORDER BY changePercent DESC")
  suspend fun getAllStocksOnce(): List<CachedStockEntity>

  @Query("SELECT * FROM cached_stocks WHERE symbol = :symbol LIMIT 1")
  fun getStockBySymbolFlow(symbol: String): Flow<CachedStockEntity?>

  @Query("SELECT * FROM cached_stocks WHERE symbol = :symbol LIMIT 1")
  suspend fun getStockBySymbolOnce(symbol: String): CachedStockEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertStock(stock: CachedStockEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertStocks(stocks: List<CachedStockEntity>)

  @Query("DELETE FROM cached_stocks WHERE symbol = :symbol")
  suspend fun deleteStockBySymbol(symbol: String)

  @Query("DELETE FROM cached_stocks")
  suspend fun clearAllStocks()

  @Query("SELECT COUNT(*) FROM cached_stocks")
  suspend fun getStockCount(): Int
}
