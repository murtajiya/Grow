package com.example.ui.viewmodel

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.OperationType
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.PortfolioAiService
import com.example.data.remote.handleFirestoreError
import com.example.data.remote.unwrapFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.data.repository.QuoteHub
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.ExtractedPdfStock
import com.example.domain.indicator.PortfolioAnalyticsEngine
import com.example.domain.indicator.PortfolioAnalyticsSnapshot
import com.example.domain.indicator.PortfolioBenchmarkOption
import com.example.domain.indicator.PortfolioCsvCodec
import com.example.domain.indicator.PortfolioPdfStockExtractor
import com.example.domain.indicator.ShareholdingScoreCalculator
import com.example.domain.indicator.UnmatchedPdfRow
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.QuickAiTake
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.HoldingSortField
import com.example.domain.model.HoldingSortState
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PortfolioPdfDocument
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreSummary
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotUiState
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioWidgetDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

sealed interface AiStockUiState {
    data object Idle : AiStockUiState
    data object Loading : AiStockUiState
    data class Success(val analysis: AiStockAnalysis) : AiStockUiState
    data class Error(val message: String) : AiStockUiState
}

sealed interface AiPortfolioUiState {
    data object Idle : AiPortfolioUiState
    data object Loading : AiPortfolioUiState
    data class Success(val review: AiPortfolioReview) : AiPortfolioUiState
    data class Error(val message: String) : AiPortfolioUiState
}

sealed interface QuickAiUiState {
    data class Idle(val cachedTake: QuickAiTake? = null) : QuickAiUiState
    data class Loading(val cachedTake: QuickAiTake? = null) : QuickAiUiState
    data class Success(val take: QuickAiTake) : QuickAiUiState
    data class Error(val message: String, val cachedTake: QuickAiTake? = null) : QuickAiUiState
}

@Stable
data class PortfolioHoldingUi(
    val holding: PortfolioHolding,
    val stock: IntradayStock?,
    val aiState: AiStockUiState = AiStockUiState.Idle,
    val swotState: SwotUiState = SwotUiState.Idle,
    val shareholdingPdf: ShareholdingPdfMetric? = null,
    val shareholdingScore: ShareholdingScoreSummary = ShareholdingScoreSummary()
) {
    val investedValue: Double
        get() {
            val buy = if (holding.avgBuyPrice > 0.0) holding.avgBuyPrice else (stock?.lastPrice ?: 0.0)
            return buy * holding.quantity
        }

    val currentValue: Double
        get() = (stock?.lastPrice ?: holding.avgBuyPrice) * holding.quantity

    val pnl: Double
        get() = currentValue - investedValue

    val pnlPercent: Double
        get() = if (investedValue > 0.0) (pnl / investedValue) * 100.0 else 0.0
}

private data class PortfolioSyncMeta(
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null,
    val actionFeedback: String? = null
)

private data class PortfolioPnlHistoryState(
    val candlesBySymbol: Map<String, List<OhlcCandle>> = emptyMap(),
    val isLoading: Boolean = false
)

private data class PortfolioBaseData(
    val stocks: List<IntradayStock>,
    val holdings: List<PortfolioHolding>,
    val sortState: HoldingSortState
)

private data class PortfolioHoldingsSnapshot(
    val isMarketLoading: Boolean,
    val universeCount: Int,
    val holdings: List<PortfolioHoldingUi>,
    val sortState: HoldingSortState,
    val portfolioSymbols: Set<String>,
    val totalInvested: Double,
    val totalCurrentValue: Double,
    val totalPnl: Double,
    val totalPnlPercent: Double,
    val avgFundamentalScore: Int
)

data class PdfExtractionPreviewState(
    val document: PortfolioPdfDocument? = null,
    val isExtracting: Boolean = false,
    val extractedStocks: List<ExtractedPdfStock> = emptyList(),
    val selectedSymbols: Set<String> = emptySet(),
    val unmatchedRows: List<UnmatchedPdfRow> = emptyList(),
    val availableUniverse: List<IntradayStock> = emptyList(),
    val unverifiedSkippedCount: Int = 0,
    val errorMessage: String? = null
)

@Stable
data class PortfolioUiState(
    val isMarketLoading: Boolean = true,
    val searchQuery: String = "",
    val searchResults: List<IntradayStock> = emptyList(),
    val holdings: List<PortfolioHoldingUi> = emptyList(),
    val sortState: HoldingSortState = HoldingSortState(),
    val portfolioSymbols: Set<String> = emptySet(),
    val universeCount: Int = 0,
    val totalInvested: Double = 0.0,
    val totalCurrentValue: Double = 0.0,
    val totalPnl: Double = 0.0,
    val totalPnlPercent: Double = 0.0,
    val avgFundamentalScore: Int = 0,
    val portfolioAiState: AiPortfolioUiState = AiPortfolioUiState.Idle,
    val attachedPdfs: List<PortfolioPdfDocument> = emptyList(),
    val pdfExtractionPreview: PdfExtractionPreviewState? = null,
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null,
    val actionFeedback: String? = null,
    val pnlHistoryCandlesBySymbol: Map<String, List<OhlcCandle>> = emptyMap(),
    val isLoadingPnlHistory: Boolean = false,
    val isSearchingRemote: Boolean = false
)

class PortfolioViewModel(
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    private val currentUserId: String? = null,
    private val aiService: PortfolioAiService = PortfolioAiRepository(),
    private val pdfRepository: PortfolioPdfRepository? = null,
    private val swotRepository: SwotAnalysisRepository = SwotAnalysisRepository(),
    private val enrichmentRepository: StockEnrichmentRepository = StockEnrichmentRepository(),
    private val quoteHub: QuoteHub? = null
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val sortStateFlow = MutableStateFlow(HoldingSortState())
    private val stockAiStatesFlow = MutableStateFlow<Map<String, AiStockUiState>>(emptyMap())
    private val stockSwotStatesFlow = MutableStateFlow<Map<String, SwotUiState>>(emptyMap())
    private val portfolioAiStateFlow = MutableStateFlow<AiPortfolioUiState>(AiPortfolioUiState.Idle)
    private val syncMetaFlow = MutableStateFlow(PortfolioSyncMeta())
    private val pdfExtractionPreviewFlow = MutableStateFlow<PdfExtractionPreviewState?>(null)
    private val liveQuoteOverridesFlow = MutableStateFlow<Map<String, IntradayStock>>(emptyMap())
    private val pnlHistoryStateFlow = MutableStateFlow(PortfolioPnlHistoryState())
    private val remoteSearchResultsFlow = MutableStateFlow<List<IntradayStock>>(emptyList())
    private val isSearchingRemoteFlow = MutableStateFlow(false)
    private val selectedBenchmarkFlow = MutableStateFlow(PortfolioBenchmarkOption.NIFTY_50)
    private val riskFreeRatePctFlow = MutableStateFlow(com.example.domain.indicator.DEFAULT_RISK_FREE_RATE_PCT)
    private val benchmarkCandlesFlow = MutableStateFlow<Map<String, List<OhlcCandle>>>(emptyMap())
    private val quickAiStatesFlow = MutableStateFlow<Map<String, QuickAiUiState>>(emptyMap())
    private val requestedBenchmarkSymbols = ConcurrentHashMap.newKeySet<String>()
    private var pdfExtractionJob: Job? = null
    private var liveQuotePollingJob: Job? = null
    private var pnlHistorySyncJob: Job? = null
    private var benchmarkHistoryJob: Job? = null
    private var cloudSyncJob: Job? = null

    private val initialPortfolioUiState: PortfolioUiState = PortfolioUiState(isMarketLoading = true)

    @Volatile
    private var latestHoldings: List<PortfolioHolding> = emptyList()
    @Volatile
    private var latestStocks: List<IntradayStock> = emptyList()

    // Protects recent local mutations from being overwritten by stale cloud snapshot emissions
    private val pendingUpserts = ConcurrentHashMap<String, PortfolioHolding>()
    private val pendingDeletes: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Coordinates automatic AI + SWOT generation and meaningful-change updates without duplicate calls
    private val autoAnalysisSemaphore = Semaphore(3)
    private val autoInFlightKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val lastAnalyzedSignalByKey = ConcurrentHashMap<String, String>()
    private val pendingAutoAnalyzeSymbols: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val baseDataFlow = combine(
        marketRepository.observeStocks(),
        prefsRepository.portfolioHoldings,
        sortStateFlow
    ) { stocks, holdings, sortState ->
        latestStocks = stocks
        latestHoldings = holdings
        PortfolioBaseData(stocks, holdings, sortState)
    }
        .conflate()
        .distinctUntilChanged()

    private val attachedPdfsFlow = pdfRepository?.observePdfs() ?: flowOf(emptyList())
    private val pdfMetaFlow = combine(
        attachedPdfsFlow,
        pdfExtractionPreviewFlow
    ) { pdfs, preview ->
        pdfs to preview
    }
    private val pdfAndPnlHistoryFlow = combine(
        pdfMetaFlow,
        pnlHistoryStateFlow
    ) { pdfMeta, pnlHistory ->
        pdfMeta to pnlHistory
    }

    private val stockAiCombinedFlow = combine(
        stockAiStatesFlow,
        stockSwotStatesFlow,
        swotRepository.observeCachedSwotMap()
    ) { aiMap, swotOverrides, cachedSwots ->
        Triple(aiMap, swotOverrides, cachedSwots)
    }

    private val liveQuoteAndPdfFlow = combine(
        liveQuoteOverridesFlow,
        enrichmentRepository.shareholdingPdfBySymbol
    ) { liveOverrides, pdfMap ->
        liveOverrides to pdfMap
    }
        .conflate()
        .distinctUntilChanged()

    // Decoupled from searchQueryFlow so typing never re-runs full 5,000+ stock matching
    private val holdingsSnapshotFlow = combine(
        baseDataFlow,
        stockAiCombinedFlow,
        liveQuoteAndPdfFlow
    ) { base, aiCombined, liveAndPdf ->
        val (stockAiMap, swotOverrides, cachedSwots) = aiCombined
        val (liveOverrides, pdfMap) = liveAndPdf
        val holdingItems = buildHoldingUiList(
            holdings = base.holdings,
            stocks = base.stocks,
            stockAiMap = stockAiMap,
            sortState = base.sortState,
            swotOverrides = swotOverrides,
            cachedSwots = cachedSwots,
            liveOverrides = liveOverrides,
            shareholdingPdfMap = pdfMap
        )
        val totalInvested = holdingItems.sumOf { it.investedValue }
        val totalCurrent = holdingItems.sumOf { it.currentValue }
        val totalPnl = totalCurrent - totalInvested
        val totalPnlPct = if (totalInvested > 0.0) (totalPnl / totalInvested) * 100.0 else 0.0
        val resolvedStocks = holdingItems.mapNotNull { it.stock }
        val avgFs = if (resolvedStocks.isNotEmpty()) {
            resolvedStocks.map { it.fundamentalSummary.fundamentalScore }.average().toInt()
        } else {
            0
        }
        val portfolioSymbolSet = buildSet {
            holdingItems.forEach { item ->
                add(item.holding.symbol.uppercase())
                item.stock?.metadata?.symbol?.let { add(it.uppercase()) }
            }
        }
        PortfolioHoldingsSnapshot(
            isMarketLoading = base.stocks.isEmpty() && liveOverrides.isEmpty(),
            universeCount = base.stocks.size,
            holdings = holdingItems,
            sortState = base.sortState,
            portfolioSymbols = portfolioSymbolSet,
            totalInvested = totalInvested,
            totalCurrentValue = totalCurrent,
            totalPnl = totalPnl,
            totalPnlPercent = totalPnlPct,
            avgFundamentalScore = avgFs
        )
    }.flowOn(Dispatchers.Default)
        .conflate()
        .distinctUntilChanged()

    // Dedicated lightweight search pipeline so keystrokes filter local universe immediately
    // while remoteSearchResultsFlow merges newly resolved IPO/newly-listed matches seamlessly.
    private val searchStateFlow = combine(
        marketRepository.observeStocks(),
        remoteSearchResultsFlow,
        searchQueryFlow,
        isSearchingRemoteFlow
    ) { stocks, remoteResults, query, isSearchingRemote ->
        val merged = if (remoteResults.isEmpty()) {
            stocks
        } else {
            ExchangeDeduplicator.deduplicateDomainStocks(stocks + remoteResults)
        }
        Triple(query, filterUniverseForSearch(merged, query), isSearchingRemote)
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<PortfolioUiState> = combine(
        holdingsSnapshotFlow,
        searchStateFlow,
        portfolioAiStateFlow,
        syncMetaFlow,
        pdfAndPnlHistoryFlow
    ) { holdingsSnapshot, searchTriple, portfolioAi, syncMeta, pdfAndHistory ->
        val (query, searchResults, isSearchingRemote) = searchTriple
        val (pdfMeta, pnlHistory) = pdfAndHistory
        val (attachedPdfs, extractionPreview) = pdfMeta
        PortfolioUiState(
            isMarketLoading = holdingsSnapshot.isMarketLoading,
            searchQuery = query,
            searchResults = searchResults,
            holdings = holdingsSnapshot.holdings,
            sortState = holdingsSnapshot.sortState,
            portfolioSymbols = holdingsSnapshot.portfolioSymbols,
            universeCount = holdingsSnapshot.universeCount,
            totalInvested = holdingsSnapshot.totalInvested,
            totalCurrentValue = holdingsSnapshot.totalCurrentValue,
            totalPnl = holdingsSnapshot.totalPnl,
            totalPnlPercent = holdingsSnapshot.totalPnlPercent,
            avgFundamentalScore = holdingsSnapshot.avgFundamentalScore,
            portfolioAiState = portfolioAi,
            attachedPdfs = attachedPdfs,
            pdfExtractionPreview = extractionPreview,
            isCloudSynced = syncMeta.isCloudSynced,
            cloudSyncError = syncMeta.cloudSyncError,
            actionFeedback = syncMeta.actionFeedback,
            pnlHistoryCandlesBySymbol = pnlHistory.candlesBySymbol,
            isLoadingPnlHistory = pnlHistory.isLoading,
            isSearchingRemote = isSearchingRemote
        )
    }.flowOn(Dispatchers.Default)
        .conflate()
        .distinctUntilChanged()
        .catch { e ->
            Log.w(TAG, "Portfolio uiState error: ${e.message}")
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = initialPortfolioUiState
        )

    /**
     * Computed ONCE on [Dispatchers.Default] strictly when Room universe, holdings, cached daily
     * candles, or selected benchmark changes — completely isolated from live QuoteHub ticks so
     * scrolling & live ticking stay lag-free.
     */
    fun setRiskFreeRatePct(ratePct: Double) {
        val clamped = ratePct.coerceIn(0.0, 25.0)
        if (!clamped.isFinite()) return
        riskFreeRatePctFlow.value = clamped
    }

    val portfolioAnalytics: StateFlow<PortfolioAnalyticsSnapshot> = combine(
        baseDataFlow.map { it.stocks to it.holdings }.distinctUntilChanged { old, new ->
            old.second == new.second && old.first.size == new.first.size &&
                (old.first.isEmpty() && new.first.isEmpty() || old.first === new.first)
        },
        pnlHistoryStateFlow.map { it.candlesBySymbol },
        benchmarkCandlesFlow,
        selectedBenchmarkFlow,
        riskFreeRatePctFlow
    ) { (stocks, holdings), stockCandles, benchCandles, benchmark, rfPct ->
        val matched = indexStocksForHoldings(holdings, stocks, emptyMap())
        val holdingUiList = holdings.map { h ->
            val ticker = ExchangeDeduplicator.normalizeTicker(h.symbol, h.symbol)
            val stock = matched.bySymbol[h.symbol.uppercase()] ?: matched.byTicker[ticker]
            PortfolioHoldingUi(holding = h, stock = stock)
        }
        PortfolioAnalyticsEngine.compute(
            holdings = holdingUiList,
            universeStocks = stocks,
            candlesBySymbol = stockCandles,
            benchmarkCandlesBySymbol = benchCandles,
            deepDataBySymbol = enrichmentRepository.getAllCachedDeepFinancialData(),
            selectedBenchmark = benchmark,
            riskFreeRatePct = rfPct
        )
    }.flowOn(Dispatchers.Default)
        .catch { e ->
            Log.w(TAG, "Portfolio analytics error: ${e.message}")
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PortfolioAnalyticsSnapshot()
        )

    val quickAiStates: StateFlow<Map<String, QuickAiUiState>> = quickAiStatesFlow

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { swotRepository.preloadCache() }
                .onFailure { if (it is CancellationException) throw it }
            runCatching {
                val store = com.example.data.local.AiStockCacheStore.getSharedOrNull()
                val cachedAi = store?.getAllFreshStockAnalyses().orEmpty()
                if (cachedAi.isNotEmpty()) {
                    stockAiStatesFlow.update { existing ->
                        val merged = LinkedHashMap(existing)
                        cachedAi.forEach { (sym, analysis) ->
                            merged.putIfAbsent(sym, AiStockUiState.Success(analysis))
                        }
                        merged
                    }
                }
                val cachedQuick = store?.getAllQuickTakes().orEmpty()
                if (cachedQuick.isNotEmpty()) {
                    quickAiStatesFlow.update { existing ->
                        val merged = LinkedHashMap(existing)
                        cachedQuick.forEach { (normKey, take) ->
                            merged.putIfAbsent(normKey, QuickAiUiState.Success(take))
                        }
                        merged
                    }
                }
                val cachedReview = store?.getCachedPortfolioReview()
                if (cachedReview != null && portfolioAiStateFlow.value is AiPortfolioUiState.Idle) {
                    portfolioAiStateFlow.value = AiPortfolioUiState.Success(cachedReview)
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
        startPortfolioLiveQuoteSync()
        startPortfolioPnlHistorySync()
        startBenchmarkHistoryOneShotSync()
        startPortfolioRemoteSearch()
        if (cloudSyncRepository != null && currentUserId != null) {
            startRealtimeCloudSync(cloudSyncRepository, currentUserId)
        }
    }

    fun setSelectedBenchmark(option: PortfolioBenchmarkOption) {
        selectedBenchmarkFlow.value = option
    }

    fun runQuickAiForStock(symbol: String) {
        val normKey = com.example.data.local.AiStockCacheStore.normalizeKey(symbol)
        val existing = quickAiStatesFlow.value[normKey]
        if (existing is QuickAiUiState.Loading) return
        val cachedTake = when (existing) {
            is QuickAiUiState.Success -> existing.take
            is QuickAiUiState.Error -> existing.cachedTake
            is QuickAiUiState.Idle -> existing.cachedTake
            else -> null
        }
        val row = portfolioAnalytics.value.rowsBySymbol[symbol.uppercase()]
            ?: portfolioAnalytics.value.valuationRows.firstOrNull {
                com.example.data.local.AiStockCacheStore.normalizeKey(it.symbol) == normKey
            } ?: return

        runQuickAiForExternalRow(row)
    }

    fun runQuickAiForExternalRow(row: com.example.domain.indicator.StockValuationRow) {
        val normKey = com.example.data.local.AiStockCacheStore.normalizeKey(row.symbol)
        val existing = quickAiStatesFlow.value[normKey]
        if (existing is QuickAiUiState.Loading) return
        val cachedTake = when (existing) {
            is QuickAiUiState.Success -> existing.take
            is QuickAiUiState.Error -> existing.cachedTake
            is QuickAiUiState.Idle -> existing.cachedTake
            else -> null
        }

        quickAiStatesFlow.update { it + (normKey to QuickAiUiState.Loading(cachedTake)) }
        viewModelScope.launch {
            val result = aiService.quickAnalyzeStock(
                symbol = row.symbol,
                ticker = row.ticker,
                summaryJson = row.toCompactAiSummaryJson()
            )
            result.fold(
                onSuccess = { take ->
                    quickAiStatesFlow.update { it + (normKey to QuickAiUiState.Success(take)) }
                },
                onFailure = { err ->
                    quickAiStatesFlow.update {
                        it + (normKey to QuickAiUiState.Error(err.localizedMessage ?: "Quick AI failed", cachedTake))
                    }
                }
            )
        }
    }

    /**
     * One-shot loader for Nifty 50, Sensex, and holdings' mapped sectoral index daily candles.
     * Checks local RAM/Room cache first (0 network calls). Fetches each missing symbol at most ONCE
     * per session — zero polling during live market hours.
     */
    private fun startBenchmarkHistoryOneShotSync() {
        viewModelScope.launch {
            combine(
                prefsRepository.portfolioHoldings.map { it.map { h -> h.symbol.uppercase() }.distinct().sorted() }.distinctUntilChanged(),
                baseDataFlow.map { it.stocks.isNotEmpty() }.distinctUntilChanged()
            ) { holdingsSymbols, hasUniverse ->
                holdingsSymbols to hasUniverse
            }.collect { (holdingsSymbols, _) ->
                if (holdingsSymbols.isEmpty()) return@collect
                benchmarkHistoryJob?.cancel()
                benchmarkHistoryJob = viewModelScope.launch(Dispatchers.IO) {
                    val matched = indexStocksForHoldings(latestHoldings, latestStocks, emptyMap())
                    val holdingUiList = latestHoldings.map { h ->
                        val ticker = ExchangeDeduplicator.normalizeTicker(h.symbol, h.symbol)
                        PortfolioHoldingUi(h, matched.bySymbol[h.symbol.uppercase()] ?: matched.byTicker[ticker])
                    }
                    val targetSymbols = PortfolioAnalyticsEngine.sectorIndexYahooSymbolsForHoldings(holdingUiList)
                    val current = benchmarkCandlesFlow.value
                    val loaded = LinkedHashMap<String, List<OhlcCandle>>(current)
                    var changed = false
                    for (sym in targetSymbols) {
                        if (loaded[sym]?.size ?: 0 >= 20) continue
                        val cached = runCatching { marketRepository.getCachedDailyCandlesForSr(sym) }.getOrNull().orEmpty()
                        if (cached.size >= 20) {
                            loaded[sym] = cached
                            changed = true
                            continue
                        }
                        if (!requestedBenchmarkSymbols.add(sym)) continue
                        val fetched = runCatching {
                            marketRepository.fetchCandlesForTimeframe(sym, ChartTimeframe.D1).getOrNull().orEmpty()
                        }.getOrDefault(emptyList())
                        if (fetched.isNotEmpty()) {
                            loaded[sym] = fetched
                            changed = true
                        }
                    }
                    // Cache-only alias/fallback index lookup (0 extra network calls)
                    for (aliasSym in PortfolioAnalyticsEngine.CACHE_ONLY_FALLBACK_INDEX_SYMBOLS) {
                        if (loaded[aliasSym]?.size ?: 0 >= 2) continue
                        val cached = runCatching { marketRepository.getCachedDailyCandlesForSr(aliasSym) }.getOrNull().orEmpty()
                        if (cached.size >= 2) {
                            loaded[aliasSym] = cached
                            changed = true
                        }
                    }
                    if (changed) {
                        benchmarkCandlesFlow.value = loaded
                    }
                }
            }
        }
    }

    private fun startPortfolioRemoteSearch() {
        viewModelScope.launch {
            searchQueryFlow
                .map { it.trim() }
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (query.length < 2) {
                        remoteSearchResultsFlow.value = emptyList()
                        isSearchingRemoteFlow.value = false
                        return@collectLatest
                    }
                    isSearchingRemoteFlow.value = true
                    try {
                        delay(280L)
                        val resolved = runCatching {
                            withTimeoutOrNull(5_500L) {
                                marketRepository.searchAndResolveStocks(query)
                            }
                        }.getOrNull().orEmpty()
                        remoteSearchResultsFlow.value = resolved
                    } catch (e: CancellationException) {
                        throw e
                    } finally {
                        if (searchQueryFlow.value.trim() == query) {
                            isSearchingRemoteFlow.value = false
                        }
                    }
                }
        }
    }

    /**
     * Fetches daily OHLC candles (1Y) for current portfolio holdings to power the Vico
     * cumulative P&L growth chart. Caches fetched symbols across minor holding edits and
     * only fetches newly added symbols.
     */
    private fun startPortfolioPnlHistorySync() {
        viewModelScope.launch {
            prefsRepository.portfolioHoldings
                .map { holdings ->
                    holdings.map { it.symbol.uppercase() }.distinct().sorted()
                }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Portfolio P&L history observer error: ${e.message}")
                }
                .collect { symbols ->
                    pnlHistorySyncJob?.cancel()
                    if (symbols.isEmpty()) {
                        pnlHistoryStateFlow.value = PortfolioPnlHistoryState()
                        return@collect
                    }

                    val symbolSet = symbols.toSet()
                    val retained = pnlHistoryStateFlow.value.candlesBySymbol.filterKeys { it in symbolSet }
                    val missing = symbols.filter { it !in retained }
                    if (missing.isEmpty()) {
                        pnlHistoryStateFlow.value = PortfolioPnlHistoryState(
                            candlesBySymbol = retained,
                            isLoading = false
                        )
                        return@collect
                    }

                    pnlHistoryStateFlow.value = PortfolioPnlHistoryState(
                        candlesBySymbol = retained,
                        isLoading = true
                    )

                    pnlHistorySyncJob = viewModelScope.launch(Dispatchers.IO) {
                        try {
                            val semaphore = Semaphore(4)
                            val fetched = ConcurrentHashMap<String, List<OhlcCandle>>()
                            coroutineScope {
                                missing.forEach { sym ->
                                    launch {
                                        semaphore.withPermit {
                                            val result = runCatching {
                                                marketRepository.fetchCandlesForTimeframe(sym, ChartTimeframe.D1)
                                            }.getOrNull()
                                            val candles = result?.getOrNull().orEmpty()
                                            if (candles.isNotEmpty()) {
                                                fetched[sym] = candles
                                            }
                                        }
                                    }
                                }
                            }
                            pnlHistoryStateFlow.update { current ->
                                val merged = LinkedHashMap<String, List<OhlcCandle>>(current.candlesBySymbol.size + fetched.size)
                                merged.putAll(current.candlesBySymbol.filterKeys { it in symbolSet })
                                for ((sym, candles) in fetched) {
                                    if (sym in symbolSet) {
                                        merged[sym] = candles
                                    }
                                }
                                PortfolioPnlHistoryState(
                                    candlesBySymbol = merged,
                                    isLoading = false
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Portfolio P&L history fetch error: ${e.message}")
                            pnlHistoryStateFlow.update { it.copy(isLoading = false) }
                        }
                    }
                }
        }
    }

    /**
     * Stale-while-revalidate real-time quote sync for Portfolio holdings backed by the single
     * app-wide [QuoteHub]. Hydrates immediately from in-memory cache at 0ms, triggers a single
     * Shareholding PDF (F%) hydration + QuoteHub poll, and observes [QuoteHub.quotes] with zero
     * separate per-screen polling loop.
     */
    private fun startPortfolioLiveQuoteSync() {
        viewModelScope.launch {
            prefsRepository.portfolioHoldings
                .map { holdings ->
                    holdings.mapTo(LinkedHashSet(holdings.size * 2)) { it.symbol.uppercase() }
                }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Portfolio live sync observer error: ${e.message}")
                }
                .collect { symbols ->
                    liveQuotePollingJob?.cancel()
                    if (symbols.isEmpty()) {
                        liveQuoteOverridesFlow.value = emptyMap()
                        return@collect
                    }

                    // 1. Instant stale-while-revalidate hydration from cache (0ms, non-blocking)
                    val cached = marketRepository.getCachedStocksForSymbols(symbols)
                    if (cached.isNotEmpty()) {
                        mergeLiveQuoteOverrides(cached)
                    }

                    // 2. Live AR (24h Room TTL) + Shareholding PDF (F%) hydration + QuoteHub stream
                    liveQuotePollingJob = viewModelScope.launch(Dispatchers.IO) {
                        launch {
                            runCatching {
                                enrichmentRepository.fetchLiveAnalystRatingsBatch(
                                    symbols = symbols.toList(),
                                    maxConcurrency = 3,
                                    maxBatchSize = 30,
                                    forceRefresh = false
                                )
                            }.onFailure { e ->
                                if (e is CancellationException) throw e
                            }
                        }
                        launch {
                            runCatching {
                                marketRepository.hydrateUvgeFromCachedCandles(symbols.toList())
                            }
                        }
                        if (!prefsRepository.getCachedDataSaverEnabledSync()) {
                            launch {
                                runCatching {
                                    enrichmentRepository.hydrateShareholdingPdfBatch(
                                        symbols = symbols.toList(),
                                        maxConcurrency = 3,
                                        maxBatchSize = 10
                                    )
                                }.onFailure { e ->
                                    if (e is CancellationException) throw e
                                }
                            }
                        }
                        if (quoteHub != null) {
                            val marketOpen = com.example.util.MarketHoursUtil.isIndianMarketOpen()
                            quoteHub.triggerImmediatePoll(extraSymbols = symbols, forceRefresh = marketOpen)
                            launch {
                                while (true) {
                                    kotlinx.coroutines.delay(12_000L)
                                    if (!com.example.GrowApplication.isActivePollingAllowed()) continue
                                    if (!com.example.util.MarketHoursUtil.isIndianMarketOpen()) continue
                                    if (prefsRepository.getCachedDataSaverEnabledSync()) continue
                                    quoteHub.triggerImmediatePoll(extraSymbols = symbols, forceRefresh = false)
                                }
                            }
                            val targetTickers = symbols.mapTo(HashSet(symbols.size * 2)) {
                                ExchangeDeduplicator.normalizeTicker(it, it)
                            }
                            quoteHub.quotes.collect { quoteMap ->
                                val byExactOrTicker = ArrayList<IntradayStock>(symbols.size)
                                val seenSym = HashSet<String>(symbols.size * 2)
                                for (sym in symbols) {
                                    quoteMap[sym]?.let { s ->
                                        if (seenSym.add(s.metadata.symbol)) byExactOrTicker.add(s)
                                    }
                                }
                                if (byExactOrTicker.size < symbols.size) {
                                    for (stock in quoteMap.values) {
                                        val norm = ExchangeDeduplicator.normalizeTicker(
                                            stock.metadata.ticker,
                                            stock.metadata.symbol
                                        )
                                        if (norm in targetTickers && seenSym.add(stock.metadata.symbol)) {
                                            byExactOrTicker.add(stock)
                                        }
                                    }
                                }
                                if (byExactOrTicker.isNotEmpty()) {
                                    mergeLiveQuoteOverrides(byExactOrTicker)
                                }
                            }
                        } else {
                            // Standalone unit-test fallback when QuoteHub is not injected
                            revalidatePortfolioSymbols(symbols, forceRefresh = true)
                        }
                    }
                }
        }
    }

    @Volatile
    private var lastTabActivationSyncMillis: Long = 0L

    @Volatile
    private var lastTabActivationSymbolsHash: Int = 0

    fun onTabBecameActive() {
        val currentSymbols = latestHoldings.mapTo(LinkedHashSet(latestHoldings.size * 2)) {
            it.symbol.trim().uppercase()
        }
        if (currentSymbols.isEmpty()) return
        val now = System.currentTimeMillis()
        val symHash = currentSymbols.hashCode()
        val withinCooldown = symHash == lastTabActivationSymbolsHash &&
            (now - lastTabActivationSyncMillis) < 25_000L
        if (quoteHub != null) {
            quoteHub.setActiveTab(QuoteHub.ActiveTab.PORTFOLIO, currentSymbols)
            if (withinCooldown) return
            lastTabActivationSyncMillis = now
            lastTabActivationSymbolsHash = symHash
            val marketOpen = com.example.util.MarketHoursUtil.isIndianMarketOpen(now)
            quoteHub.triggerImmediatePoll(extraSymbols = currentSymbols, forceRefresh = marketOpen)
        } else {
            if (withinCooldown) return
            lastTabActivationSyncMillis = now
            lastTabActivationSymbolsHash = symHash
            viewModelScope.launch(Dispatchers.IO) {
                revalidatePortfolioSymbols(currentSymbols, forceRefresh = true)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                enrichmentRepository.fetchLiveAnalystRatingsBatch(
                    symbols = currentSymbols.toList(),
                    maxConcurrency = 3,
                    maxBatchSize = 30,
                    forceRefresh = false
                )
            }
            runCatching {
                marketRepository.hydrateUvgeFromCachedCandles(currentSymbols.toList())
            }
        }
    }

    private suspend fun revalidatePortfolioSymbols(
        symbols: Set<String>,
        forceRefresh: Boolean
    ) {
        if (symbols.isEmpty()) return
        val fresh = runCatching {
            marketRepository.refreshSymbolsFast(
                symbols = symbols,
                forceRefresh = forceRefresh
            )
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            emptyList()
        }
        if (fresh.isNotEmpty()) {
            mergeLiveQuoteOverrides(fresh)
        }
    }

    private fun mergeLiveQuoteOverrides(stocks: List<IntradayStock>) {
        if (stocks.isEmpty()) return
        liveQuoteOverridesFlow.update { current ->
            val updated = LinkedHashMap<String, IntradayStock>(current.size + stocks.size * 2)
            updated.putAll(current)
            for (stock in stocks) {
                val symKey = stock.metadata.symbol.uppercase()
                val existing = updated[symKey]
                if (existing == null || stock.lastUpdatedMillis >= existing.lastUpdatedMillis) {
                    updated[symKey] = stock
                }
            }
            updated
        }
    }

    /**
     * Watches live FS/TS updates for portfolio holdings and automatically triggers AI + SWOT
     * updates when:
     * 1) A newly added holding resolves its live market quote/FS/TS, or
     * 2) Meaningful new FS or TS rating band changes arrive for an already-analyzed holding.
     * Minor intraday price ticks do not trigger API calls.
     */
    private fun startMeaningfulChangeAutoUpdateObserver() {
        viewModelScope.launch {
            combine(
                marketRepository.observeStocks(),
                prefsRepository.portfolioHoldings,
                liveQuoteOverridesFlow
            ) { stocks, holdings, liveOverrides ->
                if ((stocks.isEmpty() && liveOverrides.isEmpty()) || holdings.isEmpty()) {
                    emptyMap<String, Pair<IntradayStock, PortfolioHolding>>()
                } else {
                    val matched = indexStocksForHoldings(holdings, stocks, liveOverrides)
                    buildMap {
                        for (h in holdings) {
                            val upper = h.symbol.uppercase()
                            val ticker = ExchangeDeduplicator.normalizeTicker(upper, upper)
                            val stock = matched.bySymbol[upper] ?: matched.byTicker[ticker] ?: continue
                            val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(stock)
                            putIfAbsent(canonicalKey, stock to h)
                        }
                    }
                }
            }
                .flowOn(Dispatchers.Default)
                .distinctUntilChanged { old, new ->
                    if (old.keys != new.keys) return@distinctUntilChanged false
                    old.all { (key, pair) ->
                        val newPair = new[key] ?: return@all false
                        meaningfulStockSignalSignature(pair.first) == meaningfulStockSignalSignature(newPair.first)
                    }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Auto-analysis observer error: ${e.message}")
                }
                .collect { resolvedMap ->
                    for ((canonicalKey, pair) in resolvedMap) {
                        val (stock, holding) = pair
                        val sig = meaningfulStockSignalSignature(stock)
                        val symUpper = stock.metadata.symbol.uppercase()
                        val holdingSymUpper = holding.symbol.uppercase()
                        val wasPendingNew = pendingAutoAnalyzeSymbols.remove(symUpper) ||
                            pendingAutoAnalyzeSymbols.remove(holdingSymUpper) ||
                            pendingAutoAnalyzeSymbols.remove(canonicalKey)
                        val previousSig = lastAnalyzedSignalByKey[canonicalKey]
                        val hasExistingAi = stockAiStatesFlow.value[stock.metadata.symbol] is AiStockUiState.Success
                        val hasExistingSwot = stockSwotStatesFlow.value[canonicalKey] is SwotUiState.Success ||
                            swotRepository.getMemoryCachedSwot(stock.metadata.symbol, stock.metadata.companyName) != null

                        when {
                            wasPendingNew -> {
                                scheduleAutoAnalysisForHolding(
                                    stock = stock,
                                    holding = holding,
                                    forceRefresh = false
                                )
                            }
                            previousSig != null && previousSig != sig -> {
                                // Meaningful FS/TS change detected -> automatically refresh analysis
                                scheduleAutoAnalysisForHolding(
                                    stock = stock,
                                    holding = holding,
                                    forceRefresh = false
                                )
                            }
                            previousSig == null && (hasExistingAi || hasExistingSwot) -> {
                                lastAnalyzedSignalByKey[canonicalKey] = sig
                            }
                        }
                    }
                }
        }
    }

    fun retryCloudSync() {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        syncRepo.clearBackoff()
        syncMetaFlow.update { it.copy(cloudSyncError = null) }
        startRealtimeCloudSync(syncRepo, uid, forceRefreshToken = true)
    }

    private fun startRealtimeCloudSync(
        syncRepo: CloudSyncRepository,
        userId: String,
        forceRefreshToken: Boolean = false
    ) {
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch(Dispatchers.IO) {
            val authReady = syncRepo.awaitValidAuthUser(
                expectedUserId = userId,
                forceRefreshToken = forceRefreshToken
            )
            if (!authReady) {
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = false,
                        cloudSyncError = "Auth token not ready for users/$userId/portfolio — tap Retry Sync"
                    )
                }
                return@launch
            }

            try {
                val localHoldings = prefsRepository.portfolioHoldings.first()
                if (pendingUpserts.isEmpty() && pendingDeletes.isEmpty()) {
                    latestHoldings = localHoldings
                }
                syncRepo.seedPortfolioFromLocalIfNeeded(userId, localHoldings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = false,
                        cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                            "users/$userId/portfolio",
                            e
                        )
                    )
                }
            }

            syncRepo.observePortfolioHoldings(userId)
                .catch { error ->
                    val firestoreErr = unwrapFirestoreError(error)
                    if (firestoreErr == null && error is CancellationException) throw error
                    val root = firestoreErr ?: error
                    handleFirestoreError(root, OperationType.LIST, "users/$userId/portfolio")
                    Log.w(TAG, "Portfolio cloud sync error", root)
                    syncMetaFlow.update {
                        it.copy(
                            isCloudSynced = false,
                            cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                "users/$userId/portfolio",
                                error
                            )
                        )
                    }
                }
                .collect { cloudHoldings ->
                    val mergedMap = LinkedHashMap<String, PortfolioHolding>()
                    for (cloudItem in cloudHoldings) {
                        val key = cloudItem.symbol.uppercase()
                        if (key !in pendingDeletes) {
                            mergedMap[key] = cloudItem
                        }
                    }
                    for ((key, pendingItem) in pendingUpserts) {
                        mergedMap[key] = pendingItem
                    }
                    val merged = mergedMap.values.sortedByDescending { it.addedAtMillis }
                    val localByKey = latestHoldings.associateBy { it.symbol.uppercase() }
                    if (mergedMap != localByKey) {
                        latestHoldings = merged
                        runCatching { prefsRepository.replacePortfolioFromCloud(merged) }
                            .onFailure { if (it is CancellationException) throw it }
                    }
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                }
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun selectSortField(field: HoldingSortField) {
        sortStateFlow.update { current -> current.nextFor(field) }
    }

    fun clearActionFeedback() {
        syncMetaFlow.update { it.copy(actionFeedback = null) }
    }

    fun addStockToPortfolio(
        stock: IntradayStock,
        quantity: Double = 1.0,
        avgBuyPrice: Double = stock.lastPrice
    ) {
        val cleanQty = quantity.coerceAtLeast(0.01)
        val cleanBuy = avgBuyPrice.coerceAtLeast(0.01)
        val canonicalStock = resolvePreferredUniverseStock(stock, latestStocks)
        val targetSymbol = canonicalStock.metadata.symbol
        val upperSym = targetSymbol.uppercase()

        val duplicateCounterparts = findCanonicalDuplicates(targetSymbol, canonicalStock.metadata.companyName, latestHoldings, latestStocks)
        val existing = duplicateCounterparts.firstOrNull {
            it.symbol.equals(targetSymbol, ignoreCase = true)
        } ?: duplicateCounterparts.firstOrNull()

        val obsoleteCounterparts = duplicateCounterparts.filterNot {
            it.symbol.equals(targetSymbol, ignoreCase = true)
        }

        val holding = PortfolioHolding(
            symbol = targetSymbol,
            quantity = cleanQty,
            avgBuyPrice = cleanBuy,
            addedAtMillis = existing?.addedAtMillis?.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        pendingDeletes.remove(upperSym)
        pendingUpserts[upperSym] = holding
        obsoleteCounterparts.forEach { old ->
            val oldKey = old.symbol.uppercase()
            pendingUpserts.remove(oldKey)
            pendingDeletes.add(oldKey)
        }
        if (obsoleteCounterparts.isNotEmpty()) {
            val obsoleteSet = obsoleteCounterparts.map { it.symbol.uppercase() }.toSet()
            latestHoldings = latestHoldings.filterNot { it.symbol.uppercase() in obsoleteSet }
        }
        applyLocalUpserts(listOf(holding))

        viewModelScope.launch {
            obsoleteCounterparts.forEach { old ->
                prefsRepository.removePortfolioHolding(old.symbol)
                cloudSyncRepository?.let { repo ->
                    currentUserId?.let { uid ->
                        runCatching { repo.removePortfolioHolding(uid, old.symbol) }
                    }
                }
                pendingDeletes.remove(old.symbol.uppercase())
            }
            prefsRepository.upsertPortfolioHolding(holding)
            syncMetaFlow.update {
                it.copy(
                    actionFeedback = if (existing == null) {
                        "Added ${canonicalStock.metadata.ticker} to Portfolio"
                    } else {
                        "${canonicalStock.metadata.ticker} is in your Portfolio"
                    }
                )
            }
            syncUpsertToCloud(holding)
        }
    }

    fun updateHoldingPosition(symbol: String, quantity: Double, avgBuyPrice: Double) {
        val upperSym = symbol.uppercase()
        val existing = latestHoldings.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
        val updated = PortfolioHolding(
            symbol = existing?.symbol ?: symbol,
            quantity = quantity.coerceAtLeast(0.01),
            avgBuyPrice = avgBuyPrice.coerceAtLeast(0.01),
            addedAtMillis = existing?.addedAtMillis?.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        pendingDeletes.remove(upperSym)
        pendingUpserts[upperSym] = updated
        applyLocalUpserts(listOf(updated))

        viewModelScope.launch {
            prefsRepository.upsertPortfolioHolding(updated)
            stockAiStatesFlow.update { it - updated.symbol }
            syncMetaFlow.update {
                it.copy(actionFeedback = "Updated ${updated.symbol.substringBefore('.')} position")
            }
            syncUpsertToCloud(updated)
        }
    }

    fun removeFromPortfolio(symbol: String) {
        val upperSym = symbol.uppercase()
        pendingUpserts.remove(upperSym)
        pendingDeletes.add(upperSym)
        latestHoldings = latestHoldings.filterNot { it.symbol.equals(symbol, ignoreCase = true) }

        viewModelScope.launch {
            prefsRepository.removePortfolioHolding(symbol)
            stockAiStatesFlow.update { it - symbol }
            val canonicalKey = SwotAnalysisRepository.canonicalKeyForSymbol(symbol)
            lastAnalyzedSignalByKey.remove(canonicalKey)
            pendingAutoAnalyzeSymbols.remove(upperSym)
            pendingAutoAnalyzeSymbols.remove(canonicalKey)
            syncMetaFlow.update {
                it.copy(actionFeedback = "Removed ${symbol.substringBefore('.')} from Portfolio")
            }
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                try {
                    syncRepo.removePortfolioHolding(uid, symbol)
                    pendingDeletes.remove(upperSym)
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    syncMetaFlow.update {
                        it.copy(
                            isCloudSynced = false,
                            cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                "users/$uid/portfolio",
                                e
                            )
                        )
                    }
                }
            } else {
                pendingDeletes.remove(upperSym)
            }
        }
    }

    fun importPortfolioText(rawText: String) {
        if (rawText.isBlank()) {
            syncMetaFlow.update {
                it.copy(actionFeedback = "Paste Screener.in CSV, ticker list, or choose a CSV file.")
            }
            return
        }
        viewModelScope.launch {
            val universe = latestStocks.ifEmpty {
                withTimeoutOrNull(4_000L) {
                    marketRepository.observeStocks().first { it.isNotEmpty() }
                }.orEmpty()
            }
            if (universe.isEmpty()) {
                syncMetaFlow.update {
                    it.copy(actionFeedback = "Stock universe is still loading — please retry in a moment.")
                }
                return@launch
            }

            val dedupedUniverse = ExchangeDeduplicator.deduplicateDomainStocks(universe)
            val result = PortfolioCsvCodec.parseImportContent(rawText, dedupedUniverse)
            if (result.importedHoldings.isEmpty()) {
                syncMetaFlow.update {
                    it.copy(actionFeedback = "No matching NSE/BSE stocks found in import.")
                }
                return@launch
            }

            val universeBySymbol = dedupedUniverse.associateBy { it.metadata.symbol.uppercase() }
            val existingByCanonical = buildCanonicalHoldingMap(latestHoldings, dedupedUniverse)
            val obsoleteSymbolsToRemove = mutableListOf<String>()

            val mergedImports = result.importedHoldings
                .distinctBy { canonicalKeyForSymbol(it.symbol, universeBySymbol[it.symbol.uppercase()]?.metadata?.companyName) }
                .map { imported ->
                    val companyName = universeBySymbol[imported.symbol.uppercase()]?.metadata?.companyName
                    val canonicalKey = canonicalKeyForSymbol(imported.symbol, companyName)
                    val prev = existingByCanonical[canonicalKey]
                    if (prev != null && !prev.symbol.equals(imported.symbol, ignoreCase = true)) {
                        obsoleteSymbolsToRemove.add(prev.symbol)
                    }
                    if (prev != null && prev.addedAtMillis > 0L) {
                        imported.copy(addedAtMillis = prev.addedAtMillis)
                    } else {
                        imported
                    }
                }

            obsoleteSymbolsToRemove.forEach { oldSym ->
                val oldKey = oldSym.uppercase()
                pendingUpserts.remove(oldKey)
                pendingDeletes.add(oldKey)
                prefsRepository.removePortfolioHolding(oldSym)
            }
            if (obsoleteSymbolsToRemove.isNotEmpty()) {
                val oldSet = obsoleteSymbolsToRemove.map { it.uppercase() }.toSet()
                latestHoldings = latestHoldings.filterNot { it.symbol.uppercase() in oldSet }
            }

            for (holding in mergedImports) {
                val key = holding.symbol.uppercase()
                pendingDeletes.remove(key)
                pendingUpserts[key] = holding
            }
            applyLocalUpserts(mergedImports)
            prefsRepository.upsertPortfolioHoldings(mergedImports)

            val skippedNote = if (result.unmatchedEntries.isNotEmpty()) {
                " (${result.unmatchedEntries.size} unmatched skipped)"
            } else {
                ""
            }
            syncMetaFlow.update {
                it.copy(actionFeedback = "Imported ${mergedImports.size} stock(s) to Portfolio$skippedNote")
            }

            val newlyAddedForAi = mergedImports.mapNotNull { imported ->
                val stock = universeBySymbol[imported.symbol.uppercase()] ?: return@mapNotNull null
                val cKey = canonicalKeyForSymbol(imported.symbol, stock.metadata.companyName)
                if (cKey !in existingByCanonical) stock to imported else null
            }

            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                try {
                    syncRepo.upsertPortfolioHoldings(
                        userId = uid,
                        holdings = mergedImports,
                        deleteSymbols = obsoleteSymbolsToRemove
                    )
                    obsoleteSymbolsToRemove.forEach { oldSym ->
                        pendingDeletes.remove(oldSym.uppercase())
                    }
                    for (holding in mergedImports) {
                        val key = holding.symbol.uppercase()
                        if (pendingUpserts[key] == holding) {
                            pendingUpserts.remove(key)
                        }
                    }
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val root = unwrapFirestoreError(e) ?: e
                    syncMetaFlow.update {
                        it.copy(
                            isCloudSynced = false,
                            cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                "users/$uid/portfolio",
                                e
                            )
                        )
                    }
                }
            } else {
                obsoleteSymbolsToRemove.forEach { pendingDeletes.remove(it.uppercase()) }
                for (holding in mergedImports) {
                    pendingUpserts.remove(holding.symbol.uppercase())
                }
            }
        }
    }

    fun uploadPortfolioPdf(uri: Uri) {
        val repo = pdfRepository ?: run {
            syncMetaFlow.update { it.copy(actionFeedback = "PDF storage is unavailable.") }
            return
        }
        viewModelScope.launch {
            repo.attachFromUri(uri).fold(
                onSuccess = { doc ->
                    syncMetaFlow.update {
                        it.copy(actionFeedback = "Attached PDF: ${doc.fileName} (${doc.pageCount} page(s))")
                    }
                    extractStocksFromPdf(doc)
                },
                onFailure = { err ->
                    syncMetaFlow.update {
                        it.copy(actionFeedback = err.localizedMessage ?: "Failed to attach PDF.")
                    }
                }
            )
        }
    }

    fun analyzeStockSwot(stock: IntradayStock, forceRefresh: Boolean = false) {
        val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(stock)
        val currentState = stockSwotStatesFlow.value[canonicalKey]
        if (currentState is SwotUiState.Loading) return

        val existingCached = (currentState as? SwotUiState.Success)?.analysis
            ?: (currentState as? SwotUiState.Error)?.cachedAnalysis
            ?: swotRepository.getMemoryCachedSwot(stock.metadata.symbol, stock.metadata.companyName)

        stockSwotStatesFlow.update {
            it + (
                canonicalKey to SwotUiState.Loading(
                    cachedAnalysis = existingCached,
                    statusMessage = if (forceRefresh) {
                        "Refreshing verified financials, announcements & SWOT for ${stock.metadata.ticker}..."
                    } else {
                        "Analyzing ${stock.metadata.ticker} financials, shareholding & news for SWOT..."
                    }
                )
            )
        }
        viewModelScope.launch {
            val result = swotRepository.getOrGenerateSwot(
                stock = stock,
                forceRefresh = forceRefresh
            )
            result.fold(
                onSuccess = { outcome ->
                    stockSwotStatesFlow.update {
                        it + (
                            canonicalKey to SwotUiState.Success(
                                analysis = outcome.analysis,
                                isFromCache = outcome.isFromCache
                            )
                        )
                    }
                },
                onFailure = { error ->
                    val fallbackCached = existingCached
                        ?: swotRepository.getCachedSwot(stock.metadata.symbol, stock.metadata.companyName)
                    stockSwotStatesFlow.update {
                        it + (
                            canonicalKey to SwotUiState.Error(
                                message = error.localizedMessage ?: "Unable to generate SWOT analysis.",
                                cachedAnalysis = fallbackCached
                            )
                        )
                    }
                }
            )
        }
    }

    fun attachPortfolioPdfBytes(fileName: String, bytes: ByteArray) {
        val repo = pdfRepository ?: run {
            syncMetaFlow.update { it.copy(actionFeedback = "PDF storage is unavailable.") }
            return
        }
        viewModelScope.launch {
            repo.attachFromBytes(fileName, bytes).fold(
                onSuccess = { doc ->
                    syncMetaFlow.update {
                        it.copy(actionFeedback = "Attached PDF: ${doc.fileName}")
                    }
                    extractStocksFromPdf(doc)
                },
                onFailure = { err ->
                    syncMetaFlow.update {
                        it.copy(actionFeedback = err.localizedMessage ?: "Failed to attach PDF.")
                    }
                }
            )
        }
    }

    fun extractStocksFromPdf(document: PortfolioPdfDocument) {
        val repo = pdfRepository ?: return
        pdfExtractionJob?.cancel()
        pdfExtractionJob = viewModelScope.launch {
            pdfExtractionPreviewFlow.value = PdfExtractionPreviewState(
                document = document,
                isExtracting = true
            )
            val textResult = repo.extractText(document)
            val rawText = textResult.getOrNull().orEmpty()
            if (textResult.isFailure) {
                pdfExtractionPreviewFlow.value = PdfExtractionPreviewState(
                    document = document,
                    isExtracting = false,
                    errorMessage = textResult.exceptionOrNull()?.localizedMessage
                        ?: "Could not read text from ${document.fileName}."
                )
                return@launch
            }
            if (rawText.isBlank()) {
                pdfExtractionPreviewFlow.value = PdfExtractionPreviewState(
                    document = document,
                    isExtracting = false,
                    errorMessage = "No selectable stock text found in ${document.fileName}."
                )
                return@launch
            }

            val universe = latestStocks.ifEmpty {
                withTimeoutOrNull(2_500L) {
                    marketRepository.observeStocks().first { it.isNotEmpty() }
                }.orEmpty()
            }
            if (universe.isEmpty()) {
                pdfExtractionPreviewFlow.value = PdfExtractionPreviewState(
                    document = document,
                    isExtracting = false,
                    errorMessage = "NSE/BSE stock listings are still loading — tap Extract again shortly."
                )
                return@launch
            }

            val existingSymbols = latestHoldings.map { it.symbol }.toSet()
            val extraction = withContext(Dispatchers.Default) {
                PortfolioPdfStockExtractor.extractVerifiedStocks(
                    rawPdfText = rawText,
                    universe = universe,
                    existingPortfolioSymbols = existingSymbols
                )
            }
            val preselected = extraction.extractedStocks
                .filterNot { it.alreadyInPortfolio }
                .map { it.stock.metadata.symbol }
                .toSet()

            val dedupedUniverse = withContext(Dispatchers.Default) {
                ExchangeDeduplicator.deduplicateDomainStocks(universe)
            }
            pdfExtractionPreviewFlow.value = PdfExtractionPreviewState(
                document = document,
                isExtracting = false,
                extractedStocks = extraction.extractedStocks,
                selectedSymbols = preselected,
                unmatchedRows = extraction.unmatchedRows,
                availableUniverse = dedupedUniverse,
                unverifiedSkippedCount = extraction.unverifiedTokensSkipped,
                errorMessage = if (extraction.extractedStocks.isEmpty() && extraction.unmatchedRows.isEmpty()) {
                    "No verified NSE/BSE stocks matched in ${document.fileName}."
                } else {
                    null
                }
            )
        }
    }

    fun toggleExtractedPdfStock(symbol: String) {
        pdfExtractionPreviewFlow.update { current ->
            val preview = current ?: return@update null
            val item = preview.extractedStocks.firstOrNull {
                it.stock.metadata.symbol.equals(symbol, ignoreCase = true)
            } ?: return@update preview
            if (item.alreadyInPortfolio) return@update preview

            val canonicalSym = item.stock.metadata.symbol
            val updatedSelection = if (canonicalSym in preview.selectedSymbols) {
                preview.selectedSymbols - canonicalSym
            } else {
                preview.selectedSymbols + canonicalSym
            }
            preview.copy(selectedSymbols = updatedSelection)
        }
    }

    fun selectAllExtractedPdfStocks(selectAll: Boolean) {
        pdfExtractionPreviewFlow.update { current ->
            val preview = current ?: return@update null
            val updated = if (selectAll) {
                preview.extractedStocks
                    .filterNot { it.alreadyInPortfolio }
                    .map { it.stock.metadata.symbol }
                    .toSet()
            } else {
                emptySet()
            }
            preview.copy(selectedSymbols = updated)
        }
    }

    fun assignManualSymbolToUnmatchedRow(rowId: String, stock: IntradayStock) {
        pdfExtractionPreviewFlow.update { current ->
            val preview = current ?: return@update null
            val targetRow = preview.unmatchedRows.firstOrNull { it.id == rowId }
                ?: return@update preview

            val universe = preview.availableUniverse.ifEmpty {
                ExchangeDeduplicator.deduplicateDomainStocks(latestStocks)
            }
            val existingCanonical = buildCanonicalHoldingMap(latestHoldings, universe)
            val canonicalKey = canonicalKeyForSymbol(
                stock.metadata.symbol,
                stock.metadata.companyName
            )
            val alreadyIn = canonicalKey in existingCanonical
            val remainingUnmatched = preview.unmatchedRows.filterNot { it.id == rowId }
            val duplicateInPreview = preview.extractedStocks.any {
                it.stock.metadata.symbol.equals(stock.metadata.symbol, ignoreCase = true)
            }
            val updatedExtracted = if (duplicateInPreview) {
                preview.extractedStocks
            } else {
                preview.extractedStocks + ExtractedPdfStock(
                    stock = stock,
                    matchedBy = "Manual",
                    suggestedQuantity = targetRow.quantity,
                    suggestedAvgBuyPrice = targetRow.avgBuyPrice
                        .takeIf { it > 0.0 }
                        ?: stock.lastPrice.coerceAtLeast(0.01),
                    alreadyInPortfolio = alreadyIn,
                    isin = targetRow.isin,
                    investedValue = targetRow.investedValue,
                    alignmentVerified = targetRow.alignmentVerified,
                    rawScripName = targetRow.rawScripName
                )
            }
            val updatedSelected = if (!alreadyIn && !duplicateInPreview) {
                preview.selectedSymbols + stock.metadata.symbol
            } else {
                preview.selectedSymbols
            }
            preview.copy(
                extractedStocks = updatedExtracted,
                selectedSymbols = updatedSelected,
                unmatchedRows = remainingUnmatched,
                errorMessage = null
            )
        }
    }

    fun addExtractedPdfStocks(addAllAvailable: Boolean = false) {
        val preview = pdfExtractionPreviewFlow.value ?: return
        if (preview.extractedStocks.isEmpty()) {
            pdfExtractionPreviewFlow.value = null
            return
        }

        viewModelScope.launch {
            val universe = ExchangeDeduplicator.deduplicateDomainStocks(
                latestStocks.ifEmpty {
                    withTimeoutOrNull(2_000L) {
                        marketRepository.observeStocks().first { it.isNotEmpty() }
                    }.orEmpty()
                }
            )
            val verifiedBySymbol = universe.associateBy { it.metadata.symbol.uppercase() }
            val existingByCanonical = buildCanonicalHoldingMap(latestHoldings, universe)

            val selectedSet = preview.selectedSymbols.map { it.uppercase() }.toSet()
            val nowBase = System.currentTimeMillis()
            val newHoldings = mutableListOf<PortfolioHolding>()
            val seenCanonical = HashSet<String>(existingByCanonical.keys)

            preview.extractedStocks.forEachIndexed { idx, candidate ->
                val symUpper = candidate.stock.metadata.symbol.uppercase()
                if (!addAllAvailable && symUpper !in selectedSet) return@forEachIndexed

                // Strict validation against actual NSE/BSE universe
                val verifiedStock = verifiedBySymbol[symUpper] ?: return@forEachIndexed
                val canonicalKey = canonicalKeyForSymbol(
                    verifiedStock.metadata.symbol,
                    verifiedStock.metadata.companyName
                )
                if (canonicalKey in seenCanonical) return@forEachIndexed
                seenCanonical.add(canonicalKey)

                newHoldings.add(
                    PortfolioHolding(
                        symbol = verifiedStock.metadata.symbol,
                        quantity = candidate.suggestedQuantity.takeIf { it > 0.0 } ?: 1.0,
                        avgBuyPrice = candidate.suggestedAvgBuyPrice
                            .takeIf { it > 0.0 }
                            ?: verifiedStock.lastPrice.coerceAtLeast(0.01),
                        addedAtMillis = nowBase - idx
                    )
                )
            }

            pdfExtractionPreviewFlow.value = null

            if (newHoldings.isEmpty()) {
                syncMetaFlow.update {
                    it.copy(actionFeedback = "All selected stocks are already in your Portfolio.")
                }
                return@launch
            }

            for (holding in newHoldings) {
                val key = holding.symbol.uppercase()
                pendingDeletes.remove(key)
                pendingUpserts[key] = holding
            }
            applyLocalUpserts(newHoldings)
            prefsRepository.upsertPortfolioHoldings(newHoldings)

            val sourceName = preview.document?.fileName ?: "PDF"
            syncMetaFlow.update {
                it.copy(actionFeedback = "Added ${newHoldings.size} verified stock(s) from $sourceName")
            }

            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                try {
                    syncRepo.upsertPortfolioHoldings(uid, newHoldings)
                    for (holding in newHoldings) {
                        val key = holding.symbol.uppercase()
                        if (pendingUpserts[key] == holding) {
                            pendingUpserts.remove(key)
                        }
                    }
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val root = unwrapFirestoreError(e) ?: e
                    syncMetaFlow.update {
                        it.copy(
                            isCloudSynced = false,
                            cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                "users/$uid/portfolio",
                                e
                            )
                        )
                    }
                }
            } else {
                for (holding in newHoldings) {
                    pendingUpserts.remove(holding.symbol.uppercase())
                }
            }
        }
    }

    fun dismissPdfExtractionPreview() {
        pdfExtractionJob?.cancel()
        pdfExtractionPreviewFlow.value = null
    }

    fun deletePortfolioPdf(id: String) {
        val repo = pdfRepository ?: return
        if (pdfExtractionPreviewFlow.value?.document?.id == id) {
            pdfExtractionJob?.cancel()
            pdfExtractionPreviewFlow.value = null
        }
        viewModelScope.launch {
            repo.deletePdf(id)
            syncMetaFlow.update { it.copy(actionFeedback = "Removed attached PDF") }
        }
    }

    fun buildExportCsv(): String {
        val items = uiState.value.holdings.ifEmpty {
            buildHoldingUiList(latestHoldings, latestStocks, stockAiStatesFlow.value)
        }
        return PortfolioCsvCodec.exportPortfolioCsv(items)
    }

    fun buildExportTickers(): String {
        val items = uiState.value.holdings.ifEmpty {
            buildHoldingUiList(latestHoldings, latestStocks, stockAiStatesFlow.value)
        }
        return PortfolioCsvCodec.exportTickersCsv(items)
    }

    fun analyzeStockWithAi(stock: IntradayStock) {
        val symbol = stock.metadata.symbol
        if (stockAiStatesFlow.value[symbol] is AiStockUiState.Loading) return
        val stockTicker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, symbol)
        val holding = latestHoldings.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
            ?: latestHoldings.firstOrNull { h ->
                stockTicker.isNotEmpty() &&
                    ExchangeDeduplicator.normalizeTicker(h.symbol, h.symbol) == stockTicker
            }
        stockAiStatesFlow.update { it + (symbol to AiStockUiState.Loading) }
        viewModelScope.launch {
            val (deepData, newsSummary, announcements) = fetchEnrichmentBundle(stock, forceRefresh = false)
            val result = aiService.analyzeStockWithContext(
                stock = stock,
                holding = holding,
                deepData = deepData,
                newsSummary = newsSummary,
                announcements = announcements
            )
            result.fold(
                onSuccess = { analysis ->
                    val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(stock)
                    lastAnalyzedSignalByKey[canonicalKey] = meaningfulStockSignalSignature(stock)
                    stockAiStatesFlow.update { it + (symbol to AiStockUiState.Success(analysis)) }
                },
                onFailure = { error ->
                    stockAiStatesFlow.update {
                        it + (symbol to AiStockUiState.Error(
                            error.localizedMessage ?: "Unable to generate AI stock insights."
                        ))
                    }
                }
            )
        }
    }

    /**
     * Automatically ensures latest FS/TS context and runs SWOT + AI company analysis for a newly
     * added portfolio stock without duplicate network requests.
     */
    private fun triggerAutoAnalysisForNewHolding(
        stock: IntradayStock,
        holding: PortfolioHolding
    ) {
        val resolved = resolvePreferredUniverseStock(stock, latestStocks)
        val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(resolved)
        if (latestStocks.isEmpty()) {
            pendingAutoAnalyzeSymbols.add(resolved.metadata.symbol.uppercase())
            pendingAutoAnalyzeSymbols.add(canonicalKey)
        }
        scheduleAutoAnalysisForHolding(
            stock = resolved,
            holding = holding,
            forceRefresh = false
        )
    }

    private fun scheduleAutoAnalysisForHolding(
        stock: IntradayStock,
        holding: PortfolioHolding?,
        forceRefresh: Boolean
    ) {
        val canonicalKey = SwotAnalysisRepository.canonicalKeyForStock(stock)
        if (!autoInFlightKeys.add(canonicalKey)) return

        val symbol = stock.metadata.symbol
        val existingSwotCached = (stockSwotStatesFlow.value[canonicalKey] as? SwotUiState.Success)?.analysis
            ?: (stockSwotStatesFlow.value[canonicalKey] as? SwotUiState.Error)?.cachedAnalysis
            ?: swotRepository.getMemoryCachedSwot(symbol, stock.metadata.companyName)

        if (stockAiStatesFlow.value[symbol] !is AiStockUiState.Loading) {
            stockAiStatesFlow.update { it + (symbol to AiStockUiState.Loading) }
        }
        if (stockSwotStatesFlow.value[canonicalKey] !is SwotUiState.Loading) {
            stockSwotStatesFlow.update {
                it + (
                    canonicalKey to SwotUiState.Loading(
                        cachedAnalysis = existingSwotCached,
                        statusMessage = "Fetching latest FS/TS, news, corporate actions & SWOT for ${stock.metadata.ticker}..."
                    )
                )
            }
        }

        viewModelScope.launch {
            try {
                autoAnalysisSemaphore.withPermit {
                    // Use the freshest available stock quote (latest FS & TS) at execution time
                    val freshStock = resolvePreferredUniverseStock(stock, latestStocks)
                    val freshSymbol = freshStock.metadata.symbol

                    // Fetch deep fundamentals, latest news & corporate actions once (cached in enrichmentRepository)
                    val (deepData, newsSummary, announcements) = fetchEnrichmentBundle(
                        stock = freshStock,
                        forceRefresh = forceRefresh
                    )

                    // Run SWOT (reuses cache when fingerprint is unchanged) and AI analysis with shared context
                    coroutineScope {
                        val swotJob = async {
                            swotRepository.getOrGenerateSwot(
                                stock = freshStock,
                                existingDeepData = deepData,
                                existingNews = newsSummary,
                                forceRefresh = forceRefresh
                            )
                        }
                        val aiJob = async {
                            aiService.analyzeStockWithContext(
                                stock = freshStock,
                                holding = holding,
                                deepData = deepData,
                                newsSummary = newsSummary,
                                announcements = announcements
                            )
                        }

                        val swotResult = swotJob.await()
                        swotResult.fold(
                            onSuccess = { outcome ->
                                stockSwotStatesFlow.update {
                                    it + (
                                        canonicalKey to SwotUiState.Success(
                                            analysis = outcome.analysis,
                                            isFromCache = outcome.isFromCache
                                        )
                                    )
                                }
                            },
                            onFailure = { error ->
                                val fallbackCached = existingSwotCached
                                    ?: swotRepository.getCachedSwot(freshSymbol, freshStock.metadata.companyName)
                                stockSwotStatesFlow.update {
                                    it + (
                                        canonicalKey to SwotUiState.Error(
                                            message = error.localizedMessage ?: "Unable to generate SWOT analysis.",
                                            cachedAnalysis = fallbackCached
                                        )
                                    )
                                }
                            }
                        )

                        val aiResult = aiJob.await()
                        aiResult.fold(
                            onSuccess = { analysis ->
                                stockAiStatesFlow.update { it + (freshSymbol to AiStockUiState.Success(analysis)) }
                            },
                            onFailure = { error ->
                                stockAiStatesFlow.update {
                                    it + (freshSymbol to AiStockUiState.Error(
                                        error.localizedMessage ?: "Unable to generate AI stock insights."
                                    ))
                                }
                            }
                        )

                        if (swotResult.isSuccess || aiResult.isSuccess) {
                            lastAnalyzedSignalByKey[canonicalKey] = meaningfulStockSignalSignature(freshStock)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                autoInFlightKeys.remove(canonicalKey)
            }
        }
    }

    private suspend fun fetchEnrichmentBundle(
        stock: IntradayStock,
        forceRefresh: Boolean
    ): Triple<StockDeepFinancialData?, NewsSentimentSummary?, List<CorporateAnnouncement>> = coroutineScope {
        val symbol = stock.metadata.symbol
        val deepDeferred = async {
            runCatching {
                enrichmentRepository.fetchDeepFinancialData(
                    symbol = symbol,
                    baseStock = stock,
                    forceRefresh = forceRefresh
                )
            }.getOrNull()
        }
        val newsDeferred = async {
            runCatching {
                enrichmentRepository.fetchCompanyNews(
                    symbol = symbol,
                    companyName = stock.metadata.companyName,
                    forceRefresh = forceRefresh
                )
            }.getOrNull()
        }
        val announcementsDeferred = async {
            runCatching {
                enrichmentRepository.fetchCorporateAnnouncements(
                    symbol = symbol,
                    forceRefresh = forceRefresh
                )
            }.getOrDefault(emptyList())
        }
        Triple(deepDeferred.await(), newsDeferred.await(), announcementsDeferred.await())
    }

    fun reviewPortfolioWithAi() {
        if (portfolioAiStateFlow.value is AiPortfolioUiState.Loading) return
        val holdings = latestHoldings
        val matched = indexStocksForHoldings(holdings, latestStocks, liveQuoteOverridesFlow.value)
        val seenKeys = HashSet<String>(holdings.size * 2)
        val pairs = holdings
            .sortedWith(
                compareBy<PortfolioHolding>(
                    { ExchangeDeduplicator.preferExchangeRank("", it.symbol) },
                    { -it.addedAtMillis }
                )
            )
            .mapNotNull { h ->
                val ticker = ExchangeDeduplicator.normalizeTicker(h.symbol, h.symbol)
                val stock = matched.bySymbol[h.symbol.uppercase()]
                    ?: matched.byTicker[ticker]
                    ?: return@mapNotNull null
                val key = canonicalKeyForSymbol(stock.metadata.symbol, stock.metadata.companyName)
                if (!seenKeys.add(key)) return@mapNotNull null
                stock to h
            }
        if (pairs.isEmpty()) {
            portfolioAiStateFlow.value = AiPortfolioUiState.Error(
                if (holdings.isEmpty()) "Add at least one stock to your portfolio to run an AI review."
                else "Market data is still loading for your holdings. Please try again shortly."
            )
            return
        }

        portfolioAiStateFlow.value = AiPortfolioUiState.Loading
        viewModelScope.launch {
            val result = aiService.reviewPortfolio(pairs)
            result.fold(
                onSuccess = { review ->
                    viewModelScope.launch(Dispatchers.IO) {
                        runCatching {
                            com.example.data.local.AiStockCacheStore.getSharedOrNull()?.putPortfolioReview(review)
                        }
                    }
                    portfolioAiStateFlow.value = AiPortfolioUiState.Success(review)
                },
                onFailure = { error ->
                    portfolioAiStateFlow.value = AiPortfolioUiState.Error(
                        error.localizedMessage ?: "Unable to generate AI portfolio review."
                    )
                }
            )
        }
    }

    private fun applyLocalUpserts(holdings: List<PortfolioHolding>) {
        val currentMap = latestHoldings.associateBy { it.symbol.uppercase() }.toMutableMap()
        for (h in holdings) {
            currentMap[h.symbol.uppercase()] = h
        }
        latestHoldings = currentMap.values.sortedByDescending { it.addedAtMillis }
    }

    private fun canonicalKeyForSymbol(symbol: String, companyName: String? = null): String {
        val ticker = ExchangeDeduplicator.normalizeTicker(symbol, symbol)
        val companyKey = companyName?.let { ExchangeDeduplicator.normalizeCompanyKey(it) }.orEmpty()
        return companyKey.ifEmpty { ticker.ifEmpty { symbol.trim().uppercase() } }
    }

    private fun resolvePreferredUniverseStock(
        stock: IntradayStock,
        universe: List<IntradayStock>
    ): IntradayStock {
        val symUpper = stock.metadata.symbol.uppercase()
        val liveOverride = liveQuoteOverridesFlow.value[symUpper]
        if (universe.isEmpty()) {
            return if (liveOverride != null && liveOverride.lastUpdatedMillis >= stock.lastUpdatedMillis) {
                liveOverride
            } else {
                stock
            }
        }
        val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, symUpper)
        val compKey = ExchangeDeduplicator.normalizeCompanyKey(stock.metadata.companyName)
        var bySymMatch: IntradayStock? = null
        var byTickerMatch: IntradayStock? = null
        var byCompMatch: IntradayStock? = null
        for (candidate in universe) {
            if (candidate.metadata.symbol.equals(symUpper, ignoreCase = true)) {
                bySymMatch = candidate
                break
            }
            if (byTickerMatch == null &&
                ExchangeDeduplicator.normalizeTicker(candidate.metadata.ticker, candidate.metadata.symbol) == ticker
            ) {
                byTickerMatch = candidate
            }
            if (byCompMatch == null && compKey.isNotEmpty() &&
                ExchangeDeduplicator.normalizeCompanyKey(candidate.metadata.companyName) == compKey
            ) {
                byCompMatch = candidate
            }
        }
        val bestUniverse = bySymMatch ?: byTickerMatch ?: byCompMatch ?: stock
        return if (liveOverride != null && liveOverride.lastUpdatedMillis > bestUniverse.lastUpdatedMillis) {
            liveOverride
        } else {
            bestUniverse
        }
    }

    private data class HoldingStockIndex(
        val bySymbol: Map<String, IntradayStock>,
        val byTicker: Map<String, IntradayStock>
    )

    /**
     * Single-pass targeted index that extracts ONLY the stocks referenced by the user's holdings,
     * avoiding full 5,000+ stock deduplication & map allocations on every live quote tick.
     * Overlays fresher real-time quotes from [liveOverrides] seamlessly (stale-while-revalidate).
     */
    private fun indexStocksForHoldings(
        holdings: List<PortfolioHolding>,
        universe: List<IntradayStock>,
        liveOverrides: Map<String, IntradayStock>
    ): HoldingStockIndex {
        if (holdings.isEmpty()) return HoldingStockIndex(emptyMap(), emptyMap())
        val neededSymbols = HashSet<String>(holdings.size * 2)
        val neededTickers = HashSet<String>(holdings.size * 2)
        for (h in holdings) {
            val upper = h.symbol.uppercase()
            neededSymbols.add(upper)
            val ticker = ExchangeDeduplicator.normalizeTicker(upper, upper)
            if (ticker.isNotEmpty()) neededTickers.add(ticker)
        }

        val bySymbol = HashMap<String, IntradayStock>(holdings.size * 2)
        val byTicker = HashMap<String, IntradayStock>(holdings.size * 2)

        fun consider(stock: IntradayStock) {
            val symUpper = stock.metadata.symbol.uppercase()
            val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, symUpper)
            if (symUpper !in neededSymbols && ticker !in neededTickers) return

            val prevSym = bySymbol[symUpper]
            if (prevSym == null || stock.lastUpdatedMillis > prevSym.lastUpdatedMillis) {
                bySymbol[symUpper] = stock
            }
            if (ticker.isNotEmpty()) {
                val prevTick = byTicker[ticker]
                if (prevTick == null) {
                    byTicker[ticker] = stock
                } else {
                    val prevRank = ExchangeDeduplicator.preferExchangeRank(prevTick.metadata.exchange, prevTick.metadata.symbol)
                    val newRank = ExchangeDeduplicator.preferExchangeRank(stock.metadata.exchange, stock.metadata.symbol)
                    if (newRank < prevRank || (newRank == prevRank && stock.lastUpdatedMillis > prevTick.lastUpdatedMillis)) {
                        byTicker[ticker] = stock
                    }
                }
            }
        }

        for (stock in universe) {
            consider(stock)
        }
        for (stock in liveOverrides.values) {
            consider(stock)
        }
        return HoldingStockIndex(bySymbol = bySymbol, byTicker = byTicker)
    }

    private fun findCanonicalDuplicates(
        targetSymbol: String,
        targetCompanyName: String?,
        holdings: List<PortfolioHolding>,
        universe: List<IntradayStock>
    ): List<PortfolioHolding> {
        val bySymbol = universe.associateBy { it.metadata.symbol.uppercase() }
        val targetTicker = ExchangeDeduplicator.normalizeTicker(targetSymbol, targetSymbol)
        val targetComp = targetCompanyName?.let { ExchangeDeduplicator.normalizeCompanyKey(it) }
            ?: bySymbol[targetSymbol.uppercase()]?.let { ExchangeDeduplicator.normalizeCompanyKey(it.metadata.companyName) }
            ?: ""

        return holdings.filter { h ->
            if (h.symbol.equals(targetSymbol, ignoreCase = true)) return@filter true
            val hTicker = ExchangeDeduplicator.normalizeTicker(h.symbol, h.symbol)
            if (targetTicker.isNotEmpty() && hTicker == targetTicker) return@filter true
            val hComp = bySymbol[h.symbol.uppercase()]?.let {
                ExchangeDeduplicator.normalizeCompanyKey(it.metadata.companyName)
            }.orEmpty()
            targetComp.isNotEmpty() && hComp == targetComp
        }
    }

    private fun buildCanonicalHoldingMap(
        holdings: List<PortfolioHolding>,
        universe: List<IntradayStock>
    ): Map<String, PortfolioHolding> {
        val bySymbol = universe.associateBy { it.metadata.symbol.uppercase() }
        val byTicker = universe.associateBy {
            ExchangeDeduplicator.normalizeTicker(it.metadata.ticker, it.metadata.symbol)
        }
        val map = LinkedHashMap<String, PortfolioHolding>(holdings.size)
        val ordered = holdings.sortedWith(
            compareBy<PortfolioHolding>(
                { ExchangeDeduplicator.preferExchangeRank("", it.symbol) },
                { -it.addedAtMillis }
            )
        )
        for (h in ordered) {
            val upper = h.symbol.uppercase()
            val ticker = ExchangeDeduplicator.normalizeTicker(upper, upper)
            val stock = bySymbol[upper] ?: byTicker[ticker]
            val key = canonicalKeyForSymbol(h.symbol, stock?.metadata?.companyName)
            map.putIfAbsent(key, h)
        }
        return map
    }

    private fun buildHoldingUiList(
        holdings: List<PortfolioHolding>,
        stocks: List<IntradayStock>,
        stockAiMap: Map<String, AiStockUiState>,
        sortState: HoldingSortState = HoldingSortState(),
        swotOverrides: Map<String, SwotUiState> = emptyMap(),
        cachedSwots: Map<String, StockSwotAnalysis> = emptyMap(),
        liveOverrides: Map<String, IntradayStock> = liveQuoteOverridesFlow.value,
        shareholdingPdfMap: Map<String, ShareholdingPdfMetric> = enrichmentRepository.shareholdingPdfBySymbol.value
    ): List<PortfolioHoldingUi> {
        if (holdings.isEmpty()) return emptyList()
        val indexed = indexStocksForHoldings(holdings, stocks, liveOverrides)
        val seenKeys = HashSet<String>(holdings.size * 2)
        val ssUpdates = HashMap<String, ShareholdingScoreSummary>(holdings.size)
        val items = holdings
            .sortedWith(
                compareBy<PortfolioHolding>(
                    { ExchangeDeduplicator.preferExchangeRank("", it.symbol) },
                    { -it.addedAtMillis }
                )
            )
            .mapNotNull { holding ->
                val upperSym = holding.symbol.uppercase()
                val ticker = ExchangeDeduplicator.normalizeTicker(holding.symbol, upperSym)
                val matched = indexed.bySymbol[upperSym] ?: indexed.byTicker[ticker]
                val canonicalKey = canonicalKeyForSymbol(
                    matched?.metadata?.symbol ?: holding.symbol,
                    matched?.metadata?.companyName
                )
                if (!seenKeys.add(canonicalKey)) return@mapNotNull null
                val canonicalHolding = if (matched != null && !holding.symbol.equals(matched.metadata.symbol, ignoreCase = true)) {
                    holding.copy(symbol = matched.metadata.symbol)
                } else {
                    holding
                }
                val pdfMetric = shareholdingPdfMap[StockEnrichmentRepository.tickerKey(matched?.metadata?.symbol ?: canonicalHolding.symbol)]
                    ?: shareholdingPdfMap[StockEnrichmentRepository.tickerKey(ticker)]
                    ?: matched?.shareholdingPdf
                val enrichedStock = if (matched != null && pdfMetric != null && matched.shareholdingPdf != pdfMetric) {
                    matched.copy(shareholdingPdf = pdfMetric)
                } else {
                    matched
                }
                val swotKey = if (enrichedStock != null) {
                    SwotAnalysisRepository.canonicalKeyForStock(enrichedStock)
                } else {
                    SwotAnalysisRepository.canonicalKeyForSymbol(canonicalHolding.symbol)
                }
                val resolvedSwot = swotOverrides[swotKey]
                    ?: cachedSwots[swotKey]?.let { SwotUiState.Success(analysis = it, isFromCache = true) }
                    ?: SwotUiState.Idle
                val ssSummary = ShareholdingScoreCalculator.evaluate(pdfMetric)
                if (ssSummary.hasData) {
                    val publishKey = enrichedStock?.metadata?.symbol ?: canonicalHolding.symbol
                    ssUpdates[publishKey] = ssSummary
                }
                PortfolioHoldingUi(
                    holding = canonicalHolding,
                    stock = enrichedStock,
                    aiState = stockAiMap[holding.symbol]
                        ?: stockAiMap[canonicalHolding.symbol]
                        ?: AiStockUiState.Idle,
                    swotState = resolvedSwot,
                    shareholdingPdf = pdfMetric,
                    shareholdingScore = ssSummary
                )
            }
            .sortedByDescending { it.holding.addedAtMillis }
        if (ssUpdates.isNotEmpty()) {
            com.example.domain.indicator.UnifiedScoreEngine.publishShareholdingUpdates(ssUpdates)
        }
        return when (sortState.field) {
            HoldingSortField.DEFAULT -> items
            HoldingSortField.PERCENT_GAIN -> {
                val comparator = if (sortState.descending) {
                    compareByDescending<PortfolioHoldingUi> { it.pnlPercent }
                        .thenByDescending { it.stock?.changePercent ?: 0.0 }
                        .thenBy { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> { it.pnlPercent }
                        .thenBy { it.stock?.changePercent ?: 0.0 }
                        .thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
            HoldingSortField.DAY_CHANGE -> {
                val comparator = if (sortState.descending) {
                    compareBy<PortfolioHoldingUi> { it.stock == null }
                        .thenByDescending { it.stock?.changePercent ?: Double.NEGATIVE_INFINITY }
                        .thenBy { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> { it.stock == null }
                        .thenBy { it.stock?.changePercent ?: Double.POSITIVE_INFINITY }
                        .thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
            HoldingSortField.VG_SCORE -> {
                val vgMap = com.example.data.repository.VolumeGainerEngine.results.value
                val comparator = if (sortState.descending) {
                    compareBy<PortfolioHoldingUi> {
                        com.example.data.repository.VolumeGainerEngine.resolve(vgMap, it.stock?.metadata?.symbol ?: it.holding.symbol)?.hasData != true
                    }.thenByDescending {
                        com.example.data.repository.VolumeGainerEngine.resolve(vgMap, it.stock?.metadata?.symbol ?: it.holding.symbol)?.vgScore ?: -1
                    }.thenBy { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> {
                        com.example.data.repository.VolumeGainerEngine.resolve(vgMap, it.stock?.metadata?.symbol ?: it.holding.symbol)?.hasData != true
                    }.thenBy {
                        com.example.data.repository.VolumeGainerEngine.resolve(vgMap, it.stock?.metadata?.symbol ?: it.holding.symbol)?.vgScore ?: Int.MAX_VALUE
                    }.thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
            HoldingSortField.COMBINED_SCORE -> {
                val comparator = if (sortState.descending) {
                    compareBy<PortfolioHoldingUi> { it.stock == null }
                        .thenByDescending { combinedScoringValue(it.stock) }
                        .thenByDescending { st ->
                            val sym = st.stock?.metadata?.symbol ?: st.holding.symbol
                            com.example.data.repository.TechnicalScoreHub.getScore(sym, "15m")?.score
                                ?: com.example.data.repository.TechnicalScoreHub.getScore(sym, "1D")?.score
                                ?: st.stock?.technicals?.technicalScore
                                ?: -1
                        }
                        .thenBy { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> { it.stock == null }
                        .thenBy { combinedScoringValue(it.stock) }
                        .thenBy { st ->
                            val sym = st.stock?.metadata?.symbol ?: st.holding.symbol
                            com.example.data.repository.TechnicalScoreHub.getScore(sym, "15m")?.score
                                ?: com.example.data.repository.TechnicalScoreHub.getScore(sym, "1D")?.score
                                ?: st.stock?.technicals?.technicalScore
                                ?: Int.MAX_VALUE
                        }
                        .thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
            HoldingSortField.PRICE -> {
                val comparator = if (sortState.descending) {
                    compareByDescending<PortfolioHoldingUi> { it.stock?.lastPrice ?: it.holding.avgBuyPrice }
                        .thenBy { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> { it.stock?.lastPrice ?: it.holding.avgBuyPrice }
                        .thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
            HoldingSortField.SYMBOL -> {
                val comparator = if (sortState.descending) {
                    compareByDescending<PortfolioHoldingUi> {
                        (it.stock?.metadata?.ticker ?: it.holding.symbol.substringBefore('.')).uppercase()
                    }.thenByDescending { it.holding.symbol.uppercase() }
                } else {
                    compareBy<PortfolioHoldingUi> {
                        (it.stock?.metadata?.ticker ?: it.holding.symbol.substringBefore('.')).uppercase()
                    }.thenBy { it.holding.symbol.uppercase() }
                }
                items.sortedWith(comparator)
            }
        }
    }

    private fun combinedScoringValue(stock: IntradayStock?): Double {
        if (stock == null) return -1.0
        val ts = (com.example.data.repository.TechnicalScoreHub.getScore(stock.metadata.symbol, "15m")?.score
            ?: com.example.data.repository.TechnicalScoreHub.getScore(stock.metadata.symbol, "1D")?.score
            ?: stock.technicals.technicalScore).toDouble()
        val fs = stock.fundamentalSummary.fundamentalScore.toDouble()
        return if (stock.returnSummary.hasAnyMultiPeriodData) {
            (ts + fs + stock.returnSummary.returnScore.toDouble()) / 3.0
        } else {
            (ts + fs) / 2.0
        }
    }

    private suspend fun syncUpsertToCloud(holding: PortfolioHolding) {
        val upperSym = holding.symbol.uppercase()
        val syncRepo = cloudSyncRepository
        val uid = currentUserId
        if (syncRepo == null || uid == null) {
            if (pendingUpserts[upperSym] == holding) {
                pendingUpserts.remove(upperSym)
            }
            return
        }
        try {
            syncRepo.upsertPortfolioHolding(uid, holding)
            if (pendingUpserts[upperSym] == holding) {
                pendingUpserts.remove(upperSym)
            }
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val root = unwrapFirestoreError(e) ?: e
            syncMetaFlow.update {
                it.copy(
                    isCloudSynced = false,
                    cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                        "users/$uid/portfolio",
                        e
                    )
                )
            }
        }
    }

    companion object {
        private const val TAG = "PortfolioVM"

        internal fun meaningfulStockSignalSignature(stock: IntradayStock): String {
            val fs = stock.fundamentalSummary
            val ts = stock.technicals
            val tsBand = (ts.technicalScore / 10) * 10
            return "${stock.metadata.symbol.uppercase()}|FS=${fs.fundamentalScore}:${fs.fundamentalRating.name}|TS=${ts.technicalRating.name}:$tsBand"
        }

        fun filterUniverseForSearch(
            stocks: List<IntradayStock>,
            rawQuery: String,
            limit: Int = 25
        ): List<IntradayStock> {
            val q = rawQuery.trim()
                .removePrefix("NSE:")
                .removePrefix("nse:")
                .removePrefix("BSE:")
                .removePrefix("bse:")
                .trim()
            if (q.isEmpty()) return emptyList()
            val qLower = q.lowercase()
            val tokens = qLower.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return stocks.asSequence()
                .filter { s ->
                    val haystack = "${s.metadata.ticker} ${s.metadata.companyName} ${s.metadata.sector} ${s.metadata.symbol}".lowercase()
                    tokens.all { token -> haystack.contains(token) }
                }
                .sortedWith(
                    compareBy<IntradayStock>(
                        { s ->
                            val t = s.metadata.ticker.lowercase()
                            val sym = s.metadata.symbol.lowercase()
                            val n = s.metadata.companyName.lowercase()
                            when {
                                t == qLower || sym == qLower -> 0
                                t.startsWith(qLower) -> 1
                                n.startsWith(qLower) -> 2
                                t.contains(qLower) -> 3
                                else -> 4
                            }
                        },
                        { if (it.metadata.exchange == "NSE") 0 else 1 },
                        { -it.metadata.marketCapCr }
                    )
                )
                .take(limit)
                .toList()
        }
    }

    class Factory(
        private val marketRepository: MarketRepository,
        private val prefsRepository: UserPreferencesRepository,
        private val cloudSyncRepository: CloudSyncRepository? = null,
        private val currentUserId: String? = null,
        private val aiService: PortfolioAiService = PortfolioAiRepository(),
        private val pdfRepository: PortfolioPdfRepository? = null,
        private val swotRepository: SwotAnalysisRepository = SwotAnalysisRepository(),
        private val enrichmentRepository: StockEnrichmentRepository = StockEnrichmentRepository(),
        private val quoteHub: QuoteHub? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PortfolioViewModel(
                marketRepository = marketRepository,
                prefsRepository = prefsRepository,
                cloudSyncRepository = cloudSyncRepository,
                currentUserId = currentUserId,
                aiService = aiService,
                pdfRepository = pdfRepository,
                swotRepository = swotRepository,
                enrichmentRepository = enrichmentRepository,
                quoteHub = quoteHub
            ) as T
        }
    }
}
