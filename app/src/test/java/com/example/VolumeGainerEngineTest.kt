package com.example

import com.example.data.repository.VolumeGainerBand
import com.example.data.repository.VolumeGainerEngine
import com.example.data.repository.VolumeGainerMetric
import com.example.domain.model.OhlcCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeGainerEngineTest {

    // Wednesday 2026-12-23 12:00:00 IST (06:30:00 UTC)
    private val wednesdayMiddayMillis = 1798007400_000L
    private val wednesdaySec = wednesdayMiddayMillis / 1000L
    private val daySec = 86_400L

    private fun buildDailyBars(volumes: List<Long>, endDaysAgo: Int = 1): List<OhlcCandle> {
        val total = volumes.size
        return volumes.mapIndexed { index, vol ->
            val daysAgo = endDaysAgo + (total - 1 - index)
            OhlcCandle(
                timestampSec = wednesdaySec - daysAgo * daySec,
                open = 100.0,
                high = 105.0,
                low = 98.0,
                close = 102.0,
                volume = vol
            )
        }
    }

    @Test
    fun `exact dropdown labels match specification`() {
        assertEquals(
            listOf(
                "Prev Vol Change %",
                "Volume (SMA 5)",
                "Volume (SMA 10)",
                "Volume (SMA 20)",
                "Volume (SMA 30)",
                "Volume (SMA 50)",
                "Volume (SMA 100)",
                "Volume (SMA 200)"
            ),
            VolumeGainerMetric.entries.map { it.label }
        )
    }

    @Test
    fun `computes prev and all sma metrics accurately with 205 completed days`() {
        // 205 completed days all at 1000L volume, except the latest completed day at 1250L
        val vols = MutableList(205) { 1000L }
        vols[204] = 1250L
        val bars = buildDailyBars(vols, endDaysAgo = 1) + OhlcCandle(
            timestampSec = wednesdaySec,
            open = 102.0,
            high = 106.0,
            low = 101.0,
            close = 105.0,
            volume = 2500L
        )

        val result = VolumeGainerEngine.computeFromDailyBars(
            symbol = "RELIANCE.NS",
            rawDailyCandles = bars,
            currentVolume = 2500L,
            referenceTimeMillis = wednesdayMiddayMillis
        )

        assertEquals("RELIANCE", result.symbol)
        assertEquals(205, result.completedDaysCount)
        assertEquals(8, result.availableMetricsCount)
        assertTrue(result.hasData)
        // Prev: (2500 - 1250) / 1250 * 100 = +100%
        assertEquals(100.0, result.prevChangePct!!, 0.01)
        // SMA 5: (1000*4 + 1250) / 5 = 1050 -> (2500 - 1050) / 1050 * 100 = 138.095%
        assertEquals(138.095, result.sma5ChangePct!!, 0.05)
        // SMA 10: (1000*9 + 1250) / 10 = 1025 -> +143.902%
        assertEquals(143.902, result.sma10ChangePct!!, 0.05)
        // SMA 200: (1000*199 + 1250) / 200 = 1001.25 -> +149.687%
        assertEquals(149.687, result.sma200ChangePct!!, 0.05)
        assertTrue(result.vgScore in 80..100)
        assertEquals(VolumeGainerBand.SPIKE, result.band)
    }

    @Test
    fun `missing sma 100 and sma 200 leave fields null without skewing score`() {
        val vols60 = List(60) { 1000L }
        val bars60 = buildDailyBars(vols60, endDaysAgo = 1)
        val result60 = VolumeGainerEngine.computeFromDailyBars(
            symbol = "NEWIPO.NS",
            rawDailyCandles = bars60,
            currentVolume = 1000L,
            referenceTimeMillis = wednesdayMiddayMillis
        )

        assertNotNull(result60.prevChangePct)
        assertNotNull(result60.sma5ChangePct)
        assertNotNull(result60.sma50ChangePct)
        assertNull(result60.sma100ChangePct)
        assertNull(result60.sma200ChangePct)
        assertEquals(6, result60.availableMetricsCount)
        assertEquals(0.0, result60.prevChangePct!!, 0.001)
        assertEquals(VolumeGainerBand.NORMAL, result60.band)

        // Compare score against 200-day identical flat volume -> must be identical (zero skew!)
        val bars200 = buildDailyBars(List(200) { 1000L }, endDaysAgo = 1)
        val result200 = VolumeGainerEngine.computeFromDailyBars(
            symbol = "OLDCO.NS",
            rawDailyCandles = bars200,
            currentVolume = 1000L,
            referenceTimeMillis = wednesdayMiddayMillis
        )
        assertEquals(result200.vgScore, result60.vgScore)
    }

    @Test
    fun `zero baseline volume returns null safely without division by zero`() {
        val bars = buildDailyBars(List(25) { 0L }, endDaysAgo = 1)
        val result = VolumeGainerEngine.computeFromDailyBars(
            symbol = "DEAD.NS",
            rawDailyCandles = bars,
            currentVolume = 5000L,
            referenceTimeMillis = wednesdayMiddayMillis
        )
        assertFalse(result.hasData)
        assertNull(result.prevChangePct)
        assertNull(result.sma5ChangePct)
        assertNull(result.sma20ChangePct)
        assertEquals(0, result.vgScore)
    }

    @Test
    fun `weekend snapshot compares latest completed trading day against previous day`() {
        // Sunday 2026-12-27 12:00:00 IST
        val sundayMillis = wednesdayMiddayMillis + 4L * daySec * 1000L
        val fridaySec = wednesdaySec + 2L * daySec
        val thursdaySec = wednesdaySec + 1L * daySec
        val bars = listOf(
            OhlcCandle(thursdaySec, 100.0, 102.0, 99.0, 101.0, 1000L),
            OhlcCandle(fridaySec, 101.0, 104.0, 100.0, 103.0, 1600L)
        )
        val result = VolumeGainerEngine.computeFromDailyBars(
            symbol = "TCS.NS",
            rawDailyCandles = bars,
            currentVolume = 1600L,
            referenceTimeMillis = sundayMillis
        )
        // Friday 1600 vs Thursday 1000 = +60%
        assertEquals(60.0, result.prevChangePct!!, 0.01)
        assertEquals(VolumeGainerBand.HIGH, result.band)
    }

    @Test
    fun `compact percent formatting handles null zero small large and extreme values`() {
        assertEquals("—", VolumeGainerEngine.formatCompactPercent(null))
        assertEquals("0.0%", VolumeGainerEngine.formatCompactPercent(0.01))
        assertEquals("+45.2%", VolumeGainerEngine.formatCompactPercent(45.23))
        assertEquals("-18.4%", VolumeGainerEngine.formatCompactPercent(-18.44))
        assertEquals("+142%", VolumeGainerEngine.formatCompactPercent(142.4))
        assertEquals("+1.3k%", VolumeGainerEngine.formatCompactPercent(1250.0))
        assertEquals("+12k%", VolumeGainerEngine.formatCompactPercent(12400.0))
    }

    @Test
    fun `filters out zero and negative daily bars before computing sma`() {
        val mixedBars = listOf(
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 7 * daySec, 1000L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 6 * daySec, 0L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 5 * daySec, -50L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 4 * daySec, 1000L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 3 * daySec, 1000L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 2 * daySec, 1000L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 1 * daySec, 1000L),
            // Today's incomplete/live bar must be excluded from SMA denominator
            com.example.data.repository.DailyVolumeBar(wednesdaySec, 3000L)
        )

        val result = VolumeGainerEngine.computeFromDailyVolumeBars(
            symbol = "INFY.NS",
            rawDailyBars = mixedBars,
            currentVolume = 2000L,
            referenceTimeMillis = wednesdayMiddayMillis
        )

        // Exactly 5 valid completed days (each 1000L); today's 3000L bar updates effective current vol
        assertEquals(5, result.completedDaysCount)
        assertEquals(3000L, result.currentVolume)
        // (3000 - 1000) / 1000 * 100 = +200%
        assertEquals(200.0, result.prevChangePct!!, 0.01)
        assertEquals(200.0, result.sma5ChangePct!!, 0.01)
        assertNull(result.sma10ChangePct)
    }

    @Test
    fun `compact bar encoding round trip skips invalid entries`() {
        val bars = listOf(
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 2 * daySec, 1500L),
            com.example.data.repository.DailyVolumeBar(0L, 999L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 1 * daySec, 0L),
            com.example.data.repository.DailyVolumeBar(wednesdaySec - 1 * daySec, 2200L)
        )
        val encoded = VolumeGainerEngine.encodeCompactBars(bars)
        val decoded = VolumeGainerEngine.decodeCompactBars(encoded)
        assertEquals(2, decoded.size)
        assertEquals(1500L, decoded[0].volume)
        assertEquals(2200L, decoded[1].volume)
    }

    @Test
    fun `ensureDailyHistory fetches once and emits reactive stateflow update`() =
        kotlinx.coroutines.runBlocking {
            VolumeGainerEngine.resetForTest()
            try {
                var fetchCount = 0
                val nowSec = System.currentTimeMillis() / 1000L
                val yearBars = (205 downTo 1).map { daysAgo ->
                    com.example.data.repository.DailyVolumeBar(
                        timestampSec = nowSec - daysAgo * daySec,
                        volume = 1000L
                    )
                }
                VolumeGainerEngine.dailyVolumeFetcher = { _ ->
                    fetchCount++
                    yearBars
                }

                VolumeGainerEngine.ensureDailyHistory(
                    symbols = listOf("HDFCBANK.NS", "HDFCBANK"),
                    liveVolumesBySymbol = mapOf("HDFCBANK" to 1500L)
                )

                val emitted = kotlinx.coroutines.withTimeout(3000L) {
                    var found: com.example.data.repository.VolumeGainerResult? = null
                    while (found == null) {
                        val candidate = VolumeGainerEngine.results.value["HDFCBANK"]
                        if (candidate != null && candidate.sma200ChangePct != null) {
                            found = candidate
                        } else {
                            kotlinx.coroutines.delay(25L)
                        }
                    }
                    found
                }

                assertEquals(1, fetchCount)
                assertEquals(8, emitted.availableMetricsCount)
                assertEquals(50.0, emitted.sma200ChangePct!!, 0.01)

                // Subsequent call on same day must not refetch
                VolumeGainerEngine.ensureDailyHistory(listOf("HDFCBANK.NS"))
                kotlinx.coroutines.delay(100L)
                assertEquals(1, fetchCount)
            } finally {
                VolumeGainerEngine.resetForTest()
            }
        }

    @Test
    fun `screener evaluates vg percent and score rules directly from VolumeGainerEngine getResult`() =
        kotlinx.coroutines.runBlocking {
            VolumeGainerEngine.resetForTest()
            try {
                val nowSec = System.currentTimeMillis() / 1000L
                val bars60 = (60 downTo 1).map { daysAgo ->
                    com.example.data.repository.DailyVolumeBar(
                        timestampSec = nowSec - daysAgo * daySec,
                        volume = 1000L
                    )
                }
                VolumeGainerEngine.dailyVolumeFetcher = { bars60 }
                VolumeGainerEngine.ensureDailyHistory(
                    symbols = listOf("SBIN.NS"),
                    liveVolumesBySymbol = mapOf("SBIN" to 1500L)
                )
                kotlinx.coroutines.withTimeout(3000L) {
                    while (VolumeGainerEngine.getResult("SBIN")?.sma5ChangePct == null) {
                        kotlinx.coroutines.delay(25L)
                    }
                }
                val sbinMetrics = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 12.0, roePct = 15.0)
                val stock = com.example.domain.model.IntradayStock(
                    metadata = com.example.domain.model.StockMetadata(
                        symbol = "SBIN",
                        ticker = "SBIN",
                        companyName = "State Bank of India",
                        sector = "Banking",
                        marketCapCategory = com.example.domain.model.MarketCapCategory.LARGE,
                        marketCapCr = 500_000L,
                        fundamentals = sbinMetrics
                    ),
                    lastPrice = 800.0,
                    previousClose = 790.0,
                    openPrice = 792.0,
                    dayHigh = 805.0,
                    dayLow = 788.0,
                    week52High = 900.0,
                    week52Low = 650.0,
                    volume = 1500L,
                    weekAvgVolume = 1000L,
                    volumeVsWeekAvgPercent = 50.0,
                    downFrom52WHighPercent = -11.1,
                    upFrom52WLowPercent = 23.1,
                    change = 10.0,
                    changePercent = 1.27,
                    candles = emptyList(),
                    technicals = com.example.domain.model.TechnicalSummary(
                        rsi14 = 55.0,
                        macdLine = 0.0,
                        macdSignal = 0.0,
                        macdHistogram = 0.0,
                        isMacdBullish = false,
                        vwap = 800.0,
                        vwapSeries = emptyList(),
                        ema20Series = emptyList(),
                        ema50Series = emptyList(),
                        volumeRatio = 1.5,
                        pivots = com.example.domain.model.PivotLevels(800.0, 810.0, 820.0, 790.0, 780.0),
                        primarySignal = com.example.domain.model.IntradaySignal.CONSOLIDATING,
                        technicalScore = 50,
                        technicalRating = com.example.domain.model.ScoreRating.NEUTRAL
                    ),
                    fundamentalSummary = com.example.domain.model.FundamentalSummary(
                        metrics = sbinMetrics,
                        fundamentalScore = 50,
                        fundamentalRating = com.example.domain.model.ScoreRating.NEUTRAL
                    ),
                    lastUpdatedMillis = 0L
                )
                // Exact +50.0% across Pre V %, SMA 5 %, SMA 20 %, SMA 50 %
                assertTrue(
                    com.example.domain.indicator.ScreenerEvaluator.evaluateVolumeRule(
                        stock,
                        com.example.domain.model.VolumeConditionRule(
                            id = "vg1",
                            vgMetric = com.example.domain.model.VolumeGainerPresetMetric.PREV_PCT,
                            vgOperator = com.example.domain.model.VolumeGainerOperator.GTE,
                            vgThreshold = 50.0
                        )
                    )
                )
                assertFalse(
                    com.example.domain.indicator.ScreenerEvaluator.evaluateVolumeRule(
                        stock,
                        com.example.domain.model.VolumeConditionRule(
                            id = "vg2",
                            vgMetric = com.example.domain.model.VolumeGainerPresetMetric.PREV_PCT,
                            vgOperator = com.example.domain.model.VolumeGainerOperator.GT,
                            vgThreshold = 50.0
                        )
                    )
                )
                // Negative decimal threshold check
                assertFalse(
                    com.example.domain.indicator.ScreenerEvaluator.evaluateVolumeRule(
                        stock,
                        com.example.domain.model.VolumeConditionRule(
                            id = "vg3",
                            vgMetric = com.example.domain.model.VolumeGainerPresetMetric.SMA_5_PCT,
                            vgOperator = com.example.domain.model.VolumeGainerOperator.LTE,
                            vgThreshold = -10.5
                        )
                    )
                )
                // Missing SMA 200 % must cleanly evaluate to false
                assertFalse(
                    com.example.domain.indicator.ScreenerEvaluator.evaluateVolumeRule(
                        stock,
                        com.example.domain.model.VolumeConditionRule(
                            id = "vg4",
                            vgMetric = com.example.domain.model.VolumeGainerPresetMetric.SMA_200_PCT,
                            vgOperator = com.example.domain.model.VolumeGainerOperator.GT,
                            vgThreshold = -999.0
                        )
                    )
                )
                // VG Score check uses exact VolumeGainerResult.vgScore
                val expectedScore = VolumeGainerEngine.getResult("SBIN")!!.vgScore.toDouble()
                assertTrue(
                    com.example.domain.indicator.ScreenerEvaluator.evaluateVolumeRule(
                        stock,
                        com.example.domain.model.VolumeConditionRule(
                            id = "vg5",
                            vgMetric = com.example.domain.model.VolumeGainerPresetMetric.VG_SCORE,
                            vgOperator = com.example.domain.model.VolumeGainerOperator.GTE,
                            vgThreshold = expectedScore
                        )
                    )
                )
            } finally {
                VolumeGainerEngine.resetForTest()
            }
        }

    @Test
    fun `prev change pct trusts live current volume even when today bar mirrors yesterday volume`() {
        // Monday 2026-12-28 13:36 IST (08:06 UTC)
        val mondayIst1336Millis = 1798445160L * 1000L
        val fridaySec = mondayIst1336Millis / 1000L - 3L * 86_400L
        val thursdaySec = fridaySec - 86_400L
        val poisonedTodaySec = mondayIst1336Millis / 1000L

        val bars = listOf(
            com.example.data.repository.DailyVolumeBar(timestampSec = thursdaySec, volume = 50_000L),
            com.example.data.repository.DailyVolumeBar(timestampSec = fridaySec, volume = 114_000L),
            com.example.data.repository.DailyVolumeBar(timestampSec = poisonedTodaySec, volume = 114_000L) // poisoned copy of yesterday
        )

        // Live cumulative volume today is 57,000 vs yesterday's 114,000 => -50.0% (NOT 0.0%)
        val res = VolumeGainerEngine.computeFromDailyVolumeBars(
            symbol = "TEST",
            rawDailyBars = bars,
            currentVolume = 57_000L,
            fallbackPrevVolume = 60_000L,
            referenceTimeMillis = mondayIst1336Millis
        )
        assertEquals(57_000L, res.currentVolume)
        assertNotNull(res.prevChangePct)
        assertEquals(-50.0, res.prevChangePct!!, 0.01)

        // When live volume equals previous day's completed candle volume during live hours, Prev = 0.0%
        val barsCompletedOnly = listOf(
            com.example.data.repository.DailyVolumeBar(timestampSec = thursdaySec, volume = 50_000L),
            com.example.data.repository.DailyVolumeBar(timestampSec = fridaySec, volume = 114_000L)
        )
        val resExact = VolumeGainerEngine.computeFromDailyVolumeBars(
            symbol = "TEST",
            rawDailyBars = barsCompletedOnly,
            currentVolume = 171_000L,
            referenceTimeMillis = mondayIst1336Millis
        )
        assertEquals(171_000L, resExact.currentVolume)
        assertNotNull(resExact.prevChangePct)
        assertEquals(50.0, resExact.prevChangePct!!, 0.01)
    }
}

