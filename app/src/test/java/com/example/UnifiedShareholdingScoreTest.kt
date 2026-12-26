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
        // promoter=+0.5 (75), fii=+0.5 (75), dii=0.0 (50), fPct=+1.0 (100) => average 75
        val score = UnifiedScoreEngine.computeShareholdingScore(
            promoterQoq = 0.5,
            fiiQoq = 0.5,
            diiQoq = 0.0,
            pdfQoq = 99.0 // ignored because all 3 splits are present
        )
        assertEquals(75, score)

        // Neutral case: all 0.0% => 50
        assertEquals(
            50,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 0.0,
                fiiQoq = 0.0,
                diiQoq = 0.0
            )
        )

        // Clamped low and high
        assertEquals(
            0,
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
        // Only promoter=+0.5 => 75
        assertEquals(
            75,
            UnifiedScoreEngine.computeShareholdingScore(
                promoterQoq = 0.5,
                fiiQoq = null,
                diiQoq = null,
                pdfQoq = null
            )
        )

        // promoter=+0.5 (75), fii=-0.5 (25), dii=null, pdf=null => avg 50
        assertEquals(
            50,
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
        assertEquals(75, summary.score)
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
                exchange = "NSE"
            ),
            lastPrice = 1500.0,
            previousClose = 1490.0,
            change = 10.0,
            changePercent = 0.67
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
        assertEquals(75, refreshed.ssScore)
        assertEquals(1.0, refreshed.ssSummary.pdfQoqPct ?: -1.0, 1e-6)
    }
}
