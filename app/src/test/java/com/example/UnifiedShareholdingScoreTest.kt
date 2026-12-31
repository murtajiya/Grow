package com.example

import com.example.domain.indicator.ShareholdingScoreCalculator
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.IntradayStock
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.StockMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedShareholdingScoreTest {

    @After
    fun tearDown() {
        UnifiedScoreEngine.clearCache()
    }

    @Test
    fun subScore_matchesLinearPureQoqMapping() {
        assertEquals(75.0, UnifiedScoreEngine.shareholdingSubScore(0.5), 1e-6)
        assertEquals(100.0, UnifiedScoreEngine.shareholdingSubScore(1.0), 1e-6)
        assertEquals(50.0, UnifiedScoreEngine.shareholdingSubScore(0.0), 1e-6)
        assertEquals(25.0, UnifiedScoreEngine.shareholdingSubScore(-0.5), 1e-6)
        assertEquals(0.0, UnifiedScoreEngine.shareholdingSubScore(-1.0), 1e-6)
        assertEquals(100.0, UnifiedScoreEngine.shareholdingSubScore(5.0), 1e-6)
        assertEquals(0.0, UnifiedScoreEngine.shareholdingSubScore(-5.0), 1e-6)
    }

    @Test
    fun computeShareholdingScore_usesEqual25PercentWeightsAndCombinedFPct() {
        // All non-negative [0.5, 0.5, 0.0] and fPctQoq=+1.0 >= 0.0 => 100 (Very Strong), ignoring pdfQoq when all 3 splits present
        val score = UnifiedScoreEngine.computeShareholdingScore(
            promoterQoq = 0.5,
            fiiQoq = 0.5,
            diiQoq = 0.0,
            pdfQoq = 99.0
        )
        assertEquals(100, score)

        // Neutral case: all 0.0% => allNonNeg && fPct >= 0.0 => 100
        assertEquals(
            100,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 0.0,
                fiiQoq = 0.0,
                diiQoq = 0.0
            )
        )

        // Weak case: all negative and fPct < -0.80 => 15 (Weak)
        assertEquals(
            15,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = -3.0,
                fiiQoq = -2.0,
                diiQoq = -1.5
            )
        )
        assertEquals(
            100,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 3.0,
                fiiQoq = 2.0,
                diiQoq = 1.5
            )
        )
    }

    @Test
    fun computeShareholdingScore_renormalizesNullComponentsAndReturnsNullWhenAllMissing() {
        // Only promoter=+0.5 => allNonNeg && fPct>=0 -> 100
        assertEquals(
            100,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 0.5,
                fiiQoq = null,
                diiQoq = null,
                pdfQoq = null
            )
        )

        // promoter=+0.5, fii=-0.5 => posCount=1, fPct=0.0 >= -0.50 -> 60 (Stable)
        assertEquals(
            60,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 0.5,
                fiiQoq = -0.5,
                diiQoq = null,
                pdfQoq = null
            )
        )

        // All missing => null
        assertNull(
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = null,
                fiiQoq = null,
                diiQoq = null,
                pdfQoq = null
            )
        )
    }

    @Test
    fun calculator_preservesDiiLatestPctAndIgnoresPlaceholderZeroPdf() {
        val metric = ShareholdingPdfMetric(
            latestPdfPct = 65.0,
            previousPdfPct = 64.0,
            qoqChangePct = 1.0,
            promoterLatestPct = 50.0,
            fiiLatestPct = 10.0,
            diiLatestPct = 5.0,
            promoterQoqPct = 0.5,
            fiiQoqPct = 0.5,
            diiQoqPct = 0.0
        )
        val summary = ShareholdingScoreCalculator.evaluate(metric)
        assertTrue(summary.hasData)
        assertEquals(100, summary.score)
        assertEquals(5.0, summary.diiLatestPct ?: -1.0, 1e-6)
        assertEquals(0.0, summary.diiQoqPct ?: -1.0, 1e-6)
        assertEquals(1.0, summary.pdfQoqPct ?: -1.0, 1e-6)

        val placeholder = ShareholdingPdfMetric(
            latestPdfPct = 0.0,
            previousPdfPct = 0.0,
            qoqChangePct = 0.0,
            promoterLatestPct = 52.0
        )
        val placeholderSummary = ShareholdingScoreCalculator.evaluate(placeholder)
        assertFalse(placeholderSummary.hasData)
        assertNull(placeholderSummary.pdfQoqPct)
    }

    @Test
    fun resolveOrCompute_refreshesStaleNullSsWhenShareholdingPdfArrives() {
        val baseStock = IntradayStock(
            metadata = StockMetadata(
                symbol = "INFY.NS",
                ticker = "INFY",
                companyName = "Infosys",
                sector = "IT",
                marketCapCategory = com.example.domain.model.MarketCapCategory.LARGE,
                marketCapCr = 500_000L,
                exchange = "NSE",
                fundamentals = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 25.0, roePct = 28.0)
            ),
            lastPrice = 1500.0,
            previousClose = 1490.0,
            openPrice = 1495.0,
            dayHigh = 1510.0,
            dayLow = 1485.0,
            week52High = 1700.0,
            week52Low = 1200.0,
            volume = 100_000L,
            weekAvgVolume = 90_000L,
            volumeVsWeekAvgPercent = 11.1,
            downFrom52WHighPercent = -11.8,
            upFrom52WLowPercent = 25.0,
            change = 10.0,
            changePercent = 0.67,
            candles = emptyList(),
            technicals = com.example.domain.model.TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = false,
                vwap = 1500.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = com.example.domain.model.PivotLevels(1500.0, 1520.0, 1540.0, 1480.0, 1460.0),
                primarySignal = com.example.domain.model.IntradaySignal.CONSOLIDATING,
                technicalScore = 50,
                technicalRating = com.example.domain.model.ScoreRating.NEUTRAL
            ),
            fundamentalSummary = com.example.domain.model.FundamentalSummary(
                metrics = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 25.0, roePct = 28.0),
                fundamentalScore = 50,
                fundamentalRating = com.example.domain.model.ScoreRating.NEUTRAL
            ),
            lastUpdatedMillis = 0L
        )
        val initial = UnifiedScoreEngine.compute(baseStock, publishToCache = true)
        assertNull(initial.ssScore)

        val enrichedStock = baseStock.copy(
            shareholdingPdf = ShareholdingPdfMetric(
                latestPdfPct = 70.0,
                previousPdfPct = 69.0,
                qoqChangePct = 1.0,
                promoterQoqPct = 0.5,
                fiiQoqPct = 0.5,
                diiQoqPct = 0.0,
                promoterLatestPct = 15.0,
                fiiLatestPct = 35.0,
                diiLatestPct = 20.0
            )
        )
        val refreshed = UnifiedScoreEngine.resolveOrCompute(
            stock = enrichedStock,
            scoresMap = mapOf("INFY.NS" to initial)
        )
        assertNotNull(refreshed.ssScore)
        assertEquals(100, refreshed.ssScore)
        assertEquals(1.0, refreshed.ssSummary.pdfQoqPct ?: -1.0, 1e-6)
    }
}
