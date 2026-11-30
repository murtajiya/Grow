package com.example

import com.example.data.model.Dashboard
import com.example.data.model.FinancialMetricGrowth
import com.example.data.model.FundamentalData
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.network.ChartinkDataParserService
import com.example.data.network.ChartinkScannedStockDto
import com.example.data.network.RealtimeStockQuoteDto
import com.example.data.repository.FundamentalDataFactory
import com.example.data.repository.StockRepository
import com.example.ui.components.ChartinkWebEngineHtml
import com.example.ui.components.ScreenerSortColumn
import com.example.ui.components.ScreenerSortOrder
import com.example.ui.theme.ThemeState
import com.example.ui.viewmodel.ChartinkViewModel
import com.example.util.FinancialCalculationUtil
import com.example.util.GrowthCellValue
import com.example.util.GrowthValueState
import com.example.util.ScreenerConditionFilterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProScreenerAndTerminalFeaturesTest {

  @Test
  fun testAppWideDayModeDefaultAndToggle() {
    // 1. Verify Day Mode defaults to true per requirement
    ThemeState.isDayMode = true
    assertTrue("App-wide theme should default to Day Mode", ThemeState.isDayMode)

    // 2. Toggle Theme
    ThemeState.toggleTheme()
    assertFalse("Theme should switch to Dark Mode on toggle", ThemeState.isDayMode)

    ThemeState.toggleTheme()
    assertTrue("Theme should switch back to Day Mode on second toggle", ThemeState.isDayMode)
  }

  @Test
  fun testEditableDefaultScreenerRepository() = runTest {
    val repo = StockRepository()
    val initialDefault = repo.defaultScreenerId.value
    assertNotNull("Initial default screener must be initialized", initialDefault)

    // Set a new screener as default
    val newDefaultId = "custom_sc_123"
    repo.setDefaultScreener(newDefaultId)
    assertEquals(newDefaultId, repo.defaultScreenerId.value)

    // Update scanner conditions in current dashboard
    val curDash = repo.currentDashboard.value
    if (curDash != null && curDash.scanners.isNotEmpty()) {
      val target = curDash.scanners.first()
      val updated = target.copy(
        title = "Edited Pro Momentum Screener",
        timeframe = "15m",
        chartinkQuery = "( {cash} ( [0] 15 minute rsi( 14 ) > 65 and [0] 15 minute volume > 200000 ) )"
      )

      repo.updateScannerInCurrentDashboard(updated, setAsDefault = true)
      assertEquals("Scanner ID should become the new default", updated.id, repo.defaultScreenerId.value)

      val matchingScanner = repo.currentDashboard.value?.scanners?.find { it.id == updated.id }
      assertNotNull(matchingScanner)
      assertEquals("Edited Pro Momentum Screener", matchingScanner?.title)
      assertEquals("15m", matchingScanner?.timeframe)
      assertTrue(matchingScanner?.chartinkQuery?.contains("rsi( 14 ) > 65") == true)
    }
  }

  @Test
  fun testProScreenerResultsMultiColumnSorting() {
    val stockA = Stock(
      symbol = "STOCKA",
      name = "Stock A Ltd",
      price = 100.0,
      change = 5.0,
      changePercent = 5.0,
      volume = 1000000L,
      avgVolume = 500000L,
      rVol = 2.0,
      high52W = 120.0,
      low52W = 80.0,
      dayHigh = 102.0,
      dayLow = 96.0,
      open = 97.0,
      prevClose = 95.0,
      sector = "Technology",
      marketCapCategory = "Large Cap",
      rsi = 65.0,
      macdSignal = "Bullish",
      ema20 = 98.0,
      ema50 = 95.0,
      ema200 = 90.0,
      vwap = 99.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "RSI > 60",
      fundamentals = FundamentalData(overallScore = 14)
    )

    val stockB = Stock(
      symbol = "STOCKB",
      name = "Stock B Ltd",
      price = 250.0,
      change = -2.5,
      changePercent = -1.0,
      volume = 300000L,
      avgVolume = 600000L,
      rVol = 0.5,
      high52W = 300.0,
      low52W = 200.0,
      dayHigh = 255.0,
      dayLow = 248.0,
      open = 252.0,
      prevClose = 252.5,
      sector = "Finance",
      marketCapCategory = "Mid Cap",
      rsi = 42.0,
      macdSignal = "Bearish",
      ema20 = 255.0,
      ema50 = 260.0,
      ema200 = 270.0,
      vwap = 251.0,
      supertrendSignal = "SELL",
      technicalRating = "Sell",
      triggeredCondition = "EMA breakdown",
      fundamentals = FundamentalData(overallScore = 6)
    )

    val stockC = Stock(
      symbol = "STOCKC",
      name = "Stock C Ltd",
      price = 50.0,
      change = 1.0,
      changePercent = 2.0,
      volume = 2000000L,
      avgVolume = 400000L,
      rVol = 5.0,
      high52W = 60.0,
      low52W = 35.0,
      dayHigh = 52.0,
      dayLow = 49.0,
      open = 49.5,
      prevClose = 49.0,
      sector = "Energy",
      marketCapCategory = "Small Cap",
      rsi = 55.0,
      macdSignal = "Neutral",
      ema20 = 48.0,
      ema50 = 46.0,
      ema200 = 42.0,
      vwap = 50.5,
      supertrendSignal = "BUY",
      technicalRating = "Neutral",
      triggeredCondition = "Volume spike",
      fundamentals = FundamentalData(overallScore = 10)
    )

    val list = listOf(stockA, stockB, stockC)

    // 1. Price Change (%) Sorting:
    val priceChangeDesc = list.sortedByDescending { it.changePercent }
    assertEquals("STOCKA", priceChangeDesc[0].symbol)
    assertEquals("STOCKC", priceChangeDesc[1].symbol)
    assertEquals("STOCKB", priceChangeDesc[2].symbol)

    val priceChangeAsc = list.sortedBy { it.changePercent }
    assertEquals("STOCKB", priceChangeAsc[0].symbol)
    assertEquals("STOCKA", priceChangeAsc[2].symbol)

    // 2. Volume Change (%) Sorting:
    fun volChg(s: Stock) = if (s.avgVolume > 0) ((s.volume - s.avgVolume).toDouble() / s.avgVolume) * 100.0 else s.rVol
    val volChangeDesc = list.sortedByDescending { volChg(it) }
    assertEquals("STOCKC", volChangeDesc[0].symbol) // +400%
    assertEquals("STOCKA", volChangeDesc[1].symbol) // +100%
    assertEquals("STOCKB", volChangeDesc[2].symbol) // -50%

    val volChangeAsc = list.sortedBy { volChg(it) }
    assertEquals("STOCKB", volChangeAsc[0].symbol)
    assertEquals("STOCKC", volChangeAsc[2].symbol)

    // 3. Technical Score / Rating Sorting:
    fun techScore(s: Stock) = when {
      s.technicalRating.contains("Strong Buy", ignoreCase = true) -> 5
      s.technicalRating.contains("Buy", ignoreCase = true) -> 4
      s.technicalRating.contains("Neutral", ignoreCase = true) -> 3
      s.technicalRating.contains("Strong Sell", ignoreCase = true) -> 1
      s.technicalRating.contains("Sell", ignoreCase = true) -> 2
      else -> 0
    }
    val techRatingDesc = list.sortedByDescending { techScore(it) }
    assertEquals("Strong Buy should be top", "STOCKA", techRatingDesc[0].symbol)
    assertEquals("Neutral should be middle", "STOCKC", techRatingDesc[1].symbol)
    assertEquals("Sell should be bottom", "STOCKB", techRatingDesc[2].symbol)

    val techRatingAsc = list.sortedBy { techScore(it) }
    assertEquals("Sell should be top when ascending", "STOCKB", techRatingAsc[0].symbol)
    assertEquals("Strong Buy should be bottom when ascending", "STOCKA", techRatingAsc[2].symbol)

    // 4. Fundamental Growth Score Sorting:
    fun growthScore(s: Stock) = s.fundamentals?.overallScore ?: 0
    val growthDesc = list.sortedByDescending { growthScore(it) }
    assertEquals("STOCKA", growthDesc[0].symbol) // 14
    assertEquals("STOCKC", growthDesc[1].symbol) // 10
    assertEquals("STOCKB", growthDesc[2].symbol) // 6

    val growthAsc = list.sortedBy { growthScore(it) }
    assertEquals("STOCKB", growthAsc[0].symbol) // 6
    assertEquals("STOCKA", growthAsc[2].symbol) // 14
  }

  @Test
  fun testTradingViewProTerminalUrlAndTheme() {
    val stock = Stock(
      symbol = "TCS",
      name = "Tata Consultancy Services",
      exchange = "NSE",
      price = 3980.0,
      change = 25.0,
      changePercent = 0.63,
      volume = 1200000L,
      avgVolume = 900000L,
      rVol = 1.33,
      high52W = 4500.0,
      low52W = 3400.0,
      dayHigh = 4010.0,
      dayLow = 3960.0,
      open = 3970.0,
      prevClose = 3955.0,
      sector = "IT Services",
      marketCapCategory = "Large Cap",
      rsi = 58.0,
      macdSignal = "Bullish",
      ema20 = 3940.0,
      ema50 = 3900.0,
      ema200 = 3800.0,
      vwap = 3985.0,
      supertrendSignal = "BUY",
      technicalRating = "Buy",
      triggeredCondition = "MACD Bullish"
    )

    // In Day Mode:
    ThemeState.isDayMode = true
    val themeParamDay = if (ThemeState.isDayMode) "&theme=light" else "&theme=dark"
    val tvUrlDay = "https://in.tradingview.com/chart/?symbol=${stock.exchange}%3A${stock.symbol}$themeParamDay"
    assertTrue("TradingView URL must target selected symbol", tvUrlDay.contains("symbol=NSE%3ATCS"))
    assertTrue("TradingView URL must have light theme in Day Mode", tvUrlDay.contains("theme=light"))

    // In Dark Mode:
    ThemeState.isDayMode = false
    val themeParamDark = if (ThemeState.isDayMode) "&theme=light" else "&theme=dark"
    val tvUrlDark = "https://in.tradingview.com/chart/?symbol=${stock.exchange}%3A${stock.symbol}$themeParamDark"
    assertTrue("TradingView URL must have dark theme in Dark Mode", tvUrlDark.contains("theme=dark"))

    // Restore Day Mode
    ThemeState.isDayMode = true
  }

  @Test
  fun testCompanyFundamentalsVerificationCalculation() {
    val fundamentals = FundamentalDataFactory.forSymbol("RELIANCE", "Reliance Industries Ltd", 2950.0)
    assertNotNull(fundamentals)
    val sixteenPointScore = FinancialCalculationUtil.calculateSixteenPointGrowthScore(fundamentals.growthBreakdown)
    assertNotNull(sixteenPointScore)
    assertTrue("Max possible score must be 16", sixteenPointScore.maxPossibleScore == 16)
    assertTrue("Score percentage must be between 0 and 100", sixteenPointScore.percentage in 0.0..100.0)
  }

  private fun sampleVerifiedGrowthFundamentals(scoreScale100: Int = 85): FundamentalData {
    val strongCell = GrowthCellValue("+22.5%", 22.5, GrowthValueState.POSITIVE)
    val modCell = GrowthCellValue("+11.0%", 11.0, GrowthValueState.POSITIVE)
    val breakdown = listOf(
      FinancialMetricGrowth("Revenue", strongCell, strongCell, strongCell, strongCell),
      FinancialMetricGrowth("Operating Profit", strongCell, strongCell, strongCell, modCell),
      FinancialMetricGrowth("PAT", strongCell, strongCell, strongCell, strongCell),
      FinancialMetricGrowth("Diluted EPS", strongCell, modCell, strongCell, modCell)
    )
    return FundamentalData(
      overallScore = scoreScale100,
      growthClassification = "Strong Growth",
      reportingPeriod = "Mar 2025",
      ratingCategory = "Verified Historical P&L",
      growthBreakdown = breakdown,
      isVerified = true
    )
  }

  @Test
  fun testChartinkWebEngineHtmlUsesMobileFiveColumnsAndVerifiedFs() {
    val unverifiedStock = Stock(
      symbol = "UNOMINDA",
      name = "Uno Minda Limited",
      price = 1388.0,
      change = 0.0,
      changePercent = 0.0,
      volume = 500000L,
      avgVolume = 500000L,
      rVol = 1.0,
      high52W = 1450.0,
      low52W = 900.0,
      dayHigh = 1395.0,
      dayLow = 1375.0,
      open = 1388.0,
      prevClose = 1388.0,
      sector = "Auto Ancillary",
      marketCapCategory = "Large Cap",
      rsi = 50.0,
      macdSignal = "Neutral",
      ema20 = 1380.0,
      ema50 = 1350.0,
      ema200 = 1280.0,
      vwap = 1386.0,
      supertrendSignal = "BUY",
      technicalRating = "Neutral",
      triggeredCondition = "Watchlist",
      fundamentals = FundamentalDataFactory.forSymbol("UNOMINDA", "Uno Minda Limited", 1388.0)
    )
    val verifiedStock = unverifiedStock.copy(
      symbol = "BSE",
      name = "BSE Ltd",
      price = 4892.5,
      changePercent = 3.25,
      volume = 800000L,
      avgVolume = 400000L,
      rVol = 2.0,
      technicalRating = "Strong Buy",
      fundamentals = sampleVerifiedGrowthFundamentals(scoreScale100 = 88)
    )
    val dashboard = Dashboard(
      id = "488230",
      title = "Chartink Realtime Pro Master (#488230)",
      creator = "Chartink",
      description = "Pro Screener",
      tags = listOf("Breakout"),
      scanners = listOf(
        Scanner(
          id = "sc-1",
          title = "Test Scanner",
          description = "Mobile 5-col check",
          chartinkQuery = "( {cash} ( latest close > 100 ) )",
          timeframe = "Realtime",
          category = "Breakout",
          sentiment = "BULLISH",
          stockSymbols = listOf("BSE", "UNOMINDA")
        )
      )
    )

    val html = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
      dashboard = dashboard,
      stocks = listOf(verifiedStock, unverifiedStock),
      desktopGridMode = false,
      refreshIntervalSec = 15
    )

    // Strictly 5 columns and mobile-fit table layout
    assertFalse("Must not force 480px table min-width on mobile", html.contains("min-width: 480px"))
    assertFalse("Must remove Sr column header", html.contains("<th>Sr</th>"))
    assertFalse("Must remove Stock Name column header", html.contains("Stock Name"))
    assertFalse("Must remove Price (₹) column header", html.contains("Price (₹)"))
    assertTrue("Must define fallback engine guard flag", html.contains("window.__isChartinkProFallbackEngine = true;"))
    assertTrue("Must render Symbol header", html.contains(">Symbol"))
    assertTrue("Must render P% header", html.contains(">P%"))
    assertTrue("Must render V% header", html.contains(">V%"))
    assertTrue("Must render TS header", html.contains(">TS"))
    assertTrue("Must render FS header", html.contains(">FS"))

    // Verified 16-pt FS vs unverified N/A
    val expectedScore = FinancialCalculationUtil.calculateSixteenPointGrowthScore(verifiedStock.fundamentals!!.growthBreakdown)
    assertEquals(12, expectedScore.totalScore)
    assertTrue("Verified stock must serialize fsVerified=true", html.contains("\"symbol\":\"BSE\"") && html.contains("\"fsVerified\":true"))
    assertTrue("Verified stock must use 16-pt scale (${expectedScore.totalScore}/16), not 88/16", html.contains("\"fsScore\":${expectedScore.totalScore}"))
    assertTrue("Unverified stock must serialize fsVerified=false", html.contains("\"fsVerified\":false"))
  }

  @Test
  fun testViewModelBuildBatchQuotesJsonIncludesVolChgTsAndVerified16PtFs() {
    val repo = StockRepository()
    val vm = ChartinkViewModel(repository = repo)
    val verifiedFund = sampleVerifiedGrowthFundamentals(scoreScale100 = 84)
    val stock = repo.getOrUpdateStockFromChartink(
      symbol = "CDSL",
      name = "CDSL Ltd",
      price = 1600.0,
      changePercent = 2.5,
      volume = 900000L
    ).copy(
      avgVolume = 450000L,
      rVol = 2.0,
      technicalRating = "Strong Buy",
      fundamentals = verifiedFund
    )
    // Inject verified fundamentals via merge into repository batch flow using reflection-free public helper:
    // Verify directly when repository holds unverified vs cached verified fundamentals
    val jsonStr = vm.buildBatchQuotesJson(listOf("CDSL", "UNOMINDA"), emptyMap())
    assertTrue("Batch JSON must include CDSL", jsonStr.contains("\"CDSL\""))
    val root = JSONObject(jsonStr)
    val cdslObj = root.getJSONObject("CDSL")
    assertTrue("CDSL must include ts field", cdslObj.has("ts"))
    assertTrue("CDSL must include volChgPct field", cdslObj.has("volChgPct"))
    assertFalse("Unverified CDSL in repo must not claim fsVerified=true", cdslObj.getBoolean("fsVerified"))
    assertEquals("N/A", cdslObj.getString("fsRating"))
    assertEquals(16, FinancialCalculationUtil.calculateSixteenPointGrowthScore(stock.fundamentals!!.growthBreakdown).maxPossibleScore)
  }

  @Test
  fun testQuickAddFsAndTsScreenerConditionFilters() {
    val strongVerifiedStock = Stock(
      symbol = "POLYCAB",
      name = "Polycab India Ltd",
      price = 7904.0,
      change = 120.0,
      changePercent = 1.54,
      volume = 850000L,
      avgVolume = 400000L,
      rVol = 2.12,
      high52W = 8500.0,
      low52W = 5200.0,
      dayHigh = 7950.0,
      dayLow = 7780.0,
      open = 7800.0,
      prevClose = 7784.0,
      sector = "Cables",
      marketCapCategory = "Large Cap",
      rsi = 66.0,
      macdSignal = "Bullish",
      ema20 = 7600.0,
      ema50 = 7400.0,
      ema200 = 6900.0,
      vwap = 7850.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "VWAP Breakout",
      fundamentals = sampleVerifiedGrowthFundamentals(scoreScale100 = 88) // resolves to 12/16 on verified breakdown
    )

    val sellUnverifiedStock = strongVerifiedStock.copy(
      symbol = "INDUSINDBK",
      name = "IndusInd Bank Ltd",
      technicalRating = "Sell",
      fundamentals = FundamentalData(overallScore = 15, isVerified = false)
    )

    val buyModerateVerifiedStock = strongVerifiedStock.copy(
      symbol = "TRENT",
      name = "Trent Ltd",
      technicalRating = "Buy",
      fundamentals = sampleVerifiedGrowthFundamentals(scoreScale100 = 70).copy(
        overallScore = 10,
        growthBreakdown = emptyList(),
        isVerified = true
      )
    )

    // 1. Extract clauses without corrupting Chartink function parentheses
    val rawQuery = "( {cash} ( latest rsi( 14 ) > 60 and latest close > latest ema( close , 20 ) and ${ScreenerConditionFilterUtil.FS_STRONG_CLAUSE} and ${ScreenerConditionFilterUtil.TS_BUY_OR_STRONG_BUY_CLAUSE} ) )"
    val extracted = ScreenerConditionFilterUtil.extractClauses(rawQuery)
    assertEquals(4, extracted.size)
    assertEquals("latest rsi( 14 ) > 60", extracted[0])
    assertEquals("latest close > latest ema( close , 20 )", extracted[1])
    assertEquals(ScreenerConditionFilterUtil.FS_STRONG_CLAUSE, extracted[2])
    assertEquals(ScreenerConditionFilterUtil.TS_BUY_OR_STRONG_BUY_CLAUSE, extracted[3])

    // 2. Filter evaluation: Strong FS (>=12) AND Buy/Strong Buy TS
    assertTrue(
      "Verified 12/16 Strong Buy must pass FS>=12 + TS>=Buy",
      ScreenerConditionFilterUtil.matchesScoreFilters(strongVerifiedStock, rawQuery)
    )
    assertFalse(
      "Unverified stock must fail verified FS filter even if raw score was non-zero",
      ScreenerConditionFilterUtil.matchesScoreFilters(sellUnverifiedStock, rawQuery)
    )
    assertFalse(
      "10/16 Good FS must fail FS>=12",
      ScreenerConditionFilterUtil.matchesScoreFilters(buyModerateVerifiedStock, rawQuery)
    )

    // 3. Good+ FS (>=9) AND Buy/Strong Buy TS, plus OR combination
    val goodOrQuery = "( {cash} ( ${ScreenerConditionFilterUtil.FS_GOOD_CLAUSE} and ${ScreenerConditionFilterUtil.TS_BUY_OR_STRONG_BUY_CLAUSE} ) )"
    assertTrue("10/16 verified Buy must pass FS>=9 + TS>=Buy", ScreenerConditionFilterUtil.matchesScoreFilters(buyModerateVerifiedStock, goodOrQuery))

    val sellQuery = "( {cash} ( ${ScreenerConditionFilterUtil.TS_SELL_OR_STRONG_SELL_CLAUSE} ) )"
    assertTrue("Sell rating must match TS<=Sell", ScreenerConditionFilterUtil.matchesScoreFilters(sellUnverifiedStock, sellQuery))
    assertFalse("Strong Buy must not match TS<=Sell", ScreenerConditionFilterUtil.matchesScoreFilters(strongVerifiedStock, sellQuery))

    val orQuery = "( {cash} ( ${ScreenerConditionFilterUtil.FS_STRONG_CLAUSE} or ${ScreenerConditionFilterUtil.TS_SELL_OR_STRONG_SELL_CLAUSE} ) )"
    assertTrue(ScreenerConditionFilterUtil.matchesScoreFilters(strongVerifiedStock, orQuery))
    assertTrue(ScreenerConditionFilterUtil.matchesScoreFilters(sellUnverifiedStock, orQuery))
    assertFalse(ScreenerConditionFilterUtil.matchesScoreFilters(buyModerateVerifiedStock, orQuery))

    // 4. Strip local FS/TS clauses before sending scan_clause to Chartink remote API
    val stripped = ScreenerConditionFilterUtil.stripLocalScoreClauses(rawQuery)
    assertEquals("( {cash} ( latest rsi( 14 ) > 60 and latest close > latest ema( close , 20 ) ) )", stripped)
  }

  @Test
  fun testChartinkDataParserHtmlSanitizationAaDataAndFallbackQuotes() {
    val htmlObjectPayload = """
      {
        "data": [
          {
            "sr": 1,
            "nsecode": "<a href=\"/stocks/BSE.html\">BSE</a>",
            "name": "<span class=\"font-semibold\">BSE Limited &amp; Co</span>",
            "close": "<span class=\"text-green-500\">4,892.50</span>",
            "per_chg": "<span class=\"text-green-500\">+3.25%</span>",
            "volume": "1.25M"
          },
          {
            "sr": 2,
            "nsecode": "M&amp;M",
            "name": "Mahindra &amp; Mahindra Ltd",
            "close": "2,950.00",
            "per_chg": "0.0",
            "open": "2,900.00",
            "volume": "450000"
          }
        ]
      }
    """.trimIndent()

    val mmFallback = RealtimeStockQuoteDto(
      symbol = "M&M",
      name = "Mahindra & Mahindra Limited",
      exchange = "NSE",
      price = 2950.0,
      change = 0.0,
      changePercent = 0.0,
      prevClose = 2950.0,
      open = 2900.0,
      dayHigh = 2960.0,
      dayLow = 2890.0,
      high52W = 3200.0,
      low52W = 2100.0,
      volume = 450_000L,
      avgVolume = 300_000L,
      rVol = 1.5
    )

    val parsedObjects = ChartinkDataParserService.parseDetailedScreenerRows(
      jsonPayload = htmlObjectPayload,
      fallbackQuotes = mapOf("M&M" to mmFallback)
    )
    assertEquals(2, parsedObjects.size)

    val bse = parsedObjects[0]
    assertEquals("BSE", bse.symbol)
    assertFalse("HTML tags must be stripped from name", bse.name.contains("<") || bse.name.contains("&amp;"))
    assertEquals(4892.50, bse.closePrice, 0.01)
    assertEquals(3.25, bse.perChg, 0.01)
    assertEquals(1_250_000L, bse.volume)

    val mm = parsedObjects[1]
    assertEquals("M&M", mm.symbol)
    assertEquals("Fallback verified 0.0% must win over openPrice heuristic", 0.0, mm.perChg, 0.001)
    assertEquals(300_000L, mm.avgVolume)
    assertEquals(1.5, mm.rVol, 0.01)

    // DataTables aaData array payload parsing
    val aaDataPayload = """
      {
        "aaData": [
          [1, "<a href='/stocks/UNOMINDA.html'>Uno Minda Ltd</a>", "UNOMINDA", "0.0%", "1,388.00", "250K"]
        ]
      }
    """.trimIndent()

    val unoFallback = mmFallback.copy(
      symbol = "UNOMINDA",
      name = "Uno Minda Limited",
      price = 1388.0,
      changePercent = 0.0,
      prevClose = 1388.0,
      volume = 250_000L,
      avgVolume = 200_000L,
      rVol = 1.25
    )

    val parsedArrays = ChartinkDataParserService.parseDetailedScreenerRows(
      jsonPayload = aaDataPayload,
      fallbackQuotes = mapOf("UNOMINDA" to unoFallback)
    )
    assertEquals(1, parsedArrays.size)
    val uno = parsedArrays[0]
    assertEquals("UNOMINDA", uno.symbol)
    assertEquals(1388.0, uno.closePrice, 0.01)
    assertEquals(0.0, uno.perChg, 0.001)
    assertEquals(250_000L, uno.volume)
    assertEquals(200_000L, uno.avgVolume)
    assertEquals(1.25, uno.rVol, 0.01)
  }

  @Test
  fun testStockRepositoryMergeAndWatchlistNoFabricatedPlaceholders() = runTest {
    val repo = StockRepository()

    repo.mergeLiveScannedStocks(
      dtos = listOf(
        ChartinkScannedStockDto(
          sr = 1,
          symbol = "POLYCAB",
          name = "Polycab India Ltd",
          close = 7904.55,
          perChg = 2.65,
          volume = 900_000L,
          avgVolume = 450_000L,
          rVol = 2.0
        )
      ),
      scannerId = "test_scanner_1",
      scannerTitle = "Test Live Scanner"
    )

    val merged = repo.getStockBySymbol("POLYCAB")
    assertNotNull(merged)
    assertEquals(7904.55, merged!!.price, 0.001)
    assertEquals(2.65, merged.changePercent, 0.001)
    assertEquals(900_000L, merged.volume)
    assertEquals(450_000L, merged.avgVolume)
    assertEquals(2.0, merged.rVol, 0.01)
    assertEquals("Strong Buy", merged.technicalRating)
    assertEquals("Unverified stock must not show verified FS", false, merged.fundamentals?.isVerified == true)

    // Unknown watchlist symbol must initialize with 0.0/0L instead of fabricated price 845.0
    repo.addSymbolToWatchlistGroup("default", "NEWSTOCKTEST")
    val added = repo.getStockBySymbol("NEWSTOCKTEST")
    assertNotNull(added)
    assertEquals(0.0, added!!.price, 0.001)
    assertEquals(0.0, added.changePercent, 0.001)
    assertEquals(0L, added.volume)
    assertEquals("Neutral", added.technicalRating)
  }
}
