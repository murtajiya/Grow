package com.example

import com.example.data.remote.DataUsageTracker
import com.example.data.repository.FeedFreshnessStatus
import com.example.data.repository.QuoteFreshnessEvaluator
import com.example.data.repository.QuoteTimestampSource
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.OssCoveragePolicy
import com.example.domain.indicator.OssWeights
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
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

class ReliabilityAndFreshnessTest {

    private val baseNowMs = 1_735_540_000_000L // fixed deterministic test clock

    @Before
    fun setUp() {
        DataUsageTracker.resetForTesting()
        UnifiedScoreEngine.resetOssWeights()
        UnifiedScoreEngine.clearCache()
    }

    @After
    fun tearDown() {
        DataUsageTracker.resetForTesting()
        UnifiedScoreEngine.resetOssWeights()
        UnifiedScoreEngine.clearCache()
    }

    private fun makeStock(
        symbol: String,
        price: Double = 1000.0,
        isFromCache: Boolean = false,
        exchangeTs: Long = 0L,
        fetchedAtMs: Long = baseNowMs,
        lastUpdatedMs: Long = baseNowMs,
        dailyCandles: List<OhlcCandle> = emptyList(),
        metrics: FundamentalMetrics = FundamentalMetrics(
            qoqGrowthPct = 10.0,
            qoqYoyGrowthPct = 12.0,
            ttmGrowthPct = 14.0,
            yoyGrowthPct = 15.0,
            peRatio = 22.0,
            roePct = 18.0
        )
    ): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            ticker = symbol.substringBefore('.'),
            companyName = "$symbol Ltd",
            sector = "IT",
            marketCapCategory = MarketCapCategory.LARGE,
            marketCapCr = 50_000L,
            fundamentals = metrics
        ),
        lastPrice = price,
        previousClose = 990.0,
        openPrice = 995.0,
        dayHigh = 1010.0,
        dayLow = 985.0,
        week52High = 1150.0,
        week52Low = 750.0,
        volume = 250_000L,
        weekAvgVolume = 200_000L,
        volumeVsWeekAvgPercent = 25.0,
        downFrom52WHighPercent = -13.0,
        upFrom52WLowPercent = 33.0,
        change = 10.0,
        changePercent = 1.0,
        candles = dailyCandles,
        technicals = TechnicalSummary(
            rsi14 = 58.0,
            macdLine = 0.6,
            macdSignal = 0.3,
            macdHistogram = 0.3,
            isMacdBullish = true,
            vwap = 998.0,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.2,
            pivots = PivotLevels(1000.0, 1020.0, 1040.0, 980.0, 960.0),
            primarySignal = IntradaySignal.CONSOLIDATING,
            technicalScore = 60,
            technicalRating = ScoreRating.BUY
        ),
        fundamentalSummary = FundamentalSummary(
            metrics = metrics,
            fundamentalScore = 65,
            fundamentalRating = ScoreRating.BUY
        ),
        lastUpdatedMillis = lastUpdatedMs,
        isFromCache = isFromCache,
        exchangeTimestampMillis = exchangeTs,
        fetchedAtMillis = fetchedAtMs
    )

    private fun buildDailyCandles(count: Int, startPrice: Double = 100.0, step: Double = 1.0): List<OhlcCandle> =
        List(count) { idx ->
            val close = startPrice + idx * step
            OhlcCandle(
                timestampSec = 1_700_000_000L + idx * 86_400L,
                open = close - 0.5,
                high = close + 1.0,
                low = close - 1.0,
                close = close,
                volume = 100_000L + idx * 1_000L
            )
        }

    @Test
    fun recentFetchTimeAloneNeverMarksQuoteAsLive() {
        val stock = makeStock(
            symbol = "FETCHONLY.NS",
            isFromCache = false,
            exchangeTs = 0L,
            fetchedAtMs = baseNowMs - 1_000L,
            lastUpdatedMs = baseNowMs - 1_000L
        )
        val assessment = QuoteFreshnessEvaluator.evaluateStock(stock, nowMillis = baseNowMs, marketOpen = true)
        assertEquals(FeedFreshnessStatus.UNVERIFIED, assessment.status)
        assertEquals(QuoteTimestampSource.FETCH_ONLY, assessment.timestampSource)
        assertFalse(assessment.isEligibleForPriceAlert)
        assertFalse(assessment.isEligibleForScreenerAlert)
    }

    @Test
    fun intradayStockDefaultsExchangeTimestampToZero() {
        val stock = IntradayStock(
            metadata = makeStock("DEF.NS").metadata,
            lastPrice = 100.0,
            previousClose = 99.0,
            openPrice = 99.0,
            dayHigh = 101.0,
            dayLow = 98.0,
            week52High = 120.0,
            week52Low = 80.0,
            volume = 10_000L,
            weekAvgVolume = 8_000L,
            volumeVsWeekAvgPercent = 25.0,
            downFrom52WHighPercent = -16.0,
            upFrom52WLowPercent = 25.0,
            change = 1.0,
            changePercent = 1.0,
            candles = emptyList(),
            technicals = makeStock("DEF.NS").technicals,
            fundamentalSummary = makeStock("DEF.NS").fundamentalSummary,
            lastUpdatedMillis = baseNowMs
        )
        assertEquals(0L, stock.exchangeTimestampMillis)
    }

    @Test
    fun mixedFreshnessBatchValidatesEveryStockIndependently() {
        val live = makeStock("LIVE.NS", exchangeTs = baseNowMs - 10_000L)
        val delayed = makeStock("DELAYED.NS", exchangeTs = baseNowMs - 5L * 60_000L)
        val stale = makeStock("STALE.NS", exchangeTs = baseNowMs - 20L * 60_000L)
        val cached = makeStock("CACHED.NS", isFromCache = true, exchangeTs = baseNowMs - 5_000L)
        val unverified = makeStock("UNVERIFIED.NS", exchangeTs = 0L, fetchedAtMs = baseNowMs - 500L)
        val futureSkewed = makeStock("FUTURE.NS", exchangeTs = baseNowMs + 5L * 60_000L)
        val invalidPrice = makeStock("BADPRICE.NS", price = Double.NaN, exchangeTs = baseNowMs - 2_000L)

        val map = QuoteFreshnessEvaluator.evaluateBatch(
            stocks = listOf(live, delayed, stale, cached, unverified, futureSkewed, invalidPrice),
            nowMillis = baseNowMs,
            marketOpen = true
        )

        // All 7 stocks remain exposed in the freshness report (none silently discarded)
        assertEquals(7, map.size)

        // Strict price-alert eligibility: ONLY verified LIVE stock passes
        val priceEligible = map.values.filter { it.isEligibleForPriceAlert }.map { it.symbol }
        assertEquals(listOf("LIVE.NS"), priceEligible)

        // Separate screener-membership eligibility: LIVE + DELAYED pass; STALE/CACHED/UNVERIFIED/INVALID suppressed
        val screenerEligible = map.values.filter { it.isEligibleForScreenerAlert }.map { it.symbol }.toSet()
        assertEquals(setOf("LIVE.NS", "DELAYED.NS"), screenerEligible)

        assertEquals(FeedFreshnessStatus.LIVE, map["LIVE.NS"]?.status)
        assertEquals(FeedFreshnessStatus.DELAYED, map["DELAYED.NS"]?.status)
        assertEquals(FeedFreshnessStatus.STALE, map["STALE.NS"]?.status)
        assertEquals(FeedFreshnessStatus.STALE, map["CACHED.NS"]?.status)
        assertEquals(FeedFreshnessStatus.UNVERIFIED, map["UNVERIFIED.NS"]?.status)
        assertEquals(FeedFreshnessStatus.UNVERIFIED, map["FUTURE.NS"]?.status)
        assertEquals(FeedFreshnessStatus.STALE, map["BADPRICE.NS"]?.status)
    }

    @Test
    fun marketClosedMarksAllStocksClosedAndSuppressesAlerts() {
        val freshTs = makeStock("TCS.NS", exchangeTs = baseNowMs - 5_000L)
        val assessment = QuoteFreshnessEvaluator.evaluateStock(freshTs, nowMillis = baseNowMs, marketOpen = false)
        assertEquals(FeedFreshnessStatus.CLOSED, assessment.status)
        assertFalse(assessment.isEligibleForPriceAlert)
        assertFalse(assessment.isEligibleForScreenerAlert)
    }

    @Test
    fun ossWeightsAndCoverageThresholdsMatchSpecification() {
        val w = OssWeights.DEFAULT
        assertEquals(0.20, w.fs, 1e-9)
        assertEquals(0.15, w.ms, 1e-9)
        assertEquals(0.15, w.rs, 1e-9)
        assertEquals(0.15, w.ss, 1e-9)
        assertEquals(0.20, w.ts, 1e-9)
        assertEquals(0.15, w.mas, 1e-9)
        assertEquals(1.0, w.totalWeight, 1e-9)
        // Valuation subscore has no independent OSS weight
        assertEquals(0.0, w.weightFor("VAL"), 1e-9)

        assertEquals(50, OssCoveragePolicy.DEFAULT.minCoverageForRankingPct)
        assertEquals(70, OssCoveragePolicy.DEFAULT.minCoverageForStrongRatingPct)
    }

    @Test
    fun nonMaTsExcludesMovingAveragesAndHasNoDuplicateReadings() {
        val candles = buildDailyCandles(count = 120, startPrice = 100.0, step = 1.2)
        val tfSummary = MultiTimeframeTechnicalCalculator.evaluate(
            timeframeLabel = "1D",
            rawCandles = candles,
            includeVwap = false
        )
        assertTrue(tfSummary != null)
        val names = tfSummary!!.readings.map { it.name }
        assertEquals("No duplicate indicator readings allowed", names.size, names.toSet().size)
        assertTrue(tfSummary.nonMaScore in 0..100)
        assertTrue((tfSummary.maBuy + tfSummary.maNeutral + tfSummary.maSell) > 0)
        // Ensure moving averages (EMA/SMA/Hull MA) are NOT counted inside nonMaTotal
        val nonMaTotal = tfSummary.nonMaBuy + tfSummary.nonMaNeutral + tfSummary.nonMaSell
        val expectedNonMaTotal = tfSummary.readings.count { r ->
            r.isOscillator ||
                r.name.equals("VWAP", ignoreCase = true) ||
                r.name.startsWith("Ichimoku", ignoreCase = true) ||
                r.name.startsWith("Supertrend", ignoreCase = true) ||
                r.name.startsWith("Breakout", ignoreCase = true) ||
                r.name.startsWith("Vol Confirm", ignoreCase = true)
        }
        assertEquals(expectedNonMaTotal, nonMaTotal)
    }

    @Test
    fun missingComponentsNormalizeWeightsAndMarkPartialCoverage() {
        val normalized = UnifiedScoreEngine.computeOssScore(
            fsScore = 80,
            msScore = null,
            rsScore = null,
            ssScore = null,
            tsScore = 60,
            masScore = null
        )
        // Normalized average of 80 (0.20) and 60 (0.20) = 70
        assertEquals(70, normalized)

        val fullyMissing = UnifiedScoreEngine.computeOssScore(null, null, null, null, null, null)
        assertNull(fullyMissing)

        // Verify partial coverage metadata via UnifiedScoreEngine.compute
        val sparseStock = makeStock(
            symbol = "SPARSE.NS",
            dailyCandles = emptyList(),
            metrics = FundamentalMetrics(
                qoqGrowthPct = Double.NaN,
                qoqYoyGrowthPct = Double.NaN,
                ttmGrowthPct = Double.NaN,
                yoyGrowthPct = Double.NaN,
                peRatio = Double.NaN,
                roePct = Double.NaN
            )
        )
        val sparseScores = UnifiedScoreEngine.compute(sparseStock)
        val breakdown = sparseScores.ossBreakdown
        assertTrue(breakdown != null)
        assertTrue(breakdown!!.isPartial)
        assertTrue(breakdown.confidencePct < 100)
    }

    @Test
    fun dataUsageTrackerSeparatesMeasuredBodyEstimatedHeadersAndBackgroundAlerts() = runBlocking {
        DataUsageTracker.clockMillis = { baseNowMs }
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_QUOTES, 1024L, isEstimatedHeader = false)
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_QUOTES, 256L, isEstimatedHeader = true)
        DataUsageTracker.recordBytes(DataUsageTracker.TAG_BACKGROUND_ALERTS, 2048L, isEstimatedHeader = false)

        val tagged = DataUsageTracker.withBackgroundAlertScope {
            val req = Request.Builder().url("https://query1.finance.yahoo.com/v7/finance/quote").build()
            DataUsageTracker.tagForRequest(req)
        }
        assertEquals(DataUsageTracker.TAG_BACKGROUND_ALERTS, tagged)

        // After scope exits, quote request returns to TAG_QUOTES
        val outsideReq = Request.Builder().url("https://query1.finance.yahoo.com/v7/finance/quote").build()
        assertEquals(DataUsageTracker.TAG_QUOTES, DataUsageTracker.tagForRequest(outsideReq))

        val snap = DataUsageTracker.getCurrentSnapshot()
        assertEquals(3072L, snap.measuredBodyBytesLastHour)
        assertEquals(256L, snap.estimatedHeaderBytesLastHour)
        assertEquals(3328L, snap.totalBytesLastHour)
        val keys = snap.inspectableHourlyBreakdown().map { it.first }
        assertEquals(
            listOf(
                DataUsageTracker.TAG_QUOTES,
                DataUsageTracker.TAG_SCAN,
                DataUsageTracker.TAG_CANDLES,
                DataUsageTracker.TAG_CHARTINK_WEBVIEW,
                DataUsageTracker.TAG_NEWS,
                DataUsageTracker.TAG_BACKGROUND_ALERTS
            ),
            keys
        )
        assertTrue(abs(snap.measuredBodyBytesLastHour + snap.estimatedHeaderBytesLastHour - snap.totalBytesLastHour) == 0L)
    }
}
