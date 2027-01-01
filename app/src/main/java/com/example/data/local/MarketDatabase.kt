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
        TierFreshnessEntity::class,
        QualityFundamentalStock::class,
        MarketPulseEventEntity::class,
        UnifiedVolumeGainerEntity::class,
        PortfolioAlertRuleEntity::class,
        AnalystRatingEntity::class,
        NotifiedNewsArticleEntity::class
    ],
    version = 24,
    exportSchema = false
)
abstract class MarketDatabase : RoomDatabase() {
    abstract fun stockSnapshotDao(): StockSnapshotDao
    abstract fun offlineCacheDao(): OfflineCacheDao
    abstract fun portfolioPdfDao(): PortfolioPdfDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun tierFreshnessDao(): TierFreshnessDao
    abstract fun qualityFundamentalStockDao(): QualityFundamentalStockDao
    abstract fun marketPulseEventDao(): MarketPulseEventDao
    abstract fun unifiedVolumeGainerDao(): UnifiedVolumeGainerDao
    abstract fun portfolioAlertRuleDao(): PortfolioAlertRuleDao
    abstract fun analystRatingDao(): AnalystRatingDao
    abstract fun notifiedNewsArticleDao(): NotifiedNewsArticleDao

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

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quality_universe` (
                        `symbol` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `sector` TEXT NOT NULL,
                        `marketCapCr` INTEGER NOT NULL,
                        `fsScore` INTEGER NOT NULL,
                        `rsScore` INTEGER NOT NULL,
                        `msScore` INTEGER NOT NULL,
                        `ssScore` INTEGER,
                        `peRatio` REAL NOT NULL,
                        `opmPct` REAL,
                        `npmPct` REAL,
                        `ebitdaMarginPct` REAL,
                        `status` TEXT NOT NULL,
                        `evaluatedAtMillis` INTEGER NOT NULL,
                        `scanDateIst` TEXT NOT NULL,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `quality_universe`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quality_fundamental_stocks` (
                        `symbol` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `sector` TEXT NOT NULL,
                        `marketCapCr` INTEGER NOT NULL,
                        `pe` REAL NOT NULL,
                        `eps` REAL,
                        `sharesOutstanding` REAL,
                        `roe` REAL NOT NULL,
                        `roce` REAL,
                        `salesGrowth` REAL,
                        `profitGrowth` REAL,
                        `qoqGrowthPct` REAL NOT NULL,
                        `qoqYoyGrowthPct` REAL NOT NULL,
                        `ttmGrowthPct` REAL NOT NULL,
                        `yoyGrowthPct` REAL NOT NULL,
                        `opm` REAL,
                        `npm` REAL,
                        `ebitda` REAL,
                        `marginDeltaPct` REAL,
                        `promoterHolding` REAL,
                        `fiiHolding` REAL,
                        `diiHolding` REAL,
                        `promoterQoqPct` REAL,
                        `fiiQoqPct` REAL,
                        `diiQoqPct` REAL,
                        `pdfLatestPct` REAL,
                        `pdfQoqPct` REAL,
                        `return1W` REAL,
                        `return1M` REAL,
                        `return3M` REAL,
                        `return6M` REAL,
                        `return1Y` REAL,
                        `return5Y` REAL,
                        `fsScore` INTEGER NOT NULL,
                        `rsScore` INTEGER NOT NULL,
                        `msScore` INTEGER NOT NULL,
                        `ssScore` INTEGER,
                        `lastRefreshedDate` TEXT NOT NULL,
                        `evaluatedAtMillis` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_snapshots_lastUpdatedMillis` ON `stock_snapshots` (`lastUpdatedMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_quality_fundamental_stocks_status_evaluatedAtMillis` ON `quality_fundamental_stocks` (`status`, `evaluatedAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_quality_fundamental_stocks_lastRefreshedDate` ON `quality_fundamental_stocks` (`lastRefreshedDate`)"
                )
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `opProfitQoqPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `opProfitQoyPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `opProfitTtmPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `opProfitYoyPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `patQoqPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `patQoyPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `patTtmPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `patYoyPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `growthBackfilledAtMillis` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stock_snapshots` ADD COLUMN `perf3yPct` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `return3Y` REAL")
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `cagr3Y` REAL")
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `perf3YBackfilledAtMillis` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `quality_fundamental_stocks` ADD COLUMN `shareholdingBackfilledAtMillis` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `market_pulse_events` (
                        `id` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `sentiment` TEXT NOT NULL,
                        `eventDateMillis` INTEGER NOT NULL,
                        `dateLabel` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `attachmentUrl` TEXT,
                        `isUpcoming` INTEGER NOT NULL DEFAULT 0,
                        `isRoutine` INTEGER NOT NULL DEFAULT 0,
                        `fetchedAtMillis` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_market_pulse_events_ticker_eventDateMillis` ON `market_pulse_events` (`ticker`, `eventDateMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_market_pulse_events_eventDateMillis` ON `market_pulse_events` (`eventDateMillis`)"
                )
            }
        }

        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `unified_volume_gainer_cache` (
                        `symbol` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `portfolio_alert_rules` (
                        `symbol` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL DEFAULT 1,
                        `tsFlipEnabled` INTEGER NOT NULL DEFAULT 1,
                        `vwapCrossEnabled` INTEGER NOT NULL DEFAULT 1,
                        `superTrendFlipEnabled` INTEGER NOT NULL DEFAULT 1,
                        `macdCrossEnabled` INTEGER NOT NULL DEFAULT 1,
                        `supportResistanceEnabled` INTEGER NOT NULL DEFAULT 1,
                        `volumeSurgeEnabled` INTEGER NOT NULL DEFAULT 1,
                        `volumeSurgeThreshold` INTEGER NOT NULL DEFAULT 70,
                        `momentumGainerEnabled` INTEGER NOT NULL DEFAULT 1,
                        `momentumThreshold` INTEGER NOT NULL DEFAULT 70,
                        `inNewsEnabled` INTEGER NOT NULL DEFAULT 1,
                        `goodNewsEnabled` INTEGER NOT NULL DEFAULT 1,
                        `badNewsEnabled` INTEGER NOT NULL DEFAULT 1,
                        `cooldownMinutes` INTEGER NOT NULL DEFAULT 30,
                        `updatedAtMillis` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `analyst_rating_cache` (
                        `symbol` TEXT NOT NULL,
                        `ratingCode` TEXT NOT NULL,
                        `recommendationMean` REAL,
                        `targetMeanPrice` REAL,
                        `strongBuyCount` INTEGER NOT NULL DEFAULT 0,
                        `buyCount` INTEGER NOT NULL DEFAULT 0,
                        `holdCount` INTEGER NOT NULL DEFAULT 0,
                        `sellCount` INTEGER NOT NULL DEFAULT 0,
                        `strongSellCount` INTEGER NOT NULL DEFAULT 0,
                        `totalAnalysts` INTEGER NOT NULL DEFAULT 0,
                        `sourceName` TEXT NOT NULL DEFAULT 'Consensus Feed',
                        `updatedAtMillis` INTEGER NOT NULL DEFAULT 0,
                        `lastAttemptedAtMillis` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notified_news_articles` (
                        `dedupKey` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `articleUrl` TEXT,
                        `notifiedAtMillis` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`dedupKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notified_news_articles_notifiedAtMillis` ON `notified_news_articles` (`notifiedAtMillis`)"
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
                    .addMigrations(
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
