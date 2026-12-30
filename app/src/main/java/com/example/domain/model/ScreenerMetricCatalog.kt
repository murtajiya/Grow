package com.example.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class ScreenerMetricEntry(
    val key: String,
    val label: String,
    val shortLabel: String,
    val category: String,
    val source: PriceIndicatorSource,
    val timeframe: PriceIndicatorTimeframe = PriceIndicatorTimeframe.D1,
    val period: Int = 1,
    val defaultThreshold: Double = 60.0,
    val defaultOperator: PriceComparisonOperator = PriceComparisonOperator.GREATER_THAN_OR_EQUAL,
    val allowNegative: Boolean = false,
    val minValue: Double = -1_000_000_000.0,
    val maxValue: Double = 1_000_000_000.0,
    val hint: String = ""
) {
    fun buildThresholdRule(
        id: String,
        operator: PriceComparisonOperator = defaultOperator,
        threshold: Double = defaultThreshold
    ): PriceIndicatorConditionRule = PriceIndicatorConditionRule(
        id = id,
        left = PriceIndicatorOperand(
            source = source,
            timeframe = timeframe,
            period = period,
            candleOffset = 0
        ),
        operator = operator,
        right = PriceIndicatorOperand(
            source = PriceIndicatorSource.SINGLE,
            timeframe = timeframe,
            period = 1,
            candleOffset = 0,
            constantValue = threshold
        ),
        useIncompleteCandle = true,
        enabled = true
    )
}

/**
 * Single canonical, strictly deduplicated catalog of all numeric score, technical,
 * and fundamental variables shared by:
 * - Inline `[Metric▾] [Op▾] [Value]` threshold rows
 * - `9. Price Indicators (Multi-TF)` rule cards
 * - Screener Search Bar (`AddConditionPickerDialog`)
 *
 * Every entry evaluates strictly from already-cached in-memory data (`UnifiedScoreEngine`,
 * `UnifiedVolumeGainerEngine`, `IntradayStock`, and cached candles) with 0 extra network calls.
 */
object ScreenerMetricCatalog {

    val canonicalMetrics: List<ScreenerMetricEntry> = listOf(
        // ── Unified Scores ──────────────────────────────────────────────────────────
        ScreenerMetricEntry(
            key = "score_tot",
            label = "TOT (Total Score)",
            shortLabel = "TOT",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_TOT,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Total composite score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_ts",
            label = "TS (Technical Score)",
            shortLabel = "TS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_TS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Technical score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_mas",
            label = "MAS (Moving Avg Score)",
            shortLabel = "MAS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_MAS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Moving average alignment score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_fs",
            label = "FS (Fundamental Score)",
            shortLabel = "FS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_FS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Fundamental quality score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_ms",
            label = "MS (Margin Score)",
            shortLabel = "MS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_MS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Margin strength score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_rs",
            label = "RS (Relative Strength)",
            shortLabel = "RS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_RS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Multi-period relative strength score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "score_ss",
            label = "SS (Shareholding Score)",
            shortLabel = "SS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_SS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Shareholding QoQ score (0–100)"
        ),
        ScreenerMetricEntry(
            key = "f_pct_qoq",
            label = "F% (P+F+D QoQ %)",
            shortLabel = "F%",
            category = "Scores",
            source = PriceIndicatorSource.F_PCT,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 100.0,
            hint = "Promoter + FII + DII QoQ change (%)"
        ),

        // ── Return Periods (RS) ─────────────────────────────────────────────────────
        ScreenerMetricEntry(
            key = "rs_1d",
            label = "RS 1D (%)",
            shortLabel = "RS 1D",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_1D,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 1000.0,
            hint = "1-day return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_1w",
            label = "RS 1W (%)",
            shortLabel = "RS 1W",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_1W,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 5000.0,
            hint = "1-week return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_1m",
            label = "RS 1M (%)",
            shortLabel = "RS 1M",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_1M,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 5000.0,
            hint = "1-month return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_3m",
            label = "RS 3M (%)",
            shortLabel = "RS 3M",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_3M,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 10000.0,
            hint = "3-month return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_6m",
            label = "RS 6M (%)",
            shortLabel = "RS 6M",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_6M,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 10000.0,
            hint = "6-month return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_1y",
            label = "RS 1Y (%)",
            shortLabel = "RS 1Y",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_1Y,
            defaultThreshold = 10.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 50000.0,
            hint = "1-year return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_3y",
            label = "RS 3Y (%)",
            shortLabel = "RS 3Y",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_3Y,
            defaultThreshold = 20.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 100000.0,
            hint = "3-year return (%)"
        ),
        ScreenerMetricEntry(
            key = "rs_5y",
            label = "RS 5Y (%)",
            shortLabel = "RS 5Y",
            category = "Returns",
            source = PriceIndicatorSource.RETURN_5Y,
            defaultThreshold = 30.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 100000.0,
            hint = "5-year return (%)"
        ),

        // ── Volume Gainer Scores (8 Timeframes) ─────────────────────────────────────
        ScreenerMetricEntry(
            key = "vg_1m",
            label = "VG Score (1m)",
            shortLabel = "VG 1m",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.M1,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "1-min Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_5m",
            label = "VG Score (5m)",
            shortLabel = "VG 5m",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.M5,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "5-min Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_10m",
            label = "VG Score (10m)",
            shortLabel = "VG 10m",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.M10,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "10-min Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_15m",
            label = "VG Score (15m)",
            shortLabel = "VG 15m",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "15-min Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_30m",
            label = "VG Score (30m)",
            shortLabel = "VG 30m",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.M30,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "30-min Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_1h",
            label = "VG Score (1h)",
            shortLabel = "VG 1h",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.H1,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "1-hour Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_1d",
            label = "VG Score (1D)",
            shortLabel = "VG 1D",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Daily Volume Gainer score"
        ),
        ScreenerMetricEntry(
            key = "vg_1w",
            label = "VG Score (1W)",
            shortLabel = "VG 1W",
            category = "Volume Gainer",
            source = PriceIndicatorSource.VG_MTF,
            timeframe = PriceIndicatorTimeframe.W1,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Weekly Volume Gainer score"
        ),

        // ── Indicators & Price Metrics ──────────────────────────────────────────────
        ScreenerMetricEntry(
            key = "rsi_14",
            label = "RSI (14)",
            shortLabel = "RSI",
            category = "Indicators",
            source = PriceIndicatorSource.RSI,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 55.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Relative Strength Index (14, Daily)"
        ),
        ScreenerMetricEntry(
            key = "macd",
            label = "MACD (12,26,9)",
            shortLabel = "MACD",
            category = "Indicators",
            source = PriceIndicatorSource.MACD,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 0.0,
            allowNegative = true,
            hint = "MACD line value (12, 26, 9, Daily)"
        ),
        ScreenerMetricEntry(
            key = "change_pct",
            label = "% Change (1D)",
            shortLabel = "% Chg",
            category = "Price",
            source = PriceIndicatorSource.CHANGE_PCT,
            defaultThreshold = 0.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 1000.0,
            hint = "Today's percentage price change"
        ),
        ScreenerMetricEntry(
            key = "down_52w_high",
            label = "Down from 52W High (%)",
            shortLabel = "↓52W High %",
            category = "Price",
            source = PriceIndicatorSource.DOWN_52W_HIGH,
            defaultThreshold = 10.0,
            defaultOperator = PriceComparisonOperator.LESS_THAN_OR_EQUAL,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Distance below 52-week high (%)"
        ),
        ScreenerMetricEntry(
            key = "up_52w_low",
            label = "Up from 52W Low (%)",
            shortLabel = "↑52W Low %",
            category = "Price",
            source = PriceIndicatorSource.UP_52W_LOW,
            defaultThreshold = 20.0,
            minValue = 0.0,
            maxValue = 10000.0,
            hint = "Distance above 52-week low (%)"
        ),
        ScreenerMetricEntry(
            key = "close",
            label = "Close (₹)",
            shortLabel = "Close",
            category = "Price",
            source = PriceIndicatorSource.CLOSE,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Latest close price (₹)"
        ),
        ScreenerMetricEntry(
            key = "open",
            label = "Open (₹)",
            shortLabel = "Open",
            category = "Price",
            source = PriceIndicatorSource.OPEN,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Session open price (₹)"
        ),
        ScreenerMetricEntry(
            key = "high",
            label = "High (₹)",
            shortLabel = "High",
            category = "Price",
            source = PriceIndicatorSource.HIGH,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Session high price (₹)"
        ),
        ScreenerMetricEntry(
            key = "low",
            label = "Low (₹)",
            shortLabel = "Low",
            category = "Price",
            source = PriceIndicatorSource.LOW,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Session low price (₹)"
        ),
        ScreenerMetricEntry(
            key = "volume",
            label = "Volume",
            shortLabel = "Volume",
            category = "Price",
            source = PriceIndicatorSource.VOLUME,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100_000.0,
            minValue = 0.0,
            hint = "Latest daily traded volume"
        ),
        ScreenerMetricEntry(
            key = "vwap",
            label = "VWAP (₹)",
            shortLabel = "VWAP",
            category = "Indicators",
            source = PriceIndicatorSource.VWAP,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Session VWAP level (₹)"
        ),
        ScreenerMetricEntry(
            key = "supertrend",
            label = "Supertrend (₹)",
            shortLabel = "Supertrend",
            category = "Indicators",
            source = PriceIndicatorSource.SUPERTREND,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Supertrend (10,3) value (₹)"
        ),
        ScreenerMetricEntry(
            key = "ema_20",
            label = "EMA (20)",
            shortLabel = "EMA(20)",
            category = "Indicators",
            source = PriceIndicatorSource.EMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Exponential Moving Average"
        ),
        ScreenerMetricEntry(
            key = "sma_20",
            label = "SMA (20)",
            shortLabel = "SMA(20)",
            category = "Indicators",
            source = PriceIndicatorSource.SMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Simple Moving Average"
        ),

        // ── Fundamentals ────────────────────────────────────────────────────────────
        ScreenerMetricEntry(
            key = "market_cap",
            label = "Market Cap (₹ Cr)",
            shortLabel = "Mkt Cap",
            category = "Fundamentals",
            source = PriceIndicatorSource.MARKET_CAP,
            defaultThreshold = 1000.0,
            minValue = 0.0,
            hint = "Market capitalization in ₹ Crore"
        ),
        ScreenerMetricEntry(
            key = "pe_ratio",
            label = "P/E Ratio",
            shortLabel = "P/E",
            category = "Fundamentals",
            source = PriceIndicatorSource.PE_RATIO,
            defaultThreshold = 30.0,
            defaultOperator = PriceComparisonOperator.LESS_THAN_OR_EQUAL,
            minValue = 0.0,
            hint = "Price-to-earnings ratio"
        ),
        ScreenerMetricEntry(
            key = "opm_pct",
            label = "OPM (%)",
            shortLabel = "OPM%",
            category = "Fundamentals",
            source = PriceIndicatorSource.OPM_PCT,
            defaultThreshold = 15.0,
            allowNegative = true,
            minValue = -200.0,
            maxValue = 200.0,
            hint = "Operating profit margin (%)"
        ),
        ScreenerMetricEntry(
            key = "npm_pct",
            label = "NPM (%)",
            shortLabel = "NPM%",
            category = "Fundamentals",
            source = PriceIndicatorSource.NPM_PCT,
            defaultThreshold = 10.0,
            allowNegative = true,
            minValue = -200.0,
            maxValue = 200.0,
            hint = "Net profit margin (%)"
        ),
        ScreenerMetricEntry(
            key = "ebitda_pct",
            label = "EBITDA Margin (%)",
            shortLabel = "EBITDA%",
            category = "Fundamentals",
            source = PriceIndicatorSource.EBITDA_PCT,
            defaultThreshold = 15.0,
            allowNegative = true,
            minValue = -200.0,
            maxValue = 200.0,
            hint = "EBITDA margin (%)"
        )
    ).distinctBy { it.key }

    private val byKey: Map<String, ScreenerMetricEntry> =
        canonicalMetrics.associateBy { it.key }

    fun findByKey(key: String?): ScreenerMetricEntry? =
        key?.let { byKey[it] }

    fun findByUnifiedScoreMetric(metric: UnifiedScoreMetric): ScreenerMetricEntry = when (metric) {
        UnifiedScoreMetric.TOT -> byKey.getValue("score_tot")
        UnifiedScoreMetric.TS -> byKey.getValue("score_ts")
        UnifiedScoreMetric.MAS -> byKey.getValue("score_mas")
        UnifiedScoreMetric.FS -> byKey.getValue("score_fs")
        UnifiedScoreMetric.MS -> byKey.getValue("score_ms")
        UnifiedScoreMetric.RS -> byKey.getValue("score_rs")
        UnifiedScoreMetric.SS -> byKey.getValue("score_ss")
    }

    fun findForOperand(operand: PriceIndicatorOperand): ScreenerMetricEntry? =
        canonicalMetrics.firstOrNull { entry ->
            entry.source == operand.source &&
                (!entry.source.usesPeriod || entry.period == operand.period) &&
                (entry.source != PriceIndicatorSource.VG_MTF || entry.timeframe == operand.timeframe)
        }

    fun resolveDisplayLabel(operand: PriceIndicatorOperand): String {
        if (operand.source == PriceIndicatorSource.SINGLE) return operand.displayLabel()
        return findForOperand(operand)?.shortLabel ?: operand.displayLabel()
    }
}
