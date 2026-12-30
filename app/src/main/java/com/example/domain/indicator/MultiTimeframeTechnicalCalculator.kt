package com.example.domain.indicator

import com.example.domain.model.OhlcCandle
import com.example.domain.model.ScoreRating
import com.example.util.MarketHoursUtil
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

enum class IndicatorSignal(val label: String) {
    BUY("Buy"),
    NEUTRAL("Neutral"),
    SELL("Sell")
}

data class TechnicalIndicatorReading(
    val name: String,
    val formattedValue: String,
    val signal: IndicatorSignal,
    val isOscillator: Boolean
)

data class TimeframeTechnicalSummary(
    val timeframeLabel: String,
    val score: Int,
    val rating: ScoreRating,
    val oscillatorBuy: Int,
    val oscillatorNeutral: Int,
    val oscillatorSell: Int,
    val maBuy: Int,
    val maNeutral: Int,
    val maSell: Int,
    val totalBuy: Int,
    val totalNeutral: Int,
    val totalSell: Int,
    val readings: List<TechnicalIndicatorReading>,
    val candleCount: Int,
    val oscillatorRec: Double = 0.0,
    val maRec: Double = 0.0,
    val overallRec: Double = 0.0,
    val nonMaBuy: Int = 0,
    val nonMaNeutral: Int = 0,
    val nonMaSell: Int = 0,
    val nonMaRec: Double = 0.0,
    val nonMaScore: Int = score
)

/**
 * Single shared, zero-allocation-in-loops consensus Technical Score (TS 0–100) calculator
 * modeled on TradingView, Investing.com, and Groww across all 8 timeframes
 * (`1m`, `5m`, `10m`, `15m`, `30m`, `1h`, `1D`, `1W`):
 *
 * - **Oscillators (50% weight — 10 core indicators + optional Beta):**
 *   RSI(14), Stochastic %K(14,3,3), CCI(20), ADX(14) with +DI/-DI, Awesome Oscillator(5,34),
 *   Momentum(10), MACD(12,26,9), StochRSI(14), Williams %R(14), Ultimate Oscillator(7,14,28),
 *   and Beta (risk-adjusted volatility; omitted neutrally when unavailable).
 *
 * - **Moving Averages & Trend (50% weight — up to 16 indicators):**
 *   EMA & SMA across periods 10, 20, 30, 50, 100, 200, intraday VWAP, Ichimoku Base Line(26),
 *   Hull MA(9), and Supertrend(10,3).
 *
 * Results are cached in a shared [ConcurrentHashMap] keyed by `symbol + timeframe + lastCandleTimestamp`
 * so Screener, Watchlist, Portfolio, and Stock Chart never recompute identical candles.
 */
object MultiTimeframeTechnicalCalculator {

    val TIMEFRAME_ORDER = listOf("1m", "5m", "10m", "15m", "30m", "1h", "1D", "1W")

    private const val MAX_CACHE_ENTRIES = 4_000
    private val summaryCache = ConcurrentHashMap<String, TimeframeTechnicalSummary>(512)
    private val fastRecCache = ConcurrentHashMap<String, Double>(1024)
    private val cachedBetaBySymbol = ConcurrentHashMap<String, Double>(1024)

    fun clearCache() {
        summaryCache.clear()
        fastRecCache.clear()
    }

    private fun normalizeBetaKey(symbol: String): String {
        val trimmed = symbol.trim().uppercase(Locale.US)
        val withoutExchange = trimmed.substringAfter(':')
        return withoutExchange.substringBefore('.').trim()
    }

    /**
     * Stores a real fetched Beta value (from TradingView India or Yahoo Finance) for reuse
     * across Screener, Watchlist, Portfolio, Table View, and Chart Open with zero extra network calls.
     */
    fun putCachedBeta(symbol: String?, beta: Double?) {
        if (symbol.isNullOrBlank() || beta == null || !beta.isFinite()) return
        val key = normalizeBetaKey(symbol)
        if (key.isNotEmpty()) {
            cachedBetaBySymbol[key] = beta
        }
    }

    fun getCachedBeta(symbol: String?): Double? {
        if (symbol.isNullOrBlank()) return null
        val key = normalizeBetaKey(symbol)
        if (key.isEmpty()) return null
        return cachedBetaBySymbol[key]?.takeIf { it.isFinite() }
    }

    /**
     * Standard risk-adjusted volatility vote for Beta:
     * - `0.8 .. 1.3`: Buy (+1) — healthy market-aligned momentum
     * - `0.5 ..< 0.8` or `1.3 < .. 1.6`: Neutral (0)
     * - `< 0.5` or `> 1.6`: Sell (-1) — overly sluggish or excessively volatile
     * - `null` / non-finite: null (omitted neutrally without skewing the score)
     */
    fun voteBeta(beta: Double?): Int? {
        if (beta == null || !beta.isFinite()) return null
        return when {
            beta in 0.8..1.3 -> 1
            beta in 0.5..1.6 -> 0
            else -> -1
        }
    }

    private fun buildCacheKey(
        symbol: String?,
        timeframeLabel: String,
        lastTimestampSec: Long,
        candleCount: Int,
        lastClose: Double,
        includeVwap: Boolean,
        beta: Double?
    ): String? {
        if (symbol.isNullOrBlank()) return null
        val priceBucket = (lastClose * 100.0).roundToLong()
        val betaBucket = beta?.takeIf { it.isFinite() }?.let { (it * 100.0).roundToInt() }?.toString() ?: "na"
        return "${symbol.uppercase(Locale.US)}|$timeframeLabel|$lastTimestampSec|$candleCount|$priceBucket|${if (includeVwap) 1 else 0}|$betaBucket"
    }

    private fun trimCachesIfNeeded() {
        if (summaryCache.size > MAX_CACHE_ENTRIES) {
            summaryCache.clear()
        }
        if (fastRecCache.size > MAX_CACHE_ENTRIES) {
            fastRecCache.clear()
        }
    }

    /**
     * Fast path for Screener / Watchlist / Portfolio bulk scoring: computes the exact 50/50
     * consensus Recommend.All value in `[-1.0 .. +1.0]` using primitive `DoubleArray` math
     * without allocating [TechnicalIndicatorReading] strings, backed by the shared cache.
     */
    fun evaluateRecommendAllFast(
        rawCandles: List<OhlcCandle>,
        lastPrice: Double = rawCandles.lastOrNull()?.close ?: 0.0,
        includeVwap: Boolean = true,
        symbol: String? = null,
        timeframeLabel: String = "M5",
        beta: Double? = null
    ): Double {
        if (rawCandles.size < 2 || !lastPrice.isFinite() || lastPrice <= 0.0) return 0.0
        val lastRaw = rawCandles[rawCandles.lastIndex]
        val cacheKey = buildCacheKey(
            symbol = symbol,
            timeframeLabel = timeframeLabel,
            lastTimestampSec = lastRaw.timestampSec,
            candleCount = rawCandles.size,
            lastClose = lastPrice,
            includeVwap = includeVwap,
            beta = beta
        )
        if (cacheKey != null) {
            fastRecCache[cacheKey]?.let { return it }
            summaryCache[cacheKey]?.let {
                fastRecCache[cacheKey] = it.overallRec
                return it.overallRec
            }
        }

        val arrays = extractPrimitiveArrays(rawCandles, lastPrice) ?: return 0.0
        val n = arrays.size
        if (n < 2) return 0.0

        val closes = arrays.closes
        val highs = arrays.highs
        val lows = arrays.lows
        val volumes = arrays.volumes
        val timestamps = arrays.timestamps
        val effPrice = closes[n - 1]

        var oscBuy = 0
        var oscSell = 0
        var oscTotal = 0

        // 1. RSI(14)
        val rsiSeries = computeRsiSeriesPrimitive(closes, 14)
        if (rsiSeries.isNotEmpty()) {
            val rsiCurr = rsiSeries[rsiSeries.size - 1]
            val rsiPrev = if (rsiSeries.size >= 2) rsiSeries[rsiSeries.size - 2] else Double.NaN
            if (rsiCurr.isFinite()) {
                oscTotal++
                val v = voteRsi(rsiCurr, rsiPrev)
                if (v > 0) oscBuy++ else if (v < 0) oscSell++
            }
        } else {
            val rsiFallback = computeRsiLastPrimitive(closes, min(14, n - 1))
            if (rsiFallback.isFinite()) {
                oscTotal++
                val v = voteRsi(rsiFallback, Double.NaN)
                if (v > 0) oscBuy++ else if (v < 0) oscSell++
            }
        }

        // 2. Stochastic %K(14,3,3)
        val stochPacked = computeStochasticPacked(highs, lows, closes, 14, 3, 3)
        if (stochPacked != null) {
            oscTotal++
            val k = stochPacked[0]
            val d = stochPacked[1]
            if (k < 20.0 && k > d) oscBuy++ else if (k > 80.0 && k < d) oscSell++
        }

        // 3. CCI(20)
        val cciPacked = computeCciPacked(highs, lows, closes, 20)
        if (cciPacked != null) {
            oscTotal++
            val curr = cciPacked[0]
            val prev = cciPacked[1]
            if (curr < -100.0 && curr > prev) oscBuy++ else if (curr > 100.0 && curr < prev) oscSell++
        }

        // 4. ADX(14) with +DI / -DI
        val adxPacked = computeAdxPacked(highs, lows, closes, 14)
        if (adxPacked != null) {
            oscTotal++
            val adx = adxPacked[0]
            val plusDi = adxPacked[1]
            val minusDi = adxPacked[2]
            if (adx > 20.0 && plusDi > minusDi) oscBuy++ else if (adx > 20.0 && minusDi > plusDi) oscSell++
        }

        // 5. Awesome Oscillator(5,34)
        val aoPacked = computeAwesomeOscillatorPacked(highs, lows)
        if (aoPacked != null) {
            oscTotal++
            val curr = aoPacked[0]
            val prev = aoPacked[1]
            val prev2 = aoPacked[2]
            val v = voteAwesomeOsc(curr, prev, prev2)
            if (v > 0) oscBuy++ else if (v < 0) oscSell++
        }

        // 6. Momentum(10)
        if (n > 11) {
            val momCurr = closes[n - 1] - closes[n - 11]
            val momPrev = closes[n - 2] - closes[n - 12]
            if (momCurr.isFinite() && momPrev.isFinite()) {
                oscTotal++
                val v = voteMomentum(momCurr, momPrev)
                if (v > 0) oscBuy++ else if (v < 0) oscSell++
            }
        }

        // 7. MACD(12,26,9)
        val macdPacked = computeMacdPacked(closes)
        if (macdPacked != null) {
            oscTotal++
            if (macdPacked[0] > macdPacked[1]) oscBuy++ else if (macdPacked[0] < macdPacked[1]) oscSell++
        }

        // 8. StochRSI(14)
        val stochRsiPacked = computeStochRsiPacked(rsiSeries, 14)
        if (stochRsiPacked != null) {
            oscTotal++
            val k = stochRsiPacked[0]
            val d = stochRsiPacked[1]
            if (k < 20.0 && k > d) oscBuy++ else if (k > 80.0 && k < d) oscSell++
        }

        // 9. Williams %R(14)
        val willRPacked = computeWilliamsRPacked(highs, lows, closes, 14)
        if (willRPacked != null) {
            oscTotal++
            val curr = willRPacked[0]
            val prev = willRPacked[1]
            if (curr < -80.0 && curr > prev) oscBuy++ else if (curr > -20.0 && curr < prev) oscSell++
        }

        // 10. Ultimate Oscillator(7,14,28)
        val uo = computeUltimateOscillatorPrimitive(highs, lows, closes)
        if (uo.isFinite()) {
            oscTotal++
            if (uo > 70.0) oscBuy++ else if (uo < 30.0) oscSell++
        }

        // 11. Beta (risk-adjusted volatility; omitted neutrally if unavailable)
        val betaVote = voteBeta(beta)
        if (betaVote != null) {
            oscTotal++
            if (betaVote > 0) oscBuy++ else if (betaVote < 0) oscSell++
        }

        // --- Moving Averages & Trend (50% weight) ---
        var maBuy = 0
        var maSell = 0
        var maTotal = 0

        val periods = MA_PERIODS
        for (idx in periods.indices) {
            val p = periods[idx]
            val ema = computeEmaLastPrimitive(closes, p)
            if (ema.isFinite() && ema > 0.0) {
                maTotal++
                val v = maVote(effPrice, ema)
                if (v > 0) maBuy++ else if (v < 0) maSell++
            }
            val sma = computeSmaLastPrimitive(closes, p)
            if (sma.isFinite() && sma > 0.0) {
                maTotal++
                val v = maVote(effPrice, sma)
                if (v > 0) maBuy++ else if (v < 0) maSell++
            }
        }
        if (maTotal == 0) {
            val ema5 = computeEmaLastPrimitive(closes, min(5, n))
            if (ema5.isFinite() && ema5 > 0.0) {
                maTotal++
                val v = maVote(effPrice, ema5)
                if (v > 0) maBuy++ else if (v < 0) maSell++
            }
        }

        // Intraday VWAP
        if (includeVwap) {
            val vwap = computeSessionVwapPrimitive(highs, lows, closes, volumes, timestamps)
            if (vwap.isFinite() && vwap > 0.0) {
                maTotal++
                val v = maVote(effPrice, vwap)
                if (v > 0) maBuy++ else if (v < 0) maSell++
            }
        }

        // Ichimoku Base Line(26)
        if (n >= 26) {
            val kijun = computeKijun26Primitive(highs, lows)
            if (kijun.isFinite() && kijun > 0.0) {
                maTotal++
                val v = maVote(effPrice, kijun)
                if (v > 0) maBuy++ else if (v < 0) maSell++
            }
        }

        // Hull MA(9)
        val hma = computeHullMaPrimitive(closes, 9)
        if (hma.isFinite() && hma > 0.0) {
            maTotal++
            val v = maVote(effPrice, hma)
            if (v > 0) maBuy++ else if (v < 0) maSell++
        }

        // Supertrend(10, 3)
        val stPacked = computeSupertrendPacked(highs, lows, closes, 10, 3.0)
        if (stPacked != null) {
            maTotal++
            val dir = stPacked[1]
            if (dir > 0.0) maBuy++ else if (dir < 0.0) maSell++
        }

        val oscRec = if (oscTotal > 0) (oscBuy - oscSell).toDouble() / oscTotal.toDouble() else 0.0
        val maRec = if (maTotal > 0) (maBuy - maSell).toDouble() / maTotal.toDouble() else 0.0
        val overallRec = when {
            oscTotal > 0 && maTotal > 0 -> (oscRec * 0.5 + maRec * 0.5)
            oscTotal > 0 -> oscRec
            maTotal > 0 -> maRec
            else -> 0.0
        }.coerceIn(-1.0, 1.0)

        if (cacheKey != null) {
            trimCachesIfNeeded()
            fastRecCache[cacheKey] = overallRec
        }
        return overallRec
    }

    /**
     * Full multi-indicator evaluation returning per-indicator readings, oscillator & MA buy/neutral/sell
     * counts, 50/50 weighted consensus TS score (0..100), and color-coded rating label.
     * Cached in [summaryCache] by `symbol + timeframeLabel + lastCandleTimestamp`.
     */
    fun evaluate(
        timeframeLabel: String,
        rawCandles: List<OhlcCandle>,
        includeVwap: Boolean,
        symbol: String? = null,
        livePriceOverride: Double? = null,
        beta: Double? = null
    ): TimeframeTechnicalSummary? {
        if (rawCandles.size < 2) return null
        val lastRaw = rawCandles[rawCandles.lastIndex]
        val effLastPrice = livePriceOverride?.takeIf { it.isFinite() && it > 0.0 } ?: lastRaw.close
        if (!effLastPrice.isFinite() || effLastPrice <= 0.0) return null

        val cacheKey = buildCacheKey(
            symbol = symbol,
            timeframeLabel = timeframeLabel,
            lastTimestampSec = lastRaw.timestampSec,
            candleCount = rawCandles.size,
            lastClose = effLastPrice,
            includeVwap = includeVwap,
            beta = beta
        )
        if (cacheKey != null) {
            summaryCache[cacheKey]?.let { return it }
        }

        val arrays = extractPrimitiveArrays(rawCandles, effLastPrice) ?: return null
        val n = arrays.size
        if (n < 2) return null

        val closes = arrays.closes
        val highs = arrays.highs
        val lows = arrays.lows
        val volumes = arrays.volumes
        val timestamps = arrays.timestamps
        val lastClose = closes[n - 1]

        val readings = ArrayList<TechnicalIndicatorReading>(28)

        // ==================== OSCILLATORS (50% WEIGHT) ====================
        // 1. RSI(14)
        val rsiSeries = computeRsiSeriesPrimitive(closes, 14)
        if (rsiSeries.isNotEmpty()) {
            val rsiCurr = rsiSeries[rsiSeries.size - 1]
            val rsiPrev = if (rsiSeries.size >= 2) rsiSeries[rsiSeries.size - 2] else Double.NaN
            if (rsiCurr.isFinite()) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "RSI (14)",
                        formattedValue = fmt2(rsiCurr),
                        signal = signalFromVote(voteRsi(rsiCurr, rsiPrev)),
                        isOscillator = true
                    )
                )
            }
        } else {
            val rsiFallback = computeRsiLastPrimitive(closes, min(14, n - 1))
            if (rsiFallback.isFinite()) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "RSI (14)",
                        formattedValue = fmt2(rsiFallback),
                        signal = signalFromVote(voteRsi(rsiFallback, Double.NaN)),
                        isOscillator = true
                    )
                )
            }
        }

        // 2. Stochastic %K(14, 3, 3)
        computeStochasticPacked(highs, lows, closes, 14, 3, 3)?.let { stoch ->
            val k = stoch[0]
            val d = stoch[1]
            val sig = when {
                k < 20.0 && k > d -> IndicatorSignal.BUY
                k > 80.0 && k < d -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Stoch %K (14,3,3)", fmt2(k), sig, true))
        }

        // 3. CCI(20)
        computeCciPacked(highs, lows, closes, 20)?.let { cci ->
            val curr = cci[0]
            val prev = cci[1]
            val sig = when {
                curr < -100.0 && curr > prev -> IndicatorSignal.BUY
                curr > 100.0 && curr < prev -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("CCI (20)", fmt2(curr), sig, true))
        }

        // 4. ADX(14) with +DI / -DI
        computeAdxPacked(highs, lows, closes, 14)?.let { adxData ->
            val adx = adxData[0]
            val plusDi = adxData[1]
            val minusDi = adxData[2]
            val sig = when {
                adx > 20.0 && plusDi > minusDi -> IndicatorSignal.BUY
                adx > 20.0 && minusDi > plusDi -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("ADX (14)", fmt2(adx), sig, true))
        }

        // 5. Awesome Oscillator(5, 34)
        computeAwesomeOscillatorPacked(highs, lows)?.let { ao ->
            readings.add(
                TechnicalIndicatorReading(
                    name = "Awesome Osc",
                    formattedValue = fmt2(ao[0]),
                    signal = signalFromVote(voteAwesomeOsc(ao[0], ao[1], ao[2])),
                    isOscillator = true
                )
            )
        }

        // 6. Momentum(10)
        if (n > 11) {
            val momCurr = closes[n - 1] - closes[n - 11]
            val momPrev = closes[n - 2] - closes[n - 12]
            if (momCurr.isFinite() && momPrev.isFinite()) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "Momentum (10)",
                        formattedValue = fmt2(momCurr),
                        signal = signalFromVote(voteMomentum(momCurr, momPrev)),
                        isOscillator = true
                    )
                )
            }
        }

        // 7. MACD(12, 26, 9)
        computeMacdPacked(closes)?.let { macd ->
            val sig = when {
                macd[0] > macd[1] -> IndicatorSignal.BUY
                macd[0] < macd[1] -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("MACD (12,26,9)", fmt2(macd[0]), sig, true))
        }

        // 8. StochRSI(14)
        computeStochRsiPacked(rsiSeries, 14)?.let { stochRsi ->
            val k = stochRsi[0]
            val d = stochRsi[1]
            val sig = when {
                k < 20.0 && k > d -> IndicatorSignal.BUY
                k > 80.0 && k < d -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("StochRSI (14)", fmt2(k), sig, true))
        }

        // 9. Williams %R(14)
        computeWilliamsRPacked(highs, lows, closes, 14)?.let { willR ->
            val curr = willR[0]
            val prev = willR[1]
            val sig = when {
                curr < -80.0 && curr > prev -> IndicatorSignal.BUY
                curr > -20.0 && curr < prev -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Williams %R (14)", fmt2(curr), sig, true))
        }

        // 10. Ultimate Oscillator(7, 14, 28)
        val uo = computeUltimateOscillatorPrimitive(highs, lows, closes)
        if (uo.isFinite()) {
            val sig = when {
                uo > 70.0 -> IndicatorSignal.BUY
                uo < 30.0 -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Ultimate Osc (7,14,28)", fmt2(uo), sig, true))
        }

        // 11. Beta (risk-adjusted volatility; omitted neutrally when unavailable)
        val effBeta = beta?.takeIf { it.isFinite() }
        val betaVote = voteBeta(effBeta)
        if (effBeta != null && betaVote != null) {
            readings.add(
                TechnicalIndicatorReading(
                    name = "Beta",
                    formattedValue = fmt2(effBeta),
                    signal = signalFromVote(betaVote),
                    isOscillator = true
                )
            )
        }

        // ==================== MOVING AVERAGES & TREND (50% WEIGHT) ====================
        var maCount = 0
        val periods = MA_PERIODS
        for (idx in periods.indices) {
            val p = periods[idx]
            val ema = computeEmaLastPrimitive(closes, p)
            if (ema.isFinite() && ema > 0.0) {
                maCount++
                readings.add(
                    TechnicalIndicatorReading(
                        name = "EMA ($p)",
                        formattedValue = fmtPrice(ema),
                        signal = signalFromVote(maVote(lastClose, ema)),
                        isOscillator = false
                    )
                )
            }
            val sma = computeSmaLastPrimitive(closes, p)
            if (sma.isFinite() && sma > 0.0) {
                maCount++
                readings.add(
                    TechnicalIndicatorReading(
                        name = "SMA ($p)",
                        formattedValue = fmtPrice(sma),
                        signal = signalFromVote(maVote(lastClose, sma)),
                        isOscillator = false
                    )
                )
            }
        }
        if (maCount == 0) {
            val ema5 = computeEmaLastPrimitive(closes, min(5, n))
            if (ema5.isFinite() && ema5 > 0.0) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "EMA (5)",
                        formattedValue = fmtPrice(ema5),
                        signal = signalFromVote(maVote(lastClose, ema5)),
                        isOscillator = false
                    )
                )
            }
        }

        // Intraday VWAP
        if (includeVwap) {
            val vwap = computeSessionVwapPrimitive(highs, lows, closes, volumes, timestamps)
            if (vwap.isFinite() && vwap > 0.0) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "VWAP",
                        formattedValue = fmtPrice(vwap),
                        signal = signalFromVote(maVote(lastClose, vwap)),
                        isOscillator = false
                    )
                )
            }
        }

        // Ichimoku Base Line(26)
        if (n >= 26) {
            val kijun = computeKijun26Primitive(highs, lows)
            if (kijun.isFinite() && kijun > 0.0) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "Ichimoku Base (26)",
                        formattedValue = fmtPrice(kijun),
                        signal = signalFromVote(maVote(lastClose, kijun)),
                        isOscillator = false
                    )
                )
            }
        }

        // Hull MA(9)
        val hma = computeHullMaPrimitive(closes, 9)
        if (hma.isFinite() && hma > 0.0) {
            readings.add(
                TechnicalIndicatorReading(
                    name = "Hull MA (9)",
                    formattedValue = fmtPrice(hma),
                    signal = signalFromVote(maVote(lastClose, hma)),
                    isOscillator = false
                )
            )
        }

        // Supertrend(10, 3)
        computeSupertrendPacked(highs, lows, closes, 10, 3.0)?.let { st ->
            val level = st[0]
            val dir = st[1]
            val sig = when {
                dir > 0.0 -> IndicatorSignal.BUY
                dir < 0.0 -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(
                TechnicalIndicatorReading(
                    name = "Supertrend (10,3)",
                    formattedValue = fmtPrice(level),
                    signal = sig,
                    isOscillator = false
                )
            )
        }

        if (readings.isEmpty()) return null

        var oscBuy = 0
        var oscNeutral = 0
        var oscSell = 0
        var maBuy = 0
        var maNeutral = 0
        var maSell = 0

        for (i in 0 until readings.size) {
            val r = readings[i]
            if (r.isOscillator) {
                when (r.signal) {
                    IndicatorSignal.BUY -> oscBuy++
                    IndicatorSignal.NEUTRAL -> oscNeutral++
                    IndicatorSignal.SELL -> oscSell++
                }
            } else {
                when (r.signal) {
                    IndicatorSignal.BUY -> maBuy++
                    IndicatorSignal.NEUTRAL -> maNeutral++
                    IndicatorSignal.SELL -> maSell++
                }
            }
        }

        val oscTotal = oscBuy + oscNeutral + oscSell
        val maTotal = maBuy + maNeutral + maSell
        val oscRec = if (oscTotal > 0) (oscBuy - oscSell).toDouble() / oscTotal.toDouble() else 0.0
        val maRec = if (maTotal > 0) (maBuy - maSell).toDouble() / maTotal.toDouble() else 0.0
        // Proven 50% Oscillators + 50% Moving Averages & Trend consensus weighting
        val overallRec = when {
            oscTotal > 0 && maTotal > 0 -> (oscRec * 0.5 + maRec * 0.5)
            oscTotal > 0 -> oscRec
            maTotal > 0 -> maRec
            else -> 0.0
        }.coerceIn(-1.0, 1.0)

        val score = TechnicalIndicators.scoreFromRecommendAll(overallRec)
        val rating = TechnicalIndicators.ratingForScore(score)

        // Deduplicated Non-MA TS consensus for OSS: excludes EMA/SMA 10..200 & Hull MA
        // (those live strictly inside MAS) while keeping Oscillators + VWAP + Ichimoku + Supertrend
        // + price-action breakout + volume-confirmed momentum.
        var nonMaBuy = oscBuy
        var nonMaNeutral = oscNeutral
        var nonMaSell = oscSell
        for (i in 0 until readings.size) {
            val r = readings[i]
            if (r.isOscillator) continue
            val isNonMaTrend = r.name.equals("VWAP", ignoreCase = true) ||
                r.name.startsWith("Ichimoku", ignoreCase = true) ||
                r.name.startsWith("Supertrend", ignoreCase = true)
            if (isNonMaTrend) {
                when (r.signal) {
                    IndicatorSignal.BUY -> nonMaBuy++
                    IndicatorSignal.NEUTRAL -> nonMaNeutral++
                    IndicatorSignal.SELL -> nonMaSell++
                }
            }
        }
        // Breakout structure (20-bar range position) + volume-confirmed price action (no MA overlap)
        val breakoutLookback = min(20, n - 1)
        if (breakoutLookback >= 5) {
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            var volSum = 0.0
            var volCnt = 0
            for (j in (n - 1 - breakoutLookback) until (n - 1)) {
                if (highs[j] > hh) hh = highs[j]
                if (lows[j] < ll) ll = lows[j]
                if (volumes[j] > 0L) {
                    volSum += volumes[j].toDouble()
                    volCnt++
                }
            }
            val span = hh - ll
            if (span > 1e-9 && hh.isFinite() && ll.isFinite()) {
                val rangePos = ((lastClose - ll) / span).coerceIn(0.0, 1.0)
                val bkSig = when {
                    lastClose >= hh -> IndicatorSignal.BUY
                    rangePos >= 0.80 -> IndicatorSignal.BUY
                    lastClose <= ll -> IndicatorSignal.SELL
                    rangePos <= 0.20 -> IndicatorSignal.SELL
                    else -> IndicatorSignal.NEUTRAL
                }
                when (bkSig) {
                    IndicatorSignal.BUY -> nonMaBuy++
                    IndicatorSignal.NEUTRAL -> nonMaNeutral++
                    IndicatorSignal.SELL -> nonMaSell++
                }
                readings.add(
                    TechnicalIndicatorReading(
                        name = "Breakout (${breakoutLookback}B)",
                        formattedValue = "${(rangePos * 100.0).roundToInt()}%",
                        signal = bkSig,
                        isOscillator = false
                    )
                )
            }
            val lastVol = volumes[n - 1].toDouble()
            if (volCnt >= 3 && lastVol > 0.0) {
                val avgVol = volSum / volCnt.toDouble()
                val volRatio = if (avgVol > 0.0) lastVol / avgVol else 1.0
                val prevClose = closes[n - 2]
                val volSig = when {
                    volRatio >= 1.25 && lastClose > prevClose -> IndicatorSignal.BUY
                    volRatio >= 1.25 && lastClose < prevClose -> IndicatorSignal.SELL
                    else -> IndicatorSignal.NEUTRAL
                }
                when (volSig) {
                    IndicatorSignal.BUY -> nonMaBuy++
                    IndicatorSignal.NEUTRAL -> nonMaNeutral++
                    IndicatorSignal.SELL -> nonMaSell++
                }
                readings.add(
                    TechnicalIndicatorReading(
                        name = "Vol Confirm (${breakoutLookback}B)",
                        formattedValue = "${fmt2(volRatio)}x",
                        signal = volSig,
                        isOscillator = false
                    )
                )
            }
        }
        val nonMaTotal = nonMaBuy + nonMaNeutral + nonMaSell
        val nonMaRec = if (nonMaTotal > 0) {
            ((nonMaBuy - nonMaSell).toDouble() / nonMaTotal.toDouble()).coerceIn(-1.0, 1.0)
        } else {
            oscRec.coerceIn(-1.0, 1.0)
        }
        val nonMaScore = TechnicalIndicators.scoreFromRecommendAll(nonMaRec)

        val summary = TimeframeTechnicalSummary(
            timeframeLabel = timeframeLabel,
            score = score,
            rating = rating,
            oscillatorBuy = oscBuy,
            oscillatorNeutral = oscNeutral,
            oscillatorSell = oscSell,
            maBuy = maBuy,
            maNeutral = maNeutral,
            maSell = maSell,
            totalBuy = oscBuy + maBuy,
            totalNeutral = oscNeutral + maNeutral,
            totalSell = oscSell + maSell,
            readings = readings,
            candleCount = n,
            oscillatorRec = oscRec,
            maRec = maRec,
            overallRec = overallRec,
            nonMaBuy = nonMaBuy,
            nonMaNeutral = nonMaNeutral,
            nonMaSell = nonMaSell,
            nonMaRec = nonMaRec,
            nonMaScore = nonMaScore
        )

        if (cacheKey != null) {
            trimCachesIfNeeded()
            summaryCache[cacheKey] = summary
            fastRecCache[cacheKey] = overallRec
        }
        return summary
    }

    // ==================== PRIMITIVE ARRAY EXTRACTION & MATH ====================

    private val MA_PERIODS = intArrayOf(10, 20, 30, 50, 100, 200)

    private class PrimitiveOhlcArrays(
        val size: Int,
        val highs: DoubleArray,
        val lows: DoubleArray,
        val closes: DoubleArray,
        val volumes: LongArray,
        val timestamps: LongArray
    )

    private fun extractPrimitiveArrays(
        rawCandles: List<OhlcCandle>,
        livePriceOverride: Double
    ): PrimitiveOhlcArrays? {
        val rawSize = rawCandles.size
        var validCount = 0
        for (i in 0 until rawSize) {
            val c = rawCandles[i]
            if (c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
                c.close > 0.0 && c.high >= c.low
            ) {
                validCount++
            }
        }
        if (validCount < 2) return null

        val highs = DoubleArray(validCount)
        val lows = DoubleArray(validCount)
        val closes = DoubleArray(validCount)
        val volumes = LongArray(validCount)
        val timestamps = LongArray(validCount)

        var idx = 0
        for (i in 0 until rawSize) {
            val c = rawCandles[i]
            if (c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
                c.close > 0.0 && c.high >= c.low
            ) {
                highs[idx] = c.high
                lows[idx] = c.low
                closes[idx] = c.close
                volumes[idx] = if (c.volume > 0L) c.volume else 0L
                timestamps[idx] = c.timestampSec
                idx++
            }
        }
        if (livePriceOverride.isFinite() && livePriceOverride > 0.0) {
            val lastIdx = validCount - 1
            closes[lastIdx] = livePriceOverride
            if (livePriceOverride > highs[lastIdx]) highs[lastIdx] = livePriceOverride
            if (livePriceOverride < lows[lastIdx]) lows[lastIdx] = livePriceOverride
        }
        return PrimitiveOhlcArrays(validCount, highs, lows, closes, volumes, timestamps)
    }

    private fun signalFromVote(vote: Int): IndicatorSignal = when {
        vote > 0 -> IndicatorSignal.BUY
        vote < 0 -> IndicatorSignal.SELL
        else -> IndicatorSignal.NEUTRAL
    }

    private fun maVote(price: Double, ma: Double): Int {
        if (!ma.isFinite() || ma <= 0.0) return 0
        val diffPct = ((price - ma) / ma) * 100.0
        return when {
            diffPct > 0.05 -> 1
            diffPct < -0.05 -> -1
            else -> 0
        }
    }

    private fun voteRsi(rsiCurr: Double, rsiPrev: Double): Int = when {
        rsiCurr < 30.0 && (!rsiPrev.isFinite() || rsiCurr > rsiPrev) -> 1
        rsiCurr > 70.0 && (!rsiPrev.isFinite() || rsiCurr < rsiPrev) -> -1
        rsiCurr < 30.0 -> 1
        rsiCurr > 70.0 -> -1
        else -> 0
    }

    private fun voteAwesomeOsc(curr: Double, prev: Double, prev2: Double): Int = when {
        curr > 0.0 && curr > prev -> 1
        curr < 0.0 && curr < prev -> -1
        curr > prev && prev < prev2 -> 1
        curr < prev && prev > prev2 -> -1
        else -> 0
    }

    private fun voteMomentum(momCurr: Double, momPrev: Double): Int = when {
        momCurr > momPrev && momCurr > 0.0 -> 1
        momCurr < momPrev && momCurr < 0.0 -> -1
        momCurr > momPrev -> 1
        momCurr < momPrev -> -1
        else -> 0
    }

    private fun computeSmaLastPrimitive(values: DoubleArray, period: Int): Double {
        if (values.size < period || period <= 0) return Double.NaN
        var sum = 0.0
        for (i in values.size - period until values.size) {
            sum += values[i]
        }
        return sum / period
    }

    private fun computeEmaSeriesPrimitive(values: DoubleArray, period: Int): DoubleArray {
        val n = values.size
        if (n < period || period <= 0) return DoubleArray(0)
        val out = DoubleArray(n) { Double.NaN }
        var seed = 0.0
        for (i in 0 until period) seed += values[i]
        var ema = seed / period
        out[period - 1] = ema
        val k = 2.0 / (period + 1.0)
        for (i in period until n) {
            ema = (values[i] - ema) * k + ema
            out[i] = ema
        }
        return out
    }

    private fun computeEmaLastPrimitive(values: DoubleArray, period: Int): Double {
        val n = values.size
        if (n < period || period <= 0) return Double.NaN
        var seed = 0.0
        for (i in 0 until period) seed += values[i]
        var ema = seed / period
        val k = 2.0 / (period + 1.0)
        for (i in period until n) {
            ema = (values[i] - ema) * k + ema
        }
        return ema
    }

    /**
     * Exact latest EMA value computed using the same candle extraction and EMA primitive
     * used by [TechnicalScoreHub] and [evaluate]. Returns `null` when fewer than [period]
     * bars are available.
     */
    fun computeLatestEmaValue(
        rawCandles: List<OhlcCandle>,
        period: Int,
        livePrice: Double = rawCandles.lastOrNull()?.close ?: 0.0
    ): Double? {
        if (period <= 0 || rawCandles.size < period) return null
        val arrays = extractPrimitiveArrays(rawCandles, livePrice) ?: return null
        val ema = computeEmaLastPrimitive(arrays.closes, period)
        return ema.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Computes exact latest EMA values for all requested [periods] in a single candle extraction pass.
     * Periods with fewer than `period` candles are omitted cleanly.
     */
    fun computeLatestEmaMap(
        rawCandles: List<OhlcCandle>,
        periods: IntArray,
        livePrice: Double = rawCandles.lastOrNull()?.close ?: 0.0
    ): Map<Int, Double> {
        if (rawCandles.isEmpty() || periods.isEmpty()) return emptyMap()
        val arrays = extractPrimitiveArrays(rawCandles, livePrice) ?: return emptyMap()
        val closes = arrays.closes
        val out = LinkedHashMap<Int, Double>(periods.size)
        for (period in periods) {
            if (period <= 0 || closes.size < period) continue
            val ema = computeEmaLastPrimitive(closes, period)
            if (ema.isFinite() && ema > 0.0) {
                out[period] = ema
            }
        }
        return out
    }

    private fun computeWmaSeriesPrimitive(values: DoubleArray, period: Int): DoubleArray {
        val n = values.size
        if (n < period || period <= 0) return DoubleArray(0)
        val out = DoubleArray(n) { Double.NaN }
        val denom = (period * (period + 1)) / 2.0
        for (i in period - 1 until n) {
            var sum = 0.0
            for (w in 1..period) {
                sum += values[i - period + w] * w
            }
            out[i] = sum / denom
        }
        return out
    }

    private fun computeHullMaPrimitive(closes: DoubleArray, period: Int): Double {
        val half = max(1, period / 2)
        val sqrtP = max(1, sqrt(period.toDouble()).roundToInt())
        val n = closes.size
        if (n < period + sqrtP) return Double.NaN
        val wmaHalf = computeWmaSeriesPrimitive(closes, half)
        val wmaFull = computeWmaSeriesPrimitive(closes, period)
        val validLen = n - (period - 1)
        if (validLen < sqrtP) return Double.NaN
        val raw = DoubleArray(validLen)
        var count = 0
        for (i in period - 1 until n) {
            val a = wmaHalf[i]
            val b = wmaFull[i]
            if (a.isFinite() && b.isFinite()) {
                raw[count++] = 2.0 * a - b
            }
        }
        if (count < sqrtP) return Double.NaN
        val denom = (sqrtP * (sqrtP + 1)) / 2.0
        var sum = 0.0
        for (w in 1..sqrtP) {
            sum += raw[count - sqrtP + w - 1] * w
        }
        val hma = sum / denom
        return if (hma.isFinite() && hma > 0.0) hma else Double.NaN
    }

    private fun computeRsiSeriesPrimitive(closes: DoubleArray, period: Int): DoubleArray {
        val n = closes.size
        if (n <= period || period <= 0) return DoubleArray(0)
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0.0) avgGain += delta else avgLoss += -delta
        }
        avgGain /= period
        avgLoss /= period
        val out = DoubleArray(n - period)
        out[0] = rsiFromAvgs(avgGain, avgLoss)
        var outIdx = 1
        for (i in period + 1 until n) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
            out[outIdx++] = rsiFromAvgs(avgGain, avgLoss)
        }
        return out
    }

    private fun computeRsiLastPrimitive(closes: DoubleArray, period: Int): Double {
        val n = closes.size
        if (n < 2 || period <= 0) return Double.NaN
        val effP = min(period, n - 1)
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..effP) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0.0) avgGain += delta else avgLoss += -delta
        }
        avgGain /= effP
        avgLoss /= effP
        for (i in effP + 1 until n) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            avgGain = ((avgGain * (effP - 1)) + gain) / effP
            avgLoss = ((avgLoss * (effP - 1)) + loss) / effP
        }
        return rsiFromAvgs(avgGain, avgLoss)
    }

    private fun rsiFromAvgs(avgGain: Double, avgLoss: Double): Double {
        if (avgLoss <= 1e-12) return if (avgGain <= 1e-12) 50.0 else 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun rollingSmaPrimitive(values: DoubleArray, period: Int): DoubleArray {
        val n = values.size
        if (n < period || period <= 0) return DoubleArray(0)
        val out = DoubleArray(n - period + 1)
        var sum = 0.0
        for (i in 0 until n) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out[i - period + 1] = sum / period
        }
        return out
    }

    private fun computeStochasticPacked(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        kPeriod: Int,
        smoothK: Int,
        dPeriod: Int
    ): DoubleArray? {
        val n = closes.size
        if (n < kPeriod + smoothK + dPeriod) return null
        val rawLen = n - kPeriod + 1
        val rawK = DoubleArray(rawLen)
        for (i in kPeriod - 1 until n) {
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            for (j in i - kPeriod + 1..i) {
                if (highs[j] > hh) hh = highs[j]
                if (lows[j] < ll) ll = lows[j]
            }
            val range = hh - ll
            rawK[i - kPeriod + 1] = if (range > 1e-12) ((closes[i] - ll) / range) * 100.0 else 50.0
        }
        val slowK = rollingSmaPrimitive(rawK, smoothK)
        if (slowK.size < dPeriod) return null
        val slowD = rollingSmaPrimitive(slowK, dPeriod)
        if (slowD.isEmpty()) return null
        val k = slowK[slowK.size - 1]
        val d = slowD[slowD.size - 1]
        return if (k.isFinite() && d.isFinite()) doubleArrayOf(k, d) else null
    }

    private fun computeStochRsiPacked(rsiSeries: DoubleArray, period: Int): DoubleArray? {
        val n = rsiSeries.size
        if (n < period + 6) return null
        val rawLen = n - period + 1
        val raw = DoubleArray(rawLen)
        for (i in period - 1 until n) {
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            for (j in i - period + 1..i) {
                val v = rsiSeries[j]
                if (v > hi) hi = v
                if (v < lo) lo = v
            }
            val span = hi - lo
            raw[i - period + 1] = if (span > 1e-9) ((rsiSeries[i] - lo) / span) * 100.0 else 50.0
        }
        val kSeries = rollingSmaPrimitive(raw, 3)
        if (kSeries.size < 3) return null
        val dSeries = rollingSmaPrimitive(kSeries, 3)
        if (dSeries.isEmpty()) return null
        val k = kSeries[kSeries.size - 1]
        val d = dSeries[dSeries.size - 1]
        return if (k.isFinite() && d.isFinite()) doubleArrayOf(k, d) else null
    }

    private fun computeCciPacked(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): DoubleArray? {
        val n = closes.size
        if (n < period + 2) return null
        val tpBuf = DoubleArray(period)
        fun cciAt(endIdx: Int): Double {
            var sum = 0.0
            for (i in 0 until period) {
                val idx = endIdx - period + 1 + i
                val v = (highs[idx] + lows[idx] + closes[idx]) / 3.0
                tpBuf[i] = v
                sum += v
            }
            val sma = sum / period
            var mdSum = 0.0
            for (i in 0 until period) mdSum += abs(tpBuf[i] - sma)
            val md = mdSum / period
            if (md <= 1e-12) return 0.0
            return (tpBuf[period - 1] - sma) / (0.015 * md)
        }
        val curr = cciAt(n - 1)
        val prev = cciAt(n - 2)
        return if (curr.isFinite() && prev.isFinite()) doubleArrayOf(curr, prev) else null
    }

    private fun computeAdxPacked(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): DoubleArray? {
        val n = closes.size
        if (n < period * 2 + 2) return null
        var trSmoothed = 0.0
        var plusDmSmoothed = 0.0
        var minusDmSmoothed = 0.0

        for (i in 1..period) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            val plusDm = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            val minusDm = if (downMove > upMove && downMove > 0.0) downMove else 0.0
            trSmoothed += tr
            plusDmSmoothed += plusDm
            minusDmSmoothed += minusDm
        }

        val dxCount = n - (period + 1)
        if (dxCount < period) return null
        var adxSum = 0.0
        var adx = 0.0
        var dxIdx = 0
        var lastPlusDi = 0.0
        var lastMinusDi = 0.0

        for (i in period + 1 until n) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            val plusDm = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            val minusDm = if (downMove > upMove && downMove > 0.0) downMove else 0.0

            trSmoothed = trSmoothed - (trSmoothed / period) + tr
            plusDmSmoothed = plusDmSmoothed - (plusDmSmoothed / period) + plusDm
            minusDmSmoothed = minusDmSmoothed - (minusDmSmoothed / period) + minusDm

            val plusDi = if (trSmoothed > 1e-12) (plusDmSmoothed / trSmoothed) * 100.0 else 0.0
            val minusDi = if (trSmoothed > 1e-12) (minusDmSmoothed / trSmoothed) * 100.0 else 0.0
            val sumDi = plusDi + minusDi
            val dx = if (sumDi > 1e-12) (abs(plusDi - minusDi) / sumDi) * 100.0 else 0.0

            if (dxIdx < period) {
                adxSum += dx
                if (dxIdx == period - 1) {
                    adx = adxSum / period
                }
            } else {
                adx = ((adx * (period - 1)) + dx) / period
            }
            dxIdx++
            lastPlusDi = plusDi
            lastMinusDi = minusDi
        }

        return if (adx.isFinite() && lastPlusDi.isFinite() && lastMinusDi.isFinite()) {
            doubleArrayOf(adx, lastPlusDi, lastMinusDi)
        } else {
            null
        }
    }

    private fun computeAwesomeOscillatorPacked(
        highs: DoubleArray,
        lows: DoubleArray
    ): DoubleArray? {
        val n = highs.size
        if (n < 37) return null
        fun aoAt(endIdx: Int): Double {
            var s5 = 0.0
            for (i in endIdx - 4..endIdx) s5 += (highs[i] + lows[i]) * 0.5
            var s34 = 0.0
            for (i in endIdx - 33..endIdx) s34 += (highs[i] + lows[i]) * 0.5
            return (s5 / 5.0) - (s34 / 34.0)
        }
        val curr = aoAt(n - 1)
        val prev = aoAt(n - 2)
        val prev2 = aoAt(n - 3)
        return if (curr.isFinite() && prev.isFinite() && prev2.isFinite()) {
            doubleArrayOf(curr, prev, prev2)
        } else {
            null
        }
    }

    private fun computeMacdPacked(closes: DoubleArray): DoubleArray? {
        val n = closes.size
        if (n < 35) return null
        val ema12 = computeEmaSeriesPrimitive(closes, 12)
        val ema26 = computeEmaSeriesPrimitive(closes, 26)
        val start = 25
        val macdLen = n - start
        if (macdLen < 9) return null
        val macdValues = DoubleArray(macdLen)
        for (i in 0 until macdLen) {
            macdValues[i] = ema12[start + i] - ema26[start + i]
        }
        val signal = computeEmaLastPrimitive(macdValues, 9)
        val macdLine = macdValues[macdLen - 1]
        return if (macdLine.isFinite() && signal.isFinite()) doubleArrayOf(macdLine, signal) else null
    }

    private fun computeWilliamsRPacked(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): DoubleArray? {
        val n = closes.size
        if (n < period + 2) return null
        fun wrAt(endIdx: Int): Double {
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            for (i in endIdx - period + 1..endIdx) {
                if (highs[i] > hh) hh = highs[i]
                if (lows[i] < ll) ll = lows[i]
            }
            val span = hh - ll
            return if (span > 1e-12) ((hh - closes[endIdx]) / span) * -100.0 else -50.0
        }
        val curr = wrAt(n - 1)
        val prev = wrAt(n - 2)
        return if (curr.isFinite() && prev.isFinite()) doubleArrayOf(curr, prev) else null
    }

    private fun computeUltimateOscillatorPrimitive(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray
    ): Double {
        val n = closes.size
        if (n < 30) return Double.NaN
        var bp7 = 0.0; var tr7 = 0.0
        var bp14 = 0.0; var tr14 = 0.0
        var bp28 = 0.0; var tr28 = 0.0
        val start28 = n - 28
        val start14 = n - 14
        val start7 = n - 7
        for (i in start28 until n) {
            val prevClose = closes[i - 1]
            val minLowPrev = min(lows[i], prevClose)
            val maxHighPrev = max(highs[i], prevClose)
            val bp = closes[i] - minLowPrev
            val tr = maxHighPrev - minLowPrev
            bp28 += bp
            tr28 += tr
            if (i >= start14) {
                bp14 += bp
                tr14 += tr
            }
            if (i >= start7) {
                bp7 += bp
                tr7 += tr
            }
        }
        val avg7 = if (tr7 > 1e-12) bp7 / tr7 else 0.5
        val avg14 = if (tr14 > 1e-12) bp14 / tr14 else 0.5
        val avg28 = if (tr28 > 1e-12) bp28 / tr28 else 0.5
        return 100.0 * ((4.0 * avg7) + (2.0 * avg14) + avg28) / 7.0
    }

    private fun computeSessionVwapPrimitive(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        volumes: LongArray,
        timestamps: LongArray
    ): Double {
        val n = closes.size
        if (n == 0) return Double.NaN
        val lastDay = if (timestamps[n - 1] > 0L) MarketHoursUtil.istEpochDay(timestamps[n - 1]) else -1L
        var startIdx = max(0, n - 75)
        if (lastDay > 0L) {
            var scan = n - 1
            while (scan > 0 && MarketHoursUtil.istEpochDay(timestamps[scan - 1]) == lastDay) {
                scan--
            }
            startIdx = scan
        }
        var pvSum = 0.0
        var volSum = 0.0
        for (i in startIdx until n) {
            val tp = (highs[i] + lows[i] + closes[i]) / 3.0
            val v = if (volumes[i] > 0L) volumes[i].toDouble() else 1.0
            if (tp.isFinite() && v > 0.0) {
                pvSum += tp * v
                volSum += v
            }
        }
        return if (volSum > 0.0) pvSum / volSum else Double.NaN
    }

    private fun computeKijun26Primitive(highs: DoubleArray, lows: DoubleArray): Double {
        val n = highs.size
        if (n < 26) return Double.NaN
        var hi = Double.NEGATIVE_INFINITY
        var lo = Double.POSITIVE_INFINITY
        for (i in n - 26 until n) {
            if (highs[i] > hi) hi = highs[i]
            if (lows[i] < lo) lo = lows[i]
        }
        return (hi + lo) * 0.5
    }

    /**
     * Supertrend(period = 10, multiplier = 3.0) using Wilder ATR on primitive DoubleArrays.
     * Returns `[supertrendLevel, direction]` where `direction = +1.0` (Bullish / Buy) or `-1.0` (Bearish / Sell).
     */
    private fun computeSupertrendPacked(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int = 10,
        multiplier: Double = 3.0
    ): DoubleArray? {
        val n = closes.size
        if (n < period + 2) return null

        var atrSum = 0.0
        for (i in 1..period) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            atrSum += tr
        }
        var atr = atrSum / period
        val hl2Init = (highs[period] + lows[period]) * 0.5
        var finalUpper = hl2Init + multiplier * atr
        var finalLower = hl2Init - multiplier * atr
        var trendDir = if (closes[period] >= hl2Init) 1.0 else -1.0

        for (i in period + 1 until n) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            atr = ((atr * (period - 1)) + tr) / period
            val hl2 = (highs[i] + lows[i]) * 0.5
            val basicUpper = hl2 + multiplier * atr
            val basicLower = hl2 - multiplier * atr
            val prevClose = closes[i - 1]

            finalUpper = if (basicUpper < finalUpper || prevClose > finalUpper) basicUpper else finalUpper
            finalLower = if (basicLower > finalLower || prevClose < finalLower) basicLower else finalLower

            val close = closes[i]
            trendDir = when {
                trendDir < 0.0 && close > finalUpper -> 1.0
                trendDir > 0.0 && close < finalLower -> -1.0
                else -> trendDir
            }
        }

        val level = if (trendDir > 0.0) finalLower else finalUpper
        return if (level.isFinite() && level > 0.0) doubleArrayOf(level, trendDir) else null
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmtPrice(v: Double): String = "₹" + String.format(Locale.US, "%.2f", v)
}
