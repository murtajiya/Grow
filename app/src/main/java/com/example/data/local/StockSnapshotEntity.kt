package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
data class SerializableCandle(
    val timestampSec: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long
)

@Entity(
    tableName = "stock_snapshots",
    indices = [Index(value = ["lastUpdatedMillis"])]
)
data class StockSnapshotEntity(
    @PrimaryKey val symbol: String,
    val lastPrice: Double,
    val previousClose: Double,
    val openPrice: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val week52High: Double,
    val week52Low: Double,
    val volume: Long,
    val weekAvgVolume: Long,
    val candlesJson: String,
    val lastUpdatedMillis: Long,
    val intradayCandlesJson: String = "[]",
    val dailyCandlesJson: String = "[]",
    val dailySyncedMillis: Long = 0L,
    val ticker: String = "",
    val companyName: String = "",
    val exchange: String = "NSE",
    val sector: String = "Others",
    val marketCapCr: Long = 0L,
    val oneDayAgoVolume: Long = 0L,
    val dailyWeekAvgVolume: Long = 0L,
    val fifteenDayAvgVolume: Long = 0L,
    val oneMonthAvgVolume: Long = 0L,
    val rsi14: Double = 50.0,
    val macdLine: Double = 0.0,
    val macdSignal: Double = 0.0,
    val vwap: Double = 0.0,
    val ema20: Double = 0.0,
    val ema50: Double = 0.0,
    val peRatio: Double = 22.0,
    val roePct: Double = 14.0,
    val qoqGrowthPct: Double = 0.0,
    val qoqYoyGrowthPct: Double = 0.0,
    val ttmGrowthPct: Double = 0.0,
    val yoyGrowthPct: Double = 0.0,
    val recAllDaily: Double? = null,
    val recAll1m: Double? = null,
    val recAll5m: Double? = null,
    val recAll15m: Double? = null,
    val recAll30m: Double? = null,
    val recAll1h: Double? = null,
    val recAll1w: Double? = null,
    val activeTimeframeName: String = "M5",
    val maBits5m: Long = 0L,
    val maBits15m: Long = 0L,
    val maBits30m: Long = 0L,
    val maBits1h: Long = 0L,
    val maBitsD1: Long = 0L,
    val maBitsW1: Long = 0L,
    val salesQoqGrowthPct: Double? = null,
    val salesQoqYoyGrowthPct: Double? = null,
    val salesTtmGrowthPct: Double? = null,
    val salesYoyGrowthPct: Double? = null,
    val profitQoqGrowthPct: Double? = null,
    val profitQoqYoyGrowthPct: Double? = null,
    val profitTtmGrowthPct: Double? = null,
    val profitYoyGrowthPct: Double? = null,
    val epsQoqGrowthPct: Double? = null,
    val epsQoqYoyGrowthPct: Double? = null,
    val epsTtmGrowthPct: Double? = null,
    val epsYoyGrowthPct: Double? = null,
    val ebitdaQoqGrowthPct: Double? = null,
    val ebitdaQoqYoyGrowthPct: Double? = null,
    val ebitdaTtmGrowthPct: Double? = null,
    val ebitdaYoyGrowthPct: Double? = null,
    val roicPct: Double? = null,
    val debtToEquity: Double? = null,
    val operatingMarginPct: Double? = null,
    val netMarginPct: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val perf1wPct: Double? = null,
    val perf1mPct: Double? = null,
    val perf3mPct: Double? = null,
    val perf6mPct: Double? = null,
    val perf1yPct: Double? = null,
    val perf3yPct: Double? = null,
    val perf5yPct: Double? = null,
    val eps: Double? = null,
    val sharesOutstanding: Double? = null
)

@Entity(tableName = "index_snapshots")
data class IndexSnapshotEntity(
    @PrimaryKey val symbol: String,
    val displayName: String,
    val price: Double,
    val previousClose: Double,
    val change: Double,
    val changePercent: Double,
    val lastUpdatedMillis: Long
)
