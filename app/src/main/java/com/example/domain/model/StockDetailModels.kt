package com.example.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class PriceAlertType(val label: String, val conditionDescription: String) {
    BUY("Buy Target", "Notify when price drops to or below target"),
    SELL("Sell Target", "Notify when price rises to or above target")
}

@Immutable
@Serializable
data class StockPriceAlert(
    val id: String,
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val targetPrice: Double,
    val alertType: PriceAlertType,
    val isEnabled: Boolean = true,
    val isTriggered: Boolean = false,
    val triggeredPrice: Double? = null,
    val triggeredAtMillis: Long? = null,
    val createdAtMillis: Long = 0L
)

enum class DataFreshnessLevel(val label: String) {
    REAL_TIME("REAL-TIME"),
    DELAYED("DELAYED"),
    STALE("STALE")
}

@Immutable
data class DataFreshnessInfo(
    val level: DataFreshnessLevel,
    val label: String,
    val detail: String
)

enum class IndicatorVote(val label: String) {
    BUY("Buy"),
    NEUTRAL("Neutral"),
    SELL("Sell")
}

@Immutable
data class IndicatorSignalRow(
    val name: String,
    val valueText: String,
    val vote: IndicatorVote
)

@Immutable
data class TechnicalIndicatorBreakdown(
    val score: Int,
    val rating: ScoreRating,
    val oscillatorsSummary: ScoreRating,
    val movingAveragesSummary: ScoreRating,
    val oscBuyCount: Int,
    val oscNeutralCount: Int,
    val oscSellCount: Int,
    val maBuyCount: Int,
    val maNeutralCount: Int,
    val maSellCount: Int,
    val oscillators: List<IndicatorSignalRow>,
    val movingAverages: List<IndicatorSignalRow>
)

@Immutable
data class PnlGrowthRow(
    val metricName: String,
    val qoqPct: Double?,
    val qoyPct: Double?,
    val ttmYoyPct: Double?,
    val cagr3YPct: Double?,
    val cagr5YPct: Double?,
    val yoyPct: Double? = null
)

@Immutable
data class OtherFinancialMetrics(
    val opmPct: Double? = null,
    val ebitdaCr: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val peRatio: Double? = null,
    val pbRatio: Double? = null,
    val roePct: Double? = null,
    val rocePct: Double? = null,
    val debtToEquity: Double? = null,
    val epsTtm: Double? = null,
    val marketCapCr: Long? = null,
    val npmPct: Double? = null,
    val evToEbitda: Double? = null,
    val currentRatio: Double? = null,
    val dividendYieldPct: Double? = null,
    val opmTrendDeltaPct: Double? = null,
    val beta: Double? = null
)

@Immutable
data class ShareholdingRow(
    val holderGroup: String,
    val latestPct: Double?,
    val previousPct: Double?,
    val qoqChangePp: Double?
)

@Immutable
data class ShareholdingPatternData(
    val latestQuarterLabel: String? = null,
    val previousQuarterLabel: String? = null,
    val sourceLabel: String? = null,
    val rows: List<ShareholdingRow> = defaultEmptyShareholdingRows()
) {
    companion object {
        fun defaultEmptyShareholdingRows(): List<ShareholdingRow> = listOf(
            ShareholdingRow("Promoter", null, null, null),
            ShareholdingRow("FII", null, null, null),
            ShareholdingRow("DII", null, null, null),
            ShareholdingRow("Public", null, null, null)
        )
    }
}

enum class NewsSentiment(val label: String) {
    BULLISH("Bullish"),
    NEUTRAL("Neutral"),
    BEARISH("Bearish")
}

enum class NewsFeedSourceType(val label: String) {
    NSE_FILING("NSE Filing"),
    NEWS("News")
}

@Immutable
data class StockNewsArticle(
    val id: String,
    val title: String,
    val publisher: String,
    val link: String,
    val publishedAtSec: Long,
    val sentiment: NewsSentiment,
    val sentimentScore: Int,
    val sourceType: NewsFeedSourceType = NewsFeedSourceType.NEWS,
    val category: String = "",
    val displayDateText: String = ""
)

@Immutable
data class NewsSentimentSummary(
    val articles: List<StockNewsArticle> = emptyList(),
    val bullishCount: Int = 0,
    val neutralCount: Int = 0,
    val bearishCount: Int = 0,
    val overallScore: Int = 0,
    val overallSentiment: NewsSentiment = NewsSentiment.NEUTRAL,
    val briefSummary: String = "",
    val filingCount: Int = 0,
    val newsCount: Int = 0
)

@Immutable
data class AiFundamentalAnalysis(
    val symbol: String,
    val overallVerdict: String,
    val overallAssessment: String,
    val fundamentalDrivers: List<String>,
    val weaknesses: List<String>,
    val financialRisks: List<String>,
    val generatedAtMillis: Long
)

data class FinancialPeriodPoint(
    val epochSeconds: Long,
    val value: Double
)

@Immutable
data class StockDeepFinancialData(
    val pnlGrowthRows: List<PnlGrowthRow>,
    val metrics: OtherFinancialMetrics,
    val shareholding: ShareholdingPatternData,
    val sourceNote: String,
    val fetchedAtMillis: Long
)

data class PeerValuationSnapshot(
    val marketCapCr: Long? = null,
    val peRatio: Double? = null,
    val dividendYieldPct: Double? = null
)

@Immutable
data class PeerComparisonRow(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val sector: String,
    val isCurrentStock: Boolean,
    val technicalScore: Int,
    val fundamentalScore: Int,
    val returnScore: Int? = null,
    val fPercent: Double? = null,
    val shareholdingScore: Int? = null,
    val marginScore: Int? = null,
    val masScore: Int? = null,
    val totalScore: Int? = null,
    val compositeScore: Double = 0.0,
    val industry: String = "",
    val tags: List<String> = emptyList(),
    val yoyGrowthPct: Double? = null,
    val roePct: Double? = null,
    val rocePct: Double? = null,
    val peRatio: Double? = null,
    val marginDeltaPct: Double? = null,
    val changePct: Double? = null,
    val volumeChangePct: Double? = null,
    val downFrom52WHighPct: Double? = null,
    val upFrom52WLowPct: Double? = null,
    val marketCapCr: Long? = null
)

@Serializable
data class ChartIndicatorSettings(
    val selectedPeriodName: String = ChartPeriodTimeframe.D1.name,
    val selectedIntervalName: String? = null,
    val chartStyleName: String = ChartStyle.CANDLE.name,
    val showVwap: Boolean = false,
    val showSma20: Boolean = false,
    val showSma50: Boolean = false,
    val showEma10: Boolean = true,
    val showEma20: Boolean = true,
    val showEma50: Boolean = false,
    val showEma200: Boolean = false,
    val showVolume: Boolean = true,
    val showRsi: Boolean = false,
    val showMacd: Boolean = false,
    val showPivots: Boolean = true,
    val showPriceAxis: Boolean = true,
    val defaultsVersion: Int = 2
) {
    fun resolvedPeriod(): ChartPeriodTimeframe =
        ChartPeriodTimeframe.entries.firstOrNull { it.name == selectedPeriodName }
            ?: ChartPeriodTimeframe.D1

    fun resolvedInterval(): ChartCandleInterval? =
        selectedIntervalName?.let { name ->
            ChartCandleInterval.entries.firstOrNull { it.name == name }
        }

    fun resolvedChartStyle(): ChartStyle =
        ChartStyle.entries.firstOrNull { it.name == chartStyleName }
            ?: ChartStyle.CANDLE
}
