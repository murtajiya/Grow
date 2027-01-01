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
    val hint: String = "",
    val aliases: List<String> = emptyList()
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
            label = "OSS (Overall Stock Score)",
            shortLabel = "OSS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_TOT,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Overall Stock Score: FS25% + MS10% + RS20% + SS10% + TS15% + MAS20%",
            aliases = listOf("oss", "tot", "total", "overall", "composite")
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
            label = "TS (Legacy MAS)",
            shortLabel = "TS",
            category = "Scores",
            source = PriceIndicatorSource.SCORE_MAS,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Mapped to unified Technical Score (0–100)"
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

        // ── Master Volume Gainer (Single Configurable MTF Indicator) ───────────────
        ScreenerMetricEntry(
            key = UnifiedIndicatorRegistry.CANONICAL_MVG_KEY,
            label = UnifiedIndicatorRegistry.CANONICAL_MVG_LABEL,
            shortLabel = UnifiedIndicatorRegistry.CANONICAL_MVG_SHORT_LABEL,
            category = UnifiedIndicatorRegistry.CANONICAL_MVG_CATEGORY,
            source = PriceIndicatorSource.MVG_SCORE,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Master Volume Gainer score (0–100) across 1m/5m/10m/15m/30m/1h/1D/1W with candle offset",
            aliases = UnifiedIndicatorRegistry.MVG_ALIASES
        ),
        ScreenerMetricEntry(
            key = "mvg_bullish",
            label = "MVG Bullish Score",
            shortLabel = "MVG Bull",
            category = UnifiedIndicatorRegistry.CANONICAL_MVG_CATEGORY,
            source = PriceIndicatorSource.MVG_BULLISH,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Directional Bullish MVG score (0–100) — high during volume-backed buying surges",
            aliases = listOf("mvg", "bullish", "buying surge", "volume gainer")
        ),
        ScreenerMetricEntry(
            key = "mvg_bearish",
            label = "MVG Bearish Score",
            shortLabel = "MVG Bear",
            category = UnifiedIndicatorRegistry.CANONICAL_MVG_CATEGORY,
            source = PriceIndicatorSource.MVG_BEARISH,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 60.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Directional Bearish MVG score (0–100) — high during volume-backed selloffs",
            aliases = listOf("mvg", "bearish", "selling surge", "distribution")
        ),
        ScreenerMetricEntry(
            key = "mvg_pressure",
            label = "MVG Pressure Status",
            shortLabel = "MVG Press",
            category = UnifiedIndicatorRegistry.CANONICAL_MVG_CATEGORY,
            source = PriceIndicatorSource.MVG_PRESSURE,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 1.0,
            allowNegative = true,
            minValue = -2.0,
            maxValue = 2.0,
            hint = "+2 Strong Buying, +1 Buying, 0 Neutral, -1 Selling, -2 Strong Selling",
            aliases = listOf("mvg", "pressure", "buying", "selling", "strong buying", "strong selling", "neutral")
        ),
        ScreenerMetricEntry(
            key = "mvg_confidence",
            label = "MVG Data Confidence",
            shortLabel = "MVG Conf",
            category = UnifiedIndicatorRegistry.CANONICAL_MVG_CATEGORY,
            source = PriceIndicatorSource.MVG_CONFIDENCE,
            timeframe = PriceIndicatorTimeframe.M15,
            defaultThreshold = 2.0,
            minValue = 1.0,
            maxValue = 3.0,
            hint = "3 = High confidence, 2 = Medium confidence, 1 = Low confidence",
            aliases = listOf("mvg", "confidence", "reliability", "data quality")
        ),

        // ── Indicators & Price Metrics ──────────────────────────────────────────────
        ScreenerMetricEntry(
            key = "rsi_14",
            label = "RSI (14)",
            shortLabel = "RSI",
            category = "Indicators",
            source = PriceIndicatorSource.RSI,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 55.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Relative Strength Index (14, Daily)",
            aliases = listOf("relative strength index", "overbought", "oversold", "momentum")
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
            hint = "MACD line value (12, 26, 9, Daily)",
            aliases = listOf("moving average convergence divergence", "momentum")
        ),
        ScreenerMetricEntry(
            key = "macd_signal",
            label = "MACD Signal (9)",
            shortLabel = "MACD Sig",
            category = "Indicators",
            source = PriceIndicatorSource.MACD_SIGNAL,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 0.0,
            allowNegative = true,
            hint = "MACD signal line (12, 26, 9, Daily)",
            aliases = listOf("macd sig", "signal line", "momentum")
        ),
        ScreenerMetricEntry(
            key = "macd_hist",
            label = "MACD Histogram",
            shortLabel = "MACD Hist",
            category = "Indicators",
            source = PriceIndicatorSource.MACD_HIST,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 0.0,
            allowNegative = true,
            hint = "MACD histogram (MACD - Signal, Daily)",
            aliases = listOf("macdh", "histogram", "momentum")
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
            hint = "Today's percentage price change",
            aliases = listOf("percent change", "chg", "gain")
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
            hint = "Distance below 52-week high (%)",
            aliases = listOf("52w high", "drawdown", "ath")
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
            hint = "Distance above 52-week low (%)",
            aliases = listOf("52w low")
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
            hint = "Latest close price (₹)",
            aliases = listOf("ohlc", "ltp", "price", "c")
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
            hint = "Session open price (₹)",
            aliases = listOf("ohlc", "o")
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
            hint = "Session high price (₹)",
            aliases = listOf("ohlc", "h", "highest")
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
            hint = "Session low price (₹)",
            aliases = listOf("ohlc", "l", "lowest")
        ),
        ScreenerMetricEntry(
            key = "hl2",
            label = "HL2 (H+L)/2",
            shortLabel = "HL2",
            category = "Price",
            source = PriceIndicatorSource.HL2,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Median price (High + Low) / 2",
            aliases = listOf("median price", "midpoint", "mid", "derived")
        ),
        ScreenerMetricEntry(
            key = "hlc3",
            label = "HLC3 (H+L+C)/3",
            shortLabel = "HLC3",
            category = "Price",
            source = PriceIndicatorSource.HLC3,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Typical price (High + Low + Close) / 3",
            aliases = listOf("typical price", "tp", "derived")
        ),
        ScreenerMetricEntry(
            key = "ohlc4",
            label = "OHLC4 (O+H+L+C)/4",
            shortLabel = "OHLC4",
            category = "Price",
            source = PriceIndicatorSource.OHLC4,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Average price (Open + High + Low + Close) / 4",
            aliases = listOf("average price", "avg price", "derived")
        ),
        ScreenerMetricEntry(
            key = "weighted_close",
            label = "Weighted Close (H+L+2C)/4",
            shortLabel = "WClose",
            category = "Price",
            source = PriceIndicatorSource.WEIGHTED_CLOSE,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Weighted close (High + Low + 2×Close) / 4",
            aliases = listOf("hlcc4", "wclose", "wc", "weighted", "derived")
        ),
        ScreenerMetricEntry(
            key = "volume",
            label = "Volume",
            shortLabel = "Volume",
            category = "Volume",
            source = PriceIndicatorSource.VOLUME,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100_000.0,
            minValue = 0.0,
            hint = "Latest daily traded volume",
            aliases = listOf("vol", "shares")
        ),
        ScreenerMetricEntry(
            key = "obv",
            label = "OBV (On-Balance Volume)",
            shortLabel = "OBV",
            category = "Volume",
            source = PriceIndicatorSource.OBV,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 0.0,
            allowNegative = true,
            hint = "Cumulative volume flow (On-Balance Volume)",
            aliases = listOf("on balance volume", "volume flow")
        ),
        ScreenerMetricEntry(
            key = "mfi_14",
            label = "MFI (14)",
            shortLabel = "MFI",
            category = "Volume",
            source = PriceIndicatorSource.MFI,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 50.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Money Flow Index (14, Daily)",
            aliases = listOf("money flow index", "volume rsi")
        ),
        ScreenerMetricEntry(
            key = "vwap",
            label = "VWAP (₹)",
            shortLabel = "VWAP",
            category = "Volume",
            source = PriceIndicatorSource.VWAP,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Session Volume-Weighted Average Price (₹)",
            aliases = listOf("volume weighted average price", "session vwap")
        ),
        ScreenerMetricEntry(
            key = "supertrend",
            label = "Supertrend (10,3)",
            shortLabel = "Supertrend",
            category = "Trend",
            source = PriceIndicatorSource.SUPERTREND,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Supertrend (10,3) level (₹)",
            aliases = listOf("st", "super trend")
        ),
        ScreenerMetricEntry(
            key = "supertrend_dir",
            label = "Supertrend Dir (+1/-1)",
            shortLabel = "ST Dir",
            category = "Trend",
            source = PriceIndicatorSource.SUPERTREND_DIR,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 1.0,
            allowNegative = true,
            minValue = -1.0,
            maxValue = 1.0,
            hint = "Supertrend direction (+1 Bullish, -1 Bearish)",
            aliases = listOf("st dir", "supertrend signal", "super trend", "trend direction")
        ),
        ScreenerMetricEntry(
            key = "ema_20",
            label = "EMA (20)",
            shortLabel = "EMA(20)",
            category = "Moving Averages",
            source = PriceIndicatorSource.EMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Exponential Moving Average",
            aliases = listOf("exponential moving average", "ma")
        ),
        ScreenerMetricEntry(
            key = "sma_20",
            label = "SMA (20)",
            shortLabel = "SMA(20)",
            category = "Moving Averages",
            source = PriceIndicatorSource.SMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Simple Moving Average",
            aliases = listOf("simple moving average", "ma")
        ),
        ScreenerMetricEntry(
            key = "wma_20",
            label = "WMA (20)",
            shortLabel = "WMA(20)",
            category = "Moving Averages",
            source = PriceIndicatorSource.WMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Weighted Moving Average",
            aliases = listOf("weighted moving average", "ma")
        ),
        ScreenerMetricEntry(
            key = "vwma_20",
            label = "VWMA (20)",
            shortLabel = "VWMA(20)",
            category = "Moving Averages",
            source = PriceIndicatorSource.VWMA,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "20-period Volume-Weighted Moving Average",
            aliases = listOf("volume weighted moving average", "vol ma", "ma")
        ),
        ScreenerMetricEntry(
            key = "upper_bb",
            label = "Bollinger Upper Band (20,2)",
            shortLabel = "Upper BB",
            category = "Volatility",
            source = PriceIndicatorSource.UPPER_BB,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Upper Bollinger Band (SMA 20 + 2σ)",
            aliases = listOf("bb upper", "ubb", "bollinger", "bands", "bb")
        ),
        ScreenerMetricEntry(
            key = "middle_bb",
            label = "Bollinger Middle Band (20)",
            shortLabel = "Middle BB",
            category = "Volatility",
            source = PriceIndicatorSource.MIDDLE_BB,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Middle Bollinger Band (SMA 20)",
            aliases = listOf("bb middle", "mbb", "bb mid", "bollinger", "bands", "bb")
        ),
        ScreenerMetricEntry(
            key = "lower_bb",
            label = "Bollinger Lower Band (20,2)",
            shortLabel = "Lower BB",
            category = "Volatility",
            source = PriceIndicatorSource.LOWER_BB,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Lower Bollinger Band (SMA 20 - 2σ)",
            aliases = listOf("bb lower", "lbb", "bollinger", "bands", "bb")
        ),
        ScreenerMetricEntry(
            key = "bb_width",
            label = "Bollinger Band Width (%)",
            shortLabel = "BB Width%",
            category = "Volatility",
            source = PriceIndicatorSource.BB_WIDTH,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 5.0,
            minValue = 0.0,
            hint = "BB width ((Upper - Lower) / Middle) %",
            aliases = listOf("bbw", "squeeze", "bollinger width", "bb")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_tenkan",
            label = "Ichimoku Tenkan (9)",
            shortLabel = "Tenkan",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_TENKAN,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Conversion line (9-period midpoint)",
            aliases = listOf("tenkan-sen", "conversion line", "ichi", "cloud")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_kijun",
            label = "Ichimoku Kijun (26)",
            shortLabel = "Kijun",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_BASE_LINE,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Base line (26-period midpoint)",
            aliases = listOf("kijun-sen", "base line", "ichi", "cloud")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_senkou_a",
            label = "Ichimoku Senkou A",
            shortLabel = "Senkou A",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_SENKOU_A,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Leading Span A displaced 26 bars (no look-ahead)",
            aliases = listOf("span a", "senkou span a", "leading span a", "ichi", "cloud")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_senkou_b",
            label = "Ichimoku Senkou B",
            shortLabel = "Senkou B",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_SENKOU_B,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Leading Span B displaced 26 bars (no look-ahead)",
            aliases = listOf("span b", "senkou span b", "leading span b", "ichi", "cloud")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_cloud_top",
            label = "Ichimoku Cloud Top",
            shortLabel = "Cloud Top",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_CLOUD_TOP,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Max(Senkou A, Senkou B) displaced 26 bars",
            aliases = listOf("kumo top", "cloud upper", "span max", "ichi")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_cloud_bottom",
            label = "Ichimoku Cloud Bottom",
            shortLabel = "Cloud Bot",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_CLOUD_BOTTOM,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Min(Senkou A, Senkou B) displaced 26 bars",
            aliases = listOf("kumo bottom", "cloud lower", "span min", "ichi")
        ),
        ScreenerMetricEntry(
            key = "ichimoku_chikou",
            label = "Ichimoku Chikou (Ref -26)",
            shortLabel = "Chikou",
            category = "Ichimoku",
            source = PriceIndicatorSource.ICHIMOKU_CHIKOU,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Close[-26] reference (no look-ahead)",
            aliases = listOf("chikou span", "lagging span", "ichi")
        ),
        ScreenerMetricEntry(
            key = "pivot_r1",
            label = "Pivot R1",
            shortLabel = "Pivot R1",
            category = "Pivots",
            source = PriceIndicatorSource.PIVOT_R1,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Classic Pivot Resistance 1",
            aliases = listOf("resistance 1", "r1", "classic pivot")
        ),
        ScreenerMetricEntry(
            key = "pivot_s1",
            label = "Pivot S1",
            shortLabel = "Pivot S1",
            category = "Pivots",
            source = PriceIndicatorSource.PIVOT_S1,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 100.0,
            minValue = 0.0,
            hint = "Classic Pivot Support 1",
            aliases = listOf("support 1", "s1", "classic pivot")
        ),
        ScreenerMetricEntry(
            key = "atr_14",
            label = "ATR (14)",
            shortLabel = "ATR(14)",
            category = "Volatility",
            source = PriceIndicatorSource.ATR,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 10.0,
            minValue = 0.0,
            hint = "Average True Range (14, Wilder)",
            aliases = listOf("average true range", "volatility")
        ),
        ScreenerMetricEntry(
            key = "adx_14",
            label = "ADX (14)",
            shortLabel = "ADX(14)",
            category = "Trend",
            source = PriceIndicatorSource.ADX,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 25.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Average Directional Index (14)",
            aliases = listOf("average directional index", "trend strength", "dmi")
        ),
        ScreenerMetricEntry(
            key = "plus_di_14",
            label = "+DI (14)",
            shortLabel = "+DI(14)",
            category = "Trend",
            source = PriceIndicatorSource.PLUS_DI,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 20.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Positive Directional Indicator (14)",
            aliases = listOf("pdi", "dmi+", "di+")
        ),
        ScreenerMetricEntry(
            key = "minus_di_14",
            label = "-DI (14)",
            shortLabel = "-DI(14)",
            category = "Trend",
            source = PriceIndicatorSource.MINUS_DI,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 14,
            defaultThreshold = 20.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Negative Directional Indicator (14)",
            aliases = listOf("mdi", "dmi-", "di-")
        ),
        ScreenerMetricEntry(
            key = "cci_20",
            label = "CCI (20)",
            shortLabel = "CCI(20)",
            category = "Momentum",
            source = PriceIndicatorSource.CCI,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 20,
            defaultThreshold = 100.0,
            allowNegative = true,
            hint = "Commodity Channel Index (20)",
            aliases = listOf("commodity channel index")
        ),
        ScreenerMetricEntry(
            key = "stoch_k",
            label = "Stochastic %K (14,3,3)",
            shortLabel = "Stoch %K",
            category = "Momentum",
            source = PriceIndicatorSource.STOCH_K,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 50.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Smoothed Stochastic %K (14,3,3)",
            aliases = listOf("stoch", "fast stoch", "%k")
        ),
        ScreenerMetricEntry(
            key = "stoch_d",
            label = "Stochastic %D (14,3,3)",
            shortLabel = "Stoch %D",
            category = "Momentum",
            source = PriceIndicatorSource.STOCH_D,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = 50.0,
            minValue = 0.0,
            maxValue = 100.0,
            hint = "Smoothed Stochastic %D (14,3,3)",
            aliases = listOf("stoch", "slow stoch", "%d")
        ),
        ScreenerMetricEntry(
            key = "williams_r",
            label = "Williams %R (14)",
            shortLabel = "Will %R",
            category = "Momentum",
            source = PriceIndicatorSource.WILLIAMS_R,
            timeframe = PriceIndicatorTimeframe.D1,
            defaultThreshold = -20.0,
            allowNegative = true,
            minValue = -100.0,
            maxValue = 0.0,
            hint = "Williams %R oscillator (14)",
            aliases = listOf("willr", "w%r", "percent r")
        ),
        ScreenerMetricEntry(
            key = "roc_12",
            label = "ROC (12) %",
            shortLabel = "ROC(12)",
            category = "Momentum",
            source = PriceIndicatorSource.ROC,
            timeframe = PriceIndicatorTimeframe.D1,
            period = 12,
            defaultThreshold = 0.0,
            allowNegative = true,
            hint = "Rate of Change % (12)",
            aliases = listOf("rate of change", "momentum")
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

    fun findByKey(key: String?): ScreenerMetricEntry? {
        if (key.isNullOrBlank()) return null
        return byKey[key] ?: byKey[UnifiedIndicatorRegistry.normalizeKey(key)]
    }

    /** Preserves exact original timeframe for legacy saved keys such as `vg_1m..vg_1w`. */
    fun resolveLegacyTimeframe(key: String?): PriceIndicatorTimeframe? =
        UnifiedIndicatorRegistry.resolveLegacyVgTimeframe(key)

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
                (!entry.source.usesPeriod || entry.source.effectivePeriod(entry.period) == operand.source.effectivePeriod(operand.period))
        }

    fun matchesQuery(entry: ScreenerMetricEntry, rawQuery: String): Boolean =
        UnifiedIndicatorRegistry.matchesSearchTokens(
            rawQuery,
            entry.label,
            entry.shortLabel,
            entry.category,
            entry.hint,
            entry.key,
            entry.aliases.joinToString(" ")
        )

    fun resolveDisplayLabel(operand: PriceIndicatorOperand): String {
        if (operand.source == PriceIndicatorSource.SINGLE) return operand.displayLabel()
        if (operand.source == PriceIndicatorSource.MVG_SCORE) {
            return "${UnifiedIndicatorRegistry.CANONICAL_MVG_SHORT_LABEL} (${operand.timeframe.shortLabel})"
        }
        if (operand.source == PriceIndicatorSource.MVG_BULLISH ||
            operand.source == PriceIndicatorSource.MVG_BEARISH ||
            operand.source == PriceIndicatorSource.MVG_PRESSURE ||
            operand.source == PriceIndicatorSource.MVG_CONFIDENCE
        ) {
            return "${operand.source.shortBaseName} (${operand.timeframe.shortLabel})"
        }
        if (operand.source == PriceIndicatorSource.VG_MTF) {
            return "VG-Legacy (${operand.timeframe.shortLabel})"
        }
        return findForOperand(operand)?.shortLabel ?: operand.displayLabel()
    }
}
