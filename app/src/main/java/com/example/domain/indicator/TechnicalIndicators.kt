package com.example.domain.indicator

import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IndicatorSignalRow
import com.example.domain.model.IndicatorVote
import com.example.domain.model.IntradaySignal
import com.example.domain.model.MacdSeriesResult
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PeriodReturnSummary
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.TechnicalChartAnalysis
import com.example.domain.model.TechnicalIndicatorBreakdown
import com.example.domain.model.TechnicalSummary
import java.util.EnumMap
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object TechnicalIndicators {

    fun compute(
        candles: List<OhlcCandle>,
        lastPrice: Double,
        dayHigh: Double,
        dayLow: Double,
        previousClose: Double,
        volumeVsWeekAvgPercent: Double = 0.0
    ): TechnicalSummary {
        if (candles.isEmpty()) {
            return TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = lastPrice >= previousClose,
                vwap = lastPrice,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = computePivots(dayHigh, dayLow, previousClose),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 50,
                technicalRating = ScoreRating.NEUTRAL
            )
        }

        val closes = candles.map { it.close }
        val rsi14 = computeRsi(closes, 14)
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val ema20 = computeEmaSeries(closes, 20)
        val ema50 = computeEmaSeries(closes, 50)

        val macdSeries = closes.indices.map { idx -> ema12[idx] - ema26[idx] }
        val signalSeries = computeEmaSeries(macdSeries, 9)
        val macdLine = macdSeries.lastOrNull() ?: 0.0
        val macdSignal = signalSeries.lastOrNull() ?: 0.0
        val macdHistogram = macdLine - macdSignal
        val isMacdBullish = macdLine >= macdSignal

        val vwapSeries = computeVwapSeries(candles)
        val vwap = vwapSeries.lastOrNull() ?: lastPrice

        val volumes = candles.map { it.volume }.filter { it > 0L }
        val avgVol = if (volumes.isNotEmpty()) volumes.average() else 1.0
        val recentVol = candles.takeLast(3).map { it.volume }.average()
        val volumeRatio = if (avgVol > 0.0) recentVol / avgVol else 1.0

        val pivots = computePivots(dayHigh, dayLow, previousClose)
        val dayRange = (dayHigh - dayLow).coerceAtLeast(0.01)
        val nearDayHigh = (dayHigh - lastPrice) / dayRange <= 0.15

        val primarySignal = when {
            lastPrice > vwap && previousClose <= vwap && macdHistogram > 0 -> IntradaySignal.VWAP_BREAKOUT
            volumeRatio >= 1.8 && lastPrice >= previousClose -> IntradaySignal.VOLUME_SURGE
            rsi14 < 35.0 -> IntradaySignal.RSI_OVERSOLD
            isMacdBullish && macdHistogram > 0.0 && lastPrice > vwap -> IntradaySignal.MACD_BULLISH
            nearDayHigh && lastPrice > previousClose -> IntradaySignal.NEAR_HIGH
            lastPrice < vwap && !isMacdBullish -> IntradaySignal.BEARISH_PRESSURE
            else -> IntradaySignal.CONSOLIDATING
        }

        val tradingViewRecAll = computeTradingViewRecommendAll(candles, lastPrice)
        val technicalScore = scoreFromRecommendAll(tradingViewRecAll)

        return TechnicalSummary(
            rsi14 = rsi14,
            macdLine = macdLine,
            macdSignal = macdSignal,
            macdHistogram = macdHistogram,
            isMacdBullish = isMacdBullish,
            vwap = vwap,
            vwapSeries = vwapSeries,
            ema20Series = ema20,
            ema50Series = ema50,
            volumeRatio = volumeRatio,
            pivots = pivots,
            primarySignal = primarySignal,
            technicalScore = technicalScore,
            technicalRating = ratingForScore(technicalScore)
        )
    }

    /**
     * TradingView / Investing.com consensus formula:
     * Combines the Oscillators group mean (RSI, Stochastic, CCI, ADX, AO, Momentum, MACD, Williams %R, UO, BBP)
     * and the Moving Averages group mean (EMA & SMA 10,20,30,50,100,200 + VWMA20 + Ichimoku Base26)
     * into Recommend.All in [-1.0 .. +1.0].
     */
    fun computeTradingViewRecommendAll(
        candles: List<OhlcCandle>,
        lastPrice: Double = candles.lastOrNull()?.close ?: 0.0
    ): Double {
        if (candles.size < 2 || lastPrice <= 0.0) return 0.0

        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }

        // --- 1. Oscillators (+1 Buy, 0 Neutral, -1 Sell) ---
        val oscVotes = mutableListOf<Int>()

        // RSI(14)
        val rsi = computeRsi(closes, 14)
        oscVotes += when {
            rsi < 30.0 -> 1
            rsi > 70.0 -> -1
            else -> 0
        }

        // Stochastic %K(14, 3, 3)
        if (candles.size >= 14) {
            val rawK = ArrayList<Double>(candles.size)
            for (i in candles.indices) {
                val start = (i - 13).coerceAtLeast(0)
                val hh = highs.subList(start, i + 1).maxOrNull() ?: highs[i]
                val ll = lows.subList(start, i + 1).minOrNull() ?: lows[i]
                val span = hh - ll
                rawK.add(if (span > 0.0) ((closes[i] - ll) / span) * 100.0 else 50.0)
            }
            val slowKSeries = computeSmaSeries(rawK, 3)
            val dSeries = computeSmaSeries(slowKSeries, 3)
            val k = slowKSeries.last()
            val d = dSeries.last()
            oscVotes += when {
                k < 20.0 && k > d -> 1
                k > 80.0 && k < d -> -1
                else -> 0
            }
        }

        // CCI(20)
        if (candles.size >= 21) {
            val tp = candles.map { (it.high + it.low + it.close) / 3.0 }
            val cciNow = computeCciAt(tp, tp.lastIndex, 20)
            val cciPrev = computeCciAt(tp, tp.lastIndex - 1, 20)
            oscVotes += when {
                cciNow < -100.0 && cciNow > cciPrev -> 1
                cciNow > 100.0 && cciNow < cciPrev -> -1
                else -> 0
            }
        }

        // ADX(14) with +DI / -DI
        if (candles.size >= 15) {
            val (adx, plusDi, minusDi) = computeAdx(candles, 14)
            oscVotes += when {
                adx > 20.0 && plusDi > minusDi -> 1
                adx > 20.0 && minusDi > plusDi -> -1
                else -> 0
            }
        }

        // Awesome Oscillator (5, 34)
        if (candles.size >= 35) {
            val hl2 = candles.map { (it.high + it.low) / 2.0 }
            val sma5 = computeSmaSeries(hl2, 5)
            val sma34 = computeSmaSeries(hl2, 34)
            val aoNow = sma5.last() - sma34.last()
            val aoPrev = sma5[sma5.lastIndex - 1] - sma34[sma34.lastIndex - 1]
            oscVotes += when {
                aoNow > 0.0 && aoNow > aoPrev -> 1
                aoNow < 0.0 && aoNow < aoPrev -> -1
                else -> 0
            }
        }

        // Momentum(10)
        if (candles.size >= 11) {
            val mom = closes.last() - closes[closes.lastIndex - 10]
            oscVotes += when {
                mom > 0.0 -> 1
                mom < 0.0 -> -1
                else -> 0
            }
        }

        // MACD(12, 26, 9)
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val macdSeries = closes.indices.map { idx -> ema12[idx] - ema26[idx] }
        val signalSeries = computeEmaSeries(macdSeries, 9)
        val macdLine = macdSeries.last()
        val macdSignal = signalSeries.last()
        oscVotes += when {
            macdLine > macdSignal -> 1
            macdLine < macdSignal -> -1
            else -> 0
        }

        // Williams %R(14)
        if (candles.size >= 14) {
            val hh14 = highs.takeLast(14).maxOrNull() ?: highs.last()
            val ll14 = lows.takeLast(14).minOrNull() ?: lows.last()
            val span = hh14 - ll14
            val willR = if (span > 0.0) -100.0 * (hh14 - closes.last()) / span else -50.0
            oscVotes += when {
                willR < -80.0 -> 1
                willR > -20.0 -> -1
                else -> 0
            }
        }

        // Bull Bear Power(13)
        if (candles.size >= 14) {
            val ema13 = computeEmaSeries(closes, 13)
            val bullNow = highs.last() - ema13.last()
            val bearNow = lows.last() - ema13.last()
            val bullPrev = highs[highs.lastIndex - 1] - ema13[ema13.lastIndex - 1]
            val bearPrev = lows[lows.lastIndex - 1] - ema13[ema13.lastIndex - 1]
            val emaRising = ema13.last() > ema13[ema13.lastIndex - 1]
            oscVotes += when {
                emaRising && bearNow < 0.0 && bearNow > bearPrev -> 1
                !emaRising && bullNow > 0.0 && bullNow < bullPrev -> -1
                else -> 0
            }
        }

        // Ultimate Oscillator(7, 14, 28)
        if (candles.size >= 29) {
            val uo = computeUltimateOscillator(candles)
            oscVotes += when {
                uo > 70.0 -> 1
                uo < 30.0 -> -1
                else -> 0
            }
        }

        val recommendOther = if (oscVotes.isNotEmpty()) oscVotes.average() else 0.0

        // --- 2. Moving Averages (+1 if Close > MA, -1 if Close < MA) ---
        val maVotes = mutableListOf<Int>()
        val maPeriods = listOf(10, 20, 30, 50, 100, 200)
        for (period in maPeriods) {
            if (closes.size >= period) {
                val emaVal = computeEmaSeries(closes, period).last()
                maVotes += if (lastPrice > emaVal) 1 else if (lastPrice < emaVal) -1 else 0
                val smaVal = computeSmaSeries(closes, period).last()
                maVotes += if (lastPrice > smaVal) 1 else if (lastPrice < smaVal) -1 else 0
            }
        }
        // Fallback shorter MAs if fewer than 10 bars exist
        if (maVotes.isEmpty()) {
            val ema5 = computeEmaSeries(closes, 5).last()
            maVotes += if (lastPrice > ema5) 1 else if (lastPrice < ema5) -1 else 0
        }
        // VWMA(20)
        if (candles.size >= 20) {
            val slice = candles.takeLast(20)
            val volSum = slice.sumOf { it.volume.toDouble() }
            if (volSum > 0.0) {
                val vwma = slice.sumOf { it.close * it.volume.toDouble() } / volSum
                maVotes += if (lastPrice > vwma) 1 else if (lastPrice < vwma) -1 else 0
            }
        }
        // Ichimoku Base Line (Kijun-sen 26)
        if (candles.size >= 26) {
            val slice = candles.takeLast(26)
            val kijun = ((slice.maxOf { it.high }) + (slice.minOf { it.low })) / 2.0
            maVotes += if (lastPrice > kijun) 1 else if (lastPrice < kijun) -1 else 0
        }

        val recommendMa = if (maVotes.isNotEmpty()) maVotes.average() else 0.0
        return ((recommendOther + recommendMa) / 2.0).coerceIn(-1.0, 1.0)
    }

    private fun computeCciAt(tp: List<Double>, index: Int, period: Int): Double {
        val start = (index - period + 1).coerceAtLeast(0)
        val window = tp.subList(start, index + 1)
        if (window.isEmpty()) return 0.0
        val sma = window.average()
        val meanDev = window.sumOf { abs(it - sma) } / window.size
        return if (meanDev > 0.0) (tp[index] - sma) / (0.015 * meanDev) else 0.0
    }

    private fun computeAdx(candles: List<OhlcCandle>, period: Int): Triple<Double, Double, Double> {
        if (candles.size < period + 1) return Triple(0.0, 0.0, 0.0)
        var trSmooth = 0.0
        var plusDmSmooth = 0.0
        var minusDmSmooth = 0.0
        val dxList = mutableListOf<Double>()
        var lastPlusDi = 0.0
        var lastMinusDi = 0.0

        for (i in 1 until candles.size) {
            val cur = candles[i]
            val prev = candles[i - 1]
            val tr = maxOf(
                cur.high - cur.low,
                abs(cur.high - prev.close),
                abs(cur.low - prev.close)
            )
            val upMove = cur.high - prev.high
            val downMove = prev.low - cur.low
            val plusDm = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            val minusDm = if (downMove > upMove && downMove > 0.0) downMove else 0.0

            if (i <= period) {
                trSmooth += tr
                plusDmSmooth += plusDm
                minusDmSmooth += minusDm
                if (i == period && trSmooth > 0.0) {
                    lastPlusDi = 100.0 * (plusDmSmooth / trSmooth)
                    lastMinusDi = 100.0 * (minusDmSmooth / trSmooth)
                    val diSum = lastPlusDi + lastMinusDi
                    if (diSum > 0.0) dxList += 100.0 * abs(lastPlusDi - lastMinusDi) / diSum
                }
            } else {
                trSmooth = trSmooth - (trSmooth / period) + tr
                plusDmSmooth = plusDmSmooth - (plusDmSmooth / period) + plusDm
                minusDmSmooth = minusDmSmooth - (minusDmSmooth / period) + minusDm
                if (trSmooth > 0.0) {
                    lastPlusDi = 100.0 * (plusDmSmooth / trSmooth)
                    lastMinusDi = 100.0 * (minusDmSmooth / trSmooth)
                    val diSum = lastPlusDi + lastMinusDi
                    if (diSum > 0.0) dxList += 100.0 * abs(lastPlusDi - lastMinusDi) / diSum
                }
            }
        }
        val adx = if (dxList.isNotEmpty()) dxList.takeLast(period).average() else 0.0
        return Triple(adx, lastPlusDi, lastMinusDi)
    }

    private fun computeUltimateOscillator(candles: List<OhlcCandle>): Double {
        if (candles.size < 29) return 50.0
        val bp = ArrayList<Double>(candles.size - 1)
        val tr = ArrayList<Double>(candles.size - 1)
        for (i in 1 until candles.size) {
            val c = candles[i]
            val prevClose = candles[i - 1].close
            val trueLow = minOf(c.low, prevClose)
            val trueHigh = maxOf(c.high, prevClose)
            bp.add((c.close - trueLow).coerceAtLeast(0.0))
            tr.add((trueHigh - trueLow).coerceAtLeast(0.0001))
        }
        fun avg(n: Int): Double {
            val bpSum = bp.takeLast(n).sum()
            val trSum = tr.takeLast(n).sum()
            return if (trSum > 0.0) bpSum / trSum else 0.5
        }
        return 100.0 * ((4.0 * avg(7) + 2.0 * avg(14) + avg(28)) / 7.0)
    }

    fun scoreFromRecommendAll(recAll: Double): Int {
        val clamped = recAll.coerceIn(-1.0, 1.0)
        return when {
            clamped >= 0.5 -> (75.0 + ((clamped - 0.5) / 0.5) * 23.0).roundToInt().coerceIn(75, 98)
            clamped >= 0.1 -> (60.0 + ((clamped - 0.1) / 0.4) * 14.0).roundToInt().coerceIn(60, 74)
            clamped > -0.1 -> (50.0 + (clamped / 0.1) * 9.0).roundToInt().coerceIn(41, 59)
            clamped > -0.5 -> (40.0 + ((clamped + 0.1) / 0.4) * 14.0).roundToInt().coerceIn(26, 40)
            else -> (25.0 + ((clamped + 0.5) / 0.5) * 20.0).roundToInt().coerceIn(5, 25)
        }
    }

    /**
     * Multi-factor Technical Score (0..100) combining RSI, MACD, VWAP, EMA-20/50 trend,
     * Pivot positioning, and Volume confirmation.
     */
    fun computeTechnicalScore(
        lastPrice: Double,
        previousClose: Double,
        rsi14: Double,
        isMacdBullish: Boolean,
        macdHistogram: Double,
        vwap: Double,
        ema20: Double,
        ema50: Double,
        pivots: PivotLevels,
        volumeRatio: Double,
        volumeVsWeekAvgPercent: Double
    ): Int {
        var score = 50.0

        // 1. RSI (14) momentum / reversal bias (-14 to +14)
        score += when {
            rsi14 in 55.0..70.0 -> 14.0
            rsi14 in 45.0..55.0 -> 3.0
            rsi14 < 30.0 -> 10.0 // oversold bounce setup
            rsi14 in 30.0..45.0 -> -8.0
            rsi14 > 75.0 -> 4.0 // strong trend but extended
            else -> 8.0
        }

        // 2. MACD (12, 26, 9) crossover & histogram momentum (-14 to +14)
        score += when {
            isMacdBullish && macdHistogram > 0 -> 14.0
            isMacdBullish -> 8.0
            !isMacdBullish && macdHistogram < 0 -> -14.0
            else -> -6.0
        }

        // 3. VWAP intraday institutional benchmark (-10 to +10)
        score += if (lastPrice >= vwap) 10.0 else -10.0

        // 4. EMA 20 & EMA 50 trend alignment (-12 to +12)
        if (lastPrice >= ema20) score += 6.0 else score -= 6.0
        if (ema20 >= ema50) score += 6.0 else score -= 6.0

        // 5. Pivot Levels positioning (-6 to +6)
        score += when {
            lastPrice >= pivots.r1 -> 6.0
            lastPrice >= pivots.pivot -> 3.0
            lastPrice <= pivots.s1 -> -6.0
            else -> -3.0
        }

        // 6. Volume surge confirmation in trend direction (-6 to +8)
        val priceUp = lastPrice >= previousClose
        val volConfirmed = volumeRatio >= 1.25 || volumeVsWeekAvgPercent >= 20.0
        if (volConfirmed) {
            score += if (priceUp) 8.0 else -6.0
        }

        return score.roundToInt().coerceIn(5, 98)
    }

    fun ratingForScore(score: Int): ScoreRating = when {
        score >= 75 -> ScoreRating.STRONG_BUY
        score >= 60 -> ScoreRating.BUY
        score >= 41 -> ScoreRating.NEUTRAL
        score >= 26 -> ScoreRating.SELL
        else -> ScoreRating.STRONG_SELL
    }

    /**
     * Converts TradingView's normalized Recommend.All score (-1.0..+1.0) plus live indicator readings
     * into TechnicalSummary aligned with ratingForScore thresholds.
     */
    fun fromScannerRecommendation(
        recAll: Double?,
        lastPrice: Double,
        dayHigh: Double,
        dayLow: Double,
        previousClose: Double,
        volumeVsWeekAvgPercent: Double,
        rsi14: Double? = null,
        macdLine: Double? = null,
        macdSignal: Double? = null,
        vwap: Double? = null,
        ema20: Double? = null,
        ema50: Double? = null
    ): TechnicalSummary {
        val effRsi = (rsi14 ?: 50.0).coerceIn(5.0, 95.0)
        val effMacd = macdLine ?: 0.0
        val effSignal = macdSignal ?: 0.0
        val macdHistogram = effMacd - effSignal
        val isMacdBullish = if (macdLine != null && macdSignal != null) {
            effMacd >= effSignal
        } else {
            lastPrice >= previousClose
        }
        val effVwap = vwap?.takeIf { it > 0.0 } ?: ((dayHigh + dayLow + lastPrice) / 3.0)
        val pivots = computePivots(dayHigh, dayLow, previousClose)
        val volumeRatio = (1.0 + (volumeVsWeekAvgPercent / 100.0)).coerceAtLeast(0.1)

        val technicalScore = if (recAll != null) {
            scoreFromRecommendAll(recAll)
        } else {
            computeTechnicalScore(
                lastPrice = lastPrice,
                previousClose = previousClose,
                rsi14 = effRsi,
                isMacdBullish = isMacdBullish,
                macdHistogram = macdHistogram,
                vwap = effVwap,
                ema20 = ema20?.takeIf { it > 0.0 } ?: lastPrice,
                ema50 = ema50?.takeIf { it > 0.0 } ?: lastPrice,
                pivots = pivots,
                volumeRatio = volumeRatio,
                volumeVsWeekAvgPercent = volumeVsWeekAvgPercent
            )
        }

        val dayRange = (dayHigh - dayLow).coerceAtLeast(0.01)
        val nearDayHigh = (dayHigh - lastPrice) / dayRange <= 0.15
        val primarySignal = when {
            lastPrice > effVwap && previousClose <= effVwap && macdHistogram > 0.0 -> IntradaySignal.VWAP_BREAKOUT
            volumeRatio >= 1.8 && lastPrice >= previousClose -> IntradaySignal.VOLUME_SURGE
            effRsi < 35.0 -> IntradaySignal.RSI_OVERSOLD
            isMacdBullish && macdHistogram > 0.0 && lastPrice > effVwap -> IntradaySignal.MACD_BULLISH
            nearDayHigh && lastPrice > previousClose -> IntradaySignal.NEAR_HIGH
            lastPrice < effVwap && !isMacdBullish -> IntradaySignal.BEARISH_PRESSURE
            else -> IntradaySignal.CONSOLIDATING
        }

        return TechnicalSummary(
            rsi14 = effRsi,
            macdLine = effMacd,
            macdSignal = effSignal,
            macdHistogram = macdHistogram,
            isMacdBullish = isMacdBullish,
            vwap = effVwap,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = volumeRatio,
            pivots = pivots,
            primarySignal = primarySignal,
            technicalScore = technicalScore,
            technicalRating = ratingForScore(technicalScore)
        )
    }

    fun computeRsi(closes: List<Double>, period: Int = 14): Double {
        if (closes.size < 2) return 50.0
        val effectivePeriod = minOf(period, closes.size - 1)
        var gains = 0.0
        var losses = 0.0

        for (i in 1..effectivePeriod) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gains += diff else losses += abs(diff)
        }

        var avgGain = gains / effectivePeriod
        var avgLoss = losses / effectivePeriod

        for (i in (effectivePeriod + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) abs(diff) else 0.0
            avgGain = (avgGain * (effectivePeriod - 1) + gain) / effectivePeriod
            avgLoss = (avgLoss * (effectivePeriod - 1) + loss) / effectivePeriod
        }

        if (avgLoss == 0.0) return if (avgGain == 0.0) 50.0 else 95.0
        val rs = avgGain / avgLoss
        return (100.0 - (100.0 / (1.0 + rs))).coerceIn(5.0, 95.0)
    }

    fun computeRsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        if (closes.isEmpty()) return emptyList()
        val result = ArrayList<Double>(closes.size)
        for (i in closes.indices) {
            result.add(computeRsi(closes.subList(0, i + 1), period))
        }
        return result
    }

    fun computeSmaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val result = ArrayList<Double>(values.size)
        var runningSum = 0.0
        for (i in values.indices) {
            runningSum += values[i]
            if (i >= p) runningSum -= values[i - p]
            val windowSize = minOf(i + 1, p)
            result.add(runningSum / windowSize)
        }
        return result
    }

    fun computeMaBitmaskFromCandles(candles: List<OhlcCandle>, lastPrice: Double): Long {
        if (candles.isEmpty() || lastPrice <= 0.0) return 0L
        val closes = candles.map { it.close }
        val periods = listOf(5, 10, 20, 30, 50, 100, 200)
        val emas = periods.map { p -> computeEmaSeries(closes, p).lastOrNull() }
        val smas = periods.map { p ->
            if (closes.size >= p) computeSmaSeries(closes, p).lastOrNull() else null
        }
        return MovingAverageBitmask.encode(lastPrice, emas, smas)
    }

    fun computeEmaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val k = 2.0 / (period + 1)
        val result = ArrayList<Double>(values.size)
        var ema = values.first()
        result.add(ema)
        for (i in 1 until values.size) {
            ema = values[i] * k + ema * (1.0 - k)
            result.add(ema)
        }
        return result
    }

    fun computeMacdSeries(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdSeriesResult {
        if (closes.isEmpty()) {
            return MacdSeriesResult(emptyList(), emptyList(), emptyList())
        }
        val emaFast = computeEmaSeries(closes, fastPeriod)
        val emaSlow = computeEmaSeries(closes, slowPeriod)
        val macdLine = closes.indices.map { i -> emaFast[i] - emaSlow[i] }
        val signalLine = computeEmaSeries(macdLine, signalPeriod)
        val histogram = closes.indices.map { i -> macdLine[i] - signalLine[i] }
        return MacdSeriesResult(
            macdLine = macdLine,
            signalLine = signalLine,
            histogram = histogram
        )
    }

    fun computePeriodReturn(
        period: ChartPeriodTimeframe,
        candles: List<OhlcCandle>,
        currentPrice: Double,
        previousClose: Double
    ): PeriodReturnSummary {
        val endPrice = currentPrice.takeIf { it > 0.0 }
            ?: candles.lastOrNull()?.close
            ?: previousClose.coerceAtLeast(0.0)
        val baseline = when {
            period == ChartPeriodTimeframe.D1 && previousClose > 0.0 -> previousClose
            candles.isNotEmpty() -> {
                val first = candles.first()
                first.open.takeIf { it > 0.0 } ?: first.close.takeIf { it > 0.0 } ?: previousClose
            }
            previousClose > 0.0 -> previousClose
            else -> endPrice
        }.coerceAtLeast(0.0001)

        val delta = endPrice - baseline
        val pct = (delta / baseline) * 100.0
        return PeriodReturnSummary(
            period = period,
            startPrice = baseline,
            endPrice = endPrice,
            changeAmount = delta,
            changePercent = pct
        )
    }

    fun computeChartAnalysis(
        period: ChartPeriodTimeframe,
        candles: List<OhlcCandle>,
        currentPrice: Double,
        sma20: List<Double>,
        sma50: List<Double>,
        ema20: List<Double>,
        ema50: List<Double>,
        vwapSeries: List<Double>,
        rsiSeries: List<Double>,
        macd: MacdSeriesResult
    ): TechnicalChartAnalysis? {
        if (candles.isEmpty()) return null
        val price = currentPrice.takeIf { it > 0.0 } ?: candles.last().close
        val periodHigh = candles.maxOf { it.high }
        val periodLow = candles.minOf { it.low }
        val lastCandle = candles.last()
        val pivots = computePivots(periodHigh, periodLow, lastCandle.close)

        val lastSma20 = sma20.lastOrNull() ?: price
        val lastSma50 = sma50.lastOrNull() ?: price
        val lastEma20 = ema20.lastOrNull() ?: price
        val lastEma50 = ema50.lastOrNull() ?: price
        val lastVwap = vwapSeries.lastOrNull() ?: price
        val lastRsi = rsiSeries.lastOrNull() ?: 50.0
        val lastMacd = macd.macdLine.lastOrNull() ?: 0.0
        val lastSignal = macd.signalLine.lastOrNull() ?: 0.0
        val lastHist = macd.histogram.lastOrNull() ?: 0.0

        var bullPoints = 0
        if (price > lastSma20) bullPoints++ else bullPoints--
        if (price > lastEma20) bullPoints++ else bullPoints--
        if (lastSma20 >= lastSma50) bullPoints++ else bullPoints--
        if (lastEma20 >= lastEma50) bullPoints++ else bullPoints--
        if (lastMacd >= lastSignal) bullPoints++ else bullPoints--
        if (price >= lastVwap) bullPoints++ else bullPoints--
        if (lastRsi in 52.0..72.0) bullPoints++ else if (lastRsi < 42.0) bullPoints--

        val trendVerdict = when {
            bullPoints >= 4 -> "Strong Bullish Structure (${period.label})"
            bullPoints >= 1 -> "Bullish Bias (${period.label})"
            bullPoints <= -4 -> "Strong Bearish Structure (${period.label})"
            bullPoints <= -1 -> "Bearish Pressure (${period.label})"
            else -> "Sideways / Consolidating (${period.label})"
        }

        val maAlignment = when {
            price > lastSma20 && lastSma20 > lastSma50 && price > lastEma20 ->
                "Price above SMA20 (${String.format(Locale.US, "%.1f", lastSma20)}), EMA20 & SMA50"
            price > lastEma20 && price > lastSma20 ->
                "Trading above 20 SMA & EMA; testing 50-period trendline"
            price < lastSma20 && lastSma20 < lastSma50 ->
                "Trading below SMA20 (${String.format(Locale.US, "%.1f", lastSma20)}) & SMA50 resistance"
            else ->
                "Mixed MA structure near SMA20 (${String.format(Locale.US, "%.1f", lastSma20)})"
        }

        val rsiNote = when {
            lastRsi >= 70.0 -> "RSI ${String.format(Locale.US, "%.1f", lastRsi)} — Overbought momentum"
            lastRsi >= 55.0 -> "RSI ${String.format(Locale.US, "%.1f", lastRsi)} — Healthy bullish momentum"
            lastRsi <= 30.0 -> "RSI ${String.format(Locale.US, "%.1f", lastRsi)} — Oversold reversal zone"
            else -> "RSI ${String.format(Locale.US, "%.1f", lastRsi)} — Neutral range"
        }

        val macdNote = when {
            lastMacd >= lastSignal && lastHist > 0.0 ->
                "MACD (${String.format(Locale.US, "%.2f", lastMacd)}) above Signal with positive histogram"
            lastMacd >= lastSignal ->
                "MACD bullish crossover active"
            else ->
                "MACD (${String.format(Locale.US, "%.2f", lastMacd)}) below Signal line"
        }

        val vwapDiffPct = if (lastVwap > 0.0) ((price - lastVwap) / lastVwap) * 100.0 else 0.0
        val vwapNote = if (price >= lastVwap) {
            "Price +${String.format(Locale.US, "%.2f%%", vwapDiffPct)} above VWAP (${String.format(Locale.US, "%.1f", lastVwap)})"
        } else {
            "Price ${String.format(Locale.US, "%.2f%%", vwapDiffPct)} below VWAP (${String.format(Locale.US, "%.1f", lastVwap)})"
        }

        return TechnicalChartAnalysis(
            trendVerdict = trendVerdict,
            maAlignment = maAlignment,
            rsiNote = rsiNote,
            macdNote = macdNote,
            vwapNote = vwapNote,
            supportLevel = pivots.s1,
            resistanceLevel = pivots.r1,
            periodHigh = periodHigh,
            periodLow = periodLow,
            isBullishBias = bullPoints >= 0
        )
    }

    fun computeVwapSeries(candles: List<OhlcCandle>): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val result = ArrayList<Double>(candles.size)
        var cumulativePV = 0.0
        var cumulativeVol = 0.0
        var lastIstDay = -1L
        for (c in candles) {
            val istDay = com.example.util.MarketHoursUtil.istEpochDay(c.timestampSec)
            if (lastIstDay != -1L && istDay != lastIstDay) {
                cumulativePV = 0.0
                cumulativeVol = 0.0
            }
            lastIstDay = istDay
            val typicalPrice = (c.high + c.low + c.close) / 3.0
            val vol = if (c.volume > 0L) c.volume.toDouble() else 1.0
            cumulativePV += typicalPrice * vol
            cumulativeVol += vol
            result.add(if (cumulativeVol > 0.0) cumulativePV / cumulativeVol else typicalPrice)
        }
        return result
    }

    fun computePivots(high: Double, low: Double, close: Double): PivotLevels {
        val p = (high + low + close) / 3.0
        val r1 = 2 * p - low
        val s1 = 2 * p - high
        val r2 = p + (high - low)
        val s2 = p - (high - low)
        val r3 = high + 2 * (p - low)
        val s3 = low - 2 * (high - p)
        return PivotLevels(pivot = p, r1 = r1, r2 = r2, s1 = s1, s2 = s2, r3 = r3, s3 = s3)
    }

    /**
     * Computes Classic Daily Pivot Points (P, R1-R3, S1-S3) using the previous completed
     * IST trading session's High, Low, and Close when multi-day candles are available,
     * falling back to the exchange day High, Low, and Previous Close otherwise.
     */
    fun computeDailyClassicPivots(
        primaryCandles: List<OhlcCandle>,
        dailyReferenceCandles: List<OhlcCandle> = emptyList(),
        fallbackHigh: Double = 0.0,
        fallbackLow: Double = 0.0,
        fallbackClose: Double = 0.0
    ): PivotLevels? {
        fun previousDayOhlc(source: List<OhlcCandle>): Triple<Double, Double, Double>? {
            if (source.size < 2) return null
            val byIstDay = source
                .filter { it.timestampSec > 0L && it.high > 0.0 && it.low > 0.0 && it.close > 0.0 }
                .groupBy { com.example.util.MarketHoursUtil.istEpochDay(it.timestampSec) }
            val sortedDays = byIstDay.keys.sorted()
            if (sortedDays.size < 2) return null
            val prevDayCandles = byIstDay[sortedDays[sortedDays.size - 2]].orEmpty()
            if (prevDayCandles.isEmpty()) return null
            val h = prevDayCandles.maxOf { it.high }
            val l = prevDayCandles.minOf { it.low }
            val c = prevDayCandles.last().close
            return if (h > 0.0 && l > 0.0 && c > 0.0 && h >= l) Triple(h, l, c) else null
        }

        val prevOhlc = previousDayOhlc(dailyReferenceCandles)
            ?: previousDayOhlc(primaryCandles)
            ?: run {
                val h = fallbackHigh.takeIf { it.isFinite() && it > 0.0 }
                    ?: primaryCandles.maxOfOrNull { it.high }?.takeIf { it > 0.0 }
                    ?: return null
                val l = fallbackLow.takeIf { it.isFinite() && it > 0.0 }
                    ?: primaryCandles.minOfOrNull { it.low }?.takeIf { it > 0.0 }
                    ?: return null
                val c = fallbackClose.takeIf { it.isFinite() && it > 0.0 }
                    ?: primaryCandles.lastOrNull()?.close?.takeIf { it > 0.0 }
                    ?: return null
                if (h < l) return null
                Triple(h, l, c)
            }

        return computePivots(high = prevOhlc.first, low = prevOhlc.second, close = prevOhlc.third)
    }

    fun buildScannerTechnicalSummaries(
        rec1m: Double?,
        rec5m: Double?,
        rec15m: Double?,
        rec30m: Double?,
        rec1h: Double?,
        recDaily: Double?,
        rec1w: Double?,
        lastPrice: Double,
        dayHigh: Double,
        dayLow: Double,
        previousClose: Double,
        volumeVsWeekAvgPercent: Double,
        rsi14: Double?,
        macdLine: Double?,
        macdSignal: Double?,
        vwap: Double?,
        ema20: Double?,
        ema50: Double?
    ): Map<ChartTimeframe, TechnicalSummary> {
        val effRsi = (rsi14 ?: 50.0).coerceIn(5.0, 95.0)
        val effMacd = macdLine ?: 0.0
        val effSignal = macdSignal ?: 0.0
        val macdHistogram = effMacd - effSignal
        val isMacdBullish = if (macdLine != null && macdSignal != null) {
            effMacd >= effSignal
        } else {
            lastPrice >= previousClose
        }
        val effVwap = vwap?.takeIf { it > 0.0 } ?: ((dayHigh + dayLow + lastPrice) / 3.0)
        val pivots = computePivots(dayHigh, dayLow, previousClose)
        val volumeRatio = (1.0 + (volumeVsWeekAvgPercent / 100.0)).coerceAtLeast(0.1)

        val fallbackScore by lazy(LazyThreadSafetyMode.NONE) {
            computeTechnicalScore(
                lastPrice = lastPrice,
                previousClose = previousClose,
                rsi14 = effRsi,
                isMacdBullish = isMacdBullish,
                macdHistogram = macdHistogram,
                vwap = effVwap,
                ema20 = ema20?.takeIf { it > 0.0 } ?: lastPrice,
                ema50 = ema50?.takeIf { it > 0.0 } ?: lastPrice,
                pivots = pivots,
                volumeRatio = volumeRatio,
                volumeVsWeekAvgPercent = volumeVsWeekAvgPercent
            )
        }

        val dayRange = (dayHigh - dayLow).coerceAtLeast(0.01)
        val nearDayHigh = (dayHigh - lastPrice) / dayRange <= 0.15
        val primarySignal = when {
            lastPrice > effVwap && previousClose <= effVwap && macdHistogram > 0.0 -> IntradaySignal.VWAP_BREAKOUT
            volumeRatio >= 1.8 && lastPrice >= previousClose -> IntradaySignal.VOLUME_SURGE
            effRsi < 35.0 -> IntradaySignal.RSI_OVERSOLD
            isMacdBullish && macdHistogram > 0.0 && lastPrice > effVwap -> IntradaySignal.MACD_BULLISH
            nearDayHigh && lastPrice > previousClose -> IntradaySignal.NEAR_HIGH
            lastPrice < effVwap && !isMacdBullish -> IntradaySignal.BEARISH_PRESSURE
            else -> IntradaySignal.CONSOLIDATING
        }

        val map = java.util.EnumMap<ChartTimeframe, TechnicalSummary>(ChartTimeframe::class.java)
        var cachedScore1 = -1
        var cachedSummary1: TechnicalSummary? = null
        var cachedScore2 = -1
        var cachedSummary2: TechnicalSummary? = null

        fun summaryFor(rec: Double?): TechnicalSummary {
            val effRec = rec ?: recDaily
            val score = if (effRec != null) scoreFromRecommendAll(effRec) else fallbackScore
            if (score == cachedScore1 && cachedSummary1 != null) return cachedSummary1!!
            if (score == cachedScore2 && cachedSummary2 != null) return cachedSummary2!!
            val created = TechnicalSummary(
                rsi14 = effRsi,
                macdLine = effMacd,
                macdSignal = effSignal,
                macdHistogram = macdHistogram,
                isMacdBullish = isMacdBullish,
                vwap = effVwap,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = volumeRatio,
                pivots = pivots,
                primarySignal = primarySignal,
                technicalScore = score,
                technicalRating = ratingForScore(score)
            )
            if (cachedSummary1 == null) {
                cachedScore1 = score
                cachedSummary1 = created
            } else if (cachedSummary2 == null) {
                cachedScore2 = score
                cachedSummary2 = created
            }
            return created
        }

        map[ChartTimeframe.M1] = summaryFor(rec1m)
        map[ChartTimeframe.M5] = summaryFor(rec5m)
        map[ChartTimeframe.M15] = summaryFor(rec15m)
        map[ChartTimeframe.M30] = summaryFor(rec30m)
        map[ChartTimeframe.H1] = summaryFor(rec1h)
        map[ChartTimeframe.D1] = summaryFor(recDaily)
        map[ChartTimeframe.W1] = summaryFor(rec1w)
        return map
    }

    /**
     * Resamples 5m NSE intraday bars into larger intraday buckets (15m=900s, 30m=1800s, 1H=3600s)
     * aligned to 09:15 IST session open within each IST trading day.
     */
    fun resampleIntradayCandles(
        candles5m: List<OhlcCandle>,
        bucketSeconds: Long
    ): List<OhlcCandle> {
        if (candles5m.isEmpty() || bucketSeconds <= 300L) return candles5m
        val sorted = if (isSortedCandles(candles5m)) candles5m else candles5m.sortedBy { it.timestampSec }
        val marketOpenOffsetSec = com.example.util.MarketHoursUtil.REGULAR_OPEN_SECOND // 09:15 IST
        val approxCap = ((sorted.size * 300L) / bucketSeconds).toInt().coerceAtLeast(4)
        val out = ArrayList<OhlcCandle>(approxCap)

        var currentKey = Long.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L

        for (i in sorted.indices) {
            val c = sorted[i]
            val istDay = com.example.util.MarketHoursUtil.istEpochDay(c.timestampSec)
            val secIntoDay = com.example.util.MarketHoursUtil.istSecondsIntoDay(c.timestampSec)
            val bucket = ((secIntoDay - marketOpenOffsetSec).coerceAtLeast(0L)) / bucketSeconds
            val key = istDay * 1000L + bucket
            if (key != currentKey) {
                if (currentKey != Long.MIN_VALUE) {
                    out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
                }
                currentKey = key
                bTs = c.timestampSec
                bOpen = c.open
                bHigh = c.high
                bLow = c.low
                bClose = c.close
                bVol = c.volume
            } else {
                if (c.high > bHigh) bHigh = c.high
                if (c.low < bLow) bLow = c.low
                bClose = c.close
                bVol += c.volume
            }
        }
        if (currentKey != Long.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    /**
     * Resamples daily candles into ISO-aligned trading weeks (Monday-Sunday).
     */
    fun resampleWeeklyCandles(dailyCandles: List<OhlcCandle>): List<OhlcCandle> {
        if (dailyCandles.isEmpty()) return emptyList()
        val sorted = if (isSortedCandles(dailyCandles)) dailyCandles else dailyCandles.sortedBy { it.timestampSec }
        val out = ArrayList<OhlcCandle>((sorted.size / 5).coerceAtLeast(4))

        var currentKey = Long.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L

        for (i in sorted.indices) {
            val c = sorted[i]
            val key = com.example.util.MarketHoursUtil.istIsoWeekIndex(c.timestampSec)
            if (key != currentKey) {
                if (currentKey != Long.MIN_VALUE) {
                    out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
                }
                currentKey = key
                bTs = c.timestampSec
                bOpen = c.open
                bHigh = c.high
                bLow = c.low
                bClose = c.close
                bVol = c.volume
            } else {
                if (c.high > bHigh) bHigh = c.high
                if (c.low < bLow) bLow = c.low
                bClose = c.close
                bVol += c.volume
            }
        }
        if (currentKey != Long.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    /**
     * Resamples daily candles into IST calendar monthly OHLCV candles without Calendar allocations.
     */
    fun resampleMonthlyCandles(dailyCandles: List<OhlcCandle>): List<OhlcCandle> {
        if (dailyCandles.isEmpty()) return emptyList()
        val sorted = if (isSortedCandles(dailyCandles)) dailyCandles else dailyCandles.sortedBy { it.timestampSec }
        val out = ArrayList<OhlcCandle>((sorted.size / 20).coerceAtLeast(4))

        var currentKey = Int.MIN_VALUE
        var bTs = 0L
        var bOpen = 0.0
        var bHigh = 0.0
        var bLow = 0.0
        var bClose = 0.0
        var bVol = 0L

        for (i in sorted.indices) {
            val c = sorted[i]
            val key = istYearMonthIndex(c.timestampSec)
            if (key != currentKey) {
                if (currentKey != Int.MIN_VALUE) {
                    out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
                }
                currentKey = key
                bTs = c.timestampSec
                bOpen = c.open
                bHigh = c.high
                bLow = c.low
                bClose = c.close
                bVol = c.volume
            } else {
                if (c.high > bHigh) bHigh = c.high
                if (c.low < bLow) bLow = c.low
                bClose = c.close
                bVol += c.volume
            }
        }
        if (currentKey != Int.MIN_VALUE) {
            out.add(OhlcCandle(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        return out
    }

    fun istYearMonthIndex(timestampSec: Long): Int {
        return com.example.util.MarketHoursUtil.istYearMonthIndex(timestampSec)
    }

    private fun isSortedCandles(candles: List<OhlcCandle>): Boolean {
        for (i in 1 until candles.size) {
            if (candles[i].timestampSec < candles[i - 1].timestampSec) return false
        }
        return true
    }

    fun computeIndicatorBreakdown(
        candles: List<OhlcCandle>,
        lastPrice: Double = candles.lastOrNull()?.close ?: 0.0,
        scannerFallbackScore: Int? = null
    ): TechnicalIndicatorBreakdown? {
        if (candles.size < 2 || lastPrice <= 0.0) return null

        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }

        val oscRows = mutableListOf<IndicatorSignalRow>()
        val oscVotes = mutableListOf<Int>()

        fun addOsc(name: String, valueText: String, voteInt: Int) {
            oscVotes += voteInt
            val vote = when {
                voteInt > 0 -> IndicatorVote.BUY
                voteInt < 0 -> IndicatorVote.SELL
                else -> IndicatorVote.NEUTRAL
            }
            oscRows += IndicatorSignalRow(name, valueText, vote)
        }

        // 1. RSI (14)
        val rsi = computeRsi(closes, 14)
        addOsc(
            "RSI (14)",
            String.format(Locale.US, "%.1f", rsi),
            when {
                rsi < 30.0 -> 1
                rsi > 70.0 -> -1
                else -> 0
            }
        )

        // 2. Stochastic %K (14, 3, 3)
        if (candles.size >= 14) {
            val rawK = ArrayList<Double>(candles.size)
            for (i in candles.indices) {
                val start = (i - 13).coerceAtLeast(0)
                val hh = highs.subList(start, i + 1).maxOrNull() ?: highs[i]
                val ll = lows.subList(start, i + 1).minOrNull() ?: lows[i]
                val span = hh - ll
                rawK.add(if (span > 0.0) ((closes[i] - ll) / span) * 100.0 else 50.0)
            }
            val slowKSeries = computeSmaSeries(rawK, 3)
            val dSeries = computeSmaSeries(slowKSeries, 3)
            val k = slowKSeries.last()
            val d = dSeries.last()
            addOsc(
                "Stoch %K (14,3)",
                String.format(Locale.US, "%.1f", k),
                when {
                    k < 20.0 && k > d -> 1
                    k > 80.0 && k < d -> -1
                    else -> 0
                }
            )
        }

        // 3. CCI (20)
        if (candles.size >= 21) {
            val tp = candles.map { (it.high + it.low + it.close) / 3.0 }
            val cciNow = computeCciAt(tp, tp.lastIndex, 20)
            val cciPrev = computeCciAt(tp, tp.lastIndex - 1, 20)
            addOsc(
                "CCI (20)",
                String.format(Locale.US, "%.1f", cciNow),
                when {
                    cciNow < -100.0 && cciNow > cciPrev -> 1
                    cciNow > 100.0 && cciNow < cciPrev -> -1
                    else -> 0
                }
            )
        }

        // 4. ADX (14)
        if (candles.size >= 15) {
            val (adx, plusDi, minusDi) = computeAdx(candles, 14)
            addOsc(
                "ADX (14)",
                String.format(Locale.US, "%.1f", adx),
                when {
                    adx > 20.0 && plusDi > minusDi -> 1
                    adx > 20.0 && minusDi > plusDi -> -1
                    else -> 0
                }
            )
        }

        // 5. Awesome Oscillator
        if (candles.size >= 35) {
            val hl2 = candles.map { (it.high + it.low) / 2.0 }
            val sma5 = computeSmaSeries(hl2, 5)
            val sma34 = computeSmaSeries(hl2, 34)
            val aoNow = sma5.last() - sma34.last()
            val aoPrev = sma5[sma5.lastIndex - 1] - sma34[sma34.lastIndex - 1]
            addOsc(
                "Awesome Osc",
                String.format(Locale.US, "%.2f", aoNow),
                when {
                    aoNow > 0.0 && aoNow > aoPrev -> 1
                    aoNow < 0.0 && aoNow < aoPrev -> -1
                    else -> 0
                }
            )
        }

        // 6. Momentum (10)
        if (candles.size >= 11) {
            val mom = closes.last() - closes[closes.lastIndex - 10]
            addOsc(
                "Momentum (10)",
                String.format(Locale.US, "%+.2f", mom),
                when {
                    mom > 0.0 -> 1
                    mom < 0.0 -> -1
                    else -> 0
                }
            )
        }

        // 7. MACD (12, 26, 9)
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val macdSeries = closes.indices.map { idx -> ema12[idx] - ema26[idx] }
        val signalSeries = computeEmaSeries(macdSeries, 9)
        val macdLine = macdSeries.last()
        val macdSig = signalSeries.last()
        addOsc(
            "MACD (12,26)",
            String.format(Locale.US, "%.2f", macdLine),
            when {
                macdLine > macdSig -> 1
                macdLine < macdSig -> -1
                else -> 0
            }
        )

        // 8. Williams %R (14)
        if (candles.size >= 14) {
            val hh14 = highs.takeLast(14).maxOrNull() ?: highs.last()
            val ll14 = lows.takeLast(14).minOrNull() ?: lows.last()
            val span = hh14 - ll14
            val willR = if (span > 0.0) -100.0 * (hh14 - closes.last()) / span else -50.0
            addOsc(
                "Williams %R (14)",
                String.format(Locale.US, "%.1f", willR),
                when {
                    willR < -80.0 -> 1
                    willR > -20.0 -> -1
                    else -> 0
                }
            )
        }

        // 9. Bull Bear Power (13)
        if (candles.size >= 14) {
            val ema13 = computeEmaSeries(closes, 13)
            val bullNow = highs.last() - ema13.last()
            val bearNow = lows.last() - ema13.last()
            val bullPrev = highs[highs.lastIndex - 1] - ema13[ema13.lastIndex - 1]
            val bearPrev = lows[lows.lastIndex - 1] - ema13[ema13.lastIndex - 1]
            val emaRising = ema13.last() > ema13[ema13.lastIndex - 1]
            val bbp = bullNow + bearNow
            addOsc(
                "Bull Bear Power",
                String.format(Locale.US, "%+.2f", bbp),
                when {
                    emaRising && bearNow < 0.0 && bearNow > bearPrev -> 1
                    !emaRising && bullNow > 0.0 && bullNow < bullPrev -> -1
                    else -> 0
                }
            )
        }

        // 10. Ultimate Oscillator
        if (candles.size >= 29) {
            val uo = computeUltimateOscillator(candles)
            addOsc(
                "Ultimate Osc",
                String.format(Locale.US, "%.1f", uo),
                when {
                    uo > 70.0 -> 1
                    uo < 30.0 -> -1
                    else -> 0
                }
            )
        }

        val maRows = mutableListOf<IndicatorSignalRow>()
        val maVotes = mutableListOf<Int>()

        fun addMa(name: String, maVal: Double) {
            val v = if (lastPrice > maVal) 1 else if (lastPrice < maVal) -1 else 0
            maVotes += v
            val vote = when {
                v > 0 -> IndicatorVote.BUY
                v < 0 -> IndicatorVote.SELL
                else -> IndicatorVote.NEUTRAL
            }
            maRows += IndicatorSignalRow(name, String.format(Locale.US, "%.2f", maVal), vote)
        }

        val maPeriods = listOf(10, 20, 30, 50, 100, 200)
        for (period in maPeriods) {
            if (closes.size >= period) {
                addMa("EMA ($period)", computeEmaSeries(closes, period).last())
                addMa("SMA ($period)", computeSmaSeries(closes, period).last())
            }
        }
        if (maVotes.isEmpty()) {
            addMa("EMA (5)", computeEmaSeries(closes, 5).last())
        }
        if (candles.size >= 20) {
            val slice = candles.takeLast(20)
            val volSum = slice.sumOf { it.volume.toDouble() }
            if (volSum > 0.0) {
                val vwma = slice.sumOf { it.close * it.volume.toDouble() } / volSum
                addMa("VWMA (20)", vwma)
            }
        }
        if (candles.size >= 26) {
            val slice = candles.takeLast(26)
            val kijun = (slice.maxOf { it.high } + slice.minOf { it.low }) / 2.0
            addMa("Ichimoku Base", kijun)
        }

        val oscAvg = if (oscVotes.isNotEmpty()) oscVotes.average() else 0.0
        val maAvg = if (maVotes.isNotEmpty()) maVotes.average() else 0.0
        val overallRec = ((oscAvg + maAvg) / 2.0).coerceIn(-1.0, 1.0)
        val computedScore = scoreFromRecommendAll(overallRec)
        val finalScore = scannerFallbackScore?.takeIf { candles.size < 15 } ?: computedScore

        return TechnicalIndicatorBreakdown(
            score = finalScore,
            rating = ratingForScore(finalScore),
            oscillatorsSummary = ratingForScore(scoreFromRecommendAll(oscAvg)),
            movingAveragesSummary = ratingForScore(scoreFromRecommendAll(maAvg)),
            oscBuyCount = oscVotes.count { it > 0 },
            oscNeutralCount = oscVotes.count { it == 0 },
            oscSellCount = oscVotes.count { it < 0 },
            maBuyCount = maVotes.count { it > 0 },
            maNeutralCount = maVotes.count { it == 0 },
            maSellCount = maVotes.count { it < 0 },
            oscillators = oscRows,
            movingAverages = maRows
        )
    }
}
