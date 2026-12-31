package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.ChartContainer
import com.example.data.remote.ChartIndicators
import com.example.data.remote.ChartMeta
import com.example.data.remote.ChartResult
import com.example.data.remote.QuoteIndicator
import com.example.data.remote.TradingViewScanRequest
import com.example.data.remote.TradingViewScanResponse
import com.example.data.remote.TradingViewScannerApi
import com.example.data.remote.YahooChartResponse
import com.example.data.remote.YahooFinanceApi
import com.example.data.remote.YahooSearchResponse
import com.example.data.repository.MarketRepository
import com.example.data.repository.MarketUniverse
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.ChartIndicatorSettings
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartStyle
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.StockDetailUiState
import com.example.ui.viewmodel.StockDetailViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class StockChartIndicatorsPersistenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildSampleCandles(count: Int = 60): List<OhlcCandle> =
        (0 until count).map { i ->
            val base = 1500.0 + i * 3.5 + (if (i % 4 == 0) -6.0 else 4.0)
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * 900L,
                open = base - 2.0,
                high = base + 5.0,
                low = base - 4.5,
                close = base + 1.8,
                volume = 95_000L + i * 1_500L
            )
        }

    private fun buildSampleStock(symbol: String): IntradayStock {
        val meta = MarketUniverse.findMetadata(symbol) ?: MarketUniverse.stocks.first()
        val candles = buildSampleCandles()
        val last = candles.last().close
        val prev = candles[candles.lastIndex - 1].close
        return IntradayStock(
            metadata = meta,
            lastPrice = last,
            previousClose = prev,
            openPrice = candles.last().open,
            dayHigh = candles.last().high,
            dayLow = candles.last().low,
            week52High = last + 100.0,
            week52Low = last - 200.0,
            volume = 1_250_000L,
            weekAvgVolume = 900_000L,
            volumeVsWeekAvgPercent = 38.8,
            downFrom52WHighPercent = -5.0,
            upFrom52WLowPercent = 18.0,
            change = last - prev,
            changePercent = ((last - prev) / prev) * 100.0,
            candles = candles,
            technicals = TechnicalIndicators.compute(
                candles = candles,
                lastPrice = last,
                dayHigh = candles.last().high,
                dayLow = candles.last().low,
                previousClose = prev,
                volumeVsWeekAvgPercent = 38.8
            ),
            fundamentalSummary = FundamentalScorer.evaluate(meta.fundamentals),
            lastUpdatedMillis = 1_700_000_000_000L
        )
    }

    private class StubYahooApi(private val candles: List<OhlcCandle>) : YahooFinanceApi {
        override suspend fun getChart(
            symbol: String,
            interval: String,
            range: String,
            includePrePost: Boolean
        ): YahooChartResponse = YahooChartResponse(
            chart = ChartContainer(
                result = listOf(
                    ChartResult(
                        meta = ChartMeta(
                            symbol = symbol,
                            regularMarketPrice = candles.last().close,
                            chartPreviousClose = candles.first().open,
                            previousClose = candles.first().open
                        ),
                        timestamp = candles.map { it.timestampSec },
                        indicators = ChartIndicators(
                            quote = listOf(
                                QuoteIndicator(
                                    open = candles.map { it.open },
                                    high = candles.map { it.high },
                                    low = candles.map { it.low },
                                    close = candles.map { it.close },
                                    volume = candles.map { it.volume }
                                )
                            )
                        )
                    )
                )
            )
        )

        override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse =
            YahooSearchResponse(quotes = emptyList())

        override suspend fun getRawJson(url: String): ResponseBody =
            "{}".toResponseBody("application/json".toMediaType())
    }

    private class StubSnapshotDao : StockSnapshotDao {
        override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = MutableStateFlow(emptyList())
        override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = emptyList()
        override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = MutableStateFlow(null)
        override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
        override suspend fun upsertStock(item: StockSnapshotEntity) {}
        override suspend fun clearAllStocks() {}
        override fun observeAllIndices(): Flow<List<IndexSnapshotEntity>> = MutableStateFlow(emptyList())
        override suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity> = emptyList()
        override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
        override suspend fun clearAllCandleBlobs() {}
        override suspend fun upsertIndices(items: List<IndexSnapshotEntity>) {}
    }

    private class StubScannerApi : TradingViewScannerApi {
        override suspend fun scanIndiaStocks(request: TradingViewScanRequest): TradingViewScanResponse {
            throw IOException("Stub offline")
        }
    }

    @Test
    fun `chart indicator settings persist across different stocks and reset cleanly to defaults`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        prefs.resetChartIndicatorSettings()

        val candles = buildSampleCandles()
        val api = StubYahooApi(candles)
        val marketRepo = MarketRepository(
            api = api,
            dao = StubSnapshotDao(),
            fallbackApi = api,
            scannerApi = StubScannerApi()
        )

        // 1. Open Stock A (RELIANCE.NS) and customize timeframe, chart style & indicator toggles
        val stockAVm = StockDetailViewModel(
            symbol = "RELIANCE.NS",
            marketRepository = marketRepo,
            prefsRepository = prefs
        )
        stockAVm.selectPeriod(ChartPeriodTimeframe.M3)
        stockAVm.setChartStyle(ChartStyle.AREA)
        stockAVm.toggleVwap()   // true -> false
        stockAVm.toggleSma50()  // false -> true
        stockAVm.toggleRsi()    // true -> false
        // keep MACD enabled (true)

        val savedAfterStockA = withTimeout(5_000L) {
            prefs.chartIndicatorSettings.first {
                it.selectedPeriodName == ChartPeriodTimeframe.M3.name &&
                    it.chartStyleName == ChartStyle.AREA.name &&
                    !it.showVwap &&
                    it.showSma50 &&
                    !it.showRsi &&
                    it.showMacd
            }
        }
        assertEquals(ChartPeriodTimeframe.M3, savedAfterStockA.resolvedPeriod())
        assertEquals(ChartStyle.AREA, savedAfterStockA.resolvedChartStyle())
        assertFalse(savedAfterStockA.showVwap)
        assertTrue(savedAfterStockA.showSma50)
        assertFalse(savedAfterStockA.showRsi)
        assertTrue(savedAfterStockA.showMacd)

        // 2. Open a completely different Stock B (TCS.NS) -> must inherit Stock A's last settings
        val stockBVm = StockDetailViewModel(
            symbol = "TCS.NS",
            marketRepository = marketRepo,
            prefsRepository = prefs
        )
        val stockBState = withTimeout(5_000L) {
            stockBVm.uiState.first {
                it.selectedPeriod == ChartPeriodTimeframe.M3 &&
                    it.chartStyle == ChartStyle.AREA &&
                    !it.showVwap &&
                    it.showSma50 &&
                    !it.showRsi &&
                    it.showMacd
            }
        }
        assertEquals(ChartPeriodTimeframe.M3, stockBState.selectedPeriod)
        assertEquals(ChartStyle.AREA, stockBState.chartStyle)
        assertFalse(stockBState.showVwap)
        assertTrue(stockBState.showSma50)
        assertFalse(stockBState.showRsi)
        assertTrue(stockBState.showMacd)

        // 3. Reset chart defaults -> restores ChartIndicatorSettings defaults
        stockBVm.resetChartDefaults()
        val resetSettings = withTimeout(5_000L) {
            prefs.chartIndicatorSettings.first { it == ChartIndicatorSettings() }
        }
        assertEquals(ChartPeriodTimeframe.D1, resetSettings.resolvedPeriod())
        assertEquals(ChartStyle.CANDLE, resetSettings.resolvedChartStyle())
        assertTrue(resetSettings.showVwap)
        assertTrue(resetSettings.showRsi)
        assertTrue(resetSettings.showMacd)
        assertFalse(resetSettings.showSma50)
    }

    @Test
    fun `stock detail screen renders Vico VWAP RSI and MACD charts and hides toggled-off charts`() {
        val stock = buildSampleStock("RELIANCE.NS")
        val candles = stock.candles
        val closes = candles.map { it.close }
        val macd = TechnicalIndicators.computeMacdSeries(closes)
        val rsi = TechnicalIndicators.computeRsiSeries(closes, 14)

        var resetClicked = false
        var state by mutableStateOf(
            StockDetailUiState(
                stock = stock,
                candles = candles,
                rsi14Series = rsi,
                macdLineSeries = macd.macdLine,
                macdSignalSeries = macd.signalLine,
                macdHistogramSeries = macd.histogram,
                activeTechnicals = stock.technicals,
                showVwap = true,
                showRsi = true,
                showMacd = true,
                isLoadingChart = false
            )
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                StockDetailScreen(
                    uiState = state,
                    onBack = {},
                    onSelectPeriod = { state = state.copy(selectedPeriod = it) },
                    onSetChartStyle = { state = state.copy(chartStyle = it) },
                    onToggleVwap = { state = state.copy(showVwap = !state.showVwap) },
                    onToggleSma20 = { state = state.copy(showSma20 = !state.showSma20) },
                    onToggleSma50 = { state = state.copy(showSma50 = !state.showSma50) },
                    onToggleEma20 = { state = state.copy(showEma20 = !state.showEma20) },
                    onToggleEma50 = { state = state.copy(showEma50 = !state.showEma50) },
                    onToggleVolume = { state = state.copy(showVolume = !state.showVolume) },
                    onToggleRsi = { state = state.copy(showRsi = !state.showRsi) },
                    onToggleMacd = { state = state.copy(showMacd = !state.showMacd) },
                    onSelectDrawingTool = {},
                    onDrawingTap = { _, _ -> },
                    onUndoDrawing = {},
                    onClearDrawings = {},
                    onToggleWatchlist = {},
                    onResetChartDefaults = { resetClicked = true }
                )
            }
        }

        // All three Vico indicator cards + saved default badge + reset button render
        composeRule.onNodeWithTag("chart_settings_saved_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vico_vwap_chart_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vico_rsi_chart_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vico_macd_chart_card").performScrollTo().assertIsDisplayed()

        // Tapping Reset triggers onResetChartDefaults
        composeRule.onNodeWithTag("reset_chart_defaults_button").performScrollTo().performClick()
        assertTrue(resetClicked)

        // Toggling RSI chip updates state cleanly
        composeRule.onNodeWithTag("ind_chip_rsi").performScrollTo().performClick()
        assertFalse(state.showRsi)
    }
}
