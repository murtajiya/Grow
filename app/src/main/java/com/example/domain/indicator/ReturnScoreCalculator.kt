package com.example.domain.indicator

import com.example.domain.model.OhlcCandle
import com.example.domain.model.ReturnScoreRating
import com.example.domain.model.ReturnScoreSummary
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Computes multi-period percentage returns (1D, 1W, 1M, 3M, 6M, 1Y, 5Y) and a
 * weighted Return Score (RS, 0-100) with Strong / Moderate / Weak rating bands
 * matching the scoring style of Technical Score (TS) and Fundamental Score (FS).
 *
 * Uses only genuine market performance figures (TradingView scanner performance columns
 * or historical OHLC candles). Missing timeframes (e.g. 5Y% for recently listed stocks)
 * remain null and weights normalize cleanly across available timeframes.
 */
object ReturnScoreCalculator {

    // Clean 4-horizon weights across 1M, 3M, 6M, 1Y (equal 25% each; skip nulls & re-normalize).
    // 1D, 3Y, 5Y, and All are display-only. 1W is used as fallback only when 1M..1Y are unavailable.
    private const val WEIGHT_1M = 0.25
    private const val WEIGHT_3M = 0.25
    private const val WEIGHT_6M = 0.25
    private const val WEIGHT_1Y = 0.25

    fun evaluate(
        return1D: Double?,
        return1W: Double?,
        return1M: Double?,
        return3M: Double?,
        return6M: Double?,
        return1Y: Double?,
        return5Y: Double?,
        returnAll: Double? = null,
        return3Y: Double? = null,
        benchmark1M: Double? = null,
        benchmark3M: Double? = null,
        benchmark6M: Double? = null,
        benchmark1Y: Double? = null,
        benchmark1W: Double? = null
    ): ReturnScoreSummary {
        val d1 = return1D?.takeIf { it.isFinite() }
        val w1 = return1W?.takeIf { it.isFinite() }
        val m1 = return1M?.takeIf { it.isFinite() }
        val m3 = return3M?.takeIf { it.isFinite() }
        val m6 = return6M?.takeIf { it.isFinite() }
        val y1 = return1Y?.takeIf { it.isFinite() }
        val y3 = return3Y?.takeIf { it.isFinite() }
        val y5 = return5Y?.takeIf { it.isFinite() }
        val all = returnAll?.takeIf { it.isFinite() }

        // Part 1 (50%): Absolute Return Score across 1M / 3M / 6M / 1Y (fallback to 1W if absent)
        var absSum = 0.0
        var absWeight = 0.0
        fun accumAbs(pct: Double?, weight: Double, negFloor: Double, posCap: Double) {
            if (pct == null) return
            absSum += scoreReturn(pct, negFloor, posCap) * weight
            absWeight += weight
        }
        accumAbs(m1, WEIGHT_1M, negFloor = -18.0, posCap = 20.0)
        accumAbs(m3, WEIGHT_3M, negFloor = -28.0, posCap = 35.0)
        accumAbs(m6, WEIGHT_6M, negFloor = -35.0, posCap = 50.0)
        accumAbs(y1, WEIGHT_1Y, negFloor = -45.0, posCap = 80.0)
        if (absWeight <= 0.0 && w1 != null) {
            accumAbs(w1, 1.0, negFloor = -10.0, posCap = 10.0)
        }
        val absScore: Double? = if (absWeight > 0.0) absSum / absWeight else null

        // Part 2 (50%): Excess Return / Outperformance Score (Stock - Benchmark) across 1W / 1M / 3M / 6M / 1Y
        val b1W = benchmark1W?.takeIf { it.isFinite() }
        val b1M = benchmark1M?.takeIf { it.isFinite() }
        val b3M = benchmark3M?.takeIf { it.isFinite() }
        val b6M = benchmark6M?.takeIf { it.isFinite() }
        val b1Y = benchmark1Y?.takeIf { it.isFinite() }

        var exSum = 0.0
        var exWeight = 0.0
        fun accumExcess(stockRet: Double?, benchRet: Double?, weight: Double, bandPct: Double) {
            if (stockRet == null || benchRet == null) return
            val excess = stockRet - benchRet
            exSum += scoreReturn(excess, negFloor = -bandPct, posCap = bandPct) * weight
            exWeight += weight
        }
        accumExcess(w1, b1W, 0.10, bandPct = 8.0)
        accumExcess(m1, b1M, 0.20, bandPct = 15.0)
        accumExcess(m3, b3M, 0.22, bandPct = 22.0)
        accumExcess(m6, b6M, 0.23, bandPct = 30.0)
        accumExcess(y1, b1Y, 0.25, bandPct = 40.0)
        val excessScore: Double? = if (exWeight > 0.0) exSum / exWeight else null

        val hasMultiPeriod = w1 != null || m1 != null || m3 != null || m6 != null || y1 != null
        val score = when {
            absScore != null && excessScore != null ->
                (absScore * 0.50 + excessScore * 0.50).roundToInt().coerceIn(0, 100)
            absScore != null -> absScore.roundToInt().coerceIn(0, 100)
            excessScore != null -> excessScore.roundToInt().coerceIn(0, 100)
            else -> 50
        }

        return ReturnScoreSummary(
            return1D = d1,
            return1W = w1,
            return1M = m1,
            return3M = m3,
            return6M = m6,
            return1Y = y1,
            return3Y = y3,
            return5Y = y5,
            returnAll = all,
            returnScore = score,
            rating = ratingForScore(score),
            hasAnyMultiPeriodData = hasMultiPeriod
        )
    }

    /**
     * Enriches an existing [ReturnScoreSummary] with any missing timeframe returns derived
     * from genuine daily/historical OHLC candles (e.g., when Yahoo candles load on Chart screen
     * or fallback sync). Never overwrites genuine scanner values already present.
     */
    fun mergeWithDailyCandles(
        existing: ReturnScoreSummary,
        dailyCandles: List<OhlcCandle>,
        currentPrice: Double,
        dayChangePercent: Double?
    ): ReturnScoreSummary {
        val d1 = existing.return1D ?: dayChangePercent?.takeIf { it.isFinite() }
        if (dailyCandles.size < 2 || currentPrice <= 0.0) {
            return if (d1 != existing.return1D) {
                evaluate(
                    return1D = d1,
                    return1W = existing.return1W,
                    return1M = existing.return1M,
                    return3M = existing.return3M,
                    return6M = existing.return6M,
                    return1Y = existing.return1Y,
                    return5Y = existing.return5Y,
                    returnAll = existing.returnAll,
                    return3Y = existing.return3Y
                )
            } else {
                existing
            }
        }

        val sorted = if (dailyCandles.first().timestampSec <= dailyCandles.last().timestampSec) {
            dailyCandles
        } else {
            dailyCandles.sortedBy { it.timestampSec }
        }
        val latestTs = sorted.last().timestampSec

        fun candleReturnDaysAgo(targetDays: Long, maxToleranceDays: Long): Double? {
            val targetTs = latestTs - targetDays * 86_400L
            val earliestTs = sorted.first().timestampSec
            if (earliestTs > targetTs + maxToleranceDays * 86_400L) return null
            var best: OhlcCandle? = null
            var bestDiff = Long.MAX_VALUE
            for (c in sorted) {
                val diff = abs(c.timestampSec - targetTs)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = c
                }
            }
            val ref = best ?: return null
            if (bestDiff > maxToleranceDays * 86_400L) return null
            val refClose = ref.close
            if (refClose <= 0.0) return null
            return ((currentPrice - refClose) / refClose) * 100.0
        }

        val derivedAll = existing.returnAll ?: sorted.firstOrNull()?.close?.takeIf { it > 0.0 && it.isFinite() }
            ?.let { earliestClose -> ((currentPrice - earliestClose) / earliestClose) * 100.0 }

        return evaluate(
            return1D = d1,
            return1W = existing.return1W ?: candleReturnDaysAgo(7L, 5L),
            return1M = existing.return1M ?: candleReturnDaysAgo(30L, 10L),
            return3M = existing.return3M ?: candleReturnDaysAgo(90L, 14L),
            return6M = existing.return6M ?: candleReturnDaysAgo(180L, 20L),
            return1Y = existing.return1Y ?: candleReturnDaysAgo(365L, 25L),
            return5Y = existing.return5Y ?: candleReturnDaysAgo(365L * 5L, 45L),
            returnAll = derivedAll,
            return3Y = existing.return3Y ?: candleReturnDaysAgo(365L * 3L, 45L)
        )
    }

    fun ratingForScore(score: Int): ReturnScoreRating = when {
        score >= 65 -> ReturnScoreRating.STRONG
        score >= 40 -> ReturnScoreRating.MODERATE
        else -> ReturnScoreRating.WEAK
    }

    private fun scoreReturn(pct: Double, negFloor: Double, posCap: Double): Double {
        return if (pct >= 0.0) {
            50.0 + (pct / posCap).coerceIn(0.0, 1.0) * 50.0
        } else {
            50.0 - (abs(pct) / abs(negFloor)).coerceIn(0.0, 1.0) * 50.0
        }
    }
}
