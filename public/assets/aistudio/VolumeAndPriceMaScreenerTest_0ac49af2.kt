package com.example

import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.domain.model.VolumeConditionRule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeAndPriceMaScreenerTest {

    private fun buildStock(
        ticker: String,
        candlesByTf: Map<ChartTimeframe, List<OhlcCandle>>
    ): IntradayStock {
        val lastClose = candlesByTf.values.firstOrNull()?.lastOrNull()?.close ?: 100.0
        val lastVol = candlesByTf.values.firstOrNull()?.lastOrNull()?.volume ?: 10_000L
        val metrics = FundamentalMetrics(
            peRatio = 20.0,
            roePct = 18.0,
            qoqGrowthPct = 10.0,
            qoqYoyGrowthPct = 14.0,
            ttmGrowthPct = 16.0,
            yoyGrowthPct = 15.0
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = "$ticker Ltd",
                sector = "IT",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 50_000L,
                fundamentals = metrics
            ),
            lastPrice = lastClose,
            previousClose = lastClose - 1.0,
            openPrice = lastClose - 0.5,
            dayHigh = lastClose + 2.0,
            dayLow = lastClose - 2.0,
            week52High = lastClose * 1.2,
            week52Low = lastClose * 0.7,
            volume = lastVol,
            weekAvgVolume = 10_000L,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = -10.0,
            upFrom52WLowPercent = 30.0,
            change = 1.0,
            changePercent = 1.0,
            candles = candlesByTf.values.firstOrNull().orEmpty(),
            technicals = TechnicalSummary(
                rsi14 = 55.0,
                macdLine = 1.0,
                macdSignal = 0.5,
                macdHistogram = 0.5,
                isMacdBullish = true,
                vwap = lastClose - 1.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.5,
                pivots = com.example.domain.model.PivotLevels(lastClose, lastClose + 2.0, lastClose + 4.0, lastClose - 2.0, lastClose - 4.0),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 70,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 75,
                fundamentalRating = ScoreRating.BUY
            ),
            lastUpdatedMillis = 1_700_000_000_000L,
            candlesByTimeframe = candlesByTf
        )
    }

    private fun makeCandles(
        closes: List<Double>,
        volumes: List<Long>,
        stepSec: Long = 86_400L
    ): List<OhlcCandle> {
        require(closes.size == volumes.size)
        return closes.indices.map { i ->
            val c = closes[i]
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * stepSec,
                open = c,
                high = c + 1.0,
                low = c - 1.0,
                close = c,
                volume = volumes[i]
            )
        }
    }

    @Test
    fun `volume screener evaluates Current Candle Volume greater than N Candles Ago Volume SMA times X accurately`() {
        // Volumes: [100, 100, 100, 200, 200, 350]
        // SMA(3) at N=0 (indices 3..5): (200+200+350)/3 = 250.0
        // SMA(3) at N=1 (indices 2..4): (100+200+200)/3 = 166.6667
        // SMA(3) at N=2 (indices 1..3): (100+100+200)/3 = 133.3333
        // SMA(3) at N=3 (indices 0..2): (100+100+100)/3 = 100.0
        val daily = makeCandles(
            closes = listOf(10.0, 11.0, 12.0, 13.0, 14.0, 15.0),
            volumes = listOf(100L, 100L, 100L, 200L, 200L, 350L)
        )
        val stock = buildStock("VOLTEST", mapOf(ChartTimeframe.D1 to daily))

        assertEquals(250.0, ScreenerEvaluator.computeVolumeSmaAtOffset(daily, candlesAgo = 0, smaPeriod = 3)!!, 0.001)
        assertEquals(166.6667, ScreenerEvaluator.computeVolumeSmaAtOffset(daily, candlesAgo = 1, smaPeriod = 3)!!, 0.01)
        assertEquals(133.3333, ScreenerEvaluator.computeVolumeSmaAtOffset(daily, candlesAgo = 2, smaPeriod = 3)!!, 0.01)
        assertEquals(100.0, ScreenerEvaluator.computeVolumeSmaAtOffset(daily, candlesAgo = 3, smaPeriod = 3)!!, 0.001)
        assertNull(ScreenerEvaluator.computeVolumeSmaAtOffset(daily, candlesAgo = 4, smaPeriod = 3))

        // N = 0, SMA(3)=250: 350 > 250*1 (true), 350 > 250*2 (false)
        assertTrue(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v0_1", candlesAgo = 0, smaPeriod = 3, multiplier = 1.0, timeframe = ChartTimeframe.D1)))
        assertFalse(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v0_2", candlesAgo = 0, smaPeriod = 3, multiplier = 2.0, timeframe = ChartTimeframe.D1)))

        // N = 1, SMA(3)=166.67: 350 > 166.67*2 = 333.33 (true), 350 > 166.67*3 = 500 (false)
        assertTrue(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v1_2", candlesAgo = 1, smaPeriod = 3, multiplier = 2.0, timeframe = ChartTimeframe.D1)))
        assertFalse(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v1_3", candlesAgo = 1, smaPeriod = 3, multiplier = 3.0, timeframe = ChartTimeframe.D1)))

        // N = 3, SMA(3)=100: 350 > 100*3 (true), 350 > 100*4 (false)
        assertTrue(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v3_3", candlesAgo = 3, smaPeriod = 3, multiplier = 3.0, timeframe = ChartTimeframe.D1)))
        assertFalse(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v3_4", candlesAgo = 3, smaPeriod = 3, multiplier = 4.0, timeframe = ChartTimeframe.D1)))

        // No dummy fallback when real OHLCV candles are missing for requested timeframe
        assertFalse(ScreenerEvaluator.evaluateVolumeRule(stock, VolumeConditionRule("v_missing_tf", candlesAgo = 1, smaPeriod = 3, multiplier = 1.0, timeframe = ChartTimeframe.M15)))
    }

    @Test
    fun `volume screener supports multiple conditions across timeframes with individual AND and OR operators`() {
        val daily = makeCandles(
            closes = listOf(100.0, 101.0, 102.0, 103.0),
            volumes = listOf(100L, 100L, 100L, 250L) // passes 1 candle ago SMA(2)=100 * 2
        )
        val m15 = makeCandles(
            closes = listOf(100.0, 100.5, 101.0, 101.5),
            volumes = listOf(500L, 500L, 500L, 600L), // fails 1 candle ago SMA(2)=500 * 2 (600 <= 1000)
            stepSec = 900L
        )
        val stock = buildStock("MULTI_VOL", mapOf(ChartTimeframe.D1 to daily, ChartTimeframe.M15 to m15))

        val andConfig = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            volumeEnabled = true,
            volumeRules = listOf(
                VolumeConditionRule("v1", candlesAgo = 1, smaPeriod = 2, multiplier = 2.0, timeframe = ChartTimeframe.D1, joinOperator = ConditionLogic.AND),
                VolumeConditionRule("v2", candlesAgo = 1, smaPeriod = 2, multiplier = 2.0, timeframe = ChartTimeframe.M15, joinOperator = ConditionLogic.AND)
            )
        )
        assertFalse("D1(true) AND M15(false) must be false", ScreenerEvaluator.evaluateConditionConfig(stock, andConfig))

        val orConfig = andConfig.copy(
            volumeRules = andConfig.volumeRules.map {
                if (it.id == "v2") it.copy(joinOperator = ConditionLogic.OR) else it
            }
        )
        assertTrue("D1(true) OR M15(false) must be true", ScreenerEvaluator.evaluateConditionConfig(stock, orConfig))
    }

    @Test
    fun `price and moving average screener computes EMA and SMA independently for arbitrary N with current and previous comparisons`() {
        // Closes: [10, 20, 30, 24, 28]
        // For N = 3:
        // SMA(3):
        //   idx 2: (10+20+30)/3 = 20.0
        //   idx 3 (prev): (20+30+24)/3 = 24.6667
        //   idx 4 (curr): (30+24+28)/3 = 27.3333
        // EMA(3), k = 2/(3+1) = 0.5:
        //   idx 2 seed = 20.0
        //   idx 3 (prev): 24*0.5 + 20*0.5 = 22.0
        //   idx 4 (curr): 28*0.5 + 22*0.5 = 25.0
        val daily = makeCandles(
            closes = listOf(10.0, 20.0, 30.0, 24.0, 28.0),
            volumes = listOf(1000L, 1000L, 1000L, 1000L, 1000L)
        )
        val stock = buildStock("MATEST", mapOf(ChartTimeframe.D1 to daily))

        assertEquals(24.6667, ScreenerEvaluator.computeCloseMovingAverageAt(daily, MovingAverageType.SMA, 3, 3)!!, 0.01)
        assertEquals(27.3333, ScreenerEvaluator.computeCloseMovingAverageAt(daily, MovingAverageType.SMA, 3, 4)!!, 0.01)
        assertEquals(22.0, ScreenerEvaluator.computeCloseMovingAverageAt(daily, MovingAverageType.EMA, 3, 3)!!, 0.001)
        assertEquals(25.0, ScreenerEvaluator.computeCloseMovingAverageAt(daily, MovingAverageType.EMA, 3, 4)!!, 0.001)

        // Verify EMA vs SMA independence on the exact same N=3 where Prev SMA(3)=24.67 > Prev Close=24 > Prev EMA(3)=22:
        // Current Close (28) > Previous EMA(3) (22) -> true
        assertTrue(
            ScreenerEvaluator.evaluatePriceVsMaRule(
                stock,
                PriceVsMaConditionRule("e1", ChartTimeframe.D1, MovingAverageType.EMA, 3, PriceMaOperand.CURRENT_CLOSE, PriceMaOperand.PREVIOUS_MA)
            )
        )
        // Current EMA(3) (25) > Previous EMA(3) (22) -> true
        assertTrue(
            ScreenerEvaluator.evaluatePriceVsMaRule(
                stock,
                PriceVsMaConditionRule("e2", ChartTimeframe.D1, MovingAverageType.EMA, 3, PriceMaOperand.CURRENT_MA, PriceMaOperand.PREVIOUS_MA)
            )
        )
        // Current SMA(3) (27.33) > Previous SMA(3) (24.67) -> true
        assertTrue(
            ScreenerEvaluator.evaluatePriceVsMaRule(
                stock,
                PriceVsMaConditionRule("s1", ChartTimeframe.D1, MovingAverageType.SMA, 3, PriceMaOperand.CURRENT_MA, PriceMaOperand.PREVIOUS_MA)
            )
        )
        // Current Close (28) > Previous Close (24) -> true
        assertTrue(
            ScreenerEvaluator.evaluatePriceVsMaRule(
                stock,
                PriceVsMaConditionRule("c1", ChartTimeframe.D1, MovingAverageType.EMA, 1, PriceMaOperand.CURRENT_CLOSE, PriceMaOperand.PREVIOUS_CLOSE)
            )
        )

        // Construct a series where Current EMA(3) > Previous Close (false) while Current SMA(3) > Previous Close (true)
        // Closes: [10, 10, 40, 26, 22]
        // SMA(3) curr (idx 4) = (40+26+22)/3 = 29.333 > Prev Close (26) -> TRUE
        // EMA(3) seed(idx 2) = 20.0, idx 3 = 26*0.5 + 20*0.5 = 23.0, idx 4 = 22*0.5 + 23*0.5 = 22.5 < Prev Close (26) -> FALSE
        val divergent = makeCandles(
            closes = listOf(10.0, 10.0, 40.0, 26.0, 22.0),
            volumes = listOf(1000L, 1000L, 1000L, 1000L, 1000L)
        )
        val divergentStock = buildStock("DIVMA", mapOf(ChartTimeframe.M15 to divergent))
        val smaRule = PriceVsMaConditionRule("div_sma", ChartTimeframe.M15, MovingAverageType.SMA, 3, PriceMaOperand.CURRENT_MA, PriceMaOperand.PREVIOUS_CLOSE)
        val emaRule = PriceVsMaConditionRule("div_ema", ChartTimeframe.M15, MovingAverageType.EMA, 3, PriceMaOperand.CURRENT_MA, PriceMaOperand.PREVIOUS_CLOSE)
        assertTrue("Current SMA(3)=29.33 > Prev Close=26 must be true", ScreenerEvaluator.evaluatePriceVsMaRule(divergentStock, smaRule))
        assertFalse("Current EMA(3)=22.5 > Prev Close=26 must be false", ScreenerEvaluator.evaluatePriceVsMaRule(divergentStock, emaRule))
    }

    @Test
    fun `saved screener JSON round trip preserves Volume and Price MA conditions and executes identically`() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val originalConfig = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            volumeEnabled = true,
            volumeRules = listOf(
                VolumeConditionRule("v1", candlesAgo = 2, smaPeriod = 5, multiplier = 1.5, timeframe = ChartTimeframe.D1, joinOperator = ConditionLogic.AND),
                VolumeConditionRule("v2", candlesAgo = 0, smaPeriod = 3, multiplier = 2.0, timeframe = ChartTimeframe.M15, joinOperator = ConditionLogic.OR)
            ),
            priceVsMaEnabled = true,
            priceVsMaRules = listOf(
                PriceVsMaConditionRule("p1", ChartTimeframe.D1, MovingAverageType.EMA, 4, PriceMaOperand.CURRENT_CLOSE, PriceMaOperand.PREVIOUS_MA, ConditionLogic.AND),
                PriceVsMaConditionRule("p2", ChartTimeframe.M15, MovingAverageType.SMA, 3, PriceMaOperand.CURRENT_MA, PriceMaOperand.PREVIOUS_MA, ConditionLogic.AND)
            )
        )
        val criteria = ScreenerCriteria(conditionConfig = originalConfig)
        val saved = criteria.toSavedScreener(id = "custom_1", name = "Vol + MA Setup", createdAtMillis = 123456789L)
        val encoded = json.encodeToString(saved)
        val decoded = json.decodeFromString<SavedScreener>(encoded)
        val restoredCriteria = decoded.toCriteria()

        assertEquals(originalConfig.volumeRules, restoredCriteria.conditionConfig.volumeRules)
        assertEquals(originalConfig.priceVsMaRules, restoredCriteria.conditionConfig.priceVsMaRules)

        val passingStock = buildStock(
            "PASSER",
            mapOf(
                ChartTimeframe.D1 to makeCandles(
                    closes = listOf(100.0, 102.0, 104.0, 106.0, 108.0, 112.0, 116.0, 120.0),
                    volumes = listOf(100L, 100L, 100L, 100L, 100L, 100L, 100L, 200L) // N=2 SMA(5)=100 * 1.5 = 150 < 200
                ),
                ChartTimeframe.M15 to makeCandles(
                    closes = listOf(50.0, 52.0, 54.0, 56.0, 60.0),
                    volumes = listOf(100L, 100L, 100L, 100L, 100L),
                    stepSec = 900L
                )
            )
        )
        val failingStock = buildStock(
            "FAILER",
            mapOf(
                ChartTimeframe.D1 to makeCandles(
                    closes = listOf(120.0, 118.0, 116.0, 114.0, 112.0, 110.0, 108.0, 100.0),
                    volumes = listOf(100L, 100L, 100L, 100L, 100L, 100L, 100L, 50L)
                ),
                ChartTimeframe.M15 to makeCandles(
                    closes = listOf(60.0, 58.0, 56.0, 54.0, 50.0),
                    volumes = listOf(100L, 100L, 100L, 100L, 100L),
                    stepSec = 900L
                )
            )
        )

        val result = ScreenerEvaluator.filterAndSort(listOf(passingStock, failingStock), restoredCriteria)
        assertEquals(listOf("PASSER"), result.map { it.metadata.ticker })
    }
}
