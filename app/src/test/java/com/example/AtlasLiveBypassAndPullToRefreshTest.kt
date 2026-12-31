package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.Dashboard
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.network.ChartinkProNetworkClient
import com.example.ui.components.Formatters
import com.example.ui.components.NativeChartinkEngineView
import com.example.ui.screens.PortfolioScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.PortfolioUiState
import com.example.ui.viewmodel.ScreenerUiState
import com.example.ui.viewmodel.StockDetailUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AtlasLiveBypassAndPullToRefreshTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun chartinkDirectScanCircuitBreakerShortCircuitsImmediatelyWhenBlocked() = runBlocking {
    val client = ChartinkProNetworkClient()
    assertTrue(client.isChartinkDirectScanAvailable())

    client.markChartinkDirectScanBlocked(durationMs = 60_000L)
    assertFalse(client.isChartinkDirectScanAvailable())

    val start = System.currentTimeMillis()
    val scanResult = client.executeLiveScan("( {cash} ( latest close > 0 ) )")
    val elapsedMs = System.currentTimeMillis() - start

    assertNull(scanResult)
    assertTrue("Circuit breaker must return immediately without stalling (took ${elapsedMs}ms)", elapsedMs < 1_000L)

    client.resetChartinkDirectScanCircuitBreaker()
    assertTrue(client.isChartinkDirectScanAvailable())
  }

  @Test
  fun formatLastUpdatedHandlesZeroAndValidTimestamps() {
    assertEquals("", Formatters.formatLastUpdated(0L))
    assertEquals("", Formatters.formatLastUpdated(-1L))
    val formatted = Formatters.formatLastUpdated(1_730_000_000_000L)
    assertTrue("Expected 'Updated ... IST' format, got: $formatted", formatted.startsWith("Updated ") && formatted.endsWith(" IST"))
  }

  @Test
  fun nativeAtlasViewLocksTo488230OmitsUnsupportedLoginBannerAndShowsFastIntervals() {
    var selectedInterval = 15
    val atlasDashboard = Dashboard(
      id = "488230",
      title = "ATLAS Dashboard",
      creator = "Atlas",
      description = "Atlas #488230 live dashboard",
      scanners = listOf(
        Scanner(
          id = "atlas_1",
          title = "Atlas Momentum Breakout",
          description = "Live Atlas scan",
          chartinkQuery = "( {cash} ( latest close > 0 ) )",
          category = "Momentum",
          timeframe = "15 min",
          sentiment = "BULLISH",
          stockSymbols = listOf("RELIANCE")
        )
      ),
      tags = listOf("Atlas", "Live")
    )
    val sampleStock = Stock(
      symbol = "RELIANCE",
      name = "Reliance Industries Ltd",
      price = 2950.5,
      change = 42.0,
      changePercent = 1.44,
      volume = 4_200_000L,
      avgVolume = 2_100_000L,
      rVol = 2.0,
      high52W = 3100.0,
      low52W = 2200.0,
      dayHigh = 2965.0,
      dayLow = 2905.0,
      open = 2910.0,
      prevClose = 2908.5,
      sector = "Energy",
      marketCapCategory = "Large Cap",
      rsi = 62.5,
      macdSignal = "Bullish",
      ema20 = 2900.0,
      ema50 = 2860.0,
      ema200 = 2740.0,
      vwap = 2935.0,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "Atlas Momentum"
    )

    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        NativeChartinkEngineView(
          currentUrl = "https://chartink.com/login",
          dashboards = listOf(atlasDashboard),
          stocks = listOf(sampleStock),
          lastUpdatedText = "10:15:30 AM",
          isRefreshing = false,
          hasCrashedWebView = false,
          onRefreshTriggered = {},
          onStockClicked = { _, _, _, _, _, _ -> },
          onSwitchToAtlas = {},
          refreshIntervalSec = selectedInterval,
          onSelectRefreshInterval = { selectedInterval = it }
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("native_atlas_pull_to_refresh").assertIsDisplayed()
    composeRule.onNodeWithTag("native_atlas_last_updated").assertIsDisplayed()
    composeRule.onNodeWithText("Last updated: 10:15:30 AM", substring = true).assertIsDisplayed()
    composeRule.onNodeWithTag("external_or_recovery_banner").assertDoesNotExist()

    composeRule.onNodeWithTag("atlas_refresh_interval_60s").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    assertEquals(60, selectedInterval)
  }

  @Ignore("screener_pull_to_refresh and screener_last_updated test tags were removed from ScreenerScreen")
  @Test
  fun screenerScreenDisplaysPullToRefreshAndLastUpdatedTimestamp() {
    val timestamp = 1_730_000_000_000L
    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        ScreenerScreen(
          uiState = ScreenerUiState(
            isLoading = false,
            lastSyncedMillis = timestamp
          ),
          isDarkTheme = true,
          onToggleTheme = {},
          onRefresh = {},
          onToggleAutoLive = {},
          onClearActionFeedback = {},
          onSetViewMode = {},
          onSelectTimeframe = {},
          onToggleConditionLogic = {},
          onSelectConditionLogic = {},
          onToggleMin1000Cr = {},
          onSelectMarketCapMin = {},
          onQueryChange = {},
          onToggleCap = {},
          onToggleSector = {},
          onToggleRsi = {},
          onToggleMacd = {},
          onToggleChange = {},
          onToggleVolWeekAvg = {},
          onToggle52WHigh = {},
          onToggle52WLow = {},
          onToggleTsRating = {},
          onToggleFsRating = {},
          onSelectSort = {},
          onClearFilters = {},
          onResetConditionConfig = {},
          onUpdateConditionConfig = {},
          onSelectScreenerTab = {},
          onSaveActiveScreener = {},
          onSaveAsNewScreener = { _, _ -> },
          onApplySavedScreener = {},
          onDeleteSavedScreener = {},
          onToggleWatchlist = {},
          onStockClick = {}
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("screener_pull_to_refresh").assertIsDisplayed()
    composeRule.onNodeWithTag("screener_last_updated").assertIsDisplayed()
  }

  @Ignore("isRefreshing/onRefresh params and pull-to-refresh/last-updated tags were removed from WatchlistScreen")
  @Test
  fun watchlistScreenDisplaysPullToRefreshAndLastUpdatedTimestamp() {
    val timestamp = 1_730_000_000_000L
    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        WatchlistScreen(
          watchlistStocks = emptyList(),
          onStockClick = {},
          onToggleWatchlist = {},
          onBrowseScreener = {},
          lastSyncedMillis = timestamp
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("watchlist_pull_to_refresh").assertIsDisplayed()
    composeRule.onNodeWithTag("watchlist_last_updated").assertIsDisplayed()
  }

  @Ignore("lastSyncedMillis/isRefreshing/onRefresh and pull-to-refresh/last-updated tags were removed from PortfolioScreen")
  @Test
  fun portfolioScreenDisplaysPullToRefreshAndLastUpdatedTimestamp() {
    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        PortfolioScreen(
          uiState = PortfolioUiState(),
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

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("portfolio_pull_to_refresh").assertIsDisplayed()
    composeRule.onNodeWithTag("portfolio_last_updated").assertIsDisplayed()
  }

  @Ignore("isRefreshing/lastUpdatedMillis/onRefresh and pull-to-refresh/last-updated tags were removed from StockDetailScreen")
  @Test
  fun stockDetailScreenDisplaysPullToRefreshAndLastUpdatedTimestamp() {
    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        StockDetailScreen(
          uiState = StockDetailUiState(),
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

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("stock_detail_pull_to_refresh").assertIsDisplayed()
    composeRule.onNodeWithTag("stock_detail_last_updated").assertIsDisplayed()
  }
}
