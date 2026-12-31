package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.PortfolioAiService
import com.example.data.repository.MarketRepository
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.PivotLevels
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.ui.viewmodel.AiPortfolioUiState
import com.example.ui.viewmodel.AiStockUiState
import com.example.ui.viewmodel.PortfolioViewModel
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PortfolioAiRepositoryTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleTechnicalSummary(score: Int = 78, rating: ScoreRating = ScoreRating.BUY): TechnicalSummary {
        return TechnicalSummary(
            rsi14 = 61.4,
            macdLine = 12.5,
            macdSignal = 9.2,
            macdHistogram = 3.3,
            isMacdBullish = true,
            vwap = 1860.0,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.45,
            pivots = PivotLevels(pivot = 1870.0, r1 = 1900.0, r2 = 1930.0, s1 = 1840.0, s2 = 1810.0),
            primarySignal = IntradaySignal.VWAP_BREAKOUT,
            technicalScore = score,
            technicalRating = rating
        )
    }

    private fun sampleStock(ticker: String = "FOSECOIND", companyName: String = "Foseco India Limited"): IntradayStock {
        val fm = FundamentalMetrics(
            qoqGrowthPct = 8.63,
            qoqYoyGrowthPct = 96.68,
            ttmGrowthPct = 50.99,
            yoyGrowthPct = 13.63,
            peRatio = 34.2,
            roePct = 24.5,
            salesQoqGrowthPct = 9.2,
            salesQoqYoyGrowthPct = 21.4,
            salesTtmGrowthPct = 47.11,
            salesYoyGrowthPct = 14.0,
            profitQoqGrowthPct = 11.5,
            profitQoqYoyGrowthPct = 40.2,
            profitTtmGrowthPct = 48.03,
            profitYoyGrowthPct = 22.1,
            epsQoqGrowthPct = 10.1,
            epsQoqYoyGrowthPct = 35.0,
            epsTtmGrowthPct = 25.43,
            epsYoyGrowthPct = 19.0,
            ebitdaQoqGrowthPct = 12.0,
            ebitdaQoqYoyGrowthPct = 55.0,
            ebitdaTtmGrowthPct = 83.40,
            ebitdaYoyGrowthPct = 28.0,
            roicPct = 29.4,
            debtToEquity = 0.04,
            operatingMarginPct = 18.2,
            netMarginPct = 13.6
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = companyName,
                sector = "Chemicals",
                marketCapCategory = MarketCapCategory.SMALL,
                marketCapCr = 3850L,
                fundamentals = fm,
                exchange = "NSE"
            ),
            lastPrice = 6018.50,
            previousClose = 6078.0,
            openPrice = 6060.0,
            dayHigh = 6100.0,
            dayLow = 5980.0,
            week52High = 6400.0,
            week52Low = 4100.0,
            volume = 42_000L,
            weekAvgVolume = 30_000L,
            volumeVsWeekAvgPercent = 40.0,
            downFrom52WHighPercent = 5.96,
            upFrom52WLowPercent = 46.79,
            change = -59.5,
            changePercent = -0.99,
            candles = emptyList(),
            technicals = sampleTechnicalSummary(score = 63, rating = ScoreRating.BUY),
            fundamentalSummary = FundamentalSummary(
                metrics = fm,
                fundamentalScore = 89,
                fundamentalRating = ScoreRating.STRONG_BUY
            ),
            lastUpdatedMillis = 1_700_000_000_000L,
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to sampleTechnicalSummary(19, ScoreRating.STRONG_SELL),
                ChartTimeframe.H1 to sampleTechnicalSummary(23, ScoreRating.STRONG_SELL),
                ChartTimeframe.D1 to sampleTechnicalSummary(40, ScoreRating.SELL),
                ChartTimeframe.W1 to sampleTechnicalSummary(63, ScoreRating.BUY)
            )
        )
    }

    private fun validStockJson(): String = """
        {
          "stance": "Neutral / Hold",
          "headline": "Strong fundamentals (FS 89) offset near-term intraday selling pressure",
          "technicalSummary": "Intraday 15m/1H TS weak while Weekly TS remains constructive above 60.",
          "timeframeHighlights": ["15m-1H: Weak momentum", "Weekly: Buyers active above VWAP"],
          "fundamentalSummary": "TTM Sales +47.1%, Profit +48.0%, EBITDA +83.4% with ROE 24.5%.",
          "growthDrivers": ["Strong earnings momentum", "Virtually debt-free balance sheet (D/E 0.04)"],
          "keyRisks": ["Near-term bearish MACD crossover", "5.96% below 52W High"],
          "actionPlan": "Watch ₹6000 support and wait for 1H TS stabilization above 50."
        }
    """.trimIndent()

    private fun validPortfolioJson(): String = """
        {
          "overallHealth": "Strong",
          "headline": "High-quality growth portfolio led by strong FS compounders",
          "sectorAndDiversification": "Concentrated in Specialty Chemicals; consider adding Large-Cap ballast.",
          "multiTimeframeMomentum": "Weekly trend remains constructive despite short-term intraday consolidation.",
          "fundamentalQualitySummary": "Aggregate Sales and EBITDA growth remain robust with healthy ROE/ROIC.",
          "topStrengths": ["FOSECOIND delivers FS 89/100 and +48% profit growth"],
          "watchouts": ["Monitor intraday TS weakness before adding fresh capital"]
        }
    """.trimIndent()

    @Test
    fun `primary free model succeeds and supplies complete fundamental and technical metrics in prompt`() = runBlocking {
        val capturedModels = mutableListOf<String>()
        val capturedPrompts = mutableListOf<String>()
        val repo = PortfolioAiRepository(
            jsonCaller = { modelName, _, userPrompt, _ ->
                capturedModels.add(modelName)
                capturedPrompts.add(userPrompt)
                if (userPrompt.contains("Portfolio Totals")) validPortfolioJson() else validStockJson()
            },
            clockMillis = { 1_700_000_000_000L },
            retryDelayMillis = {}
        )

        val stock = sampleStock()
        val holding = PortfolioHolding(symbol = "FOSECOIND.NS", quantity = 1.0, avgBuyPrice = 6018.50)

        val stockResult = repo.analyzeStock(stock, holding)
        assertTrue(stockResult.isSuccess)
        val analysis = stockResult.getOrThrow()
        assertEquals("FOSECOIND.NS", analysis.symbol)
        assertEquals("Neutral / Hold", analysis.stance)
        assertEquals(2, analysis.growthDrivers.size)

        val portfolioResult = repo.reviewPortfolio(listOf(stock to holding))
        assertTrue(portfolioResult.isSuccess)
        val review = portfolioResult.getOrThrow()
        assertEquals("Strong", review.overallHealth)

        assertEquals(
            listOf(PortfolioAiRepository.PRIMARY_FREE_MODEL, PortfolioAiRepository.PRIMARY_FREE_MODEL),
            capturedModels
        )
        assertTrue(capturedPrompts[0].contains("Sales Growth"))
        assertTrue(capturedPrompts[0].contains("EBITDA Growth"))
        assertTrue(capturedPrompts[0].contains("RSI(14)=61.4"))
        assertTrue(capturedPrompts[1].contains("Portfolio Totals"))
        assertTrue(capturedPrompts[1].contains("TTM[Sales=+47.1%"))
    }

    @Test
    fun `high demand 503 on primary model cascades to free fallback model and activates cooldown`() = runBlocking {
        var nowMs = 1_000_000L
        val attemptedModels = mutableListOf<String>()
        val repo = PortfolioAiRepository(
            jsonCaller = { modelName, _, _, _ ->
                attemptedModels.add(modelName)
                if (modelName == PortfolioAiRepository.PRIMARY_FREE_MODEL) {
                    throw RuntimeException(
                        "503 UNAVAILABLE: This model is currently experiencing high demand. Spikes in demand are usually temporary. Please try again later."
                    )
                }
                validPortfolioJson()
            },
            clockMillis = { nowMs },
            retryDelayMillis = {}
        )

        val stock = sampleStock()
        val holding = PortfolioHolding(symbol = "FOSECOIND.NS", quantity = 2.0, avgBuyPrice = 5900.0)

        // First call tries primary -> fails with 503 -> immediately cascades to fallback -> succeeds
        val first = repo.reviewPortfolio(listOf(stock to holding))
        assertTrue(first.isSuccess)
        assertEquals(
            listOf(PortfolioAiRepository.PRIMARY_FREE_MODEL, PortfolioAiRepository.FALLBACK_FREE_MODEL),
            attemptedModels
        )

        // Second call within cooldown routes directly to fallback without hitting overloaded primary
        attemptedModels.clear()
        nowMs += 30_000L
        val second = repo.reviewPortfolio(listOf(stock to holding))
        assertTrue(second.isSuccess)
        assertEquals(listOf(PortfolioAiRepository.FALLBACK_FREE_MODEL), attemptedModels)

        // After cooldown expires, primary is retried cleanly
        attemptedModels.clear()
        nowMs += 150_000L
        val third = repo.reviewPortfolio(listOf(stock to holding))
        assertTrue(third.isSuccess)
        assertEquals(
            listOf(PortfolioAiRepository.PRIMARY_FREE_MODEL, PortfolioAiRepository.FALLBACK_FREE_MODEL),
            attemptedModels
        )
    }

    @Test
    fun `transient 503 on fallback model retries once and recovers`() = runBlocking {
        var fallbackAttempts = 0
        var retryDelayCount = 0
        val repo = PortfolioAiRepository(
            jsonCaller = { modelName, _, _, _ ->
                if (modelName == PortfolioAiRepository.PRIMARY_FREE_MODEL) {
                    throw RuntimeException("503 UNAVAILABLE: high demand")
                }
                fallbackAttempts++
                if (fallbackAttempts == 1) {
                    throw RuntimeException("503 UNAVAILABLE: try again later")
                }
                validStockJson()
            },
            clockMillis = { 10_000L },
            retryDelayMillis = { retryDelayCount++ }
        )

        val result = repo.analyzeStock(sampleStock(), null)
        assertTrue(result.isSuccess)
        assertEquals(2, fallbackAttempts)
        assertEquals(1, retryDelayCount)
    }

    @Test
    fun `quota exhaustion, app check failure, and offline network return clear honest errors without fake analysis`() = runBlocking {
        val quotaRepo = PortfolioAiRepository(
            jsonCaller = { _, _, _, _ ->
                throw RuntimeException("429 RESOURCE_EXHAUSTED: Quota exceeded for requests")
            },
            retryDelayMillis = {}
        )
        val quotaRes = quotaRepo.analyzeStock(sampleStock(), null)
        assertTrue(quotaRes.isFailure)
        assertTrue(quotaRes.exceptionOrNull()?.message?.contains("quota", ignoreCase = true) == true)

        val appCheckRepo = PortfolioAiRepository(
            jsonCaller = { _, _, _, _ ->
                throw RuntimeException("HTTP 403 PERMISSION_DENIED: App Check token invalid")
            },
            retryDelayMillis = {}
        )
        val appCheckRes = appCheckRepo.analyzeStock(sampleStock(), null)
        assertTrue(appCheckRes.isFailure)
        assertTrue(appCheckRes.exceptionOrNull()?.message?.contains("App Check", ignoreCase = true) == true)

        val offlineRepo = PortfolioAiRepository(
            jsonCaller = { _, _, _, _ ->
                throw UnknownHostException("Unable to resolve host firebasevertexai.googleapis.com")
            },
            retryDelayMillis = {}
        )
        val offlineRes = offlineRepo.analyzeStock(sampleStock(), null)
        assertTrue(offlineRes.isFailure)
        assertTrue(offlineRes.exceptionOrNull()?.message?.contains("internet connection", ignoreCase = true) == true)
    }

    @Test
    fun `cancellation exception is rethrown rather than converted to Result failure`() = runBlocking {
        val repo = PortfolioAiRepository(
            jsonCaller = { _, _, _, _ -> throw CancellationException("User navigated away") },
            retryDelayMillis = {}
        )
        var rethrown = false
        try {
            repo.analyzeStock(sampleStock(), null)
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue(rethrown)
    }

    @Test
    fun `PortfolioViewModel guards concurrent AI calls, matches canonical tickers, and recovers on retry`() = runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val stockEntity = StockSnapshotEntity(
            symbol = "RELIANCE.NS",
            lastPrice = 2950.0,
            previousClose = 2910.0,
            openPrice = 2920.0,
            dayHigh = 2970.0,
            dayLow = 2905.0,
            week52High = 3217.0,
            week52Low = 2220.0,
            volume = 4_000_000L,
            weekAvgVolume = 3_200_000L,
            candlesJson = "[]",
            lastUpdatedMillis = 1_700_000_000_000L,
            ticker = "RELIANCE",
            companyName = "Reliance Industries Limited",
            exchange = "NSE",
            sector = "Energy",
            marketCapCr = 1_950_000L,
            peRatio = 26.5,
            roePct = 11.5,
            qoqGrowthPct = 5.0,
            qoqYoyGrowthPct = 12.0,
            ttmGrowthPct = 14.0,
            yoyGrowthPct = 11.0,
            recAllDaily = 0.45
        )
        val stockFlow = MutableStateFlow(listOf(stockEntity))
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stockFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stockFlow.value
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(stockEntity)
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

        val gate = CompletableDeferred<Unit>()
        var failNext = true
        var reviewCalls = 0
        var receivedPairsSize = 0
        val fakeAiService = object : PortfolioAiService {
            override suspend fun analyzeStock(stock: IntradayStock, holding: PortfolioHolding?): Result<AiStockAnalysis> {
                return Result.success(
                    AiStockAnalysis(
                        symbol = stock.metadata.symbol,
                        stance = "Bullish",
                        headline = "Constructive setup",
                        technicalSummary = "Positive TS",
                        timeframeHighlights = listOf("Daily: BUY"),
                        fundamentalSummary = "Solid cashflows",
                        growthDrivers = listOf("Retail & Jio growth"),
                        keyRisks = listOf("Capex intensity"),
                        actionPlan = "Track VWAP",
                        generatedAtMillis = 1L
                    )
                )
            }

            override suspend fun reviewPortfolio(items: List<Pair<IntradayStock, PortfolioHolding>>): Result<AiPortfolioReview> {
                reviewCalls++
                receivedPairsSize = items.size
                if (!gate.isCompleted) gate.await()
                if (failNext) {
                    return Result.failure(IllegalStateException("Free Gemini models are temporarily experiencing high demand."))
                }
                return Result.success(
                    AiPortfolioReview(
                        overallHealth = "Strong",
                        headline = "Energy heavyweight anchors portfolio",
                        sectorAndDiversification = "Single sector",
                        multiTimeframeMomentum = "Positive trend",
                        fundamentalQualitySummary = "Steady earnings",
                        topStrengths = listOf("Large-cap stability"),
                        watchouts = listOf("Add diversification"),
                        generatedAtMillis = 2L
                    )
                )
            }
        }

        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs,
            aiService = fakeAiService
        )
        val collector = launch(testDispatcher) { vm.uiState.collect {} }

        try {
            withTimeout(5_000L) {
                vm.uiState.first { it.universeCount == 1 }
            }
            // Save holding under BSE suffix to verify canonical ticker match against NSE stock in universe
            prefs.upsertPortfolioHolding(
                PortfolioHolding(symbol = "RELIANCE.BO", quantity = 10.0, avgBuyPrice = 2800.0)
            )
            withTimeout(5_000L) {
                vm.uiState.first { it.holdings.size == 1 }
            }

            // Trigger AI Review twice while first call is suspended
            vm.reviewPortfolioWithAi()
            vm.reviewPortfolioWithAi()
            withTimeout(5_000L) {
                vm.uiState.first { it.portfolioAiState is AiPortfolioUiState.Loading }
            }
            gate.complete(Unit)

            withTimeout(5_000L) {
                vm.uiState.first { it.portfolioAiState is AiPortfolioUiState.Error }
            }
            assertEquals(1, reviewCalls)
            assertEquals(1, receivedPairsSize)

            // Retry now succeeds cleanly
            failNext = false
            vm.reviewPortfolioWithAi()
            val finalState = withTimeout(5_000L) {
                vm.uiState.first { it.portfolioAiState is AiPortfolioUiState.Success }
            }
            assertEquals(
                "Strong",
                (finalState.portfolioAiState as AiPortfolioUiState.Success).review.overallHealth
            )
            assertEquals(2, reviewCalls)

            // Stock Deep Dive resolves canonically too
            val resolvedStock = finalState.holdings.first().stock!!
            vm.analyzeStockWithAi(resolvedStock)
            val afterStockAi = withTimeout(5_000L) {
                vm.uiState.first { it.holdings.first().aiState is AiStockUiState.Success }
            }
            assertEquals("Bullish", (afterStockAi.holdings.first().aiState as AiStockUiState.Success).analysis.stance)
        } finally {
            collector.cancel()
        }
    }
}
