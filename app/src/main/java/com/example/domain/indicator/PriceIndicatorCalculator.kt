package com.example.domain.indicator

import com.example.data.repository.QuoteHub
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorRangeMode
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.util.MarketHoursUtil
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class IndicatorPairReading(
    val previous: Double?,
    val current: Double
)

object PriceIndicatorCalculator {

    private const val MARKET_OPEN_OFFSET_SEC = MarketHoursUtil.REGULAR_OPEN_SECOND // 09:15 IST
    private const val MARKET_CLOSE_OFFSET_SEC = MarketHoursUtil.REGULAR_CLOSE_SECOND // 15:30 IST
    private const val EQUALITY_EPSILON = 1e-3
    private const val RELATIVE_EPSILON = 1e-9
    private const val MAX_SERIES_CACHE_ENTRIES = 3_000

    private val seriesCache = ConcurrentHashMap<String, CachedTimeframeSeries>(512)

    fun clearCache() {
        seriesCache.clear()
    }

    private class CachedTimeframeSeries(
        val n: Int,
        val timeframe: PriceIndicatorTimeframe,
        val opens: DoubleArray,
        val highs: DoubleArray,
        val lows: DoubleArray,
        val closes: DoubleArray,
        val volumes: LongArray,
        val timestamps: LongArray,
        val seedPrevDayHigh: Double,
        val seedPrevDayLow: Double,
        val seedPrevDayClose: Double
    ) {
        private val computed = AtomicReferenceArray<DoubleArray?>(PriceIndicatorSource.entries.size)

        fun seriesFor(source: PriceIndicatorSource): DoubleArray {
            val idx = source.ordinal
            computed.get(idx)?.let { return it }
            val result = when (source) {
                PriceIndicatorSource.OPEN -> opens
                PriceIndicatorSource.HIGH -> highs
                PriceIndicatorSource.LOW -> lows
                PriceIndicatorSource.CLOSE -> closes
                PriceIndicatorSource.HL2 -> DoubleArray(n) { i -> (highs[i] + lows[i]) * 0.5 }
                PriceIndicatorSource.HLC3 -> DoubleArray(n) { i -> (highs[i] + lows[i] + closes[i]) / 3.0 }
                PriceIndicatorSource.OHLC4 -> DoubleArray(n) { i -> (opens[i] + highs[i] + lows[i] + closes[i]) * 0.25 }
                PriceIndicatorSource.UPPER_BB -> computeBollingerBandSeries(closes, period = 20, multiplier = 2.0, upper = true)
                PriceIndicatorSource.LOWER_BB -> computeBollingerBandSeries(closes, period = 20, multiplier = 2.0, upper = false)
                PriceIndicatorSource.SUPERTREND -> computeSupertrendSeries(highs, lows, closes, period = 10, multiplier = 3.0)
                PriceIndicatorSource.ICHIMOKU_CLOUD_TOP -> computeIchimokuCloudSeries(highs, lows, top = true)
                PriceIndicatorSource.ICHIMOKU_CLOUD_BOTTOM -> computeIchimokuCloudSeries(highs, lows, top = false)
                PriceIndicatorSource.ICHIMOKU_BASE_LINE -> computeKijunSeries(highs, lows, period = 26)
                PriceIndicatorSource.VWAP -> computeVwapSeriesPrimitive(highs, lows, closes, volumes, timestamps)
                PriceIndicatorSource.PIVOT_R1 -> computePivotSeriesPrimitive(
                    highs, lows, closes, timestamps, timeframe, isR1 = true,
                    seedPrevDayHigh, seedPrevDayLow, seedPrevDayClose
                )
                PriceIndicatorSource.PIVOT_S1 -> computePivotSeriesPrimitive(
                    highs, lows, closes, timestamps, timeframe, isR1 = false,
                    seedPrevDayHigh, seedPrevDayLow, seedPrevDayClose
                )
                PriceIndicatorSource.MIDDLE_BB -> computeSmaSeries(closes, period = 20)
                PriceIndicatorSource.ICHIMOKU_TENKAN -> computeKijunSeries(highs, lows, period = 9)
                PriceIndicatorSource.VOLUME -> DoubleArray(n) { i -> volumes[i].toDouble() }
                PriceIndicatorSource.RSI -> {
                    val rsi = TechnicalIndicators.computeRsiSeries(closes.toList(), period = 14)
                    DoubleArray(n) { i -> rsi.getOrNull(i) ?: Double.NaN }
                }
                PriceIndicatorSource.MACD -> {
                    val macd = TechnicalIndicators.computeMacdSeries(closes.toList())
                    DoubleArray(n) { i -> macd.macdLine.getOrNull(i) ?: Double.NaN }
                }
                // SMA/EMA are parameterized by operand.period and resolved in computeReading();
                // SINGLE and score/VG-MTF/global fields are resolved directly before series lookup.
                PriceIndicatorSource.SMA,
                PriceIndicatorSource.EMA,
                PriceIndicatorSource.SINGLE,
                PriceIndicatorSource.SCORE_TS,
                PriceIndicatorSource.SCORE_FS,
                PriceIndicatorSource.SCORE_RS,
                PriceIndicatorSource.SCORE_SS,
                PriceIndicatorSource.SCORE_MS,
                PriceIndicatorSource.SCORE_MAS,
                PriceIndicatorSource.SCORE_TOT,
                PriceIndicatorSource.VG_MTF,
                PriceIndicatorSource.F_PCT,
                PriceIndicatorSource.CHANGE_PCT,
                PriceIndicatorSource.DOWN_52W_HIGH,
                PriceIndicatorSource.UP_52W_LOW,
                PriceIndicatorSource.RETURN_1D,
                PriceIndicatorSource.RETURN_1W,
                PriceIndicatorSource.RETURN_1M,
                PriceIndicatorSource.RETURN_3M,
                PriceIndicatorSource.RETURN_6M,
                PriceIndicatorSource.RETURN_1Y,
                PriceIndicatorSource.RETURN_3Y,
                PriceIndicatorSource.RETURN_5Y,
                PriceIndicatorSource.MARKET_CAP,
                PriceIndicatorSource.PE_RATIO,
                PriceIndicatorSource.OPM_PCT,
                PriceIndicatorSource.NPM_PCT,
                PriceIndicatorSource.EBITDA_PCT -> closes
            }
            computed.compareAndSet(idx, null, result)
            return computed.get(idx) ?: result
        }
    }

    fun computeBarValue(candle: OhlcCandle, source: PriceIndicatorSource): Double = when (source) {
        PriceIndicatorSource.CLOSE, PriceIndicatorSource.SINGLE -> candle.close
        PriceIndicatorSource.OPEN -> candle.open
        PriceIndicatorSource.HIGH -> candle.high
        PriceIndicatorSource.LOW -> candle.low
        PriceIndicatorSource.VOLUME -> candle.volume.toDouble()
        PriceIndicatorSource.HL2 -> (candle.high + candle.low) / 2.0
        PriceIndicatorSource.HLC3 -> (candle.high + candle.low + candle.close) / 3.0
        PriceIndicatorSource.OHLC4 -> (candle.open + candle.high + candle.low + candle.close) / 4.0
        else -> Double.NaN
    }

    /**
     * Resolves chronological OHLC candles for the requested timeframe from real stored/hydrated OHLC data.
     * Resamples derived timeframes (10m/15m/30m/1h from 5m, Weekly/Monthly from Daily) on demand so stocks
     * don't retain redundant resampled lists in heap simultaneously.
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
                PriceIndicatorTimeframe.M1 ->
                    stock.candlesByTimeframe[ChartTimeframe.M1].orEmpty()
                PriceIndicatorTimeframe.M5 ->
                    stock.candlesByTimeframe[ChartTimeframe.M5].orEmpty()
                PriceIndicatorTimeframe.M10 ->
                    stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5]
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { TechnicalIndicators.resampleIntradayCandles(it, 600L) }
                        ?: stock.candlesByTimeframe[ChartTimeframe.M10]
                        ?: stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M1]
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { TechnicalIndicators.resampleIntradayCandles(it, 600L) }
                        ?: stock.candlesByTimeframe[ChartTimeframe.M1]
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { TechnicalIndicators.resampleIntradayCandles(it, 600L) }
                        ?: emptyList()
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
                    val priceDaily = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1].orEmpty()
                    val chartDaily = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
                    val bestDaily = if (priceDaily.size >= chartDaily.size) priceDaily else chartDaily
                    when {
                        bestDaily.isNotEmpty() ->
                            TechnicalIndicators.resampleWeeklyCandles(bestDaily)
                        else -> stock.candlesByTimeframe[ChartTimeframe.W1].orEmpty()
                    }
                }
                PriceIndicatorTimeframe.MO1 -> {
                    val priceDaily = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1].orEmpty()
                    val chartDaily = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
                    val bestDaily = if (priceDaily.size >= chartDaily.size) priceDaily else chartDaily
                    if (bestDaily.isNotEmpty()) {
                        TechnicalIndicators.resampleMonthlyCandles(bestDaily)
                    } else {
                        emptyList()
                    }
                }
            }
        }
        if (raw.isEmpty()) return emptyList()

        val sorted = if (raw.size >= 2 && !isSortedByTime(raw)) raw.sortedBy { it.timestampSec } else raw
        if (useIncompleteCandle) {
            // Overlay live QuoteHub LTP (or stock.lastPrice) onto the forming candle so Live Candle (LTP)
            // mode reacts in real time for intraday and breakout alerts.
            val liveLtp = QuoteHub.resolveLiveSnapshot(QuoteHub.sharedLiveQuotes.value, stock.metadata.symbol)
                ?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            if (liveLtp != null && sorted.isNotEmpty()) {
                val last = sorted.last()
                if (abs(last.close - liveLtp) > 1e-6 || liveLtp > last.high || liveLtp < last.low) {
                    val patched = last.copy(
                        close = liveLtp,
                        high = max(last.high, liveLtp),
                        low = min(last.low, liveLtp)
                    )
                    val out = ArrayList<OhlcCandle>(sorted.size)
                    out.addAll(sorted.subList(0, sorted.lastIndex))
                    out.add(patched)
                    return out
                }
            }
            return sorted
        }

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
     * supporting:
     * - Arbitrary `N Candles Ago` offsets (`candleOffset` = 0 for Current, 1..500 for N ago),
     *   plus legacy `1 day ago` / `1 week ago` lookbacks.
     * - Single candle/indicator values or Rolling Range `Max(N)` / `Min(N)` over any OHLC/indicator series.
     */
    fun computeReading(
        stock: IntradayStock,
        operand: PriceIndicatorOperand,
        useIncompleteCandle: Boolean,
        referenceTimeSec: Long = defaultReferenceTimeSec(stock),
        precomputedCandles: List<OhlcCandle>? = null
    ): IndicatorPairReading? {
        // Constant numeric Single operand (0 network calls, no candles required)
        if (operand.source == PriceIndicatorSource.SINGLE && operand.constantValue != null && operand.constantValue.isFinite()) {
            return IndicatorPairReading(previous = operand.constantValue, current = operand.constantValue)
        }
        // Cached UnifiedScoreEngine, VG-MTF, returns, 52W & fundamental fields (0 network calls)
        if (operand.source.isScoreOrGlobal) {
            val cachedScore: Double? = when (operand.source) {
                PriceIndicatorSource.VG_MTF -> {
                    val vgTf = when (operand.timeframe) {
                        PriceIndicatorTimeframe.M1 -> com.example.data.repository.VgTimeframe.M1
                        PriceIndicatorTimeframe.M5 -> com.example.data.repository.VgTimeframe.M5
                        PriceIndicatorTimeframe.M10 -> com.example.data.repository.VgTimeframe.M10
                        PriceIndicatorTimeframe.M15 -> com.example.data.repository.VgTimeframe.M15
                        PriceIndicatorTimeframe.M30 -> com.example.data.repository.VgTimeframe.M30
                        PriceIndicatorTimeframe.H1 -> com.example.data.repository.VgTimeframe.H1
                        PriceIndicatorTimeframe.W1, PriceIndicatorTimeframe.MO1 -> com.example.data.repository.VgTimeframe.W1
                        PriceIndicatorTimeframe.D1 -> com.example.data.repository.VgTimeframe.D1
                    }
                    com.example.data.repository.UnifiedVolumeGainerEngine.getScore(stock.metadata.symbol, vgTf)?.toDouble()
                }
                PriceIndicatorSource.CHANGE_PCT -> stock.changePercent.takeIf { it.isFinite() }
                PriceIndicatorSource.DOWN_52W_HIGH -> {
                    if (stock.week52High > 0.0 && stock.lastPrice > 0.0) {
                        ((stock.week52High - stock.lastPrice) / stock.week52High) * 100.0
                    } else {
                        abs(stock.downFrom52WHighPercent).takeIf { it.isFinite() }
                    }
                }
                PriceIndicatorSource.UP_52W_LOW -> {
                    if (stock.week52Low > 0.0 && stock.lastPrice > 0.0) {
                        ((stock.lastPrice - stock.week52Low) / stock.week52Low) * 100.0
                    } else {
                        stock.upFrom52WLowPercent.takeIf { it.isFinite() }
                    }
                }
                PriceIndicatorSource.RETURN_1D -> stock.returnSummary.return1D ?: stock.changePercent.takeIf { it.isFinite() }
                PriceIndicatorSource.RETURN_1W -> stock.returnSummary.return1W
                PriceIndicatorSource.RETURN_1M -> stock.returnSummary.return1M
                PriceIndicatorSource.RETURN_3M -> stock.returnSummary.return3M
                PriceIndicatorSource.RETURN_6M -> stock.returnSummary.return6M
                PriceIndicatorSource.RETURN_1Y -> stock.returnSummary.return1Y
                PriceIndicatorSource.RETURN_3Y -> stock.returnSummary.return3Y
                PriceIndicatorSource.RETURN_5Y -> stock.returnSummary.return5Y
                PriceIndicatorSource.MARKET_CAP -> stock.metadata.marketCapCr.takeIf { it > 0L }?.toDouble()
                PriceIndicatorSource.PE_RATIO -> stock.fundamentalSummary.metrics.peRatio.takeIf { it.isFinite() && it > 0.0 }
                PriceIndicatorSource.OPM_PCT -> stock.marginSummary.opmPct
                PriceIndicatorSource.NPM_PCT -> stock.marginSummary.npmPct
                PriceIndicatorSource.EBITDA_PCT -> stock.marginSummary.ebitdaMarginPct
                else -> {
                    val u = UnifiedScoreEngine.getCached(stock.metadata.symbol)
                    when (operand.source) {
                        PriceIndicatorSource.SCORE_TS -> (u?.tsScore ?: stock.technicals.technicalScore).toDouble()
                        PriceIndicatorSource.SCORE_FS -> (u?.fsScore ?: stock.fundamentalSummary.fundamentalScore).toDouble()
                        PriceIndicatorSource.SCORE_RS -> u?.rsScore?.toDouble()
                        PriceIndicatorSource.SCORE_SS -> u?.ssScore?.toDouble()
                        PriceIndicatorSource.SCORE_MS -> u?.msScore?.toDouble()
                        PriceIndicatorSource.SCORE_MAS -> u?.masScore?.toDouble()
                        PriceIndicatorSource.SCORE_TOT -> u?.totalScore?.toDouble()
                        PriceIndicatorSource.F_PCT -> u?.ssSummary?.pdfQoqPct ?: stock.shareholdingPdf?.qoqChangePct
                        else -> null
                    }
                }
            }
            return cachedScore?.takeIf { it.isFinite() }?.let { IndicatorPairReading(previous = it, current = it) }
        }
        val candles = precomputedCandles ?: candlesForTimeframe(
            stock = stock,
            timeframe = operand.timeframe,
            useIncompleteCandle = useIncompleteCandle,
            referenceTimeSec = referenceTimeSec
        )
        val period = operand.period.coerceAtLeast(1)
        val minRequired = when (operand.rangeMode) {
            PriceIndicatorRangeMode.SINGLE -> period
            PriceIndicatorRangeMode.MAX_N, PriceIndicatorRangeMode.MIN_N -> operand.rangeLength.coerceIn(1, 500)
        }
        if (candles.size < minRequired) {
            // Live daily snapshot fallback: when deep Yahoo OHLC history hasn't been hydrated
            // for all 5,400+ NSE/BSE stocks yet, evaluate 1-period Daily price readings directly from
            // genuine live TradingView OHLCV quotes.
            if (operand.rangeMode == PriceIndicatorRangeMode.SINGLE &&
                period == 1 &&
                operand.source.isPriceOhlc &&
                operand.timeframe == PriceIndicatorTimeframe.D1 &&
                stock.lastPrice > 0.0
            ) {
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
                val explicitOffset = operand.effectiveCandleOffset()
                return when {
                    explicitOffset == 0 -> IndicatorPairReading(
                        previous = if (operand.source == PriceIndicatorSource.CLOSE) {
                            stock.previousClose.takeIf { it > 0.0 }
                        } else null,
                        current = computeBarValue(liveBar, operand.source)
                    )
                    explicitOffset == 1 || (explicitOffset == null && operand.lookback == PriceIndicatorLookback.ONE_DAY_AGO) -> {
                        if (operand.source == PriceIndicatorSource.CLOSE && stock.previousClose > 0.0) {
                            IndicatorPairReading(previous = null, current = stock.previousClose)
                        } else null
                    }
                    else -> null
                }
            }
            return null
        }

        val bundle = getOrComputeBundle(stock, operand.timeframe, candles)
        val series = when (operand.source) {
            PriceIndicatorSource.SMA -> computeSmaSeries(bundle.closes, period.coerceIn(1, 500))
            PriceIndicatorSource.EMA -> computeEmaSeries(bundle.closes, period.coerceIn(1, 500))
            else -> bundle.seriesFor(operand.source)
        }
        val evalOperand = if (operand.source.usesPeriod) operand.copy(period = 1) else operand

        val currentVal = evaluateSeriesAtAnchor(
            candles = candles,
            series = series,
            operand = evalOperand,
            anchorIdx = candles.lastIndex
        ) ?: return null

        val previousVal = if (candles.lastIndex - 1 >= 0) {
            evaluateSeriesAtAnchor(
                candles = candles,
                series = series,
                operand = evalOperand,
                anchorIdx = candles.lastIndex - 1
            )
        } else null

        return IndicatorPairReading(previous = previousVal, current = currentVal)
    }

    private fun evaluateSeriesAtAnchor(
        candles: List<OhlcCandle>,
        series: DoubleArray,
        operand: PriceIndicatorOperand,
        anchorIdx: Int
    ): Double? {
        if (anchorIdx !in candles.indices) return null
        val offset = operand.effectiveCandleOffset()
        val targetIdx = if (offset != null) {
            anchorIdx - offset
        } else {
            resolveLookbackIndex(
                candles = candles,
                timeframe = operand.timeframe,
                lookback = operand.lookback,
                anchorIdx = anchorIdx
            ) ?: return null
        }
        if (targetIdx !in series.indices) return null

        return when (operand.rangeMode) {
            PriceIndicatorRangeMode.SINGLE -> {
                val period = operand.period.coerceAtLeast(1)
                if (period == 1) {
                    series[targetIdx].takeIf { it.isFinite() }
                } else {
                    if (targetIdx < period - 1) return null
                    var sum = 0.0
                    for (i in (targetIdx - period + 1)..targetIdx) {
                        val v = series[i]
                        if (!v.isFinite()) return null
                        sum += v
                    }
                    sum / period
                }
            }
            PriceIndicatorRangeMode.MAX_N -> {
                val len = operand.rangeLength.coerceIn(1, 500)
                if (targetIdx < len - 1) return null
                var maxVal = Double.NEGATIVE_INFINITY
                for (i in (targetIdx - len + 1)..targetIdx) {
                    val v = series[i]
                    if (!v.isFinite()) return null
                    if (v > maxVal) maxVal = v
                }
                if (maxVal.isFinite()) maxVal else null
            }
            PriceIndicatorRangeMode.MIN_N -> {
                val len = operand.rangeLength.coerceIn(1, 500)
                if (targetIdx < len - 1) return null
                var minVal = Double.POSITIVE_INFINITY
                for (i in (targetIdx - len + 1)..targetIdx) {
                    val v = series[i]
                    if (!v.isFinite()) return null
                    if (v < minVal) minVal = v
                }
                if (minVal.isFinite()) minVal else null
            }
        }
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
                PriceIndicatorTimeframe.M1,
                PriceIndicatorTimeframe.M5,
                PriceIndicatorTimeframe.M10,
                PriceIndicatorTimeframe.M15,
                PriceIndicatorTimeframe.M30,
                PriceIndicatorTimeframe.H1 -> findIntradayLookbackIndex(candles, anchorIdx, daysBack = 1L)
            }
            PriceIndicatorLookback.ONE_WEEK_AGO -> when (timeframe) {
                PriceIndicatorTimeframe.D1 -> findDailyLookbackIndexByDays(candles, anchorIdx, daysBack = 7L)
                PriceIndicatorTimeframe.M1,
                PriceIndicatorTimeframe.M5,
                PriceIndicatorTimeframe.M10,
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
        val right = if (rule.operator == PriceComparisonOperator.MAX || rule.operator == PriceComparisonOperator.MIN) {
            val rangeOp = if (rule.right.rangeMode == PriceIndicatorRangeMode.SINGLE) {
                rule.right.copy(
                    rangeMode = if (rule.operator == PriceComparisonOperator.MAX) PriceIndicatorRangeMode.MAX_N else PriceIndicatorRangeMode.MIN_N,
                    rangeLength = rule.right.rangeLength.coerceIn(2, 500)
                )
            } else rule.right
            computeReading(stock, rangeOp, useIncomplete, referenceTimeSec, rightCandles) ?: return false
        } else {
            computeReading(stock, rule.right, useIncomplete, referenceTimeSec, rightCandles) ?: return false
        }

        return when (rule.operator) {
            PriceComparisonOperator.GREATER_THAN -> left.current > right.current
            PriceComparisonOperator.LESS_THAN -> left.current < right.current
            PriceComparisonOperator.GREATER_THAN_OR_EQUAL -> left.current >= right.current - RELATIVE_EPSILON
            PriceComparisonOperator.LESS_THAN_OR_EQUAL -> left.current <= right.current + RELATIVE_EPSILON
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
            PriceComparisonOperator.MAX -> left.current >= right.current - RELATIVE_EPSILON
            PriceComparisonOperator.MIN -> left.current <= right.current + RELATIVE_EPSILON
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
            PriceIndicatorTimeframe.M1,
            PriceIndicatorTimeframe.M5,
            PriceIndicatorTimeframe.M10,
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

    private fun getOrComputeBundle(
        stock: IntradayStock,
        timeframe: PriceIndicatorTimeframe,
        candles: List<OhlcCandle>
    ): CachedTimeframeSeries {
        val n = candles.size
        val first = candles[0]
        val last = candles[n - 1]
        var seedH = Double.NaN
        var seedL = Double.NaN
        var seedC = Double.NaN
        if (timeframe.isIntraday) {
            val firstDay = MarketHoursUtil.istEpochDay(first.timestampSec)
            val dailyList = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1]
                ?: stock.candlesByTimeframe[ChartTimeframe.D1]
            if (!dailyList.isNullOrEmpty()) {
                for (i in dailyList.lastIndex downTo 0) {
                    val dBar = dailyList[i]
                    if (MarketHoursUtil.istEpochDay(dBar.timestampSec) < firstDay &&
                        dBar.high > 0.0 && dBar.low > 0.0 && dBar.close > 0.0
                    ) {
                        seedH = dBar.high
                        seedL = dBar.low
                        seedC = dBar.close
                        break
                    }
                }
            }
        }
        val seedKey = if (seedC.isFinite()) (seedC * 100.0).roundToLong() else 0L
        val sym = stock.metadata.symbol
        val cacheKey = if (sym.isNotBlank()) {
            "$sym|${timeframe.name}|$n|${first.timestampSec}|${last.timestampSec}|${(last.close * 100.0).roundToLong()}|${(last.high * 100.0).roundToLong()}|${(last.low * 100.0).roundToLong()}|${last.volume}|$seedKey"
        } else null

        if (cacheKey != null) {
            seriesCache[cacheKey]?.let { return it }
        }

        val opens = DoubleArray(n)
        val highs = DoubleArray(n)
        val lows = DoubleArray(n)
        val closes = DoubleArray(n)
        val volumes = LongArray(n)
        val timestamps = LongArray(n)
        for (i in 0 until n) {
            val c = candles[i]
            opens[i] = c.open
            highs[i] = c.high
            lows[i] = c.low
            closes[i] = c.close
            volumes[i] = c.volume
            timestamps[i] = c.timestampSec
        }

        val bundle = CachedTimeframeSeries(
            n = n,
            timeframe = timeframe,
            opens = opens,
            highs = highs,
            lows = lows,
            closes = closes,
            volumes = volumes,
            timestamps = timestamps,
            seedPrevDayHigh = seedH,
            seedPrevDayLow = seedL,
            seedPrevDayClose = seedC
        )
        if (cacheKey != null) {
            if (seriesCache.size >= MAX_SERIES_CACHE_ENTRIES) {
                seriesCache.clear()
            }
            seriesCache[cacheKey] = bundle
        }
        return bundle
    }

    // ==================== PRIMITIVE INDICATOR SERIES MATH ====================

    private fun computeBollingerBandSeries(
        closes: DoubleArray,
        period: Int = 20,
        multiplier: Double = 2.0,
        upper: Boolean
    ): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (n < period || period <= 0) return out
        val pDouble = period.toDouble()
        for (i in (period - 1) until n) {
            var sum = 0.0
            val start = i - period + 1
            for (j in start..i) sum += closes[j]
            val mean = sum / pDouble
            var sqDiff = 0.0
            for (j in start..i) {
                val d = closes[j] - mean
                sqDiff += d * d
            }
            val stdDev = sqrt(sqDiff / pDouble)
            out[i] = if (upper) mean + multiplier * stdDev else mean - multiplier * stdDev
        }
        return out
    }

    private fun computeSmaSeries(closes: DoubleArray, period: Int): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (period <= 0 || n < period) return out
        var sum = 0.0
        for (i in 0 until period) sum += closes[i]
        out[period - 1] = sum / period.toDouble()
        for (i in period until n) {
            sum += closes[i] - closes[i - period]
            out[i] = sum / period.toDouble()
        }
        return out
    }

    private fun computeEmaSeries(closes: DoubleArray, period: Int): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (period <= 0 || n < period) return out
        var seed = 0.0
        for (i in 0 until period) seed += closes[i]
        var ema = seed / period.toDouble()
        out[period - 1] = ema
        val k = 2.0 / (period + 1.0)
        for (i in period until n) {
            ema = closes[i] * k + ema * (1.0 - k)
            out[i] = ema
        }
        return out
    }

    private fun computeSupertrendSeries(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int = 10,
        multiplier: Double = 3.0
    ): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (n < period + 1 || period <= 0) return out

        var atrSum = 0.0
        for (i in 1..period) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            atrSum += tr
        }
        var atr = atrSum / period.toDouble()
        val hl2Init = (highs[period] + lows[period]) * 0.5
        var finalUpper = hl2Init + multiplier * atr
        var finalLower = hl2Init - multiplier * atr
        var trendDir = if (closes[period] >= hl2Init) 1 else -1
        out[period] = if (trendDir > 0) finalLower else finalUpper

        for (i in (period + 1) until n) {
            val tr = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
            atr = ((atr * (period - 1)) + tr) / period.toDouble()
            val hl2 = (highs[i] + lows[i]) * 0.5
            val basicUpper = hl2 + multiplier * atr
            val basicLower = hl2 - multiplier * atr
            val prevClose = closes[i - 1]

            finalUpper = if (basicUpper < finalUpper || prevClose > finalUpper) basicUpper else finalUpper
            finalLower = if (basicLower > finalLower || prevClose < finalLower) basicLower else finalLower

            val close = closes[i]
            trendDir = when {
                trendDir < 0 && close > finalUpper -> 1
                trendDir > 0 && close < finalLower -> -1
                else -> trendDir
            }
            out[i] = if (trendDir > 0) finalLower else finalUpper
        }
        return out
    }

    private fun computeKijunSeries(
        highs: DoubleArray,
        lows: DoubleArray,
        period: Int = 26
    ): DoubleArray {
        val n = highs.size
        val out = DoubleArray(n) { Double.NaN }
        if (n < period || period <= 0) return out
        for (i in (period - 1) until n) {
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            for (j in (i - period + 1)..i) {
                if (highs[j] > hi) hi = highs[j]
                if (lows[j] < lo) lo = lows[j]
            }
            out[i] = (hi + lo) * 0.5
        }
        return out
    }

    /**
     * Standard Ichimoku Cloud (Tenkan=9, Kijun=26, Senkou Span B=52, Displacement=26):
     * Cloud Top[i] = max(Senkou Span A[i - 26], Senkou Span B[i - 26])
     * Cloud Bottom[i] = min(Senkou Span A[i - 26], Senkou Span B[i - 26])
     */
    private fun computeIchimokuCloudSeries(
        highs: DoubleArray,
        lows: DoubleArray,
        top: Boolean
    ): DoubleArray {
        val n = highs.size
        val out = DoubleArray(n) { Double.NaN }
        val displacement = 26
        val spanBPeriod = 52
        if (n <= displacement + spanBPeriod - 1) return out

        val rawSpanA = DoubleArray(n) { Double.NaN }
        val rawSpanB = DoubleArray(n) { Double.NaN }

        for (i in 25 until n - displacement) {
            var hi9 = Double.NEGATIVE_INFINITY
            var lo9 = Double.POSITIVE_INFINITY
            for (j in (i - 8)..i) {
                if (highs[j] > hi9) hi9 = highs[j]
                if (lows[j] < lo9) lo9 = lows[j]
            }
            val tenkan = (hi9 + lo9) * 0.5

            var hi26 = Double.NEGATIVE_INFINITY
            var lo26 = Double.POSITIVE_INFINITY
            for (j in (i - 25)..i) {
                if (highs[j] > hi26) hi26 = highs[j]
                if (lows[j] < lo26) lo26 = lows[j]
            }
            val kijun = (hi26 + lo26) * 0.5
            rawSpanA[i] = (tenkan + kijun) * 0.5

            if (i >= spanBPeriod - 1) {
                var hi52 = Double.NEGATIVE_INFINITY
                var lo52 = Double.POSITIVE_INFINITY
                for (j in (i - 51)..i) {
                    if (highs[j] > hi52) hi52 = highs[j]
                    if (lows[j] < lo52) lo52 = lows[j]
                }
                rawSpanB[i] = (hi52 + lo52) * 0.5
            }
        }

        for (i in (displacement + spanBPeriod - 1) until n) {
            val srcIdx = i - displacement
            val a = rawSpanA[srcIdx]
            val b = rawSpanB[srcIdx]
            if (a.isFinite() && b.isFinite()) {
                out[i] = if (top) max(a, b) else min(a, b)
            }
        }
        return out
    }

    private fun computeVwapSeriesPrimitive(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        volumes: LongArray,
        timestamps: LongArray
    ): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (n == 0) return out
        var cumulativePV = 0.0
        var cumulativeVol = 0.0
        var cumulativeTp = 0.0
        var barCountInSession = 0
        var lastIstDay = Long.MIN_VALUE
        var lastSecIntoDay = Long.MIN_VALUE
        for (i in 0 until n) {
            val ts = timestamps[i]
            val istDay = MarketHoursUtil.istEpochDay(ts)
            val secIntoDay = MarketHoursUtil.istSecondsIntoDay(ts)
            val crossedMarketOpen = istDay == lastIstDay &&
                lastSecIntoDay in 0 until MARKET_OPEN_OFFSET_SEC &&
                secIntoDay >= MARKET_OPEN_OFFSET_SEC
            if ((lastIstDay != Long.MIN_VALUE && istDay != lastIstDay) || crossedMarketOpen) {
                cumulativePV = 0.0
                cumulativeVol = 0.0
                cumulativeTp = 0.0
                barCountInSession = 0
            }
            lastIstDay = istDay
            lastSecIntoDay = secIntoDay
            val tp = (highs[i] + lows[i] + closes[i]) / 3.0
            cumulativeTp += tp
            barCountInSession++
            val vol = volumes[i]
            if (vol > 0L) {
                val v = vol.toDouble()
                cumulativePV += tp * v
                cumulativeVol += v
            }
            out[i] = if (cumulativeVol > 0.0) {
                cumulativePV / cumulativeVol
            } else {
                cumulativeTp / barCountInSession.toDouble()
            }
        }
        return out
    }

    private fun computePivotSeriesPrimitive(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        timestamps: LongArray,
        timeframe: PriceIndicatorTimeframe,
        isR1: Boolean,
        seedPrevDayHigh: Double,
        seedPrevDayLow: Double,
        seedPrevDayClose: Double
    ): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (n == 0) return out

        if (!timeframe.isIntraday) {
            for (i in 1 until n) {
                val p = (highs[i - 1] + lows[i - 1] + closes[i - 1]) / 3.0
                out[i] = if (isR1) (2.0 * p - lows[i - 1]) else (2.0 * p - highs[i - 1])
            }
            return out
        }

        // Intraday Classic Pivot R1/S1 uses the previous completed IST session High, Low, Close.
        var prevDayH = seedPrevDayHigh
        var prevDayL = seedPrevDayLow
        var prevDayC = seedPrevDayClose
        var currentDay = MarketHoursUtil.istEpochDay(timestamps[0])
        var curDayH = highs[0]
        var curDayL = lows[0]
        var curDayC = closes[0]

        for (i in 0 until n) {
            val cDay = MarketHoursUtil.istEpochDay(timestamps[i])
            if (cDay != currentDay) {
                prevDayH = curDayH
                prevDayL = curDayL
                prevDayC = curDayC
                currentDay = cDay
                curDayH = highs[i]
                curDayL = lows[i]
                curDayC = closes[i]
            } else {
                if (highs[i] > curDayH) curDayH = highs[i]
                if (lows[i] < curDayL) curDayL = lows[i]
                curDayC = closes[i]
            }
            if (prevDayH.isFinite() && prevDayL.isFinite() && prevDayC.isFinite()) {
                val p = (prevDayH + prevDayL + prevDayC) / 3.0
                out[i] = if (isR1) (2.0 * p - prevDayL) else (2.0 * p - prevDayH)
            }
        }
        return out
    }

    private fun defaultReferenceTimeSec(stock: IntradayStock): Long {
        val nowSec = System.currentTimeMillis() / 1000L
        return if (stock.lastUpdatedMillis > 0L) {
            val stockSec = stock.lastUpdatedMillis / 1000L
            // Use the fresher of stock update time and wall-clock time so after-hours / next-day
            // evaluations properly treat completed bars as size-1 and forming bars as size-2.
            maxOf(stockSec, nowSec)
        } else {
            nowSec
        }
    }

    private fun isSortedByTime(candles: List<OhlcCandle>): Boolean {
        for (i in 1 until candles.size) {
            if (candles[i].timestampSec < candles[i - 1].timestampSec) return false
        }
        return true
    }
}
