package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.WatchlistFolderEntity
import com.example.data.local.entity.WatchlistTickerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchlistDao {
  @Query("SELECT * FROM watchlist_tickers ORDER BY addedAtMillis DESC")
  fun getAllWatchlistTickersFlow(): Flow<List<WatchlistTickerEntity>>

  @Query("SELECT * FROM watchlist_tickers ORDER BY addedAtMillis DESC")
  suspend fun getAllWatchlistTickersOnce(): List<WatchlistTickerEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTicker(ticker: WatchlistTickerEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTickers(tickers: List<WatchlistTickerEntity>)

  @Query("DELETE FROM watchlist_tickers WHERE symbol = :symbol")
  suspend fun deleteTickerBySymbol(symbol: String)

  @Query("DELETE FROM watchlist_tickers")
  suspend fun clearAllTickers()

  @Query("SELECT * FROM watchlist_folders ORDER BY createdAtMillis ASC")
  fun getAllFoldersFlow(): Flow<List<WatchlistFolderEntity>>

  @Query("SELECT * FROM watchlist_folders ORDER BY createdAtMillis ASC")
  suspend fun getAllFoldersOnce(): List<WatchlistFolderEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertFolder(folder: WatchlistFolderEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertFolders(folders: List<WatchlistFolderEntity>)

  @Query("DELETE FROM watchlist_folders WHERE id = :id")
  suspend fun deleteFolderById(id: String)

  @Query("DELETE FROM watchlist_folders")
  suspend fun clearAllFolders()
}
