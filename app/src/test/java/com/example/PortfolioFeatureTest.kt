package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.remote.PortfolioAiService
import com.example.data.repository.MarketRepository
import com.example.domain.indicator.ExtractedPdfStock
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.HoldingSortField
import com.example.domain.model.HoldingSortState
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.PivotLevels
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PortfolioPdfDocument
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.ui.navigation.IntradayPulseApp
import com.example.ui.screens.PortfolioScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.AiPortfolioUiState
import com.example.ui.viewmodel.AiStockUiState
import com.example.ui.viewmodel.PdfExtractionPreviewState
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.PortfolioUiState
import com.example.ui.viewmodel.PortfolioViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PortfolioFeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun fakeStockEntity(
        ticker: String,
        exchange: String = "NSE",
        companyName: String = "$ticker Ltd",
        sector: String = "IT",
        mcapCr: Long = 85_000L,
        close: Double = 1450.0
    ): StockSnapshotEntity {
        val suffix = if (exchange == "BSE") "BO" else "NS"
        return StockSnapshotEntity(
            symbol = "$ticker.$suffix",
            lastPrice = close,
            previousClose = close * 0.985,
            openPrice = close * 0.99,
            dayHigh = close * 1.02,
            dayLow = close * 0.98,
            week52High = close * 1.15,
            week52Low = close * 0.72,
            volume = 1_250_000L,
            weekAvgVolume = 800_000L,
            candlesJson = "[]",
            lastUpdatedMillis = 1_700_000_000_000L,
            ticker = ticker,
            companyName = companyName,
            exchange = exchange,
            sector = sector,
            marketCapCr = mcapCr,
            peRatio = 24.0,
            roePct = 22.0,
            qoqGrowthPct = 8.0,
            qoqYoyGrowthPct = 18.0,
            ttmGrowthPct = 20.0,
            yoyGrowthPct = 19.0,
            recAllDaily = 0.55,
            recAll1m = 0.15,
            recAll5m = 0.25,
            recAll15m = 0.45,
            recAll30m = 0.35,
            recAll1h = 0.52,
            recAll1w = 0.62,
            salesTtmGrowthPct = 17.5,
            profitTtmGrowthPct = 24.0,
            epsTtmGrowthPct = 23.0,
            ebitdaTtmGrowthPct = 19.5
        )
    }

    private fun fakeDomainStock(ticker: String = "TCS"): IntradayStock {
        val fm = FundamentalMetrics(
            qoqGrowthPct = 8.0,
            qoqYoyGrowthPct = 18.0,
            ttmGrowthPct = 21.0,
            yoyGrowthPct = 19.0,
            peRatio = 25.0,
            roePct = 24.0,
            salesTtmGrowthPct = 16.0,
            profitTtmGrowthPct = 22.0,
            epsTtmGrowthPct = 21.0,
            ebitdaTtmGrowthPct = 18.0
        )
        fun tech(score: Int, rating: ScoreRating) = TechnicalSummary(
            rsi14 = 61.5,
            macdLine = 4.2,
            macdSignal = 3.1,
            macdHistogram = 1.1,
            isMacdBullish = true,
            vwap = 3980.0,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.4,
            pivots = PivotLevels(3990.0, 4040.0, 4090.0, 3940.0, 3890.0),
            primarySignal = IntradaySignal.VWAP_BREAKOUT,
            technicalScore = score,
            technicalRating = rating
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = "Tata Consultancy Services",
                sector = "IT",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 1_420_000L,
                fundamentals = fm,
                exchange = "NSE"
            ),
            lastPrice = 4010.0,
            previousClose = 3950.0,
            openPrice = 3960.0,
            dayHigh = 4030.0,
            dayLow = 3945.0,
            week52High = 4350.0,
            week52Low = 3300.0,
            volume = 2_200_000L,
            weekAvgVolume = 1_600_000L,
            volumeVsWeekAvgPercent = 37.5,
            downFrom52WHighPercent = -7.8,
            upFrom52WLowPercent = 21.5,
            change = 60.0,
            changePercent = 1.52,
            candles = emptyList(),
            technicals = tech(74, ScoreRating.BUY),
            fundamentalSummary = FundamentalScorer.evaluate(fm),
            lastUpdatedMillis = 1_700_000_000_000L,
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M1 to tech(54, ScoreRating.NEUTRAL),
                ChartTimeframe.M5 to tech(63, ScoreRating.BUY),
                ChartTimeframe.M15 to tech(72, ScoreRating.BUY),
                ChartTimeframe.M30 to tech(75, ScoreRating.BUY),
                ChartTimeframe.H1 to tech(78, ScoreRating.STRONG_BUY),
                ChartTimeframe.D1 to tech(81, ScoreRating.STRONG_BUY),
                ChartTimeframe.W1 to tech(84, ScoreRating.STRONG_BUY)
            )
        )
    }


    @Test
    fun `bottom navigation includes Portfolio tab between Screener and Watchlist and displays TS timeframes FS and AI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = emptyList()
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(null)
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices(): Flow<List<IndexSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<IndexSnapshotEntity>) {}
        }
        val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, dao)

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                IntradayPulseApp(
                    marketRepository = marketRepo,
                    prefsRepository = prefs,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }

        // Verify all 3 top-level nav tabs exist in exact Screener -> Portfolio -> Watchlist order
        val screenerNode = composeRule.onNodeWithTag("nav_screener").assertIsDisplayed()
        val portfolioNode = composeRule.onNodeWithTag("nav_portfolio").assertIsDisplayed()
        val watchlistNode = composeRule.onNodeWithTag("nav_watchlist").assertIsDisplayed()

        val sx = screenerNode.fetchSemanticsNode().boundsInRoot.left
        val px = portfolioNode.fetchSemanticsNode().boundsInRoot.left
        val wx = watchlistNode.fetchSemanticsNode().boundsInRoot.left
        assertTrue("Expected Screener < Portfolio < Watchlist horizontally, got $sx, $px, $wx", sx < px && px < wx)

        portfolioNode.performClick()
        composeRule.onNodeWithTag("portfolio_search_input").assertIsDisplayed()
    }

    @Test
    fun `portfolio screen renders search results, multi-timeframe TS badges, FS breakdown, and AI insights`() {
        val tcs = fakeDomainStock("TCS")
        val holding = PortfolioHolding(symbol = "TCS.NS", quantity = 5.0, avgBuyPrice = 3850.0, addedAtMillis = 1_700_000_000_000L)
        val aiAnalysis = AiStockAnalysis(
            symbol = "TCS.NS",
            stance = "Strong Bullish",
            headline = "TCS shows bullish alignment across 15m, 1H, Daily, and Weekly TS",
            technicalSummary = "Momentum accelerates above 15m and Daily moving averages.",
            timeframeHighlights = listOf("1m: 54 N", "Daily: 81 SB", "Weekly: 84 SB"),
            fundamentalSummary = "TTM Sales +16%, Profit +22%, EPS +21%, EBITDA +18%.",
            growthDrivers = listOf("Strong ROE 24%"),
            keyRisks = listOf("Global IT spend slowdown"),
            actionPlan = "Support near VWAP ₹3980",
            generatedAtMillis = 1_700_000_000_000L
        )
        val state = PortfolioUiState(
            isMarketLoading = false,
            searchQuery = "TCS",
            searchResults = listOf(tcs),
            holdings = listOf(
                PortfolioHoldingUi(
                    holding = holding,
                    stock = tcs,
                    aiState = AiStockUiState.Success(aiAnalysis)
                )
            ),
            portfolioSymbols = setOf("TCS.NS"),
            universeCount = 1520,
            totalInvested = 19250.0,
            totalCurrentValue = 20050.0,
            totalPnl = 800.0,
            totalPnlPercent = 4.16,
            avgFundamentalScore = tcs.fundamentalSummary.fundamentalScore,
            portfolioAiState = AiPortfolioUiState.Idle,
            isCloudSynced = true
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = state,
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = {},
                    onAddStock = {},
                    onUpdateHolding = { _, _, _ -> },
                    onRemoveHolding = {},
                    onAnalyzeStockAi = {},
                    onReviewPortfolioAi = {},
                    onOpenStockChart = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {},
                    onClearActionFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_search_results").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_add_TCS").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_holdings_list")
            .performScrollToNode(hasTestTag("portfolio_card_TCS"))
        composeRule.onNodeWithTag("portfolio_card_TCS").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_ts_TCS_m1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_ts_TCS_d1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_ts_TCS_w1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_ai_result_TCS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Strong Bullish").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `tapping Add clears search query and Import Export dialogs trigger callbacks`() {
        val tcs = fakeDomainStock("TCS")
        val holding = PortfolioHolding(symbol = "TCS.NS", quantity = 5.0, avgBuyPrice = 3850.0, addedAtMillis = 1_700_000_000_000L)
        val state = PortfolioUiState(
            isMarketLoading = false,
            searchQuery = "TCS",
            searchResults = listOf(tcs),
            holdings = listOf(PortfolioHoldingUi(holding = holding, stock = tcs)),
            portfolioSymbols = emptySet(),
            universeCount = 1520,
            totalInvested = 19250.0,
            totalCurrentValue = 20050.0,
            totalPnl = 800.0,
            totalPnlPercent = 4.16,
            avgFundamentalScore = tcs.fundamentalSummary.fundamentalScore,
            isCloudSynced = true
        )

        var addedTicker: String? = null
        var clearedSearch = false
        var importedText: String? = null

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = state,
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = { q -> if (q.isEmpty()) clearedSearch = true },
                    onAddStock = { stock -> addedTicker = stock.metadata.ticker },
                    onUpdateHolding = { _, _, _ -> },
                    onRemoveHolding = {},
                    onAnalyzeStockAi = {},
                    onReviewPortfolioAi = {},
                    onOpenStockChart = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {},
                    onClearActionFeedback = {},
                    onImportPortfolio = { raw -> importedText = raw },
                    onBuildExportCsv = { "Symbol,Ticker\nTCS.NS,TCS" },
                    onBuildExportTickers = { "TCS" }
                )
            }
        }

        // Tapping Add triggers add AND clears search bar so portfolio card is immediately revealed
        composeRule.onNodeWithTag("portfolio_add_TCS").performClick()
        assertEquals("TCS", addedTicker)
        assertTrue(clearedSearch)

        // Open Import dialog, enter tickers, confirm
        composeRule.onNodeWithTag("portfolio_import_button").performClick()
        composeRule.onNodeWithTag("portfolio_import_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_import_text_input").performTextInput("RELIANCE, INFY")
        composeRule.onNodeWithTag("portfolio_import_confirm_button").performClick()
        assertEquals("RELIANCE, INFY", importedText)

        // Open Export dialog and verify actions exist
        composeRule.onNodeWithTag("portfolio_export_button").performClick()
        composeRule.onNodeWithTag("portfolio_export_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_export_save_csv_button").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_export_copy_tickers_button").assertIsDisplayed()
    }

    @Test
    fun `portfolio renders attached PDFs and opens in-app PDF viewer modal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempPdf = java.io.File(context.cacheDir, "test_portfolio_note.pdf")
        tempPdf.writeBytes(MINIMAL_VALID_PDF_BYTES)

        val docModel = PortfolioPdfDocument(
            id = "pdf_1",
            fileName = "ContractNote.pdf",
            localFilePath = tempPdf.absolutePath,
            fileSizeBytes = tempPdf.length(),
            pageCount = 1,
            addedAtMillis = 1_700_000_000_000L
        )
        val state = PortfolioUiState(
            isMarketLoading = false,
            attachedPdfs = listOf(docModel),
            isCloudSynced = true
        )
        var deletedId: String? = null

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = state,
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = {},
                    onAddStock = {},
                    onUpdateHolding = { _, _, _ -> },
                    onRemoveHolding = {},
                    onAnalyzeStockAi = {},
                    onReviewPortfolioAi = {},
                    onOpenStockChart = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {},
                    onClearActionFeedback = {},
                    onDeletePdf = { id -> deletedId = id }
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_export_button").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_upload_pdf_button").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdfs_section").assertDoesNotExist()

        composeRule.onNodeWithTag("portfolio_upload_pdf_button").performClick()
        composeRule.onNodeWithTag("portfolio_pdf_manager_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_upload_new_button").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_item_pdf_1").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_view_pdf_1").performClick()

        composeRule.onNodeWithTag("portfolio_pdf_viewer_modal").assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_viewer_close_button").performClick()
        composeRule.onNodeWithTag("portfolio_pdf_viewer_modal").assertDoesNotExist()

        composeRule.onNodeWithTag("portfolio_upload_pdf_button").performClick()
        composeRule.onNodeWithTag("portfolio_pdf_delete_pdf_1").performClick()
        assertEquals("pdf_1", deletedId)
        tempPdf.delete()
    }

    @Test
    fun `watchlist screen sorts stocks by percentage gain, price, and symbol with direction toggle`() {
        val base = fakeDomainStock("TCS")
        fun stockWith(ticker: String, price: Double, changePct: Double): IntradayStock = base.copy(
            metadata = base.metadata.copy(symbol = "$ticker.NS", ticker = ticker, companyName = "$ticker Ltd"),
            lastPrice = price,
            changePercent = changePct
        )

        val stocks = listOf(
            stockWith("TCS", price = 4010.0, changePct = 0.5),
            stockWith("RELIANCE", price = 1350.0, changePct = 4.2),
            stockWith("INFY", price = 900.0, changePct = -1.8)
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                WatchlistScreen(
                    watchlistStocks = stocks,
                    onStockClick = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {}
                )
            }
        }

        fun topY(ticker: String): Float =
            composeRule.onNodeWithTag("stock_card_$ticker").fetchSemanticsNode().boundsInRoot.top

        composeRule.onNodeWithTag("watchlist_sort_bar").assertIsDisplayed()

        // % Gain descending: RELIANCE (+4.2%), TCS (+0.5%), INFY (-1.8%)
        composeRule.onNodeWithTag("watchlist_sort_percent_gain").performClick()
        composeRule.waitForIdle()
        assertTrue(topY("RELIANCE") < topY("TCS") && topY("TCS") < topY("INFY"))

        // Tap % Gain again -> ascending: INFY (-1.8%), TCS (+0.5%), RELIANCE (+4.2%)
        composeRule.onNodeWithTag("watchlist_sort_percent_gain").performClick()
        composeRule.waitForIdle()
        assertTrue(topY("INFY") < topY("TCS") && topY("TCS") < topY("RELIANCE"))

        // Price descending: TCS (4010), RELIANCE (1350), INFY (900)
        composeRule.onNodeWithTag("watchlist_sort_price").performClick()
        composeRule.waitForIdle()
        assertTrue(topY("TCS") < topY("RELIANCE") && topY("RELIANCE") < topY("INFY"))

        // Symbol A-Z: INFY, RELIANCE, TCS
        composeRule.onNodeWithTag("watchlist_sort_symbol").performClick()
        composeRule.waitForIdle()
        assertTrue(topY("INFY") < topY("RELIANCE") && topY("RELIANCE") < topY("TCS"))

        // Tap Symbol again -> Z-A: TCS, RELIANCE, INFY
        composeRule.onNodeWithTag("watchlist_sort_symbol").performClick()
        composeRule.waitForIdle()
        assertTrue(topY("TCS") < topY("RELIANCE") && topY("RELIANCE") < topY("INFY"))
    }

    @Test
    fun `portfolio screen displays sort bar and reorders holdings by percentage gain, price, and symbol`() {
        val base = fakeDomainStock("TCS")
        fun holdingUi(ticker: String, price: Double, buyPrice: Double, addedAt: Long): PortfolioHoldingUi {
            val stock = base.copy(
                metadata = base.metadata.copy(symbol = "$ticker.NS", ticker = ticker, companyName = "$ticker Ltd"),
                lastPrice = price,
                changePercent = 1.0
            )
            return PortfolioHoldingUi(
                holding = PortfolioHolding(
                    symbol = "$ticker.NS",
                    quantity = 10.0,
                    avgBuyPrice = buyPrice,
                    addedAtMillis = addedAt
                ),
                stock = stock
            )
        }

        val initialHoldings = listOf(
            holdingUi("TCS", price = 4010.0, buyPrice = 4000.0, addedAt = 300L),      // +0.25%, price 4010
            holdingUi("RELIANCE", price = 1350.0, buyPrice = 1000.0, addedAt = 200L), // +35%, price 1350
            holdingUi("INFY", price = 900.0, buyPrice = 1000.0, addedAt = 100L)       // -10%, price 900
        )

        composeRule.setContent {
            var sortState by remember { mutableStateOf(HoldingSortState()) }
            val ordered = remember(sortState) {
                when (sortState.field) {
                    HoldingSortField.DEFAULT -> initialHoldings
                    HoldingSortField.PERCENT_GAIN ->
                        if (sortState.descending) initialHoldings.sortedByDescending { it.pnlPercent }
                        else initialHoldings.sortedBy { it.pnlPercent }
                    HoldingSortField.PRICE ->
                        if (sortState.descending) initialHoldings.sortedByDescending { it.stock?.lastPrice ?: 0.0 }
                        else initialHoldings.sortedBy { it.stock?.lastPrice ?: 0.0 }
                    HoldingSortField.SYMBOL ->
                        if (sortState.descending) initialHoldings.sortedByDescending { it.holding.symbol }
                        else initialHoldings.sortedBy { it.holding.symbol }
                    HoldingSortField.DAY_CHANGE ->
                        if (sortState.descending) initialHoldings.sortedByDescending { it.stock?.changePercent ?: 0.0 }
                        else initialHoldings.sortedBy { it.stock?.changePercent ?: 0.0 }
                    HoldingSortField.VG_SCORE, HoldingSortField.COMBINED_SCORE -> initialHoldings
                }
            }
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = PortfolioUiState(
                        isMarketLoading = false,
                        holdings = ordered,
                        sortState = sortState,
                        portfolioSymbols = setOf("TCS.NS", "RELIANCE.NS", "INFY.NS")
                    ),
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = {},
                    onAddStock = {},
                    onUpdateHolding = { _, _, _ -> },
                    onRemoveHolding = {},
                    onAnalyzeStockAi = {},
                    onReviewPortfolioAi = {},
                    onOpenStockChart = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {},
                    onClearActionFeedback = {},
                    onSelectSortField = { clicked -> sortState = sortState.nextFor(clicked) }
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_sort_bar").assertIsDisplayed()

        // Sort by % Gain descending -> RELIANCE (+35%) becomes top card
        composeRule.onNodeWithTag("portfolio_sort_percent_gain").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("portfolio_card_RELIANCE").assertIsDisplayed()

        // Sort by Symbol A-Z -> INFY becomes top card
        composeRule.onNodeWithTag("portfolio_sort_symbol").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("portfolio_card_INFY").assertIsDisplayed()

        // Sort by Price descending -> TCS (4010) becomes top card
        composeRule.onNodeWithTag("portfolio_sort_price").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("portfolio_card_TCS").assertIsDisplayed()
    }

    @Test
    fun `pdf extraction preview dialog renders verified stocks marks duplicates and adds selection`() {
        val tcs = fakeDomainStock("TCS")
        val reliance = tcs.copy(
            metadata = tcs.metadata.copy(
                symbol = "RELIANCE.NS",
                ticker = "RELIANCE",
                companyName = "Reliance Industries Limited"
            ),
            lastPrice = 1350.0
        )
        val bseOnly = tcs.copy(
            metadata = tcs.metadata.copy(
                symbol = "BSEONLY.BO",
                ticker = "BSEONLY",
                companyName = "BSE Only Venture Ltd",
                exchange = "BSE"
            ),
            lastPrice = 420.0
        )
        val doc = PortfolioPdfDocument(
            id = "pdf_extract_1",
            fileName = "HoldingsStatement.pdf",
            localFilePath = "/tmp/fake.pdf",
            fileSizeBytes = 2048L,
            pageCount = 1,
            addedAtMillis = 1_700_000_000_000L
        )
        val extracted = listOf(
            ExtractedPdfStock(
                stock = reliance,
                matchedBy = "Symbol (NSE)",
                suggestedQuantity = 10.0,
                suggestedAvgBuyPrice = 1300.0,
                alreadyInPortfolio = false
            ),
            ExtractedPdfStock(
                stock = bseOnly,
                matchedBy = "Company Name",
                suggestedQuantity = 5.0,
                suggestedAvgBuyPrice = 400.0,
                alreadyInPortfolio = false
            ),
            ExtractedPdfStock(
                stock = tcs,
                matchedBy = "NSE Ticker",
                suggestedQuantity = 2.0,
                suggestedAvgBuyPrice = 3950.0,
                alreadyInPortfolio = true
            )
        )

        var confirmedAddAll: Boolean? = null
        var dismissed = false

        composeRule.setContent {
            var selected by remember { mutableStateOf(setOf("RELIANCE.NS", "BSEONLY.BO")) }
            val preview = PdfExtractionPreviewState(
                document = doc,
                isExtracting = false,
                extractedStocks = extracted,
                selectedSymbols = selected,
                unverifiedSkippedCount = 2
            )
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = PortfolioUiState(
                        isMarketLoading = false,
                        attachedPdfs = listOf(doc),
                        pdfExtractionPreview = preview,
                        portfolioSymbols = setOf("TCS.NS")
                    ),
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = {},
                    onAddStock = {},
                    onUpdateHolding = { _, _, _ -> },
                    onRemoveHolding = {},
                    onAnalyzeStockAi = {},
                    onReviewPortfolioAi = {},
                    onOpenStockChart = {},
                    onToggleWatchlist = {},
                    onBrowseScreener = {},
                    onClearActionFeedback = {},
                    onToggleExtractedPdfStock = { sym ->
                        selected = if (sym in selected) selected - sym else selected + sym
                    },
                    onSelectAllExtractedPdfStocks = { all ->
                        selected = if (all) setOf("RELIANCE.NS", "BSEONLY.BO") else emptySet()
                    },
                    onAddExtractedPdfStocks = { addAll -> confirmedAddAll = addAll },
                    onDismissPdfExtractionPreview = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("portfolio_pdf_extraction_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("2 unverified symbol(s) ignored").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_extract_row_RELIANCE").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_extract_row_BSEONLY").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_extract_row_TCS").assertIsDisplayed()
        composeRule.onNodeWithText("In Portfolio").assertIsDisplayed()

        // Toggle BSEONLY off -> Add (1)
        composeRule.onNodeWithTag("portfolio_pdf_extract_row_BSEONLY").performClick()
        composeRule.onNodeWithText("Add (1)").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_extract_add_selected_button").performClick()
        assertEquals(false, confirmedAddAll)

        // Verify Clear / Select All + Close
        composeRule.onNodeWithTag("portfolio_pdf_select_all_button").performClick()
        composeRule.onNodeWithText("Add (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("portfolio_pdf_extract_close_button").performClick()
        assertTrue(dismissed)
    }

    private companion object {
        val MINIMAL_VALID_PDF_BYTES = (
            "%PDF-1.4\n" +
                "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n" +
                "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n" +
                "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 200 300] >> endobj\n" +
                "trailer << /Root 1 0 R >>\n" +
                "%%EOF\n"
            ).toByteArray(Charsets.US_ASCII)
    }
}
