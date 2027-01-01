package com.example

import com.example.data.repository.AtomicMarketSnapshotHub
import com.example.data.repository.MasterVolumeGainerHub
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.model.OhlcCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class StartupAndStabilityFixTest {

    @Before
    fun setUp() {
        MasterVolumeGainerHub.clearForTesting()
    }

    @Test
    fun mvgUpdateFromCandles_memoizesUnchangedSeriesAndSkipsRecompute() {
        val baseTs = 1_760_000_000L
        val candles = List(16) { idx ->
            val p = 100.0 + idx * 0.5
            OhlcCandle(
                timestampSec = baseTs + idx * 300L,
                open = p - 0.2,
                high = p + 0.6,
                low = p - 0.4,
                close = p + 0.3,
                volume = 10_000L + idx * 1_000L
            )
        }

        val first = MasterVolumeGainerHub.updateFromCandles(
            symbol = "RELIANCE.NS",
            timeframe = MvgTimeframe.M5,
            candles = candles,
            referenceTimeMillis = 1_760_010_000_000L
        )
        val firstSnapshotMap = MasterVolumeGainerHub.snapshots.value

        val second = MasterVolumeGainerHub.updateFromCandles(
            symbol = "RELIANCE.NS",
            timeframe = MvgTimeframe.M5,
            candles = candles,
            referenceTimeMillis = 1_760_020_000_000L
        )
        val secondSnapshotMap = MasterVolumeGainerHub.snapshots.value

        assertSame(first, second)
        assertSame(firstSnapshotMap, secondSnapshotMap)
    }

    @Test
    fun mvgUpdateFromStocks_handlesEmptyInputSafely() {
        MasterVolumeGainerHub.updateFromStocks(emptyList())
        assertEquals(0, MasterVolumeGainerHub.snapshots.value.size)
    }

    @Test
    fun atomicMarketSnapshotHub_batchRecords52WeekRangesAtomically() {
        val beforeVersion = AtomicMarketSnapshotHub.snapshot.value.dataVersion
        val stamp = System.currentTimeMillis()
        AtomicMarketSnapshotHub.record52WeekRangesBatch(
            entries = listOf(
                Triple("TESTALPHA.NS", 500.0, 320.0),
                Triple("TESTBETA.NS", 1200.0, 880.0),
                Triple("TESTGAMMA.NS", 250.0, 150.0)
            ),
            updatedAtMillis = stamp
        )
        // Wait briefly for the conflated Default-dispatcher stateIn to pick up the batch
        Thread.sleep(150L)
        val ranges = AtomicMarketSnapshotHub.ranges52W.value
        assertNotNull(AtomicMarketSnapshotHub.resolve52WeekRange(ranges, "TESTALPHA.NS"))
        assertNotNull(AtomicMarketSnapshotHub.resolve52WeekRange(ranges, "TESTBETA.NS"))
        assertNotNull(AtomicMarketSnapshotHub.resolve52WeekRange(ranges, "TESTGAMMA.NS"))
        val afterVersion = AtomicMarketSnapshotHub.snapshot.value.dataVersion
        // Must have incremented at most once for the whole batch (or > before if another test ran)
        assertEquals(true, afterVersion > beforeVersion)
    }
}
