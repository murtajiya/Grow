package com.example

import com.example.domain.indicator.FundamentalScorer
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorRangeMode
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class PriceIndicatorCondition9V2Test {

    private fun testStock(
        ticker: String = "TEST9",
        daily: List<OhlcCandle> = emptyList(),
        fiveMin: List<OhlcCandle> = emptyList(),
        oneMin: List<OhlcCandle> = emptyList(),
        refSec: Long = istEpochSec(2026, 11, 20, 16, 0)
    ): IntradayStock {
        val fm = FundamentalMetrics(5.0, 10.0, 10.0, 10.0, 20.0, 15.0)
        val priceMap = buildMap {
            if (daily.isNotEmpty()) put(PriceIndicatorTimeframe.D1, daily)
            if (fiveMin.isNotEmpty()) put(PriceIndicatorTimeframe.M5, fiveMin)
        }
        val chartMap = buildMap {
            if (oneMin.isNotEmpty()) put(ChartTimeframe.M1, oneMin)
        }
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = ticker,
                sector = "IT",
                marketCapCategory = MarketCapCategory.MID,
                marketCapCr = 35_000L,
                fundamentals = fm
            ),
            lastPrice = daily.lastOrNull()?.close ?: fiveMin.lastOrNull()?.close ?: oneMin.lastOrNull()?.close ?: 100.0,
            previousClose = 100.0,
            openPrice = 100.0,
            dayHigh = 110.0,
            dayLow = 95.0,
            week52High = 150.0,
            week52Low = 80.0,
            volume = 100_000L,
            weekAvgVolume = 50_000L,
            volumeVsWeekAvgPercent = 50.0,
            downFrom52WHighPercent = -10.0,
            upFrom52WLowPercent = 30.0,
            change = 2.0,
            changePercent = 2.0,
            candles = emptyList(),
            candlesByTimeframe = chartMap,
            candlesByPriceTimeframe = priceMap,
            technicals = TechnicalSummary(
                rsi14 = 60.0,
                macdLine = 1.2,
                macdSignal = 0.6,
                macdHistogram = 0.6,
                isMacdBullish = true,
                vwap = 102.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.5,
                pivots = PivotLevels(100.0, 102.0, 104.0, 98.0, 96.0),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 70,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalScorer.evaluate(fm),
            lastUpdatedMillis = refSec * 1000L
        )
    }

    private fun istEpochSec(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("GMT+05:30"))
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    private fun dailySeries(closes: List<Double>, spread: Double = 2.0): List<OhlcCandle> {
        val baseCal = Calendar.getInstance(TimeZone.getTimeZone("GMT+05:30")).apply {
            set(2026, Calendar.AUGUST, 1, 9, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return closes.mapIndexed { idx, c ->
            val cal = baseCal.clone() as Calendar
            cal.add(Calendar.DAY_OF_MONTH, idx)
            val ts = cal.timeInMillis / 1000L
            OhlcCandle(
                timestampSec = ts,
                open = c - spread * 0.4,
                high = c + spread,
                low = c - spread,
                close = c,
                volume = 10_000L + idx * 100L
            )
        }
    }

    @Test
    fun `max N and min N rolling range breakouts evaluate accurately with N ago offset`() {
        val closes = MutableList(25) { 100.0 }
        closes[15] = 109.0 // prior range peak high = 111.0
        closes[24] = 115.0 // latest bar closes at 115.0 > Max(20) High of bars[4..23] = 111.0
        val bars = dailySeries(closes, spread = 2.0)
        val refSec = bars.last().timestampSec + 36000L // past market close
        val stock = testStock(daily = bars, refSec = refSec)

        // Current Close > 1 Ago Max(20) High
        val maxHighBreakout = PriceIndicatorConditionRule(
            id = "breakout_high",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                source = PriceIndicatorSource.HIGH,
                timeframe = PriceIndicatorTimeframe.D1,
                candleOffset = 1,
                rangeMode = PriceIndicatorRangeMode.MAX_N,
                rangeLength = 20
            )
        )
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, maxHighBreakout, defaultUseIncomplete = true, referenceTimeSec = refSec))

        // If latest close was 110.5 (< 111.0), Max(20) High breakout is false
        val failedBreakoutBars = bars.dropLast(1) + bars.last().copy(close = 110.5, high = 112.0)
        val failedStock = testStock(daily = failedBreakoutBars, refSec = refSec)
        assertFalse(PriceIndicatorCalculator.evaluateRule(failedStock, maxHighBreakout, defaultUseIncomplete = true, referenceTimeSec = refSec))

        // Current Close >= 1 Ago Max(20) OHLC4
        val maxOhlc4Rule = PriceIndicatorConditionRule(
            id = "max_ohlc4",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN_OR_EQUAL,
            right = PriceIndicatorOperand(
                source = PriceIndicatorSource.OHLC4,
                timeframe = PriceIndicatorTimeframe.D1,
                candleOffset = 1,
                rangeMode = PriceIndicatorRangeMode.MAX_N,
                rangeLength = 20
            )
        )
        assertTrue(PriceIndicatorCalculator.evaluateRule(failedStock, maxOhlc4Rule, defaultUseIncomplete = true, referenceTimeSec = refSec))

        // Current Close <= 1 Ago Min(10) Low -> false because close is above min low
        val minLowBreakdown = PriceIndicatorConditionRule(
            id = "min_low",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.LESS_THAN_OR_EQUAL,
            right = PriceIndicatorOperand(
                source = PriceIndicatorSource.LOW,
                timeframe = PriceIndicatorTimeframe.D1,
                candleOffset = 1,
                rangeMode = PriceIndicatorRangeMode.MIN_N,
                rangeLength = 10
            )
        )
        assertFalse(PriceIndicatorCalculator.evaluateRule(stock, minLowBreakdown, defaultUseIncomplete = true, referenceTimeSec = refSec))
    }

    @Test
    fun `bollinger bands supertrend and ichimoku cloud evaluate with crosses above and below`() {
        // 85-bar steady base followed by sharp rally so Close > Upper BB, Supertrend, and Ichimoku Cloud Top
        val rallyCloses = List(75) { 100.0 + (it % 3) * 0.2 } + List(10) { i -> 102.0 + i * 3.5 }
        val rallyBars = dailySeries(rallyCloses, spread = 1.5)
        val refSec = rallyBars.last().timestampSec + 36000L
        val bullStock = testStock(ticker = "BULL9", daily = rallyBars, refSec = refSec)

        val upperBbRule = PriceIndicatorConditionRule(
            id = "bb_upper",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.UPPER_BB, PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
        val supertrendRule = PriceIndicatorConditionRule(
            id = "st_bull",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.SUPERTREND, PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
        val ichimokuTopRule = PriceIndicatorConditionRule(
            id = "ichi_top",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.ICHIMOKU_CLOUD_TOP, PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
        val ichimokuBaseRule = PriceIndicatorConditionRule(
            id = "ichi_base",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.ICHIMOKU_BASE_LINE, PriceIndicatorTimeframe.D1, candleOffset = 0)
        )

        assertTrue(PriceIndicatorCalculator.evaluateRule(bullStock, upperBbRule, true, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(bullStock, supertrendRule, true, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(bullStock, ichimokuTopRule, true, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(bullStock, ichimokuBaseRule, true, refSec))

        // Crosses Above / Crosses Below check against 5 Ago HL2
        val crossBars = dailySeries(List(25) { 100.0 } + listOf(95.0, 120.0), spread = 1.0)
        val crossRef = crossBars.last().timestampSec + 36000L
        val crossStock = testStock(ticker = "CROSS", daily = crossBars, refSec = crossRef)
        val crossAboveRule = PriceIndicatorConditionRule(
            id = "cross_up",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.CROSSES_ABOVE,
            right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, candleOffset = 5)
        )
        val crossBelowRule = crossAboveRule.copy(id = "cross_down", operator = PriceComparisonOperator.CROSSES_BELOW)

        assertTrue(PriceIndicatorCalculator.evaluateRule(crossStock, crossAboveRule, true, crossRef))
        assertFalse(PriceIndicatorCalculator.evaluateRule(crossStock, crossBelowRule, true, crossRef))

        // Lower BB sharp drop check
        val dropCloses = List(75) { 100.0 } + List(10) { i -> 99.0 - i * 3.5 }
        val dropBars = dailySeries(dropCloses, spread = 1.0)
        val dropRef = dropBars.last().timestampSec + 36000L
        val bearStock = testStock(ticker = "BEAR9", daily = dropBars, refSec = dropRef)
        val lowerBbRule = PriceIndicatorConditionRule(
            id = "bb_lower",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.LESS_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.LOWER_BB, PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
        assertTrue(PriceIndicatorCalculator.evaluateRule(bearStock, lowerBbRule, true, dropRef))
    }

    @Test
    fun `1m and 10m timeframes evaluate vwap pivot r1 s1 and serialize cleanly`() {
        val startDay = istEpochSec(2026, 11, 19, 9, 15)
        val day2Start = istEpochSec(2026, 11, 20, 9, 15)
        // Build 5m bars across two sessions so Pivot R1/S1 and 10m resampled VWAP compute deterministically
        val fiveMinBars = buildList {
            for (i in 0 until 20) {
                add(OhlcCandle(startDay + i * 300L, 100.0, 104.0, 98.0, 101.0, 5_000L))
            }
            for (i in 0 until 10) {
                val c = 102.0 + i * 1.2
                add(OhlcCandle(day2Start + i * 300L, c - 0.5, c + 0.5, c - 0.8, c, 8_000L + i * 500L))
            }
        }
        val oneMinBars = (0 until 20).map { i ->
            val c = 110.0 + i * 0.4
            OhlcCandle(day2Start + i * 60L, c - 0.2, c + 0.3, c - 0.3, c, 2_000L)
        }
        val refSec = day2Start + 36000L // past close so all intraday bars are completed
        val stock = testStock(ticker = "MTF9", fiveMin = fiveMinBars, oneMin = oneMinBars, refSec = refSec)

        // 10m Close > 10m VWAP & 1m Close > 1m 5 Ago High
        val cfg = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceIndicatorsEnabled = true,
            priceIndicatorRules = listOf(
                PriceIndicatorConditionRule(
                    id = "m10_vwap",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.VWAP, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    joinOperator = ConditionLogic.AND
                ),
                PriceIndicatorConditionRule(
                    id = "m1_high",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.M1, candleOffset = 0),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HIGH, PriceIndicatorTimeframe.M1, candleOffset = 5),
                    joinOperator = ConditionLogic.AND
                ),
                PriceIndicatorConditionRule(
                    id = "m10_pivot_s1",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.PIVOT_S1, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    joinOperator = ConditionLogic.AND
                ),
                PriceIndicatorConditionRule(
                    id = "m10_pivot_r1",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.PIVOT_R1, PriceIndicatorTimeframe.M10, candleOffset = 0),
                    joinOperator = ConditionLogic.AND
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stock, cfg))

        // JSON persistence round-trip via SavedScreener
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }
        val saved = SavedScreener(
            id = "s9_v2",
            name = "Condition 9 V2",
            conditionConfig = cfg.copy(
                priceIndicatorRules = cfg.priceIndicatorRules + PriceIndicatorConditionRule(
                    id = "max_rule",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, candleOffset = 0),
                    operator = PriceComparisonOperator.CROSSES_ABOVE,
                    right = PriceIndicatorOperand(
                        source = PriceIndicatorSource.ICHIMOKU_CLOUD_TOP,
                        timeframe = PriceIndicatorTimeframe.W1,
                        candleOffset = 1,
                        rangeMode = PriceIndicatorRangeMode.MAX_N,
                        rangeLength = 20
                    )
                )
            )
        )
        val encoded = json.encodeToString(saved)
        val decoded = json.decodeFromString<SavedScreener>(encoded)
        assertEquals(saved.conditionConfig.priceIndicatorRules, decoded.conditionConfig.priceIndicatorRules)
    }

    @Test
    fun `vwap resets at 09_15 IST session open and falls back to cumulative slice when session start missing`() {
        val day1Start = istEpochSec(2026, 11, 19, 9, 15)
        val preOpenDay2 = istEpochSec(2026, 11, 20, 9, 5)
        val openDay2 = istEpochSec(2026, 11, 20, 9, 15)
        val nextBarDay2 = istEpochSec(2026, 11, 20, 9, 20)

        // Prior session + pre-open traded high (~200), then regular 09:15 IST session resets lower (~100)
        // so Close = 105 > 09:15-anchored VWAP (~102.3), whereas un-reset VWAP (~150) would have failed!
        val bars = listOf(
            OhlcCandle(day1Start, 200.0, 202.0, 198.0, 200.0, 50_000L),
            OhlcCandle(preOpenDay2, 195.0, 196.0, 194.0, 195.0, 40_000L),
            OhlcCandle(openDay2, 100.0, 102.0, 98.0, 100.0, 10_000L),
            OhlcCandle(nextBarDay2, 101.0, 106.0, 100.0, 105.0, 10_000L)
        )
        val refSec = istEpochSec(2026, 11, 20, 16, 0)
        val stock = testStock(ticker = "VWAP9", fiveMin = bars, refSec = refSec)

        val closeGtVwap = PriceIndicatorConditionRule(
            id = "vwap_reset_check",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.M5, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.VWAP, PriceIndicatorTimeframe.M5, candleOffset = 0)
        )
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, closeGtVwap, defaultUseIncomplete = true, referenceTimeSec = refSec))

        // Mid-session truncated slice (without 09:15 IST open bar): still computes rolling typical-price VWAP
        val midSessionSlice = listOf(
            OhlcCandle(istEpochSec(2026, 11, 20, 11, 0), 100.0, 101.0, 99.0, 100.0, 10_000L),
            OhlcCandle(istEpochSec(2026, 11, 20, 11, 5), 101.0, 105.0, 101.0, 104.0, 10_000L)
        )
        val sliceStock = testStock(ticker = "VWAPSLICE", fiveMin = midSessionSlice, refSec = refSec)
        assertTrue(PriceIndicatorCalculator.evaluateRule(sliceStock, closeGtVwap, defaultUseIncomplete = true, referenceTimeSec = refSec))
    }
}
