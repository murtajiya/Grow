package com.example.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class GrowwScreenerTab(val label: String, val subtitle: String) {
    INTRADAY("Intraday", "NSE intraday setups & scanners"),
    MOST_BOUGHT("Most Bought", "Most bought stocks on Groww"),
    MTF_MOST_TRADED("MTF Most Traded", "Top Margin Trading Facility stocks"),
    VOLUME_SHOCKERS("Volume Shockers", "Unusual volume spikes vs 1W avg")
}

enum class MarketCapCategory(val label: String) {
    LARGE("Large Cap"),
    MID("Mid Cap"),
    SMALL("Small Cap")
}

enum class MarketCapMinFilter(val label: String, val minCrores: Long) {
    ALL("Any Market Cap", 0L),
    ABOVE_1000_CR("MCap > ₹1,000 Cr", 1_000L),
    ABOVE_25000_CR("MCap > ₹25,000 Cr", 25_000L),
    ABOVE_100000_CR("MCap > ₹1,00,000 Cr", 100_000L)
}

enum class ConditionLogic(val label: String, val shortLabel: String) {
    AND("AND (Match All Conditions)", "AND"),
    OR("OR (Match Any Condition)", "OR")
}

enum class ConditionMatchMode(val label: String, val shortLabel: String) {
    ALL("Match ALL", "ALL"),
    ANY("Match ANY", "ANY"),
    AT_LEAST_N("At least N", "ANY N")
}

@Serializable
enum class RuleComparisonOperator(val symbol: String, val label: String) {
    GREATER_THAN(">", ">"),
    LESS_THAN("<", "<"),
    BETWEEN("between", "between")
}

@Serializable
enum class PdfComparisonOperator(val symbol: String, val label: String) {
    GREATER_THAN_OR_EQUAL("≥", "≥"),
    GREATER_THAN(">", ">"),
    LESS_THAN_OR_EQUAL("≤", "≤"),
    LESS_THAN("<", "<")
}

@Immutable
@Serializable
data class ShareholdingPdfMetric(
    val latestPdfPct: Double,
    val previousPdfPct: Double,
    val qoqChangePct: Double,
    val promoterLatestPct: Double? = null,
    val fiiLatestPct: Double? = null,
    val diiLatestPct: Double? = null,
    val promoterPreviousPct: Double? = null,
    val fiiPreviousPct: Double? = null,
    val diiPreviousPct: Double? = null,
    val promoterQoqPct: Double? = null,
    val fiiQoqPct: Double? = null,
    val diiQoqPct: Double? = null,
    val latestQuarterLabel: String? = null,
    val previousQuarterLabel: String? = null,
    val fetchedAtMillis: Long = 0L
)

@Serializable
enum class ShareholdingScoreRating(val label: String, val shortCode: String) {
    STRONG("Strong", "S"),
    GOOD("Good", "G"),
    CAUTION("Average", "A"),
    WEAK("Weak", "W")
}

@Immutable
@Serializable
data class ShareholdingScoreSummary(
    val score: Int = 50,
    val rating: ShareholdingScoreRating = ShareholdingScoreRating.CAUTION,
    val promoterLatestPct: Double? = null,
    val promoterQoqPct: Double? = null,
    val fiiLatestPct: Double? = null,
    val fiiQoqPct: Double? = null,
    val diiLatestPct: Double? = null,
    val diiQoqPct: Double? = null,
    val publicLatestPct: Double? = null,
    val publicQoqPct: Double? = null,
    val pdfLatestPct: Double? = null,
    val pdfQoqPct: Double? = null,
    val latestQuarterLabel: String? = null,
    val previousQuarterLabel: String? = null,
    val hasData: Boolean = false,
    val tierLabel: String? = null
) {
    val displayTierLabel: String
        get() = tierLabel?.takeIf { it.isNotBlank() } ?: rating.label
}

@Serializable
enum class MarginScoreRating(val label: String, val shortCode: String) {
    STRONG("Strong", "S"),
    GOOD("Good", "G"),
    MODERATE("Moderate", "M"),
    WEAK("Weak", "W")
}

@Immutable
@Serializable
data class MarginScoreSummary(
    val score: Int = 50,
    val rating: MarginScoreRating = MarginScoreRating.MODERATE,
    val opmPct: Double? = null,
    val npmPct: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val marginDeltaPct: Double? = null,
    val sectorAvgOpmPct: Double? = null,
    val opmVsSectorPct: Double? = null,
    val hasData: Boolean = false
)

@Serializable
enum class ShareholdingQoqMetric(val label: String, val shortLabel: String) {
    FII_QOQ("QoQ FII%", "FII"),
    DII_QOQ("QoQ DII%", "DII"),
    PROMOTER_QOQ("QoQ PR%", "PR"),
    PDF_F_PCT("F% (P+F+D)", "F%")
}

@Serializable
data class ShareholdingQoqConditionRule(
    val id: String,
    val metric: ShareholdingQoqMetric,
    val operator: PdfComparisonOperator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
    val thresholdPct: Double = 0.0,
    val enabled: Boolean = false
)

fun defaultShareholdingQoqRules(): List<ShareholdingQoqConditionRule> = listOf(
    ShareholdingQoqConditionRule(
        id = "sh_fii_qoq",
        metric = ShareholdingQoqMetric.FII_QOQ,
        operator = PdfComparisonOperator.GREATER_THAN,
        thresholdPct = 0.0,
        enabled = false
    ),
    ShareholdingQoqConditionRule(
        id = "sh_dii_qoq",
        metric = ShareholdingQoqMetric.DII_QOQ,
        operator = PdfComparisonOperator.GREATER_THAN,
        thresholdPct = 0.0,
        enabled = false
    ),
    ShareholdingQoqConditionRule(
        id = "sh_pr_qoq",
        metric = ShareholdingQoqMetric.PROMOTER_QOQ,
        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
        thresholdPct = 0.0,
        enabled = false
    ),
    ShareholdingQoqConditionRule(
        id = "sh_pdf_f_pct",
        metric = ShareholdingQoqMetric.PDF_F_PCT,
        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
        thresholdPct = 0.0,
        enabled = false
    )
)

@Serializable
enum class MarginFilterMetric(val label: String, val shortLabel: String, val unitSuffix: String) {
    MARGIN_SCORE("Margin Score (MS)", "MS", ""),
    OPM_PCT("OPM%", "OPM%", "%"),
    NPM_PCT("NPM%", "NPM%", "%"),
    EBITDA_PCT("EBITDA%", "EBITDA%", "%"),
    MARGIN_DELTA_PCT("Margin Δ%", "Δ%", "%")
}

@Serializable
data class MarginScoreConditionRule(
    val id: String,
    val metric: MarginFilterMetric,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val threshold: Double = 60.0,
    val enabled: Boolean = false
)

fun defaultMarginScoreRules(): List<MarginScoreConditionRule> = listOf(
    MarginScoreConditionRule(
        id = "ms_score",
        metric = MarginFilterMetric.MARGIN_SCORE,
        operator = RuleComparisonOperator.GREATER_THAN,
        threshold = 60.0,
        enabled = false
    ),
    MarginScoreConditionRule(
        id = "ms_opm",
        metric = MarginFilterMetric.OPM_PCT,
        operator = RuleComparisonOperator.GREATER_THAN,
        threshold = 15.0,
        enabled = false
    ),
    MarginScoreConditionRule(
        id = "ms_npm",
        metric = MarginFilterMetric.NPM_PCT,
        operator = RuleComparisonOperator.GREATER_THAN,
        threshold = 10.0,
        enabled = false
    ),
    MarginScoreConditionRule(
        id = "ms_ebitda",
        metric = MarginFilterMetric.EBITDA_PCT,
        operator = RuleComparisonOperator.GREATER_THAN,
        threshold = 18.0,
        enabled = false
    ),
    MarginScoreConditionRule(
        id = "ms_delta",
        metric = MarginFilterMetric.MARGIN_DELTA_PCT,
        operator = RuleComparisonOperator.GREATER_THAN,
        threshold = 0.0,
        enabled = false
    )
)

@Serializable
enum class UnifiedScoreMetric(val label: String, val shortLabel: String) {
    TOT("Overall Stock Score (OSS)", "OSS"),
    TS("Technical Score (TS)", "TS"),
    FS("Fundamental Score (FS)", "FS"),
    RS("Relative Strength (RS)", "RS"),
    SS("Shareholding Score (SS)", "SS"),
    MS("Margin Score (MS)", "MS"),
    MAS("Technical Score (TS — legacy MAS)", "TS")
}

@Serializable
data class UnifiedScoreGateRule(
    val id: String,
    val metric: UnifiedScoreMetric,
    val operator: PriceMaComparisonOperator = PriceMaComparisonOperator.GT,
    val threshold: Double = 60.0,
    val enabled: Boolean = true
)

fun defaultUnifiedScoreGateRules(idPrefix: String = "usg"): List<UnifiedScoreGateRule> = listOf(
    UnifiedScoreGateRule(
        id = "${idPrefix}_tot",
        metric = UnifiedScoreMetric.TOT,
        operator = PriceMaComparisonOperator.GT,
        threshold = 65.0,
        enabled = true
    ),
    UnifiedScoreGateRule(
        id = "${idPrefix}_ts",
        metric = UnifiedScoreMetric.TS,
        operator = PriceMaComparisonOperator.GT,
        threshold = 60.0,
        enabled = true
    ),
    UnifiedScoreGateRule(
        id = "${idPrefix}_fs",
        metric = UnifiedScoreMetric.FS,
        operator = PriceMaComparisonOperator.GT,
        threshold = 60.0,
        enabled = true
    ),
    UnifiedScoreGateRule(
        id = "${idPrefix}_rs",
        metric = UnifiedScoreMetric.RS,
        operator = PriceMaComparisonOperator.GT,
        threshold = 55.0,
        enabled = true
    ),
    UnifiedScoreGateRule(
        id = "${idPrefix}_ss",
        metric = UnifiedScoreMetric.SS,
        operator = PriceMaComparisonOperator.GT,
        threshold = 50.0,
        enabled = true
    ),
    UnifiedScoreGateRule(
        id = "${idPrefix}_ms",
        metric = UnifiedScoreMetric.MS,
        operator = PriceMaComparisonOperator.GT,
        threshold = 60.0,
        enabled = true
    )
)

@Serializable
enum class ReturnScoreRating(val label: String, val shortCode: String) {
    STRONG("Strong", "S"),
    MODERATE("Moderate", "M"),
    WEAK("Weak", "W")
}

@Serializable
enum class ReturnPeriod(val label: String, val shortLabel: String) {
    D1("1D%", "1D"),
    W1("1W%", "1W"),
    M1("1M%", "1M"),
    M3("3M%", "3M"),
    M6("6M%", "6M"),
    Y1("1Y%", "1Y"),
    Y3("3Y%", "3Y"),
    Y5("5Y%", "5Y")
}

@Immutable
@Serializable
data class ReturnScoreSummary(
    val return1D: Double? = null,
    val return1W: Double? = null,
    val return1M: Double? = null,
    val return3M: Double? = null,
    val return6M: Double? = null,
    val return1Y: Double? = null,
    val return3Y: Double? = null,
    val return5Y: Double? = null,
    val returnAll: Double? = null,
    val returnScore: Int = 50,
    val rating: ReturnScoreRating = ReturnScoreRating.MODERATE,
    val hasAnyMultiPeriodData: Boolean = false
) {
    /**
     * Compound Annual Growth Rate over 3 years computed locally from [return3Y]:
     * `((1 + return3Y / 100)^(1/3) - 1) * 100`, only when `1 + return3Y / 100 > 0`.
     */
    val cagr3Y: Double?
        get() = return3Y?.takeIf { it.isFinite() }?.let { r3 ->
            val factor = 1.0 + r3 / 100.0
            if (factor > 0.0) (Math.pow(factor, 1.0 / 3.0) - 1.0) * 100.0 else null
        }

    /**
     * Compound Annual Growth Rate over 5 years computed locally from [return5Y]:
     * `((1 + return5Y / 100)^(1/5) - 1) * 100`, only when `1 + return5Y / 100 > 0`.
     */
    val cagr5Y: Double?
        get() = return5Y?.takeIf { it.isFinite() }?.let { r5 ->
            val factor = 1.0 + r5 / 100.0
            if (factor > 0.0) (Math.pow(factor, 1.0 / 5.0) - 1.0) * 100.0 else null
        }

    fun valueFor(period: ReturnPeriod): Double? = when (period) {
        ReturnPeriod.D1 -> return1D
        ReturnPeriod.W1 -> return1W
        ReturnPeriod.M1 -> return1M
        ReturnPeriod.M3 -> return3M
        ReturnPeriod.M6 -> return6M
        ReturnPeriod.Y1 -> return1Y
        ReturnPeriod.Y3 -> return3Y
        ReturnPeriod.Y5 -> return5Y
    }
}

@Serializable
data class ReturnPeriodConditionRule(
    val id: String,
    val period: ReturnPeriod,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val thresholdPercent: Double = 0.0,
    val enabled: Boolean = false
)

fun defaultReturnPeriodRules(): List<ReturnPeriodConditionRule> = listOf(
    ReturnPeriodConditionRule(id = "ret_1d", period = ReturnPeriod.D1, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_1w", period = ReturnPeriod.W1, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_1m", period = ReturnPeriod.M1, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_3m", period = ReturnPeriod.M3, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_6m", period = ReturnPeriod.M6, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_1y", period = ReturnPeriod.Y1, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_3y", period = ReturnPeriod.Y3, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false),
    ReturnPeriodConditionRule(id = "ret_5y", period = ReturnPeriod.Y5, operator = RuleComparisonOperator.GREATER_THAN, thresholdPercent = 0.0, enabled = false)
)

@Serializable
data class MarketCapConditionRule(
    val id: String,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val minCr: Double = 1000.0,
    val maxCr: Double = 50000.0,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true
)

fun defaultMarketCapRules(): List<MarketCapConditionRule> = listOf(
    MarketCapConditionRule(
        id = "mcap_1",
        operator = RuleComparisonOperator.GREATER_THAN,
        minCr = 1000.0,
        maxCr = 50000.0,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

@Serializable
data class Week52ConditionRule(
    val id: String,
    val timeframe: ChartTimeframe = ChartTimeframe.D1,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val thresholdPercent: Double = 5.0,
    val maxThresholdPercent: Double = 30.0,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true
)

fun defaultDown52WHighRules(): List<Week52ConditionRule> = listOf(
    Week52ConditionRule(
        id = "h52_1",
        timeframe = ChartTimeframe.D1,
        operator = RuleComparisonOperator.GREATER_THAN,
        thresholdPercent = 5.0,
        maxThresholdPercent = 30.0,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

fun defaultUp52WLowRules(): List<Week52ConditionRule> = listOf(
    Week52ConditionRule(
        id = "l52_1",
        timeframe = ChartTimeframe.D1,
        operator = RuleComparisonOperator.GREATER_THAN,
        thresholdPercent = 15.0,
        maxThresholdPercent = 60.0,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

enum class PriceRangeFilter(
    val label: String,
    val minPrice: Double?,
    val maxPrice: Double?
) {
    UNDER_100("Under ₹100", null, 100.0),
    FROM_100_TO_500("₹100 – ₹500", 100.0, 500.0),
    FROM_500_TO_1500("₹500 – ₹1,500", 500.0, 1_500.0),
    FROM_1500_TO_5000("₹1,500 – ₹5,000", 1_500.0, 5_000.0),
    ABOVE_5000("Above ₹5,000", 5_000.0, null)
}

enum class ScreenerPreset(val label: String) {
    ALL_ACTIVE("All Active"),
    TOP_GAINERS("Top Gainers"),
    TOP_LOSERS("Top Losers"),
    VOLUME_SHOCKERS("Volume Shockers"),
    BREAKOUTS("Breakouts"),
    NEAR_DAY_HIGH("Near Day High"),
    STRONG_BUY_TS("Strong Buy (TS)"),
    STRONG_FUNDAMENTALS("High FS"),
    ABOVE_VWAP("Above VWAP"),
    VWAP_BREAKOUT("VWAP Breakout"),
    RSI_BULLISH("RSI > 60"),
    RSI_OVERSOLD_REVERSAL("RSI < 35"),
    MACD_BULLISH_CROSS("MACD Bullish"),
    EMA_20_ABOVE_50("EMA 20 > 50"),
    BULLISH_CONFLUENCE("Bullish Trio"),
    VOLUME_VWAP_SURGE("Vol + VWAP")
}

enum class ScreenerViewMode(val label: String) {
    CARDS("Cards"),
    TABLE("Table")
}

enum class SortOption(val label: String) {
    CHANGE_DESC("% Change (High-Low)"),
    CHANGE_ASC("% Change (Low-High)"),
    VOL_WEEK_AVG_DESC("Vol 1W% (High-Low)"),
    VG_SCORE_DESC("MVG Score (High-Low)"),
    VG_1M_DESC("MVG 1m (High-Low)"),
    VG_5M_DESC("MVG 5m (High-Low)"),
    VG_10M_DESC("MVG 10m (High-Low)"),
    VG_15M_DESC("MVG 15m (High-Low)"),
    VG_30M_DESC("MVG 30m (High-Low)"),
    VG_1H_DESC("MVG 1h (High-Low)"),
    VG_D_DESC("MVG Daily (High-Low)"),
    VG_W_DESC("MVG Weekly (High-Low)"),
    TRADED_VALUE_DESC("Traded Value (High-Low)"),
    POPULARITY_DESC("Most Bought Rank"),
    DOWN_52W_HIGH_DESC("H% (Closest to 52W High)"),
    UP_52W_LOW_DESC("L% (Up from 52W Low)"),
    TECH_SCORE_DESC("TS (High-Low)"),
    FUND_SCORE_DESC("FS (High-Low)"),
    RETURN_SCORE_DESC("RS (High-Low)"),
    PDF_CHANGE_DESC("F% (PDF QoQ)"),
    VOLUME_DESC("Volume (High-Low)"),
    RSI_DESC("RSI (High-Low)"),
    PRICE_DESC("Price (High-Low)")
}

enum class HoldingSortField(val label: String) {
    DEFAULT("Added"),
    PERCENT_GAIN("% Gain"),
    DAY_CHANGE("Day %"),
    VG_SCORE("VG Score"),
    COMBINED_SCORE("TS+FS+RS"),
    PRICE("Price"),
    SYMBOL("Symbol")
}

data class HoldingSortState(
    val field: HoldingSortField = HoldingSortField.DEFAULT,
    val descending: Boolean = true
) {
    fun nextFor(clickedField: HoldingSortField): HoldingSortState {
        if (clickedField == HoldingSortField.DEFAULT) {
            return HoldingSortState(HoldingSortField.DEFAULT, descending = true)
        }
        return if (field == clickedField) {
            copy(descending = !descending)
        } else {
            HoldingSortState(
                field = clickedField,
                descending = clickedField != HoldingSortField.SYMBOL
            )
        }
    }
}

enum class ChangePercentFilter(val label: String) {
    ALL("Any % Chg"),
    UP_2_PLUS("> +2%"),
    POSITIVE("> 0%"),
    NEGATIVE("< 0%"),
    DOWN_2_PLUS("< -2%")
}

enum class VolumeWeekAvgFilter(val label: String) {
    ALL("Any Vol 1W%"),
    ABOVE_AVG("> 0% (Above 1W Avg)"),
    SURGE_50("> +50%"),
    SURGE_100("> +100% (2x)"),
    SURGE_200("> +200% (3x)"),
    BELOW_AVG("< 0%")
}

enum class Week52HighFilter(val label: String) {
    ALL("Any H%"),
    NEAR_HIGH("Within 5% (H% >= -5%)"),
    PULLBACK_5_15("5% to 15% Down"),
    DEEP_DISCOUNT("> 15% Down")
}

enum class Week52LowFilter(val label: String) {
    ALL("Any L%"),
    NEAR_LOW("Within 15% (L% <= +15%)"),
    RECOVERY_15_40("15% to 40% Up"),
    STRONG_UPTREND("> 40% Up")
}

enum class ScoreRating(val shortCode: String, val label: String) {
    STRONG_BUY("SB", "Strong Buy"),
    BUY("B", "Buy"),
    NEUTRAL("N", "Neutral"),
    SELL("S", "Sell"),
    STRONG_SELL("SS", "Strong Sell")
}

enum class ScoreFilter(val label: String) {
    ALL("Any Score"),
    STRONG_BUY("Strong Buy (SB)"),
    BUY_OR_BETTER("Buy & Strong Buy (B/SB)"),
    NEUTRAL("Neutral (N)"),
    SELL_OR_WORSE("Sell & Strong Sell (S/SS)")
}

enum class VolumeComparisonMetric(
    val label: String,
    val shortLabel: String,
    val multiplier: Double
) {
    TWO_X_1D_AGO("Current vol > 2× 1-day-ago vol", "> 2× 1D Ago", 2.0),
    ONE_FIVE_X_1W_AVG("Current vol > 1.5× 1-week avg vol", "> 1.5× 1W Avg", 1.5),
    ONE_FIVE_X_15D_AVG("Current vol > 1.5× 15-day avg vol", "> 1.5× 15D Avg", 1.5),
    ONE_FIVE_X_1M_AVG("Current vol > 1.5× 1-month avg vol", "> 1.5× 1M Avg", 1.5),
    SURGE_50_1W("Volume surge > +50% (1W avg)", "> +50% 1W", 1.5),
    SURGE_100_1W("Volume surge > +100% (1W avg)", "> +100% 1W", 2.0),
    SURGE_200_1W("Volume surge > +200% (1W avg)", "> +200% 1W", 3.0)
}

enum class FundamentalQualityTier(
    val label: String,
    val minScore: Int,
    val maxScore: Int
) {
    ABOVE_AVERAGE("Above Average", 45, 59),
    GOOD("Good", 60, 74),
    VERY_GOOD("Very Good", 75, 84),
    EXCELLENT("Excellent", 85, 100)
}

@Serializable
enum class FundamentalGrowthMetric(
    val label: String,
    val shortLabel: String,
    val periodHint: String,
    val isPercent: Boolean = true
) {
    QOQ("QoQ Growth", "QoQ", "Sequential Qtr"),
    QOQ_YOY("QOQ Growth", "QOQ (YoY)", "Same Qtr YoY"),
    TTM("TTM Growth", "TTM", "Trailing 12M YoY"),
    YOY("YoY Growth", "YoY", "Annual FY YoY"),
    FS_SCORE("FS Score (0–100)", "FS Score", "Exact 0–100", isPercent = false),
    PEG_RATIO("PEG Ratio", "PEG", "PE / EPS Growth", isPercent = false),
    REVENUE_QOQ("Revenue Growth QoQ", "Rev QoQ", "Sequential Qtr"),
    REVENUE_YOY("Revenue Growth YoY", "Rev YoY", "Annual FY YoY"),
    PAT_QOQ("PAT Growth QoQ", "PAT QoQ", "Sequential Qtr"),
    PAT_YOY("PAT Growth YoY", "PAT YoY", "Annual FY YoY"),
    EPS_TTM("EPS Growth TTM", "EPS TTM", "Trailing 12M YoY"),
    EPS_YOY("EPS Growth YoY", "EPS YoY", "Annual FY YoY")
}

@Serializable
data class FundamentalGrowthConditionRule(
    val id: String,
    val metric: FundamentalGrowthMetric,
    val minGrowthPercent: Double = 10.0,
    val enabled: Boolean = false,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val maxGrowthPercent: Double = 50.0,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val inclusive: Boolean = false,
    val ignoreNa: Boolean = false
)

fun defaultFundamentalGrowthRules(): List<FundamentalGrowthConditionRule> = listOf(
    FundamentalGrowthConditionRule(
        id = "fg_qoq",
        metric = FundamentalGrowthMetric.QOQ,
        minGrowthPercent = 10.0,
        enabled = false
    ),
    FundamentalGrowthConditionRule(
        id = "fg_qoq_yoy",
        metric = FundamentalGrowthMetric.QOQ_YOY,
        minGrowthPercent = 10.0,
        enabled = false
    ),
    FundamentalGrowthConditionRule(
        id = "fg_ttm",
        metric = FundamentalGrowthMetric.TTM,
        minGrowthPercent = 10.0,
        enabled = false
    ),
    FundamentalGrowthConditionRule(
        id = "fg_yoy",
        metric = FundamentalGrowthMetric.YOY,
        minGrowthPercent = 10.0,
        enabled = false
    )
)

@Serializable
enum class VolumeGainerPresetMetric(
    val label: String,
    val shortLabel: String,
    val defaultThreshold: Double,
    val smaPeriod: Int,
    val isPercent: Boolean = true,
    val vgTimeframeKey: String? = null
) {
    PREV_PCT("Pre V %", "Pre V %", 50.0, 1, true),
    SMA_5_PCT("SMA 5 %", "SMA 5 %", 80.0, 5, true),
    SMA_10_PCT("SMA 10 %", "SMA 10 %", 80.0, 10, true),
    SMA_20_PCT("SMA 20 %", "SMA 20 %", 100.0, 20, true),
    SMA_30_PCT("SMA 30 %", "SMA 30 %", 100.0, 30, true),
    SMA_50_PCT("SMA 50 %", "SMA 50 %", 100.0, 50, true),
    SMA_100_PCT("SMA 100 %", "SMA 100 %", 100.0, 100, true),
    SMA_200_PCT("SMA 200 %", "SMA 200 %", 100.0, 200, true),
    VG_SCORE("VG Score", "VG Score", 70.0, 20, false),
    VG_SCORE_1M("VG 1m", "VG 1m", 65.0, 20, false, "1m"),
    VG_SCORE_5M("VG 5m", "VG 5m", 65.0, 20, false, "5m"),
    VG_SCORE_10M("VG 10m", "VG 10m", 65.0, 20, false, "10m"),
    VG_SCORE_15M("VG 15m", "VG 15m", 65.0, 20, false, "15m"),
    VG_SCORE_30M("VG 30m", "VG 30m", 65.0, 20, false, "30m"),
    VG_SCORE_1H("VG 1H", "VG 1H", 65.0, 20, false, "1H"),
    VG_SCORE_D("VG D", "VG D", 65.0, 20, false, "D"),
    VG_SCORE_W("VG W", "VG W", 65.0, 20, false, "W");

    val isMtfVgScore: Boolean get() = vgTimeframeKey != null

    companion object {
        val legacyPresets: List<VolumeGainerPresetMetric> = entries.filter { !it.isMtfVgScore }
        val mtfVgPresets: List<VolumeGainerPresetMetric> = entries.filter { it.isMtfVgScore }

        fun fromVgTimeframeKey(key: String): VolumeGainerPresetMetric = when (key.trim().uppercase(java.util.Locale.US)) {
            "1M" -> VG_SCORE_1M
            "5M" -> VG_SCORE_5M
            "10M" -> VG_SCORE_10M
            "15M" -> VG_SCORE_15M
            "30M" -> VG_SCORE_30M
            "1H", "60M" -> VG_SCORE_1H
            "1D", "D", "DAILY" -> VG_SCORE_D
            "1W", "W", "WEEKLY" -> VG_SCORE_W
            else -> VG_SCORE_15M
        }
    }
}

@Serializable
enum class VolumeGainerOperator(val symbol: String, val label: String) {
    GT(">", ">"),
    GTE(">=", ">="),
    LT("<", "<"),
    LTE("<=", "<=")
}

@Serializable
data class VolumeConditionRule(
    val id: String,
    val candlesAgo: Int = 1,
    val smaPeriod: Int = 20,
    val multiplier: Double = 2.0,
    val timeframe: ChartTimeframe = ChartTimeframe.D1,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true,
    val metric: VolumeComparisonMetric? = null,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val vgMetric: VolumeGainerPresetMetric? = null,
    val vgOperator: VolumeGainerOperator? = null,
    val vgThreshold: Double? = null
)

@Serializable
data class TechnicalScoreConditionRule(
    val id: String,
    val timeframe: ChartTimeframe = ChartTimeframe.M15,
    val ratings: List<ScoreRating> = listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY, ScoreRating.NEUTRAL),
    val minScore: Int? = null,
    val joinOperator: ConditionLogic = ConditionLogic.OR,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val enabled: Boolean = true
)

fun defaultVolumeConditionRules(): List<VolumeConditionRule> = listOf(
    VolumeConditionRule(
        id = "vol_1",
        candlesAgo = 1,
        smaPeriod = 20,
        multiplier = 2.0,
        timeframe = ChartTimeframe.D1,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

enum class MovingAverageType(val label: String) {
    EMA("EMA"),
    SMA("SMA")
}

enum class MovingAveragePeriod(val period: Int, val bitIndex: Int, val shortLabel: String) {
    P5(5, 0, "5"),
    P10(10, 1, "10"),
    P20(20, 2, "20"),
    P30(30, 3, "30"),
    P50(50, 4, "50"),
    P100(100, 5, "100"),
    P200(200, 6, "200")
}

enum class MovingAverageCrossPair(
    val fast: MovingAveragePeriod,
    val slow: MovingAveragePeriod,
    val label: String
) {
    P5_GT_10(MovingAveragePeriod.P5, MovingAveragePeriod.P10, "5 > 10"),
    P10_GT_20(MovingAveragePeriod.P10, MovingAveragePeriod.P20, "10 > 20"),
    P20_GT_30(MovingAveragePeriod.P20, MovingAveragePeriod.P30, "20 > 30"),
    P30_GT_50(MovingAveragePeriod.P30, MovingAveragePeriod.P50, "30 > 50"),
    P50_GT_100(MovingAveragePeriod.P50, MovingAveragePeriod.P100, "50 > 100"),
    P100_GT_200(MovingAveragePeriod.P100, MovingAveragePeriod.P200, "100 > 200"),
    P5_GT_20(MovingAveragePeriod.P5, MovingAveragePeriod.P20, "5 > 20"),
    P20_GT_50(MovingAveragePeriod.P20, MovingAveragePeriod.P50, "20 > 50"),
    P50_GT_200(MovingAveragePeriod.P50, MovingAveragePeriod.P200, "50 > 200")
}

@Serializable
enum class PriceMaOperand(val shortLabel: String) {
    CURRENT_CLOSE("Current Close"),
    CURRENT_MA("Current MA"),
    PREVIOUS_CLOSE("Previous Close"),
    PREVIOUS_MA("Previous MA");

    fun displayLabel(maType: MovingAverageType, period: Int): String = when (this) {
        CURRENT_CLOSE -> "Current Close"
        CURRENT_MA -> "Current ${maType.label}($period)"
        PREVIOUS_CLOSE -> "Previous Close"
        PREVIOUS_MA -> "Previous ${maType.label}($period)"
    }
}

@Serializable
enum class PriceMaComparisonOperator(val symbol: String, val label: String) {
    GT(">", ">"),
    GTE(">=", ">="),
    LT("<", "<"),
    LTE("<=", "<="),
    EQ("==", "==")
}

@Serializable
data class PriceVsMaConditionRule(
    val id: String,
    val timeframe: ChartTimeframe = ChartTimeframe.D1,
    val maType: MovingAverageType = MovingAverageType.EMA,
    val period: Int = 20,
    val leftOperand: PriceMaOperand = PriceMaOperand.CURRENT_CLOSE,
    val rightOperand: PriceMaOperand = PriceMaOperand.CURRENT_MA,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val multiplier: Double = 1.0,
    val comparisonOp: PriceMaComparisonOperator? = null
) {
    fun effectiveComparisonOp(): PriceMaComparisonOperator = comparisonOp ?: when (operator) {
        RuleComparisonOperator.LESS_THAN -> PriceMaComparisonOperator.LT
        else -> PriceMaComparisonOperator.GT
    }
}

@Serializable
data class MaCrossConditionRule(
    val id: String,
    val timeframe: ChartTimeframe = ChartTimeframe.D1,
    val maType: MovingAverageType = MovingAverageType.EMA,
    val pairs: List<MovingAverageCrossPair> = listOf(
        MovingAverageCrossPair.P5_GT_10,
        MovingAverageCrossPair.P10_GT_20
    ),
    val innerJoin: ConditionLogic = ConditionLogic.AND,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val matchMode: ConditionMatchMode? = null,
    val minMatchCount: Int = 1,
    val leftMaType: MovingAverageType = MovingAverageType.EMA,
    val leftPeriod: Int? = null,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val rightMaType: MovingAverageType = MovingAverageType.EMA,
    val rightPeriod: Int? = null,
    val enabled: Boolean = true
) {
    fun isDynamicFormula(): Boolean = leftPeriod != null && rightPeriod != null
}

fun defaultPriceVsMaRules(): List<PriceVsMaConditionRule> = listOf(
    PriceVsMaConditionRule(
        id = "pma_1",
        timeframe = ChartTimeframe.D1,
        maType = MovingAverageType.EMA,
        period = 20,
        leftOperand = PriceMaOperand.CURRENT_CLOSE,
        rightOperand = PriceMaOperand.CURRENT_MA,
        joinOperator = ConditionLogic.AND,
        enabled = true,
        operator = RuleComparisonOperator.GREATER_THAN,
        multiplier = 1.0
    )
)

fun defaultMaCrossRules(): List<MaCrossConditionRule> = listOf(
    MaCrossConditionRule(
        id = "mac_1",
        timeframe = ChartTimeframe.D1,
        maType = MovingAverageType.EMA,
        pairs = listOf(MovingAverageCrossPair.P5_GT_10),
        innerJoin = ConditionLogic.AND,
        joinOperator = ConditionLogic.AND,
        leftMaType = MovingAverageType.EMA,
        leftPeriod = 5,
        operator = RuleComparisonOperator.GREATER_THAN,
        rightMaType = MovingAverageType.EMA,
        rightPeriod = 10,
        enabled = true
    )
)

fun defaultTechnicalScoreConditionRules(): List<TechnicalScoreConditionRule> = listOf(
    TechnicalScoreConditionRule(
        id = "ts_1",
        timeframe = ChartTimeframe.M15,
        ratings = listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY, ScoreRating.NEUTRAL),
        minScore = null,
        joinOperator = ConditionLogic.OR
    )
)

@Serializable
enum class PriceIndicatorSource(
    val label: String,
    val formulaLabel: String,
    val isPriceOhlc: Boolean = true
) {
    CLOSE("Close", "Close", isPriceOhlc = true),
    OPEN("Open", "Open", isPriceOhlc = true),
    HIGH("High", "High", isPriceOhlc = true),
    LOW("Low", "Low", isPriceOhlc = true),
    HL2("HL2", "(H+L)/2", isPriceOhlc = true),
    HLC3("HLC3", "(H+L+C)/3", isPriceOhlc = true),
    OHLC4("OHLC4", "(O+H+L+C)/4", isPriceOhlc = true),
    UPPER_BB("Upper BB", "Upper Bollinger Band (20,2)", isPriceOhlc = false),
    LOWER_BB("Lower BB", "Lower Bollinger Band (20,2)", isPriceOhlc = false),
    SUPERTREND("Supertrend", "Supertrend (10,3)", isPriceOhlc = false),
    ICHIMOKU_CLOUD_TOP("Ichimoku Cloud Top", "Max(Senkou A, Senkou B)", isPriceOhlc = false),
    ICHIMOKU_CLOUD_BOTTOM("Ichimoku Cloud Bottom", "Min(Senkou A, Senkou B)", isPriceOhlc = false),
    ICHIMOKU_BASE_LINE("Ichimoku Kijun", "Kijun-sen (26)", isPriceOhlc = false),
    VWAP("VWAP", "Session VWAP", isPriceOhlc = false),
    PIVOT_R1("Pivot R1", "Classic Pivot R1", isPriceOhlc = false),
    PIVOT_S1("Pivot S1", "Classic Pivot S1", isPriceOhlc = false),
    MIDDLE_BB("Middle BB", "Middle Bollinger Band (SMA 20)", isPriceOhlc = false),
    ICHIMOKU_TENKAN("Ichimoku Tenkan", "Tenkan-sen (9)", isPriceOhlc = false),
    SMA("SMA(N)", "Simple Moving Average (N)", isPriceOhlc = false),
    EMA("EMA(N)", "Exponential Moving Average (N)", isPriceOhlc = false),
    VOLUME("Volume", "Candle Volume", isPriceOhlc = false),
    RSI("RSI(14)", "Relative Strength Index (14)", isPriceOhlc = false),
    SINGLE("Single", "Single numeric value / constant", isPriceOhlc = false),
    SCORE_TS("TS", "Technical Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_FS("FS", "Fundamental Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_RS("RS", "Return Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_SS("SS", "Shareholding Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_MS("MS", "Margin Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_MAS("MAS", "Moving Avg Score (UnifiedScoreEngine)", isPriceOhlc = false),
    SCORE_TOT("OSS", "Overall Stock Score (UnifiedScoreEngine)", isPriceOhlc = false),
    VG_MTF("VG-MTF", "Unified Volume Gainer Score", isPriceOhlc = false),
    MACD("MACD", "MACD Line (12,26,9)", isPriceOhlc = false),
    F_PCT("F%", "Promoter+FII+DII QoQ (%)", isPriceOhlc = false),
    CHANGE_PCT("% Change", "Day % Change", isPriceOhlc = false),
    DOWN_52W_HIGH("↓52W High %", "Down from 52W High (%)", isPriceOhlc = false),
    UP_52W_LOW("↑52W Low %", "Up from 52W Low (%)", isPriceOhlc = false),
    RETURN_1D("RS 1D %", "1-Day Return (%)", isPriceOhlc = false),
    RETURN_1W("RS 1W %", "1-Week Return (%)", isPriceOhlc = false),
    RETURN_1M("RS 1M %", "1-Month Return (%)", isPriceOhlc = false),
    RETURN_3M("RS 3M %", "3-Month Return (%)", isPriceOhlc = false),
    RETURN_6M("RS 6M %", "6-Month Return (%)", isPriceOhlc = false),
    RETURN_1Y("RS 1Y %", "1-Year Return (%)", isPriceOhlc = false),
    RETURN_3Y("RS 3Y %", "3-Year Return (%)", isPriceOhlc = false),
    RETURN_5Y("RS 5Y %", "5-Year Return (%)", isPriceOhlc = false),
    MARKET_CAP("Mkt Cap", "Market Cap (₹ Cr)", isPriceOhlc = false),
    PE_RATIO("P/E", "Price / Earnings Ratio", isPriceOhlc = false),
    OPM_PCT("OPM%", "Operating Profit Margin (%)", isPriceOhlc = false),
    NPM_PCT("NPM%", "Net Profit Margin (%)", isPriceOhlc = false),
    EBITDA_PCT("EBITDA%", "EBITDA Margin (%)", isPriceOhlc = false),
    // Append-only additions to preserve serialization compatibility of saved screeners
    WEIGHTED_CLOSE("Weighted Close", "(H+L+2*C)/4", isPriceOhlc = true),
    WMA("WMA(N)", "Weighted Moving Average (N)", isPriceOhlc = false),
    VWMA("VWMA(N)", "Volume-Weighted Moving Average (N)", isPriceOhlc = false),
    ICHIMOKU_SENKOU_A("Ichimoku Senkou A", "Leading Span A (Tenkan+Kijun)/2, displaced 26", isPriceOhlc = false),
    ICHIMOKU_SENKOU_B("Ichimoku Senkou B", "Leading Span B (52-bar midpoint), displaced 26", isPriceOhlc = false),
    ICHIMOKU_CHIKOU("Ichimoku Chikou", "Lagging Close Ref (Close[-26], no look-ahead)", isPriceOhlc = false),
    SUPERTREND_DIR("Supertrend Dir", "Supertrend Direction (+1 Bull, -1 Bear)", isPriceOhlc = false),
    MACD_SIGNAL("MACD Signal", "MACD Signal Line (12,26,9)", isPriceOhlc = false),
    MACD_HIST("MACD Hist", "MACD Histogram (MACD - Signal)", isPriceOhlc = false),
    ATR("ATR(N)", "Average True Range (N)", isPriceOhlc = false),
    ADX("ADX(N)", "Average Directional Index (N)", isPriceOhlc = false),
    PLUS_DI("+DI(N)", "Positive Directional Indicator (N)", isPriceOhlc = false),
    MINUS_DI("-DI(N)", "Negative Directional Indicator (N)", isPriceOhlc = false),
    CCI("CCI(N)", "Commodity Channel Index (N)", isPriceOhlc = false),
    STOCH_K("Stoch %K", "Stochastic %K (14,3,3)", isPriceOhlc = false),
    STOCH_D("Stoch %D", "Stochastic %D (14,3,3)", isPriceOhlc = false),
    WILLIAMS_R("Williams %R", "Williams %R (14)", isPriceOhlc = false),
    OBV("OBV", "On-Balance Volume", isPriceOhlc = false),
    MFI("MFI(N)", "Money Flow Index (N)", isPriceOhlc = false),
    ROC("ROC(N)", "Rate of Change % (N)", isPriceOhlc = false),
    BB_WIDTH("BB Width %", "Bollinger Band Width % (20,2)", isPriceOhlc = false),
    // Append-only Master Volume Gainer (MVG) sources — legacy VG_MTF retained for saved screeners
    MVG_SCORE("MVG", "Master Volume Gainer Score (0–100)", isPriceOhlc = false),
    MVG_BULLISH("MVG Bull", "MVG Bullish Score (0–100)", isPriceOhlc = false),
    MVG_BEARISH("MVG Bear", "MVG Bearish Score (0–100)", isPriceOhlc = false),
    MVG_PRESSURE("MVG Pressure", "MVG Pressure (-2 Strong Sell to +2 Strong Buy)", isPriceOhlc = false),
    MVG_CONFIDENCE("MVG Conf", "MVG Data Confidence (1 Low, 2 Med, 3 High)", isPriceOhlc = false);

    val defaultPeriod: Int
        get() = when (this) {
            SMA, EMA, WMA, VWMA, CCI -> 20
            RSI, ATR, ADX, PLUS_DI, MINUS_DI, MFI -> 14
            ROC -> 12
            else -> 1
        }

    val usesPeriod: Boolean
        get() = this == SMA || this == EMA || this == WMA || this == VWMA ||
            this == RSI || this == ATR || this == ADX || this == PLUS_DI ||
            this == MINUS_DI || this == CCI || this == MFI || this == ROC

    fun effectivePeriod(rawPeriod: Int): Int =
        if (usesPeriod && rawPeriod <= 1) defaultPeriod else rawPeriod.coerceIn(1, 500)

    val shortBaseName: String
        get() = label.substringBefore("(")

    val isScoreOrGlobal: Boolean
        get() = this == SCORE_TS || this == SCORE_FS || this == SCORE_RS ||
            this == SCORE_SS || this == SCORE_MS || this == SCORE_MAS ||
            this == SCORE_TOT || this == VG_MTF ||
            this == MVG_SCORE || this == MVG_BULLISH || this == MVG_BEARISH ||
            this == MVG_PRESSURE || this == MVG_CONFIDENCE || this == F_PCT ||
            this == CHANGE_PCT || this == DOWN_52W_HIGH || this == UP_52W_LOW ||
            this == RETURN_1D || this == RETURN_1W || this == RETURN_1M ||
            this == RETURN_3M || this == RETURN_6M || this == RETURN_1Y ||
            this == RETURN_3Y || this == RETURN_5Y || this == MARKET_CAP ||
            this == PE_RATIO || this == OPM_PCT || this == NPM_PCT ||
            this == EBITDA_PCT

    companion object {
        val leftOperandSources: List<PriceIndicatorSource> = listOf(
            CLOSE, OPEN, HIGH, LOW, VOLUME,
            HL2, HLC3, OHLC4, WEIGHTED_CLOSE,
            VWAP, EMA, SMA, WMA, VWMA,
            SUPERTREND, SUPERTREND_DIR,
            UPPER_BB, MIDDLE_BB, LOWER_BB, BB_WIDTH,
            ICHIMOKU_TENKAN, ICHIMOKU_BASE_LINE, ICHIMOKU_SENKOU_A, ICHIMOKU_SENKOU_B,
            ICHIMOKU_CLOUD_TOP, ICHIMOKU_CLOUD_BOTTOM, ICHIMOKU_CHIKOU,
            PIVOT_R1, PIVOT_S1,
            RSI, MACD, MACD_SIGNAL, MACD_HIST,
            ATR, ADX, PLUS_DI, MINUS_DI, CCI,
            STOCH_K, STOCH_D, WILLIAMS_R, OBV, MFI, ROC,
            SCORE_TOT, SCORE_TS, SCORE_MAS, SCORE_FS, SCORE_MS, SCORE_RS, SCORE_SS,
            F_PCT, MVG_SCORE, MVG_BULLISH, MVG_BEARISH, MVG_PRESSURE, MVG_CONFIDENCE,
            RETURN_1D, RETURN_1W, RETURN_1M, RETURN_3M, RETURN_6M, RETURN_1Y, RETURN_3Y, RETURN_5Y,
            CHANGE_PCT, DOWN_52W_HIGH, UP_52W_LOW,
            MARKET_CAP, PE_RATIO, OPM_PCT, NPM_PCT, EBITDA_PCT
        ).distinct()
        val rightOperandPriceSources: List<PriceIndicatorSource> = listOf(
            CLOSE, OPEN, HIGH, LOW, VOLUME, HL2, HLC3, OHLC4, WEIGHTED_CLOSE
        ).distinct()
        val rightOperandIndicatorSources: List<PriceIndicatorSource> = listOf(
            SINGLE,
            VWAP,
            EMA,
            SMA,
            WMA,
            VWMA,
            SUPERTREND,
            SUPERTREND_DIR,
            UPPER_BB,
            MIDDLE_BB,
            LOWER_BB,
            BB_WIDTH,
            ICHIMOKU_TENKAN,
            ICHIMOKU_BASE_LINE,
            ICHIMOKU_SENKOU_A,
            ICHIMOKU_SENKOU_B,
            ICHIMOKU_CLOUD_TOP,
            ICHIMOKU_CLOUD_BOTTOM,
            ICHIMOKU_CHIKOU,
            PIVOT_R1,
            PIVOT_S1,
            RSI,
            MACD,
            MACD_SIGNAL,
            MACD_HIST,
            ATR,
            ADX,
            PLUS_DI,
            MINUS_DI,
            CCI,
            STOCH_K,
            STOCH_D,
            WILLIAMS_R,
            OBV,
            MFI,
            ROC,
            SCORE_TS,
            SCORE_FS,
            SCORE_RS,
            SCORE_SS,
            SCORE_MS,
            SCORE_MAS,
            SCORE_TOT,
            MVG_SCORE,
            MVG_BULLISH,
            MVG_BEARISH,
            MVG_PRESSURE,
            MVG_CONFIDENCE
        ).distinct()
    }
}

@Serializable
enum class PriceIndicatorTimeframe(
    val label: String,
    val shortLabel: String,
    val bucketSeconds: Long,
    val isIntraday: Boolean
) {
    M1("1-min", "1m", 60L, true),
    M5("5-min", "5m", 300L, true),
    M10("10-min", "10m", 600L, true),
    M15("15-min", "15m", 900L, true),
    M30("30-min", "30m", 1800L, true),
    H1("1-hour", "1h", 3600L, true),
    D1("Daily", "1D", 86400L, false),
    W1("Weekly", "1W", 604800L, false),
    MO1("Monthly", "1M", 2592000L, false);

    companion object {
        val selectableTimeframes: List<PriceIndicatorTimeframe> = listOf(
            M1, M5, M10, M15, M30, H1, D1, W1
        )
    }
}

@Serializable
enum class PriceComparisonOperator(val label: String, val symbol: String) {
    GREATER_THAN("Greater Than", ">"),
    LESS_THAN("Less Than", "<"),
    GREATER_THAN_OR_EQUAL("Greater or Equal", ">="),
    LESS_THAN_OR_EQUAL("Less or Equal", "<="),
    CROSSES_ABOVE("Crosses Above", "Crosses Above"),
    CROSSES_BELOW("Crosses Below", "Crosses Below"),
    EQUAL_TO("Equal To", "=="),
    MAX("Max", "Max"),
    MIN("Min", "Min");

    companion object {
        val selectableOperators: List<PriceComparisonOperator> = listOf(
            GREATER_THAN,
            LESS_THAN,
            GREATER_THAN_OR_EQUAL,
            LESS_THAN_OR_EQUAL,
            EQUAL_TO,
            CROSSES_ABOVE,
            CROSSES_BELOW,
            MAX,
            MIN
        )
    }
}

@Serializable
enum class PriceIndicatorLookback(val label: String, val shortLabel: String) {
    CURRENT("Current", ""),
    ONE_DAY_AGO("1 day ago", "1D ago"),
    ONE_WEEK_AGO("1 week ago", "1W ago")
}

@Serializable
enum class PriceIndicatorRangeMode(val label: String, val shortLabel: String) {
    SINGLE("Single Candle", "Single"),
    MAX_N("Max N", "Max"),
    MIN_N("Min N", "Min")
}

@Serializable
data class PriceIndicatorOperand(
    val source: PriceIndicatorSource = PriceIndicatorSource.CLOSE,
    val timeframe: PriceIndicatorTimeframe = PriceIndicatorTimeframe.D1,
    val period: Int = 1,
    val lookback: PriceIndicatorLookback = PriceIndicatorLookback.CURRENT,
    val candleOffset: Int? = null,
    val rangeMode: PriceIndicatorRangeMode = PriceIndicatorRangeMode.SINGLE,
    val rangeLength: Int = 20,
    val constantValue: Double? = null
) {
    fun effectiveCandleOffset(): Int? = when {
        candleOffset != null -> candleOffset.coerceIn(0, 500)
        lookback == PriceIndicatorLookback.CURRENT -> 0
        else -> null
    }

    fun displayLabel(): String {
        if (source == PriceIndicatorSource.SINGLE && constantValue != null && constantValue.isFinite()) {
            val v = constantValue
            return if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
        }
        val offset = candleOffset
        val offsetToken = when {
            offset != null && offset > 0 -> "(-$offset)"
            offset == null && lookback != PriceIndicatorLookback.CURRENT -> "(${lookback.shortLabel})"
            else -> "(0)"
        }
        val rangeOrPeriodPrefix = when {
            source.usesPeriod -> {
                val p = source.effectivePeriod(period)
                val base = "${source.shortBaseName}($p)"
                when (rangeMode) {
                    PriceIndicatorRangeMode.MAX_N -> "Max(${rangeLength.coerceIn(1, 500)}) $base"
                    PriceIndicatorRangeMode.MIN_N -> "Min(${rangeLength.coerceIn(1, 500)}) $base"
                    PriceIndicatorRangeMode.SINGLE -> base
                }
            }
            rangeMode == PriceIndicatorRangeMode.MAX_N -> "Max(${rangeLength.coerceIn(1, 500)}) ${source.label}"
            rangeMode == PriceIndicatorRangeMode.MIN_N -> "Min(${rangeLength.coerceIn(1, 500)}) ${source.label}"
            period > 1 -> "${period}p ${source.label}"
            else -> source.label
        }
        return if (source.isScoreOrGlobal) rangeOrPeriodPrefix else "$offsetToken ${timeframe.shortLabel} $rangeOrPeriodPrefix"
    }
}

@Serializable
data class PriceIndicatorConditionRule(
    val id: String,
    val left: PriceIndicatorOperand = PriceIndicatorOperand(
        source = PriceIndicatorSource.CLOSE,
        timeframe = PriceIndicatorTimeframe.D1,
        period = 1,
        candleOffset = 0
    ),
    val operator: PriceComparisonOperator = PriceComparisonOperator.GREATER_THAN,
    val right: PriceIndicatorOperand = PriceIndicatorOperand(
        source = PriceIndicatorSource.HL2,
        timeframe = PriceIndicatorTimeframe.D1,
        period = 1,
        candleOffset = 0
    ),
    val useIncompleteCandle: Boolean? = null,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true
)

fun defaultPriceIndicatorRules(): List<PriceIndicatorConditionRule> = listOf(
    PriceIndicatorConditionRule(
        id = "pi_1",
        left = PriceIndicatorOperand(
            source = PriceIndicatorSource.CLOSE,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 1,
            candleOffset = 0
        ),
        operator = PriceComparisonOperator.GREATER_THAN,
        right = PriceIndicatorOperand(
            source = PriceIndicatorSource.HL2,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 1,
            candleOffset = 0
        ),
        useIncompleteCandle = null,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

@Serializable
enum class ScreenerConditionType(
    val number: Int,
    val title: String,
    val shortLabel: String
) {
    MARKET_CAP(1, "1. Market Cap", "Market Cap"),
    VOLUME(2, "2. Volume & Relative Volume", "Volume"),
    TECHNICAL_SCORE(3, "3. Technical Score (TS)", "Technical Score"),
    FUNDAMENTAL_SCORE(4, "4. Fundamental Score (FS)", "Fundamental Score"),
    // Legacy enum entries kept strictly for backward-compatible JSON/Firestore deserialization.
    // All runtime reads auto-migrate them into #2 (VOLUME), #9 (PRICE_INDICATORS), or #10 (MA_CROSS).
    DOWN_52W_HIGH(9, "9. Price Indicators (Multi-TF)", "Down from 52W High"),
    UP_52W_LOW(9, "9. Price Indicators (Multi-TF)", "Up from 52W Low"),
    PRICE_VS_MA(9, "9. Price Indicators (Multi-TF)", "Price / MA"),
    MA_CROSS(10, "10. EMA / SMA Crossover (Multi-TF)", "EMA / SMA Cross"),
    PRICE_INDICATORS(9, "9. Price Indicators (Multi-TF)", "Price Indicators"),
    SHAREHOLDING_QOQ(5, "5. Shareholding QoQ (SS / F%)", "Shareholding QoQ"),
    RETURN_PERIODS(7, "7. Multi-Period Returns (RS)", "Multi-Period Returns"),
    MARGIN_SCORE(6, "6. Margin Score (MS)", "Margin Score (MS)"),
    VOLUME_SMA(2, "2. Volume & Relative Volume", "Volume SMA(n)"),
    UNIFIED_SCORE_GATE(8, "8. Unified Scores Gate (Any N of 7)", "Unified Scores Gate"),
    DYNAMIC_INDICATORS(9, "9. Price Indicators (Multi-TF)", "Dynamic Indicators"),
    SPECIFIC_ATTRIBUTE(11, "11. Specific Attribute (SSA)", "SSA Attributes")
}

@Serializable
enum class DynamicIndicatorMetric(
    val shortLabel: String,
    val label: String,
    val supportsTimeframe: Boolean = true,
    val isRange: Boolean = false
) {
    PREV_DAY_OHLC4("Prev OHLC/4", "LTP > Prev Day OHLC/4", supportsTimeframe = false),
    MAX_DIST_EMA20("EMA20 Dist%", "Max Distance from EMA 20 (%)", supportsTimeframe = true),
    CHANGE_1D_RANGE("1D %", "1D % Change", supportsTimeframe = false, isRange = true),
    RSI_14_RANGE("RSI (14)", "RSI (14)", supportsTimeframe = true, isRange = true),
    LTP_ABOVE_VWAP("VWAP", "LTP > VWAP (Intraday)", supportsTimeframe = true),
    BREAKOUT_N_HIGH("Breakout N", "LTP > Highest High (N periods)", supportsTimeframe = true),
    VG_PCT_MIN("VG %", "VG% >= min%", supportsTimeframe = false),
    TS_MIN("TS", "Technical Score (TS) >= min", supportsTimeframe = true),
    CLOSE_GT_EMA("Close > EMA", "Close > EMA N", supportsTimeframe = true),
    EMA_CROSS("EMA Cross", "EMA Fast > EMA Slow", supportsTimeframe = true),
    GREEN_CANDLE("Green Candle", "Green Candle (Close > Open / LTP > Open)", supportsTimeframe = true),
    CLOSE_NEAR_HIGH("Close Near High", "Close in Top % of Candle Range (H−L)", supportsTimeframe = true)
}

@Serializable
data class DynamicIndicatorRule(
    val id: String = "dyn_1",
    val metric: DynamicIndicatorMetric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
    val timeframe: ChartTimeframe = ChartTimeframe.M15,
    val enabled: Boolean = true,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val period: Int = 20,
    val emaPeriod: Int = 10,
    val compareEmaPeriod: Int = 20,
    val operator: PriceMaComparisonOperator = PriceMaComparisonOperator.GTE,
    val label: String? = null
)

fun defaultDynamicIndicatorRules(idPrefix: String = "dyn"): List<DynamicIndicatorRule> = listOf(
    DynamicIndicatorRule(
        id = "${idPrefix}_chg1d",
        metric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
        timeframe = ChartTimeframe.D1,
        enabled = true,
        minValue = 0.0,
        maxValue = 4.5
    )
)

fun ScreenerConditionType.inlineUnifiedScoreMetric(): UnifiedScoreMetric? = when (this) {
    ScreenerConditionType.FUNDAMENTAL_SCORE -> UnifiedScoreMetric.FS
    ScreenerConditionType.PRICE_VS_MA,
    ScreenerConditionType.PRICE_INDICATORS -> UnifiedScoreMetric.MAS
    ScreenerConditionType.SHAREHOLDING_QOQ -> UnifiedScoreMetric.SS
    ScreenerConditionType.RETURN_PERIODS -> UnifiedScoreMetric.RS
    ScreenerConditionType.MARGIN_SCORE -> UnifiedScoreMetric.MS
    else -> null
}

@Serializable
data class VolumeSmaConditionRule(
    val id: String = "vol_sma_1",
    val timeframe: ChartTimeframe = ChartTimeframe.D1,
    val smaPeriod: Int = 20,
    val operator: RuleComparisonOperator = RuleComparisonOperator.GREATER_THAN,
    val thresholdVolume: Double = 50_000.0,
    val joinOperator: ConditionLogic = ConditionLogic.AND,
    val enabled: Boolean = true
)

fun defaultVolumeSmaConditionRules(idPrefix: String = "vol_sma"): List<VolumeSmaConditionRule> = listOf(
    VolumeSmaConditionRule(
        id = "${idPrefix}_1",
        timeframe = ChartTimeframe.D1,
        smaPeriod = 20,
        operator = RuleComparisonOperator.GREATER_THAN,
        thresholdVolume = 50_000.0,
        joinOperator = ConditionLogic.AND,
        enabled = true
    )
)

@Serializable
data class ScreenerConditionInstance(
    val instanceId: String,
    val type: ScreenerConditionType,
    val enabled: Boolean = true,
    val labelHint: String? = null,
    val marketCapRules: List<MarketCapConditionRule>? = null,
    val marketCapMatchMode: ConditionMatchMode? = null,
    val marketCapMinMatchCount: Int = 1,
    val volumeRules: List<VolumeConditionRule>? = null,
    val volumeRulesMatchMode: ConditionMatchMode? = null,
    val volumeRulesMinMatchCount: Int = 1,
    val volumeSmaRules: List<VolumeSmaConditionRule>? = null,
    val volumeSmaMatchMode: ConditionMatchMode? = null,
    val volumeSmaMinMatchCount: Int = 1,
    val technicalScoreRules: List<TechnicalScoreConditionRule>? = null,
    val technicalScoreMatchMode: ConditionMatchMode? = null,
    val technicalScoreMinMatchCount: Int = 1,
    val fundamentalTiers: List<FundamentalQualityTier>? = null,
    val fundamentalInnerJoin: ConditionLogic = ConditionLogic.OR,
    val fundamentalMatchMode: ConditionMatchMode? = null,
    val fundamentalMinMatchCount: Int = 1,
    val fundamentalGrowthRules: List<FundamentalGrowthConditionRule>? = null,
    val fundamentalGrowthMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val fundamentalGrowthMinMatchCount: Int = 1,
    val week52Rules: List<Week52ConditionRule>? = null,
    val week52MatchMode: ConditionMatchMode? = null,
    val week52MinMatchCount: Int = 1,
    val priceVsMaRules: List<PriceVsMaConditionRule>? = null,
    val priceVsMaMatchMode: ConditionMatchMode? = null,
    val priceVsMaMinMatchCount: Int = 1,
    val maCrossRules: List<MaCrossConditionRule>? = null,
    val maCrossMatchMode: ConditionMatchMode? = null,
    val maCrossMinMatchCount: Int = 1,
    val priceIndicatorRules: List<PriceIndicatorConditionRule>? = null,
    val priceIndicatorsMatchMode: ConditionMatchMode? = null,
    val priceIndicatorsMinMatchCount: Int = 1,
    val priceIndicatorsIncludeIncomplete: Boolean = false,
    val shareholdingQoqRules: List<ShareholdingQoqConditionRule>? = null,
    val shareholdingQoqMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val shareholdingQoqMinMatchCount: Int = 1,
    val shareholdingPdfOperator: PdfComparisonOperator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
    val shareholdingPdfThresholdPct: Double = 0.0,
    val returnPeriodRules: List<ReturnPeriodConditionRule>? = null,
    val returnPeriodMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val returnPeriodMinMatchCount: Int = 1,
    val marginScoreRules: List<MarginScoreConditionRule>? = null,
    val marginScoreMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val marginScoreMinMatchCount: Int = 1,
    val unifiedScoreGateRules: List<UnifiedScoreGateRule>? = null,
    val unifiedScoreGateMatchMode: ConditionMatchMode = ConditionMatchMode.AT_LEAST_N,
    val unifiedScoreGateMinMatchCount: Int = 3,
    val unifiedScoreGateAttributeTags: List<String>? = null,
    val dynamicIndicatorRules: List<DynamicIndicatorRule>? = null,
    val dynamicIndicatorsMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val dynamicIndicatorsMinMatchCount: Int = 1,
    val inlineScoreEnabled: Boolean = false,
    val inlineScoreOperator: PriceMaComparisonOperator = PriceMaComparisonOperator.GTE,
    val inlineScoreThreshold: Double = 60.0,
    val inlineScoreMetricKey: String? = null,
    // Unified #9 (Price Indicators) & #10 (EMA/SMA Cross) fields — nullable/defaulted for zero-loss migration
    val maCrossIncludeIncomplete: Boolean = false,
    val downFrom52WHighRules: List<Week52ConditionRule>? = null,
    val downFrom52WHighMatchMode: ConditionMatchMode? = null,
    val downFrom52WHighMinMatchCount: Int = 1,
    val upFrom52WLowRules: List<Week52ConditionRule>? = null,
    val upFrom52WLowMatchMode: ConditionMatchMode? = null,
    val upFrom52WLowMinMatchCount: Int = 1,
    val ssaAttributeTags: List<String>? = null,
    val ssaMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val ssaMinMatchCount: Int = 1
) {
    fun toSectionConfig(): ScreenerConditionConfig = when (type) {
        ScreenerConditionType.MARKET_CAP -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = enabled,
            marketCapRules = marketCapRules?.ifEmpty { defaultMarketCapRules() } ?: defaultMarketCapRules(),
            marketCapMatchMode = marketCapMatchMode,
            marketCapMinMatchCount = marketCapMinMatchCount
        )
        ScreenerConditionType.VOLUME -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            volumeEnabled = enabled && (volumeRules == null || volumeRules.isNotEmpty()),
            volumeRules = volumeRules ?: defaultVolumeConditionRules(),
            volumeRulesMatchMode = volumeRulesMatchMode,
            volumeRulesMinMatchCount = volumeRulesMinMatchCount,
            volumeSmaEnabled = enabled && !volumeSmaRules.isNullOrEmpty(),
            volumeSmaRules = volumeSmaRules ?: emptyList(),
            volumeSmaMatchMode = volumeSmaMatchMode,
            volumeSmaMinMatchCount = volumeSmaMinMatchCount
        )
        ScreenerConditionType.VOLUME_SMA -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            volumeSmaEnabled = enabled,
            volumeSmaRules = volumeSmaRules?.ifEmpty { defaultVolumeSmaConditionRules() } ?: defaultVolumeSmaConditionRules(),
            volumeSmaMatchMode = volumeSmaMatchMode,
            volumeSmaMinMatchCount = volumeSmaMinMatchCount
        )
        ScreenerConditionType.TECHNICAL_SCORE -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            technicalScoreEnabled = enabled,
            technicalScoreRules = technicalScoreRules?.ifEmpty { defaultTechnicalScoreConditionRules() }
                ?: defaultTechnicalScoreConditionRules(),
            technicalScoreMatchMode = technicalScoreMatchMode,
            technicalScoreMinMatchCount = technicalScoreMinMatchCount
        )
        ScreenerConditionType.FUNDAMENTAL_SCORE -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            fundamentalScoreEnabled = enabled,
            fundamentalTiers = fundamentalTiers ?: listOf(
                FundamentalQualityTier.ABOVE_AVERAGE,
                FundamentalQualityTier.GOOD,
                FundamentalQualityTier.VERY_GOOD,
                FundamentalQualityTier.EXCELLENT
            ),
            fundamentalInnerJoin = fundamentalInnerJoin,
            fundamentalMatchMode = fundamentalMatchMode,
            fundamentalMinMatchCount = fundamentalMinMatchCount,
            fundamentalGrowthRules = fundamentalGrowthRules?.ifEmpty { defaultFundamentalGrowthRules() }
                ?: defaultFundamentalGrowthRules(),
            fundamentalGrowthMatchMode = fundamentalGrowthMatchMode,
            fundamentalGrowthMinMatchCount = fundamentalGrowthMinMatchCount,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.DOWN_52W_HIGH -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            downFrom52WHighEnabled = enabled,
            downFrom52WHighRules = week52Rules?.ifEmpty { defaultDown52WHighRules() } ?: defaultDown52WHighRules(),
            downFrom52WHighMatchMode = week52MatchMode,
            downFrom52WHighMinMatchCount = week52MinMatchCount
        )
        ScreenerConditionType.UP_52W_LOW -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            upFrom52WLowEnabled = enabled,
            upFrom52WLowRules = week52Rules?.ifEmpty { defaultUp52WLowRules() } ?: defaultUp52WLowRules(),
            upFrom52WLowMatchMode = week52MatchMode,
            upFrom52WLowMinMatchCount = week52MinMatchCount
        )
        ScreenerConditionType.PRICE_VS_MA -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceVsMaEnabled = enabled,
            priceVsMaRules = priceVsMaRules?.ifEmpty { defaultPriceVsMaRules() } ?: defaultPriceVsMaRules(),
            priceVsMaMatchMode = priceVsMaMatchMode,
            priceVsMaMinMatchCount = priceVsMaMinMatchCount,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.MA_CROSS -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            maCrossEnabled = enabled,
            maCrossRules = maCrossRules?.ifEmpty { defaultMaCrossRules() } ?: defaultMaCrossRules(),
            maCrossMatchMode = maCrossMatchMode,
            maCrossMinMatchCount = maCrossMinMatchCount,
            maCrossIncludeIncomplete = maCrossIncludeIncomplete
        )
        ScreenerConditionType.PRICE_INDICATORS -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceIndicatorsEnabled = enabled,
            priceIndicatorRules = priceIndicatorRules ?: defaultPriceIndicatorRules(),
            priceIndicatorsMatchMode = priceIndicatorsMatchMode,
            priceIndicatorsMinMatchCount = priceIndicatorsMinMatchCount,
            priceIndicatorsIncludeIncomplete = priceIndicatorsIncludeIncomplete,
            priceVsMaEnabled = !priceVsMaRules.isNullOrEmpty(),
            priceVsMaRules = priceVsMaRules ?: emptyList(),
            priceVsMaMatchMode = priceVsMaMatchMode,
            priceVsMaMinMatchCount = priceVsMaMinMatchCount,
            downFrom52WHighEnabled = !downFrom52WHighRules.isNullOrEmpty(),
            downFrom52WHighRules = downFrom52WHighRules ?: emptyList(),
            downFrom52WHighMatchMode = downFrom52WHighMatchMode,
            downFrom52WHighMinMatchCount = downFrom52WHighMinMatchCount,
            upFrom52WLowEnabled = !upFrom52WLowRules.isNullOrEmpty(),
            upFrom52WLowRules = upFrom52WLowRules ?: emptyList(),
            upFrom52WLowMatchMode = upFrom52WLowMatchMode,
            upFrom52WLowMinMatchCount = upFrom52WLowMinMatchCount,
            dynamicIndicatorsEnabled = !dynamicIndicatorRules.isNullOrEmpty(),
            dynamicIndicatorRules = dynamicIndicatorRules ?: emptyList(),
            dynamicIndicatorsMatchMode = dynamicIndicatorsMatchMode,
            dynamicIndicatorsMinMatchCount = dynamicIndicatorsMinMatchCount,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.SHAREHOLDING_QOQ -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            shareholdingPdfEnabled = enabled,
            shareholdingQoqRules = shareholdingQoqRules?.ifEmpty { defaultShareholdingQoqRules() }
                ?: defaultShareholdingQoqRules(),
            shareholdingQoqMatchMode = shareholdingQoqMatchMode,
            shareholdingQoqMinMatchCount = shareholdingQoqMinMatchCount,
            shareholdingPdfOperator = shareholdingPdfOperator,
            shareholdingPdfThresholdPct = shareholdingPdfThresholdPct,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.RETURN_PERIODS -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            returnPeriodEnabled = enabled,
            returnPeriodRules = returnPeriodRules?.ifEmpty { defaultReturnPeriodRules() } ?: defaultReturnPeriodRules(),
            returnPeriodMatchMode = returnPeriodMatchMode,
            returnPeriodMinMatchCount = returnPeriodMinMatchCount,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.MARGIN_SCORE -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            marginScoreEnabled = enabled,
            marginScoreRules = marginScoreRules?.ifEmpty { defaultMarginScoreRules() } ?: defaultMarginScoreRules(),
            marginScoreMatchMode = marginScoreMatchMode,
            marginScoreMinMatchCount = marginScoreMinMatchCount,
            inlineScoreEnabled = inlineScoreEnabled,
            inlineScoreOperator = inlineScoreOperator,
            inlineScoreThreshold = inlineScoreThreshold,
            inlineScoreMetricKey = inlineScoreMetricKey
        )
        ScreenerConditionType.UNIFIED_SCORE_GATE -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            unifiedScoreGateEnabled = enabled,
            unifiedScoreGateRules = unifiedScoreGateRules?.ifEmpty { defaultUnifiedScoreGateRules() }
                ?: defaultUnifiedScoreGateRules(),
            unifiedScoreGateMatchMode = unifiedScoreGateMatchMode,
            unifiedScoreGateMinMatchCount = unifiedScoreGateMinMatchCount,
            unifiedScoreGateAttributeTags = unifiedScoreGateAttributeTags.orEmpty()
        )
        ScreenerConditionType.DYNAMIC_INDICATORS -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            dynamicIndicatorsEnabled = enabled,
            dynamicIndicatorRules = dynamicIndicatorRules?.ifEmpty { defaultDynamicIndicatorRules() }
                ?: defaultDynamicIndicatorRules(),
            dynamicIndicatorsMatchMode = dynamicIndicatorsMatchMode,
            dynamicIndicatorsMinMatchCount = dynamicIndicatorsMinMatchCount
        )
        ScreenerConditionType.SPECIFIC_ATTRIBUTE -> ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            ssaEnabled = enabled,
            ssaAttributeTags = ssaAttributeTags.orEmpty(),
            ssaMatchMode = ssaMatchMode,
            ssaMinMatchCount = ssaMinMatchCount
        )
    }

    fun applySectionConfig(updated: ScreenerConditionConfig): ScreenerConditionInstance = when (type) {
        ScreenerConditionType.MARKET_CAP -> copy(
            enabled = updated.marketCapEnabled,
            marketCapRules = updated.marketCapRules,
            marketCapMatchMode = updated.marketCapMatchMode,
            marketCapMinMatchCount = updated.marketCapMinMatchCount
        )
        ScreenerConditionType.VOLUME -> copy(
            enabled = updated.volumeEnabled || updated.volumeSmaEnabled,
            volumeRules = updated.volumeRules.takeIf { it.isNotEmpty() || updated.volumeSmaRules.isNotEmpty() } ?: updated.volumeRules,
            volumeRulesMatchMode = updated.volumeRulesMatchMode,
            volumeRulesMinMatchCount = updated.volumeRulesMinMatchCount,
            volumeSmaRules = updated.volumeSmaRules.takeIf { it.isNotEmpty() },
            volumeSmaMatchMode = updated.volumeSmaMatchMode,
            volumeSmaMinMatchCount = updated.volumeSmaMinMatchCount
        )
        ScreenerConditionType.VOLUME_SMA -> copy(
            enabled = updated.volumeSmaEnabled,
            volumeSmaRules = updated.volumeSmaRules,
            volumeSmaMatchMode = updated.volumeSmaMatchMode,
            volumeSmaMinMatchCount = updated.volumeSmaMinMatchCount
        )
        ScreenerConditionType.TECHNICAL_SCORE -> copy(
            enabled = updated.technicalScoreEnabled,
            technicalScoreRules = updated.technicalScoreRules,
            technicalScoreMatchMode = updated.technicalScoreMatchMode,
            technicalScoreMinMatchCount = updated.technicalScoreMinMatchCount
        )
        ScreenerConditionType.FUNDAMENTAL_SCORE -> copy(
            enabled = updated.fundamentalScoreEnabled,
            fundamentalTiers = updated.fundamentalTiers,
            fundamentalInnerJoin = updated.fundamentalInnerJoin,
            fundamentalMatchMode = updated.fundamentalMatchMode,
            fundamentalMinMatchCount = updated.fundamentalMinMatchCount,
            fundamentalGrowthRules = updated.fundamentalGrowthRules,
            fundamentalGrowthMatchMode = updated.fundamentalGrowthMatchMode,
            fundamentalGrowthMinMatchCount = updated.fundamentalGrowthMinMatchCount,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.DOWN_52W_HIGH -> copy(
            enabled = updated.downFrom52WHighEnabled,
            week52Rules = updated.downFrom52WHighRules,
            week52MatchMode = updated.downFrom52WHighMatchMode,
            week52MinMatchCount = updated.downFrom52WHighMinMatchCount
        )
        ScreenerConditionType.UP_52W_LOW -> copy(
            enabled = updated.upFrom52WLowEnabled,
            week52Rules = updated.upFrom52WLowRules,
            week52MatchMode = updated.upFrom52WLowMatchMode,
            week52MinMatchCount = updated.upFrom52WLowMinMatchCount
        )
        ScreenerConditionType.PRICE_VS_MA -> copy(
            enabled = updated.priceVsMaEnabled,
            priceVsMaRules = updated.priceVsMaRules,
            priceVsMaMatchMode = updated.priceVsMaMatchMode,
            priceVsMaMinMatchCount = updated.priceVsMaMinMatchCount,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.MA_CROSS -> copy(
            enabled = updated.maCrossEnabled,
            maCrossRules = updated.maCrossRules,
            maCrossMatchMode = updated.maCrossMatchMode,
            maCrossMinMatchCount = updated.maCrossMinMatchCount,
            maCrossIncludeIncomplete = updated.maCrossIncludeIncomplete
        )
        ScreenerConditionType.PRICE_INDICATORS -> copy(
            enabled = updated.priceIndicatorsEnabled,
            priceIndicatorRules = updated.priceIndicatorRules,
            priceIndicatorsMatchMode = updated.priceIndicatorsMatchMode,
            priceIndicatorsMinMatchCount = updated.priceIndicatorsMinMatchCount,
            priceIndicatorsIncludeIncomplete = updated.priceIndicatorsIncludeIncomplete,
            priceVsMaRules = updated.priceVsMaRules.takeIf { it.isNotEmpty() },
            priceVsMaMatchMode = updated.priceVsMaMatchMode,
            priceVsMaMinMatchCount = updated.priceVsMaMinMatchCount,
            downFrom52WHighRules = updated.downFrom52WHighRules.takeIf { it.isNotEmpty() },
            downFrom52WHighMatchMode = updated.downFrom52WHighMatchMode,
            downFrom52WHighMinMatchCount = updated.downFrom52WHighMinMatchCount,
            upFrom52WLowRules = updated.upFrom52WLowRules.takeIf { it.isNotEmpty() },
            upFrom52WLowMatchMode = updated.upFrom52WLowMatchMode,
            upFrom52WLowMinMatchCount = updated.upFrom52WLowMinMatchCount,
            dynamicIndicatorRules = updated.dynamicIndicatorRules.takeIf { it.isNotEmpty() },
            dynamicIndicatorsMatchMode = updated.dynamicIndicatorsMatchMode,
            dynamicIndicatorsMinMatchCount = updated.dynamicIndicatorsMinMatchCount,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.SHAREHOLDING_QOQ -> copy(
            enabled = updated.shareholdingPdfEnabled,
            shareholdingQoqRules = updated.shareholdingQoqRules,
            shareholdingQoqMatchMode = updated.shareholdingQoqMatchMode,
            shareholdingQoqMinMatchCount = updated.shareholdingQoqMinMatchCount,
            shareholdingPdfOperator = updated.shareholdingPdfOperator,
            shareholdingPdfThresholdPct = updated.shareholdingPdfThresholdPct,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.RETURN_PERIODS -> copy(
            enabled = updated.returnPeriodEnabled,
            returnPeriodRules = updated.returnPeriodRules,
            returnPeriodMatchMode = updated.returnPeriodMatchMode,
            returnPeriodMinMatchCount = updated.returnPeriodMinMatchCount,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.MARGIN_SCORE -> copy(
            enabled = updated.marginScoreEnabled,
            marginScoreRules = updated.marginScoreRules,
            marginScoreMatchMode = updated.marginScoreMatchMode,
            marginScoreMinMatchCount = updated.marginScoreMinMatchCount,
            inlineScoreEnabled = updated.inlineScoreEnabled,
            inlineScoreOperator = updated.inlineScoreOperator,
            inlineScoreThreshold = updated.inlineScoreThreshold,
            inlineScoreMetricKey = updated.inlineScoreMetricKey
        )
        ScreenerConditionType.UNIFIED_SCORE_GATE -> copy(
            enabled = updated.unifiedScoreGateEnabled,
            unifiedScoreGateRules = updated.unifiedScoreGateRules,
            unifiedScoreGateMatchMode = updated.unifiedScoreGateMatchMode,
            unifiedScoreGateMinMatchCount = updated.unifiedScoreGateMinMatchCount,
            unifiedScoreGateAttributeTags = updated.unifiedScoreGateAttributeTags.distinctBy { it.trim().lowercase(java.util.Locale.US) }
        )
        ScreenerConditionType.DYNAMIC_INDICATORS -> copy(
            enabled = updated.dynamicIndicatorsEnabled,
            dynamicIndicatorRules = updated.dynamicIndicatorRules,
            dynamicIndicatorsMatchMode = updated.dynamicIndicatorsMatchMode,
            dynamicIndicatorsMinMatchCount = updated.dynamicIndicatorsMinMatchCount
        )
        ScreenerConditionType.SPECIFIC_ATTRIBUTE -> copy(
            enabled = updated.ssaEnabled,
            ssaAttributeTags = updated.ssaAttributeTags.distinctBy { it.trim().lowercase(java.util.Locale.US) },
            ssaMatchMode = updated.ssaMatchMode,
            ssaMinMatchCount = updated.ssaMinMatchCount
        )
    }
}

@Serializable
data class ScreenerFilterGroup(
    val groupId: String,
    val title: String = "",
    val matchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val minPassN: Int = 1,
    val conditions: List<ScreenerConditionInstance> = emptyList(),
    val enabled: Boolean = true
) {
    fun activeConditionCount(): Int = conditions.count { it.enabled }
}

fun defaultMultiTimeframePriceVsMaRules(idPrefix: String = "pma_mtf"): List<PriceVsMaConditionRule> = listOf(
    ChartTimeframe.M5,
    ChartTimeframe.M15,
    ChartTimeframe.M30,
    ChartTimeframe.H1,
    ChartTimeframe.D1
).mapIndexed { idx, tf ->
    PriceVsMaConditionRule(
        id = "${idPrefix}_${tf.name.lowercase()}_${idx + 1}",
        timeframe = tf,
        maType = MovingAverageType.EMA,
        period = 20,
        leftOperand = PriceMaOperand.CURRENT_CLOSE,
        rightOperand = PriceMaOperand.CURRENT_MA,
        joinOperator = ConditionLogic.OR,
        enabled = true,
        operator = RuleComparisonOperator.GREATER_THAN,
        multiplier = 1.0
    )
}

fun defaultMultiTimeframeMaCrossRules(idPrefix: String = "mac_mtf"): List<MaCrossConditionRule> = listOf(
    ChartTimeframe.M5,
    ChartTimeframe.M15,
    ChartTimeframe.M30,
    ChartTimeframe.H1,
    ChartTimeframe.D1
).mapIndexed { idx, tf ->
    MaCrossConditionRule(
        id = "${idPrefix}_${tf.name.lowercase()}_${idx + 1}",
        timeframe = tf,
        maType = MovingAverageType.EMA,
        pairs = listOf(MovingAverageCrossPair.P5_GT_10),
        innerJoin = ConditionLogic.AND,
        joinOperator = ConditionLogic.OR,
        leftMaType = MovingAverageType.EMA,
        leftPeriod = 5,
        operator = RuleComparisonOperator.GREATER_THAN,
        rightMaType = MovingAverageType.EMA,
        rightPeriod = 10,
        enabled = true
    )
}

fun createDefaultConditionInstance(
    type: ScreenerConditionType,
    instanceId: String,
    enabled: Boolean = true,
    multiTimeframe: Boolean = false
): ScreenerConditionInstance = when (type) {
    ScreenerConditionType.MARKET_CAP -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        marketCapRules = listOf(
            MarketCapConditionRule(
                id = "${instanceId}_mcap_1",
                operator = RuleComparisonOperator.GREATER_THAN,
                minCr = 1000.0,
                maxCr = 50000.0,
                enabled = true
            )
        )
    )
    ScreenerConditionType.VOLUME -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        volumeRules = listOf(
            VolumeConditionRule(
                id = "${instanceId}_vol_1",
                candlesAgo = 1,
                smaPeriod = 20,
                multiplier = 2.0,
                timeframe = ChartTimeframe.D1,
                joinOperator = ConditionLogic.AND,
                enabled = true
            )
        )
    )
    ScreenerConditionType.VOLUME_SMA -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        volumeSmaRules = defaultVolumeSmaConditionRules(idPrefix = "${instanceId}_vsma")
    )
    ScreenerConditionType.TECHNICAL_SCORE -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        technicalScoreRules = listOf(
            TechnicalScoreConditionRule(
                id = "${instanceId}_ts_1",
                timeframe = ChartTimeframe.M15,
                ratings = listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY, ScoreRating.NEUTRAL),
                minScore = null,
                joinOperator = ConditionLogic.OR,
                enabled = true
            )
        )
    )
    ScreenerConditionType.FUNDAMENTAL_SCORE -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        fundamentalTiers = listOf(
            FundamentalQualityTier.ABOVE_AVERAGE,
            FundamentalQualityTier.GOOD,
            FundamentalQualityTier.VERY_GOOD,
            FundamentalQualityTier.EXCELLENT
        ),
        fundamentalInnerJoin = ConditionLogic.OR,
        fundamentalGrowthRules = defaultFundamentalGrowthRules().map { it.copy(id = "${instanceId}_${it.id}") }
    )
    ScreenerConditionType.DOWN_52W_HIGH -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        week52Rules = defaultDown52WHighRules().map { it.copy(id = "${instanceId}_${it.id}") }
    )
    ScreenerConditionType.UP_52W_LOW -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        week52Rules = defaultUp52WLowRules().map { it.copy(id = "${instanceId}_${it.id}") }
    )
    ScreenerConditionType.PRICE_VS_MA -> if (multiTimeframe) {
        ScreenerConditionInstance(
            instanceId = instanceId,
            type = type,
            enabled = enabled,
            labelHint = "Multi-TF: 5m, 15m, 30m, 1h, 1D",
            priceVsMaRules = defaultMultiTimeframePriceVsMaRules(idPrefix = "${instanceId}_pma"),
            priceVsMaMatchMode = ConditionMatchMode.AT_LEAST_N,
            priceVsMaMinMatchCount = 2
        )
    } else {
        ScreenerConditionInstance(
            instanceId = instanceId,
            type = type,
            enabled = enabled,
            labelHint = "Daily",
            priceVsMaRules = listOf(
                PriceVsMaConditionRule(
                    id = "${instanceId}_pma_d1",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    period = 20,
                    leftOperand = PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = PriceMaOperand.CURRENT_MA,
                    joinOperator = ConditionLogic.AND,
                    enabled = true,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    multiplier = 1.0
                )
            )
        )
    }
    ScreenerConditionType.MA_CROSS -> if (multiTimeframe) {
        ScreenerConditionInstance(
            instanceId = instanceId,
            type = type,
            enabled = enabled,
            maCrossRules = defaultMultiTimeframeMaCrossRules(idPrefix = "${instanceId}_mac"),
            maCrossMatchMode = ConditionMatchMode.AT_LEAST_N,
            maCrossMinMatchCount = 2,
            maCrossIncludeIncomplete = false
        )
    } else {
        ScreenerConditionInstance(
            instanceId = instanceId,
            type = type,
            enabled = enabled,
            maCrossRules = listOf(
                MaCrossConditionRule(
                    id = "${instanceId}_mac_d1",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    pairs = listOf(MovingAverageCrossPair.P5_GT_10),
                    innerJoin = ConditionLogic.AND,
                    joinOperator = ConditionLogic.AND,
                    leftMaType = MovingAverageType.EMA,
                    leftPeriod = 10,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    rightMaType = MovingAverageType.EMA,
                    rightPeriod = 20,
                    enabled = true
                )
            ),
            maCrossIncludeIncomplete = false
        )
    }
    ScreenerConditionType.PRICE_INDICATORS -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        priceIndicatorRules = defaultPriceIndicatorRules().map { it.copy(id = "${instanceId}_${it.id}") },
        priceIndicatorsIncludeIncomplete = false
    )
    ScreenerConditionType.SHAREHOLDING_QOQ -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        shareholdingQoqRules = defaultShareholdingQoqRules().map { r ->
            r.copy(
                id = "${instanceId}_${r.id}",
                enabled = r.metric == ShareholdingQoqMetric.PDF_F_PCT
            )
        }
    )
    ScreenerConditionType.RETURN_PERIODS -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        returnPeriodRules = defaultReturnPeriodRules().map { r ->
            r.copy(
                id = "${instanceId}_${r.id}",
                enabled = r.period == ReturnPeriod.M1
            )
        }
    )
    ScreenerConditionType.MARGIN_SCORE -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        marginScoreRules = defaultMarginScoreRules().map { r ->
            r.copy(
                id = "${instanceId}_${r.id}",
                enabled = r.metric == MarginFilterMetric.MARGIN_SCORE
            )
        }
    )
    ScreenerConditionType.UNIFIED_SCORE_GATE -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        labelHint = "FS, RS, SS, MS, MAS",
        unifiedScoreGateRules = defaultUnifiedScoreGateRules(idPrefix = "${instanceId}_usg"),
        unifiedScoreGateMatchMode = ConditionMatchMode.AT_LEAST_N,
        unifiedScoreGateMinMatchCount = 3
    )
    ScreenerConditionType.DYNAMIC_INDICATORS -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        labelHint = "RSI, VWAP, Breakout, 1D%",
        dynamicIndicatorRules = defaultDynamicIndicatorRules(idPrefix = "${instanceId}_dyn"),
        dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
        dynamicIndicatorsMinMatchCount = 1
    )
    ScreenerConditionType.SPECIFIC_ATTRIBUTE -> ScreenerConditionInstance(
        instanceId = instanceId,
        type = type,
        enabled = enabled,
        labelHint = "Sector/Industry Leader, Growth, Margin↑, OSS ≥ 70",
        ssaAttributeTags = emptyList(),
        ssaMatchMode = ConditionMatchMode.ALL,
        ssaMinMatchCount = 1
    )
}

/**
 * Default Chartink-style nested 5-group filter sequence for every newly created screener:
 * Group 1 (ALL): #1 Market Cap > ₹1,000 Cr
 * Group 2 (ANY 2 of 6): #4 FS, #10 Shareholding QoQ, #11 Returns, #12 MS, #7 Daily Price/MA, #8 Daily EMA/SMA Cross
 * Group 3 (ANY 1 of 2): #13 Volume SMA(n) > 50k, #2 Volume & Relative Volume
 * Group 4 (ANY 2 of 3): #3 Technical Score, #7 Multi-TF Price/MA (5m..1D), #8 Multi-TF EMA/SMA Cross (5m..1D)
 * Group 5 (Optional Price Action Pool): #5 Down 52W High, #6 Up 52W Low, #9 Price Indicators (disabled until toggled)
 */
fun defaultChartinkFilterGroups(): List<ScreenerFilterGroup> = listOf(
    ScreenerFilterGroup(
        groupId = "grp_1_base",
        title = "Base Mandatory Filter",
        matchMode = ConditionMatchMode.ALL,
        minPassN = 1,
        conditions = listOf(
            createDefaultConditionInstance(
                type = ScreenerConditionType.MARKET_CAP,
                instanceId = "inst_g1_mcap",
                enabled = true
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "grp_2_fund_daily",
        title = "Fundamental, Margin, Shareholding & Trend",
        matchMode = ConditionMatchMode.AT_LEAST_N,
        minPassN = 2,
        conditions = listOf(
            createDefaultConditionInstance(
                type = ScreenerConditionType.FUNDAMENTAL_SCORE,
                instanceId = "inst_g2_fs",
                enabled = true
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.SHAREHOLDING_QOQ,
                instanceId = "inst_g2_sh",
                enabled = true
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.RETURN_PERIODS,
                instanceId = "inst_g2_ret",
                enabled = true
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.MARGIN_SCORE,
                instanceId = "inst_g2_ms",
                enabled = true
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.PRICE_INDICATORS,
                instanceId = "inst_g2_pma_daily",
                enabled = true
            ).copy(
                priceIndicatorRules = emptyList(),
                priceVsMaRules = defaultPriceVsMaRules(),
                priceIndicatorsIncludeIncomplete = false
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.MA_CROSS,
                instanceId = "inst_g2_mac_daily",
                enabled = true,
                multiTimeframe = false
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "grp_3_vol_surge",
        title = "Volume & Relative Volume Surge",
        matchMode = ConditionMatchMode.AT_LEAST_N,
        minPassN = 1,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "inst_g3_vol_sma",
                type = ScreenerConditionType.VOLUME,
                enabled = true,
                volumeRules = emptyList(),
                volumeSmaRules = defaultVolumeSmaConditionRules(idPrefix = "inst_g3_vol_sma_vsma")
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.VOLUME,
                instanceId = "inst_g3_vol",
                enabled = true
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "grp_4_mtf_tech",
        title = "Multi-Timeframe Technical & Moving Averages",
        matchMode = ConditionMatchMode.AT_LEAST_N,
        minPassN = 2,
        conditions = listOf(
            createDefaultConditionInstance(
                type = ScreenerConditionType.TECHNICAL_SCORE,
                instanceId = "inst_g4_ts",
                enabled = true
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.PRICE_INDICATORS,
                instanceId = "inst_g4_pma_mtf",
                enabled = true
            ).copy(
                priceIndicatorRules = emptyList(),
                priceVsMaRules = defaultMultiTimeframePriceVsMaRules(idPrefix = "inst_g4_pma_mtf_pma"),
                priceVsMaMatchMode = ConditionMatchMode.AT_LEAST_N,
                priceVsMaMinMatchCount = 2,
                priceIndicatorsIncludeIncomplete = false
            ),
            createDefaultConditionInstance(
                type = ScreenerConditionType.MA_CROSS,
                instanceId = "inst_g4_mac_mtf",
                enabled = true,
                multiTimeframe = true
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "grp_5_optional_pa",
        title = "Optional Price Action Pool",
        matchMode = ConditionMatchMode.AT_LEAST_N,
        minPassN = 1,
        conditions = listOf(
            createDefaultConditionInstance(
                type = ScreenerConditionType.PRICE_INDICATORS,
                instanceId = "inst_g5_pi",
                enabled = false
            )
        )
    )
)

fun defaultChartinkScreenerConditionConfig(): ScreenerConditionConfig = ScreenerConditionConfig(
    isCustomized = true,
    filterGroups = defaultChartinkFilterGroups()
)

@Serializable
data class ScreenerConditionConfig(
    val isCustomized: Boolean = false,
    val marketCapEnabled: Boolean = true,
    val marketCapJoin: ConditionLogic = ConditionLogic.AND,
    val volumeEnabled: Boolean = false,
    val volumeJoin: ConditionLogic = ConditionLogic.AND,
    val volumeRules: List<VolumeConditionRule> = defaultVolumeConditionRules(),
    val volumeSmaEnabled: Boolean = false,
    val volumeSmaJoin: ConditionLogic = ConditionLogic.AND,
    val volumeSmaMatchMode: ConditionMatchMode? = null,
    val volumeSmaMinMatchCount: Int = 1,
    val volumeSmaRules: List<VolumeSmaConditionRule> = defaultVolumeSmaConditionRules(),
    val technicalScoreEnabled: Boolean = false,
    val technicalScoreJoin: ConditionLogic = ConditionLogic.AND,
    val technicalScoreRules: List<TechnicalScoreConditionRule> = defaultTechnicalScoreConditionRules(),
    val fundamentalScoreEnabled: Boolean = false,
    val fundamentalScoreJoin: ConditionLogic = ConditionLogic.AND,
    val fundamentalTiers: List<FundamentalQualityTier> = listOf(
        FundamentalQualityTier.ABOVE_AVERAGE,
        FundamentalQualityTier.GOOD,
        FundamentalQualityTier.VERY_GOOD,
        FundamentalQualityTier.EXCELLENT
    ),
    val fundamentalInnerJoin: ConditionLogic = ConditionLogic.OR,
    val downFrom52WHighEnabled: Boolean = false,
    val downFrom52WHighTimeframe: ChartTimeframe = ChartTimeframe.D1,
    val downFrom52WHighJoin: ConditionLogic = ConditionLogic.AND,
    val upFrom52WLowEnabled: Boolean = false,
    val upFrom52WLowTimeframe: ChartTimeframe = ChartTimeframe.D1,
    val upFrom52WLowJoin: ConditionLogic = ConditionLogic.AND,
    val priceVsMaEnabled: Boolean = false,
    val priceVsMaJoin: ConditionLogic = ConditionLogic.AND,
    val priceVsMaMatchMode: ConditionMatchMode? = null,
    val priceVsMaMinMatchCount: Int = 1,
    val priceVsMaRules: List<PriceVsMaConditionRule> = defaultPriceVsMaRules(),
    val maCrossEnabled: Boolean = false,
    val maCrossJoin: ConditionLogic = ConditionLogic.AND,
    val maCrossMatchMode: ConditionMatchMode? = null,
    val maCrossMinMatchCount: Int = 1,
    val maCrossRules: List<MaCrossConditionRule> = defaultMaCrossRules(),
    val maCrossIncludeIncomplete: Boolean = false,
    val overallMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val overallMinMatchCount: Int = 1,
    val marketCapMin: MarketCapMinFilter = MarketCapMinFilter.ABOVE_1000_CR,
    val marketCapCategories: List<MarketCapCategory> = emptyList(),
    val volumeSurgeFilters: List<VolumeWeekAvgFilter> = emptyList(),
    val volumeSurgeMatchMode: ConditionMatchMode = ConditionMatchMode.ANY,
    val volumeSurgeMinMatchCount: Int = 1,
    val volumeRulesMatchMode: ConditionMatchMode? = null,
    val volumeRulesMinMatchCount: Int = 1,
    val technicalScoreMatchMode: ConditionMatchMode? = null,
    val technicalScoreMinMatchCount: Int = 1,
    val fundamentalMatchMode: ConditionMatchMode? = null,
    val fundamentalMinMatchCount: Int = 1,
    val priceRangeEnabled: Boolean = false,
    val priceRangeJoin: ConditionLogic = ConditionLogic.AND,
    val priceRanges: List<PriceRangeFilter> = emptyList(),
    val priceRangeMin: Double? = null,
    val priceRangeMax: Double? = null,
    val sectorEnabled: Boolean = false,
    val sectorJoin: ConditionLogic = ConditionLogic.AND,
    val sectors: List<String> = emptyList(),
    val rsiEnabled: Boolean = false,
    val rsiJoin: ConditionLogic = ConditionLogic.AND,
    val rsiTimeframe: ChartTimeframe = ChartTimeframe.M15,
    val rsiZones: List<RsiZone> = emptyList(),
    val macdEnabled: Boolean = false,
    val macdJoin: ConditionLogic = ConditionLogic.AND,
    val macdTimeframe: ChartTimeframe = ChartTimeframe.M15,
    val macdFilters: List<MacdSignalFilter> = emptyList(),
    val changePercentEnabled: Boolean = false,
    val changePercentJoin: ConditionLogic = ConditionLogic.AND,
    val changeFilters: List<ChangePercentFilter> = emptyList(),
    val priceIndicatorsEnabled: Boolean = false,
    val priceIndicatorsJoin: ConditionLogic = ConditionLogic.AND,
    val priceIndicatorsMatchMode: ConditionMatchMode? = null,
    val priceIndicatorsMinMatchCount: Int = 1,
    val priceIndicatorsIncludeIncomplete: Boolean = false,
    val priceIndicatorRules: List<PriceIndicatorConditionRule> = defaultPriceIndicatorRules(),
    val fundamentalGrowthRules: List<FundamentalGrowthConditionRule> = defaultFundamentalGrowthRules(),
    val fundamentalGrowthMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val fundamentalGrowthMinMatchCount: Int = 1,
    val marketCapRules: List<MarketCapConditionRule> = defaultMarketCapRules(),
    val marketCapMatchMode: ConditionMatchMode? = null,
    val marketCapMinMatchCount: Int = 1,
    val downFrom52WHighRules: List<Week52ConditionRule> = defaultDown52WHighRules(),
    val downFrom52WHighMatchMode: ConditionMatchMode? = null,
    val downFrom52WHighMinMatchCount: Int = 1,
    val upFrom52WLowRules: List<Week52ConditionRule> = defaultUp52WLowRules(),
    val upFrom52WLowMatchMode: ConditionMatchMode? = null,
    val upFrom52WLowMinMatchCount: Int = 1,
    val shareholdingPdfEnabled: Boolean = false,
    val shareholdingPdfJoin: ConditionLogic = ConditionLogic.AND,
    val shareholdingPdfOperator: PdfComparisonOperator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
    val shareholdingPdfThresholdPct: Double = 0.0,
    val shareholdingQoqMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val shareholdingQoqMinMatchCount: Int = 1,
    val shareholdingQoqRules: List<ShareholdingQoqConditionRule> = defaultShareholdingQoqRules(),
    val returnPeriodEnabled: Boolean = false,
    val returnPeriodJoin: ConditionLogic = ConditionLogic.AND,
    val returnPeriodMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val returnPeriodMinMatchCount: Int = 1,
    val returnPeriodRules: List<ReturnPeriodConditionRule> = defaultReturnPeriodRules(),
    val marginScoreEnabled: Boolean = false,
    val marginScoreJoin: ConditionLogic = ConditionLogic.AND,
    val marginScoreMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val marginScoreMinMatchCount: Int = 1,
    val marginScoreRules: List<MarginScoreConditionRule> = defaultMarginScoreRules(),
    val unifiedScoreGateEnabled: Boolean = false,
    val unifiedScoreGateJoin: ConditionLogic = ConditionLogic.AND,
    val unifiedScoreGateMatchMode: ConditionMatchMode = ConditionMatchMode.AT_LEAST_N,
    val unifiedScoreGateMinMatchCount: Int = 3,
    val unifiedScoreGateRules: List<UnifiedScoreGateRule> = defaultUnifiedScoreGateRules(),
    val unifiedScoreGateAttributeTags: List<String> = emptyList(),
    val dynamicIndicatorsEnabled: Boolean = false,
    val dynamicIndicatorsJoin: ConditionLogic = ConditionLogic.AND,
    val dynamicIndicatorsMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val dynamicIndicatorsMinMatchCount: Int = 1,
    val dynamicIndicatorRules: List<DynamicIndicatorRule> = defaultDynamicIndicatorRules(),
    val ssaEnabled: Boolean = false,
    val ssaAttributeTags: List<String> = emptyList(),
    val ssaMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val ssaMinMatchCount: Int = 1,
    val inlineScoreEnabled: Boolean = false,
    val inlineScoreOperator: PriceMaComparisonOperator = PriceMaComparisonOperator.GTE,
    val inlineScoreThreshold: Double = 60.0,
    val inlineScoreMetricKey: String? = null,
    val filterGroups: List<ScreenerFilterGroup> = emptyList(),
    val groupJoinMode: ConditionLogic = ConditionLogic.AND,
    val rootNode: ScreenerNode.Group? = null
) {
    fun hasFilterGroups(): Boolean = rootNode != null || filterGroups.isNotEmpty()

    fun toEffectiveRootNode(): ScreenerNode.Group =
        rootNode ?: ScreenerAstMigration.fromConditionConfig(this)

    fun allEnabledInstances(): List<ScreenerConditionInstance> =
        if (filterGroups.isNotEmpty()) {
            filterGroups.filter { it.enabled }.flatMap { g -> g.conditions.filter { it.enabled } }
        } else {
            emptyList()
        }

    fun hasEnabledConditionType(type: ScreenerConditionType): Boolean = if (rootNode != null) {
        ScreenerAstTree.anyActiveRuleMatching(rootNode) { rule ->
            rule.legacyInstance?.type == type ||
                (type == ScreenerConditionType.SHAREHOLDING_QOQ &&
                    (rule.left as? Operand.Indicator)?.key?.equals("f_pct", true) == true)
        }
    } else if (filterGroups.isNotEmpty()) {
        filterGroups.any { g -> g.enabled && g.conditions.any { it.enabled && it.type == type } }
    } else {
        when (type) {
            ScreenerConditionType.MARKET_CAP -> marketCapEnabled
            ScreenerConditionType.VOLUME -> volumeEnabled
            ScreenerConditionType.VOLUME_SMA -> volumeSmaEnabled
            ScreenerConditionType.TECHNICAL_SCORE -> technicalScoreEnabled
            ScreenerConditionType.FUNDAMENTAL_SCORE -> fundamentalScoreEnabled
            ScreenerConditionType.DOWN_52W_HIGH -> downFrom52WHighEnabled
            ScreenerConditionType.UP_52W_LOW -> upFrom52WLowEnabled
            ScreenerConditionType.PRICE_VS_MA -> priceVsMaEnabled
            ScreenerConditionType.MA_CROSS -> maCrossEnabled
            ScreenerConditionType.PRICE_INDICATORS -> priceIndicatorsEnabled
            ScreenerConditionType.SHAREHOLDING_QOQ -> shareholdingPdfEnabled
            ScreenerConditionType.RETURN_PERIODS -> returnPeriodEnabled
            ScreenerConditionType.MARGIN_SCORE -> marginScoreEnabled
            ScreenerConditionType.UNIFIED_SCORE_GATE -> unifiedScoreGateEnabled
            ScreenerConditionType.DYNAMIC_INDICATORS -> dynamicIndicatorsEnabled
            ScreenerConditionType.SPECIFIC_ATTRIBUTE -> ssaEnabled
        }
    }

    /**
     * Converts this config into editable nested Chartink-style filter groups.
     * - If [filterGroups] is already populated, returns it verbatim.
     * - If this is an uncustomized screener, returns [defaultChartinkFilterGroups].
     * - If this is a legacy saved custom screener without [filterGroups], migrates its
     *   exact active rules into a group preserving its match mode & thresholds so zero rules are lost.
     */
    fun toEffectiveFilterGroups(): List<ScreenerFilterGroup> {
        if (filterGroups.isNotEmpty()) return migrateLegacyFilterGroups(filterGroups)
        if (!isCustomized) return defaultChartinkFilterGroups()

        val legacyActive = mutableListOf<ScreenerConditionInstance>()
        fun addLegacy(type: ScreenerConditionType, enabled: Boolean, id: String) {
            if (!enabled) return
            legacyActive += ScreenerConditionInstance(
                instanceId = id,
                type = type,
                enabled = true
            ).applySectionConfig(this)
        }
        addLegacy(ScreenerConditionType.MARKET_CAP, marketCapEnabled, "legacy_mcap")
        addLegacy(ScreenerConditionType.VOLUME, volumeEnabled, "legacy_vol")
        addLegacy(ScreenerConditionType.VOLUME_SMA, volumeSmaEnabled, "legacy_vol_sma")
        addLegacy(ScreenerConditionType.TECHNICAL_SCORE, technicalScoreEnabled, "legacy_ts")
        addLegacy(ScreenerConditionType.FUNDAMENTAL_SCORE, fundamentalScoreEnabled, "legacy_fs")
        addLegacy(ScreenerConditionType.DOWN_52W_HIGH, downFrom52WHighEnabled, "legacy_h52")
        addLegacy(ScreenerConditionType.UP_52W_LOW, upFrom52WLowEnabled, "legacy_l52")
        addLegacy(ScreenerConditionType.PRICE_VS_MA, priceVsMaEnabled, "legacy_pma")
        addLegacy(ScreenerConditionType.MA_CROSS, maCrossEnabled, "legacy_mac")
        addLegacy(ScreenerConditionType.PRICE_INDICATORS, priceIndicatorsEnabled, "legacy_pi")
        addLegacy(ScreenerConditionType.SHAREHOLDING_QOQ, shareholdingPdfEnabled, "legacy_sh")
        addLegacy(ScreenerConditionType.RETURN_PERIODS, returnPeriodEnabled, "legacy_ret")
        addLegacy(ScreenerConditionType.MARGIN_SCORE, marginScoreEnabled, "legacy_ms")
        addLegacy(ScreenerConditionType.UNIFIED_SCORE_GATE, unifiedScoreGateEnabled, "legacy_usg")
        addLegacy(ScreenerConditionType.DYNAMIC_INDICATORS, dynamicIndicatorsEnabled, "legacy_dyn")
        addLegacy(ScreenerConditionType.SPECIFIC_ATTRIBUTE, ssaEnabled, "legacy_ssa")

        if (legacyActive.isEmpty()) return defaultChartinkFilterGroups()

        val primaryGroup = ScreenerFilterGroup(
            groupId = "grp_legacy_1",
            title = "Saved Filter Group",
            matchMode = overallMatchMode,
            minPassN = overallMinMatchCount.coerceIn(1, legacyActive.size.coerceAtLeast(1)),
            conditions = legacyActive
        )
        val optionalPool = listOf(
            ScreenerConditionType.DOWN_52W_HIGH,
            ScreenerConditionType.UP_52W_LOW,
            ScreenerConditionType.PRICE_INDICATORS
        ).filter { optType -> legacyActive.none { it.type == optType } }
            .map { optType ->
                createDefaultConditionInstance(
                    type = optType,
                    instanceId = "legacy_opt_${optType.name.lowercase()}",
                    enabled = false
                )
            }
        return if (optionalPool.isNotEmpty()) {
            migrateLegacyFilterGroups(
                listOf(
                    primaryGroup,
                    ScreenerFilterGroup(
                        groupId = "grp_optional_pa",
                        title = "Optional Price Action Pool",
                        matchMode = ConditionMatchMode.AT_LEAST_N,
                        minPassN = 1,
                        conditions = optionalPool
                    )
                )
            )
        } else {
            migrateLegacyFilterGroups(listOf(primaryGroup))
        }
    }

    /**
     * Auto-migrates any legacy saved screener rules from old #5 (DOWN_52W_HIGH),
     * #6 (UP_52W_LOW), #7 (PRICE_VS_MA), #8 (MA_CROSS Daily/Multi-TF), #13 (VOLUME_SMA),
     * and #15 (DYNAMIC_INDICATORS) into the clean unified #2 (VOLUME), #9 (PRICE_INDICATORS),
     * and #10 (MA_CROSS) structures with zero data loss. Idempotent.
     */
    fun migrateToUnifiedConditionConfig(): ScreenerConditionConfig {
        val base = if (filterGroups.isEmpty()) {
            val hasLegacyFlatFlag = volumeSmaEnabled || downFrom52WHighEnabled ||
                upFrom52WLowEnabled || priceVsMaEnabled || dynamicIndicatorsEnabled
            if (!isCustomized || !hasLegacyFlatFlag) this
            else copy(filterGroups = toEffectiveFilterGroups())
        } else {
            val migrated = migrateLegacyFilterGroups(filterGroups)
            if (migrated === filterGroups || migrated == filterGroups) this else copy(filterGroups = migrated)
        }
        return if (base.rootNode != null) {
            base
        } else if (base.isCustomized || base.filterGroups.isNotEmpty()) {
            base.copy(rootNode = ScreenerAstMigration.fromConditionConfig(base))
        } else {
            base
        }
    }

    fun enabledSectionCount(): Int {
        if (rootNode != null) {
            return ScreenerAstTree.countActiveRules(rootNode)
        }
        if (filterGroups.isNotEmpty()) {
            return filterGroups.filter { it.enabled }.sumOf { g -> g.conditions.count { it.enabled } }
        }
        return listOf(
            marketCapEnabled,
            volumeEnabled,
            volumeSmaEnabled,
            technicalScoreEnabled,
            fundamentalScoreEnabled,
            downFrom52WHighEnabled,
            upFrom52WLowEnabled,
            priceVsMaEnabled,
            maCrossEnabled,
            priceIndicatorsEnabled,
            shareholdingPdfEnabled,
            returnPeriodEnabled,
            marginScoreEnabled,
            unifiedScoreGateEnabled,
            dynamicIndicatorsEnabled,
            ssaEnabled
        ).count { it }
    }

    fun withoutRemovedConditions(): ScreenerConditionConfig = copy(
        marketCapCategories = emptyList(),
        priceRangeEnabled = false,
        priceRanges = emptyList(),
        priceRangeMin = null,
        priceRangeMax = null,
        sectorEnabled = false,
        sectors = emptyList(),
        rsiEnabled = false,
        rsiZones = emptyList(),
        macdEnabled = false,
        macdFilters = emptyList(),
        changePercentEnabled = false,
        changeFilters = emptyList()
    ).migrateToUnifiedConditionConfig()
}

/**
 * Losslessly migrates any legacy condition instances inside [groups] into the unified
 * 1–10 condition types (#2 VOLUME, #9 PRICE_INDICATORS, #10 MA_CROSS).
 * Returns the original list reference when no legacy entries exist.
 */
fun migrateLegacyFilterGroups(groups: List<ScreenerFilterGroup>): List<ScreenerFilterGroup> {
    var anyChanged = false
    val result = groups.map { group ->
        val nextConditions = ArrayList<ScreenerConditionInstance>(group.conditions.size)
        var groupChanged = false
        for (inst in group.conditions) {
            when (inst.type) {
                ScreenerConditionType.VOLUME_SMA -> {
                    groupChanged = true
                    nextConditions.add(
                        ScreenerConditionInstance(
                            instanceId = inst.instanceId,
                            type = ScreenerConditionType.VOLUME,
                            enabled = inst.enabled,
                            labelHint = inst.labelHint,
                            volumeRules = emptyList(),
                            volumeSmaRules = inst.volumeSmaRules?.ifEmpty { defaultVolumeSmaConditionRules() }
                                ?: defaultVolumeSmaConditionRules(),
                            volumeSmaMatchMode = inst.volumeSmaMatchMode,
                            volumeSmaMinMatchCount = inst.volumeSmaMinMatchCount
                        )
                    )
                }
                ScreenerConditionType.DOWN_52W_HIGH -> {
                    groupChanged = true
                    nextConditions.add(
                        ScreenerConditionInstance(
                            instanceId = inst.instanceId,
                            type = ScreenerConditionType.PRICE_INDICATORS,
                            enabled = inst.enabled,
                            labelHint = inst.labelHint ?: "Down from 52W High",
                            priceIndicatorRules = emptyList(),
                            priceIndicatorsIncludeIncomplete = true,
                            downFrom52WHighRules = inst.week52Rules?.ifEmpty { defaultDown52WHighRules() }
                                ?: defaultDown52WHighRules(),
                            downFrom52WHighMatchMode = inst.week52MatchMode,
                            downFrom52WHighMinMatchCount = inst.week52MinMatchCount
                        )
                    )
                }
                ScreenerConditionType.UP_52W_LOW -> {
                    groupChanged = true
                    nextConditions.add(
                        ScreenerConditionInstance(
                            instanceId = inst.instanceId,
                            type = ScreenerConditionType.PRICE_INDICATORS,
                            enabled = inst.enabled,
                            labelHint = inst.labelHint ?: "Up from 52W Low",
                            priceIndicatorRules = emptyList(),
                            priceIndicatorsIncludeIncomplete = true,
                            upFrom52WLowRules = inst.week52Rules?.ifEmpty { defaultUp52WLowRules() }
                                ?: defaultUp52WLowRules(),
                            upFrom52WLowMatchMode = inst.week52MatchMode,
                            upFrom52WLowMinMatchCount = inst.week52MinMatchCount
                        )
                    )
                }
                ScreenerConditionType.PRICE_VS_MA -> {
                    groupChanged = true
                    nextConditions.add(
                        ScreenerConditionInstance(
                            instanceId = inst.instanceId,
                            type = ScreenerConditionType.PRICE_INDICATORS,
                            enabled = inst.enabled,
                            labelHint = inst.labelHint?.takeUnless { it == "Daily" },
                            priceIndicatorRules = emptyList(),
                            priceIndicatorsIncludeIncomplete = false,
                            priceVsMaRules = inst.priceVsMaRules?.ifEmpty { defaultPriceVsMaRules() }
                                ?: defaultPriceVsMaRules(),
                            priceVsMaMatchMode = inst.priceVsMaMatchMode,
                            priceVsMaMinMatchCount = inst.priceVsMaMinMatchCount,
                            inlineScoreEnabled = inst.inlineScoreEnabled,
                            inlineScoreOperator = inst.inlineScoreOperator,
                            inlineScoreThreshold = inst.inlineScoreThreshold,
                            inlineScoreMetricKey = inst.inlineScoreMetricKey
                        )
                    )
                }
                ScreenerConditionType.DYNAMIC_INDICATORS -> {
                    groupChanged = true
                    val rawRules = inst.dynamicIndicatorRules?.ifEmpty { defaultDynamicIndicatorRules() }
                        ?: defaultDynamicIndicatorRules()
                    val canSplitCrosses = group.matchMode == ConditionMatchMode.ALL &&
                        inst.dynamicIndicatorsMatchMode == ConditionMatchMode.ALL
                    if (canSplitCrosses) {
                        val crossRules = rawRules.filter { it.metric == DynamicIndicatorMetric.EMA_CROSS }
                        val nonCrossRules = rawRules.filterNot { it.metric == DynamicIndicatorMetric.EMA_CROSS }
                        if (nonCrossRules.isNotEmpty()) {
                            nextConditions.add(
                                ScreenerConditionInstance(
                                    instanceId = inst.instanceId,
                                    type = ScreenerConditionType.PRICE_INDICATORS,
                                    enabled = inst.enabled,
                                    labelHint = inst.labelHint,
                                    priceIndicatorRules = emptyList(),
                                    priceIndicatorsIncludeIncomplete = true,
                                    dynamicIndicatorRules = nonCrossRules,
                                    dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
                                    dynamicIndicatorsMinMatchCount = 1
                                )
                            )
                        }
                        if (crossRules.isNotEmpty()) {
                            nextConditions.add(
                                ScreenerConditionInstance(
                                    instanceId = "${inst.instanceId}_mac",
                                    type = ScreenerConditionType.MA_CROSS,
                                    enabled = inst.enabled,
                                    maCrossIncludeIncomplete = true,
                                    maCrossMatchMode = ConditionMatchMode.ALL,
                                    maCrossMinMatchCount = crossRules.count { it.enabled }.coerceAtLeast(1),
                                    maCrossRules = crossRules.map { r ->
                                        MaCrossConditionRule(
                                            id = r.id,
                                            timeframe = r.timeframe,
                                            maType = MovingAverageType.EMA,
                                            leftMaType = MovingAverageType.EMA,
                                            leftPeriod = r.emaPeriod.coerceIn(2, 200),
                                            operator = RuleComparisonOperator.GREATER_THAN,
                                            rightMaType = MovingAverageType.EMA,
                                            rightPeriod = r.compareEmaPeriod.coerceIn(2, 200),
                                            enabled = r.enabled
                                        )
                                    }
                                )
                            )
                        }
                    } else {
                        nextConditions.add(
                            ScreenerConditionInstance(
                                instanceId = inst.instanceId,
                                type = ScreenerConditionType.PRICE_INDICATORS,
                                enabled = inst.enabled,
                                labelHint = inst.labelHint,
                                priceIndicatorRules = emptyList(),
                                priceIndicatorsIncludeIncomplete = true,
                                dynamicIndicatorRules = rawRules,
                                dynamicIndicatorsMatchMode = inst.dynamicIndicatorsMatchMode,
                                dynamicIndicatorsMinMatchCount = inst.dynamicIndicatorsMinMatchCount
                            )
                        )
                    }
                }
                else -> nextConditions.add(inst)
            }
        }
        if (groupChanged) {
            anyChanged = true
            val maxN = nextConditions.count { it.enabled }.coerceAtLeast(1)
            group.copy(
                conditions = nextConditions,
                minPassN = group.minPassN.coerceIn(1, maxN)
            )
        } else {
            group
        }
    }
    return if (anyChanged) result else groups
}

fun ChartTimeframe.toPriceIndicatorTimeframe(): PriceIndicatorTimeframe = when (this) {
    ChartTimeframe.M1 -> PriceIndicatorTimeframe.M1
    ChartTimeframe.M5 -> PriceIndicatorTimeframe.M5
    ChartTimeframe.M10 -> PriceIndicatorTimeframe.M10
    ChartTimeframe.M15 -> PriceIndicatorTimeframe.M15
    ChartTimeframe.M30 -> PriceIndicatorTimeframe.M30
    ChartTimeframe.H1 -> PriceIndicatorTimeframe.H1
    ChartTimeframe.D1 -> PriceIndicatorTimeframe.D1
    ChartTimeframe.W1 -> PriceIndicatorTimeframe.W1
}

enum class RsiZone(val label: String) {
    ALL("Any RSI"),
    OVERSOLD("Oversold (<35)"),
    NEUTRAL("Neutral (35-65)"),
    BULLISH("Bullish (>60)"),
    OVERBOUGHT("Overbought (>70)")
}

enum class MacdSignalFilter(val label: String) {
    ALL("Any MACD"),
    BULLISH("Bullish Cross"),
    BEARISH("Bearish Cross")
}

enum class ChartTimeframe(
    val label: String,
    val interval: String,
    val range: String,
    val isIntraday: Boolean
) {
    M1("1m", "1m", "1d", true),
    M5("5m", "5m", "5d", true),
    M10("10m", "5m", "5d", true),
    M15("15m", "15m", "5d", true),
    M30("30m", "30m", "1mo", true),
    H1("1H", "60m", "1mo", true),
    D1("Daily", "1d", "1y", false),
    W1("Weekly", "1wk", "2y", false);

    companion object {
        fun fromLabel(raw: String?): ChartTimeframe? {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return null
            return entries.firstOrNull {
                it.label.equals(clean, ignoreCase = true) ||
                    it.name.equals(clean, ignoreCase = true) ||
                    it.interval.equals(clean, ignoreCase = true)
            } ?: when (clean.lowercase(java.util.Locale.US)) {
                "1d", "d", "daily", "day" -> D1
                "1w", "1wk", "w", "weekly", "week" -> W1
                "60m", "1h", "h1", "hour" -> H1
                else -> null
            }
        }
    }
}

enum class ChartStyle(val label: String) {
    CANDLE("Candles"),
    AREA("Area")
}

enum class ChartPeriodTimeframe(
    val label: String,
    val interval: String,
    val range: String,
    val isIntraday: Boolean
) {
    D1("1D", "5m", "5d", true),
    W1("1W", "15m", "5d", true),
    M1("1M", "1h", "1mo", true),
    M3("3M", "1d", "3mo", false),
    M6("6M", "1d", "6mo", false),
    Y1("1Y", "1d", "1y", false),
    Y5("5Y", "1wk", "5y", false);

    fun defaultCandleInterval(): ChartCandleInterval = when (this) {
        D1 -> ChartCandleInterval.M5
        W1 -> ChartCandleInterval.M15
        M1 -> ChartCandleInterval.H1
        M3, M6, Y1 -> ChartCandleInterval.D1
        Y5 -> ChartCandleInterval.W1
    }
}

enum class ChartCandleInterval(
    val label: String,
    val yahooInterval: String,
    val defaultRange: String,
    val isIntraday: Boolean,
    val bucketSeconds: Long
) {
    M1("1m", "1m", "1d", true, 60L),
    M5("5m", "5m", "5d", true, 300L),
    M10("10m", "5m", "5d", true, 600L),
    M15("15m", "5m", "5d", true, 900L),
    M30("30m", "5m", "5d", true, 1800L),
    H1("1h", "60m", "1mo", true, 3600L),
    D1("1D", "1d", "1y", false, 86400L),
    W1("1w", "1wk", "2y", false, 604800L);

    fun yahooRangeFor(period: ChartPeriodTimeframe): String = when (this) {
        M1 -> when (period) {
            ChartPeriodTimeframe.D1 -> "1d"
            else -> "5d"
        }
        M5, M10 -> when (period) {
            ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1 -> "5d"
            else -> "1mo"
        }
        M15 -> when (period) {
            ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1 -> "5d"
            else -> "1mo"
        }
        M30 -> when (period) {
            ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1 -> "5d"
            else -> "1mo"
        }
        H1 -> when (period) {
            ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1 -> "5d"
            ChartPeriodTimeframe.M1 -> "1mo"
            ChartPeriodTimeframe.M3 -> "3mo"
            ChartPeriodTimeframe.M6 -> "6mo"
            ChartPeriodTimeframe.Y1, ChartPeriodTimeframe.Y5 -> "1y"
        }
        D1 -> when (period) {
            ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1, ChartPeriodTimeframe.M1, ChartPeriodTimeframe.M3 -> "3mo"
            ChartPeriodTimeframe.M6 -> "6mo"
            ChartPeriodTimeframe.Y1 -> "1y"
            ChartPeriodTimeframe.Y5 -> "5y"
        }
        W1 -> when (period) {
            ChartPeriodTimeframe.Y5 -> "5y"
            else -> "2y"
        }
    }
}

enum class ChartDrawingTool(val label: String) {
    NONE("Crosshair"),
    TRENDLINE("Trendline"),
    HORIZONTAL_LINE("H-Line")
}

data class ChartDrawingPoint(
    val candleIndex: Int,
    val price: Double
)

sealed interface ChartDrawing {
    val id: String

    data class TrendLine(
        override val id: String,
        val start: ChartDrawingPoint,
        val end: ChartDrawingPoint
    ) : ChartDrawing

    data class HorizontalLine(
        override val id: String,
        val price: Double
    ) : ChartDrawing
}

data class PeriodReturnSummary(
    val period: ChartPeriodTimeframe,
    val startPrice: Double,
    val endPrice: Double,
    val changeAmount: Double,
    val changePercent: Double
)

data class MacdSeriesResult(
    val macdLine: List<Double>,
    val signalLine: List<Double>,
    val histogram: List<Double>
)

data class TechnicalChartAnalysis(
    val trendVerdict: String,
    val maAlignment: String,
    val rsiNote: String,
    val macdNote: String,
    val vwapNote: String,
    val supportLevel: Double,
    val resistanceLevel: Double,
    val periodHigh: Double,
    val periodLow: Double,
    val isBullishBias: Boolean
)

enum class IntradaySignal(val label: String, val isBullish: Boolean?) {
    VWAP_BREAKOUT("VWAP Breakout", true),
    MACD_BULLISH("MACD Bullish", true),
    VOLUME_SURGE("Volume Surge", null),
    RSI_OVERSOLD("RSI Bounce", true),
    NEAR_HIGH("Near Day High", true),
    BEARISH_PRESSURE("Below VWAP", false),
    CONSOLIDATING("Consolidating", null)
}

@Immutable
data class OhlcCandle(
    val timestampSec: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long
)

@Immutable
data class PivotLevels(
    val pivot: Double,
    val r1: Double,
    val r2: Double,
    val s1: Double,
    val s2: Double,
    val r3: Double = r2 + (r1 - pivot),
    val s3: Double = s2 - (pivot - s1)
)

@Immutable
data class TechnicalSummary(
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val isMacdBullish: Boolean,
    val vwap: Double,
    val vwapSeries: List<Double>,
    val ema20Series: List<Double>,
    val ema50Series: List<Double>,
    val volumeRatio: Double,
    val pivots: PivotLevels,
    val primarySignal: IntradaySignal,
    val technicalScore: Int,
    val technicalRating: ScoreRating,
    val beta: Double? = null
)

@Immutable
data class FundamentalMetrics(
    val qoqGrowthPct: Double,
    val qoqYoyGrowthPct: Double,
    val ttmGrowthPct: Double,
    val yoyGrowthPct: Double,
    val peRatio: Double,
    val roePct: Double,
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
    val pegRatio: Double? = null
)

@Immutable
data class FundamentalSummary(
    val metrics: FundamentalMetrics,
    val fundamentalScore: Int,
    val fundamentalRating: ScoreRating
)

@Immutable
data class MarketIndex(
    val symbol: String,
    val displayName: String,
    val price: Double,
    val previousClose: Double,
    val change: Double,
    val changePercent: Double,
    val lastUpdatedMillis: Long,
    val isDelayed: Boolean = false,
    val delayMinutes: Int = 0,
    val dataSource: String = ""
)

@Immutable
data class StockMetadata(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val sector: String,
    val marketCapCategory: MarketCapCategory,
    val marketCapCr: Long,
    val fundamentals: FundamentalMetrics,
    val isGrowwMostBought: Boolean = false,
    val mostBoughtRank: Int = Int.MAX_VALUE,
    val mtfLeverage: Int? = null,
    val exchange: String = "NSE"
)

object ScreenerBasePool {
    const val MASTER_QUALITY = "MASTER_QUALITY"
    const val FULL_UNIVERSE = "FULL_UNIVERSE"

    fun normalize(raw: String?): String =
        if (raw == FULL_UNIVERSE) FULL_UNIVERSE else MASTER_QUALITY
}

@Immutable
@Serializable
data class SavedScreener(
    val id: String,
    val name: String,
    val screenerTab: GrowwScreenerTab = GrowwScreenerTab.INTRADAY,
    val timeframe: ChartTimeframe = ChartTimeframe.M5,
    val conditionLogic: ConditionLogic = ConditionLogic.AND,
    val marketCapMin: MarketCapMinFilter = MarketCapMinFilter.ABOVE_1000_CR,
    val selectedPresets: List<ScreenerPreset> = emptyList(),
    val selectedCaps: List<MarketCapCategory> = emptyList(),
    val selectedSectors: List<String> = emptyList(),
    val selectedRsiZones: List<RsiZone> = emptyList(),
    val selectedMacdFilters: List<MacdSignalFilter> = emptyList(),
    val selectedChanges: List<ChangePercentFilter> = emptyList(),
    val selectedVolWeekAvgs: List<VolumeWeekAvgFilter> = emptyList(),
    val selected52WHighs: List<Week52HighFilter> = emptyList(),
    val selected52WLows: List<Week52LowFilter> = emptyList(),
    val selectedTsRatings: List<ScoreRating> = emptyList(),
    val selectedFsRatings: List<ScoreRating> = emptyList(),
    val sortOption: SortOption = SortOption.CHANGE_DESC,
    val conditionConfig: ScreenerConditionConfig = ScreenerConditionConfig(),
    val createdAtMillis: Long = 0L,
    val conditionMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val minMatchCount: Int = 1,
    val selectedPriceRanges: List<PriceRangeFilter> = emptyList(),
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val isSystemMaster: Boolean = false,
    val canDelete: Boolean = true,
    val basePoolMode: String = ScreenerBasePool.MASTER_QUALITY,
    val alertEnabled: Boolean = true,
    val updatedAtMillis: Long = 0L,
    val tsTimeframe: String? = null,
    val deletedAtMillis: Long = 0L
) {
    fun effectiveMutationTimestamp(): Long = maxOf(updatedAtMillis, deletedAtMillis)

    val usesMasterQualityPool: Boolean
        get() = !isSystemMaster && ScreenerBasePool.normalize(basePoolMode) == ScreenerBasePool.MASTER_QUALITY

    val effectiveGroupCount: Int
        get() {
            val root = conditionConfig.rootNode
            if (root != null) {
                val subGroups = root.children.filterIsInstance<ScreenerNode.Group>()
                if (subGroups.isEmpty()) return if (root.isActive && root.children.isNotEmpty()) 1 else 0
                val activeSubs = subGroups.count { it.isActive && it.children.isNotEmpty() }
                return if (activeSubs > 0) activeSubs else subGroups.size
            }
            val groups = conditionConfig.filterGroups
            val active = groups.count { g -> g.conditions.any { it.enabled } }
            return if (active > 0) active else groups.size
        }

    val effectiveActiveRuleCount: Int
        get() = conditionConfig.enabledSectionCount()
}

@Immutable
data class IntradayStock(
    val metadata: StockMetadata,
    val lastPrice: Double,
    val previousClose: Double,
    val openPrice: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val week52High: Double,
    val week52Low: Double,
    val volume: Long,
    val weekAvgVolume: Long,
    val volumeVsWeekAvgPercent: Double,
    val downFrom52WHighPercent: Double,
    val upFrom52WLowPercent: Double,
    val change: Double,
    val changePercent: Double,
    val candles: List<OhlcCandle>,
    val technicals: TechnicalSummary,
    val fundamentalSummary: FundamentalSummary,
    val lastUpdatedMillis: Long,
    val isFromCache: Boolean = false,
    val exchangeTimestampMillis: Long = 0L,
    val fetchedAtMillis: Long = lastUpdatedMillis,
    val oneDayAgoVolume: Long = 0L,
    val dailyWeekAvgVolume: Long = weekAvgVolume,
    val fifteenDayAvgVolume: Long = weekAvgVolume,
    val oneMonthAvgVolume: Long = weekAvgVolume,
    val candlesByTimeframe: Map<ChartTimeframe, List<OhlcCandle>> = emptyMap(),
    val technicalsByTimeframe: Map<ChartTimeframe, TechnicalSummary> = emptyMap(),
    val maSignalsByTimeframe: Map<ChartTimeframe, Long> = emptyMap(),
    val candlesByPriceTimeframe: Map<PriceIndicatorTimeframe, List<OhlcCandle>> = emptyMap(),
    val shareholdingPdf: ShareholdingPdfMetric? = null,
    val returnSummary: ReturnScoreSummary = ReturnScoreSummary(),
    val marginSummary: MarginScoreSummary = MarginScoreSummary()
)

data class BrokerageBreakdown(
    val turnover: Double,
    val requiredMargin: Double,
    val leverageMultiplier: Double,
    val brokerage: Double,
    val stt: Double,
    val exchangeTxnCharge: Double,
    val sebiCharges: Double,
    val stampDuty: Double,
    val gst: Double,
    val totalCharges: Double,
    val breakevenPrice: Double,
    val grossPnl: Double,
    val netPnl: Double,
    val stopLossPnl: Double,
    val riskRewardRatio: Double
)

@Serializable
data class PortfolioHolding(
    val symbol: String,
    val quantity: Double = 1.0,
    val avgBuyPrice: Double = 0.0,
    val addedAtMillis: Long = 0L
)

@Serializable
data class PortfolioPdfDocument(
    val id: String,
    val fileName: String,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val addedAtMillis: Long
)

enum class StockActionVerdict(val label: String) {
    STRONG_BUY("Strong Buy"),
    BUY("Buy"),
    HOLD("Hold"),
    SELL("Sell"),
    STRONG_SELL("Strong Sell");

    companion object {
        fun fromScore(compositeScore: Double): StockActionVerdict = when {
            compositeScore >= 75.0 -> STRONG_BUY
            compositeScore >= 60.0 -> BUY
            compositeScore >= 40.0 -> HOLD
            compositeScore >= 25.0 -> SELL
            else -> STRONG_SELL
        }
    }
}

fun normalizeStockActionVerdict(raw: String?): StockActionVerdict? {
    val text = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        text == "strong buy" || text.contains("strong bullish") || text.contains("strong positive") ->
            StockActionVerdict.STRONG_BUY
        text == "strong sell" || text.contains("strong bearish") || text.contains("strong negative") ||
            text == "high risk" ->
            StockActionVerdict.STRONG_SELL
        text == "neutral / hold" || text == "neutral" || text == "hold" ||
            text == "balanced" || text == "mixed" || text == "fair" ->
            StockActionVerdict.HOLD
        text.contains("strong buy") -> StockActionVerdict.STRONG_BUY
        text.contains("strong sell") -> StockActionVerdict.STRONG_SELL
        text.contains("sell") || text.contains("bearish") || text.contains("caution") ||
            text.contains("weak") || text.contains("negative") || text.contains("reduce") ->
            StockActionVerdict.SELL
        text.contains("buy") || text.contains("bullish") || text.contains("favorable") ||
            text.contains("positive") || text.contains("accumulate") ->
            StockActionVerdict.BUY
        text.contains("hold") || text.contains("neutral") || text.contains("balanced") ->
            StockActionVerdict.HOLD
        else -> null
    }
}

data class AiStockAnalysis(
    val symbol: String,
    val stance: String,
    val headline: String,
    val technicalSummary: String,
    val timeframeHighlights: List<String>,
    val fundamentalSummary: String,
    val growthDrivers: List<String>,
    val keyRisks: List<String>,
    val actionPlan: String,
    val generatedAtMillis: Long,
    val action: String = "",
    val confidence: String = "",
    val reason: String = "",
    val risk: String = "",
    val analysisMode: String = "Swing"
)

data class AiPortfolioReview(
    val overallHealth: String,
    val headline: String,
    val sectorAndDiversification: String,
    val multiTimeframeMomentum: String,
    val fundamentalQualitySummary: String,
    val topStrengths: List<String>,
    val watchouts: List<String>,
    val generatedAtMillis: Long
)

data class QuickAiTake(
    val symbol: String,
    val verdict: String,
    val bullets: List<String>,
    val generatedAtMillis: Long
)
