package com.example

import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityStockStatus
import com.example.data.remote.ScannerColumns
import com.example.data.repository.MasterQualityRepository
import com.example.domain.indicator.LEGACY_QUALITY_FUNDAMENTAL_SCREENER_ID
import com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
import com.example.domain.indicator.MASTER_QUALITY_SCREENER_NAME
import com.example.domain.indicator.defaultMasterQualityScreener
import com.example.domain.indicator.pinAndNormalizeMasterScreener
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreSummary
import com.example.domain.model.PivotLevels
import com.example.domain.model.ReturnScoreSummary
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerBasePool
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterQualityScreenerTest {

    @Test
    fun defaultMasterQualityScreener_isPinnedNonDeletableWithExactRules() {
        val master = defaultMasterQualityScreener(createdAtMillis = 100L)
        assertEquals(MASTER_QUALITY_SCREENER_ID, master.id)
        assertEquals(MASTER_QUALITY_SCREENER_NAME, master.name)
        assertTrue(master.isSystemMaster)
        assertFalse(master.canDelete)
        assertEquals(ScreenerBasePool.FULL_UNIVERSE, master.basePoolMode)

        val groups = master.conditionConfig.filterGroups
        assertEquals(2, groups.size)
        assertEquals(ConditionMatchMode.ALL, groups[0].matchMode)
        assertEquals(ConditionMatchMode.AT_LEAST_N, groups[1].matchMode)
        assertEquals(2, groups[1].minPassN)

        val ema = groups[1].conditions.first { it.type == ScreenerConditionType.PRICE_VS_MA }
        val rules = ema.priceVsMaRules.orEmpty()
        assertEquals(8, rules.size)
        assertEquals(6, ema.priceVsMaMinMatchCount)
        assertEquals(listOf(5, 10, 20, 30, 50, 100, 150, 200), rules.map { it.period })
    }

    @Test
    fun pinAndNormalizeMasterScreener_removesLegacyDuplicateAndPinsMasterFirst() {
        val legacy = SavedScreener(id = LEGACY_QUALITY_FUNDAMENTAL_SCREENER_ID, name = "Quality Fundamental")
        val custom = SavedScreener(id = "custom_1", name = "My Momentum", sortOrder = 0)
        val result = pinAndNormalizeMasterScreener(listOf(custom, legacy))
        assertEquals(2, result.size)
        assertEquals(MASTER_QUALITY_SCREENER_ID, result[0].id)
        assertTrue(result[0].isSystemMaster)
        assertFalse(result[0].canDelete)
        assertEquals("custom_1", result[1].id)
        assertEquals(ScreenerBasePool.MASTER_QUALITY, result[1].basePoolMode)
    }

    @Test
    fun liveFastColumnResolution_matchesPriceVolumeAndOhlcIndices() {
        val cols = ScannerColumns.LiveFast.columns
        val minCols = ScannerColumns.LiveFast.minimalColumns
        assertEquals(ScannerColumns.LiveFast.CLOSE, ScannerColumns.LiveFast.resolveIndex(cols, "close", -1))
        assertEquals(ScannerColumns.LiveFast.OPEN, ScannerColumns.LiveFast.resolveIndex(cols, "open", -1))
        assertEquals(ScannerColumns.LiveFast.HIGH, ScannerColumns.LiveFast.resolveIndex(cols, "high", -1))
        assertEquals(ScannerColumns.LiveFast.LOW, ScannerColumns.LiveFast.resolveIndex(cols, "low", -1))
        assertEquals(ScannerColumns.LiveFast.CHANGE_PCT, ScannerColumns.LiveFast.resolveIndex(cols, "change", -1))
        assertEquals(ScannerColumns.LiveFast.VOLUME, ScannerColumns.LiveFast.resolveIndex(cols, "volume", -1))
        assertEquals(ScannerColumns.LiveFast.CLOSE, ScannerColumns.LiveFast.resolveIndex(minCols, "close", -1))
        assertEquals(ScannerColumns.LiveFast.VOLUME, ScannerColumns.LiveFast.resolveIndex(minCols, "volume", -1))
    }

    @Test
    fun computeMergedEntries_marksFailingPreviouslyActiveAsRemoved() {
        val oldActive = QualityFundamentalStock(
            symbol = "OLD.NS",
            ticker = "OLD",
            companyName = "Old Co",
            sector = "IT",
            marketCapCr = 5000L,
            pe = 20.0,
            eps = 5.0,
            sharesOutstanding = 500_000_000.0,
            roe = 18.0,
            roce = 22.0,
            salesGrowth = 12.0,
            profitGrowth = 15.0,
            qoqGrowthPct = 6.0,
            qoqYoyGrowthPct = 12.0,
            ttmGrowthPct = 14.0,
            yoyGrowthPct = 16.0,
            opm = 18.0,
            npm = 12.0,
            ebitda = 21.0,
            marginDeltaPct = 1.2,
            promoterHolding = 60.0,
            fiiHolding = 10.0,
            diiHolding = 12.0,
            promoterQoqPct = 0.2,
            fiiQoqPct = 0.5,
            diiQoqPct = 0.3,
            pdfLatestPct = 82.0,
            pdfQoqPct = 1.0,
            return1W = 3.0,
            return1M = 12.0,
            return3M = 15.0,
            return6M = 20.0,
            return1Y = 35.0,
            return5Y = 300.0,
            fsScore = 80,
            rsScore = 78,
            msScore = 76,
            ssScore = 72,
            lastRefreshedDate = "2026-12-24",
            evaluatedAtMillis = 1L,
            status = QualityStockStatus.ACTIVE
        )
        val newStock = dummyStock("NEW.NS", "NEW", price = 250.0)
        val merged = MasterQualityRepository.computeMergedEntries(
            existingEntries = listOf(oldActive),
            passingStocks = listOf(newStock),
            stockBySymbol = mapOf("NEW.NS" to newStock),
            passingSymbols = setOf("NEW.NS"),
            scanDateIst = "2026-12-25",
            nowMillis = 2L
        )
        val bySym = merged.associateBy { it.symbol }
        assertEquals(QualityStockStatus.ACTIVE, bySym.getValue("NEW.NS").status)
        assertEquals(QualityStockStatus.REMOVED, bySym.getValue("OLD.NS").status)
    }

    @Test
    fun overlayCachedFundamentals_keepsLivePriceAndAppliesCachedMetrics() {
        val cached = QualityFundamentalStock(
            symbol = "TCS.NS",
            ticker = "TCS",
            companyName = "TCS Ltd",
            sector = "IT",
            marketCapCr = 120_000L,
            pe = 28.0,
            eps = 100.0,
            sharesOutstanding = 400_000_000.0,
            roe = 45.0,
            roce = 50.0,
            salesGrowth = 11.0,
            profitGrowth = 14.0,
            qoqGrowthPct = 5.5,
            qoqYoyGrowthPct = 11.0,
            ttmGrowthPct = 12.0,
            yoyGrowthPct = 13.0,
            opm = 25.0,
            npm = 19.0,
            ebitda = 27.0,
            marginDeltaPct = 0.8,
            promoterHolding = 72.0,
            fiiHolding = 12.0,
            diiHolding = 10.0,
            promoterQoqPct = 0.0,
            fiiQoqPct = 0.4,
            diiQoqPct = 0.2,
            pdfLatestPct = 94.0,
            pdfQoqPct = 0.6,
            return1W = 4.0,
            return1M = 11.0,
            return3M = 14.0,
            return6M = 18.0,
            return1Y = 26.0,
            return5Y = 280.0,
            fsScore = 88,
            rsScore = 80,
            msScore = 85,
            ssScore = 79,
            lastRefreshedDate = "2026-12-25",
            evaluatedAtMillis = 10L,
            status = QualityStockStatus.ACTIVE
        )
        val live = dummyStock("TCS.NS", "TCS", price = 3000.0)
        val overlaid = MasterQualityRepository.overlayCachedFundamentals(live, cached)
        assertEquals(3000.0, overlaid.lastPrice, 0.001)
        assertEquals(30.0, overlaid.metadata.fundamentals.peRatio, 0.01) // 3000 / 100
        assertEquals(88, overlaid.fundamentalSummary.fundamentalScore)
        assertEquals(85, overlaid.marginSummary.score)
        assertEquals(80, overlaid.returnSummary.returnScore)
        assertEquals(25.0, overlaid.marginSummary.opmPct ?: 0.0, 0.001)
    }

    private fun dummyStock(symbol: String, ticker: String, price: Double): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            ticker = ticker,
            companyName = ticker,
            sector = "IT",
            marketCapCategory = com.example.domain.model.MarketCapCategory.LARGE,
            marketCapCr = 10_000L,
            fundamentals = FundamentalMetrics(
                qoqGrowthPct = 0.0,
                qoqYoyGrowthPct = 0.0,
                ttmGrowthPct = 0.0,
                yoyGrowthPct = 0.0,
                peRatio = 10.0,
                roePct = 10.0
            )
        ),
        lastPrice = price,
        previousClose = price,
        openPrice = price,
        dayHigh = price,
        dayLow = price,
        week52High = price,
        week52Low = price,
        volume = 100_000L,
        weekAvgVolume = 100_000L,
        volumeVsWeekAvgPercent = 0.0,
        downFrom52WHighPercent = 0.0,
        upFrom52WLowPercent = 0.0,
        change = 0.0,
        changePercent = 0.0,
        candles = emptyList(),
        technicals = TechnicalSummary(
            rsi14 = 50.0,
            macdLine = 0.0,
            macdSignal = 0.0,
            macdHistogram = 0.0,
            isMacdBullish = false,
            vwap = price,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.0,
            pivots = PivotLevels(price, price, price, price, price),
            primarySignal = IntradaySignal.CONSOLIDATING,
            technicalScore = 50,
            technicalRating = ScoreRating.NEUTRAL
        ),
        fundamentalSummary = FundamentalSummary(
            metrics = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, 10.0, 10.0),
            fundamentalScore = 50,
            fundamentalRating = ScoreRating.NEUTRAL
        ),
        lastUpdatedMillis = 0L,
        returnSummary = ReturnScoreSummary(),
        marginSummary = MarginScoreSummary()
    )
}
