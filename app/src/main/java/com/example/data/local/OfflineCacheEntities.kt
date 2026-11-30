package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_watchlist")
data class CachedWatchlistEntity(
    @PrimaryKey val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String,
    val sector: String,
    val marketCapCr: Long,
    val lastPrice: Double,
    val previousClose: Double,
    val changePercent: Double,
    val volume: Long,
    val weekAvgVolume: Long,
    val volumeVsWeekAvgPercent: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val openPrice: Double,
    val week52High: Double,
    val week52Low: Double,
    val technicalScore: Int,
    val technicalRatingName: String,
    val fundamentalScore: Int,
    val fundamentalRatingName: String,
    val signalName: String,
    val rsi14: Double,
    val vwap: Double,
    val isMacdBullish: Boolean,
    val syncedAtMillis: Long
)

@Entity(tableName = "cached_screener_results")
data class CachedScreenerResultEntity(
    @PrimaryKey val screenerKey: String,
    val screenerTitle: String,
    val timeframeName: String,
    val symbolsCsv: String,
    val totalMatchedCount: Int,
    val totalUniverseCount: Int,
    val filterSummary: String,
    val syncedAtMillis: Long
)

@Entity(
    tableName = "cached_chart_candles",
    primaryKeys = ["symbol", "periodKey"]
)
data class CachedChartCandlesEntity(
    val symbol: String,
    val periodKey: String,
    val candlesCompact: String,
    val previousClose: Double,
    val lastPrice: Double,
    val syncedAtMillis: Long
)
