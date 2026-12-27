package com.example

import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityStockStatus
import com.example.data.repository.FundamentalGrowthBackfillEngine
import com.example.domain.model.FinancialPeriodPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FundamentalGrowthBackfillTest {

    private fun sampleRow(
        opQoy: Double? = null,
        opTtm: Double? = null,
        opYoy: Double? = null,
        patTtm: Double? = null,
        backfilledAt: Long = 0L
    ) = QualityFundamentalStock(
        symbol = "INFY.NS",
        ticker = "INFY",
        companyName = "Infosys",
        sector = "IT",
        marketCapCr = 650_000L,
        pe = 25.0,
        eps = 60.0,
        sharesOutstanding = 4_000_000_000.0,
        roe = 30.0,
        roce = 35.0,
        salesGrowth = 12.0,
        profitGrowth = 10.0,
        qoqGrowthPct = 3.0,
        qoqYoyGrowthPct = 11.0,
        ttmGrowthPct = 12.0,
        yoyGrowthPct = 10.0,
        opm = 21.0,
        npm = 16.0,
        ebitda = 24.0,
        marginDeltaPct = 0.5,
        promoterHolding = 15.0,
        fiiHolding = 34.0,
        diiHolding = 36.0,
        promoterQoqPct = 0.0,
        fiiQoqPct = 0.4,
        diiQoqPct = 0.2,
        pdfLatestPct = 85.0,
        pdfQoqPct = 0.6,
        return1W = 1.0,
        return1M = 2.0,
        return3M = 5.0,
        return6M = 8.0,
        return1Y = 18.0,
        return5Y = 95.0,
        fsScore = 72,
        rsScore = 68,
        msScore = 74,
        ssScore = 70,
        lastRefreshedDate = "2026-12-27",
        evaluatedAtMillis = 1_798_360_000_000L,
        status = QualityStockStatus.ACTIVE,
        opProfitQoyPct = opQoy,
        opProfitTtmPct = opTtm,
        opProfitYoyPct = opYoy,
        patTtmPct = patTtm,
        growthBackfilledAtMillis = backfilledAt
    )

    @Test
    fun mergeMissingCells_preservesExistingNonNullAndFillsOnlyNulls() {
        val existing = sampleRow(
            opQoy = 14.5,
            opTtm = null,
            opYoy = 18.2,
            patTtm = null
        )
        val patch = FundamentalGrowthBackfillEngine.GrowthPatch(
            opProfitQoyPct = 99.9,   // must NOT overwrite existing 14.5
            opProfitTtmPct = 16.0,   // must fill null
            opProfitYoyPct = null,   // must NOT overwrite existing 18.2
            patTtmPct = 12.4,        // must fill null
            opProfitQoqPct = 4.2,
            patQoqPct = 3.1
        )
        val merged = FundamentalGrowthBackfillEngine.mergeMissingCells(existing, patch)
        assertEquals(14.5, merged.opProfitQoyPct!!, 1e-6)
        assertEquals(16.0, merged.opProfitTtmPct!!, 1e-6)
        assertEquals(18.2, merged.opProfitYoyPct!!, 1e-6)
        assertEquals(12.4, merged.patTtmPct!!, 1e-6)
        assertEquals(4.2, merged.opProfitQoqPct!!, 1e-6)
        assertEquals(3.1, merged.patQoqPct!!, 1e-6)
        assertNull(merged.patQoyPct)
    }

    @Test
    fun computeGrowthFromSeries_computesExactQoyYoyAndTtmFallback() {
        val day = 86_400L
        val qBase = 1_760_000_000L
        // 5 quarterly points (enough for QOQ and QOY, fewer than 8 so TTM falls back to FY YoY)
        val qOp = listOf(
            FinancialPeriodPoint(qBase, 120.0),
            FinancialPeriodPoint(qBase - 91 * day, 100.0),
            FinancialPeriodPoint(qBase - 182 * day, 105.0),
            FinancialPeriodPoint(qBase - 273 * day, 95.0),
            FinancialPeriodPoint(qBase - 365 * day, 100.0)
        )
        val aOp = listOf(
            FinancialPeriodPoint(qBase, 440.0),
            FinancialPeriodPoint(qBase - 365 * day, 400.0)
        )
        val aPat = listOf(
            FinancialPeriodPoint(qBase, 230.0),
            FinancialPeriodPoint(qBase - 365 * day, 200.0)
        )
        val patch = FundamentalGrowthBackfillEngine.computeGrowthFromSeries(
            annualOperatingIncome = aOp,
            quarterlyOperatingIncome = qOp,
            annualNetIncome = aPat,
            quarterlyNetIncome = emptyList()
        )
        assertNotNull(patch.opProfitQoqPct)
        assertEquals(20.0, patch.opProfitQoqPct!!, 0.01) // (120-100)/100
        assertEquals(20.0, patch.opProfitQoyPct!!, 0.01) // (120-100)/100
        assertEquals(10.0, patch.opProfitYoyPct!!, 0.01) // (440-400)/400
        assertEquals(10.0, patch.opProfitTtmPct!!, 0.01) // annual fallback when <8q
        assertEquals(15.0, patch.patYoyPct!!, 0.01)      // (230-200)/200
        assertEquals(15.0, patch.patTtmPct!!, 0.01)      // annual fallback
    }

    @Test
    fun needsNetworkBackfill_respectsTargetCellsAndDailyTtl() {
        val now = 1_798_360_000_000L
        val complete = sampleRow(opQoy = 1.0, opTtm = 2.0, opYoy = 3.0, patTtm = 4.0)
        assertFalse(FundamentalGrowthBackfillEngine.needsAnyTargetCell(complete))
        assertFalse(FundamentalGrowthBackfillEngine.needsNetworkBackfill(complete, now))

        val missingRecentlyTried = sampleRow(opQoy = null, backfilledAt = now - 3_600_000L)
        assertTrue(FundamentalGrowthBackfillEngine.needsAnyTargetCell(missingRecentlyTried))
        assertFalse(FundamentalGrowthBackfillEngine.needsNetworkBackfill(missingRecentlyTried, now))

        val missingStale = sampleRow(opQoy = null, backfilledAt = now - 25L * 3_600_000L)
        assertTrue(FundamentalGrowthBackfillEngine.needsNetworkBackfill(missingStale, now))
    }
}
