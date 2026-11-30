package com.example.domain.indicator

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.util.MarketHoursUtil
import java.util.Calendar
import kotlin.math.abs

data class IndicatorPairReading(
    val previous: Double?,
    val current: Double
)

object PriceIndicatorCalculator {

    private const val MARKET_OPEN_OFFSET_SEC = MarketHoursUtil.REGULAR_OPEN_SECOND // 09:15 IST
    private const val MARKET_CLOSE_OFFSET_SEC = MarketHoursUtil.REGULAR_CLOSE_SECOND // 15:30 IST
    private const val EQUALITY_EPSILON = 1e-3

    fun computeBarValue(candle: OhlcCandle, source: PriceIndicatorSource): Double = when (source) {
        PriceIndicatorSource.HL2 -> (candle.high + candle.low) / 2.0
        PriceIndicatorSource.HLC3 -> (candle.high + candle.low + candle.close) / 3.0
        PriceIndicatorSource.OHLC4 -> (candle.open + candle.high + candle.low + candle.close) / 4.0
        PriceIndicatorSource.CLOSE -> candle.close
    }

    /**
     * Resolves chronological OHLC candles for the requested timeframe from real stored/hydrated OHLC data.
     * Resamples derived timeframes (15m/30m/1h from 5m, Weekly/Monthly from Daily) on demand so stocks
     * don't retain 7 redundant resampled lists in heap simultaneously.
     */
    fun candlesForTimeframe(
        stock: IntradayStock,
        timeframe: PriceIndicatorTimeframe,
        useIncompleteCandle: Boolean,
        referenceTimeSec: Long = defaultReferenceTimeSec(stock)
    ): List<OhlcCandle> {
        val raw = when {
            stock.candlesByPriceTimeframe[timeframe]?.isNotEmpty() == true ->
                stock.candlesByPriceTimeframe.getValue(timeframe)
            else -> when (timeframe) {
                PriceIndicatorTimeframe.M5 ->
                    stock.candlesByTimeframe[ChartTimeframe.M5].orEmpty()
                PriceIndicatorTimeframe.M15 ->
                    stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5]
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { TechnicalIndicators.resampleIntradayCandles(it, 900L) }
                        ?: stock.candlesByTimeframe[ChartTimeframe.M15].orEmpty()
                PriceIndicatorTimeframe.M30 ->
                    stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5]
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { TechnicalIndicators.resampleIntradayCandles(it, 1800L) }
                        ?: stock.candlesByTimeframe[ChartTimeframe.M30].orEmpty()
                PriceIndicatorTimeframe.H1 ->
                    stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5]
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { TechnicalIndicators.resampleIntradayCandles(it, 3600L) }
                        ?: stock.candlesByTimeframe[ChartTimeframe.H1].orEmpty()
                PriceIndicatorTimeframe.D1 ->
                    stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
                PriceIndicatorTimeframe.W1 -> {
                    val fullDaily = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
                    when {
                        fullDaily != null && fullDaily.isNotEmpty() ->
                            TechnicalIndicators.resampleWeeklyCandles(fullDaily)
                        else -> stock.candlesByTimeframe[ChartTimeframe.W1]
                            ?: stock.candlesByTimeframe[ChartTimeframe.D1]
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { TechnicalIndicators.resampleWeeklyCandles(it) }
                            ?: emptyList()
                    }
                }
                PriceIndicatorTimeframe.MO1 -> {
                    val baseDaily = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
                        ?.takeIf { it.isNotEmpty() }
                        ?: stock.candlesByTimeframe[ChartTimeframe.D1]?.takeIf { it.isNotEmpty() }
                    baseDaily?.let { TechnicalIndicators.resampleMonthlyCandles(it) } ?: emptyList()
                }
            }
        }
        if (raw.isEmpty()) return emptyList()

        val sorted = if (raw.size >= 2 && !isSortedByTime(raw)) raw.sortedBy { it.timestampSec } else raw
        if (useIncompleteCandle) return sorted

        val refSecIntoDay = MarketHoursUtil.istSecondsIntoDay(referenceTimeSec)
        val (refYm, refMonthCompleted) = if (timeframe == PriceIndicatorTimeframe.MO1) {
            val calR = MarketHoursUtil.istCalendar(referenceTimeSec * 1000L)
            val ym = calR.get(Calendar.YEAR) * 12 + calR.get(Calendar.MONTH)
            val isMonthEnd = calR.get(Calendar.DAY_OF_MONTH) == calR.getActualMaximum(Calendar.DAY_OF_MONTH) &&
                refSecIntoDay >= MARKET_CLOSE_OFFSET_SEC
            ym to isMonthEnd
        } else {
            0 to false
        }

        val lastIdx = sorted.lastIndex
        // Since sorted is chronological, check from tail: almost always only the last 0-2 bars can be incomplete.
        var dropCount = 0
        for (i in lastIdx downTo 0) {
            val completed = if (timeframe == PriceIndicatorTimeframe.MO1) {
                val cYm = TechnicalIndicators.istYearMonthIndex(sorted[i].timestampSec)
                cYm < refYm || (cYm == refYm && refMonthCompleted)
            } else {
                isCandleCompleted(sorted[i], timeframe, referenceTimeSec)
            }
            if (completed) break
            dropCount++
        }
        return when {
            dropCount == 0 -> sorted
            dropCount >= sorted.size -> emptyList()
            else -> sorted.subList(0, sorted.size - dropCount)
        }
    }

    /**
     * Computes (previous, current) values for an operand at completed (or live) candles,
     * applying optional previous-period lookback (Current, 1 day ago, or 1 week ago).
     * When period > 1, calculates an N-period rolling simple average ending at the target bar
     * and strictly requires sufficient real OHLC history.
     */
    fun computeReading(
        stock: IntradayStock,
        operand: PriceIndicatorOperand,
        useIncompleteCandle: Boolean,
        referenceTimeSec: Long = defaultReferenceTimeSec(stock),
        precomputedCandles: List<OhlcCandle>? = null
    ): IndicatorPairReading? {
        val candles = precomputedCandles ?: candlesForTimeframe(
            stock = stock,
            timeframe = operand.timeframe,
            useIncompleteCandle = useIncompleteCandle,
            referenceTimeSec = referenceTimeSec
        )
        val period = operand.period.coerceAtLeast(1)
        if (candles.size < period) {
            // Live daily snapshot fallback: when deep Yahoo OHLC history hasn't been hydrated
            // for all 5,400+ NSE/BSE stocks yet, evaluate 1-period Daily readings directly from
            // genuine live TradingView OHLCV quotes so users never get false 0/5463 counts.
            if (period == 1 && operand.timeframe == PriceIndicatorTimeframe.D1 && stock.lastPrice > 0.0) {
                val high = stock.dayHigh.takeIf { it > 0.0 } ?: stock.lastPrice
                val low = stock.dayLow.takeIf { it > 0.0 } ?: stock.lastPrice
                val open = stock.openPrice.takeIf { it > 0.0 } ?: stock.lastPrice
                val liveBar = OhlcCandle(
                    timestampSec = referenceTimeSec,
                    open = open,
                    high = high,
                    low = low,
                    close = stock.lastPrice,
                    volume = stock.volume
                )
                return when (operand.lookback) {
                    PriceIndicatorLookback.CURRENT -> IndicatorPairReading(
                        previous = stock.previousClose.takeIf { it > 0.0 },
                        current = computeBarValue(liveBar, operand.source)
                    )
                    PriceIndicatorLookback.ONE_DAY_AGO -> {
                        if (operand.source == PriceIndicatorSource.CLOSE && stock.previousClose > 0.0) {
                            IndicatorPairReading(previous = null, current = stock.previousClose)
                        } else null
                    }
                    PriceIndicatorLookback.ONE_WEEK_AGO -> null
                }
            }
            return null
        }

        val targetIdx = resolveLookbackIndex(
            candles = candles,
            timeframe = operand.timeframe,
            lookback = operand.lookback,
            anchorIdx = candles.lastIndex
        ) ?: return null
        if (targetIdx < period - 1) return null

        val prevAnchor = candles.lastIndex - 1
        val prevTargetIdx = if (prevAnchor >= 0) {
            resolveLookbackIndex(
                candles = candles,
                timeframe = operand.timeframe,
                lookback = operand.lookback,
                anchorIdx = prevAnchor
            )?.takeIf { it >= period - 1 }
        } else {
            null
        }

        if (period == 1) {
            val currentVal = computeBarValue(candles[targetIdx], operand.source)
            val prevVal = prevTargetIdx?.let { computeBarValue(candles[it], operand.source) }
            return IndicatorPairReading(previous = prevVal, current = currentVal)
        }

        var sumCurr = 0.0
        for (i in (targetIdx - period + 1)..targetIdx) {
            sumCurr += computeBarValue(candles[i], operand.source)
        }
        val currentVal = sumCurr / period
        val previousVal = prevTargetIdx?.let { pIdx ->
            var sumPrev = 0.0
            for (i in (pIdx - period + 1)..pIdx) {
                sumPrev += computeBarValue(candles[i], operand.source)
            }
            sumPrev / period
        }
        return IndicatorPairReading(previous = previousVal, current = currentVal)
    }

    fun resolveLookbackIndex(
        candles: List<OhlcCandle>,
        timeframe: PriceIndicatorTimeframe,
        lookback: PriceIndicatorLookback,
        anchorIdx: Int = candles.lastIndex
    ): Int? {
        if (candles.isEmpty() || anchorIdx !in candles.indices) return null
        return when (lookback) {
            PriceIndicatorLookback.CURRENT -> anchorIdx
            PriceIndicatorLookback.ONE_DAY_AGO -> when (timeframe) {
                PriceIndicatorTimeframe.D1,
                PriceIndicatorTimeframe.W1,
                PriceIndicatorTimeframe.MO1 -> (anchorIdx - 1).takeIf { it >= 0 }
                PriceIndicatorTimeframe.M5,
                PriceIndicatorTimeframe.M15,
                PriceIndicatorTimeframe.M30,
                PriceIndicatorTimeframe.H1 -> findIntradayLookbackIndex(candles, anchorIdx, daysBack = 1L)
            }
            PriceIndicatorLookback.ONE_WEEK_AGO -> when (timeframe) {
                PriceIndicatorTimeframe.D1 -> findDailyLookbackIndexByDays(candles, anchorIdx, daysBack = 7L)
                PriceIndicatorTimeframe.M5,
                PriceIndicatorTimeframe.M15,
                PriceIndicatorTimeframe.M30,
                PriceIndicatorTimeframe.H1 -> findIntradayLookbackIndex(candles, anchorIdx, daysBack = 7L)
                PriceIndicatorTimeframe.W1,
                PriceIndicatorTimeframe.MO1 -> (anchorIdx - 1).takeIf { it >= 0 }
            }
        }
    }

    private fun findDailyLookbackIndexByDays(
        candles: List<OhlcCandle>,
        anchorIdx: Int,
        daysBack: Long
    ): Int? {
        val anchorIstDay = MarketHoursUtil.istEpochDay(candles[anchorIdx].timestampSec)
        val targetIstDay = anchorIstDay - daysBack
        for (i in (anchorIdx - 1) downTo 0) {
            val cIstDay = MarketHoursUtil.istEpochDay(candles[i].timestampSec)
            if (cIstDay <= targetIstDay) {
                return i
            }
        }
        return null
    }

    private fun findIntradayLookbackIndex(
        candles: List<OhlcCandle>,
        anchorIdx: Int,
        daysBack: Long
    ): Int? {
        val anchorTs = candles[anchorIdx].timestampSec
        val anchorIstDay = MarketHoursUtil.istEpochDay(anchorTs)
        val anchorSecIntoDay = MarketHoursUtil.istSecondsIntoDay(anchorTs)
        val maxAllowedDay = anchorIstDay - daysBack

        var matchedDay = Long.MIN_VALUE
        var bestIdx = -1
        var bestTimeDiff = Long.MAX_VALUE

        for (i in (anchorIdx - 1) downTo 0) {
            val cTs = candles[i].timestampSec
            val cDay = MarketHoursUtil.istEpochDay(cTs)
            if (cDay > maxAllowedDay) continue
            if (matchedDay == Long.MIN_VALUE) {
                matchedDay = cDay
            } else if (cDay < matchedDay) {
                break
            }
            val diff = abs(MarketHoursUtil.istSecondsIntoDay(cTs) - anchorSecIntoDay)
            if (diff < bestTimeDiff) {
                bestTimeDiff = diff
                bestIdx = i
            }
        }
        return bestIdx.takeIf { it >= 0 }
    }

    fun evaluateRule(
        stock: IntradayStock,
        rule: PriceIndicatorConditionRule,
        defaultUseIncomplete: Boolean,
        referenceTimeSec: Long = defaultReferenceTimeSec(stock)
    ): Boolean {
        val useIncomplete = rule.useIncompleteCandle ?: defaultUseIncomplete
        val leftCandles = candlesForTimeframe(
            stock = stock,
            timeframe = rule.left.timeframe,
            useIncompleteCandle = useIncomplete,
            referenceTimeSec = referenceTimeSec
        )
        val rightCandles = if (rule.right.timeframe == rule.left.timeframe) {
            leftCandles
        } else {
            candlesForTimeframe(
                stock = stock,
                timeframe = rule.right.timeframe,
                useIncompleteCandle = useIncomplete,
                referenceTimeSec = referenceTimeSec
            )
        }

        val left = computeReading(stock, rule.left, useIncomplete, referenceTimeSec, leftCandles) ?: return false
        val right = computeReading(stock, rule.right, useIncomplete, referenceTimeSec, rightCandles) ?: return false

        return when (rule.operator) {
            PriceComparisonOperator.GREATER_THAN -> left.current > right.current
            PriceComparisonOperator.LESS_THAN -> left.current < right.current
            PriceComparisonOperator.EQUAL_TO -> abs(left.current - right.current) <= EQUALITY_EPSILON
            PriceComparisonOperator.CROSSES_ABOVE -> {
                val lp = left.previous ?: return false
                val rp = right.previous ?: return false
                lp <= rp && left.current > right.current
            }
            PriceComparisonOperator.CROSSES_BELOW -> {
                val lp = left.previous ?: return false
                val rp = right.previous ?: return false
                lp >= rp && left.current < right.current
            }
        }
    }

    fun isCandleCompleted(
        candle: OhlcCandle,
        timeframe: PriceIndicatorTimeframe,
        referenceTimeSec: Long
    ): Boolean {
        val candleDay = MarketHoursUtil.istEpochDay(candle.timestampSec)
        val candleSecIntoDay = MarketHoursUtil.istSecondsIntoDay(candle.timestampSec)
        val refDay = MarketHoursUtil.istEpochDay(referenceTimeSec)
        val refSecIntoDay = MarketHoursUtil.istSecondsIntoDay(referenceTimeSec)

        return when (timeframe) {
            PriceIndicatorTimeframe.M5,
            PriceIndicatorTimeframe.M15,
            PriceIndicatorTimeframe.M30,
            PriceIndicatorTimeframe.H1 -> {
                when {
                    candleDay < refDay -> true
                    candleDay > refDay -> false
                    else -> {
                        if (refSecIntoDay >= MARKET_CLOSE_OFFSET_SEC) {
                            true
                        } else {
                            val candleBucket = ((candleSecIntoDay - MARKET_OPEN_OFFSET_SEC).coerceAtLeast(0L)) / timeframe.bucketSeconds
                            val refBucket = ((refSecIntoDay - MARKET_OPEN_OFFSET_SEC).coerceAtLeast(0L)) / timeframe.bucketSeconds
                            candleBucket < refBucket
                        }
                    }
                }
            }
            PriceIndicatorTimeframe.D1 -> {
                when {
                    candleDay < refDay -> true
                    candleDay > refDay -> false
                    else -> refSecIntoDay >= MARKET_CLOSE_OFFSET_SEC
                }
            }
            PriceIndicatorTimeframe.W1 -> {
                MarketHoursUtil.isIstWeekCompleted(candle.timestampSec, referenceTimeSec)
            }
            PriceIndicatorTimeframe.MO1 -> {
                val calR = MarketHoursUtil.istCalendar(referenceTimeSec * 1000L)
                val cYm = TechnicalIndicators.istYearMonthIndex(candle.timestampSec)
                val rYm = calR.get(Calendar.YEAR) * 12 + calR.get(Calendar.MONTH)
                when {
                    cYm < rYm -> true
                    cYm > rYm -> false
                    else -> {
                        val lastDom = calR.getActualMaximum(Calendar.DAY_OF_MONTH)
                        val dom = calR.get(Calendar.DAY_OF_MONTH)
                        dom == lastDom && refSecIntoDay >= MARKET_CLOSE_OFFSET_SEC
                    }
                }
            }
        }
    }

    private fun defaultReferenceTimeSec(stock: IntradayStock): Long {
        return if (stock.lastUpdatedMillis > 0L) {
            stock.lastUpdatedMillis / 1000L
        } else {
            System.currentTimeMillis() / 1000L
        }
    }

    private fun isSortedByTime(candles: List<OhlcCandle>): Boolean {
        for (i in 1 until candles.size) {
            if (candles[i].timestampSec < candles[i - 1].timestampSec) return false
        }
        return true
    }
}
