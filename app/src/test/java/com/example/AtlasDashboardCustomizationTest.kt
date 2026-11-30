package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AtlasOptionalColumns
import com.example.data.model.Stock
import com.example.data.network.ChartinkDataParserService
import com.example.data.repository.StockRepository
import com.example.ui.components.ChartinkWebEngineHtml
import com.example.util.ScreenerConditionFilterUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AtlasDashboardCustomizationTest {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("chartink_atlas_customizations_v1", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @Test
  fun defaultAtlasDashboard488230_preservesTitleScreenersAndDefaultColumns() {
    val repo = StockRepository()
    val dash488230 = repo.dashboards.value.find { it.id == "488230" }
    assertNotNull("Dashboard #488230 must exist", dash488230)
    dash488230!!

    assertEquals("Chartink Atlas Dashboard (#488230)", dash488230.title)
    assertEquals("Chartink Atlas", dash488230.creator)
    assertEquals(8, dash488230.scanners.size)

    val ids = dash488230.scanners.map { it.id }
    assertEquals(
      listOf(
        "488230-1",
        "488230-2",
        "488230-3",
        "488230-4",
        "488230-5",
        "488230-6",
        "488230-7",
        "488230-8"
      ),
      ids
    )

    dash488230.scanners.forEach { scanner ->
      assertTrue(
        "Default optionalColumns must be empty for ${scanner.id}",
        scanner.optionalColumns.isEmpty()
      )
      assertFalse(
        "Default scanner ${scanner.id} must not be marked customized initially",
        scanner.isCustomized
      )
      assertTrue(scanner.chartinkQuery.isNotBlank())
    }
  }

  @Test
  fun parseAtlasDashboardWidgetsFromHtml_extractsInertiaWidgetsAndCsrf() {
    val sampleInertiaJson = """
      {
        "component": "Dashboard/Show",
        "props": {
          "dashboard": {
            "id": 488230,
            "name": "Atlas Master Dashboard",
            "widgets": [
              {
                "id": 9001,
                "name": "Atlas 5-Min Momentum Surge",
                "timeframe": "5 min",
                "category": "Momentum",
                "scan_clause": "( {cash} ( [0] 5 minute close > [0] 5 minute vwap and [0] 5 minute rsi( 14 ) > 60 ) )"
              },
              {
                "id": 9002,
                "name": "Bearish Intraday Breakdown",
                "scan_clause": "( {cash} ( latest close < latest ema( close,20 ) and latest volume > 100000 ) )"
              }
            ]
          }
        }
      }
    """.trimIndent().replace("\"", "&quot;")

    val html = """
      <!DOCTYPE html>
      <html>
        <head><meta name="csrf-token" content="atlas_csrf_xyz_488230"></head>
        <body>
          <div id="app" data-page="$sampleInertiaJson"></div>
        </body>
      </html>
    """.trimIndent()

    val csrf = ChartinkDataParserService.extractCsrfTokenFromHtml(html)
    assertEquals("atlas_csrf_xyz_488230", csrf)

    val widgets = ChartinkDataParserService.parseAtlasDashboardWidgetsFromHtml(html, "488230")
    assertEquals(2, widgets.size)
    assertEquals("Atlas 5-Min Momentum Surge", widgets[0].title)
    assertEquals("5 min", widgets[0].timeframe)
    assertEquals("BULLISH", widgets[0].sentiment)
    assertTrue(widgets[0].chartinkQuery.contains("vwap"))

    assertEquals("Bearish Intraday Breakdown", widgets[1].title)
    assertEquals("BEARISH", widgets[1].sentiment)
    assertEquals("Bearish", widgets[1].category)
  }

  @Test
  fun matchesScannerConditions_evaluatesTechnicalAndScoreClausesWithAndOr() {
    val strongStock = Stock(
      symbol = "DIXON",
      name = "Dixon Technologies",
      price = 14820.0,
      change = 612.0,
      changePercent = 4.31,
      volume = 890000,
      avgVolume = 280000,
      rVol = 3.18,
      high52W = 15150.0,
      low52W = 4900.0,
      dayHigh = 14940.0,
      dayLow = 14250.0,
      open = 14300.0,
      prevClose = 14208.0,
      sector = "Electronics / EMS",
      marketCapCategory = "Mid Cap",
      rsi = 74.8,
      macdSignal = "Fresh Bullish Cross",
      ema20 = 14100.0,
      ema50 = 13450.0,
      ema200 = 10800.0,
      vwap = 14710.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "Volume Breakout"
    )

    val weakStock = Stock(
      symbol = "WEAKCO",
      name = "Weak Co",
      price = 100.0,
      change = -2.0,
      changePercent = -1.96,
      volume = 50000,
      avgVolume = 100000,
      rVol = 0.5,
      high52W = 160.0,
      low52W = 95.0,
      dayHigh = 103.0,
      dayLow = 99.0,
      open = 102.0,
      prevClose = 102.0,
      sector = "Other",
      marketCapCategory = "Small Cap",
      rsi = 38.0,
      macdSignal = "Bearish",
      ema20 = 106.0,
      ema50 = 110.0,
      ema200 = 120.0,
      vwap = 101.5,
      supertrendSignal = "SELL",
      technicalRating = "Sell",
      triggeredCondition = "Breakdown"
    )

    val andQuery = "( {cash} ( latest rsi( 14 ) > 60 and latest close > latest vwap and latest close > latest ohlc and rvol > 2 ) )"
    assertTrue(ScreenerConditionFilterUtil.matchesScannerConditions(strongStock, andQuery, matchAll = true))
    assertFalse(ScreenerConditionFilterUtil.matchesScannerConditions(weakStock, andQuery, matchAll = true))

    val orQuery = "( {cash} ( latest rsi( 14 ) > 85 or latest close > latest ema( close,20 ) ) )"
    assertTrue(ScreenerConditionFilterUtil.matchesScannerConditions(strongStock, orQuery, matchAll = false))
    assertFalse(ScreenerConditionFilterUtil.matchesScannerConditions(weakStock, orQuery, matchAll = false))

    val tsQuery = "( {cash} ( latest ts_rating = strong_buy ) )"
    assertTrue(ScreenerConditionFilterUtil.matchesScannerConditions(strongStock, tsQuery, matchAll = true))
    assertFalse(ScreenerConditionFilterUtil.matchesScannerConditions(weakStock, tsQuery, matchAll = true))
  }

  @Test
  fun customizeSaveVersionRestoreAndPersistAcrossRepositoryRestart() {
    val repo = StockRepository().apply { attachContext(context) }
    val original = repo.getBaselineScanner("488230-1")
    assertNotNull(original)
    original!!

    // 1. Customize scanner & enable an optional column
    val customV1 = original.copy(
      title = "Atlas Momentum Custom v1",
      chartinkQuery = "( {cash} ( latest rsi( 14 ) > 65 and latest close > latest vwap ) )",
      timeframe = "5 min",
      matchAll = true,
      optionalColumns = listOf(AtlasOptionalColumns.RSI, AtlasOptionalColumns.VWAP)
    )
    val appliedV1 = repo.customizeScannerInDashboard(customV1, setAsDefault = false)
    assertTrue(appliedV1.isCustomized)
    assertEquals("Atlas Momentum Custom v1", appliedV1.title)
    assertEquals(listOf("RSI", "VWAP"), appliedV1.optionalColumns)

    // 2. Save named version snapshot
    val savedVer = repo.saveScannerCustomVersion(appliedV1, "Morning RSI65")
    assertEquals("488230-1", savedVer.scannerId)
    assertEquals(1, repo.savedScannerVersions.value["488230-1"]?.size)

    // 3. Edit scanner further
    val customV2 = appliedV1.copy(
      title = "Atlas Afternoon Experimental",
      chartinkQuery = "( {cash} ( latest close > latest ema( close,20 ) ) )",
      optionalColumns = emptyList()
    )
    repo.customizeScannerInDashboard(customV2, setAsDefault = false)
    val afterV2 = repo.dashboards.value.first { it.id == "488230" }.scanners.first { it.id == "488230-1" }
    assertEquals("Atlas Afternoon Experimental", afterV2.title)

    // 4. Verify persistence across fresh StockRepository instance
    val reloadedRepo = StockRepository().apply { attachContext(context) }
    val reloadedScanner = reloadedRepo.dashboards.value.first { it.id == "488230" }.scanners.first { it.id == "488230-1" }
    assertEquals("Atlas Afternoon Experimental", reloadedScanner.title)
    assertTrue(reloadedScanner.isCustomized)
    assertEquals(1, reloadedRepo.savedScannerVersions.value["488230-1"]?.size)

    // 5. Restore saved custom version
    val restoredVer = reloadedRepo.restoreScannerCustomVersion("488230-1", savedVer.versionId)
    assertNotNull(restoredVer)
    assertEquals("Atlas Momentum Custom v1", restoredVer!!.title)
    assertEquals(listOf("RSI", "VWAP"), restoredVer.optionalColumns)
    assertTrue(restoredVer.isCustomized)

    // 6. Restore original #488230 default
    val restoredDefault = reloadedRepo.restoreScannerToDefault("488230-1")
    assertNotNull(restoredDefault)
    assertEquals(original.title, restoredDefault!!.title)
    assertEquals(original.chartinkQuery, restoredDefault.chartinkQuery)
    assertTrue(restoredDefault.optionalColumns.isEmpty())
    assertFalse(restoredDefault.isCustomized)
  }

  @Test
  fun chartinkWebEngineHtml_preservesExactSevenDefaultColumnsByDefault() {
    val repo = StockRepository()
    val dash = repo.dashboards.value.first { it.id == "488230" }
    val htmlDefault = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
      dashboard = dash,
      stocks = repo.stocks.value,
      desktopGridMode = false,
      refreshIntervalSec = 30
    )

    // Exact 7 default table headers in order
    assertTrue(htmlDefault.contains(">Symbol'"))
    assertTrue(htmlDefault.contains(">P%'"))
    assertTrue(htmlDefault.contains(">V%'"))
    assertTrue(htmlDefault.contains(">H%'"))
    assertTrue(htmlDefault.contains(">L%'"))
    assertTrue(htmlDefault.contains(">TS'"))
    assertTrue(htmlDefault.contains(">FS'"))
    assertTrue(htmlDefault.contains("\"optionalColumns\":[]"))
    assertFalse(htmlDefault.contains("\"optionalColumns\":[\"RSI\""))

    // When a user explicitly enables an optional column, it is included in that widget's config
    val updatedScanners = dash.scanners.mapIndexed { idx, s ->
      if (idx == 0) s.copy(optionalColumns = listOf(AtlasOptionalColumns.OHLC), isCustomized = true) else s
    }
    val htmlWithOptional = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
      dashboard = dash.copy(scanners = updatedScanners),
      stocks = repo.stocks.value,
      desktopGridMode = false,
      refreshIntervalSec = 30
    )
    assertTrue(htmlWithOptional.contains("\"optionalColumns\":[\"OHLC\"]"))
    assertTrue(htmlWithOptional.contains("\"isCustomized\":true"))
  }

  @Test
  fun liveAtlasHtmlAndDomSync_replacesSyntheticPlaceholderScreenersAndMarksLiveSynced() {
    val repo = StockRepository()
    assertFalse(repo.isAtlasDashboardLiveSynced.value)

    // 1. Vue attribute / script JSON extraction from Chartink HTML replaces the 8 synthetic placeholders
    val vueHtml = """
      <html><body>
        <atlas-dashboard :widgets='[{"id":771,"name":"Actual Atlas Breakout Scan","scan_clause":"( {cash} ( latest close > latest vwap ) )"},{"id":772,"name":"Actual Atlas Short Scan","scan_clause":"( {cash} ( latest close < latest ema( close,20 ) ) )"}]'></atlas-dashboard>
      </body></html>
    """.trimIndent()
    val syncedFromHtml = repo.syncLiveAtlasWidgetsFromHtml(vueHtml, "488230")
    assertEquals(2, syncedFromHtml)
    assertTrue(repo.isAtlasDashboardLiveSynced.value)

    val dashAfterHtml = repo.dashboards.value.first { it.id == "488230" }
    assertEquals(2, dashAfterHtml.scanners.size)
    assertEquals(
      listOf("Actual Atlas Breakout Scan", "Actual Atlas Short Scan"),
      dashAfterHtml.scanners.map { it.title }
    )
    assertFalse(dashAfterHtml.scanners.any { it.id == "488230-1" })

    // 2. DOM extraction from rendered Chartink WebView replaces scanners with live titles + symbols
    val domJson = """
      [
        {"id":"488230-dom-1","title":"Live Web Widget Alpha","symbols":["RELIANCE","TCS"]},
        {"id":"488230-dom-2","title":"Live Web Widget Beta","symbols":["INFY"]}
      ]
    """.trimIndent()
    val syncedFromDom = repo.syncLiveAtlasWidgetsFromDomJson(domJson, "488230")
    assertEquals(2, syncedFromDom)

    val dashAfterDom = repo.dashboards.value.first { it.id == "488230" }
    assertEquals(listOf("Live Web Widget Alpha", "Live Web Widget Beta"), dashAfterDom.scanners.map { it.title })
    assertEquals(listOf("RELIANCE", "TCS"), dashAfterDom.scanners[0].stockSymbols)
  }
}
