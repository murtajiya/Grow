package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.MarketUniverse
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerViewMode
import com.example.domain.model.TechnicalSummary
import com.example.ui.screens.ScreenerScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.ScreenerUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("STOCKPULSE", appName)
  }

  @Test
  fun `screener LazyColumn renders full universe and survives rapid reordering without duplicate key crash`() {
    val stocks = MarketUniverse.stocks.mapIndexed { idx, meta ->
      val pct = (idx - 30) * 0.15
      IntradayStock(
        metadata = meta,
        lastPrice = 500.0 + idx * 10.0,
        previousClose = 500.0 + idx * 9.8,
        openPrice = 500.0 + idx * 9.9,
        dayHigh = 510.0 + idx * 10.0,
        dayLow = 495.0 + idx * 9.8,
        week52High = 600.0 + idx * 12.0,
        week52Low = 350.0 + idx * 7.0,
        volume = 1_000_000L + idx * 25_000L,
        weekAvgVolume = 700_000L,
        volumeVsWeekAvgPercent = 40.0 + idx,
        downFrom52WHighPercent = -10.0,
        upFrom52WLowPercent = 35.0,
        change = pct * 5.0,
        changePercent = pct,
        candles = emptyList(),
        technicals = TechnicalSummary(
          rsi14 = 58.0,
          macdLine = 1.2,
          macdSignal = 0.8,
          macdHistogram = 0.4,
          isMacdBullish = true,
          vwap = 500.0,
          vwapSeries = emptyList(),
          ema20Series = emptyList(),
          ema50Series = emptyList(),
          volumeRatio = 1.4,
          pivots = PivotLevels(500.0, 505.0, 510.0, 495.0, 490.0),
          primarySignal = IntradaySignal.VWAP_BREAKOUT,
          technicalScore = 72,
          technicalRating = ScoreRating.BUY
        ),
        fundamentalSummary = FundamentalScorer.evaluate(meta.fundamentals),
        lastUpdatedMillis = 1_700_000_000_000L
      )
    }

    var state by mutableStateOf(
      ScreenerUiState(
        isLoading = false,
        allStocks = stocks,
        filteredStocks = stocks,
        viewMode = ScreenerViewMode.CARDS
      )
    )

    composeRule.setContent {
      IntradayPulseTheme(darkTheme = true) {
        ScreenerScreen(
          uiState = state,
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
          onTogglePreset = {},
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

    composeRule.onNodeWithTag("screener_stock_list")
      .performScrollToNode(hasTestTag("stock_card_CHOLAFIN"))
    composeRule.onNodeWithTag("stock_card_CHOLAFIN").assertIsDisplayed()

    // Simulate rapid re-ordering & partial duplicate input during live updates
    state = state.copy(filteredStocks = stocks.reversed() + stocks.first { it.metadata.symbol == "CHOLAFIN.NS" })
    composeRule.waitForIdle()

    state = state.copy(
      filteredStocks = stocks.sortedByDescending { it.changePercent },
      viewMode = ScreenerViewMode.TABLE
    )
    composeRule.waitForIdle()
  }
}
