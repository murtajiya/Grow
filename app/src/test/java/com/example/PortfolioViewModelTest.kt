package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.MarketDatabase
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.remote.PortfolioAiService
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.HoldingSortField
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.ui.viewmodel.AiPortfolioUiState
import com.example.ui.viewmodel.AiStockUiState
import com.example.ui.viewmodel.PortfolioViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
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
class PortfolioViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fakeStockEntity(
        ticker: String,
        exchange: String = "NSE",
        companyName: String = "$ticker Ltd",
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
            sector = "IT",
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

    @Test
    fun `search universe ranks exact ticker prefix and adds holding with AI success and error states`() = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val stockFlow = MutableStateFlow(
            listOf(
                fakeStockEntity("INFY", companyName = "Infosys Limited", mcapCr = 650_000L),
                fakeStockEntity("TATAELXSI", companyName = "Tata Elxsi Ltd", mcapCr = 45_000L),
                fakeStockEntity("TCS", companyName = "Tata Consultancy Services", mcapCr = 1_450_000L, close = 4010.0),
                fakeStockEntity("BSEUNIVERSE", exchange = "BSE", companyName = "BSE Midcap Co", mcapCr = 4_200L)
            )
        )
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stockFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stockFlow.value
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> =
                flowOf(stockFlow.value.firstOrNull { it.symbol == symbol })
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

        var shouldFailAi = false
        val fakeAiService = object : PortfolioAiService {
            override suspend fun analyzeStock(stock: IntradayStock, holding: PortfolioHolding?): Result<AiStockAnalysis> {
                if (shouldFailAi) return Result.failure(IllegalStateException("App Check failed"))
                return Result.success(
                    AiStockAnalysis(
                        symbol = stock.metadata.symbol,
                        stance = "Strong Bullish",
                        headline = "${stock.metadata.ticker} aligns TS momentum across intraday and Daily charts",
                        technicalSummary = "15m/1H/Daily TS bullish.",
                        timeframeHighlights = listOf("1m-15m: BUY", "Daily-Weekly: STRONG BUY"),
                        fundamentalSummary = "Sales/Profit/EPS/EBITDA growing cleanly.",
                        growthDrivers = listOf("Strong ROE & OPM"),
                        keyRisks = listOf("Elevated P/E"),
                        actionPlan = "Hold above VWAP",
                        generatedAtMillis = 1_700_000_000_000L
                    )
                )
            }

            override suspend fun reviewPortfolio(items: List<Pair<IntradayStock, PortfolioHolding>>): Result<AiPortfolioReview> {
                return Result.success(
                    AiPortfolioReview(
                        overallHealth = "Strong",
                        headline = "Well balanced growth portfolio",
                        sectorAndDiversification = "IT overweight",
                        multiTimeframeMomentum = "Daily & Weekly TS positive",
                        fundamentalQualitySummary = "High FS average",
                        topStrengths = listOf("Strong earnings compounding"),
                        watchouts = listOf("Diversify beyond IT"),
                        generatedAtMillis = 1_700_000_000_000L
                    )
                )
            }
        }

        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs,
            aiService = fakeAiService
        )

        val collectorJob = launch(testDispatcher) {
            vm.uiState.collect {}
        }

        val universe = withTimeout(5_000L) {
            marketRepo.observeStocks().first { it.size == 4 }
        }
        val searchMatches = PortfolioViewModel.filterUniverseForSearch(universe, "tc")
        assertEquals("TCS", searchMatches.first().metadata.ticker)
        val bseMatches = PortfolioViewModel.filterUniverseForSearch(universe, "bseuniverse")
        assertEquals("BSEUNIVERSE.BO", bseMatches.single().metadata.symbol)

        val tcs = searchMatches.first()
        vm.addStockToPortfolio(tcs, quantity = 10.0, avgBuyPrice = 3900.0)
        val addedState = withTimeout(5_000L) {
            vm.uiState.first { state ->
                state.holdings.any { it.holding.symbol == "TCS.NS" && it.holding.quantity == 10.0 }
            }
        }
        assertEquals(7, addedState.holdings.first().stock?.technicalsByTimeframe?.size)

        // Verify AI success path
        shouldFailAi = false
        vm.analyzeStockWithAi(tcs)
        val aiSuccessState = withTimeout(5_000L) {
            vm.uiState.first { state ->
                state.holdings.firstOrNull { it.holding.symbol == "TCS.NS" }?.aiState is AiStockUiState.Success
            }
        }
        val aiResult = aiSuccessState.holdings.first { it.holding.symbol == "TCS.NS" }.aiState as AiStockUiState.Success
        assertEquals("Strong Bullish", aiResult.analysis.stance)

        // Verify Portfolio AI Review path
        vm.reviewPortfolioWithAi()
        val reviewSuccessState = withTimeout(5_000L) {
            vm.uiState.first { it.portfolioAiState is AiPortfolioUiState.Success }
        }
        assertEquals("Strong", (reviewSuccessState.portfolioAiState as AiPortfolioUiState.Success).review.overallHealth)

        // Verify AI error path propagates cleanly
        shouldFailAi = true
        vm.analyzeStockWithAi(tcs)
        val aiErrorState = withTimeout(5_000L) {
            vm.uiState.first { state ->
                state.holdings.firstOrNull { it.holding.symbol == "TCS.NS" }?.aiState is AiStockUiState.Error
            }
        }
        assertTrue((aiErrorState.holdings.first().aiState as AiStockUiState.Error).message.contains("App Check failed"))

        // Clean up holding
        vm.removeFromPortfolio("TCS.NS")
        withTimeout(5_000L) {
            vm.uiState.first { state -> state.holdings.none { it.holding.symbol == "TCS.NS" } }
        }
        collectorJob.cancel()
    }

    @Test
    fun `importPortfolioText supports screener in CSV and ticker lists and roundtrips export CSV`() = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val stockFlow = MutableStateFlow(
            listOf(
                fakeStockEntity("RELIANCE", companyName = "Reliance Industries Ltd", mcapCr = 1_850_000L, close = 1350.0),
                fakeStockEntity("INFY", companyName = "Infosys Limited", mcapCr = 650_000L, close = 1820.0),
                fakeStockEntity("TCS", companyName = "Tata Consultancy Services", mcapCr = 1_450_000L, close = 4010.0),
                fakeStockEntity("M&M", companyName = "Mahindra & Mahindra Ltd", mcapCr = 380_000L, close = 2910.0)
            )
        )
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stockFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stockFlow.value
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
        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs
        )
        val collectorJob = launch(testDispatcher) { vm.uiState.collect {} }

        val universe = withTimeout(5_000L) {
            marketRepo.observeStocks().first { it.size == 4 }
        }
        // Prefix & multi-word search
        assertEquals("TCS", PortfolioViewModel.filterUniverseForSearch(universe, "NSE:TCS").first().metadata.ticker)
        assertEquals("TCS", PortfolioViewModel.filterUniverseForSearch(universe, "tata consultancy").first().metadata.ticker)

        // Import Screener.in style CSV
        val screenerCsv = """
            Name,BSE Code,NSE Code,Current Price,Quantity,Avg Buy Price
            Reliance Industries,500325,RELIANCE,1350,12,1280
            Infosys,500209,INFY,1820,5,1750
        """.trimIndent()
        vm.importPortfolioText(screenerCsv)

        val afterCsvImport = withTimeout(5_000L) {
            vm.uiState.first { s ->
                s.holdings.any { it.holding.symbol == "RELIANCE.NS" && it.holding.quantity == 12.0 } &&
                    s.holdings.any { it.holding.symbol == "INFY.NS" && it.holding.quantity == 5.0 }
            }
        }
        assertEquals(1280.0, afterCsvImport.holdings.first { it.holding.symbol == "RELIANCE.NS" }.holding.avgBuyPrice, 0.01)

        // Export CSV + re-import via codec
        val exportedCsv = vm.buildExportCsv()
        assertTrue(exportedCsv.contains("TS 1m"))
        assertTrue(exportedCsv.contains("RELIANCE.NS"))
        val exportedTickers = vm.buildExportTickers()
        assertTrue(exportedTickers.contains("RELIANCE") && exportedTickers.contains("INFY"))

        // Import plain ticker list including M&M and NSE: prefix
        vm.importPortfolioText("NSE:TCS, M&M")
        withTimeout(5_000L) {
            vm.uiState.first { s ->
                s.holdings.any { it.holding.symbol == "TCS.NS" } &&
                    s.holdings.any { it.holding.symbol == "M&M.NS" }
            }
        }

        // Cleanup
        listOf("RELIANCE.NS", "INFY.NS", "TCS.NS", "M&M.NS").forEach { vm.removeFromPortfolio(it) }
        withTimeout(5_000L) {
            vm.uiState.first { it.holdings.isEmpty() }
        }
        collectorJob.cancel()
    }

    @Test
    fun `attachPortfolioPdfBytes stores valid PDF in Room and filesDir and delete removes it`() = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val db = Room.inMemoryDatabaseBuilder(context, MarketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stockDao = db.stockSnapshotDao()
        val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, stockDao)
        val pdfRepo = PortfolioPdfRepository(context, db.portfolioPdfDao())
        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs,
            pdfRepository = pdfRepo
        )
        val collectorJob = launch(testDispatcher) { vm.uiState.collect {} }

        val pdfBytes = (
            "%PDF-1.4\n" +
                "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n" +
                "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n" +
                "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 200 300] >> endobj\n" +
                "trailer << /Root 1 0 R >>\n" +
                "%%EOF\n"
            ).toByteArray(Charsets.US_ASCII)

        vm.attachPortfolioPdfBytes("BrokerStatement.pdf", pdfBytes)
        val attachedState = withTimeout(5_000L) {
            vm.uiState.first { s -> s.attachedPdfs.any { it.fileName == "BrokerStatement.pdf" } }
        }
        val doc = attachedState.attachedPdfs.first { it.fileName == "BrokerStatement.pdf" }
        assertTrue(doc.pageCount >= 1)
        assertTrue(File(doc.localFilePath).exists())

        vm.deletePortfolioPdf(doc.id)
        withTimeout(5_000L) {
            vm.uiState.first { s -> s.attachedPdfs.none { it.id == doc.id } }
        }
        assertTrue(!File(doc.localFilePath).exists())
        collectorJob.cancel()
        db.close()
    }

    @Test
    fun `selectSortField sorts portfolio holdings by percentage gain, price, symbol, and toggles direction`() = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val stockFlow = MutableStateFlow(
            listOf(
                // RELIANCE: price 1350, buy 1000 -> +35% gain
                fakeStockEntity("RELIANCE", companyName = "Reliance Industries Ltd", close = 1350.0),
                // TCS: price 4010, buy 4000 -> +0.25% gain (highest price)
                fakeStockEntity("TCS", companyName = "Tata Consultancy Services", close = 4010.0),
                // INFY: price 900, buy 1000 -> -10% loss (lowest price, alphabetically first)
                fakeStockEntity("INFY", companyName = "Infosys Limited", close = 900.0)
            )
        )
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stockFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stockFlow.value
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
        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs
        )
        val collectorJob = launch(testDispatcher) { vm.uiState.collect {} }

        val universe = withTimeout(5_000L) {
            marketRepo.observeStocks().first { it.size == 3 }
        }
        val reliance = universe.first { it.metadata.ticker == "RELIANCE" }
        val tcs = universe.first { it.metadata.ticker == "TCS" }
        val infy = universe.first { it.metadata.ticker == "INFY" }

        vm.addStockToPortfolio(reliance, quantity = 10.0, avgBuyPrice = 1000.0)
        vm.addStockToPortfolio(tcs, quantity = 5.0, avgBuyPrice = 4000.0)
        vm.addStockToPortfolio(infy, quantity = 8.0, avgBuyPrice = 1000.0)

        withTimeout(5_000L) {
            vm.uiState.first { it.holdings.size == 3 }
        }

        // % Gain descending (+35%, +0.25%, -10%)
        vm.selectSortField(HoldingSortField.PERCENT_GAIN)
        val pctDesc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.PERCENT_GAIN && it.sortState.descending }
        }
        assertEquals(listOf("RELIANCE.NS", "TCS.NS", "INFY.NS"), pctDesc.holdings.map { it.holding.symbol })

        // % Gain ascending (-10%, +0.25%, +35%)
        vm.selectSortField(HoldingSortField.PERCENT_GAIN)
        val pctAsc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.PERCENT_GAIN && !it.sortState.descending }
        }
        assertEquals(listOf("INFY.NS", "TCS.NS", "RELIANCE.NS"), pctAsc.holdings.map { it.holding.symbol })

        // Price descending (4010, 1350, 900)
        vm.selectSortField(HoldingSortField.PRICE)
        val priceDesc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.PRICE && it.sortState.descending }
        }
        assertEquals(listOf("TCS.NS", "RELIANCE.NS", "INFY.NS"), priceDesc.holdings.map { it.holding.symbol })

        // Price ascending (900, 1350, 4010)
        vm.selectSortField(HoldingSortField.PRICE)
        val priceAsc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.PRICE && !it.sortState.descending }
        }
        assertEquals(listOf("INFY.NS", "RELIANCE.NS", "TCS.NS"), priceAsc.holdings.map { it.holding.symbol })

        // Symbol A-Z (INFY, RELIANCE, TCS)
        vm.selectSortField(HoldingSortField.SYMBOL)
        val symAsc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.SYMBOL && !it.sortState.descending }
        }
        assertEquals(listOf("INFY.NS", "RELIANCE.NS", "TCS.NS"), symAsc.holdings.map { it.holding.symbol })

        // Symbol Z-A (TCS, RELIANCE, INFY)
        vm.selectSortField(HoldingSortField.SYMBOL)
        val symDesc = withTimeout(5_000L) {
            vm.uiState.first { it.sortState.field == HoldingSortField.SYMBOL && it.sortState.descending }
        }
        assertEquals(listOf("TCS.NS", "RELIANCE.NS", "INFY.NS"), symDesc.holdings.map { it.holding.symbol })

        // Cleanup
        listOf("RELIANCE.NS", "TCS.NS", "INFY.NS").forEach { vm.removeFromPortfolio(it) }
        withTimeout(5_000L) {
            vm.uiState.first { it.holdings.isEmpty() }
        }
        collectorJob.cancel()
    }

    @Test
    fun `pdf upload extracts only verified NSE and BSE stocks, prevents duplicates, and supports selective add`() = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val db = Room.inMemoryDatabaseBuilder(context, MarketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stockDao = db.stockSnapshotDao()
        stockDao.upsertStocks(
            listOf(
                fakeStockEntity("RELIANCE", exchange = "NSE", companyName = "Reliance Industries Limited", mcapCr = 1_850_000L, close = 1350.0),
                fakeStockEntity("RELIANCE", exchange = "BSE", companyName = "Reliance Industries Limited", mcapCr = 1_850_000L, close = 1349.0),
                fakeStockEntity("TCS", exchange = "NSE", companyName = "Tata Consultancy Services Limited", mcapCr = 1_450_000L, close = 4010.0),
                fakeStockEntity("BSEONLY", exchange = "BSE", companyName = "Bombay Exclusive Enterprise Limited", mcapCr = 3_500L, close = 420.0)
            )
        )
        val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, stockDao)
        val pdfRepo = PortfolioPdfRepository(context, db.portfolioPdfDao())
        val vm = PortfolioViewModel(
            marketRepository = marketRepo,
            prefsRepository = prefs,
            pdfRepository = pdfRepo
        )
        val collectorJob = launch(testDispatcher) { vm.uiState.collect {} }

        val universe = withTimeout(5_000L) {
            marketRepo.observeStocks().first { it.size == 3 } // RELIANCE.BO deduplicated vs RELIANCE.NS
        }
        assertTrue(universe.any { it.metadata.symbol == "RELIANCE.NS" })
        assertTrue(universe.none { it.metadata.symbol == "RELIANCE.BO" })
        assertTrue(universe.any { it.metadata.symbol == "BSEONLY.BO" })

        // Pre-add TCS.BO to test canonical duplicate prevention vs NSE
        val tcsStock = universe.first { it.metadata.ticker == "TCS" }
        vm.addStockToPortfolio(
            tcsStock.copy(metadata = tcsStock.metadata.copy(symbol = "TCS.BO", exchange = "BSE")),
            quantity = 2.0,
            avgBuyPrice = 3950.0
        )
        withTimeout(5_000L) {
            vm.uiState.first { s -> s.holdings.any { it.holding.symbol == "TCS.NS" } }
        }

        // Synthetic PDF containing real symbols + company name + unverified FAKECORP
        val streamBody = "BT\n/F1 12 Tf\n1 0 0 1 40 520 Tm\n" +
            "(NSE:RELIANCE  10  1300.00) Tj\n" +
            "0 -20 Td (Bombay Exclusive Enterprise Limited  5  410.00) Tj\n" +
            "0 -20 Td (NSE:TCS  2  3950.00) Tj\n" +
            "0 -20 Td (NSE:FAKECORP  100  99.00) Tj\n" +
            "0 -20 Td (INVALIDXYZ  50  120.00) Tj\n" +
            "ET\n"
        val statementPdf = (
            "%PDF-1.4\n" +
                "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n" +
                "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n" +
                "3 0 obj << /Type /Page /Parent 2 0 R /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R /MediaBox [0 0 500 600] >> endobj\n" +
                "4 0 obj << /Length ${streamBody.length} >>\nstream\n" +
                streamBody +
                "endstream\nendobj\n" +
                "5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n" +
                "trailer << /Root 1 0 R >>\n%%EOF\n"
            ).toByteArray(Charsets.US_ASCII)

        vm.attachPortfolioPdfBytes("Demats.pdf", statementPdf)

        val previewState = withTimeout(5_000L) {
            vm.uiState.first { s ->
                val p = s.pdfExtractionPreview
                p != null && !p.isExtracting && p.extractedStocks.isNotEmpty()
            }
        }
        val preview = previewState.pdfExtractionPreview!!
        val extractedSymbols = preview.extractedStocks.map { it.stock.metadata.symbol }.toSet()
        assertEquals(setOf("RELIANCE.NS", "BSEONLY.BO", "TCS.NS"), extractedSymbols)
        assertTrue(preview.unverifiedSkippedCount >= 1)
        assertTrue(preview.extractedStocks.first { it.stock.metadata.symbol == "TCS.NS" }.alreadyInPortfolio)
        assertTrue(!preview.extractedStocks.first { it.stock.metadata.symbol == "RELIANCE.NS" }.alreadyInPortfolio)

        // Deselect BSEONLY.BO and add only selected (RELIANCE.NS)
        vm.toggleExtractedPdfStock("BSEONLY.BO")
        val toggledState = withTimeout(5_000L) {
            vm.uiState.first { s ->
                val p = s.pdfExtractionPreview
                p != null && "BSEONLY.BO" !in p.selectedSymbols
            }
        }
        assertTrue("RELIANCE.NS" in toggledState.pdfExtractionPreview!!.selectedSymbols)

        vm.addExtractedPdfStocks(addAllAvailable = false)
        val afterAddState = withTimeout(5_000L) {
            vm.uiState.first { s ->
                s.pdfExtractionPreview == null &&
                    s.holdings.any { it.holding.symbol == "RELIANCE.NS" }
            }
        }
        // Exactly TCS.NS + RELIANCE.NS (no BSEONLY.BO since unchecked, no duplicates, no FAKECORP)
        assertEquals(setOf("TCS.NS", "RELIANCE.NS"), afterAddState.holdings.map { it.holding.symbol }.toSet())

        // Cleanup
        afterAddState.holdings.forEach { vm.removeFromPortfolio(it.holding.symbol) }
        withTimeout(5_000L) { vm.uiState.first { it.holdings.isEmpty() } }
        collectorJob.cancel()
        db.close()
    }
}
