package com.example.domain.indicator

import com.example.domain.model.OhlcCandle
import com.example.domain.model.ScoreRating
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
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
    val candleCount: Int
)

/**
 * Computes TradingView / Investing.com / Groww consensus Technical Score (TS 0–100) across
 * 5m, 15m, 30m, 1h, and 1D timeframes using real live OHLCV candles:
 *
 * Oscillators (10):
 *  - RSI(14), Stochastic %K(14,3,3), CCI(20), ADX(14), Awesome Oscillator,
 *    Momentum(10), MACD(12,26,9), StochRSI(14), Williams %R(14), Ultimate Oscillator(7,14,28)
 *
 * Moving Averages (14–15):
 *  - EMA & SMA across periods 10, 20, 30, 50, 100, 200
 *  - VWAP (intraday timeframes: 5m, 15m, 30m, 1h)
 *  - Ichimoku Base Line(26) (Kijun-sen)
 *  - Hull MA(9)
 */
object MultiTimeframeTechnicalCalculator {

    val TIMEFRAME_ORDER = listOf("5m", "15m", "30m", "1h", "1D")

    fun evaluate(
        timeframeLabel: String,
        rawCandles: List<OhlcCandle>,
        includeVwap: Boolean
    ): TimeframeTechnicalSummary? {
        val candles = rawCandles.filter {
            it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
                it.close > 0.0 && it.high >= it.low
        }
        if (candles.size < 15) return null

        val closes = DoubleArray(candles.size) { candles[it].close }
        val highs = DoubleArray(candles.size) { candles[it].high }
        val lows = DoubleArray(candles.size) { candles[it].low }
        val volumes = LongArray(candles.size) { candles[it].volume.coerceAtLeast(0L) }
        val lastClose = closes.last()
        val prevClose = closes[closes.size - 2]

        val readings = ArrayList<TechnicalIndicatorReading>(26)

        // ==================== OSCILLATORS ====================
        // 1. RSI(14)
        val rsiSeries = computeRsiSeries(closes, 14)
        val rsiCurr = rsiSeries.lastOrNull()
        val rsiPrev = if (rsiSeries.size >= 2) rsiSeries[rsiSeries.size - 2] else null
        if (rsiCurr != null && rsiCurr.isFinite()) {
            val sig = when {
                rsiCurr < 30.0 && (rsiPrev == null || rsiCurr > rsiPrev) -> IndicatorSignal.BUY
                rsiCurr > 70.0 && (rsiPrev == null || rsiCurr < rsiPrev) -> IndicatorSignal.SELL
                rsiCurr < 30.0 -> IndicatorSignal.BUY
                rsiCurr > 70.0 -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("RSI (14)", fmt2(rsiCurr), sig, true))
        }

        // 2. Stochastic %K(14, 3, 3)
        val stoch = computeStochastic(highs, lows, closes, 14, 3, 3)
        if (stoch != null) {
            val (k, d) = stoch
            val sig = when {
                k < 20.0 && k > d -> IndicatorSignal.BUY
                k > 80.0 && k < d -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Stoch %K (14,3,3)", fmt2(k), sig, true))
        }

        // 3. CCI(20)
        val cci = computeCci(highs, lows, closes, 20)
        if (cci != null) {
            val (curr, prev) = cci
            val sig = when {
                curr < -100.0 && curr > prev -> IndicatorSignal.BUY
                curr > 100.0 && curr < prev -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("CCI (20)", fmt2(curr), sig, true))
        }

        // 4. ADX(14) (+DI / -DI)
        val adxData = computeAdx(highs, lows, closes, 14)
        if (adxData != null) {
            val (adx, plusDi, minusDi) = adxData
            val sig = when {
                adx > 20.0 && plusDi > minusDi -> IndicatorSignal.BUY
                adx > 20.0 && minusDi > plusDi -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("ADX (14)", fmt2(adx), sig, true))
        }

        // 5. Awesome Oscillator (SMA5 - SMA34 of median price)
        val ao = computeAwesomeOscillator(highs, lows)
        if (ao != null) {
            val (curr, prev, prev2) = ao
            val sig = when {
                curr > 0.0 && curr > prev -> IndicatorSignal.BUY
                curr < 0.0 && curr < prev -> IndicatorSignal.SELL
                curr > prev && prev < prev2 -> IndicatorSignal.BUY
                curr < prev && prev > prev2 -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Awesome Osc", fmt2(curr), sig, true))
        }

        // 6. Momentum(10)
        if (closes.size > 11) {
            val momCurr = closes.last() - closes[closes.size - 11]
            val momPrev = closes[closes.size - 2] - closes[closes.size - 12]
            if (momCurr.isFinite() && momPrev.isFinite()) {
                val sig = when {
                    momCurr > momPrev && momCurr > 0.0 -> IndicatorSignal.BUY
                    momCurr < momPrev && momCurr < 0.0 -> IndicatorSignal.SELL
                    momCurr > momPrev -> IndicatorSignal.BUY
                    momCurr < momPrev -> IndicatorSignal.SELL
                    else -> IndicatorSignal.NEUTRAL
                }
                readings.add(TechnicalIndicatorReading("Momentum (10)", fmt2(momCurr), sig, true))
            }
        }

        // 7. MACD(12, 26, 9)
        val macd = computeMacd(closes)
        if (macd != null) {
            val (macdLine, signalLine) = macd
            val sig = when {
                macdLine > signalLine -> IndicatorSignal.BUY
                macdLine < signalLine -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("MACD (12,26,9)", fmt2(macdLine), sig, true))
        }

        // 8. StochRSI(14)
        val stochRsi = computeStochRsi(rsiSeries, 14)
        if (stochRsi != null) {
            val (k, d) = stochRsi
            val sig = when {
                k < 20.0 && k > d -> IndicatorSignal.BUY
                k > 80.0 && k < d -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("StochRSI (14)", fmt2(k), sig, true))
        }

        // 9. Williams %R(14)
        val willR = computeWilliamsR(highs, lows, closes, 14)
        if (willR != null) {
            val (curr, prev) = willR
            val sig = when {
                curr < -80.0 && curr > prev -> IndicatorSignal.BUY
                curr > -20.0 && curr < prev -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Williams %R (14)", fmt2(curr), sig, true))
        }

        // 10. Ultimate Oscillator(7, 14, 28)
        val uo = computeUltimateOscillator(highs, lows, closes)
        if (uo != null && uo.isFinite()) {
            val sig = when {
                uo > 70.0 -> IndicatorSignal.BUY
                uo < 30.0 -> IndicatorSignal.SELL
                else -> IndicatorSignal.NEUTRAL
            }
            readings.add(TechnicalIndicatorReading("Ultimate Osc", fmt2(uo), sig, true))
        }

        // ==================== MOVING AVERAGES ====================
        val periods = intArrayOf(10, 20, 30, 50, 100, 200)
        for (p in periods) {
            computeEmaLast(closes, p)?.let { ema ->
                readings.add(
                    TechnicalIndicatorReading(
                        name = "EMA ($p)",
                        formattedValue = fmtPrice(ema),
                        signal = maSignal(lastClose, ema),
                        isOscillator = false
                    )
                )
            }
            computeSmaLast(closes, p)?.let { sma ->
                readings.add(
                    TechnicalIndicatorReading(
                        name = "SMA ($p)",
                        formattedValue = fmtPrice(sma),
                        signal = maSignal(lastClose, sma),
                        isOscillator = false
                    )
                )
            }
        }

        // VWAP (intraday timeframes)
        if (includeVwap) {
            computeVwap(highs, lows, closes, volumes)?.let { vwap ->
                readings.add(
                    TechnicalIndicatorReading(
                        name = "VWAP",
                        formattedValue = fmtPrice(vwap),
                        signal = maSignal(lastClose, vwap),
                        isOscillator = false
                    )
                )
            }
        }

        // Ichimoku Base Line (26) - Kijun-sen
        if (candles.size >= 26) {
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            for (i in candles.size - 26 until candles.size) {
                if (highs[i] > hi) hi = highs[i]
                if (lows[i] < lo) lo = lows[i]
            }
            val kijun = (hi + lo) / 2.0
            if (kijun.isFinite() && kijun > 0.0) {
                readings.add(
                    TechnicalIndicatorReading(
                        name = "Ichimoku Base (26)",
                        formattedValue = fmtPrice(kijun),
                        signal = maSignal(lastClose, kijun),
                        isOscillator = false
                    )
                )
            }
        }

        // Hull MA (9)
        computeHullMa(closes, 9)?.let { hma ->
            readings.add(
                TechnicalIndicatorReading(
                    name = "Hull MA (9)",
                    formattedValue = fmtPrice(hma),
                    signal = maSignal(lastClose, hma),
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

        for (r in readings) {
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

        val totalBuy = oscBuy + maBuy
        val totalNeutral = oscNeutral + maNeutral
        val totalSell = oscSell + maSell
        val totalCount = (totalBuy + totalNeutral + totalSell).coerceAtLeast(1)

        // TradingView consensus formula: (-1..+1) mapped cleanly to 0..100 TS scale
        val rawIndex = (totalBuy - totalSell).toDouble() / totalCount.toDouble()
        val score = (((rawIndex + 1.0) / 2.0) * 100.0).roundToInt().coerceIn(0, 100)
        val rating = when {
            rawIndex >= 0.5 -> ScoreRating.STRONG_BUY
            rawIndex >= 0.1 -> ScoreRating.BUY
            rawIndex > -0.1 -> ScoreRating.NEUTRAL
            rawIndex > -0.5 -> ScoreRating.SELL
            else -> ScoreRating.STRONG_SELL
        }

        // Minor tie-break stability using prevClose isn't needed; pure TradingView count ratio!
        @Suppress("UNUSED_VARIABLE")
        val unused = prevClose

        return TimeframeTechnicalSummary(
            timeframeLabel = timeframeLabel,
            score = score,
            rating = rating,
            oscillatorBuy = oscBuy,
            oscillatorNeutral = oscNeutral,
            oscillatorSell = oscSell,
            maBuy = maBuy,
            maNeutral = maNeutral,
            maSell = maSell,
            totalBuy = totalBuy,
            totalNeutral = totalNeutral,
            totalSell = totalSell,
            readings = readings,
            candleCount = candles.size
        )
    }

    private fun maSignal(price: Double, ma: Double): IndicatorSignal {
        if (!ma.isFinite() || ma <= 0.0) return IndicatorSignal.NEUTRAL
        val diffPct = ((price - ma) / ma) * 100.0
        return when {
            diffPct > 0.05 -> IndicatorSignal.BUY
            diffPct < -0.05 -> IndicatorSignal.SELL
            else -> IndicatorSignal.NEUTRAL
        }
    }

    private fun computeSmaLast(values: DoubleArray, period: Int): Double? {
        if (values.size < period || period <= 0) return null
        var sum = 0.0
        for (i in values.size - period until values.size) sum += values[i]
        val avg = sum / period
        return avg.takeIf { it.isFinite() }
    }

    private fun computeEmaSeries(values: DoubleArray, period: Int): DoubleArray {
        if (values.size < period || period <= 0) return DoubleArray(0)
        val out = DoubleArray(values.size) { Double.NaN }
        var seed = 0.0
        for (i in 0 until period) seed += values[i]
        var ema = seed / period
        out[period - 1] = ema
        val k = 2.0 / (period + 1.0)
        for (i in period until values.size) {
            ema = (values[i] - ema) * k + ema
            out[i] = ema
        }
        return out
    }

    private fun computeEmaLast(values: DoubleArray, period: Int): Double? {
        val series = computeEmaSeries(values, period)
        return series.lastOrNull()?.takeIf { it.isFinite() }
    }

    private fun computeWmaSeries(values: DoubleArray, period: Int): DoubleArray {
        if (values.size < period || period <= 0) return DoubleArray(0)
        val out = DoubleArray(values.size) { Double.NaN }
        val denom = (period * (period + 1)) / 2.0
        for (i in period - 1 until values.size) {
            var sum = 0.0
            for (w in 1..period) {
                sum += values[i - period + w] * w
            }
            out[i] = sum / denom
        }
        return out
    }

    private fun computeHullMa(closes: DoubleArray, period: Int): Double? {
        val half = max(1, period / 2)
        val sqrtP = max(1, sqrt(period.toDouble()).roundToInt())
        if (closes.size < period + sqrtP) return null
        val wmaHalf = computeWmaSeries(closes, half)
        val wmaFull = computeWmaSeries(closes, period)
        val raw = ArrayList<Double>(closes.size)
        for (i in closes.indices) {
            val a = wmaHalf.getOrNull(i) ?: Double.NaN
            val b = wmaFull.getOrNull(i) ?: Double.NaN
            if (a.isFinite() && b.isFinite()) {
                raw.add(2.0 * a - b)
            }
        }
        if (raw.size < sqrtP) return null
        val hmaSeries = computeWmaSeries(raw.toDoubleArray(), sqrtP)
        return hmaSeries.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun computeRsiSeries(closes: DoubleArray, period: Int): List<Double> {
        if (closes.size <= period) return emptyList()
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0.0) avgGain += delta else avgLoss += -delta
        }
        avgGain /= period
        avgLoss /= period
        val out = ArrayList<Double>(closes.size - period)
        out.add(rsiFromAvgs(avgGain, avgLoss))
        for (i in period + 1 until closes.size) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
            out.add(rsiFromAvgs(avgGain, avgLoss))
        }
        return out
    }

    private fun rsiFromAvgs(avgGain: Double, avgLoss: Double): Double {
        if (avgLoss <= 1e-12) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun computeStochastic(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        kPeriod: Int,
        smoothK: Int,
        dPeriod: Int
    ): Pair<Double, Double>? {
        if (closes.size < kPeriod + smoothK + dPeriod) return null
        val rawK = ArrayList<Double>(closes.size - kPeriod + 1)
        for (i in kPeriod - 1 until closes.size) {
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            for (j in i - kPeriod + 1..i) {
                if (highs[j] > hh) hh = highs[j]
                if (lows[j] < ll) ll = lows[j]
            }
            val range = hh - ll
            val kVal = if (range > 1e-12) ((closes[i] - ll) / range) * 100.0 else 50.0
            rawK.add(kVal)
        }
        val slowK = rollingSma(rawK, smoothK)
        if (slowK.size < dPeriod) return null
        val slowD = rollingSma(slowK, dPeriod)
        val k = slowK.lastOrNull() ?: return null
        val d = slowD.lastOrNull() ?: return null
        return if (k.isFinite() && d.isFinite()) k to d else null
    }

    private fun computeStochRsi(rsiSeries: List<Double>, period: Int): Pair<Double, Double>? {
        if (rsiSeries.size < period + 6) return null
        val raw = ArrayList<Double>(rsiSeries.size - period + 1)
        for (i in period - 1 until rsiSeries.size) {
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            for (j in i - period + 1..i) {
                val v = rsiSeries[j]
                if (v > hi) hi = v
                if (v < lo) lo = v
            }
            val span = hi - lo
            raw.add(if (span > 1e-9) ((rsiSeries[i] - lo) / span) * 100.0 else 50.0)
        }
        val kSeries = rollingSma(raw, 3)
        val dSeries = rollingSma(kSeries, 3)
        val k = kSeries.lastOrNull() ?: return null
        val d = dSeries.lastOrNull() ?: return null
        return if (k.isFinite() && d.isFinite()) k to d else null
    }

    private fun rollingSma(values: List<Double>, period: Int): List<Double> {
        if (values.size < period || period <= 0) return emptyList()
        val out = ArrayList<Double>(values.size - period + 1)
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out.add(sum / period)
        }
        return out
    }

    private fun computeCci(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): Pair<Double, Double>? {
        if (closes.size < period + 2) return null
        fun cciAt(endIdx: Int): Double? {
            var sum = 0.0
            val tp = DoubleArray(period)
            for (i in 0 until period) {
                val idx = endIdx - period + 1 + i
                val v = (highs[idx] + lows[idx] + closes[idx]) / 3.0
                tp[i] = v
                sum += v
            }
            val sma = sum / period
            var mdSum = 0.0
            for (v in tp) mdSum += abs(v - sma)
            val md = mdSum / period
            if (md <= 1e-12) return 0.0
            return ((tp.last() - sma) / (0.015 * md)).takeIf { it.isFinite() }
        }
        val curr = cciAt(closes.size - 1) ?: return null
        val prev = cciAt(closes.size - 2) ?: return null
        return curr to prev
    }

    private fun computeAdx(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): Triple<Double, Double, Double>? {
        if (closes.size < period * 2 + 2) return null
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

        val dxValues = ArrayList<Double>()
        var lastPlusDi = 0.0
        var lastMinusDi = 0.0
        for (i in period + 1 until closes.size) {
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
            dxValues.add(dx)
            lastPlusDi = plusDi
            lastMinusDi = minusDi
        }

        if (dxValues.size < period) return null
        var adx = dxValues.take(period).average()
        for (i in period until dxValues.size) {
            adx = ((adx * (period - 1)) + dxValues[i]) / period
        }
        return if (adx.isFinite() && lastPlusDi.isFinite() && lastMinusDi.isFinite()) {
            Triple(adx, lastPlusDi, lastMinusDi)
        } else {
            null
        }
    }

    private fun computeAwesomeOscillator(
        highs: DoubleArray,
        lows: DoubleArray
    ): Triple<Double, Double, Double>? {
        if (highs.size < 37) return null
        val medians = DoubleArray(highs.size) { (highs[it] + lows[it]) / 2.0 }
        fun aoAt(endIdx: Int): Double {
            var s5 = 0.0
            for (i in endIdx - 4..endIdx) s5 += medians[i]
            var s34 = 0.0
            for (i in endIdx - 33..endIdx) s34 += medians[i]
            return (s5 / 5.0) - (s34 / 34.0)
        }
        val curr = aoAt(medians.size - 1)
        val prev = aoAt(medians.size - 2)
        val prev2 = aoAt(medians.size - 3)
        return if (curr.isFinite() && prev.isFinite() && prev2.isFinite()) {
            Triple(curr, prev, prev2)
        } else {
            null
        }
    }

    private fun computeMacd(closes: DoubleArray): Pair<Double, Double>? {
        if (closes.size < 35) return null
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val macdValues = ArrayList<Double>(closes.size)
        for (i in closes.indices) {
            val a = ema12.getOrNull(i) ?: Double.NaN
            val b = ema26.getOrNull(i) ?: Double.NaN
            if (a.isFinite() && b.isFinite()) {
                macdValues.add(a - b)
            }
        }
        if (macdValues.size < 9) return null
        val signalSeries = computeEmaSeries(macdValues.toDoubleArray(), 9)
        val m = macdValues.last()
        val s = signalSeries.lastOrNull() ?: return null
        return if (m.isFinite() && s.isFinite()) m to s else null
    }

    private fun computeWilliamsR(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): Pair<Double, Double>? {
        if (closes.size < period + 2) return null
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
        val curr = wrAt(closes.size - 1)
        val prev = wrAt(closes.size - 2)
        return if (curr.isFinite() && prev.isFinite()) curr to prev else null
    }

    private fun computeUltimateOscillator(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray
    ): Double? {
        if (closes.size < 30) return null
        val n = closes.size
        val bp = DoubleArray(n)
        val tr = DoubleArray(n)
        for (i in 1 until n) {
            val minLowPrev = min(lows[i], closes[i - 1])
            val maxHighPrev = max(highs[i], closes[i - 1])
            bp[i] = closes[i] - minLowPrev
            tr[i] = maxHighPrev - minLowPrev
        }
        fun avgRatio(p: Int): Double {
            var sumBp = 0.0
            var sumTr = 0.0
            for (i in n - p until n) {
                sumBp += bp[i]
                sumTr += tr[i]
            }
            return if (sumTr > 1e-12) sumBp / sumTr else 0.5
        }
        val avg7 = avgRatio(7)
        val avg14 = avgRatio(14)
        val avg28 = avgRatio(28)
        val uo = 100.0 * ((4.0 * avg7) + (2.0 * avg14) + avg28) / 7.0
        return uo.takeIf { it.isFinite() }
    }

    private fun computeVwap(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        volumes: LongArray
    ): Double? {
        var pvSum = 0.0
        var volSum = 0.0
        val start = max(0, closes.size - 75)
        for (i in start until closes.size) {
            val tp = (highs[i] + lows[i] + closes[i]) / 3.0
            val v = volumes[i].toDouble()
            if (tp.isFinite() && v > 0.0) {
                pvSum += tp * v
                volSum += v
            }
        }
        if (volSum <= 0.0) return null
        val vwap = pvSum / volSum
        return vwap.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun fmt2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)
    private fun fmtPrice(v: Double): String = "₹" + String.format(java.util.Locale.US, "%.2f", v)
}
