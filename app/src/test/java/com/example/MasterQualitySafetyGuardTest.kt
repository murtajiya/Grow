package com.example

import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityStockStatus
import com.example.data.repository.MasterQualityRepository
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.IntradayStock
import com.example.domain.model.StockMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterQualitySafetyGuardTest {

    private fun sampleStock(
        symbol: String,
        marketCapCr: Long = 5000L,
        pe: Double = 20.0,
        roe: Double = 18.0
    ): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            ticker = symbol.substringBefore('.'),
            companyName = if (marketCapCr > 0L) "Co $symbol" else "",
            sector = if (marketCapCr > 0L) "IT" else "",
            exchange = if (symbol.endsWith(".BO")) "BSE" else "NSE",
            marketCapCategory = com.example.domain.model.MarketCapCategory.MID,
            marketCapCr = marketCapCr,
            fundamentals = FundamentalMetrics(
                qoqGrowthPct = 0.0,
                qoqYoyGrowthPct = 0.0,
                ttmGrowthPct = 0.0,
                yoyGrowthPct = 0.0,
                peRatio = pe,
                roePct = roe
            )
        ),
        lastPrice = 100.0,
        previousClose = 99.0,
        openPrice = 99.5,
        dayHigh = 101.0,
        dayLow = 98.5,
        week52High = 120.0,
        week52Low = 80.0,
        volume = 100_000L,
        weekAvgVolume = 80_000L,
        volumeVsWeekAvgPercent = 25.0,
        downFrom52WHighPercent = -16.6,
        upFrom52WLowPercent = 25.0,
        change = 1.0,
        changePercent = 1.01,
        candles = emptyList(),
        technicals = com.example.domain.model.TechnicalSummary(
            rsi14 = 50.0,
            macdLine = 0.0,
            macdSignal = 0.0,
            macdHistogram = 0.0,
            isMacdBullish = false,
            vwap = 100.0,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.0,
            pivots = com.example.domain.model.PivotLevels(100.0, 102.0, 104.0, 98.0, 96.0),
            primarySignal = com.example.domain.model.IntradaySignal.CONSOLIDATING,
            technicalScore = 50,
            technicalRating = com.example.domain.model.ScoreRating.NEUTRAL
        ),
        fundamentalSummary = com.example.domain.model.FundamentalSummary(
            metrics = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = pe, roePct = roe),
            fundamentalScore = 50,
            fundamentalRating = com.example.domain.model.ScoreRating.NEUTRAL
        ),
        lastUpdatedMillis = 0L
    )

    private fun cachedRow(
        symbol: String,
        marketCapCr: Long,
        pe: Double,
        roe: Double,
        salesGrowth: Double? = 15.0,
        profitGrowth: Double? = 20.0,
        opm: Double? = 18.0
    ): QualityFundamentalStock = QualityFundamentalStock(
        symbol = symbol,
        ticker = symbol.substringBefore('.'),
        companyName = "Cached $symbol",
        sector = "Pharma",
        marketCapCr = marketCapCr,
        pe = pe,
        eps = null,
        sharesOutstanding = null,
        roe = roe,
        roce = 22.0,
        salesGrowth = salesGrowth,
        profitGrowth = profitGrowth,
        qoqGrowthPct = 8.0,
        qoqYoyGrowthPct = 12.0,
        ttmGrowthPct = 14.0,
        yoyGrowthPct = 15.0,
        opm = opm,
        npm = 12.0,
        ebitda = 20.0,
        marginDeltaPct = 1.5,
        promoterHolding = 60.0,
        fiiHolding = 15.0,
        diiHolding = 10.0,
        promoterQoqPct = 0.2,
        fiiQoqPct = 0.3,
        diiQoqPct = 0.1,
        pdfLatestPct = 85.0,
        pdfQoqPct = 0.6,
        return1W = 2.0,
        return1M = 5.0,
        return3M = 12.0,
        return6M = 18.0,
        return1Y = 30.0,
        return5Y = 120.0,
        fsScore = 75,
        rsScore = 72,
        msScore = 70,
        ssScore = 70,
        lastRefreshedDate = "2026-12-26",
        evaluatedAtMillis = 1_000L,
        status = QualityStockStatus.ACTIVE
    )

    @Test
    fun shouldAbortOverwrite_blocksPartialUniverseZeroActiveAndCollapsedDrop() {
        // The exact bug scenario: 2 evaluated, 1 active (VIJAYA), previously 647 active
        assertTrue(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 2, newActiveCount = 1, previousActiveCount = 647))
        // Partial universe < 1000
        assertTrue(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 999, newActiveCount = 500, previousActiveCount = 647))
        // Zero active matches
        assertTrue(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 1405, newActiveCount = 0, previousActiveCount = 647))
        // Drop below 20% of previous >= 50 active
        assertTrue(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 1405, newActiveCount = 129, previousActiveCount = 647))

        // Valid full-universe runs allowed
        assertFalse(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 1405, newActiveCount = 130, previousActiveCount = 647))
        assertFalse(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 1405, newActiveCount = 640, previousActiveCount = 647))
        assertFalse(MasterQualityRepository.shouldAbortOverwrite(evaluatedUniverseCount = 1405, newActiveCount = 5, previousActiveCount = 0))
    }

    @Test
    fun buildAbortMessage_matchesExpectedTextForPartialUniverse() {
        val msg = MasterQualityRepository.buildAbortMessage(
            evaluatedUniverseCount = 2,
            totalExpectedCount = 1056,
            previousActiveCount = 647,
            newActiveCount = 1
        )
        assertEquals(
            "Scan aborted: only 2/1056 stocks evaluated. Previous Master Quality list kept safe.",
            msg
        )
    }

    @Test
    fun deduplicateAndSortUniverse_isDeterministicAndPrefersNse() {
        val a = listOf(
            sampleStock("VIJAYA.BO"),
            sampleStock("TCS.NS"),
            sampleStock("VIJAYA.NS"),
            sampleStock("INFY.NS")
        )
        val b = a.reversed()
        val dedupA = MasterQualityRepository.deduplicateAndSortUniverse(a).map { it.metadata.symbol }
        val dedupB = MasterQualityRepository.deduplicateAndSortUniverse(b).map { it.metadata.symbol }
        assertEquals(listOf("INFY.NS", "TCS.NS", "VIJAYA.NS"), dedupA)
        assertEquals(dedupA, dedupB)
    }

    @Test
    fun hydrateStockForMasterScan_fillsMissingFromRoomAndIgnoresStubs() {
        val liveMissing = sampleStock("VIJAYA.NS", marketCapCr = 0L, pe = 0.0, roe = 0.0)
        val realCached = cachedRow("VIJAYA.NS", marketCapCr = 9500L, pe = 42.0, roe = 21.0)
        val hydrated = MasterQualityRepository.hydrateStockForMasterScan(liveMissing, realCached)
        assertEquals(9500L, hydrated.metadata.marketCapCr)
        assertEquals(42.0, hydrated.metadata.fundamentals.peRatio, 1e-6)
        assertEquals(21.0, hydrated.metadata.fundamentals.roePct, 1e-6)
        assertEquals(18.0, hydrated.marginSummary.opmPct ?: 0.0, 1e-6)
        assertTrue(hydrated.returnSummary.hasAnyMultiPeriodData)
        assertEquals(0.6, hydrated.shareholdingPdf?.qoqChangePct ?: 0.0, 1e-6)

        val liveRich = sampleStock("TCS.NS", marketCapCr = 120000L, pe = 28.0, roe = 45.0)
        val stubCached = cachedRow(
            symbol = "TCS.NS",
            marketCapCr = 0L,
            pe = 0.0,
            roe = 0.0,
            salesGrowth = null,
            profitGrowth = null,
            opm = null
        ).copy(
            npm = null,
            ebitda = null,
            return1W = null,
            return1M = null,
            return1Y = null,
            promoterQoqPct = null,
            fiiQoqPct = null,
            diiQoqPct = null,
            pdfQoqPct = null
        )
        val notClobbered = MasterQualityRepository.hydrateStockForMasterScan(liveRich, stubCached)
        assertEquals(120000L, notClobbered.metadata.marketCapCr)
        assertEquals(28.0, notClobbered.metadata.fundamentals.peRatio, 1e-6)
        assertEquals(45.0, notClobbered.metadata.fundamentals.roePct, 1e-6)
    }
}
