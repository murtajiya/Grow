package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.ui.screens.PortfolioScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.PortfolioUiState
import com.example.ui.viewmodel.PortfolioViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PortfolioSearchInputFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val universe = listOf(
        sampleStock("RELIANCE.NS", "RELIANCE", "Reliance Industries Ltd", 2940.0, 1_900_000L),
        sampleStock("TCS.NS", "TCS", "Tata Consultancy Services Ltd", 4120.0, 1_500_000L),
        sampleStock("INFY.NS", "INFY", "Infosys Ltd", 1840.0, 760_000L),
        sampleStock("HDFCBANK.NS", "HDFCBANK", "HDFC Bank Ltd", 1680.0, 1_280_000L)
    )

    @Test
    fun `rapid typing with delayed async state emissions preserves every character, supports editing and deleting, and selects suggestion to add`() {
        var uiState by mutableStateOf(
            PortfolioUiState(
                isMarketLoading = false,
                searchQuery = "",
                searchResults = emptyList(),
                universeCount = universe.size
            )
        )
        val dispatchedQueries = mutableListOf<String>()
        var addedStock: IntradayStock? = null

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                PortfolioScreen(
                    uiState = uiState,
                    watchlistSymbols = emptySet(),
                    onSearchQueryChange = { q -> dispatchedQueries.add(q) },
                    onAddStock = { stock -> addedStock = stock },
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

        val input = composeRule.onNodeWithTag("portfolio_search_input")
        input.assertIsDisplayed()

        // Simulate rapid character-by-character typing BEFORE async ViewModel emits
        input.performClick()
        input.performTextInput("R")
        input.performTextInput("E")
        input.performTextInput("L")
        input.performTextInput("I")
        composeRule.waitForIdle()

        // Stale delayed emission ("R") arrives from async ViewModel — MUST NOT overwrite "RELI"
        composeRule.runOnUiThread {
            uiState = uiState.copy(
                searchQuery = "R",
                searchResults = PortfolioViewModel.filterUniverseForSearch(universe, "R")
            )
        }
        composeRule.waitForIdle()
        input.assertTextContains("RELI")

        // Latest ViewModel emission catches up
        composeRule.runOnUiThread {
            uiState = uiState.copy(
                searchQuery = "RELI",
                searchResults = PortfolioViewModel.filterUniverseForSearch(universe, "RELI")
            )
        }
        composeRule.waitForIdle()
        input.assertTextContains("RELI")
        composeRule.onNodeWithTag("portfolio_suggestion_RELIANCE").assertIsDisplayed()

        // Edit & delete text to search by company name
        input.performTextReplacement("Tata Consultancy")
        composeRule.runOnUiThread {
            uiState = uiState.copy(
                searchQuery = "Tata Consultancy",
                searchResults = PortfolioViewModel.filterUniverseForSearch(universe, "Tata Consultancy")
            )
        }
        composeRule.waitForIdle()
        input.assertTextContains("Tata Consultancy")
        composeRule.onNodeWithTag("portfolio_suggestion_TCS").assertIsDisplayed()

        // Selecting suggestion row adds TCS to portfolio and clears search input
        composeRule.onNodeWithTag("portfolio_suggestion_TCS").performClick()
        composeRule.waitForIdle()
        assertEquals("TCS.NS", addedStock?.metadata?.symbol)
        assertEquals("", dispatchedQueries.last())

        // Type again, then clear with Clear (X) button
        input.performTextInput("INFY")
        composeRule.waitForIdle()
        input.assertTextContains("INFY")
        composeRule.onNodeWithTag("portfolio_search_clear").performClick()
        composeRule.waitForIdle()
        assertEquals("", dispatchedQueries.last())
    }

    @Test
    fun `watchlist add symbol dialog captures typing, editing, deleting and toggles selected stock`() {
        var toggledSymbol: String? = null

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                WatchlistScreen(
                    watchlistStocks = emptyList(),
                    onStockClick = {},
                    onToggleWatchlist = { sym -> toggledSymbol = sym },
                    onBrowseScreener = {},
                    allStocks = universe,
                    watchlistSymbols = emptySet()
                )
            }
        }

        composeRule.onNodeWithTag("watchlist_add_symbol_button").performClick()
        val searchInput = composeRule.onNodeWithTag("watchlist_symbol_search_input")
        searchInput.assertIsDisplayed()

        searchInput.performTextInput("HDFC")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("watchlist_picker_row_HDFCBANK").assertIsDisplayed()

        searchInput.performTextClearance()
        searchInput.performTextInput("Infosys")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("watchlist_picker_row_INFY").assertIsDisplayed()
        composeRule.onNodeWithTag("watchlist_picker_row_INFY").performClick()

        assertEquals("INFY.NS", toggledSymbol)
    }

    private fun sampleStock(
        symbol: String,
        ticker: String,
        companyName: String,
        price: Double,
        marketCapCr: Long
    ): IntradayStock {
        val metrics = FundamentalMetrics(
            qoqGrowthPct = 8.0,
            qoqYoyGrowthPct = 12.0,
            ttmGrowthPct = 15.0,
            yoyGrowthPct = 14.0,
            peRatio = 25.0,
            roePct = 20.0,
            debtToEquity = 0.1,
            operatingMarginPct = 20.0,
            netMarginPct = 15.0
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = ticker,
                companyName = companyName,
                sector = "Services",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = marketCapCr,
                fundamentals = metrics,
                exchange = "NSE"
            ),
            lastPrice = price,
            previousClose = price * 0.99,
            openPrice = price * 0.995,
            dayHigh = price * 1.01,
            dayLow = price * 0.985,
            week52High = price * 1.15,
            week52Low = price * 0.75,
            volume = 1_000_000L,
            weekAvgVolume = 800_000L,
            volumeVsWeekAvgPercent = 25.0,
            downFrom52WHighPercent = 13.0,
            upFrom52WLowPercent = 33.3,
            change = price * 0.01,
            changePercent = 1.0,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 60.0,
                macdLine = 1.0,
                macdSignal = 0.7,
                macdHistogram = 0.3,
                isMacdBullish = true,
                vwap = price * 0.995,
                vwapSeries = listOf(price * 0.995),
                ema20Series = listOf(price * 0.99),
                ema50Series = listOf(price * 0.96),
                volumeRatio = 1.25,
                pivots = PivotLevels(price, price * 1.02, price * 1.04, price * 0.98, price * 0.96),
                primarySignal = IntradaySignal.VWAP_BREAKOUT,
                technicalScore = 72,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 78,
                fundamentalRating = ScoreRating.STRONG_BUY
            ),
            lastUpdatedMillis = 1_764_220_000_000L
        )
    }
}
