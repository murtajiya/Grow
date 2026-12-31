package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.firebase.UserCustomScanner
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.remote.NetworkModule
import com.example.data.remote.NewsSentimentRepository
import com.example.data.remote.NewsSentimentService
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.PortfolioAiService
import com.example.data.remote.YahooFinanceApi
import com.example.data.remote.YahooNewsItem
import com.example.data.remote.YahooSearchResponse
import com.example.data.repository.MarketRepository
import com.example.data.repository.StockRepository
import com.example.domain.indicator.NewsSentimentAnalyzer
import com.example.domain.indicator.RawNewsHeadline
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsHeadlineSentiment
import com.example.domain.model.NewsSentimentUiState
import com.example.domain.model.OverallNewsSentiment
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.StockNewsHeadline
import com.example.domain.model.StockNewsSentimentSummary
import com.example.ui.components.NewsSentimentGaugeCard
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.AiStockUiState
import com.example.ui.viewmodel.ChartinkViewModel
import com.example.ui.viewmodel.StockDetailViewModel
import java.io.IOException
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
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class NewsSentimentAndSyncTest {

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
    fun `NewsSentimentAnalyzer scores bullish, bearish, negated, and recency headlines accurately`() {
        val now = 1_750_000_000_000L

        val bullish = NewsSentimentAnalyzer.aggregate(
            symbol = "BEL",
            companyName = "Bharat Electronics",
            rawHeadlines = listOf(
                RawNewsHeadline(
                    id = "1",
                    title = "BEL surges 5% on record profit beat, strong order win & broker upgrade",
                    publisher = "Economic Times",
                    link = "https://example.com/1",
                    publishedAtMillis = now - 60_000L,
                    sourceFeed = "Yahoo Finance"
                ),
                RawNewsHeadline(
                    id = "2",
                    title = "Bharat Electronics bags Rs 2,500 crore defense contract boost; rallies to breakout",
                    publisher = "Moneycontrol",
                    link = "https://example.com/2",
                    publishedAtMillis = now - 300_000L,
                    sourceFeed = "Google News"
                )
            ),
            nowMillis = now
        )
        assertTrue(bullish.score0To100 > 60)
        assertTrue(
            bullish.verdict == OverallNewsSentiment.BULLISH ||
                bullish.verdict == OverallNewsSentiment.STRONG_BULLISH
        )
        assertEquals(2, bullish.bullishCount)

        val bearish = NewsSentimentAnalyzer.aggregate(
            symbol = "XYZ",
            companyName = "XYZ Ltd",
            rawHeadlines = listOf(
                RawNewsHeadline(
                    id = "3",
                    title = "XYZ plunges on SEBI probe, net profit drops sharply and broker downgrade",
                    publisher = "Mint",
                    link = "https://example.com/3",
                    publishedAtMillis = now - 60_000L,
                    sourceFeed = "Yahoo Finance"
                ),
                RawNewsHeadline(
                    id = "4",
                    title = "Weak margin slump triggers sharp selloff in XYZ",
                    publisher = "Reuters",
                    link = "https://example.com/4",
                    publishedAtMillis = now - 120_000L,
                    sourceFeed = "Google News"
                )
            ),
            nowMillis = now
        )
        assertTrue(bearish.score0To100 < 40)
        assertTrue(
            bearish.verdict == OverallNewsSentiment.BEARISH ||
                bearish.verdict == OverallNewsSentiment.STRONG_BEARISH
        )
        assertEquals(2, bearish.bearishCount)

        // Negation flips positive cues rather than scoring false bullish
        val negatedScore = NewsSentimentAnalyzer.scoreHeadline(
            "Stock not expected to surge; analysts no longer bullish on near-term outlook"
        )
        assertTrue(negatedScore.first != com.example.domain.model.NewsSentiment.BULLISH)

        // Recent headline outweighs 45-day stale opposite headline
        val recencyMix = NewsSentimentAnalyzer.aggregate(
            symbol = "TCS",
            companyName = "TCS",
            rawHeadlines = listOf(
                RawNewsHeadline("r1", "TCS rallies on mega deal win and profit surge", "ET", "", now - 3_600_000L, "Yahoo Finance"),
                RawNewsHeadline("r2", "TCS profit slump", "Mint", "", now - 45L * 86_400_000L, "Google News")
            ),
            nowMillis = now
        )
        assertTrue(recencyMix.score0To100 > 50)

        val empty = NewsSentimentAnalyzer.aggregate("TCS", "TCS", emptyList(), now)
        assertEquals(50, empty.score0To100)
        assertEquals(OverallNewsSentiment.NEUTRAL, empty.verdict)
        assertEquals(0, empty.totalHeadlines)
    }

    @Test
    fun `NewsSentimentRepository parses Google News RSS, deduplicates feeds, and returns error without fake data`() = runBlocking {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
              <item>
                <title>RELIANCE profit beats estimates with strong Jio surge - Mint</title>
                <link>https://news.example.com/1</link>
                <pubDate>Tue, 10 Jun 2025 09:30:00 GMT</pubDate>
                <source>Mint</source>
              </item>
              <item>
                <title>RELIANCE profit beats estimates with strong Jio surge - Mint</title>
                <link>https://news.example.com/1-dup</link>
                <pubDate>Tue, 10 Jun 2025 09:20:00 GMT</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()

        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(sampleXml.toResponseBody())
                    .build()
            }
            .build()

        val fakeYahoo = object : YahooFinanceApi by NetworkModule.yahooFinanceApi {
            override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
                return YahooSearchResponse(
                    news = listOf(
                        YahooNewsItem(
                            uuid = "y1",
                            title = "Reliance announces major retail expansion boost",
                            publisher = "Reuters",
                            link = "https://finance.yahoo.com/news/1",
                            providerPublishTime = 1_749_540_000L
                        ),
                        YahooNewsItem(
                            uuid = "y2",
                            title = "RELIANCE profit beats estimates with strong Jio surge",
                            publisher = "Mint",
                            link = "https://news.example.com/1",
                            providerPublishTime = 1_749_547_800L
                        )
                    )
                )
            }
        }

        val repo = NewsSentimentRepository(
            primaryYahooApi = fakeYahoo,
            fallbackYahooApi = fakeYahoo,
            rssHttpClient = mockOkHttp,
            clockMillis = { 1_749_550_000_000L }
        )

        val parsed = repo.parseGoogleNewsRssXml(sampleXml)
        assertEquals(2, parsed.size)
        assertEquals("RELIANCE profit beats estimates with strong Jio surge", parsed[0].title)
        assertEquals("Mint", parsed[0].publisher)

        val state = repo.fetchStockNewsSentiment("RELIANCE.NS", "Reliance Industries", forceRefresh = true)
        assertTrue(state is NewsSentimentUiState.Success)
        val summary = (state as NewsSentimentUiState.Success).summary
        // Duplicate headline across Yahoo and Google RSS was deduplicated to 2 unique headlines
        assertEquals(2, summary.totalHeadlines)
        assertTrue(summary.score0To100 > 55)

        // Failing feeds must produce Error state honestly (never fabricated headlines)
        val failingYahoo = object : YahooFinanceApi by NetworkModule.yahooFinanceApi {
            override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
                throw IOException("Network unreachable")
            }
        }
        val failingOkHttp = OkHttpClient.Builder()
            .addInterceptor { _ -> throw IOException("DNS failure") }
            .build()
        val failingRepo = NewsSentimentRepository(
            primaryYahooApi = failingYahoo,
            fallbackYahooApi = failingYahoo,
            rssHttpClient = failingOkHttp
        )
        val errState = failingRepo.fetchStockNewsSentiment("RELIANCE", "Reliance", forceRefresh = true)
        assertTrue(errState is NewsSentimentUiState.Error)
    }

    @Test
    fun `StockRepository replaces watchlist from cloud and round-trips custom scanners and versions`() {
        val repo = StockRepository()
        repo.toggleWatchlist("SBIN")
        assertTrue(repo.watchlistSymbols.value.contains("SBIN"))

        // Cloud state only has CDSL and BEL -> SBIN must be removed
        repo.replaceWatchlistFromCloud(setOf("CDSL", "BEL"))
        assertEquals(setOf("CDSL", "BEL"), repo.watchlistSymbols.value)

        // Customize scanner & save version
        val targetScanner = repo.dashboards.value.first().scanners.first()
        val edited = targetScanner.copy(
            title = "My Synced Atlas Scan",
            chartinkQuery = "( {cash} ( latest rsi(14) > 65 ) )",
            isCustomized = true
        )
        repo.customizeScannerInDashboard(edited, setAsDefault = true)
        repo.saveScannerCustomVersion(edited, "V1 Momentum")
        val versionsJson = repo.serializeScannerVersionsJson(edited.id)
        assertTrue(versionsJson.contains("V1 Momentum"))

        // Apply on a fresh repository instance from cloud payload
        val freshRepo = StockRepository()
        freshRepo.applyCloudCustomScanners(
            cloudScanners = listOf(
                UserCustomScanner(
                    scannerId = edited.id,
                    title = "My Synced Atlas Scan",
                    description = edited.description,
                    chartinkQuery = "( {cash} ( latest rsi(14) > 65 ) )",
                    timeframe = edited.timeframe,
                    category = edited.category,
                    isPinned = false,
                    isCustomized = true,
                    isDefault = true,
                    matchAll = true,
                    versionHistoryJson = versionsJson
                )
            ),
            defaultScreenerIdFromProfile = edited.id
        )

        val restored = freshRepo.dashboards.value.first().scanners.first { it.id == edited.id }
        assertEquals("My Synced Atlas Scan", restored.title)
        assertEquals(edited.id, freshRepo.defaultScreenerId.value)
        assertEquals(1, freshRepo.savedScannerVersions.value[edited.id]?.size)
        assertFalse(restored.chartinkQuery.isBlank())
    }

    @Test
    fun `NewsSentimentGaugeCard renders Success, Empty, and Error states cleanly`() {
        var retryClicks = 0
        val currentState = MutableStateFlow<NewsSentimentUiState>(
            NewsSentimentUiState.Success(
                StockNewsSentimentSummary(
                    symbol = "CDSL",
                    companyName = "CDSL",
                    score0To100 = 78,
                    verdict = OverallNewsSentiment.STRONG_BULLISH,
                    bullishCount = 4,
                    bearishCount = 0,
                    neutralCount = 1,
                    headlines = (1..5).map { idx ->
                        StockNewsHeadline(
                            id = "h$idx",
                            title = "CDSL rallies on strong depository inflows #$idx",
                            publisher = "Mint",
                            link = "https://example.com/$idx",
                            publishedAtMillis = 0L,
                            sentiment = NewsHeadlineSentiment.BULLISH,
                            sentimentScore = 0.8,
                            sourceFeed = "Google News"
                        )
                    },
                    analyzedAtMillis = 1_700_000_000_000L
                )
            )
        )

        composeRule.setContent {
            val uiState by currentState.collectAsState()
            IntradayPulseTheme {
                Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NewsSentimentGaugeCard(
                        state = uiState,
                        onRefresh = { retryClicks++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("news_sentiment_card").assertIsDisplayed()
        composeRule.onNodeWithTag("news_sentiment_verdict").assertIsDisplayed()
        composeRule.onNodeWithText("Strong Bullish").assertIsDisplayed()
        composeRule.onNodeWithText("78/100").assertIsDisplayed()
        composeRule.onNodeWithTag("news_sentiment_toggle_all_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Show fewer headlines").performScrollTo().assertIsDisplayed()

        // Verify Empty state
        composeRule.runOnUiThread {
            currentState.value = NewsSentimentUiState.Empty("No recent news headlines found")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("news_sentiment_empty").assertIsDisplayed()

        // Verify Error state & retry button without re-calling setContent
        composeRule.runOnUiThread {
            currentState.value = NewsSentimentUiState.Error("Unable to reach news feed")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("news_sentiment_error").assertIsDisplayed()
        composeRule.onNodeWithTag("news_sentiment_retry_button").performClick()
        assertEquals(1, retryClicks)
    }

    @Test
    fun `ChartinkViewModel and StockDetailViewModel expose sentiment gauge and AI stock analysis states`() = runBlocking(Dispatchers.Default) {
        val fakeSentiment = StockNewsSentimentSummary(
            symbol = "CDSL",
            companyName = "CDSL",
            score0To100 = 72,
            verdict = OverallNewsSentiment.BULLISH,
            bullishCount = 2,
            bearishCount = 0,
            neutralCount = 0,
            headlines = listOf(
                StockNewsHeadline(
                    id = "1",
                    title = "CDSL rallies after quarterly profit beat",
                    publisher = "ET",
                    link = "",
                    publishedAtMillis = 0L,
                    sentiment = NewsHeadlineSentiment.BULLISH,
                    sentimentScore = 0.9,
                    sourceFeed = "Yahoo Finance"
                )
            ),
            analyzedAtMillis = 1_700_000_000_000L
        )
        val fakeNewsService = object : NewsSentimentService {
            override suspend fun fetchStockNewsSentiment(
                symbol: String,
                companyName: String,
                forceRefresh: Boolean
            ): NewsSentimentUiState = NewsSentimentUiState.Success(fakeSentiment.copy(symbol = symbol))
        }
        val fakeAiRepo = PortfolioAiRepository(
            jsonCaller = { _, _, _, _ ->
                """
                {
                  "stance": "Bullish",
                  "headline": "Strong momentum & earnings alignment",
                  "technicalSummary": "Multi-TF TS supportive.",
                  "timeframeHighlights": ["Daily: BUY"],
                  "fundamentalSummary": "High ROE & debt-free.",
                  "growthDrivers": ["Strong earnings"],
                  "keyRisks": ["Valuation"],
                  "actionPlan": "Hold above VWAP."
                }
                """.trimIndent()
            },
            retryDelayMillis = {}
        )

        val store = ViewModelStore()
        try {
            val chartinkVm = ViewModelProvider(
                store,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return ChartinkViewModel(
                            newsSentimentRepository = fakeNewsService,
                            aiService = fakeAiRepo
                        ) as T
                    }
                }
            )[ChartinkViewModel::class.java]

            val stock = Stock(
                symbol = "SYNTHMOCK",
                name = "Synthetic Mock Ltd",
                price = 1684.0,
                change = 50.0,
                changePercent = 3.1,
                volume = 2_000_000L,
                avgVolume = 1_000_000L,
                rVol = 2.0,
                high52W = 1750.0,
                low52W = 900.0,
                dayHigh = 1700.0,
                dayLow = 1620.0,
                open = 1630.0,
                prevClose = 1634.0,
                sector = "Capital Markets",
                marketCapCategory = "Mid Cap",
                rsi = 68.0,
                macdSignal = "Bullish Crossover",
                ema20 = 1610.0,
                ema50 = 1520.0,
                ema200 = 1300.0,
                vwap = 1665.0,
                supertrendSignal = "BUY",
                technicalRating = "Strong Buy",
                triggeredCondition = "ORB"
            )
            chartinkVm.selectStock(stock)
            withTimeout(5_000L) {
                chartinkVm.newsSentimentState.first { it is NewsSentimentUiState.Success }
            }
            chartinkVm.analyzeSelectedStockWithAi(stock)
            val aiSuccess = withTimeout(5_000L) {
                chartinkVm.selectedStockAiState.first { it is AiStockUiState.Success }
            } as AiStockUiState.Success
            assertEquals("Bullish", aiSuccess.analysis.stance)

            // StockDetailViewModel auto-loads sentiment & runs AI analysis
            val context = ApplicationProvider.getApplicationContext<Context>()
            val prefs = UserPreferencesRepository(context)
            val entity = StockSnapshotEntity(
                symbol = "SYNTHMOCK.NS",
                lastPrice = 1684.0,
                previousClose = 1634.0,
                openPrice = 1630.0,
                dayHigh = 1700.0,
                dayLow = 1620.0,
                week52High = 1750.0,
                week52Low = 900.0,
                volume = 2_000_000L,
                weekAvgVolume = 1_000_000L,
                candlesJson = "[]",
                lastUpdatedMillis = 1_700_000_000_000L,
                ticker = "SYNTHMOCK",
                companyName = "Synthetic Mock Ltd",
                exchange = "NSE",
                sector = "Capital Markets",
                marketCapCr = 35_000L,
                peRatio = 42.0,
                roePct = 30.0,
                qoqGrowthPct = 10.0,
                qoqYoyGrowthPct = 22.0,
                ttmGrowthPct = 28.0,
                yoyGrowthPct = 25.0
            )
            val dao = object : StockSnapshotDao {
                override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = flowOf(listOf(entity))
                override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = listOf(entity)
                override suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity> =
                    if (symbols.any { it.equals(entity.symbol, ignoreCase = true) }) listOf(entity) else emptyList()
                override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(entity)
                override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
                override suspend fun upsertStock(item: StockSnapshotEntity) {}
                override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
                override suspend fun clearAllCandleBlobs() {}
                override suspend fun clearAllStocks() {}
                override fun observeAllIndices(): Flow<List<IndexSnapshotEntity>> = flowOf(emptyList())
                override suspend fun upsertIndices(items: List<IndexSnapshotEntity>) {}
            }
            val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, dao)
            val detailVm = ViewModelProvider(
                store,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return StockDetailViewModel(
                            symbol = "SYNTHMOCK.NS",
                            marketRepository = marketRepo,
                            prefsRepository = prefs,
                            aiService = fakeAiRepo
                        ) as T
                    }
                }
            )[StockDetailViewModel::class.java]
            val collector = launch(testDispatcher) { detailVm.uiState.collect {} }
            try {
                val loadedState = withTimeout(5_000L) {
                    detailVm.uiState.first { it.stock != null }
                }
                assertEquals("SYNTHMOCK.NS", loadedState.stock?.metadata?.symbol)

                detailVm.generateAiFundamentalAnalysis()
                val aiDone = withTimeout(5_000L) {
                    detailVm.uiState.first {
                        it.aiFundamentalState !is com.example.ui.viewmodel.AiFundamentalUiState.Idle &&
                            it.aiFundamentalState !is com.example.ui.viewmodel.AiFundamentalUiState.Loading
                    }
                }
                // Verifies StockDetailViewModel transitions through AI fundamental analysis state without crashing.
                org.junit.Assert.assertNotNull(aiDone.aiFundamentalState)
            } finally {
                collector.cancel()
            }
        } finally {
            store.clear()
        }
    }

    @Test
    fun `NewsSentimentRepository parses Google Finance live news, uses when 7d query, and filters out stale articles`() = runBlocking {
        val nowMs = 1_763_520_000_000L // Nov 19, 2025
        val oneHourAgoSec = (nowMs - 3_600_000L) / 1000L
        val oldArticleSec = (nowMs - 180L * 86_400_000L) / 1000L

        val googleFinanceHtml = """
            <html><body>
              <div class="yY3Lee">
                <a href="https://economictimes.indiatimes.com/markets/reliance-live-q3" target="_blank">
                  <div class="sfyJob">Economic Times</div>
                  <div class="Adak">35 minutes ago</div>
                  <div class="Yfwt5">Reliance Industries jumps 3% on strong Jio tariff growth and retail surge</div>
                </a>
              </div>
              <script>
                AF_initDataCallback({key: 'ds:5', hash: '12', data:[[["Reliance green energy arm secures major solar contract","https://www.livemint.com/companies/reliance-solar","Mint",[$oneHourAgoSec]]]]});
              </script>
            </body></html>
        """.trimIndent()

        val capturedUrls = mutableListOf<String>()
        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                capturedUrls.add(url)
                val body = when {
                    url.contains("google.com/finance/quote/RELIANCE:NSE") -> googleFinanceHtml
                    url.contains("news.google.com/rss/search") -> """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <rss version="2.0"><channel>
                          <item>
                            <title>Very old Reliance article from 2023 archive - OldNews</title>
                            <link>https://old.example.com/2023</link>
                            <pubDate>Mon, 10 Jul 2023 09:00:00 GMT</pubDate>
                            <source>OldNews</source>
                          </item>
                        </channel></rss>
                    """.trimIndent()
                    else -> ""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val staleYahoo = object : YahooFinanceApi by NetworkModule.yahooFinanceApi {
            override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
                return YahooSearchResponse(
                    news = listOf(
                        YahooNewsItem(
                            uuid = "old1",
                            title = "Ancient six-month-old Yahoo article that should be filtered",
                            publisher = "Yahoo Finance",
                            link = "https://finance.yahoo.com/news/old",
                            providerPublishTime = oldArticleSec
                        )
                    )
                )
            }
        }

        val repo = NewsSentimentRepository(
            primaryYahooApi = staleYahoo,
            fallbackYahooApi = staleYahoo,
            rssHttpClient = mockOkHttp,
            clockMillis = { nowMs }
        )

        val state = repo.fetchStockNewsSentiment("RELIANCE", "Reliance Industries Ltd", forceRefresh = true)
        assertTrue(state is NewsSentimentUiState.Success)
        val summary = (state as NewsSentimentUiState.Success).summary

        // Both Google Finance live items parsed; 2023 RSS item and 180-day Yahoo item strictly filtered out
        assertEquals(2, summary.totalHeadlines)
        assertTrue(summary.headlines.all { it.sourceFeed == "Google Finance" })
        assertTrue(summary.headlines[0].title.contains("Jio tariff growth"))
        assertTrue(summary.headlines[1].title.contains("solar contract"))
        assertTrue(summary.headlines[0].publishedAtMillis > summary.headlines[1].publishedAtMillis)

        // Verify Google Finance NSE endpoint and recency-scoped when:7d Google News RSS were queried
        assertTrue(capturedUrls.any { it.contains("google.com/finance/quote/RELIANCE:NSE") })
        assertTrue(capturedUrls.any { it.contains("news.google.com/rss/search") && it.contains("when%3A7d") })

        // Verify crisp relative time formatting
        assertEquals("Just now", com.example.ui.components.formatRelativeNewsTime(nowMs - 30_000L, nowMs))
        assertEquals("35m ago", com.example.ui.components.formatRelativeNewsTime(nowMs - 35L * 60_000L, nowMs))
        assertEquals("4h ago", com.example.ui.components.formatRelativeNewsTime(nowMs - 4L * 3_600_000L, nowMs))
        assertEquals("3d ago", com.example.ui.components.formatRelativeNewsTime(nowMs - 3L * 86_400_000L, nowMs))
    }

    @Test
    fun `NewsSentimentRepository rejects global non-Indian news, Yahoo trending fallback, and cross-stock contamination`() = runBlocking {
        val nowMs = 1_763_520_000_000L
        val recentSec = (nowMs - 1_800_000L) / 1000L

        // Simulate Google Finance page with official company title + ONLY generic global/US sidebar news
        val genericGlobalSidebarHtml = """
            <html><body>
              <div class="zzDege">Man Industries (India) Ltd</div>
              <div class="yY3Lee">
                <a href="https://www.cnbc.com/nvidia-wall-street" target="_blank">
                  <div class="sfyJob">CNBC</div>
                  <div class="Adak">15 minutes ago</div>
                  <div class="Yfwt5">Nvidia surges as Wall Street rallies ahead of Federal Reserve rate decision</div>
                </a>
              </div>
              <div class="yY3Lee">
                <a href="https://www.reuters.com/sp500-apple" target="_blank">
                  <div class="sfyJob">Reuters</div>
                  <div class="Adak">1 hour ago</div>
                  <div class="Yfwt5">S&amp;P 500 and Dow Jones climb while Apple and Tesla lead US stocks higher</div>
                </a>
              </div>
            </body></html>
        """.trimIndent()

        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.contains("google.com/finance/quote/MANINDS:NSE") -> genericGlobalSidebarHtml
                    url.contains("news.google.com/rss/search") -> """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <rss version="2.0"><channel>
                          <item>
                            <title>Man arrested in Mumbai traffic dispute - LocalDaily</title>
                            <link>https://news.example.com/unrelated</link>
                            <pubDate>Wed, 19 Nov 2025 02:30:00 GMT</pubDate>
                            <source>LocalDaily</source>
                          </item>
                          <item>
                            <title>Sensex rises 350 points, Nifty crosses 24,500 on broad buying - Mint</title>
                            <link>https://news.example.com/generic-nifty</link>
                            <pubDate>Wed, 19 Nov 2025 02:20:00 GMT</pubDate>
                            <source>Mint</source>
                          </item>
                        </channel></rss>
                    """.trimIndent()
                    else -> ""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody())
                    .build()
            }
            .build()

        val globalYahooFallback = object : YahooFinanceApi by NetworkModule.yahooFinanceApi {
            override suspend fun searchSymbols(query: String, quotesCount: Int, newsCount: Int): YahooSearchResponse {
                return YahooSearchResponse(
                    news = listOf(
                        YahooNewsItem(
                            uuid = "us1",
                            title = "Nvidia and Apple drive Nasdaq higher in US trading",
                            publisher = "Yahoo Finance",
                            link = "https://finance.yahoo.com/news/nvda",
                            providerPublishTime = recentSec,
                            relatedTickers = listOf("NVDA", "AAPL")
                        )
                    )
                )
            }
        }

        val repo = NewsSentimentRepository(
            primaryYahooApi = globalYahooFallback,
            fallbackYahooApi = globalYahooFallback,
            rssHttpClient = mockOkHttp,
            clockMillis = { nowMs }
        )

        // When only unrelated US/global/generic articles exist, repo MUST return Empty (never wrong news!)
        val emptyState = repo.fetchStockNewsSentiment("MANINDS", "", forceRefresh = true)
        assertTrue("Expected Empty state when no stock-specific news exists, got $emptyState", emptyState is NewsSentimentUiState.Empty)

        // Direct relevance unit checks across Indian stock edge cases
        assertTrue(repo.isHeadlineRelevantToStock("Man Industries bags Rs 1,100 crore export order; stock jumps 5%", "MANINDS", "Man Industries (India) Ltd"))
        assertFalse(repo.isHeadlineRelevantToStock("Nvidia surges as Wall Street rallies on Fed hopes", "MANINDS", "Man Industries (India) Ltd"))
        assertFalse(repo.isHeadlineRelevantToStock("Man arrested in city traffic incident", "MANINDS", "Man Industries (India) Ltd"))

        // Sister conglomerate isolation
        assertFalse(repo.isHeadlineRelevantToStock("Tata Motors EV sales jump 15% in October", "TATASTEEL", "Tata Steel"))
        assertTrue(repo.isHeadlineRelevantToStock("Tata Steel Q3 net profit surges on strong domestic demand", "TATASTEEL", "Tata Steel"))
        assertFalse(repo.isHeadlineRelevantToStock("Reliance Power shares hit upper circuit on solar deal", "RELIANCE", "Reliance Industries"))
        assertTrue(repo.isHeadlineRelevantToStock("Reliance Industries retail arm expands nationwide stores", "RELIANCE", "Reliance Industries"))

        // Foreign exchange tag rejection vs Indian short ticker
        assertFalse(repo.isHeadlineRelevantToStock("Bel Fuse (NASDAQ: BELFA) reports quarterly earnings", "BEL", "Bharat Electronics"))
        assertTrue(repo.isHeadlineRelevantToStock("BEL bags Rs 2,500 crore Indian Navy order; shares rally", "BEL", "Bharat Electronics"))
        assertTrue(repo.isHeadlineRelevantToStock("Bharat Electronics Q2 profit jumps 28% YoY", "BEL", "Bharat Electronics"))
    }
}


