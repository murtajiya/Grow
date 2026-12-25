package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        StockSnapshotEntity::class,
        IndexSnapshotEntity::class,
        CachedWatchlistEntity::class,
        CachedScreenerResultEntity::class,
        CachedChartCandlesEntity::class,
        PortfolioPdfEntity::class,
        RecentSearchEntity::class,
        TierFreshnessEntity::class
    ],
    version = 12,
    exportSchema = false
)
abstract class MarketDatabase : RoomDatabase() {
    abstract fun stockSnapshotDao(): StockSnapshotDao
    abstract fun offlineCacheDao(): OfflineCacheDao
    abstract fun portfolioPdfDao(): PortfolioPdfDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun tierFreshnessDao(): TierFreshnessDao

    companion object {
        @Volatile
        private var INSTANCE: MarketDatabase? = null

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recent_search_queries` (
                        `normalizedKey` TEXT NOT NULL,
                        `queryText` TEXT NOT NULL,
                        `entryType` TEXT NOT NULL,
                        `targetId` TEXT,
                        `subtitle` TEXT,
                        `timestampMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`normalizedKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf1wPct` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf1mPct` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf3mPct` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf6mPct` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf1yPct` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf5yPct` REAL")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `ebitdaMarginPct` REAL")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `eps` REAL")
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `sharesOutstanding` REAL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tier_freshness` (
                        `symbol` TEXT NOT NULL,
                        `tier` TEXT NOT NULL,
                        `fetchedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`symbol`, `tier`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): MarketDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MarketDatabase::class.java,
                    "intraday_pulse_cache.db"
                )
                    .addMigrations(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
