package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.local.SwotCacheStore
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.StockSwotAiService
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PivotLevels
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingRow
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockMetadata
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotFinding
import com.example.domain.model.SwotUiState
import com.example.domain.model.TechnicalSummary
import com.example.ui.components.PortfolioHoldingCard
import com.example.ui.components.SWOTAnalysisCard
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.StockDetailUiState
import com.example.ui.viewmodel.SwotAnalysisViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwotAnalysisFeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `PortfolioAiRepository analyzeStockSwot parses all 4 quadrants and falls back on 503`() = runBlocking {
        val attemptedModels = mutableListOf<String>()
        val repo = PortfolioAiRepository(
            jsonCaller = { modelName, _, _, _ ->
                attemptedModels.add(modelName)
                if (modelName == PortfolioAiRepository.PRIMARY_FREE_MODEL) {
                    throw IllegalStateException("503 model is currently experiencing high demand")
                }
                """
                {
                  "overallStance": "Favorable",
                  "executiveSummary": "Strong return ratios and operating margins outweigh modest valuation stretch.",
                  "strengths": [
                    {"title": "Consistent ROE expansion", "detail": "ROE stands at 24.5% with steady PAT compounding.", "metricTag": "ROE 24.5%"}
                  ],
                  "weaknesses": [
                    {"title": "Premium valuation multiple", "detail": "Trades at 31.2x trailing earnings.", "metricTag": "P/E 31.2x"}
                  ],
                  "opportunities": [
                    {"title": "Accelerating TTM revenue", "detail": "TTM revenue rose 18.4% YoY with margin expansion.", "metricTag": "Rev +18.4%"}
                  ],
                  "threats": [
                    {"title": "Sector margin sensitivity", "detail": "High competition could compress OPM from 21.8%.", "metricTag": "OPM 21.8%"}
                  ],
                  "dataLimitationsNote": "5Y historical CAGR unavailable for Operating Profit."
                }
                """.trimIndent()
            },
            clockMillis = { 1_763_560_000_000L },
            retryDelayMillis = { }
        )

        val stock = sampleStock(symbol = "INFY.NS", exchange = "NSE")
        val result = repo.analyzeStockSwot(
            stock = stock,
            deepData = sampleDeepData(),
            newsSummary = NewsSentimentSummary(),
            announcements = listOf(CorporateAnnouncement("Q2 FY27 Results Approved", "Financial Results", "15-Nov-2026", "NSE")),
            sourceReferences = listOf("TradingView India Fundamentals", "Google Gemini AI (Free Tier)"),
            dataFingerprint = "fp_1",
            canonicalKey = "INFY"
        )

        assertTrue(result.isSuccess)
        val swot = result.getOrThrow()
        assertEquals(
            listOf(PortfolioAiRepository.PRIMARY_FREE_MODEL, PortfolioAiRepository.FALLBACK_FREE_MODEL),
            attemptedModels
        )
        assertEquals("Favorable", swot.overallStance)
        assertEquals(1, swot.strengths.size)
        assertEquals("ROE 24.5%", swot.strengths.first().metricTag)
        assertEquals(1, swot.weaknesses.size)
        assertEquals(1, swot.opportunities.size)
        assertEquals(1, swot.threats.size)
        assertEquals("5Y historical CAGR unavailable for Operating Profit.", swot.dataLimitationsNote)
        assertEquals(1_763_560_000_000L, swot.analyzedAtMillis)
    }

    @Test
    fun `SwotAnalysisRepository deduplicates NSE and BSE, serves cache, and auto-refreshes when financial data changes`() = runBlocking {
        val aiCalls = AtomicInteger(0)
        val fakeAi = object : StockSwotAiService {
            override suspend fun analyzeStockSwot(
                stock: IntradayStock,
                deepData: StockDeepFinancialData?,
                newsSummary: NewsSentimentSummary?,
                announcements: List<CorporateAnnouncement>,
                sourceReferences: List<String>,
                dataFingerprint: String,
                canonicalKey: String
            ): Result<StockSwotAnalysis> {
                val count = aiCalls.incrementAndGet()
                return Result.success(
                    sampleSwot(
                        canonicalKey = canonicalKey,
                        symbol = stock.metadata.symbol,
                        ticker = stock.metadata.ticker,
                        exchange = stock.metadata.exchange,
                        fingerprint = dataFingerprint,
                        summary = "Run #$count"
                    )
                )
            }
        }

        val repo = SwotAnalysisRepository(
            swotAiService = fakeAi,
            cacheStore = SwotCacheStore.inMemory(),
            clockMillis = { 1_763_560_000_000L }
        )

        val nseStock = sampleStock(symbol = "RELIANCE.NS", ticker = "RELIANCE", exchange = "NSE", fsScore = 82)
        val bseStock = sampleStock(symbol = "RELIANCE.BO", ticker = "RELIANCE", exchange = "BSE", fsScore = 82)
        val deepV1 = sampleDeepData(revTtmPct = 18.4)
        val deepV2 = sampleDeepData(revTtmPct = 26.9)

        // 1. First run on NSE generates fresh SWOT
        val first = repo.getOrGenerateSwot(nseStock, existingDeepData = deepV1, existingNews = NewsSentimentSummary()).getOrThrow()
        assertFalse(first.isFromCache)
        assertEquals(1, aiCalls.get())

        // 2. Request for BSE listing of the same company hits canonical cache — zero duplicate AI call
        val bseCached = repo.getOrGenerateSwot(bseStock, existingDeepData = deepV1, existingNews = NewsSentimentSummary()).getOrThrow()
        assertTrue(bseCached.isFromCache)
        assertEquals(1, aiCalls.get())
        assertEquals(first.analysis.canonicalKey, bseCached.analysis.canonicalKey)

        // 3. New financial data (different TTM revenue growth) changes fingerprint & triggers automatic refresh
        val autoRefreshed = repo.getOrGenerateSwot(nseStock, existingDeepData = deepV2, existingNews = NewsSentimentSummary()).getOrThrow()
        assertFalse(autoRefreshed.isFromCache)
        assertEquals(2, aiCalls.get())
        assertNotEquals(first.analysis.dataFingerprint, autoRefreshed.analysis.dataFingerprint)

        // 4. Explicit forceRefresh regenerates even when financial data is unchanged
        val manualRefresh = repo.getOrGenerateSwot(
            stock = nseStock,
            existingDeepData = deepV2,
            existingNews = NewsSentimentSummary(),
            forceRefresh = true
        ).getOrThrow()
        assertFalse(manualRefresh.isFromCache)
        assertEquals(3, aiCalls.get())
    }

    @Test
    fun `parseNseAnnouncementsJson extracts concise exchange announcements`() {
        val raw = """
            [
              {"desc": "Outcome of Board Meeting", "attchmntText": "Approved Q2 FY27 financial results and interim dividend.", "an_dt": "14-Nov-2026 17:40:00"},
              {"desc": "Press Release", "attchmntText": "New multi-year digital cloud deal signed.", "an_dt": "10-Nov-2026 09:15:00"}
            ]
        """.trimIndent()
        val parsed = StockEnrichmentRepository.parseNseAnnouncementsJson(raw)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].title.contains("Outcome of Board Meeting"))
        assertEquals("14-Nov-2026 17:40:00", parsed[0].dateText)
        assertEquals("NSE", parsed[0].exchange)
    }

    @Test
    fun `PortfolioHoldingCard exposes SWOT action and renders all 4 sections with refresh and sources`() {
        val stock = sampleStock(symbol = "TCS.NS", ticker = "TCS", exchange = "NSE")
        val swot = sampleSwot(canonicalKey = "TCS", symbol = "TCS.NS", ticker = "TCS", exchange = "NSE")
        var clickedRefresh = false
        var clickedGenerate = false

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PortfolioHoldingCard(
                        item = PortfolioHoldingUi(
                            holding = PortfolioHolding(symbol = "TCS.NS", quantity = 10.0, avgBuyPrice = 3800.0),
                            stock = stock,
                            swotState = SwotUiState.Success(analysis = swot, isFromCache = true)
                        ),
                        isWatchlisted = false,
                        onOpenChart = {},
                        onToggleWatchlist = {},
                        onEditPosition = {},
                        onRemove = {},
                        onAnalyzeAi = {},
                        onAnalyzeSwot = { _, force ->
                            if (force) clickedRefresh = true else clickedGenerate = true
                        }
                    )
                }
            }
        }

        // Tap SWOT button to reveal inline SWOT panel
        composeRule.onNodeWithTag("portfolio_swot_btn_TCS").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(clickedGenerate)

        composeRule.onNodeWithTag("portfolio_swot_panel_TCS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_swot_TCS_strengths").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_swot_TCS_weaknesses").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_swot_TCS_opportunities").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_swot_TCS_threats").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_swot_TCS_metadata").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cached").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("portfolio_swot_refresh_TCS").performScrollTo().performClick()
        assertTrue(clickedRefresh)
    }

    @Test
    fun `StockDetailScreen renders shared StockSwotAnalysisCard with all 4 SWOT sections and refresh action`() {
        val stock = sampleStock(symbol = "HDFCBANK.NS", ticker = "HDFCBANK", exchange = "NSE")
        val swot = sampleSwot(canonicalKey = "HDFCBANK", symbol = "HDFCBANK.NS", ticker = "HDFCBANK", exchange = "NSE")
        var refreshCalled = false

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                StockDetailScreen(
                    uiState = StockDetailUiState(
                        stock = stock,
                        deepFinancialData = sampleDeepData(),
                        isLoadingFinancials = false,
                        isLoadingNews = false,
                        swotState = SwotUiState.Success(analysis = swot, isFromCache = false)
                    ),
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
                    onToggleWatchlist = {},
                    onRefreshSwot = { refreshCalled = true }
                )
            }
        }

        composeRule.onNodeWithTag("stock_swot_analysis_card").performScrollTo().assertIsDisplayed()
        // Trendlyne-style 4 numbered boxes are visible immediately even when collapsed
        composeRule.onNodeWithTag("detail_swot_trendlyne_boxes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_count_s").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_count_w").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_count_o").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_count_t").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("detail_swot_four_grid").fetchSemanticsNodes().size)

        // Expand dropdown via header toggle to reveal 2x2 four-grid matrix
        composeRule.onNodeWithTag("swot_expand_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_swot_four_grid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_grid_row_top").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_grid_row_bottom").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_strengths").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_weaknesses").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_opportunities").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_threats").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_swot_metadata").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("swot_action_button").performScrollTo().performClick()
        assertTrue(refreshCalled)
    }

    @Test
    fun `SWOTAnalysisCard renders Trendlyne numbered boxes and expands into reusable 2x2 four-grid layout`() {
        val swot = sampleSwot(canonicalKey = "ICICIBANK", symbol = "ICICIBANK.NS", ticker = "ICICIBANK", exchange = "NSE")
        var generated = false

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SWOTAnalysisCard(
                        ticker = "ICICIBANK",
                        swotState = SwotUiState.Success(analysis = swot, isFromCache = false),
                        onGenerate = { generated = true },
                        onRefresh = { generated = true },
                        tagPrefix = "reusable_swot",
                        cardTestTag = "reusable_swot_card"
                    )
                }
            }
        }

        composeRule.onNodeWithTag("reusable_swot_card").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_trendlyne_boxes").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("reusable_swot_four_grid").fetchSemanticsNodes().size)

        // Clicking any numbered SWOT box expands the 2x2 four-grid matrix
        composeRule.onNodeWithTag("reusable_swot_count_s").performClick()
        composeRule.onNodeWithTag("reusable_swot_four_grid").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_grid_row_top").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_grid_row_bottom").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_strengths").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_weaknesses").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_opportunities").assertIsDisplayed()
        composeRule.onNodeWithTag("reusable_swot_threats").assertIsDisplayed()
        composeRule.onNodeWithText("Fresh").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("swot_action_button").performScrollTo().performClick()
        assertTrue(generated)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `SwotAnalysisViewModel generates structured SWOT, serves canonical cache, and handles errors cleanly`() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val aiCalls = AtomicInteger(0)
            var shouldFail = false
            val fakeAi = object : StockSwotAiService {
                override suspend fun analyzeStockSwot(
                    stock: IntradayStock,
                    deepData: StockDeepFinancialData?,
                    newsSummary: NewsSentimentSummary?,
                    announcements: List<CorporateAnnouncement>,
                    sourceReferences: List<String>,
                    dataFingerprint: String,
                    canonicalKey: String
                ): Result<StockSwotAnalysis> {
                    if (shouldFail) {
                        return Result.failure(IllegalStateException("Quota exhausted"))
                    }
                    val n = aiCalls.incrementAndGet()
                    return Result.success(
                        sampleSwot(
                            canonicalKey = canonicalKey,
                            symbol = stock.metadata.symbol,
                            ticker = stock.metadata.ticker,
                            exchange = stock.metadata.exchange,
                            fingerprint = dataFingerprint,
                            summary = "VM run #$n"
                        )
                    )
                }
            }
            val repo = SwotAnalysisRepository(
                swotAiService = fakeAi,
                cacheStore = SwotCacheStore.inMemory(),
                clockMillis = { 1_763_560_000_000L }
            )
            val viewModel = SwotAnalysisViewModel(swotRepository = repo)
            val nseStock = sampleStock(symbol = "SBIN.NS", ticker = "SBIN", exchange = "NSE")
            val bseStock = sampleStock(symbol = "SBIN.BO", ticker = "SBIN", exchange = "BSE")
            val deepData = sampleDeepData()

            viewModel.analyzeStock(nseStock, existingDeepData = deepData, existingNews = NewsSentimentSummary())
            waitUntil(timeoutMs = 15_000L) { viewModel.uiState.value.stateFor("SBIN.NS") is SwotUiState.Success }
            val firstState = viewModel.uiState.value.stateFor("SBIN.NS") as SwotUiState.Success
            assertFalse(firstState.isFromCache)
            assertEquals(1, aiCalls.get())

            // BSE equivalent reuses canonical cache
            viewModel.analyzeStock(bseStock, existingDeepData = deepData, existingNews = NewsSentimentSummary())
            waitUntil(timeoutMs = 15_000L) {
                val s = viewModel.uiState.value.stateFor("SBIN.BO")
                s is SwotUiState.Success && s.isFromCache
            }
            assertEquals(1, aiCalls.get())

            // Error on refresh preserves previously cached analysis
            shouldFail = true
            viewModel.refreshStock(nseStock, existingDeepData = deepData, existingNews = NewsSentimentSummary())
            waitUntil(timeoutMs = 15_000L) { viewModel.uiState.value.stateFor("SBIN.NS") is SwotUiState.Error }
            val errState = viewModel.uiState.value.stateFor("SBIN.NS") as SwotUiState.Error
            assertTrue(errState.message.contains("Quota exhausted"))
            assertEquals("SBIN", errState.cachedAnalysis?.canonicalKey)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!predicate() && (System.currentTimeMillis() - start) < timeoutMs) {
            delay(25L)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private fun sampleStock(
        symbol: String,
        ticker: String = symbol.substringBefore('.'),
        exchange: String = "NSE",
        fsScore: Int = 80
    ): IntradayStock {
        val fm = FundamentalMetrics(
            qoqGrowthPct = 6.2,
            qoqYoyGrowthPct = 14.8,
            ttmGrowthPct = 18.4,
            yoyGrowthPct = 15.2,
            peRatio = 26.4,
            roePct = 24.5,
            operatingMarginPct = 21.8,
            netMarginPct = 16.4,
            debtToEquity = 0.08
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = ticker,
                companyName = "$ticker India Limited",
                sector = "IT Services",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 500_000L,
                fundamentals = fm,
                exchange = exchange
            ),
            lastPrice = 1520.0,
            previousClose = 1495.0,
            openPrice = 1500.0,
            dayHigh = 1532.0,
            dayLow = 1492.0,
            week52High = 1650.0,
            week52Low = 1210.0,
            volume = 4_200_000L,
            weekAvgVolume = 3_100_000L,
            volumeVsWeekAvgPercent = 35.5,
            downFrom52WHighPercent = 7.9,
            upFrom52WLowPercent = 25.6,
            change = 25.0,
            changePercent = 1.67,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 58.5,
                macdLine = 4.2,
                macdSignal = 2.8,
                macdHistogram = 1.4,
                isMacdBullish = true,
                vwap = 1510.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.35,
                pivots = PivotLevels(1505.0, 1525.0, 1545.0, 1490.0, 1475.0),
                primarySignal = IntradaySignal.VWAP_BREAKOUT,
                technicalScore = 76,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fm,
                fundamentalScore = fsScore,
                fundamentalRating = ScoreRating.STRONG_BUY
            ),
            lastUpdatedMillis = 1_763_560_000_000L
        )
    }

    private fun sampleDeepData(revTtmPct: Double = 18.4): StockDeepFinancialData = StockDeepFinancialData(
        pnlGrowthRows = listOf(
            PnlGrowthRow("Revenue", 4.5, 14.2, revTtmPct, 15.1, 13.8),
            PnlGrowthRow("Operating Profit", 5.1, 15.0, 17.6, 14.9, 13.2),
            PnlGrowthRow("PAT", 6.2, 16.4, 19.1, 16.0, 14.5),
            PnlGrowthRow("Diluted EPS", 6.0, 16.1, 18.8, 15.7, 14.1)
        ),
        metrics = OtherFinancialMetrics(
            opmPct = 21.8,
            ebitdaCr = 42_000.0,
            peRatio = 26.4,
            pbRatio = 7.2,
            roePct = 24.5,
            rocePct = 28.4,
            debtToEquity = 0.08,
            epsTtm = 57.5
        ),
        shareholding = ShareholdingPatternData(
            latestQuarterLabel = "Sep 2026",
            previousQuarterLabel = "Jun 2026",
            sourceLabel = "NSE India Shareholding",
            rows = listOf(
                ShareholdingRow("Promoter", 71.8, 71.8, 0.0),
                ShareholdingRow("FII", 12.6, 12.2, 0.4),
                ShareholdingRow("DII", 10.4, 10.5, -0.1),
                ShareholdingRow("Public", 5.2, 5.5, -0.3)
            )
        ),
        sourceNote = "TradingView India • Yahoo Fundamentals • NSE Shareholding",
        fetchedAtMillis = 1_763_560_000_000L
    )

    private fun sampleSwot(
        canonicalKey: String,
        symbol: String,
        ticker: String,
        exchange: String,
        fingerprint: String = "fp_default",
        summary: String = "Strong return profile with manageable competitive risks."
    ): StockSwotAnalysis = StockSwotAnalysis(
        canonicalKey = canonicalKey,
        symbol = symbol,
        ticker = ticker,
        companyName = "$ticker India Limited",
        exchange = exchange,
        overallStance = "Favorable",
        executiveSummary = summary,
        strengths = listOf(
            SwotFinding("High Return Ratios", "ROE of 24.5% and ROCE of 28.4% with low leverage.", "ROE 24.5%")
        ),
        weaknesses = listOf(
            SwotFinding("Rich P/B Multiple", "Trades at 7.2x book value leaving less margin of safety.", "P/B 7.2x")
        ),
        opportunities = listOf(
            SwotFinding("Steady Earnings Compounding", "TTM PAT grew 19.1% alongside FII stake increase (+0.40 pp).", "PAT +19.1%")
        ),
        threats = listOf(
            SwotFinding("Margin Competition", "Sustaining 21.8% OPM requires tight execution amid peers.", "OPM 21.8%")
        ),
        sourceReferences = listOf(
            "TradingView India Fundamentals",
            "Yahoo Quarterly & Annual Statements",
            "NSE Shareholding Filings",
            "Google Gemini AI (Free Tier)"
        ),
        dataLimitationsNote = "NSE corporate announcements unavailable for this snapshot.",
        dataFingerprint = fingerprint,
        analyzedAtMillis = 1_763_560_000_000L
    )
}
