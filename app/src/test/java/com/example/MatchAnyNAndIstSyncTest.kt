package com.example

import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapConditionRule
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.TechnicalSummary
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.Week52ConditionRule
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MatchAnyNAndIstSyncTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun sampleStock(
        symbol: String = "TEST.NS",
        marketCapCr: Long = 15_000L,
        lastPrice: Double = 100.0,
        week52High: Double = 120.0, // down 16.67%
        week52Low: Double = 70.0,   // up 42.86%
        dailyVolumes: List<Long> = List(25) { 100_000L },
        techScore15m: Int = 72,
        techScore1h: Int = 62,
        techScoreD1: Int = 45
    ): IntradayStock {
        val baseTs = istSec(2026, 11, 2, 15, 30)
        val dailyCandles = dailyVolumes.mapIndexed { idx, vol ->
            OhlcCandle(
                timestampSec = baseTs - (dailyVolumes.size - 1 - idx) * 86_400L,
                open = lastPrice - 1.0,
                high = lastPrice + 2.0,
                low = lastPrice - 2.0,
                close = lastPrice,
                volume = vol
            )
        }
        fun tech(score: Int) = TechnicalSummary(
            rsi14 = 55.0,
            macdLine = 1.0,
            macdSignal = 0.5,
            macdHistogram = 0.5,
            isMacdBullish = true,
            vwap = lastPrice,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.5,
            pivots = PivotLevels(lastPrice, lastPrice + 5, lastPrice + 10, lastPrice - 5, lastPrice - 10, lastPrice + 15, lastPrice - 15),
            primarySignal = IntradaySignal.CONSOLIDATING,
            technicalScore = score,
            technicalRating = TechnicalIndicators.ratingForScore(score)
        )
        val sampleFundamentals = com.example.domain.model.FundamentalMetrics(
            qoqGrowthPct = 12.0,
            qoqYoyGrowthPct = 18.0,
            ttmGrowthPct = 22.0,
            yoyGrowthPct = 20.0,
            peRatio = 20.0,
            roePct = 18.0
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = symbol.removeSuffix(".NS"),
                companyName = "Test Corp",
                exchange = "NSE",
                sector = "IT",
                marketCapCategory = MarketCapCategory.MID,
                marketCapCr = marketCapCr,
                fundamentals = sampleFundamentals
            ),
            lastPrice = lastPrice,
            previousClose = lastPrice,
            openPrice = lastPrice,
            dayHigh = lastPrice + 2.0,
            dayLow = lastPrice - 2.0,
            change = 0.0,
            changePercent = 0.0,
            volume = dailyVolumes.last(),
            weekAvgVolume = 100_000L,
            volumeVsWeekAvgPercent = 50.0,
            week52High = week52High,
            week52Low = week52Low,
            downFrom52WHighPercent = -((week52High - lastPrice) / week52High) * 100.0,
            upFrom52WLowPercent = ((lastPrice - week52Low) / week52Low) * 100.0,
            candles = dailyCandles,
            candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyCandles),
            technicals = tech(techScoreD1),
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to tech(techScore15m),
                ChartTimeframe.H1 to tech(techScore1h),
                ChartTimeframe.D1 to tech(techScoreD1)
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = sampleFundamentals,
                fundamentalScore = 70,
                fundamentalRating = ScoreRating.BUY
            ),
            lastUpdatedMillis = baseTs * 1000L
        )
    }

    private fun istMillis(year: Int, month1Based: Int, day: Int, hour24: Int, minute: Int, second: Int = 0): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month1Based - 1)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, hour24)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, second)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun istSec(year: Int, month1Based: Int, day: Int, hour24: Int, minute: Int, second: Int = 0): Long =
        istMillis(year, month1Based, day, hour24, minute, second) / 1000L

    // =========================================================================
    // 1. MATCH ANY N PER CONDITION GROUP TESTS
    // =========================================================================

    @Test
    fun volumeGroup_matchAny3Of5_passesWhen3MatchAndFailsWhen2Match() {
        // 24 baseline bars at 100k, latest bar at 350k -> passes 1x, 2x, 3x; fails 4x, 5x (3 of 5 match)
        val stockWith3Matches = sampleStock(
            dailyVolumes = List(24) { 100_000L } + 350_000L
        )
        // Latest bar at 250k -> passes 1x, 2x; fails 3x, 4x, 5x (2 of 5 match)
        val stockWith2Matches = sampleStock(
            dailyVolumes = List(24) { 100_000L } + 250_000L
        )
        val fiveRules = listOf(1.0, 2.0, 3.0, 4.0, 5.0).mapIndexed { idx, mult ->
            VolumeConditionRule(
                id = "vol_${idx + 1}",
                candlesAgo = 1,
                smaPeriod = 10,
                multiplier = mult,
                timeframe = ChartTimeframe.D1,
                operator = RuleComparisonOperator.GREATER_THAN,
                enabled = true
            )
        }
        val cfgAny3 = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            volumeEnabled = true,
            volumeRules = fiveRules,
            volumeRulesMatchMode = ConditionMatchMode.AT_LEAST_N,
            volumeRulesMinMatchCount = 3
        )
        val cfgMatchAll = cfgAny3.copy(volumeRulesMatchMode = ConditionMatchMode.ALL)

        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockWith3Matches, cfgAny3))
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockWith2Matches, cfgAny3))
        // Match ALL (AND) remains unchanged: 3 of 5 fails Match ALL
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockWith3Matches, cfgMatchAll))
    }

    @Test
    fun independentConditionGroups_applyOwnMatchAnyNSettings() {
        // Stock has MCap=15,000 Cr, Down52WHigh=16.67%, Up52WLow=42.86%, TS: 15m=72, 1h=62, D1=45
        val stock = sampleStock()

        val cfg = ScreenerConditionConfig(
            isCustomized = true,
            // Group 1: Market Cap — 3 rules, 2 match (>1k, >10k; fails >50k) -> Match Any 2 passes
            marketCapEnabled = true,
            marketCapMatchMode = ConditionMatchMode.AT_LEAST_N,
            marketCapMinMatchCount = 2,
            marketCapRules = listOf(
                MarketCapConditionRule(id = "mc1", operator = RuleComparisonOperator.GREATER_THAN, minCr = 1_000.0),
                MarketCapConditionRule(id = "mc2", operator = RuleComparisonOperator.GREATER_THAN, minCr = 10_000.0),
                MarketCapConditionRule(id = "mc3", operator = RuleComparisonOperator.GREATER_THAN, minCr = 50_000.0)
            ),
            // Group 3: Technical Score — 3 rules, 2 match (>=70 on 15m, >=60 on 1h; fails >=60 on D1) -> Match Any 2 passes
            technicalScoreEnabled = true,
            technicalScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
            technicalScoreMinMatchCount = 2,
            technicalScoreRules = listOf(
                TechnicalScoreConditionRule(id = "ts1", timeframe = ChartTimeframe.M15, minScore = 70),
                TechnicalScoreConditionRule(id = "ts2", timeframe = ChartTimeframe.H1, minScore = 60),
                TechnicalScoreConditionRule(id = "ts3", timeframe = ChartTimeframe.D1, minScore = 60)
            ),
            // Group 5: Down 52W High (16.67%) — 3 rules, 2 match (>5%, >15%; fails >25%) -> Match Any 2 passes
            downFrom52WHighEnabled = true,
            downFrom52WHighMatchMode = ConditionMatchMode.AT_LEAST_N,
            downFrom52WHighMinMatchCount = 2,
            downFrom52WHighRules = listOf(
                Week52ConditionRule(id = "h1", thresholdPercent = 5.0),
                Week52ConditionRule(id = "h2", thresholdPercent = 15.0),
                Week52ConditionRule(id = "h3", thresholdPercent = 25.0)
            ),
            // Group 6: Up 52W Low (42.86%) — 3 rules, 2 match (>10%, >30%; fails >60%) -> Match Any 2 passes
            upFrom52WLowEnabled = true,
            upFrom52WLowMatchMode = ConditionMatchMode.AT_LEAST_N,
            upFrom52WLowMinMatchCount = 2,
            upFrom52WLowRules = listOf(
                Week52ConditionRule(id = "l1", thresholdPercent = 10.0),
                Week52ConditionRule(id = "l2", thresholdPercent = 30.0),
                Week52ConditionRule(id = "l3", thresholdPercent = 60.0)
            )
        )

        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stock, cfg))

        // Raise Market Cap requirement independently to Match Any 3 -> fails
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stock, cfg.copy(marketCapMinMatchCount = 3)))
        // Raise Down 52W High requirement independently to Match Any 3 -> fails
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stock, cfg.copy(downFrom52WHighMinMatchCount = 3)))
        // Raise Up 52W Low requirement independently to Match Any 3 -> fails
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stock, cfg.copy(upFrom52WLowMinMatchCount = 3)))
        // Raise Technical Score requirement independently to Match Any 3 -> fails
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stock, cfg.copy(technicalScoreMinMatchCount = 3)))
    }

    @Test
    fun conditionConfig_serializationRoundTripAndLegacyCompatibility() {
        val original = ScreenerConditionConfig(
            isCustomized = true,
            marketCapMatchMode = ConditionMatchMode.AT_LEAST_N,
            marketCapMinMatchCount = 2,
            volumeRulesMatchMode = ConditionMatchMode.AT_LEAST_N,
            volumeRulesMinMatchCount = 3,
            technicalScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
            technicalScoreMinMatchCount = 2,
            fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
            fundamentalGrowthMinMatchCount = 3,
            downFrom52WHighMatchMode = ConditionMatchMode.AT_LEAST_N,
            downFrom52WHighMinMatchCount = 2,
            upFrom52WLowMatchMode = ConditionMatchMode.AT_LEAST_N,
            upFrom52WLowMinMatchCount = 2,
            priceVsMaMatchMode = ConditionMatchMode.AT_LEAST_N,
            priceVsMaMinMatchCount = 4,
            maCrossMatchMode = ConditionMatchMode.AT_LEAST_N,
            maCrossMinMatchCount = 2,
            priceIndicatorsMatchMode = ConditionMatchMode.AT_LEAST_N,
            priceIndicatorsMinMatchCount = 3
        )

        val encoded = json.encodeToString(original)
        val restored = json.decodeFromString<ScreenerConditionConfig>(encoded)

        assertEquals(original, restored)
        assertEquals(ConditionMatchMode.AT_LEAST_N, restored.volumeRulesMatchMode)
        assertEquals(3, restored.volumeRulesMinMatchCount)
        assertEquals(2, restored.marketCapMinMatchCount)
        assertEquals(2, restored.downFrom52WHighMinMatchCount)
        assertEquals(2, restored.upFrom52WLowMinMatchCount)

        // Legacy saved JSON without new minMatchCount fields and with legacy ANY mode restores cleanly
        val legacyJson = """{"isCustomized":true,"marketCapMatchMode":"ANY","volumeRulesMatchMode":"ANY"}"""
        val legacyRestored = json.decodeFromString<ScreenerConditionConfig>(legacyJson)
        assertEquals(ConditionMatchMode.ANY, legacyRestored.marketCapMatchMode)
        assertEquals(1, legacyRestored.marketCapMinMatchCount)
        assertEquals(1, legacyRestored.downFrom52WHighMinMatchCount)
        assertEquals(1, legacyRestored.upFrom52WLowMinMatchCount)
    }

    // =========================================================================
    // 2. INDIAN STANDARD TIME (Asia/Kolkata) SYNCHRONIZATION TESTS
    // =========================================================================

    @Test
    fun istSynchronization_remainsAccurateUnderNonIstSimulatorTimezonesAndDst() {
        val originalDefault = TimeZone.getDefault()
        try {
            // Simulate emulator/simulator running in US Pacific Time (PST/PDT) and UTC
            for (zoneId in listOf("America/Los_Angeles", "America/New_York", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zoneId))

                // Daylight-independent IST: both January (winter) and July (US DST) must be +05:30 (19800s)
                assertEquals("Asia/Kolkata", MarketHoursUtil.IST_TIME_ZONE.id)
                assertEquals(19800L, MarketHoursUtil.istOffsetSecondsAt(istSec(2026, 1, 15, 10, 0)))
                assertEquals(19800L, MarketHoursUtil.istOffsetSecondsAt(istSec(2026, 7, 15, 10, 0)))

                // Verify NSE open (09:15 AM IST) and close (03:30 PM IST) boundaries
                val mon0914 = istMillis(2026, 11, 2, 9, 14, 59)
                val mon0915 = istMillis(2026, 11, 2, 9, 15, 0)
                val mon1529 = istMillis(2026, 11, 2, 15, 29, 59)
                val mon1530 = istMillis(2026, 11, 2, 15, 30, 0)
                val sat1100 = istMillis(2026, 11, 7, 11, 0, 0)

                assertFalse("09:14:59 IST must be closed under $zoneId", MarketHoursUtil.isIndianMarketOpen(mon0914))
                assertTrue("09:15:00 IST must be open under $zoneId", MarketHoursUtil.isIndianMarketOpen(mon0915))
                assertTrue("15:29:59 IST must be open under $zoneId", MarketHoursUtil.isIndianMarketOpen(mon1529))
                assertFalse("15:30:00 IST must be closed under $zoneId", MarketHoursUtil.isIndianMarketOpen(mon1530))
                assertFalse("Saturday must be closed under $zoneId", MarketHoursUtil.isIndianMarketOpen(sat1100))

                // Verify UI Formatters always format candle timestamps in IST regardless of simulator timezone
                assertEquals("09:15", Formatters.formatTime(mon0915 / 1000L))
                assertEquals("15:30", Formatters.formatTime(mon1530 / 1000L))
                assertEquals("02 Nov, 09:15", Formatters.formatDateTime(mon0915 / 1000L))
                assertEquals("15:30:00", Formatters.formatUpdatedTime(mon1530))

                // Verify candle completion checks in Asia/Kolkata
                val dailyCandle = OhlcCandle(mon0915 / 1000L, 100.0, 105.0, 99.0, 104.0, 1000L)
                assertFalse(
                    PriceIndicatorCalculator.isCandleCompleted(dailyCandle, PriceIndicatorTimeframe.D1, mon1529 / 1000L)
                )
                assertTrue(
                    PriceIndicatorCalculator.isCandleCompleted(dailyCandle, PriceIndicatorTimeframe.D1, mon1530 / 1000L)
                )

                // Verify Friday weekly candle completion at 15:30 IST
                val fri1529 = istSec(2026, 11, 6, 15, 29, 59)
                val fri1530 = istSec(2026, 11, 6, 15, 30, 0)
                val weeklyCandle = OhlcCandle(mon0915 / 1000L, 100.0, 110.0, 98.0, 108.0, 5000L)
                assertFalse(
                    PriceIndicatorCalculator.isCandleCompleted(weeklyCandle, PriceIndicatorTimeframe.W1, fri1529)
                )
                assertTrue(
                    PriceIndicatorCalculator.isCandleCompleted(weeklyCandle, PriceIndicatorTimeframe.W1, fri1530)
                )

                // Verify intraday 5m -> 15m resampling aligns strictly to 09:15 IST session open
                val bars5m = listOf(
                    OhlcCandle(istSec(2026, 11, 2, 9, 15), 100.0, 102.0, 99.0, 101.0, 100L),
                    OhlcCandle(istSec(2026, 11, 2, 9, 20), 101.0, 104.0, 100.0, 103.0, 200L),
                    OhlcCandle(istSec(2026, 11, 2, 9, 25), 103.0, 105.0, 102.0, 104.0, 300L),
                    OhlcCandle(istSec(2026, 11, 2, 9, 30), 104.0, 106.0, 103.0, 105.0, 400L)
                )
                val resampled15m = TechnicalIndicators.resampleIntradayCandles(bars5m, 900L)
                assertEquals(2, resampled15m.size)
                assertEquals(600L, resampled15m[0].volume) // 09:15 + 09:20 + 09:25
                assertEquals(400L, resampled15m[1].volume) // 09:30 bucket
            }

            // Verify ensureIstDefaultTimeZone synchronizes simulator process default timezone to Asia/Kolkata
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            MarketHoursUtil.ensureIstDefaultTimeZone()
            assertEquals("Asia/Kolkata", TimeZone.getDefault().id)
        } finally {
            TimeZone.setDefault(originalDefault)
        }
    }
}
