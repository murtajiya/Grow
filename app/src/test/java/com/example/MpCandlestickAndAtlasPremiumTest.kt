package com.example

import com.example.data.model.Candle
import com.example.data.model.Dashboard
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.repository.StockRepository
import com.example.ui.components.MpCandleEntry
import com.example.ui.components.MpCandleDataSet
import com.example.ui.viewmodel.ChartinkViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class MpCandlestickAndAtlasPremiumTest {

  @Test
  fun testMpCandleEntryPropertiesAndCalculations() {
    val entry = MpCandleEntry(
      xIndex = 0,
      shadowHigh = 2650.0,
      shadowLow = 2580.0,
      open = 2600.0,
      close = 2640.0,
      volume = 1500000L,
      timeLabel = "09:30"
    )

    assertTrue("Close >= Open must be bullish", entry.isBullish)
    assertEquals(40.0, entry.change, 0.001)
    val expectedPct = ((2640.0 - 2600.0) / 2600.0) * 100.0
    assertEquals(expectedPct, entry.changePercent, 0.001)

    val bearishEntry = MpCandleEntry(
      xIndex = 1,
      shadowHigh = 2645.0,
      shadowLow = 2570.0,
      open = 2635.0,
      close = 2590.0,
      volume = 800000L,
      timeLabel = "09:45"
    )
    assertTrue("Close < Open must be bearish", !bearishEntry.isBullish)
    assertEquals(-45.0, bearishEntry.change, 0.001)
  }

  @Test
  fun testMpCandleDataSetDefaults() {
    val dataSet = MpCandleDataSet()
    assertEquals("Historical Candles", dataSet.label)
    assertTrue("Volume bars enabled by default", dataSet.showVolumeBars)
    assertEquals(0.22f, dataSet.barSpace, 0.001f)
  }

  @Test
  fun testChartinkViewModelAtlasPremiumAutoRefreshAndMpDialog() = runTest {
    val repo = StockRepository()
    val vm = ChartinkViewModel(repository = repo)

    // Verify initial auto-refresh interval
    assertTrue("Auto-refresh should be enabled", vm.isAutoRefresh.value)
    assertTrue("Refresh interval should be positive", vm.refreshIntervalSec.value > 0)

    // Test interval selection
    vm.setRefreshIntervalSec(5)
    assertEquals(5, vm.refreshIntervalSec.value)

    vm.setRefreshIntervalSec(15)
    assertEquals(15, vm.refreshIntervalSec.value)

    // Test opening and closing MP Candlestick Dialog
    val testStock = repo.stocks.value.first()

    vm.openMpCandleDialog(testStock)
    assertEquals(testStock.symbol, vm.showMpCandleChartForStock.value?.symbol)

    vm.closeMpCandleDialog()
    assertEquals(null, vm.showMpCandleChartForStock.value)

    // Test Chart Mode Tab Switching (MP Candlestick vs Technical Overlays)
    assertEquals("MP_CANDLE", vm.selectedChartTab.value)
    vm.setChartTab("TECH_OVERLAYS")
    assertEquals("TECH_OVERLAYS", vm.selectedChartTab.value)
    vm.setChartTab("MP_CANDLE")
    assertEquals("MP_CANDLE", vm.selectedChartTab.value)

    // Test manual Atlas Batch Sync trigger
    vm.manualAtlasBatchSync()
    assertNotNull(vm.lastUpdatedTime.value)
    assertTrue("Status should indicate connected or sync", vm.liveSyncStatus.value.isNotBlank())
  }
}
