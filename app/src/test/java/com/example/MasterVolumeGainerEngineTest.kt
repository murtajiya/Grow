package com.example

import com.example.data.repository.MasterVolumeGainerHub
import com.example.domain.indicator.MasterVolumeGainerEngine
import com.example.domain.indicator.MvgDataConfidence
import com.example.domain.indicator.MvgPressureStatus
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.indicator.MvgWeights
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerMetricCatalog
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

class MasterVolumeGainerEngineTest {

    // Base timestamp: 2026-12-23 10:00:00 UTC (15:30 IST)
    private val baseNowSec = 1798020000L
    private val baseNowMillis = baseNowSec * 1000L
    private val daySec = 86_400L

    @Before
    fun setup() {
        MasterVolumeGainerHub.clearForTesting()
    }

    @After
    fun tearDown() {
        MasterVolumeGainerHub.clearForTesting()
    }

    private fun buildTestStock(symbol: String, candles: List<OhlcCandle>): IntradayStock {
        val lastClose = candles.last().close
        val prevClose = candles.getOrNull(candles.lastIndex - 1)?.close ?: lastClose
        val metrics = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 20.0, roePct = 18.0)
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = symbol.substringBefore('.'),
                companyName = "Test Corp",
                exchange = "NSE",
                sector = "IT",
                marketCapCategory = MarketCapCategory.MID,
                marketCapCr = 5000L,
                fundamentals = metrics
            ),
            lastPrice = lastClose,
            previousClose = prevClose,
            openPrice = candles.last().open,
            dayHigh = candles.last().high,
            dayLow = candles.last().low,
            week52High = lastClose,
            week52Low = lastClose,
            volume = candles.last().volume,
            weekAvgVolume = candles.last().volume,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = 0.0,
            upFrom52WLowPercent = 0.0,
            change = lastClose - prevClose,
            changePercent = if (prevClose > 0.0) ((lastClose - prevClose) / prevClose) * 100.0 else 0.0,
            candles = candles,
            candlesByTimeframe = mapOf(ChartTimeframe.D1 to candles),
            candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to candles),
            technicals = TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = false,
                vwap = lastClose,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = PivotLevels(lastClose, lastClose, lastClose, lastClose, lastClose),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 50,
                technicalRating = ScoreRating.NEUTRAL
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 50,
                fundamentalRating = ScoreRating.NEUTRAL
            ),
            lastUpdatedMillis = baseNowMillis
        )
    }

    private fun buildFlatBase(count: Int, price: Double = 100.0, vol: Long = 100_000L): MutableList<OhlcCandle> {
        return MutableList(count) { idx ->
            val ts = baseNowSec - (count - idx).toLong() * daySec
            val drift = if (idx % 2 == 0) 0.2 else -0.2
            OhlcCandle(
                timestampSec = ts,
                open = price,
                high = price + 1.0,
                low = price - 1.0,
                close = price + drift,
                volume = vol
            )
        }
    }

    @Test
    fun `strong buying surge produces high bullish score, strong buying status, and high confidence`() {
        val bars = buildFlatBase(16, price = 100.0, vol = 100_000L)
        // Sustained 5-bar accumulation before bar t
        for (i in 0 until 5) {
            val c = 100.5 + i * 0.6
            bars.add(
                OhlcCandle(
                    timestampSec = baseNowSec - (5 - i).toLong() * daySec,
                    open = c - 0.5,
                    high = c + 0.3,
                    low = c - 0.7,
                    close = c,
                    volume = 175_000L
                )
            )
        }
        // Current breakout bar closing near high on strong volume
        bars.add(
            OhlcCandle(
                timestampSec = baseNowSec,
                open = 103.5,
                high = 106.0,
                low = 103.3,
                close = 105.8,
                volume = 380_000L
            )
        )

        val res = MasterVolumeGainerEngine.compute(
            symbol = "TCS",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )

        assertTrue(res.hasData)
        assertNotNull(res.score)
        assertNotNull(res.bullishScore)
        assertNotNull(res.bearishScore)
        assertEquals(MvgPressureStatus.STRONG_BUYING, res.pressureStatus)
        assertTrue(res.isBullish)
        assertFalse(res.isBearish)
        assertEquals(res.bullishScore, res.score)
        assertTrue("Expected bullish score >= 60, got ${res.bullishScore}", (res.bullishScore ?: 0) >= 60)
        assertTrue("Expected bullish > bearish", (res.bullishScore ?: 0) > (res.bearishScore ?: 0))
        assertEquals(MvgDataConfidence.HIGH, res.confidence)
        assertFalse(res.isStale)
        assertEquals(5, res.components.sustainedWindowBars)
    }

    @Test
    fun `strong selling surge yields high dominant score with strong selling status`() {
        val bars = buildFlatBase(16, price = 100.0, vol = 100_000L)
        for (i in 0 until 5) {
            val c = 99.5 - i * 0.6
            bars.add(
                OhlcCandle(
                    timestampSec = baseNowSec - (5 - i).toLong() * daySec,
                    open = c + 0.5,
                    high = c + 0.7,
                    low = c - 0.3,
                    close = c,
                    volume = 175_000L
                )
            )
        }
        // Heavy distribution bar closing near low
        bars.add(
            OhlcCandle(
                timestampSec = baseNowSec,
                open = 96.5,
                high = 96.7,
                low = 94.0,
                close = 94.2,
                volume = 400_000L
            )
        )

        val res = MasterVolumeGainerEngine.compute(
            symbol = "INFY",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )

        assertTrue(res.hasData)
        assertEquals(MvgPressureStatus.STRONG_SELLING, res.pressureStatus)
        assertTrue(res.isBearish)
        assertFalse(res.isBullish)
        assertEquals(res.bearishScore, res.score)
        assertTrue("Dominant score should be high during heavy selloff, got ${res.score}", (res.score ?: 0) >= 55)
        assertTrue("Bearish score must exceed bullish score", (res.bearishScore ?: 0) > (res.bullishScore ?: 0))
    }

    @Test
    fun `neutral chop yields neutral pressure status`() {
        val bars = buildFlatBase(22, price = 250.0, vol = 100_000L)
        bars[bars.lastIndex] = OhlcCandle(
            timestampSec = baseNowSec,
            open = 250.0,
            high = 251.0,
            low = 249.0,
            close = 250.0,
            volume = 100_000L
        )
        val res = MasterVolumeGainerEngine.compute(
            symbol = "HDFCBANK",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )
        assertTrue(res.hasData)
        assertEquals(MvgPressureStatus.NEUTRAL, res.pressureStatus)
        assertFalse(res.isBullish)
        assertFalse(res.isBearish)
    }

    @Test
    fun `insufficient candles returns unavailable and NA without fabricating data`() {
        val bars = buildFlatBase(5, price = 100.0, vol = 50_000L)
        val res = MasterVolumeGainerEngine.compute(
            symbol = "WIPRO",
            timeframe = MvgTimeframe.M15,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )
        assertFalse(res.hasData)
        assertNull(res.score)
        assertNull(res.bullishScore)
        assertNull(res.bearishScore)
        assertEquals("N/A", res.displayScore())
        assertEquals(MvgPressureStatus.UNAVAILABLE, res.pressureStatus)
        assertEquals(MvgDataConfidence.UNAVAILABLE, res.confidence)
    }

    @Test
    fun `zero volume baseline returns unavailable instead of NaN or fake values`() {
        val bars = buildFlatBase(15, price = 100.0, vol = 0L)
        val res = MasterVolumeGainerEngine.compute(
            symbol = "ZERO",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )
        assertFalse(res.hasData)
        assertNull(res.score)
        assertEquals(MvgPressureStatus.UNAVAILABLE, res.pressureStatus)
    }

    @Test
    fun `sustained window excludes current bar t to prevent double counting`() {
        val barsA = buildFlatBase(20, price = 100.0, vol = 100_000L)
        val barsB = buildFlatBase(20, price = 100.0, vol = 100_000L)
        // Only modify bar t's volume drastically
        barsA.add(OhlcCandle(baseNowSec, 100.0, 102.0, 99.8, 101.8, 150_000L))
        barsB.add(OhlcCandle(baseNowSec, 100.0, 102.0, 99.8, 101.8, 900_000L))

        val resA = MasterVolumeGainerEngine.compute("TEST", MvgTimeframe.D1, barsA, referenceTimeMillis = baseNowMillis)
        val resB = MasterVolumeGainerEngine.compute("TEST", MvgTimeframe.D1, barsB, referenceTimeMillis = baseNowMillis)

        assertNotNull(resA.components.sustainedVolumeRatio)
        assertEquals(
            resA.components.sustainedVolumeRatio!!,
            resB.components.sustainedVolumeRatio!!,
            1e-9
        )
        assertTrue(resB.components.immediateVolumeRatio!! > resA.components.immediateVolumeRatio!!)
    }

    @Test
    fun `overextension penalty triggers on parabolic spike far above VWAP and ATR`() {
        val bars = buildFlatBase(20, price = 100.0, vol = 100_000L)
        bars.add(
            OhlcCandle(
                timestampSec = baseNowSec,
                open = 100.0,
                high = 128.0,
                low = 100.0,
                close = 127.5,
                volume = 400_000L
            )
        )
        val res = MasterVolumeGainerEngine.compute("PARA", MvgTimeframe.D1, bars, referenceTimeMillis = baseNowMillis)
        assertTrue("Expected positive overextension penalty, got ${res.components.overextensionPenalty}", res.components.overextensionPenalty > 5.0)
        // Compare against zero-penalty weights
        val noPen = MasterVolumeGainerEngine.compute(
            "PARA",
            MvgTimeframe.D1,
            bars,
            weights = MvgWeights(maxOverextensionPenalty = 0.0),
            referenceTimeMillis = baseNowMillis
        )
        assertTrue((res.bullishScore ?: 0) < (noPen.bullishScore ?: 0))
    }

    @Test
    fun `weights validation normalizes arbitrary and negative values safely`() {
        val bad = MvgWeights(
            immediateVolume = -1.0,
            sustainedVolume = 2.0,
            immediateMomentum = 2.0,
            sustainedMomentum = 2.0,
            pressure = 4.0,
            pressureClvShare = 3.0,
            pressureVwapShare = 1.0,
            pressureVpConfirmShare = 1.0,
            maxOverextensionPenalty = 999.0
        )
        assertFalse(bad.isValid())
        val norm = bad.normalized()
        assertTrue(norm.isValid())
        assertEquals(50.0, norm.maxOverextensionPenalty, 1e-6)
    }

    @Test
    fun `stale candles mark isStale true and downgrade confidence from high`() {
        val bars = buildFlatBase(21, price = 100.0, vol = 100_000L)
        val staleRefMillis = (baseNowSec + 20L * daySec) * 1000L
        val res = MasterVolumeGainerEngine.compute(
            symbol = "OLD",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = staleRefMillis
        )
        assertTrue(res.isStale)
        assertTrue(res.confidence != MvgDataConfidence.HIGH)
    }

    @Test
    fun `MasterVolumeGainerHub normalizes symbols and guarantees cross-screen consistency`() {
        val bars = buildFlatBase(20, price = 100.0, vol = 100_000L)
        bars.add(OhlcCandle(baseNowSec, 100.2, 103.5, 100.1, 103.3, 350_000L))

        val computed = MasterVolumeGainerHub.updateFromCandles(
            symbol = "NSE:TCS-EQ",
            timeframe = MvgTimeframe.D1,
            candles = bars,
            referenceTimeMillis = baseNowMillis
        )

        val viaPlain = MasterVolumeGainerHub.resolve("TCS", MvgTimeframe.D1)
        val viaNs = MasterVolumeGainerHub.resolve("TCS.NS", MvgTimeframe.D1)
        val viaNse = MasterVolumeGainerHub.resolve("NSE:TCS", MvgTimeframe.D1)

        assertEquals(computed, viaPlain)
        assertEquals(computed, viaNs)
        assertEquals(computed, viaNse)

        // Verify Formula Builder / Screener reads exact same cached MVG values
        val stock = buildTestStock("TCS.NS", bars)
        val scoreReading = PriceIndicatorCalculator.computeReading(
            stock = stock,
            operand = PriceIndicatorOperand(source = PriceIndicatorSource.MVG_SCORE, timeframe = PriceIndicatorTimeframe.D1),
            useIncompleteCandle = true,
            referenceTimeSec = baseNowSec
        )
        val pressureReading = PriceIndicatorCalculator.computeReading(
            stock = stock,
            operand = PriceIndicatorOperand(source = PriceIndicatorSource.MVG_PRESSURE, timeframe = PriceIndicatorTimeframe.D1),
            useIncompleteCandle = true,
            referenceTimeSec = baseNowSec
        )
        val confReading = PriceIndicatorCalculator.computeReading(
            stock = stock,
            operand = PriceIndicatorOperand(source = PriceIndicatorSource.MVG_CONFIDENCE, timeframe = PriceIndicatorTimeframe.D1),
            useIncompleteCandle = true,
            referenceTimeSec = baseNowSec
        )

        assertEquals(computed.score?.toDouble(), scoreReading?.current)
        assertEquals(computed.pressureStatus.numericCode.toDouble(), pressureReading?.current)
        assertEquals(computed.confidence.numericCode.toDouble(), confReading?.current)
    }

    @Test
    fun `ScreenerMetricCatalog exposes configurable MVG and retains legacy VG label`() {
        val mvgEntry = ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "mvg" }
        assertNotNull(mvgEntry)
        assertEquals(PriceIndicatorSource.MVG_SCORE, mvgEntry?.source)
        assertNotNull(ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "mvg_bullish" })
        assertNotNull(ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "mvg_bearish" })
        assertNotNull(ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "mvg_pressure" })
        assertNotNull(ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "mvg_confidence" })
        assertNull(ScreenerMetricCatalog.canonicalMetrics.firstOrNull { it.key == "vg_mtf" })

        val legacyLabel = ScreenerMetricCatalog.resolveDisplayLabel(
            PriceIndicatorOperand(source = PriceIndicatorSource.VG_MTF, timeframe = PriceIndicatorTimeframe.M15)
        )
        assertTrue(legacyLabel.contains("Legacy"))
    }

    @Test
    fun `resampler aggregates intraday OHLCV accurately without fabricating empty buckets`() {
        // 5 consecutive 1m bars starting 09:15 IST (03:45 UTC on 2026-12-23)
        val startUtcSec = 1797997500L
        val bars1m = listOf(
            OhlcCandle(startUtcSec, 100.0, 101.0, 99.5, 100.5, 1_000L),
            OhlcCandle(startUtcSec + 60, 100.5, 102.0, 100.2, 101.5, 1_200L),
            OhlcCandle(startUtcSec + 120, 101.5, 101.8, 99.0, 100.0, 800L),
            OhlcCandle(startUtcSec + 180, 100.0, 103.0, 99.9, 102.5, 2_000L),
            OhlcCandle(startUtcSec + 240, 102.5, 102.8, 101.0, 102.0, 1_500L)
        )
        val bars5m = MasterVolumeGainerHub.resampleIntraday(bars1m, 300L)
        assertEquals(1, bars5m.size)
        val b = bars5m.first()
        assertEquals(100.0, b.open, 1e-6)
        assertEquals(103.0, b.high, 1e-6)
        assertEquals(99.0, b.low, 1e-6)
        assertEquals(102.0, b.close, 1e-6)
        assertEquals(6_500L, b.volume)
    }
}
