package com.example

import com.example.domain.indicator.DEFAULT_RISK_FREE_RATE_PCT
import com.example.domain.indicator.FiveBandSignal
import com.example.domain.indicator.FreshnessStatusBadge
import com.example.domain.indicator.HolisticValuationVerdict
import com.example.domain.indicator.PortfolioRiskAndValuationMath
import com.example.domain.indicator.RiskTier
import com.example.domain.model.OhlcCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PortfolioRiskAndValuationMathTest {

    private fun buildSyntheticDailyCandles(
        count: Int,
        startPrice: Double = 100.0,
        dailyPctPattern: List<Double>,
        nowMillis: Long
    ): List<OhlcCandle> {
        val list = ArrayList<OhlcCandle>(count)
        var price = startPrice
        val endSec = nowMillis / 1000L
        val startSec = endSec - (count.toLong() * 86_400L)
        for (i in 0 until count) {
            val pct = dailyPctPattern[i % dailyPctPattern.size]
            val open = price
            val close = price * (1.0 + pct / 100.0)
            val high = maxOf(open, close) * 1.01
            val low = minOf(open, close) * 0.99
            list.add(
                OhlcCandle(
                    timestampSec = startSec + (i.toLong() * 86_400L),
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = 100_000L
                )
            )
            price = close
        }
        return list
    }

    @Test
    fun defaultRiskFreeRate_isSixPointFivePercent() {
        assertEquals(6.5, DEFAULT_RISK_FREE_RATE_PCT, 1e-6)
    }

    @Test
    fun computeStockRiskMetrics_insufficientHistory_returnsNullWithReason() {
        val now = 1_767_118_000_000L
        val shortCandles = buildSyntheticDailyCandles(10, dailyPctPattern = listOf(0.5, -0.3), nowMillis = now)
        val res = PortfolioRiskAndValuationMath.computeStockRiskMetrics(
            stockCandles = shortCandles,
            benchmarkReturns = emptyMap(),
            nowMillis = now
        )
        assertNull(res.sharpeRatio)
        assertNull(res.sortinoRatio)
        assertNull(res.var95DailyPct)
        assertNull(res.annualizedVolatilityPct)
        assertNotNull(res.missingReason)
        assertTrue(res.missingReason!!.contains("daily bars", ignoreCase = true))
    }

    @Test
    fun computeStockRiskMetrics_sufficientHistory_computesValidBoundsAndConfigurableRf() {
        val now = 1_767_118_000_000L
        val stockCandles = buildSyntheticDailyCandles(
            count = 120,
            dailyPctPattern = listOf(0.8, -0.4, 0.6, -0.2, 0.3, -0.5, 0.9),
            nowMillis = now
        )
        val benchCandles = buildSyntheticDailyCandles(
            count = 120,
            dailyPctPattern = listOf(0.5, -0.2, 0.3, -0.1, 0.2, -0.3, 0.4),
            nowMillis = now
        )
        val benchReturns = PortfolioRiskAndValuationMath.computeDailyReturns(
            PortfolioRiskAndValuationMath.extractOneYearDailyCloses(benchCandles, now)
        )

        val rLowRf = PortfolioRiskAndValuationMath.computeStockRiskMetrics(
            stockCandles = stockCandles,
            benchmarkReturns = benchReturns,
            riskFreeRatePct = 4.0,
            nowMillis = now
        )
        val rDefaultRf = PortfolioRiskAndValuationMath.computeStockRiskMetrics(
            stockCandles = stockCandles,
            benchmarkReturns = benchReturns,
            riskFreeRatePct = 6.5,
            nowMillis = now
        )

        assertNotNull(rDefaultRf.beta)
        assertNotNull(rDefaultRf.alphaAnnualizedPct)
        assertNotNull(rDefaultRf.annualizedVolatilityPct)
        assertNotNull(rDefaultRf.dailyStdDevPct)
        assertNotNull(rDefaultRf.downsideDeviationPct)
        assertNotNull(rDefaultRf.maxDrawdownPct)
        assertNotNull(rDefaultRf.sharpeRatio)
        assertNotNull(rDefaultRf.sortinoRatio)
        assertNotNull(rDefaultRf.var95DailyPct)
        assertNotNull(rDefaultRf.atr14)
        assertNotNull(rDefaultRf.atr14Pct)
        assertNotNull(rDefaultRf.benchmarkCorrelation)
        assertTrue(rDefaultRf.benchmarkCorrelation!! in -1.0..1.0)
        assertTrue(rDefaultRf.var95DailyPct!! >= 0.0)
        assertTrue(rLowRf.sharpeRatio!! > rDefaultRf.sharpeRatio!!)
        assertTrue(rDefaultRf.riskTier != RiskTier.UNAVAILABLE)
    }

    @Test
    fun fiveBandSignal_mapsRecommendationsAccurately() {
        assertEquals(FiveBandSignal.STRONG_BULLISH, FiveBandSignal.fromRecommendation(0.65, 10))
        assertEquals(FiveBandSignal.BULLISH, FiveBandSignal.fromRecommendation(0.25, 10))
        assertEquals(FiveBandSignal.NEUTRAL, FiveBandSignal.fromRecommendation(0.0, 10))
        assertEquals(FiveBandSignal.BEARISH, FiveBandSignal.fromRecommendation(-0.3, 10))
        assertEquals(FiveBandSignal.STRONG_BEARISH, FiveBandSignal.fromRecommendation(-0.7, 10))
    }

    @Test
    fun freshnessStatusBadge_classifiesCorrectly() {
        val now = 1_767_118_000_000L
        assertEquals(FreshnessStatusBadge.UNAVAILABLE, FreshnessStatusBadge.fromTimestamps(0L, true, 0L, now))
        assertEquals(FreshnessStatusBadge.LIVE, FreshnessStatusBadge.fromTimestamps(now - 5_000L, false, now - 5_000L, now))
        assertEquals(FreshnessStatusBadge.STALE, FreshnessStatusBadge.fromTimestamps(now - 40L * 86_400_000L, true, 0L, now))
    }

    @Test
    fun buildValuationIntelligence_missingMultiples_returnsUnavailableWithReasons() {
        val res = PortfolioRiskAndValuationMath.buildValuationIntelligence(
            peRatio = null,
            industryPe = null,
            peGapPct = null,
            peg = null,
            stock = null,
            deep = null
        )
        assertEquals(HolisticValuationVerdict.UNAVAILABLE, res.verdict)
        assertNull(res.forwardPe)
        assertNull(res.historicalPeRange)
        assertTrue(res.forwardPeReason.isNotBlank())
        assertTrue(res.historicalPeRangeReason.isNotBlank())
    }

    @Test
    fun pearsonCorrelation_identicalSeries_isOne() {
        val xs = List(40) { (it % 7 - 3) * 0.01 }
        val r = PortfolioRiskAndValuationMath.pearsonCorrelation(xs, xs)
        assertNotNull(r)
        assertTrue(abs(r!! - 1.0) < 1e-9)
    }

    @Test
    fun historicalVar95DailyPct_isNonNegative() {
        val returns = List(60) { i -> if (i % 10 == 0) -0.04 else 0.005 }
        val var95 = PortfolioRiskAndValuationMath.historicalVar95DailyPct(returns)
        assertNotNull(var95)
        assertTrue(var95!! >= 3.9)
    }
}
