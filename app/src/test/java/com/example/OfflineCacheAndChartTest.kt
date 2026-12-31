package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.MarketDatabase
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.ChartContainer
import com.example.data.remote.ChartIndicators
import com.example.data.remote.ChartMeta
import com.example.data.remote.ChartResult
import com.example.data.remote.NetworkModule
import com.example.data.remote.QuoteIndicator
import com.example.data.remote.ScannerColumns
import com.example.data.remote.TradingViewScanRequest
import com.example.data.remote.TradingViewScanResponse
import com.example.data.remote.TradingViewScanRow
import com.example.data.remote.TradingViewScannerApi
import com.example.data.remote.YahooChartResponse
import com.example.data.remote.YahooFinanceApi
import com.example.data.remote.YahooSearchResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import com.example.data.repository.MarketRepository
import com.example.data.repository.MarketSyncResult
import com.example.data.repository.MarketUniverse
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.ChartDrawing
import com.example.domain.model.ChartDrawingPoint
import com.example.domain.model.ChartDrawingTool
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.TechnicalSummary
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.StockDetailUiState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class OfflineCacheAndChartTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: MarketDatabase

    @Before
    fun setupDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MarketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDownDb() {
        db.close()
    }

    private fun sampleCandles(count: Int = 80, startPrice: Double = 1000.0, step: Double = 3.0): List<OhlcCandle> {
        return (0 until count).map { i ->
            val base = startPrice + i * step
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * 86_400L,
                open = base - 2.0,
                high = base + 6.0,
                low = base - 5.0,
                close = base + 2.5,
                volume = 120_000L + i * 2_500L
            )
        }
    }

    private fun sampleStock(symbol: String = "RELIANCE.NS"): IntradayStock {
        val meta = MarketUniverse.findMetadata(symbol) ?: MarketUniverse.stocks.first()
        val candles = sampleCandles()
        val lastPrice = candles.last().close
        val prevClose = candles[candles.lastIndex - 1].close
        return IntradayStock(
            metadata = meta,
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = candles.last().open,
            dayHigh = candles.last().high,
            dayLow = candles.last().low,
            week52High = lastPrice + 80.0,
            week52Low = lastPrice - 220.0,
            volume = 2_450_000L,
            weekAvgVolume = 1_500_000L,
            volumeVsWeekAvgPercent = 63.3,
            downFrom52WHighPercent = -5.9,
            upFrom52WLowPercent = 21.6,
            change = lastPrice - prevClose,
            changePercent = ((lastPrice - prevClose) / prevClose) * 100.0,
            candles = candles,
            technicals = TechnicalIndicators.compute(
                candles = candles,
                lastPrice = lastPrice,
                dayHigh = candles.last().high,
                dayLow = candles.last().low,
                previousClose = prevClose,
                volumeVsWeekAvgPercent = 63.3
            ),
            fundamentalSummary = FundamentalScorer.evaluate(meta.fundamentals),
            lastUpdatedMillis = 1_700_000_000_000L
        )
    }

    private class FakeChartYahooApi(
        private val failAll: Boolean = false
    ) : YahooFinanceApi {
        val callCount = AtomicInteger(0)

        override suspend fun getChart(
            symbol: String,
            interval: String,
            range: String,
            includePrePost: Boolean
        ): YahooChartResponse {
            callCount.incrementAndGet()
            delay(30L)
            if (failAll) throw IOException("Network offline")
            val candles = (0 until 45).map { i ->
                val base = 2400.0 + i * 4.0
                OhlcCandle(
                    timestampSec = 1_700_000_000L + i * 3_600L,
                    open = base - 1.5,
                    high = base + 5.0,
                    low = base - 4.0,
                    close = base + 2.0,
                    volume = 100_000L + i * 1_000L
                )
            }
            return YahooChartResponse(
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
        }

        override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
            return YahooSearchResponse(quotes = emptyList())
        }

        override suspend fun getRawJson(url: String): ResponseBody {
            return "{}".toResponseBody("application/json".toMediaType())
        }
    }

    private class EmptySnapshotDao : StockSnapshotDao {
        private val stocks = MutableStateFlow<List<StockSnapshotEntity>>(emptyList())
        override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stocks
        override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stocks.value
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

    private class OfflineScannerApi : TradingViewScannerApi {
        override suspend fun scanIndiaStocks(request: TradingViewScanRequest): TradingViewScanResponse {
            throw IOException("Offline")
        }
    }

    @Test
    fun `macd period return and chart analysis compute accurate technical signals from OHLC`() {
        val candles = sampleCandles(count = 80, startPrice = 1000.0, step = 4.0)
        val closes = candles.map { it.close }
        val macd = TechnicalIndicators.computeMacdSeries(closes)

        assertEquals(closes.size, macd.macdLine.size)
        assertEquals(closes.size, macd.signalLine.size)
        assertEquals(closes.size, macd.histogram.size)
        assertTrue("Sustained uptrend must produce positive MACD line", macd.macdLine.last() > 0.0)

        val currentPrice = closes.last()
        val periodReturn = TechnicalIndicators.computePeriodReturn(
            period = ChartPeriodTimeframe.M3,
            candles = candles,
            currentPrice = currentPrice,
            previousClose = candles.first().open
        )
        assertNotNull(periodReturn)
        assertEquals(ChartPeriodTimeframe.M3, periodReturn!!.period)
        assertTrue("Return percent must reflect positive climb", periodReturn.changePercent > 20.0)

        val sma20 = TechnicalIndicators.computeSmaSeries(closes, 20)
        val sma50 = TechnicalIndicators.computeSmaSeries(closes, 50)
        val tech = TechnicalIndicators.compute(
            candles = candles,
            lastPrice = currentPrice,
            dayHigh = candles.last().high,
            dayLow = candles.last().low,
            previousClose = candles[candles.lastIndex - 1].close,
            volumeVsWeekAvgPercent = 30.0
        )
        val rsi = TechnicalIndicators.computeRsiSeries(closes, 14)

        val analysis = TechnicalIndicators.computeChartAnalysis(
            period = ChartPeriodTimeframe.M3,
            candles = candles,
            currentPrice = currentPrice,
            sma20 = sma20,
            sma50 = sma50,
            ema20 = tech.ema20Series,
            ema50 = tech.ema50Series,
            vwapSeries = tech.vwapSeries,
            rsiSeries = rsi,
            macd = macd
        )
        assertNotNull(analysis)
        assertTrue("Uptrend should yield bullish bias", analysis!!.isBullishBias)
        assertTrue(analysis.resistanceLevel >= currentPrice - 10.0)
    }

    @Test
    fun `room offline cache persists watchlist screener results and chart candles for offline access`() = runBlocking {
        val stock = sampleStock("RELIANCE.NS")
        val onlineApi = FakeChartYahooApi(failAll = false)
        val onlineRepo = MarketRepository(
            api = onlineApi,
            dao = EmptySnapshotDao(),
            fallbackApi = onlineApi,
            scannerApi = OfflineScannerApi(),
            offlineCacheDao = db.offlineCacheDao()
        )

        // 1. Cache watchlist & screener result in Room
        onlineRepo.cacheWatchlistStocks(
            stocks = listOf(stock),
            pinnedSymbols = setOf(stock.metadata.symbol)
        )
        onlineRepo.cacheScreenerResult(
            screenerKey = "INTRADAY",
            screenerTitle = "Intraday",
            timeframe = ChartTimeframe.M5,
            matchedStocks = listOf(stock),
            totalUniverseCount = 5000,
            filterSummary = "3 condition(s) matched"
        )

        // 2. Coalesced concurrent request deduplication + batched preload to Room
        val concurrentResults = listOf(
            async { onlineRepo.fetchChartForPeriod("RELIANCE.NS", ChartPeriodTimeframe.M1) },
            async { onlineRepo.fetchChartForPeriod("RELIANCE.NS", ChartPeriodTimeframe.M1) }
        ).awaitAll()
        assertTrue(concurrentResults.all { it.isSuccess })
        assertEquals("Coalesced requests should only invoke network once", 1, onlineApi.callCount.get())

        onlineRepo.preloadChartTimeframesBatch(
            symbol = "RELIANCE.NS",
            periods = listOf(ChartPeriodTimeframe.W1, ChartPeriodTimeframe.Y1, ChartPeriodTimeframe.Y5)
        )
        assertEquals(4, onlineApi.callCount.get())
        assertEquals(4, db.offlineCacheDao().getAllChartCandlesForSymbol("RELIANCE.NS").size)

        // 3. New offline repository instance reading from same Room database (network fails)
        val offlineApi = FakeChartYahooApi(failAll = true)
        val offlineRepo = MarketRepository(
            api = offlineApi,
            dao = EmptySnapshotDao(),
            fallbackApi = offlineApi,
            scannerApi = OfflineScannerApi(),
            offlineCacheDao = db.offlineCacheDao()
        )

        val cachedWatchlist = offlineRepo.observeCachedWatchlistStocks().first()
        assertEquals(1, cachedWatchlist.size)
        assertEquals("RELIANCE.NS", cachedWatchlist.first().metadata.symbol)
        assertTrue(cachedWatchlist.first().isFromCache)

        // observeStock offline fallback via cached_watchlist
        val observedOfflineStock = offlineRepo.observeStock("RELIANCE.NS").first()
        assertNotNull(observedOfflineStock)
        assertEquals("RELIANCE.NS", observedOfflineStock!!.metadata.symbol)

        val cachedScreener = offlineRepo.observeLatestCachedScreenerResult().first()
        assertNotNull(cachedScreener)
        assertEquals("INTRADAY", cachedScreener!!.screenerKey)
        assertEquals(1, cachedScreener.totalMatchedCount)

        // Room chart fallback when offline
        val immediateChart = offlineRepo.getCachedChartImmediately("RELIANCE.NS", ChartPeriodTimeframe.Y1)
        assertNotNull(immediateChart)
        assertTrue(immediateChart!!.isFromCache)
        assertEquals(45, immediateChart.candles.size)

        val fetchedOfflineFallback = offlineRepo.fetchChartForPeriod("RELIANCE.NS", ChartPeriodTimeframe.Y5)
        assertTrue("Offline chart fetch should fall back to Room cache", fetchedOfflineFallback.isSuccess)
        assertTrue(fetchedOfflineFallback.getOrThrow().isFromCache)
    }

    @Test
    fun `stock detail screen displays all 7 timeframes return pct indicators analysis and drawing tools`() {
        val stock = sampleStock("RELIANCE.NS")
        val candles = stock.candles
        val closes = candles.map { it.close }
        val macd = TechnicalIndicators.computeMacdSeries(closes)
        val sma20 = TechnicalIndicators.computeSmaSeries(closes, 20)
        val sma50 = TechnicalIndicators.computeSmaSeries(closes, 50)
        val rsi = TechnicalIndicators.computeRsiSeries(closes, 14)

        var selectedPeriods = mutableListOf<ChartPeriodTimeframe>()
        var state by mutableStateOf(
            StockDetailUiState(
                stock = stock,
                candles = candles,
                sma20Series = sma20,
                sma50Series = sma50,
                rsi14Series = rsi,
                macdLineSeries = macd.macdLine,
                macdSignalSeries = macd.signalLine,
                macdHistogramSeries = macd.histogram,
                activeTechnicals = stock.technicals,
                selectedPeriod = ChartPeriodTimeframe.M1,
                periodReturn = TechnicalIndicators.computePeriodReturn(
                    ChartPeriodTimeframe.M1,
                    candles,
                    stock.lastPrice,
                    stock.previousClose
                ),
                chartAnalysis = TechnicalIndicators.computeChartAnalysis(
                    ChartPeriodTimeframe.M1,
                    candles,
                    stock.lastPrice,
                    sma20,
                    sma50,
                    stock.technicals.ema20Series,
                    stock.technicals.ema50Series,
                    stock.technicals.vwapSeries,
                    rsi,
                    macd
                ),
                isLoadingChart = false
            )
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                StockDetailScreen(
                    uiState = state,
                    onBack = {},
                    onSelectPeriod = { period ->
                        selectedPeriods.add(period)
                        state = state.copy(selectedPeriod = period)
                    },
                    onSetChartStyle = {},
                    onToggleVwap = { state = state.copy(showVwap = !state.showVwap) },
                    onToggleSma20 = { state = state.copy(showSma20 = !state.showSma20) },
                    onToggleSma50 = { state = state.copy(showSma50 = !state.showSma50) },
                    onToggleEma20 = { state = state.copy(showEma20 = !state.showEma20) },
                    onToggleEma50 = { state = state.copy(showEma50 = !state.showEma50) },
                    onToggleVolume = { state = state.copy(showVolume = !state.showVolume) },
                    onToggleRsi = { state = state.copy(showRsi = !state.showRsi) },
                    onToggleMacd = { state = state.copy(showMacd = !state.showMacd) },
                    onSelectDrawingTool = { tool -> state = state.copy(drawingTool = tool) },
                    onDrawingTap = { idx, price ->
                        state = state.copy(
                            drawings = state.drawings + ChartDrawing.HorizontalLine("hl_1", price)
                        )
                    },
                    onUndoDrawing = { state = state.copy(drawings = state.drawings.dropLast(1)) },
                    onClearDrawings = { state = state.copy(drawings = emptyList()) },
                    onToggleWatchlist = {}
                )
            }
        }

        // Verify symbol, live price, period return, and all 7 timeframe chips
        composeRule.onNodeWithText("RELIANCE").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_live_price").assertIsDisplayed()
        composeRule.onNodeWithTag("period_return_label").assertIsDisplayed()

        ChartPeriodTimeframe.entries.forEach { period ->
            composeRule.onNodeWithTag("tf_chip_${period.name.lowercase()}")
                .performScrollTo()
                .performClick()
        }
        assertEquals(ChartPeriodTimeframe.entries.toList(), selectedPeriods)

        // Verify technical indicators toggle
        composeRule.onNodeWithTag("ind_chip_sma20").performScrollTo().performClick()
        assertFalse(state.showSma20)
        composeRule.onNodeWithTag("ind_chip_macd").performScrollTo().performClick()
        assertFalse(state.showMacd)

        // Verify drawing tools & Technical Chart Analysis card
        composeRule.onNodeWithTag("draw_tool_trendline").performScrollTo().performClick()
        assertEquals(ChartDrawingTool.TRENDLINE, state.drawingTool)
        composeRule.onNodeWithTag("draw_tool_hline").performScrollTo().performClick()
        assertEquals(ChartDrawingTool.HORIZONTAL_LINE, state.drawingTool)

        composeRule.onNodeWithTag("technical_chart_analysis_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `scanner deduplicates NSE over BSE by symbol and company name, keeps BSE-only stocks, and uses fast incremental quote updates`() = runBlocking {
        var liveReliancePrice = 1350.0
        val requests = mutableListOf<TradingViewScanRequest>()

        fun fullRow(
            s: String,
            ticker: String,
            desc: String,
            exchange: String,
            close: Double
        ): TradingViewScanRow {
            val cols = MutableList<Any?>(ScannerColumns.all.size) { null }
            cols[ScannerColumns.NAME] = ticker
            cols[ScannerColumns.DESCRIPTION] = desc
            cols[ScannerColumns.EXCHANGE] = exchange
            cols[ScannerColumns.CLOSE] = close
            cols[ScannerColumns.OPEN] = close - 5.0
            cols[ScannerColumns.HIGH] = close + 8.0
            cols[ScannerColumns.LOW] = close - 7.0
            cols[ScannerColumns.CHANGE_PCT] = 1.5
            cols[ScannerColumns.VOLUME] = 1_000_000.0
            cols[ScannerColumns.MARKET_CAP_BASIC] = 500_000_000_000.0
            return TradingViewScanRow(s = s, d = cols)
        }

        fun fastRow(s: String, ticker: String, desc: String, exchange: String, close: Double): TradingViewScanRow {
            val cols = MutableList<Any?>(ScannerColumns.LiveFast.columns.size) { null }
            cols[ScannerColumns.LiveFast.NAME] = ticker
            cols[ScannerColumns.LiveFast.DESCRIPTION] = desc
            cols[ScannerColumns.LiveFast.EXCHANGE] = exchange
            cols[ScannerColumns.LiveFast.CLOSE] = close
            cols[ScannerColumns.LiveFast.OPEN] = close - 4.0
            cols[ScannerColumns.LiveFast.HIGH] = close + 10.0
            cols[ScannerColumns.LiveFast.LOW] = close - 6.0
            cols[ScannerColumns.LiveFast.CHANGE_PCT] = 2.4
            cols[ScannerColumns.LiveFast.VOLUME] = 1_250_000.0
            return TradingViewScanRow(s = s, d = cols)
        }

        val fakeScannerApi = object : TradingViewScannerApi {
            override suspend fun scanIndiaStocks(request: TradingViewScanRequest): TradingViewScanResponse {
                requests.add(request)
                val isFast = request.columns == ScannerColumns.LiveFast.columns
                val rows = if (isFast) {
                    listOf(
                        fastRow("NSE:RELIANCE", "RELIANCE", "Reliance Industries Limited", "NSE", liveReliancePrice),
                        fastRow("BSE:RELIANCE", "RELIANCE", "Reliance Industries Limited", "BSE", liveReliancePrice - 1.0),
                        fastRow("BSE:500325", "500325", "Reliance Industries Ltd", "BSE", liveReliancePrice - 1.5),
                        fastRow("BSE:BSEONLY", "BSEONLY", "Bombay Exclusive Enterprise Limited", "BSE", 425.0)
                    )
                } else {
                    listOf(
                        fullRow("BSE:RELIANCE", "RELIANCE", "Reliance Industries Limited", "BSE", 1349.0),
                        fullRow("NSE:RELIANCE", "RELIANCE", "Reliance Industries Limited", "NSE", liveReliancePrice),
                        fullRow("BSE:500325", "500325", "Reliance Industries Ltd", "BSE", 1348.5),
                        fullRow("BSE:BSEONLY", "BSEONLY", "Bombay Exclusive Enterprise Limited", "BSE", 420.0)
                    )
                }
                return TradingViewScanResponse(totalCount = rows.size, data = rows)
            }
        }

        val repo = MarketRepository(
            api = FakeChartYahooApi(),
            dao = db.stockSnapshotDao(),
            fallbackApi = FakeChartYahooApi(),
            scannerApi = fakeScannerApi,
            offlineCacheDao = db.offlineCacheDao()
        )

        // 1. Initial full refresh -> NSE preferred over BSE & company-name BSE scrip, BSE-only preserved
        val fullSync = repo.refreshMarket(timeframe = ChartTimeframe.M5, liveQuoteOnly = false)
        assertTrue(fullSync is MarketSyncResult.LiveSuccess)
        val storedAfterFull = db.stockSnapshotDao().getAllStocksOnce()
        assertEquals(setOf("RELIANCE.NS", "BSEONLY.BO"), storedAfterFull.map { it.symbol }.toSet())

        // 2. Subsequent live poll within 5 minutes -> uses compact LiveFast projection
        liveReliancePrice = 1388.5
        val fastSync = repo.refreshMarket(timeframe = ChartTimeframe.M5, liveQuoteOnly = true)
        assertTrue(fastSync is MarketSyncResult.LiveSuccess)
        assertEquals(ScannerColumns.LiveFast.columns, requests.last().columns)
        val storedAfterFast = db.stockSnapshotDao().getAllStocksOnce()
        assertEquals(setOf("RELIANCE.NS", "BSEONLY.BO"), storedAfterFast.map { it.symbol }.toSet())
        assertEquals(1388.5, storedAfterFast.first { it.symbol == "RELIANCE.NS" }.lastPrice, 0.01)
    }

    @Test
    fun `chart fetch falls back to alternate exchange when preferred exchange returns empty`() = runBlocking {
        val delegate = FakeChartYahooApi(failAll = false)
        val requestedSymbols = mutableListOf<String>()
        val fallbackTestApi = object : YahooFinanceApi {
            override suspend fun getChart(
                symbol: String,
                interval: String,
                range: String,
                includePrePost: Boolean
            ): YahooChartResponse {
                requestedSymbols.add(symbol)
                if (symbol.endsWith(".NS")) {
                    return YahooChartResponse(chart = ChartContainer(result = emptyList()))
                }
                return delegate.getChart(symbol, interval, range, includePrePost)
            }

            override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
                return YahooSearchResponse(quotes = emptyList())
            }

            override suspend fun getRawJson(url: String): ResponseBody {
                return "{}".toResponseBody("application/json".toMediaType())
            }
        }

        val repo = MarketRepository(
            api = fallbackTestApi,
            dao = EmptySnapshotDao(),
            fallbackApi = fallbackTestApi,
            scannerApi = OfflineScannerApi(),
            offlineCacheDao = db.offlineCacheDao()
        )

        val result = repo.fetchChartForPeriod("DUALMISS.NS", ChartPeriodTimeframe.M1)
        assertTrue(result.isSuccess)
        assertTrue("Expected .NS primary attempt then .BO fallback", requestedSymbols.contains("DUALMISS.NS"))
        assertTrue("Expected .BO fallback attempt", requestedSymbols.contains("DUALMISS.BO"))
    }

    @Test
    fun `priority live quote pulse fetches top liquid and targeted tickers while suppressing unchanged Room writes`() = runBlocking {
        var reliancePrice = 1350.0
        var bseOnlyPrice = 420.0
        val requests = mutableListOf<TradingViewScanRequest>()
        var upsertCount = 0

        val realDao = db.stockSnapshotDao()
        val countingDao = object : StockSnapshotDao by realDao {
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {
                upsertCount += items.size
                realDao.upsertStocks(items)
            }
        }

        val fakeScannerApi = object : TradingViewScannerApi {
            override suspend fun scanIndiaStocks(request: TradingViewScanRequest): TradingViewScanResponse {
                requests.add(request)
                val isFast = request.columns == ScannerColumns.LiveFast.columns
                val rows = if (!isFast) {
                    val c1 = MutableList<Any?>(ScannerColumns.all.size) { null }.apply {
                        set(ScannerColumns.NAME, "RELIANCE")
                        set(ScannerColumns.DESCRIPTION, "Reliance Industries Ltd")
                        set(ScannerColumns.EXCHANGE, "NSE")
                        set(ScannerColumns.CLOSE, reliancePrice)
                        set(ScannerColumns.VOLUME, 1_000_000.0)
                    }
                    val c2 = MutableList<Any?>(ScannerColumns.all.size) { null }.apply {
                        set(ScannerColumns.NAME, "BSEONLY")
                        set(ScannerColumns.DESCRIPTION, "BSE Only Ltd")
                        set(ScannerColumns.EXCHANGE, "BSE")
                        set(ScannerColumns.CLOSE, bseOnlyPrice)
                        set(ScannerColumns.VOLUME, 50_000.0)
                    }
                    listOf(
                        TradingViewScanRow("NSE:RELIANCE", c1),
                        TradingViewScanRow("BSE:BSEONLY", c2)
                    )
                } else if (request.symbols.tickers.isNotEmpty()) {
                    val c2 = MutableList<Any?>(ScannerColumns.LiveFast.columns.size) { null }.apply {
                        set(ScannerColumns.LiveFast.NAME, "BSEONLY")
                        set(ScannerColumns.LiveFast.DESCRIPTION, "BSE Only Ltd")
                        set(ScannerColumns.LiveFast.EXCHANGE, "BSE")
                        set(ScannerColumns.LiveFast.CLOSE, bseOnlyPrice)
                        set(ScannerColumns.LiveFast.VOLUME, 55_000.0)
                    }
                    listOf(TradingViewScanRow("BSE:BSEONLY", c2))
                } else {
                    val c1 = MutableList<Any?>(ScannerColumns.LiveFast.columns.size) { null }.apply {
                        set(ScannerColumns.LiveFast.NAME, "RELIANCE")
                        set(ScannerColumns.LiveFast.DESCRIPTION, "Reliance Industries Ltd")
                        set(ScannerColumns.LiveFast.EXCHANGE, "NSE")
                        set(ScannerColumns.LiveFast.CLOSE, reliancePrice)
                        set(ScannerColumns.LiveFast.VOLUME, 1_200_000.0)
                    }
                    listOf(TradingViewScanRow("NSE:RELIANCE", c1))
                }
                return TradingViewScanResponse(totalCount = rows.size, data = rows)
            }
        }

        val repo = MarketRepository(
            api = FakeChartYahooApi(),
            dao = countingDao,
            fallbackApi = FakeChartYahooApi(),
            scannerApi = fakeScannerApi,
            offlineCacheDao = db.offlineCacheDao()
        )

        // 1. Full scan seeds DB
        assertTrue(repo.refreshMarket(ChartTimeframe.M5) is MarketSyncResult.LiveSuccess)
        assertEquals(2, upsertCount)

        // 2. Priority live tick updates both top-liquid and targeted portfolio/watchlist ticker
        upsertCount = 0
        reliancePrice = 1362.0
        bseOnlyPrice = 432.0
        val priorityTick = repo.refreshMarket(
            timeframe = ChartTimeframe.M5,
            liveQuoteOnly = true,
            priorityQuoteOnly = true,
            prioritySymbols = setOf("BSEONLY.BO")
        )
        assertTrue(priorityTick is MarketSyncResult.LiveSuccess)
        assertEquals(2, upsertCount)
        assertTrue(requests.any { it.symbols.tickers.contains("BSE:BSEONLY") })
        assertTrue(requests.any { it.range == listOf(0, 350) })

        val updated = realDao.getAllStocksOnce().associateBy { it.symbol }
        assertEquals(1362.0, updated.getValue("RELIANCE.NS").lastPrice, 0.01)
        assertEquals(432.0, updated.getValue("BSEONLY.BO").lastPrice, 0.01)

        // 3. Repeated tick with identical quotes skips Room writes completely
        upsertCount = 0
        val idleTick = repo.refreshMarket(
            timeframe = ChartTimeframe.M5,
            liveQuoteOnly = true,
            priorityQuoteOnly = true,
            prioritySymbols = setOf("BSEONLY.BO")
        )
        assertTrue(idleTick is MarketSyncResult.LiveSuccess)
        assertEquals(0, upsertCount)
    }

    @Test
    fun `streaming TradingView Moshi adapter decodes scanner JSON accurately`() {
        val sampleJson = """
            {
              "totalCount": 2,
              "extraIgnored": true,
              "data": [
                {
                  "s": "NSE:TCS",
                  "d": ["TCS", "Tata Consultancy Services", "NSE", 4012.5, -1.25, null, 125000]
                },
                {
                  "s": "BSE:500325",
                  "d": ["500325", null, "BSE", 1350, 0, true, 500]
                }
              ]
            }
        """.trimIndent()
        val adapter = NetworkModule.moshi.adapter(TradingViewScanResponse::class.java)
        val parsed = adapter.fromJson(sampleJson)
        assertEquals(2, parsed?.totalCount)
        assertEquals(2, parsed?.data?.size)
        val tcs = parsed!!.data!![0]
        assertEquals("NSE:TCS", tcs.s)
        assertEquals("TCS", tcs.d?.get(0))
        assertEquals(4012.5, (tcs.d?.get(3) as Number).toDouble(), 0.001)
        assertEquals(-1.25, (tcs.d?.get(4) as Number).toDouble(), 0.001)
        assertEquals(null, tcs.d?.get(5))
        assertEquals(125000.0, (tcs.d?.get(6) as Number).toDouble(), 0.001)

        val roundTrip = adapter.toJson(parsed)
        val reparsed = adapter.fromJson(roundTrip)
        assertEquals(parsed.totalCount, reparsed?.totalCount)
        assertEquals(parsed.data?.size, reparsed?.data?.size)
        assertEquals(true, reparsed?.data?.get(1)?.d?.get(5))
    }
}
