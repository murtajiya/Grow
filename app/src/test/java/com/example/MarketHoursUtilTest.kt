package com.example

import com.example.util.ActualMarketDataStatus
import com.example.util.MarketHoursUtil
import com.example.util.SpecialTradingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class MarketHoursUtilTest {

  private fun istMillis(year: Int, month1Based: Int, day: Int, hour24: Int, minute: Int, second: Int = 0): Long {
    val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE)
    cal.set(Calendar.YEAR, year)
    cal.set(Calendar.MONTH, month1Based - 1)
    cal.set(Calendar.DAY_OF_MONTH, day)
    cal.set(Calendar.HOUR_OF_DAY, hour24)
    cal.set(Calendar.MINUTE, minute)
    cal.set(Calendar.SECOND, second)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
  }

  @Test
  fun testScenario1_MondayBefore915AM_AutoRefreshDoesNotRun() {
    // Monday, Nov 2, 2026 at 09:00 AM IST
    val ts = istMillis(2026, 11, 2, 9, 0)
    val session = MarketHoursUtil.evaluateMarketSession(ts)
    assertFalse(session.isOpen)
    assertEquals("MARKET CLOSED", session.statusLabel)
    assertEquals(0, MarketHoursUtil.getRecommendedRefreshIntervalSec(ts))
    assertTrue(session.nextOpenDescription.contains("09:15 AM IST"))
  }

  @Test
  fun testScenario2_MondayAt915AM_AutoRefreshStartsAutomatically() {
    // Monday, Nov 2, 2026 at 09:15 AM IST
    val ts = istMillis(2026, 11, 2, 9, 15)
    val session = MarketHoursUtil.evaluateMarketSession(ts)
    assertTrue(session.isOpen)
    assertEquals("OPEN", session.statusLabel)
    assertEquals(60, MarketHoursUtil.getRecommendedRefreshIntervalSec(ts))
  }

  @Test
  fun testScenario3_DuringMarketHours_RefreshesEvery60Seconds() {
    // Monday, Nov 2, 2026 at 12:30 PM IST
    val ts = istMillis(2026, 11, 2, 12, 30)
    val session = MarketHoursUtil.evaluateMarketSession(ts)
    assertTrue(session.isOpen)
    assertEquals("OPEN", session.statusLabel)
    assertEquals(60, MarketHoursUtil.getRecommendedRefreshIntervalSec(ts))
  }

  @Test
  fun testScenario4_At330PM_AutoRefreshStopsAutomatically() {
    // Monday, Nov 2, 2026 at 03:30 PM IST (15:30)
    val ts = istMillis(2026, 11, 2, 15, 30)
    val session = MarketHoursUtil.evaluateMarketSession(ts)
    assertFalse(session.isOpen)
    assertEquals("MARKET CLOSED", session.statusLabel)
    assertEquals(0, MarketHoursUtil.getRecommendedRefreshIntervalSec(ts))
  }

  @Test
  fun testScenario5_After330PM_StatusShowsMarketClosedAndNextOpening() {
    // Monday, Nov 2, 2026 at 04:00 PM IST (16:00)
    val ts = istMillis(2026, 11, 2, 16, 0)
    val session = MarketHoursUtil.evaluateMarketSession(ts)
    assertFalse(session.isOpen)
    assertEquals("MARKET CLOSED", session.statusLabel)
    assertTrue(session.nextOpenDescription.contains("09:15 AM IST"))
  }

  @Test
  fun testScenario6_SaturdayAndSunday_AutoRefreshRemainsStopped() {
    // Saturday, Nov 7, 2026 at 11:00 AM IST & Sunday, Nov 8, 2026 at 11:00 AM IST
    val satTs = istMillis(2026, 11, 7, 11, 0)
    val sunTs = istMillis(2026, 11, 8, 11, 0)
    val satSession = MarketHoursUtil.evaluateMarketSession(satTs)
    val sunSession = MarketHoursUtil.evaluateMarketSession(sunTs)

    assertFalse(satSession.isOpen)
    assertEquals("MARKET CLOSED", satSession.statusLabel)
    assertEquals(0, MarketHoursUtil.getRecommendedRefreshIntervalSec(satTs))

    assertFalse(sunSession.isOpen)
    assertEquals("MARKET CLOSED", sunSession.statusLabel)
    assertEquals(0, MarketHoursUtil.getRecommendedRefreshIntervalSec(sunTs))
  }

  @Test
  fun testScenario7_OfficialMarketHoliday_AutoRefreshRemainsStopped() {
    // Monday, Jan 26, 2026 (Republic Day - Official NSE/BSE Holiday) at 11:30 AM IST
    val holidayTs = istMillis(2026, 1, 26, 11, 30)
    val session = MarketHoursUtil.evaluateMarketSession(holidayTs)
    assertFalse(session.isOpen)
    assertTrue(session.isHoliday)
    assertEquals("Republic Day", session.holidayName)
    assertEquals("MARKET CLOSED", session.statusLabel)
    assertEquals(0, MarketHoursUtil.getRecommendedRefreshIntervalSec(holidayTs))
  }

  @Test
  fun testScenario8_SpecialTradingSession_MuhuratTrading_ActiveOnlyDuringSessionWindow() {
    // Tuesday, Oct 21, 2025 (Diwali Muhurat Trading 18:00 - 19:00 IST)
    MarketHoursUtil.registerSpecialSession(
      SpecialTradingSession(
        dateIso = "2025-10-21",
        sessionName = "Diwali Muhurat Trading",
        openHour = 18,
        openMinute = 0,
        closeHour = 19,
        closeMinute = 0
      )
    )
    // 11:00 AM IST (normal market hours, but outside Muhurat window) -> CLOSED
    val morningTs = istMillis(2025, 10, 21, 11, 0)
    val morningSession = MarketHoursUtil.evaluateMarketSession(morningTs)
    assertFalse(morningSession.isOpen)
    assertEquals("MARKET CLOSED", morningSession.statusLabel)

    // 06:15 PM IST (18:15 IST - inside Muhurat window) -> OPEN
    val muhuratOpenTs = istMillis(2025, 10, 21, 18, 15)
    val muhuratOpenSession = MarketHoursUtil.evaluateMarketSession(muhuratOpenTs)
    assertTrue(muhuratOpenSession.isOpen)
    assertTrue(muhuratOpenSession.isSpecialSession)
    assertEquals("OPEN", muhuratOpenSession.statusLabel)
    assertEquals(60, MarketHoursUtil.getRecommendedRefreshIntervalSec(muhuratOpenTs))

    // 07:05 PM IST (19:05 IST - after Muhurat window) -> CLOSED
    val afterMuhuratTs = istMillis(2025, 10, 21, 19, 5)
    val afterMuhuratSession = MarketHoursUtil.evaluateMarketSession(afterMuhuratTs)
    assertFalse(afterMuhuratSession.isOpen)
    assertEquals("MARKET CLOSED", afterMuhuratSession.statusLabel)
  }

  @Test
  fun testScenario9_ApiFailure_ErrorStatusDisplayedWithoutFalseRealTime() {
    val status = MarketHoursUtil.resolveActualDataStatus(
      isMarketOpen = true,
      hasFetchFailed = true,
      isProviderFlaggedDelayed = false,
      delaySeconds = 0L
    )
    assertEquals(ActualMarketDataStatus.STALE_DATA, status)
  }

  @Test
  fun testScenario10_DelayedMarketData_DelayTimeCalculatedAndDisplayedAccurately() {
    // Current time 03:13:00 PM IST, exchange data time "3:07 PM" -> 6 minutes (360 seconds) delay
    val nowAt313PM = istMillis(2026, 11, 2, 15, 13, 0)
    val delaySec = MarketHoursUtil.calculateDataDelayFromTimeString("3:07 PM", nowAt313PM)
    assertNotNull(delaySec)
    assertEquals(360L, delaySec)
    assertEquals("6 min", MarketHoursUtil.formatDelayDuration(delaySec!!))

    val dataStatus = MarketHoursUtil.resolveActualDataStatus(
      isMarketOpen = true,
      hasFetchFailed = false,
      isProviderFlaggedDelayed = true,
      delaySeconds = delaySec
    )
    assertEquals(ActualMarketDataStatus.DELAYED, dataStatus)
  }

  @Test
  fun testScenario11_DhanBrokerIntegrationAndTradingViewUrls() {
    val dhanManager = com.example.data.network.DhanBrokerManager()
    assertFalse(dhanManager.currentStatus().isConnected)
    assertEquals("NOT_CONNECTED", dhanManager.currentStatus().connectionType)

    val statusAfterLogin = dhanManager.markWebBrokerAuthenticated(null, "11002233")
    assertTrue(statusAfterLogin.isConnected)
    assertEquals("DHAN_TV_WEB", statusAfterLogin.connectionType)
    assertEquals("11002233", statusAfterLogin.clientId)

    val statusAfterDisconnect = dhanManager.disconnect(null)
    assertFalse(statusAfterDisconnect.isConnected)
    assertEquals("NOT_CONNECTED", statusAfterDisconnect.connectionType)
  }

  @Test
  fun testScenario12_TimestampFreshnessAndOAuthCallbackExtraction() {
    val now = 1_700_000_000_000L
    // 1. Fresh incoming timestamp (15s old) -> REAL-TIME
    assertEquals(
      "REAL-TIME",
      MarketHoursUtil.evaluateTimestampFreshnessStatus(dataTimestampMillis = now - 15_000L, nowMillis = now)
    )
    // 2. Delayed incoming timestamp (5m = 300s old) -> DELAYED
    assertEquals(
      "DELAYED",
      MarketHoursUtil.evaluateTimestampFreshnessStatus(dataTimestampMillis = now - 300_000L, nowMillis = now)
    )
    // 3. Stale incoming timestamp (20m = 1200s old) -> STALE
    assertEquals(
      "STALE",
      MarketHoursUtil.evaluateTimestampFreshnessStatus(dataTimestampMillis = now - 1_200_000L, nowMillis = now)
    )

    // 4. OAuth callback extraction for Dhan WebView login
    val dhanManager = com.example.data.network.DhanBrokerManager()
    val oauthStatus = dhanManager.extractAndPersistOAuthCallback(
      context = null,
      callbackUrl = "https://in.tradingview.com/oauth/callback?client_id=100998877&access_token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
    )
    assertNotNull(oauthStatus)
    assertTrue(oauthStatus!!.isConnected)
    assertEquals("100998877", oauthStatus.clientId)
    assertTrue(dhanManager.hasApiCredentials())
  }

  @Test
  fun testScenario13_MarketStatusBadgeAndDataHealthEvaluation() {
    // 1. Regular session at 11:00 AM IST on Monday
    val openTs = istMillis(2026, 11, 2, 11, 0)
    val openSession = MarketHoursUtil.evaluateMarketSession(openTs)
    assertTrue(openSession.isOpen)
    assertFalse(openSession.isSpecialSession)
    assertEquals("OPEN", openSession.statusLabel)

    // 2. Special Muhurat trading session at 18:30 IST on registered date
    val muhuratTs = istMillis(2025, 10, 21, 18, 30)
    val muhuratSession = MarketHoursUtil.evaluateMarketSession(muhuratTs)
    assertTrue(muhuratSession.isOpen)
    assertTrue(muhuratSession.isSpecialSession)
    assertEquals("Diwali Muhurat Trading", muhuratSession.specialSessionName)

    // 3. Closed session on Sunday
    val closedTs = istMillis(2026, 11, 8, 12, 0)
    val closedSession = MarketHoursUtil.evaluateMarketSession(closedTs)
    assertFalse(closedSession.isOpen)
    assertEquals("MARKET CLOSED", closedSession.statusLabel)

    // 4. Exchange time string comparison for DataHealthIndicator
    // Current time: 03:08:00 PM IST, Exchange timestamp: 03:07:45 PM -> 15s delay -> REAL-TIME
    val nowTs = istMillis(2026, 11, 2, 15, 8, 0)
    val delay15s = MarketHoursUtil.calculateDataDelayFromTimeString("03:07:45 PM", nowTs)
    assertNotNull(delay15s)
    assertEquals(15L, delay15s)
    val healthRealTime = MarketHoursUtil.evaluateTimestampFreshnessStatus(
      dataTimestampMillis = nowTs - delay15s!! * 1000L,
      nowMillis = nowTs
    )
    assertEquals("REAL-TIME", healthRealTime)

    // Current time: 03:15:00 PM IST, Exchange timestamp: 03:07:00 PM -> 8m delay (480s) -> DELAYED
    val nowTsAt315 = istMillis(2026, 11, 2, 15, 15, 0)
    val delay8m = MarketHoursUtil.calculateDataDelayFromTimeString("03:07:00 PM", nowTsAt315)
    assertNotNull(delay8m)
    assertEquals(480L, delay8m)
    val healthDelayed = MarketHoursUtil.evaluateTimestampFreshnessStatus(
      dataTimestampMillis = nowTsAt315 - delay8m!! * 1000L,
      nowMillis = nowTsAt315
    )
    assertEquals("DELAYED", healthDelayed)
  }

  @Test
  fun testScenario14_YahooChartParsingFixesZeroPercentAndMultiDayDistortion() {
    val client = com.example.data.network.ChartinkProNetworkClient()
    // Simulate a Yahoo Finance v8 1d chart response on a weekend/post-market where:
    // - chartPreviousClose is 500.0 (from 1 month ago, which previously caused huge fake % changes)
    // - previousClose in meta is 0.0 or equal to regularMarketPrice (which previously caused 0.0% D%)
    // - Daily bars have previous trading day close = 800.0 and latest session close = 824.0 (+3.00% D%)
    val sampleYahooJson = """
      {
        "chart": {
          "result": [
            {
              "meta": {
                "symbol": "SHILPAMED.NS",
                "longName": "Shilpa Medicare Limited",
                "regularMarketPrice": 824.0,
                "regularMarketDayHigh": 840.0,
                "regularMarketDayLow": 792.0,
                "regularMarketOpen": 802.0,
                "regularMarketVolume": 1500000,
                "fiftyTwoWeekHigh": 960.0,
                "fiftyTwoWeekLow": 420.0,
                "chartPreviousClose": 500.0,
                "previousClose": 824.0,
                "regularMarketTime": 1762423200
              },
              "timestamp": [1762164000, 1762250400, 1762336800, 1762423200],
              "indicators": {
                "quote": [
                  {
                    "open": [770.0, 780.0, 790.0, 802.0],
                    "high": [785.0, 795.0, 805.0, 840.0],
                    "low": [765.0, 775.0, 785.0, 792.0],
                    "close": [780.0, 790.0, 800.0, 824.0],
                    "volume": [450000, 500000, 550000, 1500000]
                  }
                ]
              }
            }
          ]
        }
      }
    """.trimIndent()

    val quote = client.parseYahooChartResponse("SHILPAMED", "NSE", sampleYahooJson)
    assertNotNull(quote)
    assertEquals("SHILPAMED", quote!!.symbol)
    assertEquals(824.0, quote.price, 0.01)
    // Must use exact previous trading day close (800.0), NOT chartPreviousClose (500.0) and NOT 824.0
    assertEquals(800.0, quote.prevClose, 0.01)
    assertEquals(24.0, quote.change, 0.01)
    // D% = ((824 - 800) / 800) * 100 = +3.00% (never 0.0% and never +64.8%)
    assertEquals(3.0, quote.changePercent, 0.01)
    // H% vs 52W High (960.0): ((824 - 960) / 960) * 100 = -14.17%
    assertEquals(-14.17, quote.highPct, 0.05)
    // L% vs Day Low (792.0): ((824 - 792) / 792) * 100 = +4.04%
    assertEquals(4.04, quote.lowPct, 0.05)
    assertEquals(1500000L, quote.volume)
    // RVol = 1,500,000 / avg(450k, 500k, 550k = 500k) = 3.0x
    assertEquals(3.0, quote.rVol, 0.05)
  }

  @Test
  fun testScenario15_AtlasAndScreenerExtraColumnsCaptureAndCalculation() {
    val repo = com.example.data.repository.StockRepository()
    // Simulate clicking an Atlas row with Symbol=BALUFORGE, D%=+3.45%, H%=-25, Ts=-67, Vr=62
    val stock = repo.getOrUpdateStockFromChartink(
      symbol = "BALUFORGE",
      name = "Balu Forge Industries",
      price = 750.0,
      changePercent = 0.0, // Even if primary perChg arg was 0.0, extraIndicators["D%"] has +3.45%
      volume = 890000L,
      extraIndicators = mapOf(
        "D%" to "3.45",
        "H%" to "-25",
        "Ts" to "-67",
        "Vr" to "2.4"
      )
    )
    assertEquals("BALUFORGE", stock.symbol)
    assertEquals(750.0, stock.price, 0.01)
    assertEquals(3.45, stock.changePercent, 0.01)
    assertEquals(890000L, stock.volume)
    // H% = -25% implies 52W High = 750 / 0.75 = 1000.0
    assertEquals(1000.0, stock.high52W, 0.1)
    assertEquals("-67", stock.extraIndicators["Ts"])
  }

  @Test
  fun testScenario16_HtmlHeadScriptInjectionDoesNotThrowRegexGroupError() {
    val sampleHtml = "<!DOCTYPE html><html><HEAD><title>Atlas ❤️12C❤️</title></HEAD><body></body></html>"
    val stealthScriptWithRegexDollar = """<script>if (/^[A-Z0-9&-]{2,16}$/.test(sym)) { var m = url.match(/\/stocks\/([A-Za-z0-9_-]+)/i); }</script>"""
    val injected = sampleHtml.replaceFirst("<head>", "<head>$stealthScriptWithRegexDollar", ignoreCase = true)
    assertTrue(injected.contains(stealthScriptWithRegexDollar))
    assertTrue(injected.contains("<title>Atlas ❤️12C❤️</title>"))
  }

  @Test
  fun testScenario17_FinolexDownChangeResolvedFromAuthoritativeExchangeMetadata() {
    val client = com.example.data.network.ChartinkProNetworkClient()
    // Authentic Yahoo Finance response for FINCABLES.NS where historical daily bar close was 1091.0
    // but the exchange regularMarketChangePercent is -5.852% (down -76.60 from previous close 1309.00)
    val fincablesPayload = """
      {
        "chart": {
          "result": [
            {
              "meta": {
                "currency": "INR",
                "symbol": "FINCABLES.NS",
                "regularMarketPrice": 1232.4,
                "regularMarketChangePercent": -5.852,
                "fulldayPrice": 1232.4,
                "fulldayChange": -76.6,
                "fulldayChangePercent": -5.852,
                "fiftyTwoWeekHigh": 1499.0,
                "fiftyTwoWeekLow": 700.8,
                "regularMarketDayHigh": 1324.0,
                "regularMarketDayLow": 1218.1,
                "regularMarketVolume": 6827234,
                "longName": "Finolex Cables Limited",
                "chartPreviousClose": 1140.1,
                "regularMarketTime": 1794218400
              },
              "timestamp": [1793677500, 1793763900, 1793850300, 1793936700, 1794195900],
              "indicators": {
                "quote": [
                  {
                    "high": [1157.4, 1199.5, 1216.3, 1157.8, 1324.0],
                    "low": [1125.0, 1108.0, 1165.4, 1076.0, 1218.1],
                    "close": [1140.1, 1192.0, 1174.3, 1091.0, 1232.4],
                    "volume": [395262, 470121, 517137, 1280597, 6829626],
                    "open": [1152.0, 1134.0, 1216.3, 1155.0, 1323.0]
                  }
                ]
              }
            }
          ]
        }
      }
    """.trimIndent()

    val quote = client.parseYahooChartResponse("FINCABLES", "NSE", fincablesPayload)
    assertNotNull(quote)
    assertEquals("FINCABLES", quote!!.symbol)
    assertEquals("Finolex Cables Limited", quote.name)
    assertEquals(1232.4, quote.price, 0.01)

    // Crucial check: Must be down -5.85% (NOT erroneously +12.96% from comparing against 1091.0)
    assertEquals(-5.85, quote.changePercent, 0.01)
    assertEquals(-76.6, quote.change, 0.01)
    assertEquals(1309.0, quote.prevClose, 0.01)
  }

  @Test
  fun testScenario18_UnomindaZeroPercentTodayDoesNotUseChartPreviousClose() {
    val client = com.example.data.network.ChartinkProNetworkClient()

    // Case A: regularMarketChangePercent is explicitly 0.0, previousClose is omitted,
    // and chartPreviousClose is 1110.0 from 1 month ago (which previously produced +25.04%)
    val zeroChangePayload = """
      {
        "chart": {
          "result": [
            {
              "meta": {
                "symbol": "UNOMINDA.NS",
                "longName": "Uno Minda Limited",
                "regularMarketPrice": 1388.0,
                "regularMarketChangePercent": 0.0,
                "regularMarketDayHigh": 1388.0,
                "regularMarketDayLow": 1388.0,
                "regularMarketVolume": 450000,
                "chartPreviousClose": 1110.0,
                "regularMarketTime": 1794218400
              },
              "timestamp": [1793936700, 1794195900],
              "indicators": {
                "quote": [
                  {
                    "open": [1388.0, 1388.0],
                    "high": [1395.0, 1388.0],
                    "low": [1375.0, 1388.0],
                    "close": [1388.0, 1388.0],
                    "volume": [400000, 450000]
                  }
                ]
              }
            }
          ]
        }
      }
    """.trimIndent()

    val quoteA = client.parseYahooChartResponse("UNOMINDA", "NSE", zeroChangePayload)
    assertNotNull(quoteA)
    assertEquals(1388.0, quoteA!!.price, 0.01)
    assertEquals(0.0, quoteA.change, 0.01)
    assertEquals(0.0, quoteA.changePercent, 0.01)
    assertEquals(1388.0, quoteA.prevClose, 0.01)

    // Case B: Single-bar response with missing previousClose and regularMarketChangePercent,
    // plus stale 1-month chartPreviousClose = 1110.0 -> must NOT compute +25.04%
    val singleBarPayload = """
      {
        "chart": {
          "result": [
            {
              "meta": {
                "symbol": "UNOMINDA.NS",
                "longName": "Uno Minda Limited",
                "regularMarketPrice": 1388.0,
                "chartPreviousClose": 1110.0,
                "regularMarketTime": 1794218400
              },
              "timestamp": [1794195900],
              "indicators": {
                "quote": [
                  {
                    "open": [1388.0],
                    "high": [1388.0],
                    "low": [1388.0],
                    "close": [1388.0],
                    "volume": [450000]
                  }
                ]
              }
            }
          ]
        }
      }
    """.trimIndent()

    val quoteB = client.parseYahooChartResponse("UNOMINDA", "NSE", singleBarPayload)
    assertNotNull(quoteB)
    assertEquals(1388.0, quoteB!!.price, 0.01)
    assertEquals(0.0, quoteB.change, 0.01)
    assertEquals(0.0, quoteB.changePercent, 0.01)
  }
}
