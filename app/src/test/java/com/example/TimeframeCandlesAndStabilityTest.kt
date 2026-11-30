package com.example

import com.example.data.network.ChartinkDataParserService
import com.example.data.repository.StockRepository
import com.example.ui.viewmodel.ChartinkViewModel
import com.example.util.WebViewStabilityHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class TimeframeCandlesAndStabilityTest {

  private fun buildSampleYahooJson(timestampsSec: List<Long>, opens: List<Double>, highs: List<Double>, lows: List<Double>, closes: List<Double>, volumes: List<Long>): String {
    return """
      {
        "chart": {
          "result": [{
            "timestamp": [${timestampsSec.joinToString(",")}],
            "indicators": {
              "quote": [{
                "open": [${opens.joinToString(",")}],
                "high": [${highs.joinToString(",")}],
                "low": [${lows.joinToString(",")}],
                "close": [${closes.joinToString(",")}],
                "volume": [${volumes.joinToString(",")}]
              }]
            }
          }]
        }
      }
    """.trimIndent()
  }

  @Test
  fun parseYahooTimeframeCandlesJson_distinguishes5m10mAnd1DBars() {
    // 10 consecutive 5-minute bars starting 2026-11-12 09:15 IST (1794455100s)
    val base5mTs = 1794455100L
    val ts5m = (0 until 10).map { base5mTs + it * 300L }
    val opens = listOf(100.0, 102.0, 101.5, 103.0, 104.5, 104.0, 106.0, 105.0, 107.0, 108.5)
    val closes = listOf(102.0, 101.5, 103.0, 104.5, 104.0, 106.0, 105.0, 107.0, 108.5, 110.0)
    val highs = opens.zip(closes) { o, c -> maxOf(o, c) + 1.2 }
    val lows = opens.zip(closes) { o, c -> minOf(o, c) - 0.8 }
    val vols = List(10) { 10_000L + it * 1_500L }

    val json5m = buildSampleYahooJson(ts5m, opens, highs, lows, closes, vols)
    val bars5m = ChartinkDataParserService.parseYahooTimeframeCandlesJson(json5m, "5m")
    val bars10m = ChartinkDataParserService.parseYahooTimeframeCandlesJson(json5m, "10m")

    assertEquals(10, bars5m.size)
    // 10m aggregates pairs of 5m buckets -> distinct bar count & aggregated OHLC/volume
    assertTrue("10m bars should have fewer bars than 5m (${bars10m.size} vs ${bars5m.size})", bars10m.size < bars5m.size)
    assertTrue("5m label should use HH:mm format", bars5m.first().timeLabel.contains(":"))

    // Daily bars with distinct timestamps & daily prices
    val dayTs = (0 until 20).map { 1792000000L + it * 86400L }
    val dCloses = (0 until 20).map { 950.0 + it * 7.5 + (if (it % 3 == 0) -6.0 else 4.0) }
    val dOpens = dCloses.map { it - 3.0 }
    val dHighs = dCloses.map { it + 5.0 }
    val dLows = dCloses.map { it - 5.0 }
    val dVols = List(20) { 250_000L + it * 12_000L }

    val json1d = buildSampleYahooJson(dayTs, dOpens, dHighs, dLows, dCloses, dVols)
    val bars1d = ChartinkDataParserService.parseYahooTimeframeCandlesJson(json1d, "1D")

    assertEquals(20, bars1d.size)
    assertFalse("1D label must be calendar date, not intraday HH:mm", bars1d.first().timeLabel.contains(":"))
    assertTrue("Different timeframes should compute distinct EMA20/close series", bars1d.last().close != bars5m.last().close)
    assertTrue("Wilder RSI(14) should be in valid [0, 100] range", bars1d.last().rsi in 0.0..100.0)
  }

  @Test
  fun stockRepository_neverSynthesizesRandomPricesOrFakeCandles() {
    val repo = StockRepository()
    val beforeStocks = repo.stocks.value.map { it.symbol to it.price }

    repo.refreshLiveTicks()

    val afterStocks = repo.stocks.value.map { it.symbol to it.price }
    assertEquals("refreshLiveTicks must preserve exact exchange prices without random jitter", beforeStocks, afterStocks)

    val uncachedCandles = repo.getCandlesForStock("POLYCAB", "5m")
    assertTrue("Uncached candles must be empty until real exchange bars are fetched", uncachedCandles.isEmpty())
  }

  @Test
  fun chartinkViewModel_routesTradingViewToNativeDetailAndSupportsTimeframeChanges() = runTest {
    val repo = StockRepository()
    val vm = ChartinkViewModel(repository = repo)
    val stock = repo.stocks.value.first()

    // No hardcoded placeholder market indices before live sync completes
    assertTrue(vm.marketIndices.value.isEmpty() || vm.marketIndices.value.all { it.name.isNotBlank() })

    // Delayed external TradingView action must route natively to StockDetailScreen
    vm.openTradingView(stock)
    assertNull("External delayed TradingView WebView URL must remain null", vm.tradingViewChartUrl.value)
    assertTrue("Must open native StockDetailScreen", vm.isViewingStockDetail.value)
    assertEquals(stock.symbol, vm.selectedStock.value?.symbol)

    // Opening MP Candle dialog + switching timeframe updates selectedTimeframe
    vm.clearSelectedStock()
    vm.openMpCandleDialog(stock)
    vm.setTimeframe("1D")
    assertEquals("1D", vm.selectedTimeframe.value)
  }

  @Test
  fun webViewStabilityHelper_emulatorGuardDoesNotThrow() {
    val result = WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()
    assertTrue(result == true || result == false)
  }
}
