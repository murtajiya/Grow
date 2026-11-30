package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.dao.GrowwScreenerDao
import com.example.data.local.dao.ScannerDao
import com.example.data.local.dao.StockDao
import com.example.data.local.dao.WatchlistDao
import com.example.data.local.entity.CachedScannerEntity
import com.example.data.local.entity.CachedStockEntity
import com.example.data.local.entity.GrowwScreenerCacheEntity
import com.example.data.local.entity.WatchlistFolderEntity
import com.example.data.local.entity.WatchlistTickerEntity

@Database(
  entities = [
    CachedScannerEntity::class,
    CachedStockEntity::class,
    WatchlistTickerEntity::class,
    GrowwScreenerCacheEntity::class,
    WatchlistFolderEntity::class
  ],
  version = 4,
  exportSchema = false
)
abstract class ChartinkDatabase : RoomDatabase() {
  abstract fun scannerDao(): ScannerDao
  abstract fun stockDao(): StockDao
  abstract fun watchlistDao(): WatchlistDao
  abstract fun growwScreenerDao(): GrowwScreenerDao

  companion object {
    @Volatile
    private var INSTANCE: ChartinkDatabase? = null

    fun getInstance(context: Context): ChartinkDatabase {
      return INSTANCE ?: synchronized(this) {
        val instance = Room.databaseBuilder(
          context.applicationContext,
          ChartinkDatabase::class.java,
          "chartink_scanner_cache.db"
        )
        .fallbackToDestructiveMigration()
        .build()
        INSTANCE = instance
        instance
      }
    }
  }
}
