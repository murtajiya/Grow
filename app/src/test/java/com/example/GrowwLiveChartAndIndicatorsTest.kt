package com.example

import com.example.data.model.Candle
import com.example.data.network.ChartinkDataParserService
import com.example.data.network.TechnicalAnalysisEngine
import com.example.data.repository.StockRepository
import com.example.ui.components.ChartAnnotation
import com.example.ui.components.ChartDrawingTool
import com.example.ui.viewmodel.ChartinkViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class GrowwLiveChartAndIndicatorsTest {

  private fun sampleCandles(count: Int = 35, startPrice: Double = 100.0): List<Candle> {
    return (0 until count).map { idx ->
      val close = startPrice + idx * 1.5 + (if (idx % 4 == 0) -1.0 else 0.5)
      Candle(
        timeLabel = "D${idx + 1}",
        open = close - 0.8,
        high = close + 1.4,
        low = close - 1.2,
        close = close,
        volume = 50_000L + idx * 2_500L
      )
    }
  }

  private fun buildYahooPayload(timestampsSec: List<Long>, closes: List<Double>): String {
    val opens = closes.map { it - 1.0 }
    val highs = closes.map { it + 2.0 }
    val lows = closes.map { it - 2.0 }
    val vols = List(closes.size) { 100_000L }
    return """
      {
        "chart": {
          "result": [{
            "meta": { "previousClose": ${closes.first() - 2.0} },
            "timestamp": [${timestampsSec.joinToString(",")}],
            "indicators": {
              "quote": [{
                "open": [${opens.joinToString(",")}],
                "high": [${highs.joinToString(",")}],
                "low": [${lows.joinToString(",")}],
                "close": [${closes.joinToString(",")}],
                "volume": [${vols.joinToString(",")}]
              }]
            }
          }]
        }
      }
    """.trimIndent()
  }

  @Test
  fun parseYahooTimeframeCandlesJson_supportsAllSevenGrowwTimeframes() {
    val startIntraday = 1794455100L
    val intradayTs = (0 until 40).map { startIntraday + it * 300L }
    val intradayCloses = (0 until 40).map { 1500.0 + it * 1.2 }
    val intradayBars1D = ChartinkDataParserService.parseYahooTimeframeCandlesJson(
      buildYahooPayload(intradayTs, intradayCloses),
      "1D"
    )
    assertEquals(40, intradayBars1D.size)
    assertTrue("Intraday 1D bars should show HH:mm", intradayBars1D.first().timeLabel.contains(":"))

    val startDaily = 1770000000L
    val timeframes = listOf("1W", "1M", "3M", "6M", "1Y", "5Y")
    val barStepSec = mapOf(
      "1W" to 900L,
      "1M" to 3600L,
      "3M" to 86400L,
      "6M" to 86400L,
      "1Y" to 86400L,
      "5Y" to 604800L
    )
    timeframes.forEach { tf ->
      val step = barStepSec[tf] ?: 86400L
      val count = 60
      val ts = (0 until count).map { startDaily + it * step }
      val closes = (0 until count).map { 500.0 + it * 2.5 }
      val parsed = ChartinkDataParserService.parseYahooTimeframeCandlesJson(
        buildYahooPayload(ts, closes),
        tf
      )
      assertEquals("Timeframe $tf should preserve bars cleanly", count, parsed.size)
    }
  }

  @Test
  fun technicalSeriesCalculators_produceAccurateSmaEmaVwapRsiAndMacd() {
    val candles = sampleCandles(40, startPrice = 200.0)
    val closes = candles.map { it.close }

    val sma20 = TechnicalAnalysisEngine.calculateSmaSeries(closes, 20)
    val ema20 = TechnicalAnalysisEngine.calculateEmaSeries(closes, 20)
    val vwap = TechnicalAnalysisEngine.calculateVwapSeries(candles)
    val rsi = TechnicalAnalysisEngine.calculateRsiSeries(closes, 14)
    val macd = TechnicalAnalysisEngine.calculateMacdSeries(closes)

    assertEquals(closes.size, sma20.size)
    assertEquals(closes.size, ema20.size)
    assertEquals(closes.size, vwap.size)
    assertEquals(closes.size, rsi.size)
    assertEquals(closes.size, macd.size)

    val expectedLastSma20 = TechnicalAnalysisEngine.round2(closes.takeLast(20).average())
    assertEquals(expectedLastSma20, sma20.last(), 0.01)
    assertTrue("Uptrending series should have RSI > 55", rsi.last() > 55.0)
    assertTrue("Uptrending series should have positive MACD line", macd.last().macd > 0.0)
  }

  @Test
  fun calculatePeriodReturn_usesRealBaseAndLatestWithoutDummyValues() {
    val repo = StockRepository()
    val baseStock = repo.stocks.value.first().copy(price = 1100.0, prevClose = 1000.0, change = 100.0, changePercent = 10.0)
    val candles = sampleCandles(25, startPrice = 900.0)

    val ret1D = TechnicalAnalysisEngine.calculatePeriodReturn("1D", baseStock, candles)
    assertEquals(10.0, ret1D.changePercent, 0.01)

    val ret1M = TechnicalAnalysisEngine.calculatePeriodReturn("1M", baseStock, candles)
    val expectedPct = ((1100.0 - candles.first().close) / candles.first().close) * 100.0
    assertEquals(expectedPct, ret1M.changePercent, 0.05)

    val analysis = TechnicalAnalysisEngine.evaluateGrowwChartAnalysis("1M", baseStock, candles)
    assertTrue("Verdict should be non-blank", analysis.verdict.isNotBlank())
    assertEquals(7, analysis.signals.size)
  }

  @Test
  fun chartinkViewModel_symbolClickOpensLiveChartAndSupportsDrawings() = runTest {
    val repo = StockRepository()
    val vm = ChartinkViewModel(repository = repo)

    assertEquals("1D", vm.selectedTimeframe.value)
    assertEquals(ChartDrawingTool.CURSOR, vm.activeDrawingTool.value)

    // Clicking stock symbol from screener must open live chart detail directly
    vm.onStockClickedFromWeb("RELIANCE", "Reliance Industries", "2950.5", "+1.8%", "1200000", "{}")
    assertTrue(vm.isViewingStockDetail.value)
    assertEquals("RELIANCE", vm.selectedStock.value?.symbol)

    // Drawing tools add / undo / clear per (symbol, timeframe)
    vm.setDrawingTool(ChartDrawingTool.TRENDLINE)
    assertEquals(ChartDrawingTool.TRENDLINE, vm.activeDrawingTool.value)

    val tl = ChartAnnotation.TrendLine("1", 2f, 2900.0, 10f, 2960.0)
    val hl = ChartAnnotation.HorizontalLine("2", 2925.0, "Support")
    vm.addChartAnnotation("RELIANCE", "1D", tl)
    vm.addChartAnnotation("RELIANCE", "1D", hl)

    val key = vm.annotationKey("RELIANCE", "1D")
    assertEquals(2, vm.chartAnnotations.value[key]?.size)

    vm.undoChartAnnotation("RELIANCE", "1D")
    assertEquals(1, vm.chartAnnotations.value[key]?.size)
    assertFalse(vm.chartAnnotations.value[key]?.any { it is ChartAnnotation.HorizontalLine } == true)

    vm.clearChartAnnotations("RELIANCE", "1D")
    assertTrue(vm.chartAnnotations.value[key].isNullOrEmpty())
  }
}
