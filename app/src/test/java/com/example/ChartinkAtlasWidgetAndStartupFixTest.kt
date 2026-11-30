package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Dashboard
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.network.ChartinkDataParserService
import com.example.data.network.ChartinkScannedStockDto
import com.example.data.repository.StockRepository
import com.example.ui.components.ChartinkScreenerWebView
import com.example.ui.theme.IntradayPulseTheme
import com.example.util.ScreenerConditionFilterUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ChartinkAtlasWidgetAndStartupFixTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("chartink_atlas_live_cache_v1", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    context.getSharedPreferences("chartink_atlas_customizations_v1", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @Test
  fun parseAtlasWidgetResponses_handlesAllChartinkGroupDataSchemas() {
    // 1. Column-oriented maps inside groupData.results
    val colOrientedJson = """
      {
        "metaData": [{ "columnAliases": ["P%", "V%", "H%", "L%"] }],
        "groupData": [
          {
            "name": "All",
            "results": [
              { "RELIANCE": 2.45, "TCS": 1.15 },
              { "RELIANCE": 180.0, "TCS": 60.0 },
              { "RELIANCE": -3.1, "TCS": -5.5 },
              { "RELIANCE": 42.0, "TCS": 18.5 }
            ]
          }
        ]
      }
    """.trimIndent()

    val colRows = ChartinkDataParserService.parseDetailedScreenerRows(colOrientedJson)
    assertEquals(2, colRows.size)
    assertEquals("RELIANCE", colRows[0].symbol)
    assertEquals(2.45, colRows[0].perChg, 0.01)
    assertEquals(-3.1, colRows[0].highPct, 0.01)
    assertEquals(42.0, colRows[0].lowPct, 0.01)
    assertEquals("TCS", colRows[1].symbol)
    assertEquals(1.15, colRows[1].perChg, 0.01)

    // 2. 2D nested column maps inside groupData.results
    val nested2dJson = """
      {
        "metaData": [{ "columnAliases": ["P%", "V%"] }],
        "groupData": [
          {
            "name": "All",
            "results": [
              [{ "INFY": 3.2, "DIXON": 4.8 }],
              [{ "INFY": 140.0, "DIXON": 220.0 }]
            ]
          }
        ]
      }
    """.trimIndent()
    val nestedRows = ChartinkDataParserService.parseDetailedScreenerRows(nested2dJson)
    assertEquals(listOf("INFY", "DIXON"), nestedRows.map { it.symbol })
    assertEquals(3.2, nestedRows[0].perChg, 0.01)
    assertEquals(4.8, nestedRows[1].perChg, 0.01)

    // 3. Symbol-keyed array maps inside groupData.results
    val symArrayJson = """
      {
        "metaData": [{ "columnAliases": ["symbol", "P%", "V%", "H%", "L%"] }],
        "groupData": [
          {
            "name": "Stock",
            "results": [
              { "BSE": [5.1, 210.0, -1.8, 120.5] },
              { "CDSL": [2.9, 130.0, -4.2, 85.0] }
            ]
          }
        ]
      }
    """.trimIndent()
    val symArrayRows = ChartinkDataParserService.parseDetailedScreenerRows(symArrayJson)
    assertEquals(listOf("BSE", "CDSL"), symArrayRows.map { it.symbol })
    assertEquals(5.1, symArrayRows[0].perChg, 0.01)
    assertEquals(-1.8, symArrayRows[0].highPct, 0.01)
    assertEquals(120.5, symArrayRows[0].lowPct, 0.01)

    // 4. Per-symbol group rows
    val perSymbolJson = """
      {
        "metaData": [{ "columnAliases": ["P%", "H%", "L%"] }],
        "groupData": [
          { "name": "HDFCBANK", "results": [1.4, -2.5, 22.0] },
          { "name": "ICICIBANK", "results": [0.95, -1.2, 31.4] }
        ]
      }
    """.trimIndent()
    val perSymRows = ChartinkDataParserService.parseDetailedScreenerRows(perSymbolJson)
    assertEquals(listOf("HDFCBANK", "ICICIBANK"), perSymRows.map { it.symbol })
    assertEquals(1.4, perSymRows[0].perChg, 0.01)
  }

  @Test
  fun atlasQueryDetectionAndWhereExtraction_preservesValidScreenerClause() {
    val qoqQuery = """( {custom_indicator_190649_start} ( select Daily "close - 1 candle ago close / 1 candle ago close * 100" as "P%" where ( {cash} ( latest close > latest ema( close,20 ) and latest volume > 100000 ) ) order by 1 desc limit 25 ) )"""
    assertTrue(ChartinkDataParserService.isAtlasWidgetQuery(qoqQuery))
    val extracted = ChartinkDataParserService.extractScreenerClauseFromAtlasQuery(qoqQuery)
    assertNotNull(extracted)
    assertTrue(extracted!!.contains("{cash}"))
    assertTrue(extracted.contains("latest close > latest ema( close,20 )"))
    assertFalse(extracted.contains("order by", ignoreCase = true))
    assertFalse(extracted.contains("limit 25", ignoreCase = true))

    val plainScan = "( {cash} ( latest close > latest vwap ) )"
    assertFalse(ChartinkDataParserService.isAtlasWidgetQuery(plainScan))
  }

  @Test
  fun parseAtlasDashboardWidgets_avoidsBaselineIdCollisionAndExtractsRawWidgetId() {
    val html = """
      <html><body>
        <atlas-dashboard :widgets='[
          {"id":1,"name":"QOQ","query":"( {custom_indicator_190649_start} ( select Daily \"close - 1 candle ago close\" as \"P%\" where ( {cash} ( latest close > 100 ) ) ) )"},
          {"id":190650,"name":"TTM","query":"select Daily \"close - 1 candle ago close / 1 candle ago close * 100\" as \"P%\" where ( {cash} ( latest volume > 50000 ) )"}
        ]'></atlas-dashboard>
      </body></html>
    """.trimIndent()

    val widgets = ChartinkDataParserService.parseAtlasDashboardWidgetsFromHtml(html, "488230")
    assertEquals(2, widgets.size)
    // id=1 must NOT collide with hardcoded baseline "488230-1"
    assertEquals("488230-w-1", widgets[0].id)
    assertEquals("1", widgets[0].rawWidgetId)
    assertTrue(widgets[0].scanClauseFallback.contains("latest close > 100"))

    // Large real Chartink ID keeps "488230-190650" cleanly without ".0"
    assertEquals("488230-190650", widgets[1].id)
    assertEquals("190650", widgets[1].rawWidgetId)
    assertTrue(widgets[1].scanClauseFallback.contains("latest volume > 50000"))
  }

  @Test
  fun screenerConditionFilterUtil_doesNotDropStocksOnAtlasSelectQueries() {
    val stock = Stock(
      symbol = "RELIANCE",
      name = "Reliance Industries",
      price = 2950.0,
      change = 45.0,
      changePercent = 1.55,
      volume = 4_000_000L,
      avgVolume = 2_000_000L,
      rVol = 2.0,
      high52W = 3100.0,
      low52W = 2200.0,
      dayHigh = 2970.0,
      dayLow = 2910.0,
      open = 2915.0,
      prevClose = 2905.0,
      sector = "Energy",
      marketCapCategory = "Large Cap",
      rsi = 62.0,
      macdSignal = "Bullish",
      ema20 = 2900.0,
      ema50 = 2850.0,
      ema200 = 2720.0,
      vwap = 2940.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "QOQ"
    )
    val atlasSelectQuery = """( {custom_indicator_190649_start} ( select Daily "close - 1 candle ago close / 1 candle ago close * 100" as "P%" where ( {cash} ( latest close > 0 ) ) ) )"""
    assertTrue(ScreenerConditionFilterUtil.matchesScannerConditions(stock, atlasSelectQuery, matchAll = true))
  }

  @Test
  fun stockRepository_persistsAndRestoresLiveAtlasWidgetsAndZeroCloseSymbols() {
    val repo1 = StockRepository().apply { attachContext(context) }
    val html = """
      <html><body>
        <atlas-dashboard :widgets='[
          {"id":190649,"name":"QOQ","query":"select Daily \"close\" where ( {cash} ( latest close > 0 ) )"},
          {"id":190650,"name":"TTM","query":"select Daily \"close\" where ( {cash} ( latest close > 0 ) )"}
        ]'></atlas-dashboard>
      </body></html>
    """.trimIndent()
    assertEquals(2, repo1.syncLiveAtlasWidgetsFromHtml(html, "488230"))
    assertTrue(repo1.isAtlasDashboardLiveSynced.value)

    // Merge a stock returned by an Atlas widget without a Close column (close == 0.0)
    repo1.mergeLiveScannedStocks(
      dtos = listOf(
        ChartinkScannedStockDto(
          sr = 1,
          symbol = "KAYNES",
          name = "Kaynes Technology",
          close = 0.0,
          perChg = 3.45,
          volume = 0L
        )
      ),
      scannerId = "488230-190649",
      scannerTitle = "QOQ"
    )

    val dash1 = repo1.dashboards.value.first { it.id == "488230" }
    assertEquals(listOf("KAYNES"), dash1.scanners.first { it.id == "488230-190649" }.stockSymbols)

    // Fresh repository instance restores live #488230 widgets & symbols immediately without blank screen
    val repo2 = StockRepository().apply { attachContext(context) }
    assertTrue(repo2.isAtlasDashboardLiveSynced.value)
    val dash2 = repo2.dashboards.value.first { it.id == "488230" }
    assertEquals(listOf("QOQ", "TTM"), dash2.scanners.map { it.title })
    assertEquals(listOf("KAYNES"), dash2.scanners.first { it.title == "QOQ" }.stockSymbols)
  }

  @Test
  fun chartinkScreenerWebView_rendersImmediateNonBlankUiOnColdStart() {
    val sampleDash = Dashboard(
      id = "488230",
      title = "Chartink Atlas Dashboard (#488230)",
      creator = "Chartink Atlas",
      description = "Live Atlas #488230",
      scanners = listOf(
        Scanner(
          id = "488230-190649",
          title = "QOQ",
          description = "Live QOQ widget",
          chartinkQuery = "select Daily \"close\" where ( {cash} ( latest close > 0 ) )",
          category = "Momentum",
          timeframe = "3 min",
          sentiment = "BULLISH",
          stockSymbols = listOf("RELIANCE")
        )
      ),
      tags = listOf("Atlas")
    )
    val sampleStock = Stock(
      symbol = "RELIANCE",
      name = "Reliance Industries",
      price = 2950.0,
      change = 45.0,
      changePercent = 1.55,
      volume = 4_000_000L,
      avgVolume = 2_000_000L,
      rVol = 2.0,
      high52W = 3100.0,
      low52W = 2200.0,
      dayHigh = 2970.0,
      dayLow = 2910.0,
      open = 2915.0,
      prevClose = 2905.0,
      sector = "Energy",
      marketCapCategory = "Large Cap",
      rsi = 62.0,
      macdSignal = "Bullish",
      ema20 = 2900.0,
      ema50 = 2850.0,
      ema200 = 2720.0,
      vwap = 2940.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "QOQ"
    )

    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        ChartinkScreenerWebView(
          lastUpdatedText = "10:15:30 AM",
          refreshCountdownSec = 10,
          refreshIntervalSec = 15,
          isMarketOpen = true,
          dashboards = listOf(sampleDash),
          stocks = listOf(sampleStock),
          isAtlasDashboardLiveSynced = true,
          onRefreshTriggered = {},
          onStockClicked = { _, _, _, _, _, _ -> }
        )
      }
    }

    composeRule.waitForIdle()
    // Must render Native Compose Atlas Engine immediately (never a blank WebView)
    composeRule.onNodeWithTag("native_chartink_engine_list").assertIsDisplayed()
    composeRule.onNodeWithText("QOQ").assertIsDisplayed()
    composeRule.onNodeWithText("RELIANCE").assertIsDisplayed()
  }
}
