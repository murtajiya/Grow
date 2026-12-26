package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineCacheDao {

    @Query("SELECT * FROM cached_watchlist ORDER BY syncedAtMillis DESC")
    fun observeCachedWatchlist(): Flow<List<CachedWatchlistEntity>>

    @Query("SELECT * FROM cached_watchlist ORDER BY syncedAtMillis DESC")
    suspend fun getCachedWatchlistOnce(): List<CachedWatchlistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchlistItems(items: List<CachedWatchlistEntity>)

    @Query("DELETE FROM cached_watchlist WHERE symbol NOT IN (:symbols)")
    suspend fun pruneWatchlistExcept(symbols: List<String>)

    @Query("DELETE FROM cached_watchlist")
    suspend fun clearWatchlist()

    @Transaction
    suspend fun replaceWatchlist(items: List<CachedWatchlistEntity>) {
        if (items.isEmpty()) {
            clearWatchlist()
        } else {
            upsertWatchlistItems(items)
            pruneWatchlistExcept(items.map { it.symbol })
        }
    }

    @Query("SELECT * FROM cached_screener_results WHERE screenerKey = :screenerKey LIMIT 1")
    fun observeScreenerResult(screenerKey: String): Flow<CachedScreenerResultEntity?>

    @Query("SELECT * FROM cached_screener_results ORDER BY syncedAtMillis DESC LIMIT 1")
    fun observeLatestScreenerResult(): Flow<CachedScreenerResultEntity?>

    @Query("SELECT * FROM cached_screener_results ORDER BY syncedAtMillis DESC LIMIT 1")
    suspend fun getLatestScreenerResultOnce(): CachedScreenerResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScreenerResult(entity: CachedScreenerResultEntity)

    @Query("SELECT * FROM cached_chart_candles WHERE symbol = :symbol AND periodKey = :periodKey LIMIT 1")
    suspend fun getChartCandles(symbol: String, periodKey: String): CachedChartCandlesEntity?

    @Query("SELECT * FROM cached_chart_candles WHERE symbol = :symbol")
    suspend fun getAllChartCandlesForSymbol(symbol: String): List<CachedChartCandlesEntity>

    @Query("SELECT * FROM cached_chart_candles")
    suspend fun getAllChartCandlesOnce(): List<CachedChartCandlesEntity>

    @Query("DELETE FROM cached_chart_candles WHERE symbol = :symbol AND periodKey = :periodKey")
    suspend fun deleteChartCandles(symbol: String, periodKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChartCandles(items: List<CachedChartCandlesEntity>)

    @Query("DELETE FROM cached_chart_candles WHERE syncedAtMillis < :olderThanMillis")
    suspend fun pruneStaleChartCandles(olderThanMillis: Long)

    @Query(
        "DELETE FROM cached_chart_candles WHERE (symbol || '|' || periodKey) NOT IN (" +
            "SELECT (symbol || '|' || periodKey) FROM cached_chart_candles ORDER BY syncedAtMillis DESC LIMIT :maxRows" +
            ")"
    )
    suspend fun pruneExcessChartCandles(maxRows: Int)

    @Query(
        "DELETE FROM cached_screener_results WHERE screenerKey NOT IN (" +
            "SELECT screenerKey FROM cached_screener_results ORDER BY syncedAtMillis DESC LIMIT :maxRows" +
            ")"
    )
    suspend fun pruneExcessScreenerResults(maxRows: Int)
}
