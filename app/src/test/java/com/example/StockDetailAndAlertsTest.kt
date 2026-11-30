package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.remote.PortfolioAiRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.NewsSentimentAnalyzer
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.AiFundamentalAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataFreshnessInfo
import com.example.domain.model.DataFreshnessLevel
import com.example.domain.model.FinancialPeriodPoint
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.NewsSentiment
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OhlcCandle
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PivotLevels
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.PriceAlertType
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockMetadata
import com.example.domain.model.StockNewsArticle
import com.example.domain.model.StockPriceAlert
import com.example.domain.model.TechnicalSummary
import com.example.ui.components.FundamentalScore16PointCard
import com.example.ui.components.formatShortQuarterColumnLabel
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.AiFundamentalUiState
import com.example.ui.viewmodel.StockDetailUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StockDetailAndAlertsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `programmatic CAGR QoQ QOY TTM YoY and N_A handling calculate accurately`() {
        val day = 86_400L
        val qBase = 1_700_000_000L
        // 8 contiguous quarters (~91 days apart), steadily growing
        val quarterly = listOf(
            FinancialPeriodPoint(qBase, 140.0),                 // Q8 (Latest)
            FinancialPeriodPoint(qBase - 91 * day, 125.0),      // Q7 -> QoQ = (140-125)/125 = +12.0%
            FinancialPeriodPoint(qBase - 182 * day, 120.0),     // Q6
            FinancialPeriodPoint(qBase - 273 * day, 115.0),     // Q5
            FinancialPeriodPoint(qBase - 365 * day, 100.0),     // Q4 -> QOY = (140-100)/100 = +40.0%
            FinancialPeriodPoint(qBase - 456 * day, 95.0),      // Q3
            FinancialPeriodPoint(qBase - 547 * day, 90.0),      // Q2
            FinancialPeriodPoint(qBase - 638 * day, 85.0)       // Q1
        )
        // TTM cur = 140+125+120+115 = 500; prior4 = 100+95+90+85 = 370 -> TTM YoY = +35.135%
        val annualBase = 1_700_000_000L
        val annual = listOf(
            FinancialPeriodPoint(annualBase, 200.0),
            FinancialPeriodPoint(annualBase - (3 * 365L + 1) * day, 100.0), // 3Y CAGR = (2^(1/3)-1)*100 = 25.992%
            FinancialPeriodPoint(annualBase - (5 * 365L + 1) * day, 80.0)   // 5Y CAGR = (2.5^(1/5)-1)*100 = 20.112%
        )

        val row = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Revenue",
            annualSeries = annual,
            quarterlySeries = quarterly
        )

        assertEquals(12.0, row.qoqPct!!, 0.01)
        assertEquals(40.0, row.qoyPct!!, 0.01)
        assertEquals(((500.0 - 370.0) / 370.0) * 100.0, row.ttmYoyPct!!, 0.05)
        assertEquals(25.99, row.cagr3YPct!!, 0.1)
        assertEquals(20.11, row.cagr5YPct!!, 0.1)

        // Negative or zero base yields null (displayed as N/A rather than Infinity/fabricated)
        assertNull(FinancialAnalysisCalculator.computeCagrPct(100.0, 0.0, 3.0))
        assertNull(FinancialAnalysisCalculator.computeCagrPct(100.0, -25.0, 5.0))
        assertNull(FinancialAnalysisCalculator.computeGrowthPct(50.0, -10.0))

        // Unavailable series produces null cells
        val emptyRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Operating Profit",
            annualSeries = emptyList(),
            quarterlySeries = emptyList()
        )
        assertNull(emptyRow.qoqPct)
        assertNull(emptyRow.qoyPct)
        assertNull(emptyRow.ttmYoyPct)
        assertNull(emptyRow.cagr3YPct)
        assertNull(emptyRow.cagr5YPct)
    }

    @Test
    fun `shareholding pp delta, freshness badge states, and buy sell alert triggers behave accurately`() {
        val promo = FinancialAnalysisCalculator.buildShareholdingRow("Promoter", 51.25, 50.00)
        assertEquals(1.25, promo.qoqChangePp!!, 0.001)

        val missingDii = FinancialAnalysisCalculator.buildShareholdingRow("DII", null, 14.2)
        assertNull(missingDii.latestPct)
        assertNull(missingDii.qoqChangePp)

        val now = 1_731_915_000_000L
        assertEquals(
            DataFreshnessLevel.REAL_TIME,
            FinancialAnalysisCalculator.classifyFreshness(now - 5_000L, isFromCache = false, nowMillis = now).level
        )
        assertEquals(
            DataFreshnessLevel.DELAYED,
            FinancialAnalysisCalculator.classifyFreshness(now - 120_000L, isFromCache = false, nowMillis = now).level
        )
        assertEquals(
            DataFreshnessLevel.STALE,
            FinancialAnalysisCalculator.classifyFreshness(now - 2_000_000L, isFromCache = false, nowMillis = now).level
        )
        assertEquals(
            DataFreshnessLevel.STALE,
            FinancialAnalysisCalculator.classifyFreshness(now - 2_000L, isFromCache = true, nowMillis = now).level
        )

        val buyAlert = StockPriceAlert(
            id = "a1", symbol = "TCS.NS", ticker = "TCS", companyName = "TCS",
            targetPrice = 4000.0, alertType = PriceAlertType.BUY, isEnabled = true, isTriggered = false
        )
        val sellAlert = StockPriceAlert(
            id = "a2", symbol = "TCS.NS", ticker = "TCS", companyName = "TCS",
            targetPrice = 4200.0, alertType = PriceAlertType.SELL, isEnabled = true, isTriggered = false
        )
        val triggeredAlready = sellAlert.copy(id = "a3", isTriggered = true)

        assertTrue(FinancialAnalysisCalculator.shouldTriggerAlert(buyAlert, 3995.0))
        assertTrue(FinancialAnalysisCalculator.shouldTriggerAlert(buyAlert, 4000.0))
        assertTrue(!FinancialAnalysisCalculator.shouldTriggerAlert(buyAlert, 4001.0))

        assertTrue(FinancialAnalysisCalculator.shouldTriggerAlert(sellAlert, 4210.0))
        assertTrue(!FinancialAnalysisCalculator.shouldTriggerAlert(sellAlert, 4199.0))
        assertTrue(!FinancialAnalysisCalculator.shouldTriggerAlert(triggeredAlready, 4500.0))
    }

    @Test
    fun `verified API JSON parsers extract Yahoo timeseries, quoteSummary, NSE shareholding, and news sentiment`() {
        val tsJson = """
            {
              "timeseries": {
                "result": [
                  {
                    "meta": {"type": ["annualTotalRevenue"]},
                    "timestamp": [1680220800, 1711843200],
                    "annualTotalRevenue": [
                      {"asOfDate": "2023-03-31", "reportedValue": {"raw": 10000000000}},
                      {"asOfDate": "2024-03-31", "reportedValue": {"raw": 12000000000}}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedTs = StockEnrichmentRepository.parseYahooTimeseriesJson(tsJson)
        assertEquals(2, parsedTs.seriesByType["annualTotalRevenue"]?.size)

        val qsJson = """
            {
              "quoteSummary": {
                "result": [{
                  "summaryDetail": {"trailingPE": {"raw": 28.4}, "dividendYield": {"raw": 0.0145}},
                  "defaultKeyStatistics": {"priceToBook": {"raw": 6.2}, "enterpriseToEbitda": {"raw": 19.8}, "trailingEps": {"raw": 112.5}},
                  "financialData": {"returnOnEquity": {"raw": 0.245}, "operatingMargins": {"raw": 0.21}, "profitMargins": {"raw": 0.16}, "ebitda": {"raw": 45000000000}, "debtToEquity": {"raw": 12.5}},
                  "majorHoldersBreakdown": {"insidersPercentHeld": {"raw": 0.52}, "institutionsPercentHeld": {"raw": 0.28}}
                }]
              }
            }
        """.trimIndent()
        val parsedStats = StockEnrichmentRepository.parseYahooQuoteSummaryJson(qsJson)
        assertNotNull(parsedStats)
        assertEquals(28.4, parsedStats!!.peRatio!!, 0.01)
        assertEquals(24.5, parsedStats.roePct!!, 0.01)
        assertEquals(4500.0, parsedStats.ebitdaCr!!, 0.01)
        assertEquals(0.125, parsedStats.debtToEquity!!, 0.001)

        val nseMaster = """
            [
              {"date": "30-Sep-2026", "pr_and_prgrp": "51.50", "public_val": "48.50", "fii": "18.20", "dii": "15.10"},
              {"date": "30-Jun-2026", "pr_and_prgrp": "51.00", "public_val": "49.00", "fii": "17.80", "dii": "15.50"}
            ]
        """.trimIndent()
        val parsedSh = StockEnrichmentRepository.parseNseShareholdingMasterJson(nseMaster)
        assertNotNull(parsedSh)
        assertEquals("30-Sep-2026", parsedSh!!.latestQuarterLabel)
        assertEquals(0.50, parsedSh.rows.first { it.holderGroup == "Promoter" }.qoqChangePp!!, 0.01)
        assertEquals(0.40, parsedSh.rows.first { it.holderGroup == "FII" }.qoqChangePp!!, 0.01)
        assertEquals(-0.40, parsedSh.rows.first { it.holderGroup == "DII" }.qoqChangePp!!, 0.01)
        // Public must exclude FII + DII: 48.50 - 18.20 - 15.10 = 15.20% (prev 49.00 - 17.80 - 15.50 = 15.70%)
        val pubRow = parsedSh.rows.first { it.holderGroup == "Public" }
        assertEquals(15.20, pubRow.latestPct!!, 0.01)
        assertEquals(15.70, pubRow.previousPct!!, 0.01)
        assertEquals(-0.50, pubRow.qoqChangePp!!, 0.01)

        val bullishH = NewsSentimentAnalyzer.scoreHeadline("Company posts record profit surge and beats estimates")
        val bearishH = NewsSentimentAnalyzer.scoreHeadline("Stock plunges on downgrade after weak earnings miss")
        val neutralH = NewsSentimentAnalyzer.scoreHeadline("Board schedules annual general meeting for next month")
        assertEquals(NewsSentiment.BULLISH, bullishH.first)
        assertEquals(NewsSentiment.BEARISH, bearishH.first)
        assertEquals(NewsSentiment.NEUTRAL, neutralH.first)

        val summary = NewsSentimentAnalyzer.summarize(
            listOf(
                StockNewsArticle("1", "Record profit surge", "ET", "", 1L, bullishH.first, bullishH.second),
                StockNewsArticle("2", "Earnings miss", "Mint", "", 2L, bearishH.first, bearishH.second),
                StockNewsArticle("3", "AGM notice", "BSE", "", 3L, neutralH.first, neutralH.second)
            )
        )
        assertEquals(1, summary.bullishCount)
        assertEquals(1, summary.neutralCount)
        assertEquals(1, summary.bearishCount)
    }

    @Test
    fun `Bank of Baroda NSE XBRL and equities JSONArray extract exact FII DII and non-institutional Public without double counting`() {
        val bobMaster = """
            [
              {"date": "30-Sep-2026", "pr_and_prgrp": "63.97", "public_val": "36.03", "ndsId": "90123", "xbrl": "https://nsearchives.nseindia.com/corporate/xbrl/SHP_BOB_SEP26.xml"},
              {"date": "30-Jun-2026", "pr_and_prgrp": "63.97", "public_val": "36.03", "ndsId": "88100", "xbrl": "https://nsearchives.nseindia.com/corporate/xbrl/SHP_BOB_JUN26.xml"}
            ]
        """.trimIndent()
        val bobXbrlSep = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xbrli:xbrl xmlns:xbrli="http://www.xbrl.org/2003/instance" xmlns:xbrldi="http://xbrl.org/2006/xbrldi" xmlns:in-bse-shp="http://www.bseindia.com/xbrl/shp/2022-09-30/in-bse-shp">
              <xbrli:context id="PromotersAndPromoterGroupI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:ShareholdingOfPromoterAndPromoterGroupMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <xbrli:context id="PublicShareholdingI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:PublicShareholdingMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <xbrli:context id="InstitutionsDomesticI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:InstitutionsDomesticMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <xbrli:context id="MutualFundsOrUtiI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:MutualFundsOrUtiMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <xbrli:context id="InstitutionsForeignI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:InstitutionsForeignMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <xbrli:context id="NonInstitutionsI"><xbrli:entity><xbrli:segment><xbrldi:explicitMember dimension="in-bse-shp:ShareholdingPatternAxis">in-bse-shp:NonInstitutionsMember</xbrldi:explicitMember></xbrli:segment></xbrli:entity></xbrli:context>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="PromotersAndPromoterGroupI" unitRef="pure">0.6397</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="PublicShareholdingI" unitRef="pure">0.3603</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="InstitutionsDomesticI" unitRef="pure">0.1792</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="MutualFundsOrUtiI" unitRef="pure">0.0950</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="InstitutionsForeignI" unitRef="pure">0.1030</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
              <in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares contextRef="NonInstitutionsI" unitRef="pure">0.0782</in-bse-shp:ShareholdingAsAPercentageOfTotalNumberOfShares>
            </xbrli:xbrl>
        """.trimIndent()
        val bobEquitiesJunJsonArray = """
            [
              {"COL_I": "Institutions (Domestic)", "COL_VII": "17.50"},
              {"COL_I": "Mutual Funds", "COL_VII": "9.10"},
              {"COL_I": "Insurance Companies", "COL_VII": "6.40"},
              {"COL_I": "Institutions (Foreign)", "COL_VII": "10.60"},
              {"COL_I": "Foreign Portfolio Investors Category I", "COL_VII": "9.80"},
              {"COL_I": "Non-Institutions", "COL_VII": "7.93"}
            ]
        """.trimIndent()

        val masterRecords = StockEnrichmentRepository.parseNseShareholdingMasterRecords(bobMaster)
        assertEquals(2, masterRecords.size)
        val sepSplit = StockEnrichmentRepository.parseNseShareholdingXbrlXml(bobXbrlSep)
        val junSplit = StockEnrichmentRepository.parseNseInstitutionSplitJson(bobEquitiesJunJsonArray)
        assertNotNull(sepSplit)
        assertNotNull(junSplit)

        val bobData = StockEnrichmentRepository.buildShareholdingDataFromMasterAndSplits(
            latest = masterRecords[0],
            prev = masterRecords[1],
            latestSplit = sepSplit,
            prevSplit = junSplit
        )

        val promoter = bobData.rows.first { it.holderGroup == "Promoter" }
        val fii = bobData.rows.first { it.holderGroup == "FII" }
        val dii = bobData.rows.first { it.holderGroup == "DII" }
        val pub = bobData.rows.first { it.holderGroup == "Public" }

        assertEquals(63.97, promoter.latestPct!!, 0.01)
        assertEquals(10.30, fii.latestPct!!, 0.01)
        assertEquals(17.92, dii.latestPct!!, 0.01)
        assertEquals(7.82, pub.latestPct!!, 0.01)

        assertEquals(-0.30, fii.qoqChangePp!!, 0.01)
        assertEquals(0.42, dii.qoqChangePp!!, 0.01)
        assertEquals(-0.11, pub.qoqChangePp!!, 0.01)

        // Short compact quarter column header formatter
        assertEquals("Sep Q", formatShortQuarterColumnLabel("30-Sep-2026"))
        assertEquals("Jun Q", formatShortQuarterColumnLabel("Jun 26"))
        assertEquals("Mar Q", formatShortQuarterColumnLabel("2026-03-31"))
        assertEquals("Dec Q", formatShortQuarterColumnLabel("31-12-2025"))
        assertEquals("Cur Q", formatShortQuarterColumnLabel(null))
    }

    @Test
    fun `technical breakdown computes oscillators and moving averages from candles`() {
        val candles = (0 until 60).map { i ->
            val p = 100.0 + i * 1.5
            OhlcCandle(1_700_000_000L + i * 300L, p - 0.5, p + 1.0, p - 1.0, p, 100_000L + i * 1000L)
        }
        val breakdown = TechnicalIndicators.computeIndicatorBreakdown(candles, candles.last().close, 82)
        assertNotNull(breakdown)
        assertTrue(breakdown!!.oscillators.isNotEmpty())
        assertTrue(breakdown.movingAverages.isNotEmpty())
        assertTrue(breakdown.maBuyCount > 0)
    }

    @Test
    fun `StockFundamentalAiService parses Gemini JSON and cascades on 503`() = runBlocking {
        val repo = PortfolioAiRepository(
            jsonCaller = { modelName, _, _, _ ->
                if (modelName == PortfolioAiRepository.PRIMARY_FREE_MODEL) {
                    throw RuntimeException("503 UNAVAILABLE: high demand")
                }
                """
                {
                  "overallVerdict": "Strong Fundamental Compounder",
                  "overallAssessment": "Revenue and PAT show durable expansion with low leverage.",
                  "fundamentalDrivers": ["TTM PAT grew +32% YoY", "ROCE exceeds 22%"],
                  "weaknesses": ["Premium P/E multiple"],
                  "financialRisks": ["Raw material cyclicality"]
                }
                """.trimIndent()
            },
            clockMillis = { 10_000L },
            retryDelayMillis = {}
        )
        val stock = createSampleStock()
        val result = repo.analyzeStockFundamentals(stock, null, null)
        assertTrue(result.isSuccess)
        val ai = result.getOrThrow()
        assertEquals("Strong Fundamental Compounder", ai.overallVerdict)
        assertEquals(2, ai.fundamentalDrivers.size)
        assertEquals(1, ai.weaknesses.size)
        assertEquals(1, ai.financialRisks.size)
    }

    @Test
    fun `StockDetailScreen renders P_L exact 5 columns, shareholding 4x3 table, alerts, AI, metrics, and news sentiment`() {
        val stock = createSampleStock()
        val deepData = StockDeepFinancialData(
            pnlGrowthRows = listOf(
                PnlGrowthRow("Revenue", 6.2, 14.5, 18.0, 15.2, 16.8),
                PnlGrowthRow("Operating Profit", 7.1, 16.4, 21.3, 17.5, null),
                PnlGrowthRow("PAT", 8.9, 22.0, 24.1, 20.4, 19.2),
                PnlGrowthRow("Diluted EPS", 8.5, 21.5, 23.8, 19.9, 18.8)
            ),
            metrics = OtherFinancialMetrics(
                opmPct = 21.4, ebitdaCr = 12450.0, peRatio = 26.8, pbRatio = 5.4,
                roePct = 22.5, rocePct = 27.1, debtToEquity = 0.08, epsTtm = 98.4,
                marketCapCr = stock.metadata.marketCapCr, npmPct = 14.8, evToEbitda = 17.2,
                currentRatio = 2.1, dividendYieldPct = 1.15
            ),
            shareholding = ShareholdingPatternData(
                latestQuarterLabel = "Sep 26",
                previousQuarterLabel = "Jun 26",
                sourceLabel = "NSE India",
                rows = listOf(
                    FinancialAnalysisCalculator.buildShareholdingRow("Promoter", 52.40, 52.10),
                    FinancialAnalysisCalculator.buildShareholdingRow("FII", 21.30, 21.80),
                    FinancialAnalysisCalculator.buildShareholdingRow("DII", 14.10, 13.90),
                    FinancialAnalysisCalculator.buildShareholdingRow("Public", 12.20, 12.20)
                )
            ),
            sourceNote = "Yahoo Finance & NSE India",
            fetchedAtMillis = 1_731_915_000_000L
        )
        val uiState = StockDetailUiState(
            stock = stock,
            candles = stock.candles,
            activeTechnicals = stock.technicals,
            indicatorBreakdown = TechnicalIndicators.computeIndicatorBreakdown(stock.candles, stock.lastPrice, 78),
            isLoadingChart = false,
            isLoadingFinancials = false,
            isLoadingNews = false,
            freshnessInfo = DataFreshnessInfo(DataFreshnessLevel.REAL_TIME, "REAL-TIME", "Live • 2s"),
            deepFinancialData = deepData,
            newsSummary = NewsSentimentSummary(
                articles = listOf(
                    StockNewsArticle("1", "Company posts record profit surge", "ET", "", 1_731_910_000L, NewsSentiment.BULLISH, 60)
                ),
                bullishCount = 1,
                neutralCount = 0,
                bearishCount = 0,
                overallScore = 60,
                overallSentiment = NewsSentiment.BULLISH
            ),
            aiFundamentalState = AiFundamentalUiState.Success(
                AiFundamentalAnalysis(
                    symbol = stock.metadata.symbol,
                    overallVerdict = "Strong Growth",
                    overallAssessment = "Healthy revenue compounding with expanding margins.",
                    fundamentalDrivers = listOf("Operating leverage expanding"),
                    weaknesses = listOf("High valuation vs peers"),
                    financialRisks = listOf("FX volatility"),
                    generatedAtMillis = 1_731_915_000_000L
                )
            ),
            chartAnalysis = com.example.domain.model.TechnicalChartAnalysis(
                trendVerdict = "Bullish Trend",
                isBullishBias = true,
                maAlignment = "Price above EMA20 & EMA50",
                vwapNote = "Trading above session VWAP",
                rsiNote = "RSI 60.5 (Bullish)",
                macdNote = "MACD Bullish",
                supportLevel = 2505.0,
                resistanceLevel = 2570.0,
                periodHigh = 2600.0,
                periodLow = 2475.0
            ),
            priceAlerts = listOf(
                StockPriceAlert(
                    id = "a1", symbol = stock.metadata.symbol, ticker = stock.metadata.ticker,
                    companyName = stock.metadata.companyName, targetPrice = 2400.0,
                    alertType = PriceAlertType.BUY
                )
            )
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                StockDetailScreen(
                    uiState = uiState,
                    onBack = {},
                    onSelectPeriod = {},
                    onSetChartStyle = {},
                    onToggleVwap = {},
                    onToggleSma20 = {},
                    onToggleSma50 = {},
                    onToggleEma20 = {},
                    onToggleEma50 = {},
                    onToggleVolume = {},
                    onToggleRsi = {},
                    onToggleMacd = {},
                    onSelectDrawingTool = {},
                    onDrawingTap = { _, _ -> },
                    onUndoDrawing = {},
                    onClearDrawings = {},
                    onToggleWatchlist = {}
                )
            }
        }

        composeRule.onNodeWithTag("data_freshness_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_alert_button").assertIsDisplayed()

        // Verify Technical Chart Analysis starts collapsed and expands on dropdown click
        composeRule.onNodeWithTag("technical_chart_analysis_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chart_analysis_expanded_body").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chart_analysis_expand_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("chart_analysis_expanded_body").performScrollTo().assertIsDisplayed()

        // Verify Technical Score (TS) starts collapsed and expands on dropdown click
        composeRule.onNodeWithTag("compact_ts_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("ts_expanded_content").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("ts_expand_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("ts_expanded_content").performScrollTo().assertIsDisplayed()

        // Verify unified FS card starts collapsed (brief FS score + AI verdict) and expands to one compact box
        composeRule.onNodeWithTag("compact_fs_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("pnl_growth_table_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("fs_growth_compact_box").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("fs_expand_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("fs_growth_compact_box").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fs_col_qoq").assertTextEquals("QOQ")
        composeRule.onNodeWithTag("fs_col_qoy").assertTextEquals("QOY")
        composeRule.onNodeWithTag("fs_col_ttm_yoy").assertTextEquals("TTM YOY")
        composeRule.onNodeWithTag("fs_col_3y_cagr").assertTextEquals("3Y CAGR")
        composeRule.onNodeWithTag("pnl_row_revenue").assertIsDisplayed()
        composeRule.onNodeWithTag("pnl_row_operating_profit").assertIsDisplayed()
        composeRule.onNodeWithTag("pnl_row_pat").assertIsDisplayed()
        composeRule.onNodeWithTag("pnl_row_diluted_eps").assertIsDisplayed()

        // Verify AI Fundamental Analysis, Financial Metrics (collapsible dropdown), Shareholding, and News Sentiment
        composeRule.onNodeWithTag("ai_fundamental_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("other_financial_metrics_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("metrics_expanded_content").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("metrics_expand_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("metrics_expanded_content").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("shareholding_pattern_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_header_latest").assertTextEquals("Sep Q")
        composeRule.onNodeWithTag("shareholding_header_pq").assertTextEquals("PQ")
        composeRule.onNodeWithTag("shareholding_header_qoq").assertTextEquals("QOQ")
        composeRule.onNodeWithTag("shareholding_row_promoter").assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_fii").assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_dii").assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_public").assertIsDisplayed()
        composeRule.onNodeWithTag("news_sentiment_gauge_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `FundamentalScore16PointCard hides 3Y CAGR column when unavailable and expands compactly`() {
        val stock = createSampleStock()
        val rowsNoCagr = listOf(
            PnlGrowthRow("Revenue", 15.53, 19.12, 8.17, null, null),
            PnlGrowthRow("Operating Profit", null, null, null, null, null),
            PnlGrowthRow("PAT", 277.80, 31.24, 2.75, null, null),
            PnlGrowthRow("Diluted EPS", 277.60, 31.24, 2.75, null, null)
        )
        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                FundamentalScore16PointCard(
                    stock = stock,
                    pnlRows = rowsNoCagr,
                    initiallyExpanded = false
                )
            }
        }
        composeRule.onNodeWithTag("compact_fs_card").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("fs_growth_compact_box").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("fs_expand_toggle").performClick()
        composeRule.onNodeWithTag("fs_growth_compact_box").assertIsDisplayed()
        composeRule.onNodeWithTag("fs_col_qoq").assertIsDisplayed()
        composeRule.onNodeWithTag("fs_col_qoy").assertIsDisplayed()
        composeRule.onNodeWithTag("fs_col_ttm_yoy").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("fs_col_3y_cagr").fetchSemanticsNodes().size)
    }

    private fun createSampleStock(): IntradayStock {
        val candles = (0 until 35).map { i ->
            val p = 2480.0 + i * 2.0
            OhlcCandle(1_700_000_000L + i * 300L, p - 1.0, p + 3.0, p - 2.0, p, 50_000L + i * 500L)
        }
        val fm = FundamentalMetrics(
            qoqGrowthPct = 6.2, qoqYoyGrowthPct = 14.5, ttmGrowthPct = 18.0, yoyGrowthPct = 15.2,
            peRatio = 26.8, roePct = 22.5, roicPct = 27.1, debtToEquity = 0.08,
            operatingMarginPct = 21.4, netMarginPct = 14.8
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "TCS.NS",
                ticker = "TCS",
                companyName = "Tata Consultancy Services",
                sector = "IT",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 1_420_000L,
                fundamentals = fm,
                exchange = "NSE"
            ),
            lastPrice = 2548.0,
            previousClose = 2510.0,
            openPrice = 2515.0,
            dayHigh = 2560.0,
            dayLow = 2505.0,
            week52High = 2750.0,
            week52Low = 1950.0,
            volume = 1_200_000L,
            weekAvgVolume = 900_000L,
            volumeVsWeekAvgPercent = 33.3,
            downFrom52WHighPercent = 7.34,
            upFrom52WLowPercent = 30.67,
            change = 38.0,
            changePercent = 1.51,
            candles = candles,
            technicals = TechnicalIndicators.compute(
                candles = candles, lastPrice = 2548.0, dayHigh = 2560.0,
                dayLow = 2505.0, previousClose = 2510.0, volumeVsWeekAvgPercent = 33.3
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fm,
                fundamentalScore = 84,
                fundamentalRating = ScoreRating.STRONG_BUY
            ),
            lastUpdatedMillis = 1_731_915_000_000L,
            technicalsByTimeframe = mapOf(
                ChartTimeframe.D1 to TechnicalSummary(
                    rsi14 = 60.5, macdLine = 4.2, macdSignal = 2.8, macdHistogram = 1.4,
                    isMacdBullish = true, vwap = 2530.0, vwapSeries = emptyList(),
                    ema20Series = emptyList(), ema50Series = emptyList(), volumeRatio = 1.3,
                    pivots = PivotLevels(2538.0, 2570.0, 2600.0, 2505.0, 2475.0),
                    primarySignal = IntradaySignal.VWAP_BREAKOUT, technicalScore = 76,
                    technicalRating = ScoreRating.BUY
                )
            )
        )
    }
}
