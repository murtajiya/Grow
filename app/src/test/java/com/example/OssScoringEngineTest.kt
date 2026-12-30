package com.example

import com.example.domain.indicator.AttributeInput
import com.example.domain.indicator.FundamentalScoreEngine
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.OssBreakdownBuilder
import com.example.domain.indicator.OssWeights
import com.example.domain.indicator.ReturnScoreCalculator
import com.example.domain.indicator.ScreenerAttributeFilter
import com.example.domain.indicator.StockAttributeEngine
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class OssScoringEngineTest {

    @Before
    fun setUp() {
        UnifiedScoreEngine.resetOssWeights()
        UnifiedScoreEngine.clearCache()
    }

    @After
    fun tearDown() {
        UnifiedScoreEngine.resetOssWeights()
        UnifiedScoreEngine.clearCache()
    }

    private fun buildTrendCandles(
        count: Int,
        startPrice: Double,
        stepPerBar: Double,
        volumeBase: Long = 100_000L,
        lastVolumeMultiplier: Double = 1.0,
        baseTimeSec: Long = 1_700_000_000L
    ): List<OhlcCandle> = List(count) { idx ->
        val close = (startPrice + idx * stepPerBar).coerceAtLeast(10.0)
        val open = (close - stepPerBar * 0.4).coerceAtLeast(9.0)
        val high = maxOf(open, close) + abs(stepPerBar).coerceAtLeast(0.5)
        val low = (minOf(open, close) - abs(stepPerBar).coerceAtLeast(0.5)).coerceAtLeast(5.0)
        val vol = if (idx == count - 1) (volumeBase * lastVolumeMultiplier).toLong() else volumeBase
        OhlcCandle(
            timestampSec = baseTimeSec + idx * 86_400L,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = vol
        )
    }

    private fun makeMetrics(
        qoq: Double = 0.0,
        qoy: Double = 0.0,
        ttm: Double = 0.0,
        yoy: Double = 0.0,
        pe: Double = 20.0,
        roe: Double = 15.0,
        salesYoy: Double? = null,
        profitYoy: Double? = null,
        epsYoy: Double? = null,
        ebitdaYoy: Double? = null,
        opm: Double? = null,
        npm: Double? = null,
        de: Double? = null
    ): FundamentalMetrics = FundamentalMetrics(
        qoqGrowthPct = qoq,
        qoqYoyGrowthPct = qoy,
        ttmGrowthPct = ttm,
        yoyGrowthPct = yoy,
        peRatio = pe,
        roePct = roe,
        salesYoyGrowthPct = salesYoy,
        profitYoyGrowthPct = profitYoy,
        epsYoyGrowthPct = epsYoy,
        ebitdaYoyGrowthPct = ebitdaYoy,
        operatingMarginPct = opm,
        netMarginPct = npm,
        debtToEquity = de
    )

    private fun makeStock(
        symbol: String,
        price: Double,
        sector: String = "IT",
        metrics: FundamentalMetrics = makeMetrics(),
        dailyCandles: List<OhlcCandle> = emptyList()
    ): IntradayStock {
        val meta = StockMetadata(
            symbol = symbol,
            ticker = symbol,
            companyName = "$symbol Ltd",
            sector = sector,
            marketCapCategory = MarketCapCategory.LARGE,
            marketCapCr = 50_000L,
            fundamentals = metrics
        )
        val tech = TechnicalSummary(
            rsi14 = 55.0,
            macdLine = 0.5,
            macdSignal = 0.3,
            macdHistogram = 0.2,
            isMacdBullish = true,
            vwap = price,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.1,
            pivots = PivotLevels(price, price * 1.02, price * 1.04, price * 0.98, price * 0.96),
            primarySignal = IntradaySignal.CONSOLIDATING,
            technicalScore = 55,
            technicalRating = ScoreRating.NEUTRAL
        )
        return IntradayStock(
            metadata = meta,
            lastPrice = price,
            previousClose = price * 0.99,
            openPrice = price * 0.995,
            dayHigh = price * 1.01,
            dayLow = price * 0.98,
            week52High = price * 1.15,
            week52Low = price * 0.75,
            volume = 250_000L,
            weekAvgVolume = 200_000L,
            volumeVsWeekAvgPercent = 25.0,
            downFrom52WHighPercent = -13.0,
            upFrom52WLowPercent = 33.0,
            change = price * 0.01,
            changePercent = 1.0,
            candles = dailyCandles,
            technicals = tech,
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 60,
                fundamentalRating = ScoreRating.BUY
            ),
            lastUpdatedMillis = 1_700_000_000_000L,
            candlesByTimeframe = if (dailyCandles.isNotEmpty()) {
                mapOf(ChartTimeframe.D1 to dailyCandles)
            } else {
                emptyMap()
            }
        )
    }

    @Test
    fun `oss formula matches exact proposed weights for full data`() {
        val w = OssWeights.DEFAULT
        assertEquals(0.20, w.fs, 1e-9)
        assertEquals(0.15, w.ms, 1e-9)
        assertEquals(0.15, w.rs, 1e-9)
        assertEquals(0.15, w.ss, 1e-9)
        assertEquals(0.20, w.ts, 1e-9)
        assertEquals(0.15, w.mas, 1e-9)
        assertEquals(1.0, w.totalWeight, 1e-9)

        val expected = (80 * 0.20 + 70 * 0.15 + 90 * 0.15 + 60 * 0.15 + 75 * 0.20 + 85 * 0.15).roundToInt()
        val actual = UnifiedScoreEngine.computeOssScore(
            fsScore = 80,
            msScore = 70,
            rsScore = 90,
            ssScore = 60,
            tsScore = 75,
            masScore = 85
        )
        assertEquals(expected, actual)

        // computeTotalScore delegates identically to computeOssScore
        assertEquals(
            actual,
            UnifiedScoreEngine.computeTotalScore(
                fsScore = 80,
                rsScore = 90,
                ssScore = 60,
                msScore = 70,
                masScore = 85,
                tsScore = 75
            )
        )
    }

    @Test
    fun `oss clamps inputs to 0-100 and supports configurable weights`() {
        val clamped = UnifiedScoreEngine.computeOssScore(
            fsScore = 150,
            msScore = 120,
            rsScore = 140,
            ssScore = 110,
            tsScore = 130,
            masScore = 105
        )
        assertEquals(100, clamped)

        val clampedLow = UnifiedScoreEngine.computeOssScore(
            fsScore = -20,
            msScore = -10,
            rsScore = -5,
            ssScore = -15,
            tsScore = -30,
            masScore = -1
        )
        assertEquals(0, clampedLow)

        // Custom unnormalized weights (auto-normalized)
        val custom = OssWeights(fs = 50.0, ms = 0.0, rs = 50.0, ss = 0.0, ts = 0.0, mas = 0.0)
        UnifiedScoreEngine.updateOssWeights(custom)
        assertEquals(0.5, UnifiedScoreEngine.getOssWeights().fs, 1e-9)
        assertEquals(0.5, UnifiedScoreEngine.getOssWeights().rs, 1e-9)
        val customScore = UnifiedScoreEngine.computeOssScore(
            fsScore = 90,
            msScore = 10,
            rsScore = 50,
            ssScore = 10,
            tsScore = 10,
            masScore = 10
        )
        assertEquals(70, customScore)
        UnifiedScoreEngine.resetOssWeights()
        assertEquals(OssWeights.DEFAULT, UnifiedScoreEngine.getOssWeights())
    }

    @Test
    fun `oss renormalizes missing components and flags partial data below 70 percent weight`() {
        val renormalized = UnifiedScoreEngine.computeOssScore(
            fsScore = 80,
            msScore = null,
            rsScore = null,
            ssScore = null,
            tsScore = 60,
            masScore = null
        )
        // FS weight=0.20, TS weight=0.20 => sum=0.40 => (80*0.20 + 60*0.20) / 0.40 = 70.0
        assertEquals(70, renormalized)

        assertNull(
            UnifiedScoreEngine.computeOssScore(
                fsScore = null,
                msScore = null,
                rsScore = null,
                ssScore = null,
                tsScore = null,
                masScore = null
            )
        )

        val sparseStock = makeStock(
            symbol = "NEWIPO",
            price = 250.0,
            metrics = makeMetrics(pe = 0.0, roe = 0.0)
        )
        val sparseScores = UnifiedScoreEngine.compute(sparseStock)
        assertNotNull(sparseScores.ossBreakdown)
        assertTrue(
            "Sparse stock should be marked partial (<70% weight)",
            sparseScores.ossBreakdown!!.isPartial
        )
        assertTrue(sparseScores.ossBreakdown!!.availableWeightPct < 0.70)
        assertTrue(sparseScores.ossBreakdown!!.missingComponents.isNotEmpty())
        assertTrue(sparseScores.ossBreakdown!!.warnings.isNotEmpty())
    }

    @Test
    fun `ts nonMaScore excludes moving averages while mas captures alignment and slope`() {
        val bullishCandles = buildTrendCandles(
            count = 230,
            startPrice = 100.0,
            stepPerBar = 1.2,
            volumeBase = 100_000L,
            lastVolumeMultiplier = 2.1
        )
        val bearishCandles = buildTrendCandles(
            count = 230,
            startPrice = 400.0,
            stepPerBar = -1.1,
            volumeBase = 100_000L,
            lastVolumeMultiplier = 0.6
        )

        val bullTech = MultiTimeframeTechnicalCalculator.evaluate("1D", bullishCandles, includeVwap = false)
        val bearTech = MultiTimeframeTechnicalCalculator.evaluate("1D", bearishCandles, includeVwap = false)
        assertNotNull(bullTech)
        assertNotNull(bearTech)
        val bull = bullTech!!
        val bear = bearTech!!

        // Ensure non-MA readings exist (no SMA/EMA/Hull MA leaked into non-MA counts)
        assertTrue(bull.nonMaBuy + bull.nonMaNeutral + bull.nonMaSell > 0)
        assertTrue(
            "nonMa count must be strictly smaller than total TV rating count (which includes MAs)",
            (bull.nonMaBuy + bull.nonMaNeutral + bull.nonMaSell) <
                (bull.totalBuy + bull.totalNeutral + bull.totalSell)
        )
        assertTrue(bull.readings.any { it.name.startsWith("Breakout") })
        assertTrue(bull.readings.any { it.name.startsWith("Vol Confirm") })
        assertTrue(bull.nonMaScore > bear.nonMaScore)

        val bullStock = makeStock("BULL", bullishCandles.last().close, dailyCandles = bullishCandles)
        val bearStock = makeStock("BEAR", bearishCandles.last().close, dailyCandles = bearishCandles)

        val bullMas = OssBreakdownBuilder.computeMasBreakdown(bullStock, bullishCandles, emptyList())
        val bearMas = OssBreakdownBuilder.computeMasBreakdown(bearStock, bearishCandles, emptyList())

        assertNotNull(bullMas.score)
        assertNotNull(bearMas.score)
        assertTrue("Bullish MAS (${bullMas.score}) must exceed Bearish MAS (${bearMas.score})", bullMas.score!! > bearMas.score!!)
        assertTrue(bullMas.alignment.isBullishStack)
        assertTrue((bullMas.ema20SlopePct ?: 0.0) > 0.0)
        assertTrue((bearMas.ema20SlopePct ?: 0.0) < 0.0)
        assertEquals(true, bullMas.sma50Above200)
        assertEquals(false, bearMas.sma50Above200)
    }

    @Test
    fun `fs excludes duplicate margin weight and folds valuation subscore without double counting`() {
        val baseMetrics = makeMetrics(
            salesYoy = 20.0,
            profitYoy = 24.0,
            epsYoy = 22.0,
            ebitdaYoy = 21.0,
            roe = 20.0,
            de = 0.2,
            pe = 18.0,
            opm = 28.0,
            npm = 22.0
        )
        val lowMarginMetrics = baseMetrics.copy(
            operatingMarginPct = 2.0,
            netMarginPct = 1.0
        )

        val highMarginFs = FundamentalScoreEngine.calculate(baseMetrics)
        val lowMarginFs = FundamentalScoreEngine.calculate(lowMarginMetrics)

        // Exact same FS score because OPM/NPM belongs strictly to MS, not FS
        assertEquals(highMarginFs.score, lowMarginFs.score)
        assertTrue(highMarginFs.legacyMarginAdjustment > 0.0)
        assertTrue(lowMarginFs.legacyMarginAdjustment < 0.0)

        // Valuation subscore computed cleanly from available multiples
        val cheapVal = FundamentalScoreEngine.computeValuationSubscore(
            peRatio = 12.0,
            pegRatio = 0.7,
            pbRatio = 1.4,
            evToEbitda = 7.5,
            industryPe = 20.0
        )
        val priceyVal = FundamentalScoreEngine.computeValuationSubscore(
            peRatio = 75.0,
            pegRatio = 3.5,
            pbRatio = 11.0,
            evToEbitda = 28.0,
            industryPe = 25.0
        )
        assertNotNull(cheapVal)
        assertNotNull(priceyVal)
        assertTrue("Cheap valuation ($cheapVal) should exceed pricey ($priceyVal)", cheapVal!! > priceyVal!!)
        assertNull(FundamentalScoreEngine.computeValuationSubscore(peRatio = null))

        // Valuation subscore must NOT appear as an extra OSS weight
        val stock = makeStock("VALCHK", 300.0, metrics = baseMetrics)
        val scores = UnifiedScoreEngine.compute(stock)
        val breakdown = scores.ossBreakdown!!
        assertEquals(highMarginFs.valuationSubscore, scores.valuationSubscore)
        val valComp = breakdown.components["VAL"]
        assertNotNull(valComp)
        assertEquals(0.0, valComp!!.ossWeightPct, 1e-9)
        assertNull(valComp.weightedContribution)
        // Forward P/E and Historical P/E remain honestly N/A
        assertFalse(valComp.factors.first { it.name == "Forward P/E" }.isAvailable)
        assertEquals("N/A", valComp.factors.first { it.name == "Forward P/E" }.actualValue)
        assertFalse(valComp.factors.first { it.name.contains("Historical P/E") }.isAvailable)
    }

    @Test
    fun `return score calculator uses optional 1W benchmark excess return`() {
        val summaryWith1W = ReturnScoreCalculator.evaluate(
            return1D = 1.2,
            return1W = 5.0,
            return1M = 8.0,
            return3M = 15.0,
            return6M = 22.0,
            return1Y = 35.0,
            return5Y = 120.0,
            benchmark1W = 1.0,
            benchmark1M = 2.0,
            benchmark3M = 4.0,
            benchmark6M = 8.0,
            benchmark1Y = 12.0
        )
        assertTrue(
            "Outperforming stock should score high (${summaryWith1W.returnScore})",
            summaryWith1W.returnScore >= 65
        )
    }

    @Test
    fun `legacy TOT vs new OSS comparison across archetypes reconciles accurately`() {
        // Bullish quality leader
        val bullLegacy = UnifiedScoreEngine.computeLegacyTotalScore(
            fsScore = 88, rsScore = 85, ssScore = 90, msScore = 82, tsScore = 76
        )
        val bullOss = UnifiedScoreEngine.computeOssScore(
            fsScore = 88, msScore = 82, rsScore = 85, ssScore = 90, tsScore = 76, masScore = 94
        )
        // Bearish laggard
        val bearLegacy = UnifiedScoreEngine.computeLegacyTotalScore(
            fsScore = 28, rsScore = 20, ssScore = 30, msScore = 35, tsScore = 25
        )
        val bearOss = UnifiedScoreEngine.computeOssScore(
            fsScore = 28, msScore = 35, rsScore = 20, ssScore = 30, tsScore = 25, masScore = 10
        )
        // Sparse IPO (only FS & TS)
        val ipoLegacy = UnifiedScoreEngine.computeLegacyTotalScore(
            fsScore = 70, rsScore = null, ssScore = null, msScore = null, tsScore = 50
        )
        val ipoOss = UnifiedScoreEngine.computeOssScore(
            fsScore = 70, msScore = null, rsScore = null, ssScore = null, tsScore = 50, masScore = null
        )

        assertNotNull(bullLegacy); assertNotNull(bullOss)
        assertNotNull(bearLegacy); assertNotNull(bearOss)
        assertNotNull(ipoLegacy); assertNotNull(ipoOss)
        assertTrue("Bull OSS ($bullOss) boosted by strong MAS(94) vs legacy TOT ($bullLegacy)", bullOss!! > bullLegacy!!)
        assertTrue("Bear OSS ($bearOss) lowered by weak MAS(10) vs legacy TOT ($bearLegacy)", bearOss!! < bearLegacy!!)
        assertEquals(60, ipoLegacy!!)
        assertEquals(60, ipoOss!!) // (70*0.20 + 50*0.20)/0.40 = 60.0
    }

    @Test
    fun `attribute engine emits Industry Leader Institutional Buying Breakout and OSS 70+ tags`() {
        val leader = AttributeInput(
            symbol = "TCS",
            sector = "IT",
            tot = 84,
            fs = 82,
            ts = 78,
            rs = 75,
            ss = 88,
            fPct = 0.65,
            yoyGrowthPct = 22.0,
            peRatio = 22.0,
            pbRatio = 6.0,
            roePct = 35.0,
            rocePct = 40.0,
            marginDeltaPct = 1.2,
            mas = 82,
            coveragePct = 100
        )
        val peer = AttributeInput(
            symbol = "INFY",
            sector = "IT",
            tot = 58,
            fs = 60,
            ts = 50,
            rs = 48,
            ss = 55,
            fPct = -0.1,
            yoyGrowthPct = 8.0,
            peRatio = 30.0,
            pbRatio = 9.0,
            roePct = 20.0,
            rocePct = 22.0,
            marginDeltaPct = -0.4,
            mas = 50,
            coveragePct = 100
        )
        val tagsBySymbol = StockAttributeEngine.computeTagsBySymbol(listOf(leader, peer))
        val leaderTags = tagsBySymbol["TCS"].orEmpty()
        assertTrue(leaderTags.contains("Industry Leader"))
        assertTrue(leaderTags.contains("Sector Leader"))
        assertTrue(leaderTags.contains("Sector Top 3"))
        assertTrue(leaderTags.contains("Industry Top 3"))
        assertTrue(leaderTags.contains("Sector Momentum Leader"))
        assertTrue(leaderTags.contains("Industry Momentum Leader"))
        assertTrue(leaderTags.contains("Institutional Buying"))
        assertTrue(leaderTags.contains("Breakout"))
        assertTrue(StockAttributeEngine.matchesFilter(ScreenerAttributeFilter.TOT_70_PLUS, 84, leaderTags))
        assertTrue(StockAttributeEngine.matchesFilter(ScreenerAttributeFilter.INDUSTRY_LEADER, 84, leaderTags))
        assertTrue(StockAttributeEngine.matchesFilter(ScreenerAttributeFilter.INSTITUTIONAL_BUYING, 84, leaderTags))
        assertTrue(StockAttributeEngine.matchesFilter(ScreenerAttributeFilter.BREAKOUT, 84, leaderTags))
        assertFalse(StockAttributeEngine.matchesFilter(ScreenerAttributeFilter.TOT_70_PLUS, 58, tagsBySymbol["INFY"].orEmpty()))
    }
}
