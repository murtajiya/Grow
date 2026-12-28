package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object QualityStockStatus {
    const val ACTIVE = "ACTIVE"
    const val REMOVED = "REMOVED"
}

/**
 * Local Room cache storing passing stocks from the daily [Master Quality Screener] along with
 * their full static/fundamental metrics so Stage 2 custom screeners can evaluate intraday
 * signals using only lightweight Tier 1 live quotes (`LTP`, `Day %`, `Volume`, `Open`, `High`, `Low`).
 *
 * Previously saved stocks that fail a subsequent daily scan are marked [QualityStockStatus.REMOVED].
 */
@Entity(
    tableName = "quality_fundamental_stocks",
    indices = [
        Index(value = ["status", "evaluatedAtMillis"]),
        Index(value = ["lastRefreshedDate"])
    ]
)
data class QualityFundamentalStock(
    @PrimaryKey val symbol: String,
    val ticker: String,
    val companyName: String,
    val sector: String,
    val marketCapCr: Long,
    val pe: Double,
    val eps: Double?,
    val sharesOutstanding: Double?,
    val roe: Double,
    val roce: Double?,
    val salesGrowth: Double?,
    val profitGrowth: Double?,
    val qoqGrowthPct: Double,
    val qoqYoyGrowthPct: Double,
    val ttmGrowthPct: Double,
    val yoyGrowthPct: Double,
    val opm: Double?,
    val npm: Double?,
    val ebitda: Double?,
    val marginDeltaPct: Double?,
    val promoterHolding: Double?,
    val fiiHolding: Double?,
    val diiHolding: Double?,
    val promoterQoqPct: Double?,
    val fiiQoqPct: Double?,
    val diiQoqPct: Double?,
    val pdfLatestPct: Double?,
    val pdfQoqPct: Double?,
    val return1W: Double?,
    val return1M: Double?,
    val return3M: Double?,
    val return6M: Double?,
    val return1Y: Double?,
    val return3Y: Double? = null,
    val return5Y: Double?,
    val fsScore: Int,
    val rsScore: Int,
    val msScore: Int,
    val ssScore: Int?,
    val lastRefreshedDate: String = "",
    val evaluatedAtMillis: Long = 0L,
    val status: String = QualityStockStatus.ACTIVE,
    val opProfitQoqPct: Double? = null,
    val opProfitQoyPct: Double? = null,
    val opProfitTtmPct: Double? = null,
    val opProfitYoyPct: Double? = null,
    val patQoqPct: Double? = null,
    val patQoyPct: Double? = null,
    val patTtmPct: Double? = null,
    val patYoyPct: Double? = null,
    val growthBackfilledAtMillis: Long = 0L,
    val cagr3Y: Double? = null,
    val perf3YBackfilledAtMillis: Long = 0L,
    val shareholdingBackfilledAtMillis: Long = 0L
)
