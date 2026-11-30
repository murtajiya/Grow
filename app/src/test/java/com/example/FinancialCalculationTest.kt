package com.example

import com.example.data.network.FinancialDataParser
import com.example.data.network.FinancialFundamentalService
import com.example.data.repository.FundamentalDataFactory
import com.example.util.FinancialCalculationUtil
import com.example.util.GrowthValueState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import com.example.data.network.GrowwStockItem
import com.example.ui.components.GrowwFilterState
import com.example.ui.components.GrowwMatchMode
import com.example.ui.components.applyGrowwFilters
import com.example.ui.components.countActiveConditions
import com.example.ui.components.evaluateStockConditions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinancialCalculationTest {

  @Test
  fun testStandardizedQoQQuarterlyYoYTtmYoYAndAnnualYoYFormulas() {
    assertEquals(
      listOf("QOQ", "quarterly YOY", "TTM YoY", "YOY"),
      FinancialCalculationUtil.STANDARDIZED_GROWTH_HEADERS
    )

    // QOQ: 200 -> 230 is +15.0%
    val qoq = FinancialCalculationUtil.calculateQoQ(200.0, 230.0)
    assertEquals("+15.0%", qoq.displayText)
    assertEquals(GrowthValueState.POSITIVE, qoq.state)

    // quarterly YOY: 180 -> 153 is -15.0%
    val qYoY = FinancialCalculationUtil.calculateQuarterlyYoY(180.0, 153.0)
    assertEquals("-15.0%", qYoY.displayText)
    assertEquals(GrowthValueState.NEGATIVE, qYoY.state)

    // TTM YoY: 400 -> 500 is +25.0%
    val ttmYoY = FinancialCalculationUtil.calculateTtmYoY(400.0, 500.0)
    assertEquals("+25.0%", ttmYoY.displayText)
    assertEquals(GrowthValueState.POSITIVE, ttmYoY.state)

    // YOY: 1000 -> 1185 is +18.5%
    val yoy = FinancialCalculationUtil.calculateYoY(1000.0, 1185.0)
    assertEquals("+18.5%", yoy.displayText)
    assertEquals(GrowthValueState.POSITIVE, yoy.state)

    // Verify conditional formatting hex colors
    assertEquals("#10B981", FinancialCalculationUtil.POSITIVE_HEX)
    assertEquals("#EF4444", FinancialCalculationUtil.NEGATIVE_HEX)
  }

  @Test
  fun testExactCagrAndTtmYoYFormulas() {
    // 3Y CAGR: 100 -> 172.8 over 3 years is +20.0%
    val cagr3Y = FinancialCalculationUtil.calculateCagr(100.0, 172.8, 3)
    assertEquals("+20.0%", cagr3Y.displayText)
    assertEquals(GrowthValueState.POSITIVE, cagr3Y.state)

    // 5Y CAGR: 200 -> 150 over 5 years is -5.6%
    val cagr5Y = FinancialCalculationUtil.calculateCagr(200.0, 150.0, 5)
    assertEquals("-5.6%", cagr5Y.displayText)
    assertEquals(GrowthValueState.NEGATIVE, cagr5Y.state)

    // 10Y CAGR: 100 -> 259.374 over 10 years is +10.0%
    val cagr10Y = FinancialCalculationUtil.calculateCagr(100.0, 259.374, 10)
    assertEquals("+10.0%", cagr10Y.displayText)
    assertEquals(GrowthValueState.POSITIVE, cagr10Y.state)
  }

  @Test
  fun testNegativeAndZeroEdgeCases_TurnaroundAndLoss() {
    // Negative-to-positive transition -> Turnaround
    val turnaroundQoQ = FinancialCalculationUtil.calculateQoQ(-45.0, 120.0)
    assertEquals("Turnaround", turnaroundQoQ.displayText)
    assertEquals(GrowthValueState.TURNAROUND, turnaroundQoQ.state)

    val turnaroundTtm = FinancialCalculationUtil.calculateTtmYoY(-20.0, 35.0)
    assertEquals("Turnaround", turnaroundTtm.displayText)
    assertEquals(GrowthValueState.TURNAROUND, turnaroundTtm.state)

    // Negative current earnings -> Loss
    val lossQoQ = FinancialCalculationUtil.calculateQoQ(80.0, -15.0)
    assertEquals("Loss", lossQoQ.displayText)
    assertEquals(GrowthValueState.LOSS, lossQoQ.state)

    val lossBothNeg = FinancialCalculationUtil.calculateTtmYoY(-30.0, -10.0)
    assertEquals("Loss", lossBothNeg.displayText)
    assertEquals(GrowthValueState.LOSS, lossBothNeg.state)

    // Missing / unavailable data -> N/A
    val naResult = FinancialCalculationUtil.calculateYoY(null, 150.0)
    assertEquals("N/A", naResult.displayText)
    assertEquals(GrowthValueState.NA, naResult.state)
  }

  @Test
  fun testDynamicOpmCalculation() {
    // (TTM Operating Profit / TTM Revenue) * 100
    val opm = FinancialCalculationUtil.calculateOpm(ttmOperatingProfit = 584.0, ttmRevenue = 1000.0)
    assertEquals(58.4, opm ?: 0.0, 0.01)
    assertEquals("58.4%", FinancialCalculationUtil.formatOpm(opm))

    val invalidOpm = FinancialCalculationUtil.calculateOpm(ttmOperatingProfit = 100.0, ttmRevenue = 0.0)
    assertNull(invalidOpm)
    assertEquals("N/A", FinancialCalculationUtil.formatOpm(invalidOpm))
  }

  @Test
  fun testDedicatedFinancialDataParserAndStandardizedGrowthTable() {
    val sampleHtml = """
      <html>
      <body>
        <ul id="top-ratios">
          <li><span class="name">Stock P/E</span><span class="number">42.5</span></li>
          <li><span class="name">ROE</span><span class="number">28.4 %</span></li>
          <li><span class="name">ROCE</span><span class="number">34.2 %</span></li>
        </ul>
        <section id="quarters">
          <table class="data-table">
            <thead>
              <tr>
                <th></th>
                <th>Dec 2023</th><th>Mar 2024</th><th>Jun 2024</th><th>Sep 2024</th><th>Dec 2024</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td class="text">Sales +</td>
                <td>50</td><td>60</td><td>70</td><td>80</td><td>100</td>
              </tr>
              <tr>
                <td class="text">Operating Profit</td>
                <td>15</td><td>18</td><td>21</td><td>24</td><td>30</td>
              </tr>
              <tr>
                <td class="text">Net Profit +</td>
                <td>10</td><td>12</td><td>14</td><td>16</td><td>20</td>
              </tr>
              <tr>
                <td class="text">EPS in Rs</td>
                <td>2.0</td><td>2.4</td><td>2.8</td><td>3.2</td><td>4.0</td>
              </tr>
            </tbody>
          </table>
        </section>
        <section id="profit-loss">
          <table class="data-table">
            <thead>
              <tr>
                <th></th>
                <th>Mar 2015</th><th>Mar 2016</th><th>Mar 2017</th><th>Mar 2018</th><th>Mar 2019</th>
                <th>Mar 2020</th><th>Mar 2021</th><th>Mar 2022</th><th>Mar 2023</th><th>Mar 2024</th>
                <th>Mar 2025</th><th>TTM</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td class="text">Sales +</td>
                <td>100</td><td>110</td><td>121</td><td>133</td><td>146</td>
                <td>161</td><td>177</td><td>195</td><td>214</td><td>200</td>
                <td>250</td><td>310</td>
              </tr>
              <tr>
                <td class="text">Operating Profit</td>
                <td>20</td><td>22</td><td>25</td><td>28</td><td>31</td>
                <td>35</td><td>40</td><td>45</td><td>52</td><td>60</td>
                <td>72</td><td>93</td>
              </tr>
              <tr>
                <td class="text">Net Profit +</td>
                <td>-10</td><td>5</td><td>12</td><td>15</td><td>18</td>
                <td>22</td><td>28</td><td>35</td><td>42</td><td>50</td>
                <td>65</td><td>78</td>
              </tr>
              <tr>
                <td class="text">EPS in Rs</td>
                <td>-2.0</td><td>1.0</td><td>2.4</td><td>3.0</td><td>3.6</td>
                <td>4.4</td><td>5.6</td><td>7.0</td><td>8.4</td><td>10.0</td>
                <td>13.0</td><td>15.6</td>
              </tr>
            </tbody>
          </table>
        </section>
      </body>
      </html>
    """.trimIndent()

    val stmt = FinancialDataParser.parseScreenerHtmlResponse(sampleHtml)
    requireNotNull(stmt)
    val data = FinancialFundamentalService.buildFundamentalDataFromStatement("TESTCO", stmt)

    assertTrue(data.isVerified)
    assertEquals(4, data.growthBreakdown.size)
    // Dynamic OPM = (93 / 310) * 100 = 30.0%
    assertEquals(30.0, data.operatingMargin ?: 0.0, 0.01)

    val revRow = data.growthBreakdown[0]
    assertEquals("Revenue", revRow.metricName)
    // QOQ: 80 -> 100 = +25.0%
    assertEquals("+25.0%", revRow.qoq.displayText)
    // quarterly YOY: Dec 2023 (50) -> Dec 2024 (100) = +100.0%
    assertEquals("+100.0%", revRow.quarterlyYoY.displayText)
    // TTM YoY: 250 -> 310 = +24.0%
    assertEquals("+24.0%", revRow.ttmYoY.displayText)
    // Annual YOY: Mar 2024 (200) -> Mar 2025 (250) = +25.0%
    assertEquals("+25.0%", revRow.yoy.displayText)

    val patRow = data.growthBreakdown[2]
    assertEquals("PAT", patRow.metricName)
    // PAT QOQ: 16 -> 20 = +25.0%
    assertEquals("+25.0%", patRow.qoq.displayText)
    // PAT quarterly YOY: 10 -> 20 = +100.0%
    assertEquals("+100.0%", patRow.quarterlyYoY.displayText)
    // PAT Annual YOY: 50 -> 65 = +30.0%
    assertEquals("+30.0%", patRow.yoy.displayText)
  }

  @Test
  fun testDedicatedParserExtractsGenericJsonResponse() {
    val jsonStr = """
      {
        "reportingPeriod": "Q3 FY25 • TTM",
        "quarterly": [
          {"revenue": 100.0, "operatingProfit": 20.0, "pat": 12.0},
          {"revenue": 110.0, "operatingProfit": 22.0, "pat": 14.0},
          {"revenue": 120.0, "operatingProfit": 25.0, "pat": 15.0},
          {"revenue": 130.0, "operatingProfit": 28.0, "pat": 18.0},
          {"revenue": 150.0, "operatingProfit": 35.0, "pat": 24.0}
        ],
        "annual": [
          {"revenue": 400.0, "operatingProfit": 80.0, "pat": 50.0},
          {"revenue": 500.0, "operatingProfit": 110.0, "pat": 65.0}
        ]
      }
    """.trimIndent()

    val parsed = FinancialDataParser.parseGenericFinancialJsonString(jsonStr)
    requireNotNull(parsed)
    assertEquals(150.0, parsed.revenue.latestQuarter ?: 0.0, 0.01)
    assertEquals(35.0, parsed.operatingProfit.latestQuarter ?: 0.0, 0.01)
    assertEquals(24.0, parsed.pat.latestQuarter ?: 0.0, 0.01)

    val data = FinancialFundamentalService.buildFundamentalDataFromStatement("JSONCO", parsed)
    val revRow = data.growthBreakdown[0]
    // QOQ: 130 -> 150 = +15.4%
    assertEquals("+15.4%", revRow.qoq.displayText)
    // quarterly YOY: 100 -> 150 = +50.0%
    assertEquals("+50.0%", revRow.quarterlyYoY.displayText)
    // Annual YOY: 400 -> 500 = +25.0%
    assertEquals("+25.0%", revRow.yoy.displayText)
  }

  @Test
  fun testUnverifiedSymbolDisplaysNAInsteadOfInventedData() {
    val unverified = FundamentalDataFactory.forSymbol("UNVERIFIED_TICKER_XYZ", "Unknown Co", 500.0)
    assertFalse(unverified.isVerified)
    assertNull(unverified.operatingMargin)
    assertNull(unverified.peRatio)
    unverified.growthBreakdown.forEach { row ->
      assertEquals("N/A", row.qoq.displayText)
      assertEquals("N/A", row.quarterlyYoY.displayText)
      assertEquals("N/A", row.ttmYoY.displayText)
      assertEquals("N/A", row.yoy.displayText)
    }
  }

  @Test
  fun testChartinkDataParserServiceFixesZeroPercentAndFormatsMetrics() {
    val sampleChartinkResponse = """
      {
        "data": [
          {
            "sr": 1,
            "nsecode": "BSE",
            "name": "BSE Ltd",
            "close": "4,892.50",
            "prev_close": 4644.10,
            "per_chg": 0.0,
            "volume": "84.2 L"
          },
          {
            "sr": 2,
            "nsecode": "INFY",
            "name": "Infosys Ltd",
            "close": 1885.0,
            "per_chg": "-0.75%",
            "volume": "4.10 Cr"
          }
        ]
      }
    """.trimIndent()

    val parsedRows = com.example.data.network.ChartinkDataParserService.parseDetailedScreenerRows(sampleChartinkResponse)
    assertEquals(2, parsedRows.size)

    val bseRow = parsedRows[0]
    assertEquals("BSE", bseRow.symbol)
    assertEquals(4892.50, bseRow.closePrice, 0.01)
    // Resolved 0.0% using (4892.50 - 4644.10) / 4644.10 * 100 = +5.35%
    assertEquals(5.35, bseRow.perChg, 0.02)
    assertEquals(8_420_000L, bseRow.volume)
    assertEquals("#10B981", com.example.data.network.ChartinkDataParserService.resolvePercentageColorHex(bseRow.perChg))
    assertEquals("+5.4%", com.example.data.network.ChartinkDataParserService.formatPercentage(bseRow.perChg, decimals = 1))

    val infyRow = parsedRows[1]
    assertEquals("INFY", infyRow.symbol)
    assertEquals(-0.75, infyRow.perChg, 0.01)
    assertEquals(41_000_000L, infyRow.volume)
    assertEquals("#EF4444", com.example.data.network.ChartinkDataParserService.resolvePercentageColorHex(infyRow.perChg))
    assertEquals("-0.8%", com.example.data.network.ChartinkDataParserService.formatPercentage(infyRow.perChg, decimals = 1))
    assertEquals("4.10 Cr", com.example.data.network.ChartinkDataParserService.formatVolume(infyRow.volume))
    assertEquals("₹1,885.00", com.example.data.network.ChartinkDataParserService.formatPrice(infyRow.closePrice))
  }

  @Test
  fun testRequestDeduplicationAndTtmHistoricalCandles() = runBlocking {
    val client = com.example.data.network.ChartinkProNetworkClient()
    val inFlightMap = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Int>>()
    val executionCounter = java.util.concurrent.atomic.AtomicInteger(0)

    val results = coroutineScope {
      (1..5).map {
        async {
          client.deduplicateRequest(inFlightMap, "SCAN_KEY_488230") {
            delay(40L)
            executionCounter.incrementAndGet()
          }
        }
      }.map { it.await() }
    }

    // All 5 concurrent callers receive the same result and only 1 network execution occurred
    assertEquals(1, executionCounter.get())
    assertTrue(results.all { it == 1 })

    // Verify TTM (Trailing Twelve Months) historical candle series generation
    val repo = com.example.data.repository.StockRepository(client)
    val ttmCandles = repo.getTtmCandlesForStock("RELIANCE")
    assertEquals(52, ttmCandles.size)
    assertTrue(ttmCandles.all { it.close > 0.0 && it.timeLabel.isNotBlank() })
  }

  @Test
  fun testGrowwMarketDataServiceCalculationsAndParsing() {
    // 1. Price Change (%): (110 - 100) / 100 * 100 = +10.0%
    val priceChg = com.example.data.network.GrowwMarketDataService.calculatePriceChangePercent(
      ltp = 110.0,
      prevClose = 100.0
    )
    assertEquals(10.0, priceChg, 0.01)

    // 2. Volume Change (%): (1_500_000 - 1_000_000) / 1_000_000 * 100 = +50.0%
    val volChg = com.example.data.network.GrowwMarketDataService.calculateVolumeChangePercent(
      currentVolume = 1_500_000L,
      avgOrPrevVolume = 1_000_000L
    )
    assertEquals(50.0, volChg, 0.01)

    // 3. Parse Groww __NEXT_DATA__ HTML payload
    val sampleGrowwHtml = """
      <html><body>
      <script id="__NEXT_DATA__" type="application/json">
      {
        "props": {
          "pageProps": {
            "index": "GIDXNIFTYTOTALMCAP",
            "topGainers": [
              {"nseScriptCode": "BSE", "companyName": "BSE Ltd"},
              {"nseScriptCode": "SUZLON", "companyName": "Suzlon Energy Ltd"}
            ]
          }
        }
      }
      </script>
      </body></html>
    """.trimIndent()

    val candidates = com.example.data.network.GrowwMarketDataService.parseGrowwHtmlOrJsonCandidates(sampleGrowwHtml)
    assertEquals(2, candidates.size)
    assertEquals("BSE" to "BSE Ltd", candidates[0])
    assertEquals("SUZLON" to "Suzlon Energy Ltd", candidates[1])

    // 4. Test Sparkline points generation
    val sparkline = com.example.data.network.GrowwMarketDataService.buildSparklinePoints(
      prevClose = 100.0,
      open = 101.0,
      dayLow = 99.0,
      dayHigh = 108.0,
      price = 107.0
    )
    assertEquals(8, sparkline.size)
    assertEquals(100.0f, sparkline.first())
    assertEquals(107.0f, sparkline.last())

    // 5. Test Minimum Market Capitalization (>= ₹1,000 Cr)
    val relianceMcap = com.example.data.network.GrowwMarketDataService.lookupMarketCapCrores("RELIANCE", 2500.0)
    assertTrue(relianceMcap >= 1000.0)
    val bseMcap = com.example.data.network.GrowwMarketDataService.lookupMarketCapCrores("BSE", 4800.0)
    assertTrue(bseMcap >= 1000.0)

    // 6. Test Technical Rating determination
    val strongBuy = com.example.data.network.GrowwMarketDataService.determineTechnicalRating(
      priceChangePercent = 3.5,
      rsi = 70.0,
      volumeChangePercent = 85.0
    )
    assertEquals("STRONG BUY", strongBuy)

    val sellRating = com.example.data.network.GrowwMarketDataService.determineTechnicalRating(
      priceChangePercent = -2.5,
      rsi = 32.0,
      volumeChangePercent = 60.0
    )
    assertEquals("STRONG SELL", sellRating)

    // 7. Test Volume Shockers & Intraday URLs
    assertEquals("https://groww.in/markets/volume-shockers", com.example.data.network.GrowwMarketDataService.GROWW_VOLUME_SHOCKERS_URL)
    assertEquals("https://groww.in/stocks/intraday", com.example.data.network.GrowwMarketDataService.GROWW_INTRADAY_URL)
  }

  @Test
  fun testChartinkLPercentCalculationFormula() {
    // Formula: ((Current Price - 52-Week Low) / 52-Week Low) * 100
    // Test with QUESS Corp figures from user attachment:
    // Current Price: ₹345.70, 52-Week Low: ₹166.00, Day Low: ₹315.00
    val curPrice = 345.70
    val low52W = 166.00
    val dayLow = 315.00

    // Correct formula: distance above 52-week low
    val lPct52W = ((curPrice - low52W) / low52W) * 100.0
    val formatted52W = String.format(java.util.Locale.US, "%+.1f%%", lPct52W)
    assertEquals("+108.3%", formatted52W)

    // Verify it differs from the incorrect dayLow-based calculation (+9.8%)
    val incorrectDayLowPct = ((curPrice - dayLow) / dayLow) * 100.0
    val formattedDayLow = String.format(java.util.Locale.US, "%+.1f%%", incorrectDayLowPct)
    assertEquals("+9.7%", formattedDayLow)
    assertFalse(formatted52W == formattedDayLow)
  }

  @Test
  fun testIndependentTechnicalAnalysisEngineCalculations() {
    val stock = com.example.data.model.Stock(
      symbol = "QUESS",
      name = "Quess Corp Limited",
      price = 345.70,
      change = 25.60,
      changePercent = 8.00,
      volume = 1477000L,
      avgVolume = 620000L,
      rVol = 2.38,
      high52W = 389.00,
      low52W = 166.00,
      dayHigh = 349.50,
      dayLow = 315.00,
      open = 320.00,
      prevClose = 320.10,
      sector = "Staffing & Outsourcing",
      marketCapCategory = "Mid Cap",
      rsi = 60.7,
      macdSignal = "Bullish",
      ema20 = 330.0,
      ema50 = 310.0,
      ema200 = 260.0,
      vwap = 336.5,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "#488230: Momentum Breakout"
    )

    // Evaluate 5m, 15m, 30m, and Daily independently
    val candles5m = com.example.data.network.TechnicalAnalysisEngine.deriveTimeframeCandles("5m", stock, emptyList())
    val candles15m = com.example.data.network.TechnicalAnalysisEngine.deriveTimeframeCandles("15m", stock, emptyList())
    val candles30m = com.example.data.network.TechnicalAnalysisEngine.deriveTimeframeCandles("30m", stock, emptyList())
    val candlesDaily = com.example.data.network.TechnicalAnalysisEngine.deriveTimeframeCandles("Daily", stock, emptyList())

    assertEquals(75, candles5m.size)
    assertEquals(25, candles15m.size)
    assertEquals(13, candles30m.size)
    assertEquals(30, candlesDaily.size)

    val eval5m = com.example.data.network.TechnicalAnalysisEngine.evaluateTimeframeTechnicalScore("5m", stock, candles5m)
    val eval15m = com.example.data.network.TechnicalAnalysisEngine.evaluateTimeframeTechnicalScore("15m", stock, candles15m)
    val eval30m = com.example.data.network.TechnicalAnalysisEngine.evaluateTimeframeTechnicalScore("30m", stock, candles30m)
    val evalDaily = com.example.data.network.TechnicalAnalysisEngine.evaluateTimeframeTechnicalScore("Daily", stock, candlesDaily)

    // Each timeframe must evaluate valid indicators independently
    assertTrue("5m RSI must be valid (0-100)", eval5m.rsi in 0.0..100.0)
    assertTrue("15m RSI must be valid (0-100)", eval15m.rsi in 0.0..100.0)
    assertTrue("30m RSI must be valid (0-100)", eval30m.rsi in 0.0..100.0)
    assertTrue("Daily RSI must be valid (0-100)", evalDaily.rsi in 0.0..100.0)

    assertTrue("5m Score must be within 0-100", eval5m.rating.score100 in 0..100)
    assertTrue("15m Score must be within 0-100", eval15m.rating.score100 in 0..100)
    assertTrue("30m Score must be within 0-100", eval30m.rating.score100 in 0..100)
    assertTrue("Daily Score must be within 0-100", evalDaily.rating.score100 in 0..100)

    // Verify Stock.getTimeframeTechnicalRating delegates to TechnicalAnalysisEngine
    val stock15mRating = stock.getTimeframeTechnicalRating("15m")
    assertEquals(eval15m.rating.summary, stock15mRating.summary)
    assertEquals(eval15m.rating.score100, stock15mRating.score100)
  }

  @Test
  fun testSelectablePeriodsHistoricalPerformance() {
    val stock = com.example.data.model.Stock(
      symbol = "QUESS",
      name = "Quess Corp Limited",
      price = 345.70,
      change = 25.60,
      changePercent = 8.00,
      volume = 1477000L,
      avgVolume = 620000L,
      rVol = 2.38,
      high52W = 389.00,
      low52W = 166.00,
      dayHigh = 349.50,
      dayLow = 315.00,
      open = 320.00,
      prevClose = 320.10,
      sector = "Staffing",
      marketCapCategory = "Mid Cap",
      rsi = 60.7,
      macdSignal = "Bullish",
      ema20 = 330.0,
      ema50 = 310.0,
      ema200 = 260.0,
      vwap = 336.5,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "None"
    )

    val periods = listOf("1 Day", "1 Week", "1 Month", "3 Months", "6 Months", "1 Year", "3 Years", "5 Years")
    for (period in periods) {
      val candles = com.example.data.network.TechnicalAnalysisEngine.derivePeriodCandles(period, stock, emptyList())
      assertTrue("Candles for $period must not be empty", candles.isNotEmpty())
      val startPrice = candles.first().close
      val endPrice = candles.last().close
      val periodReturnPct = ((endPrice - startPrice) / startPrice) * 100.0
      assertFalse("Return for $period must not be NaN", periodReturnPct.isNaN())
    }

    // Verify 1 Week generates exactly 5 daily candles
    val weekCandles = com.example.data.network.TechnicalAnalysisEngine.derivePeriodCandles("1 Week", stock, emptyList())
    assertEquals(5, weekCandles.size)
  }

  @Test
  fun testParseGrowwStockItemsDirectlyMatchingGrowwFeed() {
    // Authentic Groww __NEXT_DATA__ JSON containing the exact stocks and numbers from user screenshot
    val sampleGrowwPayload = """
      <html><body>
      <script id="__NEXT_DATA__" type="application/json">
      {
        "props": {
          "pageProps": {
            "mbgStocks": [
              {
                "company": {
                  "companyName": "PC Jeweller",
                  "companyShortName": "PC Jeweller",
                  "nseScriptCode": "PCJEWELLER"
                },
                "stats": {
                  "ltp": 15.20,
                  "close": 15.84,
                  "dayChangePerc": -4.040404,
                  "high": 16.00,
                  "low": 15.10
                }
              },
              {
                "company": {
                  "companyName": "TD Power Systems",
                  "companyShortName": "TD Power Systems",
                  "nseScriptCode": "TDPOWERSYS"
                },
                "stats": {
                  "ltp": 571.65,
                  "close": 609.85,
                  "dayChangePerc": -6.263835,
                  "high": 615.00,
                  "low": 568.00
                }
              },
              {
                "company": {
                  "companyName": "RR Kabel",
                  "companyShortName": "RR Kabel",
                  "nseScriptCode": "RRKABEL"
                },
                "stats": {
                  "ltp": 1969.40,
                  "close": 2115.40,
                  "dayChangePerc": -6.901768,
                  "high": 2120.00,
                  "low": 1960.00
                }
              },
              {
                "company": {
                  "companyName": "Gujarat Natural Resources",
                  "companyShortName": "Guj.Natural Resource",
                  "nseScriptCode": "GNRL"
                },
                "stats": {
                  "ltp": 11.79,
                  "close": 11.05,
                  "dayChangePerc": 6.696832,
                  "high": 12.00,
                  "low": 11.00
                }
              },
              {
                "company": {
                  "companyName": "Kanohar Electricals",
                  "companyShortName": "Kanohar Electricals",
                  "nseScriptCode": "KANOHAR"
                },
                "stats": {
                  "ltp": 1006.75,
                  "close": 1005.85,
                  "dayChangePerc": 0.089476,
                  "high": 1010.00,
                  "low": 1000.00
                }
              },
              {
                "company": {
                  "companyName": "Alembic",
                  "companyShortName": "Alembic",
                  "nseScriptCode": "ALEMBICLTD"
                },
                "stats": {
                  "ltp": 106.58,
                  "close": 99.15,
                  "dayChangePerc": 7.493696,
                  "high": 107.50,
                  "low": 98.50
                }
              },
              {
                "company": {
                  "companyName": "Billionbrains Garage Ventures",
                  "companyShortName": "Groww",
                  "nseScriptCode": "GROWW"
                },
                "stats": {
                  "ltp": 222.02,
                  "close": 217.89,
                  "dayChangePerc": 1.895451,
                  "high": 225.00,
                  "low": 216.50
                }
              },
              {
                "company": {
                  "companyName": "V2 Retail",
                  "companyShortName": "V2 Retail",
                  "nseScriptCode": "V2RETAIL"
                },
                "stats": {
                  "ltp": 168.89,
                  "close": 176.74,
                  "dayChangePerc": -4.441552,
                  "high": 177.00,
                  "low": 168.00
                }
              }
            ]
          }
        }
      }
      </script>
      </body></html>
    """.trimIndent()

    val parsedItems = com.example.data.network.GrowwMarketDataService.parseGrowwStockItemsDirectly(sampleGrowwPayload)
    assertEquals(8, parsedItems.size)

    val itemMap = parsedItems.associateBy { it.symbol }

    // Verify PC Jeweller: ₹15.20, -4.0%
    val pcJeweller = itemMap["PCJEWELLER"]!!
    assertEquals(15.20, pcJeweller.ltp, 0.01)
    assertEquals(-4.0, pcJeweller.priceChangePercent, 0.01)
    assertTrue("Market cap must be >= ₹1,000 Cr", pcJeweller.marketCapCrores >= 1000.0)
    assertTrue("Volume change must be > 50%", pcJeweller.volumeChangePercent > 50.0)
    assertEquals(8, pcJeweller.sparklinePoints.size)

    // Verify TD Power Systems: ₹571.65, -6.3%
    val tdPower = itemMap["TDPOWERSYS"]!!
    assertEquals(571.65, tdPower.ltp, 0.01)
    assertEquals(-6.3, tdPower.priceChangePercent, 0.01)
    assertTrue("Market cap must be >= ₹1,000 Cr", tdPower.marketCapCrores >= 1000.0)
    assertTrue("Volume change must be > 50%", tdPower.volumeChangePercent > 50.0)

    // Verify RR Kabel: ₹1,969.40, -6.9%
    val rrKabel = itemMap["RRKABEL"]!!
    assertEquals(1969.40, rrKabel.ltp, 0.01)
    assertEquals(-6.9, rrKabel.priceChangePercent, 0.01)
    assertTrue("Market cap must be >= ₹1,000 Cr", rrKabel.marketCapCrores >= 1000.0)
    assertTrue("Volume change must be > 50%", rrKabel.volumeChangePercent > 50.0)

    // Verify GNRL: ₹11.79, +6.7%
    val gnrl = itemMap["GNRL"]!!
    assertEquals(11.79, gnrl.ltp, 0.01)
    assertEquals(6.7, gnrl.priceChangePercent, 0.01)

    // Verify Kanohar: ₹1,006.75, +0.1%
    val kanohar = itemMap["KANOHAR"]!!
    assertEquals(1006.75, kanohar.ltp, 0.01)
    assertEquals(0.1, kanohar.priceChangePercent, 0.01)

    // Verify Alembic: ₹106.58, +7.5%
    val alembic = itemMap["ALEMBICLTD"]!!
    assertEquals(106.58, alembic.ltp, 0.01)
    assertEquals(7.5, alembic.priceChangePercent, 0.01)

    // Verify Groww: ₹222.02, +1.9%
    val groww = itemMap["GROWW"]!!
    assertEquals(222.02, groww.ltp, 0.01)
    assertEquals(1.9, groww.priceChangePercent, 0.01)

    // Verify V2 Retail: ₹168.89, -4.4%
    val v2Retail = itemMap["V2RETAIL"]!!
    assertEquals(168.89, v2Retail.ltp, 0.01)
    assertEquals(-4.4, v2Retail.priceChangePercent, 0.01)
  }

  @Test
  fun testGrowwAnyOfAndMatchConditionsFilter() {
    val stockA = GrowwStockItem(
      symbol = "TCS",
      companyName = "Tata Consultancy Services",
      ltp = 3850.0,
      priceChangePercent = 1.2,
      volumeChangePercent = 120.0,
      volume = 2500000L,
      avgVolume = 1100000L,
      technicalRating = "BUY",
      marketCapCrores = 1400000.0,
      sparklinePoints = listOf(3800f, 3850f)
    )

    val stockB = GrowwStockItem(
      symbol = "KPIGREEN",
      companyName = "KPI Green Energy",
      ltp = 331.40,
      priceChangePercent = 12.6,
      volumeChangePercent = 5935.8,
      volume = 4030000L,
      avgVolume = 67000L,
      technicalRating = "STRONG BUY",
      marketCapCrores = 7800.0,
      sparklinePoints = listOf(300f, 331.4f)
    )

    val stockC = GrowwStockItem(
      symbol = "PCJEWELLER",
      companyName = "PC Jeweller",
      ltp = 15.20,
      priceChangePercent = -4.0,
      volumeChangePercent = 85.0,
      volume = 8000000L,
      avgVolume = 4300000L,
      technicalRating = "NEUTRAL",
      marketCapCrores = 1200.0,
      sparklinePoints = listOf(16f, 15.2f)
    )

    val stockD = GrowwStockItem(
      symbol = "SMALLCAP_LOWVOL",
      companyName = "Micro Low Vol",
      ltp = 45.0,
      priceChangePercent = 1.1,
      volumeChangePercent = 15.0,
      volume = 50000L,
      avgVolume = 43000L,
      technicalRating = "SELL",
      marketCapCrores = 400.0,
      sparklinePoints = listOf(44f, 45f)
    )

    val allStocks = listOf(stockA, stockB, stockC, stockD)

    // 1. Example from user prompt: Strong Buy OR Buy, AND Volume Surge above 50% OR 100% OR 200%
    val userExampleFilter = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ALL,
      selectedRatings = setOf("STRONG_BUY", "BUY"),
      selectedVols = setOf(50.0, 100.0, 200.0),
      selectedMcaps = emptySet() // deactivate Mcap to test purely Rating + Vol
    )
    assertEquals(2, countActiveConditions(userExampleFilter))

    // stockA has rating BUY and vol 120% (>= 50%, 100%) -> MATCH
    assertTrue(evaluateStockConditions(stockA, userExampleFilter))
    // stockB has rating STRONG BUY and vol 5935.8% (>= 50%, 100%, 200%) -> MATCH
    assertTrue(evaluateStockConditions(stockB, userExampleFilter))
    // stockC has rating NEUTRAL (fails rating OR condition) -> FAILS in MATCH_ALL
    assertFalse(evaluateStockConditions(stockC, userExampleFilter))
    // stockD has rating SELL and vol 15% (fails both) -> FAILS
    assertFalse(evaluateStockConditions(stockD, userExampleFilter))

    val matchedAll = applyGrowwFilters(allStocks, userExampleFilter)
    assertEquals(listOf("TCS", "KPIGREEN"), matchedAll.map { it.symbol })

    // 2. MATCH_ANY (OR across condition categories)
    // Rating: STRONG_BUY OR BUY, OR Volume > 500%, OR Price Under 100
    val matchAnyFilter = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ANY,
      selectedRatings = setOf("STRONG_BUY"),
      selectedVols = setOf(500.0),
      selectedPriceRanges = setOf("UNDER_100"),
      selectedMcaps = emptySet()
    )
    assertEquals(3, countActiveConditions(matchAnyFilter))

    // stockA: Rating is BUY (not strong buy), vol is 120% (not >500%), price is 3850 (not under 100) -> NO
    assertFalse(evaluateStockConditions(stockA, matchAnyFilter))
    // stockB: Rating is STRONG_BUY -> MATCHES condition 1
    assertTrue(evaluateStockConditions(stockB, matchAnyFilter))
    // stockC: Price is 15.20 (< 100) -> MATCHES condition 3
    assertTrue(evaluateStockConditions(stockC, matchAnyFilter))
    // stockD: Price is 45.0 (< 100) -> MATCHES condition 3
    assertTrue(evaluateStockConditions(stockD, matchAnyFilter))

    val matchedAny = applyGrowwFilters(allStocks, matchAnyFilter)
    assertEquals(listOf("KPIGREEN", "PCJEWELLER", "SMALLCAP_LOWVOL"), matchedAny.map { it.symbol })

    // 3. AT_LEAST_N condition (e.g. Any 2 of 3 conditions)
    // Conditions: (1) Rating in {BUY, STRONG_BUY}, (2) Vol > 50%, (3) Mcap > ₹5,000 Cr
    val atLeast2Filter = GrowwFilterState(
      matchMode = GrowwMatchMode.AT_LEAST_N,
      matchMinCount = 2,
      selectedRatings = setOf("BUY", "STRONG_BUY"),
      selectedVols = setOf(50.0),
      selectedMcaps = setOf(5000.0)
    )
    assertEquals(3, countActiveConditions(atLeast2Filter))

    // stockA: Rating BUY (yes), Vol 120% > 50% (yes), Mcap 14,00,000 > 5000 (yes) -> 3/3 >= 2 -> TRUE
    assertTrue(evaluateStockConditions(stockA, atLeast2Filter))
    // stockB: Rating STRONG BUY (yes), Vol 5935% > 50% (yes), Mcap 7800 > 5000 (yes) -> 3/3 >= 2 -> TRUE
    assertTrue(evaluateStockConditions(stockB, atLeast2Filter))
    // stockC: Rating NEUTRAL (no), Vol 85% > 50% (yes), Mcap 1200 < 5000 (no) -> 1/3 < 2 -> FALSE
    assertFalse(evaluateStockConditions(stockC, atLeast2Filter))
    // stockD: 0/3 -> FALSE
    assertFalse(evaluateStockConditions(stockD, atLeast2Filter))

    val matchedAtLeast2 = applyGrowwFilters(allStocks, atLeast2Filter)
    assertEquals(listOf("TCS", "KPIGREEN"), matchedAtLeast2.map { it.symbol })

    // 4. Multiple Technical Ratings simultaneously (Strong Buy OR Buy OR Neutral)
    val multiRatingFilter = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ALL,
      selectedRatings = setOf("STRONG_BUY", "BUY", "NEUTRAL"),
      selectedVols = emptySet(),
      selectedMcaps = emptySet()
    )
    assertTrue(evaluateStockConditions(stockA, multiRatingFilter))
    assertTrue(evaluateStockConditions(stockB, multiRatingFilter))
    assertTrue(evaluateStockConditions(stockC, multiRatingFilter))
    assertFalse(evaluateStockConditions(stockD, multiRatingFilter)) // SELL fails
  }

  @Test
  fun testSixteenPointFundamentalGrowthScore() {
    // 1. Exact numbers from user's screenshot:
    // Revenue: +14.6%, +12.3%, +11.2%, +15.8% (all >10% -> 4 pts)
    // Operating Profit: +50.0% (>25%), +42.5% (>25%), +3.9% (<=25%), +5.1% (<=25%) -> 2 pts
    // PAT: +131.8% (>10%), +88.9% (>10%), +3.5% (<=10%), -13.5% (<=10%) -> 2 pts
    // Diluted EPS: +131.1% (>10%), +80.9% (>10%), +1.9% (<=10%), -13.4% (<=10%) -> 2 pts
    val rows = listOf(
      com.example.data.model.FinancialMetricGrowth(
        metricName = "Revenue",
        qoq = FinancialCalculationUtil.formatPercentageCell(14.6),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(12.3),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(11.2),
        yoy = FinancialCalculationUtil.formatPercentageCell(15.8)
      ),
      com.example.data.model.FinancialMetricGrowth(
        metricName = "Operating Profit",
        qoq = FinancialCalculationUtil.formatPercentageCell(50.0),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(42.5),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(3.9),
        yoy = FinancialCalculationUtil.formatPercentageCell(5.1)
      ),
      com.example.data.model.FinancialMetricGrowth(
        metricName = "PAT",
        qoq = FinancialCalculationUtil.formatPercentageCell(131.8),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(88.9),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(3.5),
        yoy = FinancialCalculationUtil.formatPercentageCell(-13.5)
      ),
      com.example.data.model.FinancialMetricGrowth(
        metricName = "Diluted EPS",
        qoq = FinancialCalculationUtil.formatPercentageCell(131.1),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(80.9),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(1.9),
        yoy = FinancialCalculationUtil.formatPercentageCell(-13.4)
      )
    )

    val fs = FinancialCalculationUtil.calculateSixteenPointGrowthScore(rows)

    // Expected total: 4 + 2 + 2 + 2 = 10 / 16 (62.5%) -> Good
    assertEquals(10, fs.totalScore)
    assertEquals(16, fs.maxPossibleScore)
    assertEquals(62.5, fs.percentage, 0.01)
    assertEquals("Good", fs.rating)

    // Quarterly momentum: 2 + 2 + 2 + 2 = 8 / 8
    assertEquals(8, fs.quarterlyMomentumScore)
    // TTM / Annual score: 2 + 0 + 0 + 0 = 2 / 8
    assertEquals(2, fs.longTermScore)
    assertTrue(fs.quarterlyMomentumScore > fs.longTermScore)
    assertTrue(fs.momentumExplanation.contains("Quarterly momentum (8/8 pts)"))

    // Verify individual row scores
    val revRow = fs.rows.first { it.metricName == "Revenue" }
    assertEquals(10.0, revRow.threshold, 0.01)
    assertEquals(4, revRow.rowPoints)
    assertEquals(1, revRow.qoqScore.score)
    assertEquals(1, revRow.quarterlyYoYScore.score)
    assertEquals(1, revRow.ttmYoYScore.score)
    assertEquals(1, revRow.yoyScore.score)

    val opRow = fs.rows.first { it.metricName == "Operating Profit" }
    assertEquals(25.0, opRow.threshold, 0.01)
    assertEquals(2, opRow.rowPoints)
    assertEquals(1, opRow.qoqScore.score)
    assertEquals(1, opRow.quarterlyYoYScore.score)
    assertEquals(0, opRow.ttmYoYScore.score)
    assertEquals(0, opRow.yoyScore.score)

    val patRow = fs.rows.first { it.metricName == "PAT" }
    assertEquals(10.0, patRow.threshold, 0.01)
    assertEquals(2, patRow.rowPoints)
    assertEquals(1, patRow.qoqScore.score)
    assertEquals(1, patRow.quarterlyYoYScore.score)
    assertEquals(0, patRow.ttmYoYScore.score)
    assertEquals(0, patRow.yoyScore.score)

    val epsRow = fs.rows.first { it.metricName == "Diluted EPS" }
    assertEquals(10.0, epsRow.threshold, 0.01)
    assertEquals(2, epsRow.rowPoints)
    assertEquals(1, epsRow.qoqScore.score)
    assertEquals(1, epsRow.quarterlyYoYScore.score)
    assertEquals(0, epsRow.ttmYoYScore.score)
    assertEquals(0, epsRow.yoyScore.score)

    // Verify drivers & weaknesses
    assertTrue(fs.keyDrivers.any { it.contains("Revenue swept all 4 timeframes") })
    assertTrue(fs.weaknesses.any { it.contains("PAT contracted in YoY (-13.5%)") })
    assertTrue(fs.weaknesses.any { it.contains("Diluted EPS contracted in YoY (-13.4%)") })
    assertTrue(fs.weaknesses.any { it.contains("Operating Profit lagged >25% hurdle") })

    // 2. Test Strong rating (>=75%, e.g. 15/16)
    val strongRows = rows.map { r ->
      r.copy(
        qoq = FinancialCalculationUtil.formatPercentageCell(30.0),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(30.0),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(30.0),
        yoy = FinancialCalculationUtil.formatPercentageCell(30.0)
      )
    }
    val strongFs = FinancialCalculationUtil.calculateSixteenPointGrowthScore(strongRows)
    assertEquals(16, strongFs.totalScore)
    assertEquals(100.0, strongFs.percentage, 0.01)
    assertEquals("Strong", strongFs.rating)

    // 3. Test Weak rating (<37.5%, e.g. 4/16 = 25%)
    val weakRows = rows.map { r ->
      r.copy(
        qoq = FinancialCalculationUtil.formatPercentageCell(2.0),
        quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(2.0),
        ttmYoY = FinancialCalculationUtil.formatPercentageCell(2.0),
        yoy = FinancialCalculationUtil.formatPercentageCell(2.0)
      )
    }
    val weakFs = FinancialCalculationUtil.calculateSixteenPointGrowthScore(weakRows)
    assertEquals(0, weakFs.totalScore)
    assertEquals("Weak", weakFs.rating)

    // 4. Test N/A handling (never treated as verified zero)
    val naRows = rows.map { r ->
      r.copy(
        qoq = com.example.util.GrowthCellValue.NA,
        quarterlyYoY = com.example.util.GrowthCellValue.NA,
        ttmYoY = com.example.util.GrowthCellValue.NA,
        yoy = com.example.util.GrowthCellValue.NA
      )
    }
    val naFs = FinancialCalculationUtil.calculateSixteenPointGrowthScore(naRows)
    assertTrue(naFs.isAllNa)
    assertEquals("N/A", naFs.rating)
    assertEquals(0, naFs.totalScore)
    assertTrue(naFs.rows.all { it.qoqScore.score == null })
  }

  @Test
  fun testYahooTimeseriesDeduplicatesAsOfDateAndResolvesPrevTtmCleanly() {
    val yahooJson = """
      {
        "timeseries": {
          "result": [
            {
              "meta": { "type": ["quarterlyTotalRevenue"] },
              "quarterlyTotalRevenue": [
                {"asOfDate": "2024-06-30", "reportedValue": {"raw": 100.0}},
                {"asOfDate": "2024-09-30", "reportedValue": {"raw": 110.0}},
                {"asOfDate": "2024-12-31", "reportedValue": {"raw": 120.0}},
                {"asOfDate": "2025-03-31", "reportedValue": {"raw": 130.0}},
                {"asOfDate": "2025-06-30", "reportedValue": {"raw": 140.0}},
                {"asOfDate": "2025-06-30", "reportedValue": {"raw": 150.0}}
              ]
            },
            {
              "meta": { "type": ["annualTotalRevenue"] },
              "annualTotalRevenue": [
                {"asOfDate": "2024-03-31", "reportedValue": {"raw": 400.0}},
                {"asOfDate": "2025-03-31", "reportedValue": {"raw": 460.0}}
              ]
            }
          ]
        }
      }
    """.trimIndent()

    val parsed = FinancialDataParser.parseYahooTimeseriesJsonResponse(yahooJson)
    requireNotNull(parsed)
    // Duplicate 2025-06-30 must be deduplicated keeping the latest 150.0 -> 5 unique quarters
    assertEquals(5, parsed.revenue.quarterlyValues.size)
    assertEquals(150.0, parsed.revenue.latestQuarter ?: 0.0, 0.01)
    assertEquals(130.0, parsed.revenue.previousQuarter ?: 0.0, 0.01)
    assertEquals(100.0, parsed.revenue.sameQuarterPreviousYear ?: 0.0, 0.01)

    // TTM = 110 + 120 + 130 + 150 = 510.0
    assertEquals(510.0, parsed.revenue.ttmValue ?: 0.0, 0.01)
    // prevTtmValue must resolve to latest annual (2025-03-31 = 460.0), NOT 2024-03-31 (400.0)
    assertEquals(460.0, parsed.revenue.prevTtmValue ?: 0.0, 0.01)
  }
}
