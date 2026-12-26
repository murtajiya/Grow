package com.example

import com.example.data.remote.ScannerColumns
import com.example.data.repository.MarketRepository
import com.example.domain.model.OhlcCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTickSanityAndSourceSeparationTest {

    @Test
    fun isLiveTickPriceSane_rejectsJublingreaAndTrualtPercentChangeCorruption() {
        // Screenshot 1: JUBLINGREA price=14.90, changePct=+14.90, prevClose/vwap ~ 659.56
        assertFalse(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 14.90,
                referencePrevClose = 660.0,
                referenceVwap = 659.56,
                changePct = 14.90,
                symbolForLog = "JUBLINGREA.NS"
            )
        )
        // Screenshot 2: TRUALT price=15.00, changePct=+15.00, prevClose/vwap ~ 316.67
        assertFalse(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 15.00,
                referencePrevClose = 337.70,
                referenceVwap = 316.67,
                changePct = 15.00,
                symbolForLog = "TRUALT.NS"
            )
        )
        // Normal intraday tick within bounds is accepted
        assertTrue(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 664.25,
                referencePrevClose = 659.00,
                referenceVwap = 659.56,
                changePct = 0.80,
                symbolForLog = "JUBLINGREA.NS"
            )
        )
        // Non-positive or NaN prices are rejected
        assertFalse(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 0.0,
                referencePrevClose = 660.0,
                symbolForLog = "JUBLINGREA.NS"
            )
        )
        assertFalse(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = Double.NaN,
                referencePrevClose = 660.0,
                symbolForLog = "JUBLINGREA.NS"
            )
        )
    }

    @Test
    fun isLiveTickPriceSane_allowsNormalCircuitMovesButBlocksOver35PctDeviation() {
        assertTrue(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 120.0,
                referencePrevClose = 100.0,
                changePct = 20.0
            )
        )
        assertFalse(
            MarketRepository.isLiveTickPriceSane(
                tickPrice = 60.0,
                referencePrevClose = 100.0,
                changePct = -40.0
            )
        )
    }

    @Test
    fun patchCandlesWithLiveQuote_rejectsCorruptedDropAndPreservesSeries() {
        val base = listOf(
            OhlcCandle(timestampSec = 1_700_000_000L, open = 658.0, high = 665.0, low = 655.0, close = 663.20, volume = 1200L),
            OhlcCandle(timestampSec = 1_700_000_300L, open = 663.20, high = 671.85, low = 660.0, close = 665.10, volume = 1500L)
        )
        val result = MarketRepository.patchCandlesWithLiveQuote(
            candles = base,
            livePrice = 14.90,
            liveVolume = 5000L,
            intervalSeconds = 300L,
            nowMillis = 1_700_000_350_000L
        )
        assertSame(base, result)
        assertEquals(665.10, result.last().close, 0.001)
        assertEquals(660.0, result.last().low, 0.001)
    }

    @Test
    fun stripCorruptedTailCandles_removesVerticalDropBarAndRepairsOutlierLow() {
        val corrupted = listOf(
            OhlcCandle(timestampSec = 1_700_000_000L, open = 658.0, high = 665.0, low = 655.0, close = 663.20, volume = 1200L),
            OhlcCandle(timestampSec = 1_700_000_300L, open = 663.20, high = 671.85, low = 14.90, close = 14.90, volume = 1500L)
        )
        val cleaned = MarketRepository.stripCorruptedTailCandles(corrupted)
        assertEquals(1, cleaned.size)
        assertEquals(663.20, cleaned.last().close, 0.001)

        val outlierWick = listOf(
            OhlcCandle(timestampSec = 1_700_000_000L, open = 660.0, high = 670.0, low = 14.90, close = 664.0, volume = 1200L)
        )
        val repaired = MarketRepository.stripCorruptedTailCandles(outlierWick)
        assertEquals(1, repaired.size)
        assertEquals(660.0, repaired.last().low, 0.001)
    }

    @Test
    fun scannerColumns_closeMapsToCloseNotChange() {
        val allIdx = ScannerColumns.all.withIndex().associate { it.value to it.index }
        assertEquals("close", ScannerColumns.all[allIdx.getValue("close")])
        assertEquals("change", ScannerColumns.all[allIdx.getValue("change")])
        assertTrue(allIdx.getValue("close") != allIdx.getValue("change"))

        val fastIdx = ScannerColumns.LiveFast.columns.withIndex().associate { it.value to it.index }
        assertEquals("close", ScannerColumns.LiveFast.columns[fastIdx.getValue("close")])
        assertEquals("change", ScannerColumns.LiveFast.columns[fastIdx.getValue("change")])
        assertTrue(fastIdx.getValue("close") != fastIdx.getValue("change"))
    }
}
